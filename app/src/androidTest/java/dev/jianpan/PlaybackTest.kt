package dev.jianpan

import android.content.ComponentName
import android.content.Intent
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.google.common.util.concurrent.ListenableFuture
import dev.jianpan.playback.PlaybackService
import dev.jianpan.playback.PlayerActivity
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackTest {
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

    private fun await(text: String): UiObject2 =
        device.wait(Until.findObject(By.text(text)), 15000) ?: throw AssertionError("未显示：$text")

    private fun copyAsset(name: String) =
        File(context.cacheDir, name).apply {
            ins.context.assets.open(name).use { input -> outputStream().use { input.copyTo(it) } }
        }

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

    @After
    fun cleanup() {
        context.stopService(Intent(context, PlaybackService::class.java))
    }

    @Test
    fun videoTapShowsAndHidesControlsWithoutReopening() {
        val video = copyAsset("landscape.mp4")
        var controller: MediaController? = null
        try {
            ActivityScenario.launch<PlayerActivity>(
                    Intent(context, PlayerActivity::class.java)
                        .putExtra("url", video.toURI().toString())
                )
                .use { scenario ->
                    controller = connect()
                    fun eventually(message: String, condition: () -> Boolean) {
                        val deadline = System.currentTimeMillis() + 5000
                        while (System.currentTimeMillis() < deadline) {
                            if (condition()) return
                            Thread.sleep(50)
                        }
                        assertTrue(message, condition())
                    }
                    eventually("视频应开始播放") {
                        var playing = false
                        ins.runOnMainSync { playing = controller!!.isPlaying }
                        playing
                    }
                    lateinit var view: androidx.media3.ui.PlayerView
                    scenario.onActivity {
                        view = it.findViewById(R.id.cloud_player)
                        view.controllerShowTimeoutMs = 0
                        controller!!.repeatMode = Player.REPEAT_MODE_ONE
                    }
                    fun controlsHidden(): Boolean {
                        var hidden = false
                        scenario.onActivity {
                            hidden =
                                view
                                    .findViewById<android.view.View>(
                                        androidx.media3.ui.R.id.exo_controller
                                    )
                                    .visibility == android.view.View.GONE
                        }
                        return hidden
                    }
                    fun tapVideo() {
                        var x = 0
                        var y = 0
                        scenario.onActivity {
                            val position = IntArray(2)
                            view.getLocationOnScreen(position)
                            x = position[0] + (view.width * .15f).toInt()
                            y = position[1] + view.height / 2
                        }
                        assertTrue(device.click(x, y))
                    }
                    for (paused in listOf(false, true)) {
                        scenario.onActivity { controller!!.playWhenReady = !paused }
                        ins.waitForIdleSync()
                        scenario.onActivity { view.hideController() }
                        eventually("测试开始时控件应隐藏", ::controlsHidden)
                        repeat(3) {
                            tapVideo()
                            eventually("轻点应唤出控件，paused=$paused") {
                                var shown = false
                                scenario.onActivity { shown = view.isControllerFullyVisible }
                                shown
                            }
                            tapVideo()
                            eventually("再次轻点应隐藏控件，paused=$paused", ::controlsHidden)
                            // Wait past both hide/show animations to catch a queued reappearance.
                            Thread.sleep(800)
                            assertTrue("隐藏后不应再次弹出，paused=$paused", controlsHidden())
                        }
                    }
                    fun doubleTapVideo() {
                        val position = IntArray(2)
                        scenario.onActivity {
                            view.getLocationOnScreen(position)
                            position[0] += (view.width * .15f).toInt()
                            position[1] += view.height / 2
                        }
                        repeat(2) {
                            val down = SystemClock.uptimeMillis()
                            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                                val touch = MotionEvent.obtain(
                                    down, SystemClock.uptimeMillis(), action,
                                    position[0].toFloat(), position[1].toFloat(), 0,
                                )
                                touch.source = InputDevice.SOURCE_TOUCHSCREEN
                                try {
                                    assertTrue(ins.uiAutomation.injectInputEvent(touch, true))
                                } finally {
                                    touch.recycle()
                                }
                            }
                            Thread.sleep(65)
                        }
                    }
                    fun playWhenReady(): Boolean {
                        var playing = false
                        ins.runOnMainSync { playing = controller!!.playWhenReady }
                        return playing
                    }
                    scenario.onActivity {
                        controller!!.play()
                        view.hideController()
                    }
                    eventually("双击前应正在播放", ::playWhenReady)
                    doubleTapVideo()
                    eventually("双击画面应暂停") { !playWhenReady() }
                    Thread.sleep(450)
                    doubleTapVideo()
                    eventually("再次双击画面应继续播放", ::playWhenReady)
                }
        } finally {
            ins.runOnMainSync {
                controller?.release()
                PlaybackService.endPlayback(context)
            }
            video.delete()
        }
    }

    @Test
    fun horizontalVideoDragSeeksInBothDirections() {
        val video = copyAsset("landscape.mp4")
        var controller: MediaController? = null
        try {
            ActivityScenario.launch<PlayerActivity>(
                    Intent(context, PlayerActivity::class.java)
                        .putExtra("url", video.toURI().toString())
                )
                .use { scenario ->
                    controller = connect()
                    var duration = 0L
                    var seekable = false
                    var decoded = false
                    val deadline = System.currentTimeMillis() + 15000
                    while (
                        System.currentTimeMillis() < deadline &&
                            (duration <= 0L || !seekable || !decoded)
                    ) {
                        ins.runOnMainSync {
                            duration = controller!!.duration
                            seekable = controller!!.isCurrentMediaItemSeekable
                            decoded = controller!!.videoSize.width > 0
                        }
                        if (duration <= 0L || !seekable || !decoded) Thread.sleep(50)
                    }
                    assertTrue("视频应可拖动进度", seekable)
                    assertTrue("测试视频需要已知时长", duration > 1000)
                    scenario.onActivity {
                        controller!!.repeatMode = Player.REPEAT_MODE_ONE
                        controller!!.pause()
                        controller!!.seekTo(duration * 3 / 4)
                    }
                    lateinit var view: androidx.media3.ui.PlayerView
                    scenario.onActivity {
                        view = it.findViewById(R.id.cloud_player)
                        view.hideController()
                    }
                    device.waitForIdle()
                    fun drag(from: Float, to: Float) {
                        var startX = 0
                        var endX = 0
                        var centerY = 0
                        scenario.onActivity {
                            val position = IntArray(2)
                            view.getLocationOnScreen(position)
                            startX = position[0] + (view.width * from).toInt()
                            endX = position[0] + (view.width * to).toInt()
                            centerY = position[1] + view.height / 2
                        }
                        assertTrue(device.swipe(startX, centerY, endX, centerY, 20))
                    }
                    fun awaitPosition(message: String, condition: (Long) -> Boolean) {
                        val deadline = System.currentTimeMillis() + 5000
                        var position = 0L
                        while (System.currentTimeMillis() < deadline) {
                            ins.runOnMainSync {
                                position = controller!!.currentPosition
                            }
                            if (condition(position)) return
                            Thread.sleep(50)
                        }
                        assertTrue("$message: $position / $duration", condition(position))
                    }
                    awaitPosition("应定位到测试起点") { it > duration / 2 }
                    drag(.8f, .2f)
                    awaitPosition("左拖动应快退") { it < duration / 2 }
                    drag(.2f, .8f)
                    awaitPosition("右拖动应快进") { it > duration / 2 }
                }
        } finally {
            ins.runOnMainSync {
                controller?.release()
                PlaybackService.endPlayback(context)
            }
            video.delete()
        }
    }

    @Test
    fun audioOnlyRestoresPriorBackgroundPreference() {
        val video = copyAsset("landscape.mp4")
        var controller: MediaController? = null
        try {
            ActivityScenario.launch<PlayerActivity>(
                    Intent(context, PlayerActivity::class.java)
                        .putExtra("url", video.toURI().toString())
                )
                .use { scenario ->
                    controller = connect()
                    val deadline = System.currentTimeMillis() + 15000
                    var playing = false
                    while (System.currentTimeMillis() < deadline && !playing) {
                        ins.runOnMainSync {
                            controller!!.repeatMode = Player.REPEAT_MODE_ONE
                            playing = controller!!.isPlaying
                        }
                        if (!playing) Thread.sleep(50)
                    }
                    assertTrue("测试视频应开始播放", playing)
                    var view: androidx.media3.ui.PlayerView? = null
                    scenario.onActivity {
                        view = it.findViewById(R.id.cloud_player)
                        view!!.controllerShowTimeoutMs = 0
                        view!!.showController()
                    }
                    assertTrue("播放器应提供控件", device.wait(Until.hasObject(By.desc("仅音频")), 5000))
                    val background = view!!.findViewById<android.view.View>(R.id.player_background)
                    val audio = view!!.findViewById<android.view.View>(R.id.player_audio)
                    fun assertState(audioEnabled: Boolean, backgroundEnabled: Boolean) {
                        val deadline = System.currentTimeMillis() + 5000
                        var good = false
                        while (!good && System.currentTimeMillis() < deadline) {
                            scenario.onActivity {
                                good =
                                    audio.isSelected == audioEnabled &&
                                        background.isSelected == backgroundEnabled &&
                                        controller!!
                                            .trackSelectionParameters
                                            .disabledTrackTypes
                                            .contains(C.TRACK_TYPE_VIDEO) == audioEnabled
                            }
                            if (!good) Thread.sleep(50)
                        }
                        assertTrue("仅音频=$audioEnabled，后台播放应为 $backgroundEnabled", good)
                    }
                    assertState(false, false)
                    repeat(2) {
                        scenario.onActivity { audio.performClick() }
                        assertState(true, true)
                        scenario.onActivity { audio.performClick() }
                        assertState(false, false)
                    }
                    scenario.onActivity { background.performClick() }
                    assertState(false, true)
                    scenario.onActivity { audio.performClick() }
                    assertState(true, true)
                    scenario.onActivity { audio.performClick() }
                    assertState(false, true)
                }
        } finally {
            ins.runOnMainSync {
                controller?.release()
                PlaybackService.endPlayback(context)
            }
            video.delete()
        }
    }

    @Test
    fun playsVideoAudioOnlyBackgroundAndLock() {
        val f = copyAsset("landscape.mp4")
        val scenario =
            ActivityScenario.launch<PlayerActivity>(
                Intent(context, PlayerActivity::class.java)
                    .putExtra("url", f.toURI().toString())
                    .putExtra("title", "测试视频")
            )
        device.wait(Until.hasObject(By.res(context.packageName, "cloud_player")), 15000)
        val controller = connect()
        val deadline = System.currentTimeMillis() + 15000
        var playing = false
        while (System.currentTimeMillis() < deadline && !playing) {
            ins.runOnMainSync {
                playing = controller.playbackState == Player.STATE_READY && controller.isPlaying
            }
            if (!playing) Thread.sleep(100)
        }
        assertTrue("ExoPlayer 应解码并开始播放", playing)
        ins.runOnMainSync {
            assertEquals(640, controller.videoSize.width)
            assertEquals(360, controller.videoSize.height)
            controller.repeatMode = Player.REPEAT_MODE_ONE
        }
        scenario.onActivity {
            it.findViewById<androidx.media3.ui.PlayerView>(R.id.cloud_player).apply {
                controllerShowTimeoutMs = 0
                showController()
            }
        }
        device.wait(Until.hasObject(By.desc("锁定")), 5000)
        device.executeShellCommand("screencap -p /data/local/tmp/player-landscape.png")
        (device.wait(Until.findObject(By.desc("锁定")), 5000) ?: error("未显示控件：锁定")).click()
        device.click(device.displayWidth / 4, device.displayHeight / 2)
        (device.wait(Until.findObject(By.desc("解锁")), 5000) ?: error("未显示解锁")).click()
        scenario.onActivity {
            it.findViewById<androidx.media3.ui.PlayerView>(R.id.cloud_player).apply {
                controllerShowTimeoutMs = 0
                showController()
            }
        }
        (device.wait(Until.findObject(By.desc("仅音频")), 5000) ?: error("未显示音频按钮")).click()
        device.executeShellCommand("screencap -p /data/local/tmp/audio-only.png")
        await("正在听视频")
        scenario.onActivity {
            it.findViewById<androidx.media3.ui.PlayerView>(R.id.cloud_player).apply {
                controllerShowTimeoutMs = 0
                showController()
            }
        }
        assertNotNull(device.wait(Until.findObject(By.desc("恢复视频")), 5000))
        scenario.onActivity {
            assertTrue(it.findViewById<android.view.View>(R.id.player_background).isSelected)
        }
        ins.runOnMainSync {
            assertTrue(
                controller.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO)
            )
        }
        device.pressHome()
        Thread.sleep(1000)
        ins.runOnMainSync {
            assertTrue("仅音频应在后台继续播放", controller.isPlaying)
            controller.stop()
            controller.release()
        }
        scenario.close()
        context.stopService(Intent(context, PlaybackService::class.java))
        f.delete()
    }

    @Test
    fun portraitVideoDecodes() {
        val f = copyAsset("portrait.mp4")
        val scenario =
            ActivityScenario.launch<PlayerActivity>(
                Intent(context, PlayerActivity::class.java)
                    .putExtra("url", f.toURI().toString())
                    .putExtra("title", "竖屏视频")
            )
        device.wait(Until.hasObject(By.res(context.packageName, "cloud_player")), 15000)
        val controller = connect()
        var width = 0
        var height = 0
        val deadline = System.currentTimeMillis() + 15000
        while (System.currentTimeMillis() < deadline && width == 0) {
            ins.runOnMainSync {
                width = controller.videoSize.width
                height = controller.videoSize.height
            }
            if (width == 0) Thread.sleep(100)
        }
        assertTrue("视频轨道未在限定时间内出现：${width}x${height}", width > 0)
        assertEquals(180, width)
        assertEquals(320, height)
        ins.runOnMainSync {
            controller.repeatMode = Player.REPEAT_MODE_ONE
            controller.play()
        }
        var playerView: androidx.media3.ui.PlayerView? = null
        scenario.onActivity {
            playerView = it.findViewById(R.id.cloud_player)
            playerView!!.hideController()
        }
        val pv = playerView!!
        val down = android.os.SystemClock.uptimeMillis()
        fun touch(action: Int, x: Float, y: Float) {
            ins.runOnMainSync {
                val event =
                    android.view.MotionEvent.obtain(
                        down,
                        android.os.SystemClock.uptimeMillis(),
                        action,
                        x,
                        y,
                        0,
                    )
                pv.dispatchTouchEvent(event)
                event.recycle()
            }
        }
        touch(android.view.MotionEvent.ACTION_DOWN, pv.width * .15f, pv.height * .5f)
        Thread.sleep(550)
        ins.runOnMainSync { assertEquals("长按应临时加速", 2f, controller.playbackParameters.speed, .1f) }
        touch(android.view.MotionEvent.ACTION_MOVE, pv.width * .35f, pv.height * .5f)
        Thread.sleep(150)
        ins.runOnMainSync {
            assertEquals("降低滑动灵敏度且按0.1档调节", 2.2f, controller.playbackParameters.speed, .11f)
        }
        touch(android.view.MotionEvent.ACTION_UP, pv.width * .35f, pv.height * .5f)
        Thread.sleep(150)
        ins.runOnMainSync { assertEquals(1f, controller.playbackParameters.speed, .01f) }
        touch(android.view.MotionEvent.ACTION_DOWN, pv.width * .15f, pv.height * .6f)
        touch(android.view.MotionEvent.ACTION_MOVE, pv.width * .15f, pv.height * .3f)
        touch(android.view.MotionEvent.ACTION_UP, pv.width * .15f, pv.height * .3f)
        scenario.onActivity { assertTrue("左侧竖滑应提升亮度", it.window.attributes.screenBrightness > .6f) }
        scenario.onActivity {
            pv.controllerShowTimeoutMs = 400
            pv.showController()
        }
        Thread.sleep(3400)
        scenario.onActivity { assertFalse("播放时控制栏应自动隐藏", pv.isControllerFullyVisible) }
        scenario.onActivity {
            it.findViewById<androidx.media3.ui.PlayerView>(R.id.cloud_player).apply {
                controllerShowTimeoutMs = 0
                showController()
            }
        }
        device.wait(Until.hasObject(By.res(context.packageName, "exo_play_pause")), 5000)
        device.executeShellCommand("screencap -p /data/local/tmp/player-portrait.png")
        // Verify native controls receive touches through the video gesture dispatcher.
        (device.wait(Until.findObject(By.res(context.packageName, "exo_play_pause")), 5000)
                ?: error("播放按钮未显示"))
            .click()
        val pauseUntil = System.currentTimeMillis() + 3000
        var paused = false
        while (!paused && System.currentTimeMillis() < pauseUntil) {
            ins.runOnMainSync { paused = !controller.playWhenReady }
            if (!paused) Thread.sleep(50)
        }
        assertTrue("原生播放按钮应暂停播放", paused)
        ins.runOnMainSync {
            controller.stop()
            controller.release()
        }
        scenario.close()
        context.stopService(Intent(context, PlaybackService::class.java))
        f.delete()
    }
}
