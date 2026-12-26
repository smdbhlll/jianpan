package dev.jianpan.playback

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerView

/** Gestures begin only on video; buttons and the timeline keep their native touch handling. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class GesturePlayerView(context: Context, attrs: AttributeSet? = null) :
    PlayerView(context, attrs) {
    var videoGesture: OnTouchListener? = null
    var controlsLocked = false
    private var gesturing = false
    internal val danmaku: DanmakuView

    init {
        val frame = findViewById<View>(androidx.media3.ui.R.id.exo_content_frame)
        val container = frame.parent as ViewGroup
        danmaku = DanmakuView(context, frame)
        container.addView(danmaku, container.indexOfChild(frame) + 1)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            gesturing =
                controlsLocked || !touchesControl(this, event.rawX.toInt(), event.rawY.toInt())
            if (gesturing) parent?.requestDisallowInterceptTouchEvent(true)
        }
        if (gesturing && videoGesture != null) {
            val handled = videoGesture!!.onTouch(this, event)
            if (
                event.actionMasked == MotionEvent.ACTION_UP ||
                    event.actionMasked == MotionEvent.ACTION_CANCEL
            ) {
                gesturing = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            return handled
        }
        return super.dispatchTouchEvent(event)
    }

    private fun touchesControl(view: View, x: Int, y: Int): Boolean {
        if (view.visibility != View.VISIBLE || view.alpha < .1f) return false
        val rect = Rect()
        if (!view.getGlobalVisibleRect(rect) || !rect.contains(x, y)) return false
        // Media3's full-size control container can itself be clickable. It must not
        // consume the entire video area while the controls are visible.
        if (view is DefaultTimeBar || view !is ViewGroup && view.isClickable) return true
        if (view is ViewGroup)
            for (i in view.childCount - 1 downTo 0) if (touchesControl(view.getChildAt(i), x, y))
                return true
        return false
    }
}
