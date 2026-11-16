package dev.jianpan

import dev.jianpan.playback.*
import kotlin.math.roundToLong
import org.junit.Assert.*
import org.junit.Test

class VideoCadenceTest {
    @Test
    fun fractionalCadenceSurvivesAnOccasionalMissingFrame() {
        val cadence = VideoCadence()
        for (frame in 0..60) if (frame != 42)
            cadence.frame((frame * 1_000_000.0 * 1001 / 24000).roundToLong())
        assertEquals(24000f / 1001, cadence.frameRate(), .01f)
    }

    @Test
    fun seeksAndDiscontinuitiesDiscardThePreviousCadence() {
        val cadence = VideoCadence()
        for (frame in 0..20) cadence.frame((frame * 1_000_000.0 / 24).roundToLong())
        assertEquals(24f, cadence.frameRate(), .01f)
        cadence.frame((20 * 1_000_000.0 / 24).roundToLong())
        assertEquals(24f, cadence.frameRate(), .01f)
        cadence.frame(0)
        assertEquals(-1f, cadence.frameRate(), 0f)
        for (frame in 1..14) cadence.frame((frame * 1_000_000.0 / 30).roundToLong())
        assertEquals(30f, cadence.frameRate(), .01f)
        cadence.frame(10_000_000)
        assertEquals(-1f, cadence.frameRate(), 0f)
    }

    @Test
    fun variableOrInsufficientSamplesDoNotInventAFixedRate() {
        val cadence = VideoCadence()
        cadence.frame(0)
        var time = 0L
        repeat(48) {
            time += if (it % 2 == 0) 33_333 else 50_000
            cadence.frame(time)
        }
        assertEquals(-1f, cadence.frameRate(), 0f)
        cadence.reset()
        repeat(10) { cadence.frame(it * 41_708L) }
        assertEquals(-1f, cadence.frameRate(), 0f)
    }

    @Test
    fun frequentEventsCannotStarveTheOutputRateSampleWindow() {
        val output = OutputFrameRate()
        assertEquals(-1f, output.sample(0, 0, true), 0f)
        for (frame in 1..11) assertEquals(-1f, output.sample(frame, frame * 41_666_667L, true), 0f)
        assertEquals(24f, output.sample(12, 500_000_000, true), .01f)
        assertEquals(24f, output.sample(24, 1_000_000_000, true), .01f)
    }

    @Test
    fun pausesAndCounterReplacementDoNotBecomeLowFps() {
        val output = OutputFrameRate()
        output.sample(0, 0, true)
        assertEquals(24f, output.sample(24, 1_000_000_000, true), .01f)
        assertEquals(-1f, output.sample(24, 2_000_000_000, false), 0f)
        assertEquals(-1f, output.sample(24, 3_000_000_000, true), 0f)
        assertEquals(24f, output.sample(48, 4_000_000_000, true), .01f)
        assertEquals(-1f, output.sample(1, 5_000_000_000, true), 0f)
    }
}
