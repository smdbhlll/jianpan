package dev.jianpan

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.view.View
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.Node
import dev.jianpan.core.PanApi
import dev.jianpan.playback.PlaybackService
import dev.jianpan.playback.PlayerActivity
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.*
import okhttp3.mockwebserver.*
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackArtworkTest {
    @org.junit.Before
    fun selectBaiduProfile() {
        val context =
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val cloud = context.applicationContext as CloudApp
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
            cloud.ensureProvider(dev.jianpan.core.CloudProvider.BAIDU)
        }
    }

    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app
        get() = ins.targetContext.applicationContext as CloudApp

    private val device
        get() = UiDevice.getInstance(ins)

    private fun eventually(message: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 15000
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(50)
        }
        assertTrue(message, condition())
    }

    @Test
    fun authenticatedThumbnailUpdatesNotificationWithoutBlockingPlayback() {
        Configurator.getInstance().waitForIdleTimeout = 300
        ins.uiAutomation.grantRuntimePermission(
            app.packageName,
            android.Manifest.permission.POST_NOTIFICATIONS,
        )
        val manager = app.getSystemService(NotificationManager::class.java)
        val originalHttp = app.http
        val originalApi = app.api
        fun replace(name: String, value: Any) {
            app.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(app, value)
        }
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
        val metadataGate = CountDownLatch(1)
        val artworkGate = CountDownLatch(1)
        val artworkRequested = CountDownLatch(1)
        val requests = CopyOnWriteArrayList<RecordedRequest>()
        var base = ""
        val video = ins.context.assets.open("landscape.mp4").use { it.readBytes() }
        val bitmap =
            Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val picture =
            ByteArrayOutputStream()
                .apply { bitmap.compress(Bitmap.CompressFormat.PNG, 100, this) }
                .toByteArray()
        bitmap.recycle()
        server.dispatcher =
            object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests.add(request)
                    return when (request.requestUrl!!.encodedPath) {
                        "/api/filemetas" -> {
                            check(metadataGate.await(15, TimeUnit.SECONDS))
                            MockResponse()
                                .setHeader("Content-Type", "application/json")
                                .setBody("""{"errno":0,"info":[{"dlink":"$base/video.mp4"}]}""")
                        }
                        "/video.mp4" ->
                            MockResponse()
                                .setHeader("Content-Type", "video/mp4")
                                .setBody(Buffer().write(video))
                        "/thumb.png" -> {
                            artworkRequested.countDown()
                            check(artworkGate.await(15, TimeUnit.SECONDS))
                            if (
                                request
                                    .getHeader("Cookie")
                                    .orEmpty()
                                    .contains("BDUSS=artwork-test") &&
                                    request.getHeader("User-Agent") == PanApi.DESKTOP_UA &&
                                    request.getHeader("Referer") == PanApi.MEDIA_REFERER
                            )
                                MockResponse()
                                    .setHeader("Content-Type", "image/png")
                                    .setBody(Buffer().write(picture))
                            else MockResponse().setResponseCode(403)
                        }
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
                .cookieJar(app.session)
                .build()
        var controller: MediaController? = null
        try {
            ins.runOnMainSync { PlaybackService.endPlayback(app) }
            app.session.clear()
            app.session.importCookie("BDUSS=artwork-test")
            app.session.bindAccount("artwork-account")
            replace("http", http)
            replace("api", PanApi(http, base, base))
            for ((index, thumb) in listOf("$base/thumb.png", "", "$base/missing.png").withIndex()) {
                val title = "通知封面测试-$index.mp4"
                val node =
                    Node(
                        600L + index,
                        "/$title",
                        title,
                        false,
                        video.size.toLong(),
                        category = 1,
                        thumbnail = thumb,
                    )
                ActivityScenario.launch<PlayerActivity>(
                        Intent(app, PlayerActivity::class.java)
                            .putExtra("node", node.json().toString())
                            .putExtra("background", true)
                    )
                    .use { scenario ->
                        if (controller == null) {
                            lateinit var future:
                                com.google.common.util.concurrent.ListenableFuture<MediaController>
                            ins.runOnMainSync {
                                future =
                                    MediaController.Builder(
                                            app,
                                            SessionToken(
                                                app,
                                                ComponentName(app, PlaybackService::class.java),
                                            ),
                                        )
                                        .buildAsync()
                            }
                            controller = future.get(10, TimeUnit.SECONDS)
                        }
                        if (index == 0) {
                            assertTrue(device.wait(Until.hasObject(By.text("正在连接播放线路")), 10000))
                            device.executeShellCommand(
                                "screencap -p /data/local/tmp/v063-loading.png"
                            )
                            metadataGate.countDown()
                        }
                        eventually("缩略图未返回时也应开始播放") {
                            var playing = false
                            ins.runOnMainSync {
                                controller!!.repeatMode = Player.REPEAT_MODE_ONE
                                playing =
                                    controller!!.isPlaying &&
                                        controller!!.mediaMetadata.title == title
                            }
                            playing
                        }
                        fun notification() =
                            manager.activeNotifications
                                .firstOrNull {
                                    it.notification.category == Notification.CATEGORY_TRANSPORT &&
                                        it.notification.extras.getCharSequence(
                                            Notification.EXTRA_TITLE
                                        ) == title
                                }
                                ?.notification
                        if (index == 0) {
                            assertTrue(artworkRequested.await(5, TimeUnit.SECONDS))
                            artworkGate.countDown()
                            eventually("系统通知应使用视频缩略图") { notification()?.getLargeIcon() != null }
                            val drawable = notification()!!.getLargeIcon().loadDrawable(app)!!
                            val actual = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
                            drawable.setBounds(0, 0, 32, 32)
                            drawable.draw(android.graphics.Canvas(actual))
                            assertEquals(Color.RED, actual.getPixel(16, 16))
                            actual.recycle()
                            for (portrait in listOf(false, true)) {
                                scenario.onActivity { a ->
                                    a.requestedOrientation =
                                        if (portrait)
                                            android.content.pm.ActivityInfo
                                                .SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                        else
                                            android.content.pm.ActivityInfo
                                                .SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                    a.findViewById<PlayerView>(R.id.cloud_player).apply {
                                        controllerShowTimeoutMs = 0
                                        showController()
                                    }
                                }
                                Thread.sleep(500)
                                scenario.onActivity { a ->
                                    val ids =
                                        listOf(
                                            R.id.player_back,
                                            R.id.player_info,
                                            R.id.player_background,
                                            R.id.player_audio,
                                            R.id.player_pip,
                                            R.id.player_auto,
                                        )
                                    val rectangles = ids.map { id ->
                                        val rect = android.graphics.Rect()
                                        assertTrue(
                                            a.findViewById<View>(id).getGlobalVisibleRect(rect)
                                        )
                                        rect
                                    }
                                    assertTrue(
                                        "顶部控件应在同一行",
                                        rectangles.maxOf { it.top } - rectangles.minOf { it.top } <=
                                            2,
                                    )
                                    assertTrue(
                                        "返回按钮应在所有操作左侧",
                                        rectangles.first().right <=
                                            rectangles.drop(1).minOf { it.left },
                                    )
                                }
                                device.executeShellCommand(
                                    "screencap -p /data/local/tmp/v063-player-${if(portrait) "portrait" else "landscape"}.png"
                                )
                            }
                            device.pressHome()
                            device.openNotification()
                            assertTrue(
                                device.wait(
                                    Until.hasObject(By.pkg("com.android.systemui").text(title)),
                                    5000,
                                )
                            )
                            device.executeShellCommand(
                                "screencap -p /data/local/tmp/v063-notification.png"
                            )
                            device.pressBack()
                        } else {
                            eventually("无缩略图或加载失败时不得复用旧封面") {
                                notification()?.let { it.getLargeIcon() == null } == true
                            }
                            if (thumb.isNotBlank())
                                eventually("应尝试加载当前视频缩略图") {
                                    requests.any { it.requestUrl!!.encodedPath == "/missing.png" }
                                }
                        }
                    }
            }
        } finally {
            metadataGate.countDown()
            artworkGate.countDown()
            ins.runOnMainSync {
                controller?.release()
                PlaybackService.endPlayback(app)
            }
            replace("http", originalHttp)
            replace("api", originalApi)
            app.session.clear()
            server.shutdown()
        }
    }
}
