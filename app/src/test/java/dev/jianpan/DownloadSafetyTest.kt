package dev.jianpan

import dev.jianpan.core.MediaSource
import dev.jianpan.transfer.DownloadEngine
import java.io.File
import java.nio.file.Files
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class DownloadSafetyTest {
    @Test
    fun whitespaceAtStartOfDocumentIsPreserved() {
        val text = " ".repeat(4096) + "正文"
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(text))
            val dir = Files.createTempDirectory("document").toFile()
            try {
                val file = File(dir, "document.txt")
                DownloadEngine(OkHttpClient()).download(
                    MediaSource(server.url("/document").toString()), file, text.toByteArray().size.toLong(),
                ) { _, _, _ -> }
                assertEquals(text, file.readText())
            } finally {
                dir.deleteRecursively()
            }
        }
    }

    @Test
    fun ignoredRangeStartsFromZero() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("abcdef"))
        server.start()
        val f = File(Files.createTempDirectory("download").toFile(), "part")
        f.writeText("abc")
        DownloadEngine(OkHttpClient()).download(
            MediaSource(server.url("/file").toString()),
            f,
            6,
        ) { _, _, _ ->
        }
        assertEquals("abcdef", f.readText())
        assertEquals("bytes=3-", server.takeRequest().getHeader("Range"))
        server.shutdown()
    }

    @Test
    fun wrongRangeDoesNotCorruptExistingPart() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 1-3/6")
                .setBody("def")
        )
        server.start()
        val f = File(Files.createTempDirectory("download").toFile(), "part")
        f.writeText("abc")
        assertThrows(IllegalArgumentException::class.java) {
            DownloadEngine(OkHttpClient()).download(
                MediaSource(server.url("/file").toString()),
                f,
                6,
            ) { _, _, _ ->
            }
        }
        assertEquals("abc", f.readText())
        server.shutdown()
    }

    @Test
    fun invalidChecksumDeletesCorruptFile() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("abcdef"))
        server.start()
        val f = File(Files.createTempDirectory("download").toFile(), "part")
        assertThrows(java.io.IOException::class.java) {
            DownloadEngine(OkHttpClient()).download(
                MediaSource(server.url("/file").toString()),
                f,
                6,
                "00000000000000000000000000000000",
            ) { _, _, _ ->
            }
        }
        assertFalse(f.exists())
        server.shutdown()
    }

    @Test
    fun htmlLoginIsNeverSavedAsDownloadedFile() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/html").setBody("<html>Login</html>")
        )
        server.start()
        val f = File(Files.createTempDirectory("download").toFile(), "part")
        assertThrows(java.io.IOException::class.java) {
            DownloadEngine(OkHttpClient()).download(
                MediaSource(server.url("/file").toString()),
                f,
                0,
            ) { _, _, _ ->
            }
        }
        assertFalse(f.exists())
        server.shutdown()
    }
}
