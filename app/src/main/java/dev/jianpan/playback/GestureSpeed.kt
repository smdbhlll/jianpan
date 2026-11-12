package dev.jianpan.playback

import kotlin.math.abs
import kotlin.math.roundToInt

/** One screen width changes 1.5x; a small dead zone filters finger jitter. */
fun gestureSpeed(dx: Float, width: Float, density: Float): Float {
    val deadZone = 8f * density
    val distance = (abs(dx) - deadZone).coerceAtLeast(0f) * if (dx < 0) -1 else 1
    return ((2f + distance / width.coerceAtLeast(1f) * 1.5f).coerceIn(.5f, 5f) * 10).roundToInt() /
        10f
}
