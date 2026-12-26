package dev.jianpan

import dev.jianpan.playback.DanmakuClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuClockTest {
    @Test
    fun positionCorrectionsKeepMovingForwardAndConverge() {
        val clock = DanmakuClock()
        var previous = clock.sample(0, 1_185_080, 1f)
        for (frame in 1L..150L) {
            val elapsed = frame * 16L
            // The first update reports a position one millisecond behind the previous frame.
            val media = 1_185_080 + elapsed + if (frame < 50) -17 else 30
            val position = clock.sample(elapsed, media, 1f)
            assertTrue(position - previous in 14L..18L)
            previous = position
        }
        assertEquals(1_187_510L, previous)
    }

    @Test
    fun pausesFreezeMotionAndSeeksApplyEvenWhilePaused() {
        val clock = DanmakuClock()
        assertEquals(2000L, clock.sample(0, 2000, 2f))
        assertEquals(2032L, clock.sample(16, 2032, 2f))
        assertEquals(2032L, clock.sample(32, 2030, 0f))
        assertEquals(2032L, clock.sample(10_000, 2030, 0f))
        clock.reset()
        assertEquals(1900L, clock.sample(10_001, 1900, 0f))
        assertEquals(1900L, clock.sample(20_000, 1900, .5f))
        assertEquals(1908L, clock.sample(20_016, 1908, .5f))
    }
}
