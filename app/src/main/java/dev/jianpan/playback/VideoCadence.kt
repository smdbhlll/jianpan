package dev.jianpan.playback

import kotlin.math.abs

/** Estimates content cadence from presentation timestamps, independently of decoder metadata. */
class VideoCadence {
    private val intervals = ArrayDeque<Long>()
    private var previous = -1L

    @Synchronized
    fun reset() {
        intervals.clear()
        previous = -1L
    }

    @Synchronized
    fun frame(presentationTimeUs: Long) {
        if (presentationTimeUs < 0) return
        if (previous >= 0) {
            val delta = presentationTimeUs - previous
            if (delta == 0L) return
            if (delta !in 1_000L..1_000_000L) intervals.clear()
            else {
                intervals.addLast(delta)
                if (intervals.size > 48) intervals.removeFirst()
            }
        }
        previous = presentationTimeUs
    }

    @Synchronized
    fun frameRate(): Float {
        if (intervals.size < 12) return -1f
        val sorted = intervals.sorted()
        val median = sorted[sorted.size / 2].toDouble()
        val matching = sorted.filter { abs(it - median) <= maxOf(500.0, median * .02) }
        // Do not claim a fixed cadence for variable-frame-rate content. Occasional missed output
        // frames may produce doubled intervals, which must not halve the estimated source rate.
        if (matching.size < sorted.size * .8) return -1f
        return (1_000_000.0 / matching.average()).toFloat()
    }
}

class OutputFrameRate {
    private var previousCount = -1
    private var previousTime = 0L
    private var previousPlaying = false
    private var rate = -1f

    fun reset() {
        previousCount = -1
        previousTime = 0
        previousPlaying = false
        rate = -1f
    }

    fun sample(count: Int, timeNs: Long, playing: Boolean): Float {
        val elapsed = timeNs - previousTime
        if (
            playing &&
                previousPlaying &&
                previousCount >= 0 &&
                count >= previousCount &&
                elapsed in 1..499_999_999L
        )
            return rate
        val delta = count - previousCount
        val valid =
            playing &&
                previousPlaying &&
                previousCount >= 0 &&
                delta >= 0 &&
                elapsed >= 500_000_000L
        previousCount = count
        previousTime = timeNs
        previousPlaying = playing
        rate = if (valid) (delta * 1_000_000_000.0 / elapsed).toFloat() else -1f
        return rate
    }
}
