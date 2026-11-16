package dev.jianpan

import androidx.media3.common.Player
import dev.jianpan.playback.VideoDiagnostics
import org.junit.Assert.*
import org.junit.Test

class VideoDiagnosticsTest {
    @Test
    fun anUnspecifiedPeriodicSampleCannotEraseKnownInputMetadata() {
        val id = VideoDiagnostics.reset()
        VideoDiagnostics.update(id) { it.copy(frameRate = 24000f / 1001) }
        VideoDiagnostics.sample(id, -1f, 0, 60_000, Player.STATE_READY, true, 24000f / 1001, 24f)
        assertEquals(24000f / 1001, VideoDiagnostics.state.value.frameRate, .001f)
        assertEquals(24f, VideoDiagnostics.state.value.outputFrameRate, 0f)
        VideoDiagnostics.reset()
        assertEquals(-1f, VideoDiagnostics.state.value.frameRate, 0f)
    }

    @Test
    fun samplesKeepDropsAndBufferSeparateFromSourceFrameRate() {
        val id = VideoDiagnostics.reset()
        VideoDiagnostics.sample(id, 23.976f, 37, 12_500, Player.STATE_READY, true)
        val value = VideoDiagnostics.state.value
        assertEquals(37, value.droppedFrames)
        assertEquals(12_500, value.bufferedMs)
        assertEquals("23.976 fps", VideoDiagnostics.frameRateText(value.frameRate))
        assertEquals("12.5 秒", VideoDiagnostics.bufferText(value.bufferedMs))
        assertEquals("播放中", VideoDiagnostics.playbackStateText(value))
    }

    @Test
    fun switchingModesClearsCountersAndRejectsOldDecoderCallbacks() {
        val old = VideoDiagnostics.reset()
        VideoDiagnostics.sample(old, 60f, 99, 5000, Player.STATE_READY, true)
        val current = VideoDiagnostics.reset()
        VideoDiagnostics.update(old) { it.copy(decoder = "stale", codecError = "old error") }
        VideoDiagnostics.sample(old, 60f, 999, 9999, Player.STATE_READY, true)
        assertEquals(0, VideoDiagnostics.state.value.droppedFrames)
        assertEquals(0, VideoDiagnostics.state.value.bufferedMs)
        assertEquals("尚未初始化", VideoDiagnostics.state.value.decoder)
        assertEquals("", VideoDiagnostics.state.value.codecError)
        VideoDiagnostics.update(current) { it.copy(decoder = "current") }
        assertEquals("current", VideoDiagnostics.state.value.decoder)
    }

    @Test
    fun absentOrInvalidMetadataDoesNotClaimZeroFpsOrNegativeMetrics() {
        for (value in listOf(-1f, 0f, Float.NaN, Float.POSITIVE_INFINITY)) assertEquals(
            "未报告",
            VideoDiagnostics.frameRateText(value),
        )
        assertEquals("24 fps", VideoDiagnostics.frameRateText(24f))
        val id = VideoDiagnostics.reset()
        VideoDiagnostics.sample(id, Float.NaN, -3, -100, Player.STATE_BUFFERING, false)
        val value = VideoDiagnostics.state.value
        assertEquals("未报告", VideoDiagnostics.frameRateText(value.frameRate))
        assertEquals(0, value.droppedFrames)
        assertEquals("0.0 秒", VideoDiagnostics.bufferText(value.bufferedMs))
        assertEquals("缓冲中", VideoDiagnostics.playbackStateText(value))
    }
}
