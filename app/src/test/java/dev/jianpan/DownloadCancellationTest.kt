package dev.jianpan

import dev.jianpan.core.MediaSource
import dev.jianpan.transfer.DownloadEngine
import java.io.File
import java.io.InterruptedIOException
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test

class DownloadCancellationTest {
    @Test
    fun cancelledResponseMustNotTruncateReplacementDownload() {
        val server = MockWebServer()
        val requested = CountDownLatch(1)
        val release = CountDownLatch(1)
        val active = AtomicBoolean(true)
        val pool = Executors.newSingleThreadExecutor()
        val file = File(Files.createTempDirectory("review-race").toFile(), "payload")
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (request.path == "/old") {
                        requested.countDown()
                        check(release.await(10, TimeUnit.SECONDS))
                    }
                    return MockResponse().setBody("abcdef")
                }
            }
        server.start()
        try {
            val engine = DownloadEngine(OkHttpClient())
            val old =
                pool.submit<Throwable?> {
                    runCatching {
                        engine.download(
                            MediaSource(server.url("/old").toString()),
                            file,
                            6,
                            active = { if (!active.get()) throw InterruptedIOException("paused") },
                        ) { _, _, _ ->
                        }
                    }
                        .exceptionOrNull()
                }
            assertTrue(requested.await(5, TimeUnit.SECONDS))
            active.set(false)
            engine.download(MediaSource(server.url("/new").toString()), file, 6) { _, _, _ -> }
            assertEquals("abcdef", file.readText())
            release.countDown()
            assertTrue(old.get(5, TimeUnit.SECONDS) is InterruptedIOException)
            assertEquals(
                "A stale response must leave the completed replacement intact",
                "abcdef",
                file.readText(),
            )
        } finally {
            release.countDown()
            pool.shutdownNow()
            server.shutdown()
            file.parentFile?.deleteRecursively()
        }
    }
}
