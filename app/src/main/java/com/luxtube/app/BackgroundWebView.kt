package com.luxtube.app

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView
import kotlin.math.abs

/** Never tells Chromium the window is hidden, so media keeps playing with the screen off. */
class BackgroundWebView(context: Context) : WebView(context) {
    var keepAlive = true

    /** A downward drag the app takes over from the page. */
    interface Dragger {
        fun canDrag(startY: Float): Boolean
        fun onDragStart()
        fun onDrag(distance: Float)

        /** [speed] is in pixels per second, positive downwards. */
        fun onDragEnd(distance: Float, speed: Float, cancelled: Boolean)
    }

    var dragger: Dragger? = null
    private var downX = 0f
    private var downY = 0f
    private var startRawY = 0f
    private var lastRawY = 0f
    private var lastTime = 0L
    private var speed = 0f
    private var watching = false
    private var dragging = false

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(if (keepAlive) View.VISIBLE else visibility)
    }

    // Screen coordinates throughout, because the view itself moves while it is dragged.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val dragger = dragger ?: return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                dragging = false
                watching = dragger.canDrag(event.y)
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (!dragging) watching = false
            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    val time = event.eventTime
                    if (time > lastTime) speed = (event.rawY - lastRawY) * 1000f / (time - lastTime)
                    lastTime = time
                    lastRawY = event.rawY
                    dragger.onDrag(event.rawY - startRawY)
                    return true
                }
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                val slop = 48 * resources.displayMetrics.density
                // Heading sideways or upwards first means this is a seek or a scroll.
                if (watching && (abs(dx) > slop / 2 && abs(dx) > dy || dy < -slop / 4)) watching = false
                if (watching && dy > slop && dy > 2 * abs(dx)) {
                    dragging = true
                    startRawY = event.rawY
                    lastRawY = event.rawY
                    lastTime = event.eventTime
                    speed = 0f
                    // The page must not treat the rest of this touch as a tap or a scroll.
                    MotionEvent.obtain(event).let {
                        it.action = MotionEvent.ACTION_CANCEL
                        super.onTouchEvent(it)
                        it.recycle()
                    }
                    dragger.onDragStart()
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                // A finger that rests before lifting has no speed left.
                if (event.eventTime - lastTime > 100) speed = 0f
                dragger.onDragEnd(event.rawY - startRawY, speed, event.actionMasked == MotionEvent.ACTION_CANCEL)
                return true
            }
        }
        return if (dragging) true else super.onTouchEvent(event)
    }
}
