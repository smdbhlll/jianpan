package dev.jianpan

import android.content.ComponentName
import android.content.Intent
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
    fun playsVideoAudioOnlyBackgroundAndLock() {
        val f = copyAsset("landscape.mp4")
        val scenario =
            ActivityScenario.launch<PlayerActivity>(
                Intent(context, PlayerActivity::class.java)
                    .putExtra("url", f.toURI().toString())
                    .putExtra("title", "测试视频")
            )
        device.wait(Until.hasObject(By.res("dev.jianpan:id/cloud_player")), 15000)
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
        device.wait(Until.hasObject(By.res("dev.jianpan:id/cloud_player")), 15000)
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
        device.wait(Until.hasObject(By.res("dev.jianpan:id/exo_play_pause")), 5000)
        device.executeShellCommand("screencap -p /data/local/tmp/player-portrait.png")
        // Verify native controls receive touches through the video gesture dispatcher.
        (device.wait(Until.findObject(By.res("dev.jianpan:id/exo_play_pause")), 5000)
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
