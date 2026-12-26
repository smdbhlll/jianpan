package dev.jianpan.playback

import kotlin.math.abs
import kotlin.math.roundToLong

/** MediaController periodically corrects its position estimate. Keep motion tied to frame time
 * between updates, then settle small corrections without reversing a scrolling comment. */
internal class DanmakuClock {
    private var lastFrameMs = -1L
    private var lastSpeed = 0f
    private var position = 0.0

    fun reset() {
        lastFrameMs = -1L
    }

    fun sample(frameMs: Long, mediaMs: Long, speed: Float): Long {
        val elapsed = (frameMs - lastFrameMs).coerceAtLeast(0)
        val advance = if (speed > 0f) elapsed * lastSpeed.toDouble() else 0.0
        val predicted = position + advance
        val error = mediaMs - predicted
        if (lastFrameMs < 0 || abs(error) > 500) {
            position = mediaMs.toDouble()
        } else if (advance > 0) {
            // Correct over several frames, limiting the change in scrolling speed to 10%.
            val correction = error * (elapsed / 300.0).coerceAtMost(1.0)
            position = predicted + correction.coerceIn(-advance * .1, advance * .1)
        }
        lastFrameMs = frameMs
        lastSpeed = speed
        return position.roundToLong()
    }
}
