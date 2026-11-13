package dev.jianpan

import android.content.ComponentName
import android.content.Intent
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.google.common.util.concurrent.ListenableFuture
import dev.jianpan.core.*
import dev.jianpan.playback.PlaybackService
import dev.jianpan.playback.PlayerActivity
import dev.jianpan.transfer.*
import java.io.File
import java.net.InetAddress
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.*
import okhttp3.mockwebserver.*
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Real HTTPS + Media3 requests against an instrumented server, no production test switches. */
@RunWith(AndroidJUnit4::class)
class RemotePlaybackTest {
    @org.junit.Before
    fun selectBaiduProfile() {
        val context =
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val cloud = context.applicationContext as CloudApp
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
            cloud.ensureProvider(dev.jianpan.core.CloudProvider.BAIDU)
        }
    }

    @Before
    fun configureUiWaits() {
        Configurator.getInstance().waitForIdleTimeout = 500
    }

    private val ins = InstrumentationRegistry.getInstrumentation()
    private val context
        get() = ins.targetContext

    private val device
        get() = UiDevice.getInstance(ins)

    private fun await(text: String) =
        device.wait(Until.findObject(By.text(text)), 20000) ?: throw AssertionError("未显示：$text")

    private fun connect(): MediaController {
        lateinit var future: ListenableFuture<MediaController>
        ins.runOnMainSync {
            future =
                MediaController.Builder(
                        context,
                        SessionToken(context, ComponentName(context, PlaybackService::class.java)),
                    )
                    .buildAsync()
        }
        return future.get(15, TimeUnit.SECONDS)
    }

    @Test fun deniedOriginalAndPlaybackHttpErrorRecoverThroughHttpsHls() = runScenario(false)

    @Test fun originalPlaybackAndWorkerDownloadUseAcceptedHeaders() = runScenario(true)

    private fun runScenario(originalAvailable: Boolean) {
        val app = context.applicationContext as CloudApp
        val originalHttp = app.http
        val originalApi = app.api
        val cert =
            HeldCertificate.Builder()
                .commonName("test")
                .addSubjectAlternativeName("pan.baidu.com")
                .build()
        val serverCert = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val clientCert =
            HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val server = MockWebServer()
        server.useHttps(serverCert.sslSocketFactory(), false)
        val seen = CopyOnWriteArrayList<RecordedRequest>()
        val videoProbes = AtomicInteger()
        val video = ins.context.assets.open("landscape.mp4").use { it.readBytes() }
        val segment = ins.context.assets.open("stream.ts").use { it.readBytes() }
        var base = ""
        server.dispatcher =
            object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    seen.add(request)
                    return when (request.requestUrl!!.encodedPath) {
                        "/api/filemetas" ->
                            json("""{"errno":0,"info":[{"dlink":"$base/denied"}]}""")
                        "/denied" ->
                            if (
                                originalAvailable &&
                                    request.getHeader("User-Agent") == "pan.baidu.com"
                            )
                                MockResponse()
                                    .setResponseCode(302)
                                    .setHeader("Location", "$base/original.mp4")
                            else MockResponse().setResponseCode(403)
                        "/original.mp4" ->
                            if (request.getHeader("User-Agent") == "pan.baidu.com")
                                MockResponse()
                                    .setHeader("Content-Type", "video/mp4")
                                    .setBody(Buffer().write(video))
                            else MockResponse().setResponseCode(403)
                        "/api/mediainfo" ->
                            json("""{"errno":0,"info":{"dlink":"$base/expires.mp4"}}""")
                        "/expires.mp4" ->
                            if (videoProbes.getAndIncrement() == 0)
                                MockResponse()
                                    .setBody(Buffer().write(video))
                                    .setHeader("Content-Type", "video/mp4")
                            else MockResponse().setResponseCode(403)
                        "/api/gettemplatevariable" ->
                            json(
                                """{"errno":0,"result":{"bdstoken":"fixture","sign1":"abc","sign3":"key","timestamp":123}}"""
                            )
                        "/api/download" -> MockResponse().setResponseCode(403)
                        "/api/streaming" ->
                            MockResponse()
                                .setHeader("Content-Type", "application/vnd.apple.mpegurl")
                                .setBody(
                                    "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:12\n#EXT-X-MEDIA-SEQUENCE:0\n#EXTINF:12,\n$base/segment.ts\n#EXT-X-ENDLIST\n"
                                )
                        "/segment.ts" ->
                            MockResponse()
                                .setHeader("Content-Type", "video/mp2t")
                                .setBody(Buffer().write(segment))
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
        server.start()
        base = server.url("/").newBuilder().host("pan.baidu.com").build().toString().trimEnd('/')
        val http =
            OkHttpClient.Builder()
                .sslSocketFactory(clientCert.sslSocketFactory(), clientCert.trustManager)
                .dns(
                    object : Dns {
                        override fun lookup(hostname: String) =
                            listOf(InetAddress.getByName("127.0.0.1"))
                    }
                )
                .cookieJar(
                    object : CookieJar {
                        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {}

                        override fun loadForRequest(url: HttpUrl) =
                            listOf(
                                Cookie.Builder()
                                    .name("BDUSS")
                                    .value("test-session-only")
                                    .domain("baidu.com")
                                    .secure()
                                    .path("/")
                                    .build()
                            )
                    }
                )
                .build()
        fun replace(name: String, value: Any) {
            app.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(app, value)
        }
        replace("http", http)
        replace("api", PanApi(http, base, base))
        var scenario: ActivityScenario<PlayerActivity>? = null
        var controller: MediaController? = null
        try {
            scenario =
                ActivityScenario.launch(
                    Intent(context, PlayerActivity::class.java)
                        .putExtra(
                            "node",
                            Node(
                                    1,
                                    "/remote.mp4",
                                    "远程播放测试.mp4",
                                    false,
                                    video.size.toLong(),
                                    category = 1,
                                )
                                .json()
                                .toString(),
                        )
                        .putExtra("title", "远程播放测试.mp4")
                )
            device.wait(Until.hasObject(By.res(context.packageName, "cloud_player")), 20000)
            controller = connect()
            var ready = false
            val until = System.currentTimeMillis() + 45000
            while (!ready && System.currentTimeMillis() < until) {
                ins.runOnMainSync {
                    ready = controller!!.isPlaying && controller!!.videoSize.width == 640
                }
                if (!ready) Thread.sleep(100)
            }
            assertTrue("应实际解码选定线路", ready)
            if (originalAvailable) {
                ins.runOnMainSync {
                    assertTrue(controller!!.currentMediaItem!!.mediaId.endsWith("ORIGINAL"))
                }
                assertFalse(
                    "原画可用时不能请求转码",
                    seen.any { it.requestUrl!!.encodedPath == "/api/streaming" },
                )
                val accepted = seen.filter { it.requestUrl!!.encodedPath == "/original.mp4" }
                assertTrue(accepted.size >= 2)
                accepted.forEach {
                    assertEquals("pan.baidu.com", it.getHeader("User-Agent"))
                    assertEquals(PanApi.MEDIA_REFERER, it.getHeader("Referer"))
                    assertTrue(it.getHeader("Cookie").orEmpty().contains("BDUSS=test-session-only"))
                }
                // Run the actual foreground worker, not just a simulated download button.
                app.session.importCookie("BDUSS=test-session-only")
                app.session.bindAccount("https-fixture")
                val target = File(context.cacheDir, "worker-original.mp4")
                val md5 =
                    MessageDigest.getInstance("MD5").digest(video).joinToString("") {
                        "%02x".format(it)
                    }
                val task =
                    Transfer(
                        upload = false,
                        node =
                            Node(
                                8,
                                "/remote.mp4",
                                "remote.mp4",
                                false,
                                video.size.toLong(),
                                category = 1,
                                md5 = md5,
                            ),
                        local = target.absolutePath,
                        owner = app.session.accountId(),
                    )
                app.transfers.add(task)
                try {
                    TransferWorker.enqueue(context, app.transfers, task.id)
                    val deadline = System.currentTimeMillis() + 30000
                    while (
                        app.transfers.get(task.id)?.status !in setOf(DONE, ERROR) &&
                            System.currentTimeMillis() < deadline
                    ) Thread.sleep(100)
                    val final = app.transfers.get(task.id)!!
                    assertEquals("下载失败：${final.error}", DONE, final.status)
                    assertArrayEquals(video, target.readBytes())
                } finally {
                    app.transfers.remove(task.id)
                    target.delete()
                    app.session.clear()
                }
            } else {
                assertTrue("测试预检成功后的播放403", videoProbes.get() >= 2)
                val streamRequests = seen.filter {
                    it.requestUrl!!.encodedPath in setOf("/api/streaming", "/segment.ts")
                }
                assertTrue(streamRequests.any { it.requestUrl!!.encodedPath == "/segment.ts" })
                streamRequests.forEach {
                    assertEquals(PanApi.DESKTOP_UA, it.getHeader("User-Agent"))
                    assertEquals(PanApi.MEDIA_REFERER, it.getHeader("Referer"))
                    assertTrue(it.getHeader("Cookie").orEmpty().contains("BDUSS=test-session-only"))
                }
                ins.runOnMainSync {
                    assertTrue(controller!!.currentMediaItem!!.mediaId.endsWith("WEB_HLS"))
                }
                scenario!!.onActivity {
                    it.findViewById<androidx.media3.ui.PlayerView>(R.id.cloud_player).apply {
                        controllerShowTimeoutMs = 0
                        showController()
                    }
                }
                (device.wait(Until.findObject(By.desc("画质与线路")), 5000) ?: error("未显示控件：画质与线路"))
                    .click()
                await("画质与线路")
                await("仅原画")
                device.executeShellCommand("screencap -p /data/local/tmp/player-quality.png")
                device.pressBack()
                scenario!!.onActivity {
                    it.findViewById<androidx.media3.ui.PlayerView>(R.id.cloud_player).apply {
                        controllerShowTimeoutMs = 0
                        showController()
                    }
                }
                (device.wait(Until.findObject(By.desc("画质与线路")), 5000) ?: error("未显示控件：画质与线路"))
                    .click()
                val hlsCount = seen.count { it.requestUrl!!.encodedPath == "/api/streaming" }
                await("仅原画").click()
                await("播放提示")
                assertEquals(
                    "仅原画失败后不可静默降级",
                    hlsCount,
                    seen.count { it.requestUrl!!.encodedPath == "/api/streaming" },
                )
                await("关闭").click()
            }
            scenario!!.onActivity {
                it.findViewById<androidx.media3.ui.PlayerView>(R.id.cloud_player).apply {
                    controllerShowTimeoutMs = 0
                    showController()
                }
            }
            device.wait(Until.hasObject(By.desc("后台播放")), 5000)
            device.executeShellCommand(
                "screencap -p /data/local/tmp/" +
                    if (originalAvailable) "player-original.png" else "player-hls.png"
            )
        } finally {
            ins.runOnMainSync {
                controller?.stop()
                controller?.release()
            }
            scenario?.close()
            context.stopService(Intent(context, PlaybackService::class.java))
            replace("http", originalHttp)
            replace("api", originalApi)
            server.shutdown()
        }
    }

    private fun json(value: String) =
        MockResponse().setHeader("Content-Type", "application/json").setBody(value)
}
