package dev.jianpan.playback

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import android.view.animation.AnimationUtils
import androidx.media3.common.Player
import kotlin.math.min

/** A sibling of the video frame so zooming the picture never enlarges or crops the text. */
internal class DanmakuView(context: Context, private val frame: View) : View(context), Player.Listener {
    private data class Line(
        val comment: Danmaku,
        val text: String,
        val size: Float,
        val width: Float,
        val row: Int,
        val duration: Long,
    ) {
        val fixed get() = comment.mode >= 4
    }

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        strokeJoin = Paint.Join.ROUND
    }
    private val viewport = Rect()
    private val bounds = Rect()
    private val active = ArrayList<Line>()
    private val timeline = DanmakuClock()
    private var player: Player? = null
    private var comments = emptyList<Danmaku>()
    private var style = DanmakuStyle()
    private var offsetMs = 0L
    private var maxSize = 25
    private var cursor = 0
    private var previousMs = Long.MIN_VALUE
    private val wake = Runnable { invalidate() }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        frame.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> invalidate() }
    }

    fun bind(value: Player?) {
        if (value === player) return
        player?.removeListener(this)
        player = value
        value?.addListener(this)
        resetPosition()
        invalidate()
    }

    private fun resetPosition() {
        timeline.reset()
        previousMs = Long.MIN_VALUE
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (reason != Player.DISCONTINUITY_REASON_INTERNAL) resetPosition()
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) resetPosition()
        if (visibility == VISIBLE) invalidate()
    }

    fun update(data: List<Danmaku>, options: DanmakuStyle, delay: Long, show: Boolean) {
        if (comments !== data || style != options || delay != offsetMs) {
            if (comments !== data) {
                timeline.reset()
                maxSize = data.maxOfOrNull { it.size } ?: 25
            }
            comments = data
            style = options
            offsetMs = delay
            previousMs = Long.MIN_VALUE
            active.clear()
        }
        val display = show && data.isNotEmpty()
        visibility = if (display) VISIBLE else GONE
        if (display) invalidate() else removeCallbacks(wake)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(wake)
        super.onDetachedFromWindow()
    }

    private fun seek(startMs: Long) {
        active.clear()
        var low = 0
        var high = comments.size
        while (low < high) {
            val mid = (low + high) / 2
            if (comments[mid].timeMs < startMs) low = mid + 1 else high = mid
        }
        cursor = low
    }

    override fun onDraw(canvas: Canvas) {
        val clock = player ?: return
        removeCallbacks(wake)
        if (comments.isEmpty() || !isShown || windowVisibility != VISIBLE || clock.playbackState == Player.STATE_IDLE) return
        frame.getHitRect(bounds)
        if (!bounds.intersect(0, 0, width, height)) return
        val portrait = height >= width
        bounds.bottom = bounds.top + bounds.height() * style.area(portrait) / 100
        if (bounds.isEmpty) return
        val speed = if (clock.isPlaying) clock.playbackParameters.speed else 0f
        val now = timeline.sample(AnimationUtils.currentAnimationTimeMillis(), clock.currentPosition, speed) - offsetMs
        val duration = 600_000L / style.speed
        val lookback = maxOf(duration, 4000L)
        // A delayed frame can still share visible lines with its predecessor. Keep their rows.
        if (viewport != bounds || previousMs == Long.MIN_VALUE || now < previousMs || now - previousMs >= lookback) {
            viewport.set(bounds)
            seek(now - lookback)
        }
        previousMs = now
        for (i in active.lastIndex downTo 0) {
            val line = active[i]
            if (now - line.comment.timeMs >= line.duration) active.removeAt(i)
        }
        val baseSize = (if (portrait) 16f else 18f) * density * style.font / 100f
        val lineHeight = min(viewport.height().toFloat(), baseSize * maxSize / 25f * 1.45f)
        val rows = (viewport.height() / lineHeight).toInt().coerceAtLeast(1)
        // Bound text measurement when a seek lands in a flood of simultaneous comments.
        var attempts = rows * 8
        while (cursor < comments.size && comments[cursor].timeMs <= now) {
            val comment = comments[cursor++]
            val lifetime = if (comment.mode >= 4) 4000L else duration
            if (now - comment.timeMs < lifetime && active.size < rows * 6 && attempts > 0) {
                attempts--
                place(comment, lifetime, baseSize, lineHeight, rows)
            }
        }
        val save = canvas.save()
        canvas.clipRect(viewport)
        for (i in active.indices) drawLine(canvas, active[i], lineHeight, now)
        canvas.restoreToCount(save)
        if (speed == 0f) return
        if (active.isNotEmpty()) postInvalidateOnAnimation()
        else if (cursor < comments.size) {
            val wait = (comments[cursor].timeMs - now) / speed
            postDelayed(wake, wait.toLong().coerceIn(1L, 5000L))
        }
    }

    private fun place(comment: Danmaku, duration: Long, base: Float, height: Float, rows: Int) {
        val text = if (style.nicknames && comment.user.isNotBlank()) comment.user + "：" + comment.text else comment.text
        paint.textSize = min(base * comment.size / 25f, height / 1.35f)
        var measured = paint.measureText(text)
        val width = viewport.width().toFloat()
        val fixed = comment.mode >= 4
        if (fixed && measured > width) {
            paint.textSize *= width / measured
            measured = width
        }
        val bottom = comment.mode == 4
        for (index in 0 until rows) {
            val row = if (bottom) rows - 1 - index else index
            if (active.none { it.row == row && collides(it, comment.timeMs, measured, fixed) }) {
                active.add(Line(comment, text, paint.textSize, measured, row, duration))
                return
            }
        }
        if (!style.avoidOverlap) active.add(Line(comment, text, paint.textSize, measured, cursor % rows, duration))
    }

    // Both lines travel in the same time. Check the gap at entry and when the leader exits.
    private fun collides(leader: Line, timeMs: Long, width: Float, fixed: Boolean): Boolean {
        if (fixed || leader.fixed) return true
        val progress = (timeMs - leader.comment.timeMs).toFloat() / leader.duration
        val widest = maxOf(leader.width, width)
        return progress * (viewport.width() + widest) < widest + 8 * density
    }

    private fun drawLine(canvas: Canvas, line: Line, height: Float, now: Long) {
        val progress = (now - line.comment.timeMs).toFloat() / line.duration
        val x =
            if (line.fixed) viewport.exactCenterX() - line.width / 2
            else viewport.right - (viewport.width() + line.width) * progress
        paint.textSize = line.size
        val y = viewport.top + (line.row + .5f) * height - (paint.ascent() + paint.descent()) / 2
        val alpha = style.opacity * 255 / 100
        if (style.outline) {
            paint.style = Paint.Style.STROKE
            paint.color = Color.BLACK
            paint.alpha = alpha
            paint.strokeWidth = line.size * .13f
            canvas.drawText(line.text, x, y, paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = line.comment.color
        paint.alpha = alpha
        canvas.drawText(line.text, x, y, paint)
    }
}
