package dev.jianpan

import dev.jianpan.core.*
import dev.jianpan.transfer.Upload115
import java.net.URLDecoder
import java.util.Base64
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Pan115ContractTest {
    private fun api(server: MockWebServer): Pan115Api {
        val u = server.url("/").toString().trimEnd('/')
        return Pan115Api(OkHttpClient(), Pan115Api.Endpoints(u, u, u, u, u, u))
    }

    @Test
    fun folderSearchUsesTheLeafIdAndKeepsTheParentPath() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(
                """{"state":true,"data":[{"fid":"7","cid":"52","n":"春日.mp4"},{"cid":"8","pid":"52","n":"春日"}]}"""
            ))
            val nodes = api(server).search("春日", "/41/52")
            val url = server.takeRequest().requestUrl!!
            assertEquals("/files/search", url.encodedPath)
            assertEquals("52", url.queryParameter("cid"))
            assertEquals("春日", url.queryParameter("search_value"))
            assertEquals(listOf("/41/52/7", "/41/52/8"), nodes.map { it.path })
        }
    }

    @Test
    fun fileAndFolderIdsStayDistinctAndSurvivePersistence() {
        val f =
            Pan115Api.node(
                JSONObject(
                    """{"fid":"18446744073709551610","cid":"20","n":"same.mkv","s":"123","pc":"test-pick","sha":"ABC"}"""
                ),
                "/20",
            )
        val d = Pan115Api.node(JSONObject("""{"cid":"21","pid":"20","n":"same.mkv"}"""), "/20")
        assertFalse(f.directory)
        assertTrue(d.directory)
        assertEquals("18446744073709551610", f.remoteId)
        assertEquals("/20/18446744073709551610", f.path)
        assertEquals(f, Node.from(f.json()))
        assertTrue(f.video)
        assertEquals("21", d.remoteId)
    }

    @Test
    fun paginationUsesOffsetsAndProgressiveBatches() {
        MockWebServer().use { server ->
            val first = JSONArray()
            repeat(200) { first.put(JSONObject().put("fid", "${it + 1}").put("n", "$it.txt")) }
            server.enqueue(
                MockResponse()
                    .setBody(
                        JSONObject()
                            .put("state", true)
                            .put("cid", "0")
                            .put("count", 201)
                            .put("data", first)
                            .toString()
                    )
            )
            server.enqueue(
                MockResponse()
                    .setBody(
                        """{"state":true,"cid":"0","count":201,"data":[{"fid":"201","n":"last.txt"}]}"""
                    )
            )
            val batches = mutableListOf<Int>()
            assertEquals(201, api(server).listProgressive("/") { batches.add(it.size) }.size)
            assertEquals(listOf(200, 201), batches)
            assertEquals("0", server.takeRequest().requestUrl!!.queryParameter("offset"))
            assertEquals("200", server.takeRequest().requestUrl!!.queryParameter("offset"))
        }
    }

    @Test
    fun wrongDirectoryAndTruncatedListCannotBecomeSuccessfulEmptyFolder() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody("""{"state":true,"cid":"0","count":0,"data":[]}""")
            )
            assertThrows(java.io.IOException::class.java) { api(server).list("/20") }
            server.enqueue(
                MockResponse().setBody("""{"state":true,"cid":"0","count":2,"data":[]}""")
            )
            assertThrows(java.io.IOException::class.java) { api(server).list("/") }
        }
    }

    @Test
    fun htmlAndExpiredCookieAreFailures() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<html>login</html>"))
            assertThrows(java.io.IOException::class.java) { api(server).list("/") }
            server.enqueue(MockResponse().setBody("""{"state":false,"errno":99,"error":"登录失效"}"""))
            assertEquals(-6, assertThrows(PanException::class.java) { api(server).list("/") }.code)
        }
    }

    @Test
    fun renameUsesOpaqueIdAndReportsServerRejection() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"state":false,"errno":100,"error":"没有权限"}"""))
            val n = Pan115Api.node(JSONObject("""{"fid":"55","n":"old.txt"}"""), "/20")
            assertThrows(java.io.IOException::class.java) {
                api(server).manage("rename", listOf(n), newName = "new.txt")
            }
            val request = server.takeRequest()
            assertEquals("/files/batch_rename", request.requestUrl!!.encodedPath)
            assertEquals(
                "files_new_name[55]=new.txt",
                URLDecoder.decode(request.body.readUtf8(), "UTF-8"),
            )
        }
    }

    @Test
    fun cloudDownloadUsesEncryptedAppProtocolWithoutWebSignature() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setBody(
                        """{"state":true,"info_hash":"0123456789012345678901234567890123456789"}"""
                    )
            )
            val magnet =
                "magnet:?xt=urn:btih:0123456789012345678901234567890123456789&dn=public-domain-sample"
            val wire = Cloud115WireFixture()
            val base = server.url("/").toString().trimEnd('/')
            val api =
                Pan115Api(
                    OkHttpClient(),
                    Pan115Api.Endpoints(base, base, base, base, base, base),
                    cloudCipher = wire::clientCipher,
                )
            api.addMagnet(magnet, "/90")
            val r = server.takeRequest()
            assertEquals("/lixianssp/", r.requestUrl!!.encodedPath)
            assertNull(r.requestUrl!!.query)
            assertEquals(Pan115Api.CLOUD_UA, r.getHeader("User-Agent"))
            val payload = wire.decodeRequest(r.body.readUtf8())
            assertEquals("add_task_url", payload.getString("ac"))
            assertEquals(magnet, payload.getString("url"))
            assertEquals("90", payload.getString("wp_path_id"))
            assertEquals("36.2.28", payload.getString("app_ver"))
            assertFalse(payload.has("sign"))
            assertThrows(IllegalArgumentException::class.java) {
                api.addMagnet("magnet:?xt=urn:btih:bad", "/")
            }
            assertThrows(IllegalArgumentException::class.java) {
                api.addMagnet(magnet, "/bad-folder")
            }
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun magnetValidationHandlesEncodedAndBase32Hashes() {
        val hex = "magnet:?xt=urn%3Abtih%3A" + "a".repeat(40)
        assertEquals(hex, MagnetLink.parse(hex))
        assertEquals(
            "magnet:?xt=urn:btih:" + "A".repeat(32),
            MagnetLink.parse("magnet:?xt=urn:btih:" + "A".repeat(32)),
        )
        assertThrows(IllegalArgumentException::class.java) {
            MagnetLink.parse("https://example.org/file.torrent")
        }
        assertThrows(IllegalArgumentException::class.java) { MagnetLink.parse(hex + "\nother") }
    }

    @Test
    fun onlyOriginalModeHasNoTranscodedRoute() {
        val n = Node(1, "/1", "movie.mp4", false, provider = "115", remoteId = "1")
        val routes = PlaybackRoute.forFile(n)
        assertEquals(listOf(PlaybackRoute.OPEN115_ORIGINAL), routes.filterNot { it.transcode })
        assertEquals(PlaybackRoute.OPEN115_HLS, PlaybackRoute.forFile(n, true).first())
    }

    @Test
    fun sourceDomainsRejectCredentialLeakAndCleartext() {
        assertEquals(
            "https://cdn.115cdn.com/video",
            Pan115Api.mediaUrl("https://cdn.115cdn.com/video"),
        )
        assertEquals("https://cdn.115.com/video", Pan115Api.mediaUrl("http://cdn.115.com:80/video"))
        listOf(
                "http://cdn.115.com:8080/video",
                "https://115.com.evil.org/video",
                "https://user:password@115.com/video",
                "https://localhost/video",
            )
            .forEach { url ->
                assertThrows(IllegalArgumentException::class.java) { Pan115Api.mediaUrl(url) }
            }
    }

    @Test
    fun share115ParsingAndAccountIndependentNodeIdentity() {
        val share = ShareLink.parse("https://115.com/s/abc123 提取码：ef45")
        assertEquals("abc123", share.shortId)
        assertEquals("ef45", share.password)
        assertEquals("123456", Pan115Api.directoryId("/12/123456"))
        assertThrows(IllegalArgumentException::class.java) { Pan115Api.directoryId("/folder-name") }
    }

    @Test
    fun wireTokenMatchesIndependentCrcVector() {
        assertEquals(
            "HQMOgKF43O7OzaN33hKNAHMAAAA90Oxnjtndz1WuYe1G6hIaHPyBAAEAAAArPloe",
            Cipher115.uploadToken(1743573053),
        )
        assertEquals(
            128,
            Base64.getDecoder().decode(Cipher115().encrypt("{\"pickcode\":\"fixture\"}")).size,
        )
        assertThrows(IllegalArgumentException::class.java) { Cipher115().decrypt("eA==") }
    }

    @Test
    fun uploadAesMatchesOpenSslKnownAnswer() {
        val expected =
            "88d7d03bc1698c88b95ceb0ee9f720d46a477595cc6acba956a77cbfea33fbe7f9a75129d89ebfdad93c6408a35e5612"
        assertEquals(
            expected,
            Cipher115.uploadEncrypt("filename=test.mp4&filesize=123456&target=U_1_0".toByteArray())
                .joinToString("") { "%02x".format(it) },
        )
    }

    @Test
    fun ossSigningMatchesPublishedHmacVector() {
        assertEquals(
            "effcdf6ae5eb2fa2d27416d5f184df9c259a7c79",
            Base64.getDecoder()
                .decode(Upload115.sign("Jefe", "what do ya want for nothing?"))
                .joinToString("") { "%02x".format(it) },
        )
    }
}
