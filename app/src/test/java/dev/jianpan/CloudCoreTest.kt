package dev.jianpan

import dev.jianpan.core.*
import dev.jianpan.transfer.DownloadEngine
import java.io.File
import java.nio.file.Files
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class CloudCoreTest {
    @Test
    fun shareLinkAcceptsUrlPasswordAndText() {
        val a = ShareLink.parse("看这里 https://pan.baidu.com/s/1Ab_C-d?pwd=A1b2")
        assertEquals("1Ab_C-d", a.shortId)
        assertEquals("A1b2", a.password)
        assertEquals("https://pan.baidu.com/s/1Ab_C-d", a.url)
        val b = ShareLink.parse("https://yun.baidu.com/s/abc123 提取码：z9x8")
        assertEquals("1abc123", b.shortId)
        assertEquals("z9x8", b.password)
    }

    @Test
    fun generatedSharePasswordsAreAlphanumeric() {
        val codes = List(200) { PanApi.randomSharePassword() }
        codes.forEach { assertTrue(it, it.matches(Regex("[a-z0-9]{4}"))) }
        assertTrue("提取码应包含字母", codes.any { c -> c.any { it.isLetter() } })
    }

    @Test
    fun pathsRejectTraversalAndInvalidNames() {
        assertEquals("/电影/1.mp4", childPath("/电影", "1.mp4"))
        assertEquals("/", parentPath("/文件夹"))
        assertThrows(IllegalArgumentException::class.java) { cloudPath("/a/../b") }
        assertThrows(IllegalArgumentException::class.java) { validName("a/b") }
    }

    @Test
    fun signIsDeterministic() {
        assertEquals(PanApi.webSign("key", "hello"), PanApi.webSign("key", "hello"))
        assertNotEquals(PanApi.webSign("key", "hello"), PanApi.webSign("key", "world"))
    }

    @Test
    fun downloadResumesOnly206AndVerifiesBytes() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("abcdef"))
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 3-5/6")
                .setBody("def")
        )
        server.start()
        val dir = Files.createTempDirectory("jianpan").toFile()
        val f = File(dir, "a.part")
        f.writeText("abc")
        DownloadEngine(okhttp3.OkHttpClient()).download(
            MediaSource(server.url("/file").toString()),
            f,
            6,
            "",
            "",
        ) { _, _, _ ->
        }
        assertEquals("abcdef", f.readText())
        assertEquals("bytes=3-", server.takeRequest().getHeader("Range"))
        server.shutdown()
    }
}
