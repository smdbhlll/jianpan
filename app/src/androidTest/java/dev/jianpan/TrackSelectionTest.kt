package dev.jianpan

import android.content.ComponentName
import android.content.Intent
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.playback.PlaybackService
import dev.jianpan.playback.PlayerActivity
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class TrackSelectionTest {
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
        val until = System.currentTimeMillis() + 15000
        while (System.currentTimeMillis() < until) {
            var value = false
            ins.runOnMainSync { value = condition() }
            if (value) return
            Thread.sleep(80)
        }
        fail(message)
    }

    @Test
    fun selectsTwoAudioAndSubtitleTracksAndDisablesSubtitlesDuringPlayback() {
        Configurator.getInstance().waitForIdleTimeout = 300
        val file = File(app.cacheDir, "multi-track.mkv")
        ins.context.assets.open("multi-track.mkv").use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        var controller: MediaController? = null
        try {
            ActivityScenario.launch<PlayerActivity>(
                    Intent(app, PlayerActivity::class.java)
                        .putExtra("url", file.toURI().toString())
                        .putExtra("title", "多音轨与字幕测试")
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
                    eventually("Multi-track sample must decode") {
                        c.isPlaying && c.videoSize.width == 640
                    }
                    ins.runOnMainSync {
                        c.repeatMode = Player.REPEAT_MODE_ONE
                        assertEquals(
                            2,
                            c.currentTracks.groups
                                .filter { it.type == C.TRACK_TYPE_AUDIO }
                                .sumOf { it.length },
                        )
                        assertEquals(
                            2,
                            c.currentTracks.groups
                                .filter { it.type == C.TRACK_TYPE_TEXT }
                                .sumOf { it.length },
                        )
                        c.seekTo(5000)
                    }
                    scenario.onActivity {
                        it.findViewById<PlayerView>(R.id.cloud_player).apply {
                            controllerShowTimeoutMs = 0
                            showController()
                        }
                        it.findViewById<android.view.View>(R.id.player_speed).performClick()
                    }
                    (device.wait(Until.findObject(By.text("1.5×")), 5000)
                            ?: error("Missing speed menu"))
                        .click()
                    eventually("Playback speed must change") {
                        kotlin.math.abs(c.playbackParameters.speed - 1.5f) < .01f
                    }
                    assertTrue(device.wait(Until.gone(By.text("播放速度")), 5000))
                    ins.runOnMainSync { c.setPlaybackSpeed(1f) }
                    fun menu(subtitles: Boolean = false) {
                        scenario.onActivity {
                            it.findViewById<PlayerView>(R.id.cloud_player).apply {
                                controllerShowTimeoutMs = 0
                                showController()
                            }
                            it.findViewById<android.view.View>(R.id.player_tracks).performClick()
                        }
                        assertTrue(device.wait(Until.hasObject(By.text("音轨与字幕")), 5000))
                        (device.wait(Until.findObject(By.text(if (subtitles) "字幕" else "音轨")), 5000)
                                ?: error("Missing track submenu"))
                            .click()
                    }
                    fun choose(prefix: String) {
                        repeat(3) {
                            if (device.wait(Until.hasObject(By.textStartsWith(prefix)), 500))
                                return@repeat
                            device.swipe(
                                device.displayWidth * 3 / 4,
                                device.displayHeight * 4 / 5,
                                device.displayWidth * 3 / 4,
                                device.displayHeight / 3,
                                20,
                            )
                        }
                        (device.wait(Until.findObject(By.textStartsWith(prefix)), 5000)
                                ?: error("Missing $prefix"))
                            .click()
                        assertTrue(
                            "Track menu must close after selection",
                            device.wait(Until.gone(By.desc("返回上级菜单")), 5000),
                        )
                    }
                    fun selected(type: Int, language: String) =
                        c.currentTracks.groups.any { group ->
                            group.type == type &&
                                (0 until group.length).any {
                                    group.isTrackSelected(it) &&
                                        group.getTrackFormat(it).language == language
                                }
                        }
                    scenario.onActivity {
                        it.findViewById<android.view.View>(R.id.player_audio).performClick()
                    }
                    eventually("Audio-only mode must disable video") {
                        C.TRACK_TYPE_VIDEO in c.trackSelectionParameters.disabledTrackTypes
                    }
                    menu()
                    choose("音轨 2")
                    eventually("Japanese audio track must become selected") {
                        selected(C.TRACK_TYPE_AUDIO, "ja") || selected(C.TRACK_TYPE_AUDIO, "jpn")
                    }
                    ins.runOnMainSync {
                        assertTrue(
                            C.TRACK_TYPE_VIDEO in c.trackSelectionParameters.disabledTrackTypes
                        )
                    }
                    scenario.onActivity {
                        it.findViewById<android.view.View>(R.id.player_audio).performClick()
                    }
                    menu(true)
                    choose("字幕 1")
                    eventually("English subtitles must emit decoded cues") {
                        selected(C.TRACK_TYPE_TEXT, "en") &&
                            c.currentCues.cues.any {
                                it.text.toString().contains("Subtitle EN sample")
                            }
                    }
                    scenario.onActivity { activity ->
                        val subtitle =
                            activity.findViewById<PlayerView>(R.id.cloud_player).subtitleView!!
                        val style =
                            subtitle.javaClass
                                .getDeclaredField("style")
                                .apply { isAccessible = true }
                                .get(subtitle) as androidx.media3.ui.CaptionStyleCompat
                        assertEquals(android.graphics.Color.TRANSPARENT, style.backgroundColor)
                        assertEquals(android.graphics.Color.TRANSPARENT, style.windowColor)
                        assertEquals(android.graphics.Color.WHITE, style.foregroundColor)
                        assertEquals(
                            androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                            style.edgeType,
                        )
                        assertEquals(
                            false,
                            subtitle.javaClass
                                .getDeclaredField("applyEmbeddedStyles")
                                .apply { isAccessible = true }
                                .get(subtitle),
                        )
                    }
                    menu(true)
                    choose("字幕 2")
                    eventually("Chinese subtitles must replace English cues") {
                        c.currentCues.cues.any { it.text.toString().contains("字幕轨道二") } &&
                            c.currentCues.cues.none {
                                it.text.toString().contains("Subtitle EN sample")
                            }
                    }
                    scenario.onActivity {
                        it.findViewById<PlayerView>(R.id.cloud_player).hideController()
                    }
                    assertTrue(device.wait(Until.gone(By.text("字幕设置已更新")), 3000))
                    device.executeShellCommand(
                        "screencap -p /data/local/tmp/jianpan-multi-subtitles.png"
                    )
                    menu(true)
                    device.executeShellCommand(
                        "screencap -p /data/local/tmp/jianpan-track-menu.png"
                    )
                    choose("关闭字幕")
                    eventually("Disabling subtitles must clear cues") {
                        C.TRACK_TYPE_TEXT in c.trackSelectionParameters.disabledTrackTypes &&
                            c.currentCues.cues.isEmpty()
                    }
                    menu()
                    choose("自动音轨")
                    eventually(
                        "Automatic audio must clear its override and preserve disabled subtitles"
                    ) {
                        c.trackSelectionParameters.overrides.values.none {
                            it.type == C.TRACK_TYPE_AUDIO
                        } && C.TRACK_TYPE_TEXT in c.trackSelectionParameters.disabledTrackTypes
                    }
                    ins.runOnMainSync {
                        assertTrue(
                            "Changing tracks must keep playback position",
                            c.currentPosition > 4000,
                        )
                        assertTrue(
                            "Track selection must leave video enabled",
                            C.TRACK_TYPE_VIDEO !in c.trackSelectionParameters.disabledTrackTypes,
                        )
                    }
                }
        } finally {
            ins.runOnMainSync {
                controller?.release()
                PlaybackService.endPlayback(app)
            }
            file.delete()
        }
    }
}
