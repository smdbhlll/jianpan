package dev.jianpan

import dev.jianpan.core.*
import dev.jianpan.transfer.DownloadEngine
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test

class OriginalAccessTest {
    @Test
    fun playbackReusesValidatedCdnAndAvoidsSecondRedirect() {
        MockWebServer().use { server ->
            val seen = java.util.concurrent.CopyOnWriteArrayList<RecordedRequest>()
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(r: RecordedRequest): MockResponse {
                        seen.add(r)
                        return if (r.path == "/original")
                            MockResponse().setResponseCode(302).setHeader("Location", "/cdn")
                        else
                            MockResponse()
                                .setHeader("Content-Type", "video/mp4")
                                .setBody("media-payload")
                    }
                }
            val http = OkHttpClient()
            val source =
                MediaSource(
                    server.url("/original").toString(),
                    userAgent = "accepted",
                    referer = "https://pan.baidu.com/disk/main",
                )
            val accepted = OriginalAccess(http).prepare(source, reuseRedirect = true)
            assertEquals(server.url("/cdn").toString(), accepted.url)
            http.newCall(okhttp3.Request.Builder().mediaSource(accepted).build()).execute().use {
                assertEquals("media-payload", it.body!!.string())
            }
            assertEquals(3, seen.size)
            assertEquals(1, seen.count { it.path == "/original" })
            assertEquals("bytes=0-4095", seen.first().getHeader("Range"))
            seen.forEach {
                assertEquals("accepted", it.getHeader("User-Agent"))
                assertEquals(source.referer, it.getHeader("Referer"))
            }
        }
    }

    @Test
    fun originalProfileSurvivesProbeRedirectAndDownloadResume() {
        val server = MockWebServer()
        val headers = mutableListOf<RecordedRequest>()
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(r: RecordedRequest): MockResponse {
                    headers.add(r)
                    if (r.getHeader("User-Agent") != "pan.baidu.com")
                        return MockResponse().setResponseCode(403)
                    if (r.path == "/original")
                        return MockResponse().setResponseCode(302).setHeader("Location", "/cdn")
                    return when (r.getHeader("Range")) {
                        "bytes=3-" ->
                            MockResponse()
                                .setResponseCode(206)
                                .setHeader("Content-Range", "bytes 3-5/6")
                                .setBody("def")
                        else -> MockResponse().setBody("abcdef")
                    }
                }
            }
        server.start()
        try {
            val http = OkHttpClient()
            val source =
                OriginalAccess(http)
                    .prepare(
                        MediaSource(
                            server.url("/original").toString(),
                            userAgent = "wrong",
                            referer = "https://pan.baidu.com/disk/main",
                        ),
                        6,
                    )
            assertEquals("pan.baidu.com", source.userAgent)
            val part =
                File(Files.createTempDirectory("headers").toFile(), "part").apply {
                    writeText("abc")
                }
            DownloadEngine(http).download(source, part, 6, "e80b5017098950fc58aad83c8c14978e") {
                _,
                _,
                _ ->
            }
            assertEquals("abcdef", part.readText())
            assertEquals(2, headers.count { it.getHeader("Range") == "bytes=3-" })
            headers.forEach { assertEquals(source.referer, it.getHeader("Referer")) }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun expiredDownloadIsRefreshedOnceAndResumes() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(403))
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 3-5/6")
                .setBody("def")
        )
        server.start()
        try {
            val count = AtomicInteger()
            val part =
                File(Files.createTempDirectory("refresh").toFile(), "part").apply {
                    writeText("abc")
                }
            DownloadEngine(OkHttpClient()).downloadResolved(
                {
                    MediaSource(
                        server.url("/fresh${count.incrementAndGet()}").toString(),
                        userAgent = "netdisk",
                    )
                },
                part,
                6,
            ) { _, _, _ ->
            }
            assertEquals(2, count.get())
            assertEquals("abcdef", part.readText())
            assertEquals("/fresh1", server.takeRequest().path)
            assertEquals("/fresh2", server.takeRequest().path)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun originalOnlyNeverRequestsTranscodeAndRejectsSuccessJson() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("{\"errno\":0}"))
        server.start()
        try {
            assertThrows(IOException::class.java) {
                PlaybackResolver(OkHttpClient()).resolve(listOf(PlaybackRoute.ORIGINAL)) {
                    MediaSource(server.url("/original").toString())
                }
            }
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun pcsLocateReturnsUnencryptedOriginalAndUsesClientProfile() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setBody(
                    """{"urls":[{"url":"https://d.pcs.baidu.com/locked","encrypt":1},{"url":"https://d.pcs.baidu.com/original","encrypt":0}]}"""
                )
        )
        server.start()
        try {
            val source =
                PanApi(OkHttpClient(), server.url("/").toString(), server.url("/").toString())
                    .playbackSource(Node(8, "/测试.mp4", "测试.mp4", false), PlaybackRoute.PCS_ORIGINAL)
            assertEquals("https://d.pcs.baidu.com/original", source.url)
            assertEquals(PanApi.CLIENT_UA, source.userAgent)
            val req = server.takeRequest()
            assertEquals("POST", req.method)
            assertEquals("locatedownload", req.requestUrl!!.queryParameter("method"))
            assertEquals("/测试.mp4", req.requestUrl!!.queryParameter("path"))
            assertEquals(PanApi.CLIENT_UA, req.getHeader("User-Agent"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun legitimateJsonDocumentCanDownload() {
        val text = """{"name":"hello"}"""
        val server = MockWebServer()
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(text))
        server.start()
        try {
            val part = File(Files.createTempDirectory("jsonfile").toFile(), "part")
            DownloadEngine(OkHttpClient()).download(
                MediaSource(server.url("/doc").toString()),
                part,
                text.toByteArray().size.toLong(),
            ) { _, _, _ ->
            }
            assertEquals(text, part.readText())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun pcsSignatureMatchesPublishedProtocolVector() {
        val params =
            PcsSignature.parameters(
                "test_bduss",
                "10086",
                1571140066,
                "O|1E67351CCE80B2CF48DB511CD77ACD9F",
            )
        assertEquals("b6bb7a6f46899e181baea58798d4fdb889775c2c", params["rand"])
    }
}
