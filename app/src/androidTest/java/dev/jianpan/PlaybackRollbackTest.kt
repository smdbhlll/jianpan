package dev.jianpan

import android.content.ComponentName
import android.content.Intent
import android.view.View
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.CloudProvider
import dev.jianpan.playback.*
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackRollbackTest {
    @Test
    fun originalQueuePolicyRendersAndPreservesReadOnlyVideoInformation() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val app = ins.targetContext.applicationContext as CloudApp
        val original = app.profile.id
        val file = File(app.cacheDir, "rollback-video.mp4")
        ins.context.assets.open("landscape.mp4").use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        var controller: MediaController? = null
        try {
            ins.runOnMainSync {
                PlaybackService.endPlayback(app)
                app.ensureProvider(CloudProvider.CLOUD115)
            }
            ActivityScenario.launch<PlayerActivity>(
                    Intent(app, PlayerActivity::class.java)
                        .putExtra("url", file.toURI().toString())
                        .putExtra("title", "回退播放验证")
                )
                .use { scenario ->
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
                    val c = future.get(15, TimeUnit.SECONDS)
                    controller = c
                    ins.runOnMainSync { c.repeatMode = Player.REPEAT_MODE_ONE }
                    val until = System.currentTimeMillis() + 20000
                    while (System.currentTimeMillis() < until) {
                        val d = VideoDiagnostics.state.value
                        if (
                            d.rendered &&
                                d.frameRate > 0 &&
                                d.timestampFrameRate > 0 &&
                                d.outputFrameRate > 0 &&
                                d.displayRefreshRate > 0
                        )
                            break
                        Thread.sleep(100)
                    }
                    val d = VideoDiagnostics.state.value
                    assertTrue(d.rendered && d.isPlaying)
                    assertEquals(24f, d.frameRate, .1f)
                    assertEquals(24f, d.timestampFrameRate, .1f)
                    assertTrue(d.outputFrameRate > 0)
                    assertTrue(d.displayRefreshRate > 0)
                    ins.runOnMainSync {
                        val service =
                            PlaybackService::class
                                .java
                                .getDeclaredField("activeService")
                                .apply { isAccessible = true }
                                .get(null)
                        val session =
                            PlaybackService::class
                                .java
                                .getDeclaredField("session")
                                .apply { isAccessible = true }
                                .get(service) as MediaSession
                        val player = session.player as ExoPlayer
                        val index =
                            (0 until player.rendererCount).first {
                                player.getRendererType(it) == C.TRACK_TYPE_VIDEO
                            }
                        val codec =
                            MediaCodecRenderer::class
                                .java
                                .getDeclaredField("codec")
                                .apply { isAccessible = true }
                                .get(player.getRenderer(index))
                        assertEquals("SynchronousMediaCodecAdapter", codec.javaClass.simpleName)
                    }
                    scenario.onActivity {
                        assertEquals(0, it.window.attributes.preferredDisplayModeId)
                        it.findViewById<PlayerView>(R.id.cloud_player).showController()
                        it.findViewById<View>(R.id.player_info).performClick()
                    }
                    val device = UiDevice.getInstance(ins)
                    assertTrue(device.wait(Until.hasObject(By.textContains("送显帧率：")), 10000))
                    assertTrue(device.hasObject(By.textContains("当前缓冲：")))
                    assertFalse(device.hasObject(By.text("原画卡顿时自动转码")))
                    assertFalse(device.hasObject(By.text("系统默认")))
                    device.takeScreenshot(
                        File(app.getExternalFilesDir(null), "rollback-video-info.png")
                    )
                }
        } finally {
            ins.runOnMainSync {
                controller?.release()
                PlaybackService.endPlayback(app)
                app.activateProfile(original)
            }
            file.delete()
        }
    }
}
