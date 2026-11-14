package dev.jianpan

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import dev.jianpan.ui.ImageZoomState
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ImageZoomTest {
    private class FrameClock(private val afterFrame: () -> Unit = {}) : MonotonicFrameClock {
        private var nanos = 0L

        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            currentCoroutineContext().ensureActive()
            nanos += 16_000_000L
            return onFrame(nanos).also { afterFrame() }
        }
    }

    private fun state() =
        ImageZoomState().apply {
            updateViewport(Size(400f, 600f))
            updateImage(Size(800f, 1200f))
        }

    @Test
    fun doubleTapZoomsAroundTouchedPointThenResetsBothScaleAndPan() {
        val state = state()
        val frames = mutableListOf<Float>()
        val clock = FrameClock { frames.add(state.scale) }
        runBlocking(clock) { state.doubleTap(Offset(150f, 200f)) }
        assertTrue(frames.count { it > 1f && it < 2.5f } > 2)
        assertTrue(frames.zipWithNext().all { (a, b) -> b >= a })
        assertEquals(2.5f, state.scale, .001f)
        assertEquals(Offset(75f, 150f), state.offset)
        frames.clear()
        runBlocking(clock) { state.doubleTap(Offset(250f, 400f)) }
        assertTrue(frames.count { it > 1f && it < 2.5f } > 2)
        assertTrue(frames.zipWithNext().all { (a, b) -> b <= a })
        assertEquals(1f, state.scale, .001f)
        assertEquals(Offset.Zero, state.offset)
    }

    @Test
    fun sameFingerMovementHasSameDisplacementAtEveryZoom() {
        for (zoom in listOf(1.5f, 2.5f, 6f)) {
            val state = state()
            state.transform(Offset(200f, 300f), Offset.Zero, zoom)
            state.transform(Offset(200f, 300f), Offset(45f, -60f), 1f)
            assertEquals(Offset(45f, -60f), state.offset)
        }
    }

    @Test
    fun pinchKeepsPointUnderFingersAndClampsActualImageEdges() {
        val state = state()
        val finger = Offset(160f, 240f)
        state.transform(finger, Offset.Zero, 2f)
        assertEquals(Offset(40f, 60f), state.offset)
        state.transform(finger, Offset(9000f, -9000f), 1f)
        assertEquals(Offset(200f, -300f), state.offset)
        state.transform(finger, Offset.Zero, .1f)
        assertEquals(1f, state.scale, .001f)
        assertEquals(Offset.Zero, state.offset)
        state.updateImage(Size(1000f, 100f))
        runBlocking(FrameClock()) { state.doubleTap(Offset(200f, 300f)) }
        state.transform(finger, Offset(50f, 70f), 1f)
        assertEquals(Offset(50f, 0f), state.offset)
    }

    @Test
    fun draggingTakesOverAtTheVisibleScaleWithoutFinishingTheAnimation() {
        val state = state()
        var interruptedScale = 0f
        val clock = FrameClock {
            if (interruptedScale == 0f && state.scale > 1.2f && state.scale < 2.4f) {
                interruptedScale = state.scale
                state.transform(Offset(200f, 300f), Offset(20f, 15f), 1f)
            }
        }
        runBlocking(clock) { launch { state.doubleTap(Offset(200f, 300f)) }.join() }
        assertTrue(interruptedScale > 1f)
        assertEquals(interruptedScale, state.scale, .001f)
        assertEquals(Offset(20f, 15f), state.offset)
    }
}
