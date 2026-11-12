package dev.jianpan

import dev.jianpan.core.*
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class PlaybackResolverTest {
    @Test
    fun deniedOriginalFallsBackToValidatedHlsWithMatchingHeaders() {
        val server = MockWebServer()
        repeat(5) { server.enqueue(MockResponse().setResponseCode(403)) }
        server.enqueue(
            MockResponse().setBody("#EXTM3U\n#EXT-X-TARGETDURATION:5\n#EXTINF:5,\nseg.ts\n")
        )
        server.start()
        val routes = listOf(PlaybackRoute.ORIGINAL, PlaybackRoute.WEB_HLS)
        val result =
            PlaybackResolver(OkHttpClient()).resolve(routes) { r ->
                if (r == PlaybackRoute.ORIGINAL) MediaSource(server.url("/original").toString())
                else
                    MediaSource(
                        server.url("/playlist").toString(),
                        "application/x-mpegURL",
                        PanApi.DESKTOP_UA,
                    )
            }
        assertEquals(1, result.index)
        assertTrue(result.failures.single().contains("HTTP 403"))
        assertEquals("bytes=0-4095", server.takeRequest().getHeader("Range"))
        repeat(4) { server.takeRequest() }
        val hls = server.takeRequest()
        assertNull(hls.getHeader("Range"))
        assertEquals(PanApi.DESKTOP_UA, hls.getHeader("User-Agent"))
        assertEquals(PanApi.MEDIA_REFERER, hls.getHeader("Referer"))
        server.shutdown()
    }

    @Test
    fun jsonAndLoginHtmlAreNotAcceptedAsVideo() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("{\"errno\":-6}"))
        server.enqueue(MockResponse().setBody("<html>login</html>"))
        server.start()
        val error =
            assertThrows(IOException::class.java) {
                PlaybackResolver(OkHttpClient()).resolve(
                    listOf(PlaybackRoute.ORIGINAL, PlaybackRoute.VIDEO)
                ) {
                    MediaSource(server.url("/video").toString())
                }
            }
        assertTrue(error.message!!.contains("登录已失效"))
        assertTrue(error.message!!.contains("登录或验证页面"))
        server.shutdown()
    }

    @Test
    fun invalidHlsIsRejectedAndAttemptsAreBounded() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("just a text file"))
        server.start()
        assertThrows(IOException::class.java) {
            PlaybackResolver(OkHttpClient()).resolve(listOf(PlaybackRoute.WEB_HLS)) {
                MediaSource(server.url("/fake.m3u8").toString(), "application/x-mpegURL")
            }
        }
        assertEquals(1, server.requestCount)
        server.shutdown()
    }

    @Test
    fun signedWebDownloadUsesPostWithFreshSignature() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setBody("""{"errno":0,"result":{"sign1":"abc","sign3":"key","timestamp":1234}}""")
        )
        server.enqueue(MockResponse().setBody("""{"errno":0,"result":{"bdstoken":"token"}}"""))
        server.enqueue(
            MockResponse()
                .setBody("""{"errno":0,"dlink":[{"dlink":"https://d.pcs.baidu.com/video"}]}""")
        )
        server.start()
        val source =
            PanApi(OkHttpClient(), server.url("/").toString())
                .playbackSource(Node(1, "/视频.mp4", "视频.mp4", false), PlaybackRoute.WEB_DOWNLOAD)
        assertEquals("https://d.pcs.baidu.com/video", source.url)
        server.takeRequest()
        server.takeRequest()
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        val body = java.net.URLDecoder.decode(req.body.readUtf8(), "UTF-8")
        assertTrue(body.contains("sign=" + PanApi.webSign("key", "abc")))
        assertTrue(body.contains("fidlist=[1]"))
        assertTrue(body.contains("timestamp=1234"))
        server.shutdown()
    }
}
