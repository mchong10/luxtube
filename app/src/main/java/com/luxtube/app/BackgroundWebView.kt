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

    /** Called after a long downward swipe, with the height it started at. The page sees it too. */
    var onLongSwipeDown: ((startY: Float) -> Unit)? = null
    private var downX = 0f
    private var downY = 0f
    private var oneFinger = false

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(if (keepAlive) View.VISIBLE else visibility)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                oneFinger = true
            }
            MotionEvent.ACTION_POINTER_DOWN -> oneFinger = false
            MotionEvent.ACTION_UP -> {
                val dy = event.y - downY
                if (oneFinger && dy > height * 0.35f && dy > 2 * abs(event.x - downX)) onLongSwipeDown?.invoke(downY)
            }
        }
        return super.onTouchEvent(event)
    }
}
