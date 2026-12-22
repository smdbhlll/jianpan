package dev.jianpan

import dev.jianpan.core.*
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class PlaybackProgressTest {
    private val file =
        Node(42, "/42", "movie.mp4", false, 100, provider = "115", pickCode = "pick42")

    private fun api(server: MockWebServer) =
        Pan115Api(
            OkHttpClient(),
            Pan115Api.Endpoints(web = server.url("/").toString().trimEnd('/')),
        )

    @Test
    fun officialWebHistoryReadsSecondsAndTimestamp() {
        MockWebServer().use { s ->
            s.enqueue(
                MockResponse()
                    .setBody(
                        """{"state":true,"data":{"time":"123","update_time":1700000000,"watch_end":1,"pick_code":"pick42","file_id":"42"}}"""
                    )
            )
            assertEquals(
                RemotePlaybackProgress(123000, 1700000000000, true),
                api(s).playbackProgress(file),
            )
            val r = s.takeRequest()
            assertEquals("GET", r.method)
            assertEquals("/files/history", r.requestUrl!!.encodedPath)
            assertEquals("pick42", r.requestUrl!!.queryParameter("pick_code"))
            assertEquals("one", r.requestUrl!!.queryParameter("fetch"))
            assertEquals("1", r.requestUrl!!.queryParameter("category"))
        }
    }

    @Test
    fun officialWebHistoryWritesFormAndRequiresAcknowledgement() {
        MockWebServer().use { s ->
            s.enqueue(MockResponse().setBody("""{"state":true}"""))
            assertTrue(api(s).savePlaybackProgress(file, 123, true))
            val r = s.takeRequest()
            assertEquals("POST", r.method)
            assertEquals("/files/history", r.requestUrl!!.encodedPath)
            assertEquals(
                "pick_code=pick42&op=update&category=1&time=123&watch_end=1",
                r.body.readUtf8(),
            )
            for (body in listOf("{}", """{"state":false,"errno":99}""", "<html>login</html>")) {
                s.enqueue(MockResponse().setBody(body))
                val expected: Class<out Throwable> =
                    if (body.contains("errno")) PanException::class.java
                    else IOException::class.java
                assertThrows(expected) {
                    api(s).savePlaybackProgress(file, 12, false)
                }
            }
        }
    }

    @Test
    fun invalidOrUnrelatedHistoryCannotSeekAnotherFile() {
        MockWebServer().use { s ->
            for (data in
                listOf(
                    "{}",
                    "[]",
                    """{"time":-1}""",
                    """{"time":9223372036854775807}""",
                    """{"time":12,"pick_code":"other"}""",
                    """{"time":12,"file_id":"43"}""",
                )) {
                s.enqueue(MockResponse().setBody("""{"state":true,"data":$data}"""))
                assertNull(api(s).playbackProgress(file))
            }
            s.enqueue(MockResponse().setBody("""{"data":{"time":20}}"""))
            assertThrows(IOException::class.java) { api(s).playbackProgress(file) }
        }
    }

    @Test
    fun unsupportedFilesDoNotContactHistoryEndpoint() {
        MockWebServer().use { s ->
            assertNull(api(s).playbackProgress(file.copy(pickCode = "")))
            assertFalse(api(s).savePlaybackProgress(file.copy(name = "note.txt"), 10, false))
            assertEquals(0, s.requestCount)
        }
    }

    @Test
    fun identitySurvivesRenameAndIsolatesAccountsProvidersAndReplacement() {
        val key = playbackProgressKey("user", file)
        assertEquals(
            key,
            playbackProgressKey("user", file.copy(path = "/new/42", name = "renamed.mp4")),
        )
        assertNotEquals(key, playbackProgressKey("other", file))
        assertNotEquals(key, playbackProgressKey("user", file.copy(provider = "baidu")))
        assertNotEquals(key, playbackProgressKey("user", file.copy(size = 101)))
    }

    @Test
    fun pendingLocalProgressWinsUnlessRemoteIsKnownNewer() {
        val local = PlaybackProgress(45000, 90000, 1000, pendingSync = true)
        assertEquals(local, mergePlaybackProgress(local, RemotePlaybackProgress(10000), 2000))
        assertEquals(local, mergePlaybackProgress(local, RemotePlaybackProgress(10000, 999), 2000))
        assertEquals(
            10000L,
            mergePlaybackProgress(local, RemotePlaybackProgress(10000, 1001), 2000)!!.positionMs,
        )
        assertEquals(local, mergePlaybackProgress(local, null, 2000))
    }

    @Test
    fun syncedLocalAcceptsRemoteWithoutTimestampAndCompletedRestarts() {
        val local = PlaybackProgress(45000, 90000, 1000)
        val result = mergePlaybackProgress(local, RemotePlaybackProgress(10000), 2000)!!
        assertEquals(10000L, result.resumePosition())
        assertFalse(result.pendingSync)
        assertEquals(0L, result.copy(completed = true).resumePosition())
        assertEquals(0L, local.copy(positionMs = 89000).resumePosition())
    }

    @Test
    fun hintsStayWithinQualityAccountAndExtension() {
        val hints = PlaybackHints()
        val baidu = file.copy(provider = "baidu")
        hints.remember("user", baidu, PlaybackRoute.VIDEO, "accepted")
        assertEquals(PlaybackRoute.VIDEO, hints.order("user", baidu, false).first())
        assertEquals("accepted", hints.userAgent("user", baidu, PlaybackRoute.VIDEO))
        assertEquals(PlaybackRoute.WEB_HLS, hints.order("user", baidu, true).first())
        assertEquals(PlaybackRoute.ORIGINAL, hints.order("other", baidu, false).first())
        assertEquals(
            PlaybackRoute.ORIGINAL,
            hints.order("user", baidu.copy(name = "x.mkv"), false).first(),
        )
        hints.remember("user", baidu, PlaybackRoute.WEB_HLS, "accepted")
        assertEquals(PlaybackRoute.ORIGINAL, hints.order("user", baidu, false).first())
        hints.forget("user", baidu)
        assertNull(hints.userAgent("user", baidu, PlaybackRoute.WEB_HLS))
    }
}
