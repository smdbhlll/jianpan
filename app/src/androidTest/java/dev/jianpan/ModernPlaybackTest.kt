package dev.jianpan

import android.content.ComponentName
import android.content.ContentValues
import android.content.Intent
import android.provider.MediaStore
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.*
import dev.jianpan.playback.*
import java.io.File
import java.util.concurrent.TimeUnit
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class ModernPlaybackTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app = ins.targetContext.applicationContext as CloudApp
    private val device = UiDevice.getInstance(ins)

    private fun eventually(message: String, condition: () -> Boolean) {
        val until = android.os.SystemClock.elapsedRealtime() + 12000
        do {
            var ok = false
            ins.runOnMainSync { ok = condition() }
            if (ok) return
            Thread.sleep(90)
        } while (android.os.SystemClock.elapsedRealtime() < until)
        fail(message)
    }

    private fun connect(): MediaController {
        val future =
            java.util.concurrent.atomic.AtomicReference<
                com.google.common.util.concurrent.ListenableFuture<MediaController>
            >()
        ins.runOnMainSync {
            future.set(
                MediaController.Builder(
                        app,
                        SessionToken(app, ComponentName(app, PlaybackService::class.java)),
                    )
                    .buildAsync()
            )
        }
        return future.get().get(10, TimeUnit.SECONDS)
    }

    private fun show(sc: ActivityScenario<PlayerActivity>) = sc.onActivity {
        it.findViewById<PlayerView>(R.id.cloud_player).apply {
            controllerShowTimeoutMs = 0
            showController()
        }
    }

    private fun button(sc: ActivityScenario<PlayerActivity>, name: String) {
        show(sc)
        (device.wait(Until.findObject(By.desc(name)), 5000) ?: error("缺少按钮：$name")).click()
    }

    private fun choose(text: String) {
        repeat(5) {
            device.wait(Until.findObject(By.text(text)), 700)?.let {
                it.click()
                return
            }
            device.swipe(
                device.displayWidth * 4 / 5,
                device.displayHeight * 4 / 5,
                device.displayWidth * 4 / 5,
                device.displayHeight * 2 / 5,
                14,
            )
        }
        device.dumpWindowHierarchy(File(app.getExternalFilesDir(null), "modern-failure.xml"))
        error("缺少选项：$text")
    }

    private fun setup() {
        Configurator.getInstance().waitForIdleTimeout = 200
        app.getSharedPreferences("player_controls", 0).edit().clear().commit()
        ins.runOnMainSync { app.ensureProvider(CloudProvider.BAIDU) }
    }

    @Test
    fun queueUsesVisibleOrderAndResolvesEachItem() {
        setup()
        val wide = ins.context.assets.open("landscape.mp4").use { it.readBytes() }
        val tall = ins.context.assets.open("portrait.mp4").use { it.readBytes() }
        val one = Node(808171, "/ep1.mp4", "旅行日记 · 第一集", false, wide.size.toLong(), category = 1)
        val two = Node(808172, "/ep2.mp4", "旅行日记 · 第二集", false, tall.size.toLong(), category = 1)
        val http =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    val path = req.url.encodedPath
                    val body =
                        when (path) {
                            "/api/filemetas" -> {
                                val ep =
                                    if (req.url.queryParameter("target").orEmpty().contains("ep2"))
                                        "ep2"
                                    else "ep1"
                                """{"errno":0,"info":[{"dlink":"https://pan.baidu.com/$ep.mp4"}]}"""
                                    .toResponseBody("application/json".toMediaType())
                            }
                            "/ep1.mp4",
                            "/ep2.mp4" ->
                                (if (path == "/ep2.mp4") tall else wide).toResponseBody(
                                    "video/mp4".toMediaType()
                                )
                            else -> throw java.io.IOException("Unexpected test request: $path")
                        }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body)
                        .build()
                }
                .build()
        val oldHttp = app.http
        val oldApi = app.api
        fun replace(name: String, value: Any) {
            app.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(app, value)
        }
        replace("http", http)
        replace("api", PanApi(http))
        val queue =
            BrowsePlaybackQueue.capture(
                app.session.accountId(),
                app.profile.id,
                listOf(one, Node(9, "/docs", "文档", true), two),
                one,
            )
        assertEquals(listOf(one, two), queue.items)
        app.browsePlaybackQueue = queue
        var c: MediaController? = null
        try {
            ActivityScenario.launch<PlayerActivity>(
                    Intent(app, PlayerActivity::class.java)
                        .putExtra("node", one.json().toString())
                        .putExtra("queueToken", queue.token)
                )
                .use { sc ->
                    val player = connect().also { c = it }
                    eventually("第一集应解码") { player.isPlaying && player.videoSize.width == 640 }
                    show(sc)
                    Thread.sleep(600)
                    device.executeShellCommand("screencap -p /data/local/tmp/modern-landscape.png")
                    button(sc, "播放菜单")
                    assertTrue(device.wait(Until.hasObject(By.text("播放方式")), 4000))
                    Thread.sleep(350)
                    device.executeShellCommand("screencap -p /data/local/tmp/modern-panel.png")
                    choose("播放方式")
                    choose("顺序连播")
                    sc.onActivity { player.seekTo(player.duration - 500) }
                    eventually("播完应解析第二集并切换到竖屏视频") {
                        player.isPlaying &&
                            player.mediaMetadata.title == two.name &&
                            player.videoSize.height > player.videoSize.width
                    }
                    show(sc)
                    Thread.sleep(700)
                    device.executeShellCommand("screencap -p /data/local/tmp/modern-portrait.png")
                    button(sc, "播放列表")
                    choose(one.name)
                    eventually("列表应能切回第一集") {
                        player.isPlaying &&
                            player.mediaMetadata.title == one.name &&
                            player.videoSize.width == 640
                    }
                }
        } finally {
            ins.runOnMainSync {
                c?.release()
                PlaybackService.endPlayback(app)
            }
            replace("http", oldHttp)
            replace("api", oldApi)
            app.browsePlaybackQueue = null
            app.getSharedPreferences("player_controls", 0).edit().clear().commit()
        }
    }

    @Test
    fun lockAndUnlockFollowIndependentTapsInBothOrientations() {
        Configurator.getInstance().waitForIdleTimeout = 150
        val file = File(app.cacheDir, "side-lock-test.mp4")
        ins.context.assets.open("landscape.mp4").use { src -> file.outputStream().use(src::copyTo) }
        val node = Node(808181, "/side-lock-test.mp4", "锁定按钮测试.mp4", false, file.length())
        val prepared =
            org.json
                .JSONObject()
                .put("route", "ORIGINAL")
                .put("url", file.toURI().toString())
                .put("userAgent", "netdisk")
                .put("referer", PanApi.MEDIA_REFERER)
        var c: MediaController? = null
        try {
            ActivityScenario.launch<PlayerActivity>(
                    Intent(app, PlayerActivity::class.java)
                        .putExtra("node", node.json().toString())
                        .putExtra("prepared", prepared.toString())
                )
                .use { sc ->
                    val player = connect().also { c = it }
                    eventually("应实际解码测试视频") { player.isPlaying && player.videoSize.width > 0 }
                    lateinit var view: PlayerView
                    sc.onActivity {
                        view = it.findViewById(R.id.cloud_player)
                        view.controllerShowTimeoutMs = 0
                        player.pause()
                    }
                    for (lockAtLeft in listOf(true, false)) {
                        if (!lockAtLeft) button(sc, "旋转")
                        eventually("应切换横竖屏") { (view.width > view.height) == lockAtLeft }
                        val screen = android.graphics.Rect()
                        sc.onActivity {
                            view.getGlobalVisibleRect(screen)
                            view.hideController()
                        }
                        assertTrue(device.wait(Until.gone(By.desc("锁定")), 4000))
                        fun tapHalf(left: Boolean) {
                            device.click(
                                screen.left + screen.width() * (if (left) 1 else 3) / 4,
                                screen.centerY(),
                            )
                        }
                        fun sideButton(label: String, left: Boolean): UiObject2 {
                            val obj =
                                device.wait(Until.findObject(By.desc(label)), 4000)
                                    ?: error("未唤起：$label")
                            val bounds = obj.visibleBounds
                            assertTrue(
                                "按钮应位于屏幕指定一侧：$label $bounds",
                                if (left) bounds.right < screen.centerX()
                                else bounds.left > screen.centerX(),
                            )
                            assertTrue(
                                "按钮应与屏幕垂直居中",
                                bounds.top < screen.centerY() && bounds.bottom > screen.centerY(),
                            )
                            return obj
                        }
                        tapHalf(lockAtLeft)
                        sideButton("锁定", lockAtLeft).click()
                        assertTrue(device.wait(Until.gone(By.desc("锁定")), 4000))
                        assertFalse(device.hasObject(By.textStartsWith("已锁定")))
                        assertFalse(device.hasObject(By.desc("解锁")))
                        val position = java.util.concurrent.atomic.AtomicLong()
                        sc.onActivity { position.set(player.currentPosition) }
                        device.swipe(
                            screen.left + screen.width() / 4,
                            screen.centerY(),
                            screen.right - screen.width() / 4,
                            screen.centerY(),
                            10,
                        )
                        assertFalse(device.hasObject(By.desc("解锁")))
                        tapHalf(!lockAtLeft)
                        sideButton("解锁", !lockAtLeft)
                        assertFalse(device.hasObject(By.desc("播放菜单")))
                        sc.onActivity {
                            assertFalse("锁定时不得改变播放状态", player.playWhenReady)
                            assertEquals("锁定时不得拖动进度", position.get(), player.currentPosition)
                        }
                        fun awaitUnlockSide(left: Boolean) =
                            eventually("解锁按钮应在本次点按的一侧") {
                                val btn =
                                    view.rootView.findViewById<android.view.View>(
                                        R.id.player_unlock
                                    )
                                val r = android.graphics.Rect()
                                btn != null &&
                                    btn.getGlobalVisibleRect(r) &&
                                    (r.centerX() < screen.centerX()) == left
                            }
                        tapHalf(lockAtLeft)
                        awaitUnlockSide(lockAtLeft)
                        if (lockAtLeft)
                            assertTrue("闲置后应收起解锁按钮", device.wait(Until.gone(By.desc("解锁")), 6000))
                        tapHalf(!lockAtLeft)
                        awaitUnlockSide(!lockAtLeft)
                        sideButton("解锁", !lockAtLeft).click()
                        sideButton("锁定", !lockAtLeft)
                        assertTrue(device.wait(Until.hasObject(By.desc("播放菜单")), 4000))
                    }
                }
        } finally {
            ins.runOnMainSync {
                c?.release()
                PlaybackService.endPlayback(app)
            }
            file.delete()
        }
    }

    @Test
    fun sleepExitCanBeCancelledOrLeftToExpire() {
        setup()
        val file = File(app.cacheDir, "sleep-exit.mp4")
        ins.context.assets.open("landscape.mp4").use { src -> file.outputStream().use(src::copyTo) }
        try {
            val intent = Intent(app, PlayerActivity::class.java).putExtra("url", file.toURI().toString())
            ActivityScenario.launch<PlayerActivity>(intent).use { sc ->
                eventually("视频应开始播放") { PlaybackService.activePlayer.value?.isPlaying == true }
                lateinit var view: PlayerView
                sc.onActivity {
                    view = it.findViewById(R.id.cloud_player)
                    PlaybackService.activePlayer.value!!.repeatMode = Player.REPEAT_MODE_ONE
                }
                eventually("播放时应常亮") { view.keepScreenOn }
                sc.onActivity { PlaybackService.activePlayer.value!!.pause() }
                eventually("暂停时应允许息屏") { !view.keepScreenOn }
                sc.onActivity {
                    PlaybackService.activePlayer.value!!.play()
                    PlaybackService.setSleepTimer(33_000, it.taskId)
                }
                assertFalse(device.wait(Until.hasObject(By.text("取消定时退出")), 1_000))
                val cancel = device.wait(Until.findObject(By.text("取消定时退出")), 6_000)!!
                assertTrue(PlaybackService.sleepRemainingMs() in 25_000L..30_000L)
                assertFalse(device.hasObject(By.text("继续倒计时")))
                cancel.click()
                eventually("取消后应继续播放") {
                    PlaybackService.sleepTimer.value == null && PlaybackService.activePlayer.value?.isPlaying == true
                }
                assertTrue(device.wait(Until.gone(By.text("取消定时退出")), 3_000))
                sc.onActivity { PlaybackService.setSleepTimer(4_000, it.taskId) }
                assertTrue(device.wait(Until.hasObject(By.text("取消定时退出")), 2_500))
                eventually("无人操作应自动结束播放并退出应用") {
                    PlaybackService.activePlayer.value == null && !view.isAttachedToWindow
                }
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun panelScalesVideoLoadsDocumentAndTimerPauses() {
        setup()
        val file = File(app.cacheDir, "modern-playback-test.mp4")
        ins.context.assets.open("landscape.mp4").use { src -> file.outputStream().use(src::copyTo) }
        val name = "Jianpan-${System.currentTimeMillis()}.srt"
        val uri =
            app.contentResolver.insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                ContentValues().apply {
                    put(
                        MediaStore.Downloads.RELATIVE_PATH,
                        android.os.Environment.DIRECTORY_DOWNLOADS + "/",
                    )
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "application/x-subrip")
                },
            )!!
        var c: MediaController? = null
        try {
            app.contentResolver.openOutputStream(uri)!!.bufferedWriter().use {
                it.write("1\n00:00:00,000 --> 00:00:50,000\nModern caption\n")
            }
            ActivityScenario.launch<PlayerActivity>(
                    Intent(app, PlayerActivity::class.java)
                        .putExtra("url", file.toURI().toString())
                        .putExtra("title", "字幕测试")
                )
                .use { sc ->
                    val player = connect().also { c = it }
                    eventually("测试视频应开始播放") { player.isPlaying && player.videoSize.width > 0 }
                    sc.onActivity { player.repeatMode = Player.REPEAT_MODE_ONE }
                    button(sc, "播放菜单")
                    choose("画面比例")
                    choose("裁剪铺满")
                    sc.onActivity {
                        assertEquals(
                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
                            it.findViewById<PlayerView>(R.id.cloud_player).resizeMode,
                        )
                    }
                    button(sc, "音轨与字幕")
                    choose("字幕")
                    choose("打开外挂字幕")
                    assertTrue(
                        device.wait(
                            Until.hasObject(By.pkg("com.google.android.documentsui").depth(0)),
                            8000,
                        )
                    )
                    if (!device.wait(Until.hasObject(By.text(name)), 1000)) {
                        device.findObject(By.descContains("roots"))?.click()
                            ?: device.findObject(By.descContains("显示根目录"))?.click()
                            ?: device.findObject(By.descContains("显示导航栏"))?.click()
                        (device.wait(Until.findObject(By.text("Downloads")), 1500)
                                ?: device.findObject(By.text("下载")))
                            ?.click()
                    }
                    choose(name)
                    eventually("返回后应继续播放并解码所选 SRT 字幕") {
                        player.isPlaying &&
                            player.currentCues.cues.any { it.text?.toString() == "Modern caption" }
                    }
                    button(sc, "播放菜单")
                    choose("睡眠定时")
                    choose("5 分钟")
                    eventually("面板应启动服务定时器") {
                        PlaybackService.sleepRemainingMs() in 250000..300000
                    }
                    sc.onActivity { PlaybackService.setSleepTimer(400, it.taskId) }
                    eventually("定时应实际暂停播放器并清除状态") {
                        PlaybackService.activePlayer.value == null && PlaybackService.sleepRemainingMs() == 0L
                    }
                }
        } finally {
            ins.runOnMainSync {
                c?.release()
                PlaybackService.endPlayback(app)
            }
            app.contentResolver.delete(uri, null, null)
            file.delete()
            app.getSharedPreferences("player_controls", 0).edit().clear().commit()
        }
    }
}
