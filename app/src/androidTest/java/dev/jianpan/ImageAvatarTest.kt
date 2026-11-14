package dev.jianpan

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import coil.request.ImageRequest
import dev.jianpan.core.*
import dev.jianpan.ui.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImageAvatarTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app
        get() = ins.targetContext.applicationContext as CloudApp

    private val device
        get() = UiDevice.getInstance(ins)

    private fun eventually(label: String, check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 15000
        while (System.currentTimeMillis() < deadline) {
            var done = false
            ins.runOnMainSync { done = check() }
            if (done) return
            Thread.sleep(60)
        }
        error(label)
    }

    private fun shot(name: String) {
        val folder = File(app.getExternalFilesDir(null), "image-avatar").apply { mkdirs() }
        device.waitForIdle()
        device.takeScreenshot(File(folder, "$name.png"))
        device.dumpWindowHierarchy(File(folder, "$name.xml"))
    }

    private fun fixtureBitmap(color: Int) =
        Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888).apply {
            eraseColor(color)
            for (x in 140 until 180) for (y in 140 until 180) setPixel(x, y, Color.WHITE)
        }

    private fun png(bitmap: Bitmap) =
        ByteArrayOutputStream()
            .apply { bitmap.compress(Bitmap.CompressFormat.PNG, 100, this) }
            .toByteArray()

    private fun send(down: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        assertTrue(ins.uiAutomation.injectInputEvent(event, true))
        event.recycle()
        ins.waitForIdleSync()
    }

    private fun doubleTap(x: Float, y: Float) {
        repeat(2) {
            val t = SystemClock.uptimeMillis()
            send(t, MotionEvent.ACTION_DOWN, x, y)
            Thread.sleep(30)
            send(t, MotionEvent.ACTION_UP, x, y)
            if (it == 0) Thread.sleep(70)
        }
    }

    @Test
    fun actualDoubleTapsAndDragsUseScreenDistanceAndReset() {
        Configurator.getInstance().waitForIdleTimeout = 200
        val cancel =
            MotionEvent.obtain(0, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        cancel.source = InputDevice.SOURCE_TOUCHSCREEN
        ins.uiAutomation.injectInputEvent(cancel, true)
        cancel.recycle()
        val previous = app.profile.id
        lateinit var profile: AccountProfile
        ins.runOnMainSync {
            profile = app.profiles.add(CloudProvider.BAIDU)
            app.activateProfile(profile.id)
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val state = ImageZoomState()
                val animationFrames = mutableListOf<Float>()
                var observedPointer = Offset.Zero
                val bitmap = fixtureBitmap(Color.BLUE)
                scenario.onActivity { activity ->
                    activity.setContent {
                        LaunchedEffect(state) {
                            snapshotFlow { state.scale }.collect { animationFrames.add(it) }
                        }
                        CloudTheme {
                            Box(
                                Modifier.fillMaxSize()
                                    .background(androidx.compose.ui.graphics.Color.Black),
                                contentAlignment = Alignment.Center,
                            ) {
                                ZoomablePicture(
                                    ImageRequest.Builder(app).data(bitmap).build(),
                                    app.imageLoader,
                                    "手势测试图",
                                    Modifier.size(300.dp).pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val e = awaitPointerEvent(PointerEventPass.Initial)
                                                observedPointer = e.changes.first().position
                                            }
                                        }
                                    },
                                    state,
                                )
                            }
                        }
                    }
                }
                eventually("图片应解码") { state.image.width > 0 && state.viewport.width > 0 }
                val view = device.wait(Until.findObject(By.desc("图片预览")), 5000)!!
                val rect = view.visibleBounds
                println(
                    "GESTURE_VIEWPORT=${state.viewport} SCREEN_BOUNDS=$rect DENSITY=${app.resources.displayMetrics.density}"
                )
                assertEquals(rect.width().toFloat(), state.viewport.width, 1f)
                assertEquals(rect.height().toFloat(), state.viewport.height, 1f)
                val cx = rect.centerX().toFloat()
                val cy = rect.centerY().toFloat()
                doubleTap(cx, cy)
                eventually("双击动画应完成放大") { state.scale == 2.5f }
                ins.runOnMainSync {
                    println("ZOOM_IN_FRAMES=$animationFrames")
                    assertTrue("放大应经过多个中间画面", animationFrames.count { it > 1f && it < 2.5f } >= 2)
                }
                shot("double-tap-zoom")
                for (scale in listOf(2.5f, 5f)) {
                    ins.runOnMainSync {
                        state.reset()
                        state.transform(
                            state.viewport.let { Offset(it.width / 2, it.height / 2) },
                            Offset.Zero,
                            scale,
                        )
                    }
                    val t = SystemClock.uptimeMillis()
                    send(t, MotionEvent.ACTION_DOWN, cx, cy)
                    try {
                        send(t, MotionEvent.ACTION_MOVE, cx + 45, cy)
                        var before = Offset.Zero
                        var pointerBefore = Offset.Zero
                        ins.runOnMainSync {
                            before = state.offset
                            pointerBefore = observedPointer
                        }
                        send(t, MotionEvent.ACTION_MOVE, cx + 85, cy + 25)
                        eventually("下一触点应传入图片显示区域") { observedPointer != pointerBefore }
                        ins.runOnMainSync {
                            // Compare with the delivered touch, because Android may resample
                            // the injected position at vsync. The viewport is in screen pixels.
                            val finger = observedPointer - pointerBefore
                            val picture = state.offset - before
                            println("GESTURE_PAN scale=$scale finger=$finger picture=$picture")
                            assertTrue("移动事件必须已生效", finger.x > 10f && finger.y > 10f)
                            assertEquals("水平拖动应与手指相同", finger.x, picture.x, 1.5f)
                            assertEquals("垂直拖动应与手指相同", finger.y, picture.y, 1.5f)
                        }
                    } finally {
                        send(t, MotionEvent.ACTION_UP, cx + 85, cy + 25)
                    }
                }
                shot("drag-at-5x")
                ins.runOnMainSync { animationFrames.clear() }
                doubleTap(cx, cy)
                eventually("再次双击还原") { state.scale == 1f && state.offset == Offset.Zero }
                ins.runOnMainSync {
                    println("ZOOM_OUT_FRAMES=$animationFrames")
                    assertTrue("还原应经过多个中间画面", animationFrames.count { it > 1f && it < 5f } >= 2)
                }
                shot("double-tap-reset")
                doubleTap(cx - 80, cy - 50)
                eventually("偏心双击放大") { state.scale == 2.5f }
                ins.runOnMainSync {
                    assertTrue(state.offset.x > 0)
                    assertTrue(state.offset.y > 0)
                    state.reset()
                }
                doubleTap(cx, cy)
                eventually("等待动画中间帧") { state.scale > 1.1f && state.scale < 2.4f }
                val down = SystemClock.uptimeMillis()
                send(down, MotionEvent.ACTION_DOWN, cx, cy)
                try {
                    var held = 0f
                    ins.runOnMainSync { held = state.scale }
                    assertTrue("应在动画完成前触摸", held < 2.5f)
                    Thread.sleep(300)
                    ins.runOnMainSync {
                        assertEquals("按下后应停止自动缩放", held, state.scale, .001f)
                    }
                    send(down, MotionEvent.ACTION_MOVE, cx + 45, cy)
                    eventually("中途接管后能够拖动") { state.offset.x > 0f }
                    ins.runOnMainSync { assertEquals(held, state.scale, .001f) }
                } finally {
                    send(down, MotionEvent.ACTION_UP, cx + 45, cy)
                }
            }
        } finally {
            ins.runOnMainSync {
                app.activateProfile(previous)
                app.profiles.remove(profile.id)
                app.deleteSharedPreferences(profile.settingsStorage)
            }
        }
    }

    private class Server : AutoCloseable {
        val server = MockWebServer()
        val client: OkHttpClient

        init {
            val cert =
                HeldCertificate.Builder()
                    .commonName("localhost")
                    .addSubjectAlternativeName("localhost")
                    .build()
            server.useHttps(
                HandshakeCertificates.Builder().heldCertificate(cert).build().sslSocketFactory(),
                false,
            )
            val trust =
                HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
            client =
                OkHttpClient.Builder()
                    .sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
                    .build()
            server.start()
        }

        override fun close() {
            server.shutdown()
        }
    }

    @Test
    fun avatarRefreshKeepsSavedImageVisibleAndRejectsInvalidReplacement() {
        val dir = File(app.filesDir, "avatar-refresh-test").apply { deleteRecursively() }
        var store = AvatarStore(dir)
        Server().use { fixture ->
            try {
                val url = fixture.server.url("/first").toString()
                fixture.server.enqueue(
                    MockResponse()
                        .setHeader("Content-Type", "image/png")
                        .setBody(Buffer().write(png(fixtureBitmap(Color.RED))))
                )
                runBlocking {
                    store.load("alice", url, fixture.client, CloudProvider.BAIDU)?.join()
                }
                assertEquals(Color.RED, store.images.value["alice"]!!.getPixel(0, 0))
                store.close()
                val disk = BoundedCache(dir, 8 * 1024 * 1024)
                val stale = disk.read("alice")!!
                for (i in 0..7) stale[i] = 0
                disk.write("alice", stale)
                store = AvatarStore(dir)
                fixture.server.enqueue(
                    MockResponse().setResponseCode(500).setHeadersDelay(3, TimeUnit.SECONDS)
                )
                val refresh =
                    store.load(
                        "alice",
                        fixture.server.url("/new-host-path").toString(),
                        fixture.client,
                        CloudProvider.BAIDU,
                    )!!
                eventually("过期头像应在网络响应前显示") { store.images.value["alice"] != null }
                assertTrue("不能等待刷新完成才显示", refresh.isActive)
                runBlocking { refresh.join() }
                assertEquals(Color.RED, store.images.value["alice"]!!.getPixel(0, 0))
                fixture.server.enqueue(MockResponse().setBody("<html>login</html>"))
                runBlocking {
                    store
                        .load("alice", url, fixture.client, CloudProvider.BAIDU, force = true)
                        ?.join()
                }
                assertEquals(Color.RED, store.images.value["alice"]!!.getPixel(0, 0))
                fixture.server.enqueue(
                    MockResponse().setBody(Buffer().write(png(fixtureBitmap(Color.GREEN))))
                )
                runBlocking {
                    store
                        .load("alice", url, fixture.client, CloudProvider.BAIDU, force = true)
                        ?.join()
                }
                assertEquals(Color.GREEN, store.images.value["alice"]!!.getPixel(0, 0))
                assertNull(store.images.value["bob"])
                store.clear()
                assertTrue(store.images.value.isEmpty())
                assertEquals(0L, store.size())
            } finally {
                store.close()
                dir.deleteRecursively()
            }
        }
    }

    @Test
    fun avatarPreloadCannotBlockOrOverwriteNewerRefresh() {
        val dir = File(app.filesDir, "avatar-race-test").apply { deleteRecursively() }
        val store = AvatarStore(dir)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        Server().use { fixture ->
            try {
                val old =
                    store.load(
                        "alice",
                        "",
                        fixture.client,
                        CloudProvider.BAIDU,
                        legacy = {
                            started.countDown()
                            check(release.await(10, TimeUnit.SECONDS))
                            png(fixtureBitmap(Color.RED))
                        },
                    )!!
                assertTrue(started.await(5, TimeUnit.SECONDS))
                fixture.server.enqueue(
                    MockResponse().setBody(Buffer().write(png(fixtureBitmap(Color.GREEN))))
                )
                val latest =
                    store.load(
                        "alice",
                        fixture.server.url("/new").toString(),
                        fixture.client,
                        CloudProvider.BAIDU,
                    )!!
                runBlocking { latest.join() }
                assertEquals(Color.GREEN, store.images.value["alice"]!!.getPixel(0, 0))
                release.countDown()
                runBlocking { old.join() }
                assertEquals(Color.GREEN, store.images.value["alice"]!!.getPixel(0, 0))
                val restored = AvatarStore(dir)
                try {
                    runBlocking {
                        restored.load("alice", "", fixture.client, CloudProvider.BAIDU)?.join()
                    }
                    assertEquals(Color.GREEN, restored.images.value["alice"]!!.getPixel(0, 0))
                } finally {
                    restored.close()
                }
            } finally {
                release.countDown()
                store.close()
                dir.deleteRecursively()
            }
        }
    }

    @Test
    fun avatarSurvivesRealProcessRestartAndAppStartupWithoutNetwork() {
        val phase = InstrumentationRegistry.getArguments().getString("phase") ?: "both"
        val meta = app.getSharedPreferences("avatar-restart-test", 0)
        if (phase != "read") {
            val previous = app.profile.id
            lateinit var profile: AccountProfile
            ins.runOnMainSync {
                profile = app.profiles.add(CloudProvider.CLOUD115)
                app.activateProfile(profile.id)
                app.session.importCookie("UID=123_fixture; CID=fixture; SEID=fixture")
                app.session.bindAccount("avatar-restart-${profile.id}")
            }
            Server().use { fixture ->
                fixture.server.enqueue(
                    MockResponse().setBody(Buffer().write(png(fixtureBitmap(Color.MAGENTA))))
                )
                runBlocking {
                    app.avatars
                        .load(
                            app.session.accountId(),
                            fixture.server.url("/avatar.png").toString(),
                            fixture.client,
                            profile.provider,
                            true,
                        )
                        ?.join()
                }
                assertNotNull(app.avatars.images.value[app.session.accountId()])
            }
            val owner = app.session.accountId()
            // The next process sees a different and unreachable CDN URL; the account is unchanged.
            app.getSharedPreferences(profile.settingsStorage, 0)
                .edit()
                .putString(
                    "accountSnapshot",
                    JSONObject()
                        .put("owner", owner)
                        .put("name", "重启头像验证")
                        .put("avatar", "https://127.0.0.1:1/new-cdn/image.png")
                        .put("uk", "avatar-restart-${profile.id}")
                        .put("updatedAt", System.currentTimeMillis())
                        .toString(),
                )
                .commit()
            app.directoryCache.write(owner, "/", emptyList(), app.cache.generation)
            meta
                .edit()
                .putString("previous", previous)
                .putString("profile", profile.id)
                .putString("owner", owner)
                .putInt("pid", Process.myPid())
                .commit()
            println("AVATAR_WRITE_PID=${Process.myPid()}")
            if (phase == "write") return
        }
        val profileId = meta.getString("profile", null)!!
        val owner = meta.getString("owner", null)!!
        try {
            if (phase == "read") assertNotEquals(meta.getInt("pid", 0), Process.myPid())
            println("AVATAR_READ_PID=${Process.myPid()}")
            eventually("启动预读持久头像") { app.avatars.images.value[owner] != null }
            assertEquals(Color.MAGENTA, app.avatars.images.value[owner]!!.getPixel(0, 0))
            ActivityScenario.launch(MainActivity::class.java).use {
                val settings = device.wait(Until.findObject(By.text("设置")), 10000)!!
                settings.click()
                assertTrue(device.wait(Until.hasObject(By.desc("账号头像")), 5000))
                shot("avatar-cold-start-offline")
            }
        } finally {
            ins.runOnMainSync {
                app.activateProfile(meta.getString("previous", null)!!)
                val profile = app.profiles.entries.first { it.id == profileId }
                SessionStore(app, profile.provider, profile.sessionStorage).clear()
                app.profiles.remove(profileId)
                app.deleteSharedPreferences(profile.settingsStorage)
                app.avatars.clear()
            }
            meta.edit().clear().commit()
        }
    }
}
