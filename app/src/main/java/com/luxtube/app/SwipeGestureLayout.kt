package com.luxtube.app

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Wraps the fullscreen video. It only takes over a touch once it is clearly a vertical drag,
 * so taps, double taps and horizontal swipes reach YouTube's own controls untouched.
 */
class SwipeGestureLayout(context: Context) : FrameLayout(context) {

    enum class Side { LEFT, RIGHT }

    interface Listener {
        fun onSwipeStart(side: Side)

        /** [fraction] is the distance since the start as a share of the swipe range; up is positive. */
        fun onSwipe(side: Side, fraction: Float)
        fun onSwipeEnd()
    }

    var listener: Listener? = null
    var swipesEnabled = true

    /** Share of the height that equals a full 0 to 100% change. Tuned per posture. */
    var swipeRange = 0.7f

    /** Share of the width on each side that reacts to swipes. */
    var zoneWidth = 0.5f

    private val slop = ViewConfiguration.get(context).scaledTouchSlop * 1.5f
    private var downX = 0f
    private var downY = 0f
    private var startY = 0f
    private var side: Side? = null
    private var dragging = false

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                dragging = false
                side = if (swipesEnabled) sideFor(ev.x, ev.y) else null
            }
            MotionEvent.ACTION_POINTER_DOWN -> side = null
            MotionEvent.ACTION_MOVE -> {
                val s = side ?: return false
                val dx = abs(ev.x - downX)
                val dy = abs(ev.y - downY)
                if (dy > slop && dy > dx * 1.5f) {
                    dragging = true
                    startY = ev.y
                    listener?.onSwipeStart(s)
                    return true
                }
                if (dx > slop) side = null
            }
        }
        return false
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val s = side
        if (!dragging || s == null) return true
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> listener?.onSwipe(s, (startY - ev.y) / (height * swipeRange))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                listener?.onSwipeEnd()
            }
        }
        return true
    }

    /** Null near the top and bottom edges, which belong to system gestures. */
    private fun sideFor(x: Float, y: Float): Side? = when {
        y < height * 0.08f || y > height * 0.88f -> null
        x < width * zoneWidth -> Side.LEFT
        x > width * (1 - zoneWidth) -> Side.RIGHT
        else -> null
    }
}
