package dev.jianpan

import dev.jianpan.core.*
import java.io.IOException
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.mockwebserver.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MagnetSearchTest {
    private val hash = "0123456789abcdef0123456789abcdef01234567"
    private val magnet
        get() = "magnet:?xt=urn:btih:$hash"

    @Test
    fun btsowUsesJsonPaginationWithoutCloudCookiesAndDeduplicatesHashes() = runBlocking {
        MockWebServer().use { server ->
            val data = JSONArray()
            repeat(30) {
                data.put(
                    JSONObject()
                        .put("hash", if (it % 2 == 0) hash else hash.uppercase())
                        .put("name", "Ubuntu <em>Linux</em>")
                        .put("size", 1048576)
                        .put("lastUpdateTime", 1700000000)
                )
            }
            server.enqueue(
                MockResponse().setBody(JSONObject().put("code", 200).put("data", data).toString())
            )
            val transport =
                OkHttpClient.Builder()
                    .cookieJar(
                        object : CookieJar {
                            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {}

                            override fun loadForRequest(url: HttpUrl) =
                                listOf(
                                    Cookie.Builder()
                                        .name("SEID")
                                        .value("must-not-leak")
                                        .domain(url.host)
                                        .build()
                                )
                        }
                    )
                    .build()
            val repo =
                MagnetSearchRepository(
                    mapOf(MagnetSource.BTSOW to listOf(server.url("/").toString())),
                    transport,
                )
            val result = repo.search(MagnetSource.BTSOW, "Ubuntu Linux", 2)
            assertEquals("Ubuntu Linux", result.items.single().title)
            assertEquals(hash, result.items.single().hash)
            assertTrue(result.hasNext)
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/bts/data/api/search", request.path)
            assertNull(request.getHeader("Cookie"))
            val args = JSONArray(request.body.readUtf8())
            assertEquals("Ubuntu Linux", args.getJSONObject(0).getString("search"))
            assertEquals(30, args.getInt(1))
            assertEquals(2, args.getInt(2))
        }
    }

    @Test
    fun nyaaSkipsCommentLinkAndParsesSeedsAndNextPage() {
        val html =
            """<table class="torrent-list"><tbody><tr>
            <td></td><td><a class="comments" href="/view/123#comments">2</a><a title="Open Movie" href="/view/123">Open</a></td>
            <td><a href="$magnet">magnet</a></td><td>1.5 GiB</td><td data-timestamp="1700000000">2023-11-14</td><td>12</td><td>1</td><td>300</td>
            </tr></tbody></table><ul class="pagination"><li><a href="/?p=2">2</a></li></ul>"""
        val result = MagnetParsers.nyaa(html, "https://nyaa.si/?q=open", 1)
        assertEquals("Open Movie", result.items.single().title)
        assertEquals(12, result.items.single().seeders)
        assertEquals("1.5 GiB", result.items.single().size)
        assertTrue(result.hasNext)
        assertFalse(MagnetParsers.nyaa(html, "https://nyaa.si/", 2).hasNext)
    }

    @Test
    fun verificationPagesAndBrokenJsonAreFailuresButEmptySearchIsValid() {
        assertThrows(IOException::class.java) { MagnetParsers.btsow("<html>verify</html>", 1) }
        assertThrows(IOException::class.java) { MagnetParsers.btsow("{\"code\":200}", 1) }
        assertThrows(IOException::class.java) {
            MagnetParsers.nyaa("<html>verify</html>", "https://nyaa.si/", 1)
        }
        assertTrue(MagnetParsers.btsow("{\"code\":200,\"data\":[]}", 1).items.isEmpty())
        assertTrue(
            MagnetParsers.nyaa(
                    "<table class=torrent-list><tbody></tbody></table>",
                    "https://nyaa.si/",
                    1,
                )
                .items
                .isEmpty()
        )
    }

    @Test
    fun cilimaoFallsBackDecodesSearchAndResolvesDetails() = runBlocking {
        MockWebServer().use { primary ->
            MockWebServer().use { backup ->
                primary.dispatcher =
                    object : okhttp3.mockwebserver.Dispatcher() {
                        override fun dispatch(request: RecordedRequest) =
                            MockResponse().setResponseCode(503)
                    }
                val search =
                    """<ul id="Search_list_wrapper"><li><a class="SearchListTitle_result_title" href="/information/123">Ubuntu + Linux</a>
                <div class="Search_list_info">文件大小： 2 GB 创建时间： 2024-01-01</div></li></ul>
                <ul class="pagination"><li><a href="/search?p=2">2</a></li></ul>"""
                val encoded =
                    Base64.getEncoder()
                        .encodeToString(
                            URLEncoder.encode(search, "UTF-8").replace("+", "%20").toByteArray()
                        )
                backup.dispatcher =
                    object : okhttp3.mockwebserver.Dispatcher() {
                        override fun dispatch(request: RecordedRequest) =
                            MockResponse()
                                .setBody(
                                    if (request.path!!.startsWith("/search"))
                                        "<script>window.atob(\"$encoded\")</script>"
                                    else "<a id=down-url href=\"$magnet\">link</a>"
                                )
                    }
                val repo =
                    MagnetSearchRepository(
                        mapOf(
                            MagnetSource.CILIMAO to
                                listOf(primary.url("/").toString(), backup.url("/").toString())
                        )
                    )
                val result = repo.search(MagnetSource.CILIMAO, "Ubuntu + Linux")
                assertEquals("Ubuntu + Linux", result.items.single().title)
                assertEquals(magnet, result.items.single().magnet)
                assertEquals("2 GB", result.items.single().size)
                assertTrue(result.hasNext)
                val request = backup.takeRequest()
                assertEquals(
                    "Ubuntu + Linux",
                    String(
                        Base64.getUrlDecoder().decode(request.requestUrl!!.queryParameter("word"))
                    ),
                )
            }
        }
    }

    @Test
    fun crossOriginRedirectsAreRejected() = runBlocking {
        MockWebServer().use { source ->
            MockWebServer().use { unrelated ->
                source.enqueue(
                    MockResponse()
                        .setResponseCode(302)
                        .setHeader("Location", unrelated.url("/private"))
                )
                val repo =
                    MagnetSearchRepository(
                        mapOf(MagnetSource.NYAA to listOf(source.url("/").toString()))
                    )
                var failed = false
                try {
                    repo.search(MagnetSource.NYAA, "Ubuntu")
                } catch (_: IOException) {
                    failed = true
                }
                assertTrue(failed)
                assertNull(unrelated.takeRequest(100, TimeUnit.MILLISECONDS))
            }
        }
    }

    @Test
    fun cancellationClosesSlowSearchPromptly() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val repo =
                MagnetSearchRepository(
                    mapOf(MagnetSource.BTSOW to listOf(server.url("/").toString()))
                )
            val task = async(Dispatchers.Default) { repo.search(MagnetSource.BTSOW, "Ubuntu") }
            assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            withTimeout(2000) { task.cancelAndJoin() }
            assertTrue(task.isCancelled)
        }
    }
}
