package dev.jianpan

import dev.jianpan.core.MediaSource
import dev.jianpan.core.Node
import dev.jianpan.core.OriginalAccess
import dev.jianpan.core.PanApi
import dev.jianpan.core.PanException
import dev.jianpan.transfer.DownloadEngine
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Random
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.system.measureTimeMillis
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class BaiduRangeDownloadTest {
    private val bytes = ByteArray(9 * 1024 * 1024 + 37).also { Random(42).nextBytes(it) }
    private val size = bytes.size.toLong()
    private val md5 =
        MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
    private val tag = "\"version-1\""
    private val client = OkHttpClient()

    @Test
    fun webSecurityChallengeStopsDownloadResolution() {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) =
                    MockResponse().setBody("""{"errno":8001}""")
            }
            val base = server.url("/").toString()
            val error = assertThrows(PanException::class.java) {
                OriginalAccess(client).resolve(
                    PanApi(client, base, base),
                    Node(1, "/download.bin", "download.bin", false),
                    forTransfer = true,
                )
            }
            assertEquals(8001, error.code)
            assertEquals(1, server.requestCount)
            assertEquals("/api/gettemplatevariable", server.takeRequest().requestUrl!!.encodedPath)
        }
    }

    private fun response(range: String?): MockResponse {
        val first = range?.removePrefix("bytes=")?.substringBefore('-')?.toInt() ?: 0
        val last = range?.substringAfter('-')?.toIntOrNull() ?: bytes.lastIndex
        return MockResponse().apply {
            if (range != null)
                setResponseCode(206).setHeader("Content-Range", "bytes $first-$last/$size")
            setHeader("ETag", tag)
            setBody(Buffer().write(bytes, first, last - first + 1))
        }
    }

    private fun runDownload(
        reply: (RecordedRequest) -> MockResponse,
        test: (MediaSource, File) -> Unit,
    ) {
        MockWebServer().use { server ->
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest) = reply(request)
                }
            val dir = Files.createTempDirectory("bd-range").toFile()
            try {
                val source =
                    OriginalAccess(client)
                        .prepare(
                            MediaSource(server.url("/file").toString()),
                            size,
                            mediaOnly = false,
                            forTransfer = true,
                        )
                test(source, File(dir, "result"))
            } finally {
                dir.deleteRecursively()
            }
        }
    }

    @Test
    fun boundedReadsOverlapAndProduceTheSameFileAsSingleStream() {
        val overlap = CountDownLatch(3)
        runDownload({ request ->
            val range = request.getHeader("Range")
            if (range != null && range != "bytes=0-4095") {
                if (request.getHeader("If-Range") != tag)
                    return@runDownload MockResponse().setResponseCode(412)
                overlap.countDown()
                if (!overlap.await(3, TimeUnit.SECONDS))
                    return@runDownload MockResponse().setResponseCode(408)
            }
            response(range).throttleBody(64 * 1024, 20, TimeUnit.MILLISECONDS)
        }) { source, file ->
            assertEquals(tag, source.downloadRangeEtag)
            val engine = DownloadEngine(client)
            val singleMs = measureTimeMillis {
                engine.download(source.copy(downloadRangeEtag = null), file, size, md5) { _, _, _ ->
                }
            }
            assertArrayEquals(bytes, file.readBytes())
            assertTrue(file.delete())
            val parallelMs = measureTimeMillis {
                engine.download(source, file, size, md5) { _, _, _ -> }
            }
            assertEquals(0L, overlap.count)
            assertArrayEquals(bytes, file.readBytes())
            println(
                "Local per-request throttle 64 KiB / 20 ms, ${size} bytes: single=${singleMs}ms parallel=${parallelMs}ms"
            )
        }
    }

    @Test
    fun ignoredBoundedRangeFallsBackFromLastCommittedByte() {
        val chunk = 1024 * 1024
        val resume = CountDownLatch(1)
        runDownload({ request ->
            val range = request.getHeader("Range")
            when (range) {
                "bytes=${chunk}-" -> {
                    resume.countDown()
                    response(range)
                }
                "bytes=0-4095",
                "bytes=0-${chunk - 1}" -> response(range)
                else -> MockResponse().setResponseCode(200).setBody("ignored range")
            }
        }) { source, file ->
            DownloadEngine(client).download(source, file, size, md5) { _, _, _ -> }
            assertEquals(0L, resume.count)
            assertArrayEquals(bytes, file.readBytes())
        }
    }

    @Test
    fun wrongRangeOrChangedVersionDoesNotAlterResumePrefix() {
        for (badTag in listOf(false, true)) {
            runDownload({ request ->
                val range = request.getHeader("Range")
                response(range).apply {
                    if (range != "bytes=0-4095") {
                        if (badTag) setHeader("ETag", "\"version-2\"")
                        else setHeader("Content-Range", "bytes 0-1048575/$size")
                    }
                }
            }) { source, file ->
                val prefix = bytes.copyOf(123)
                file.writeBytes(prefix)
                assertThrows(IOException::class.java) {
                    DownloadEngine(client).download(source, file, size, etag = tag) { _, _, _ -> }
                }
                assertArrayEquals(prefix, file.readBytes())
            }
        }
    }
}
