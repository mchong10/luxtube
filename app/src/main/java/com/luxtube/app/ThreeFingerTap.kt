package com.luxtube.app

import android.view.MotionEvent
import kotlin.math.abs

/** Watches raw touches for a short, still tap with three fingers. */
class ThreeFingerTap(private val slop: Int, private val onTap: () -> Unit) {
    enum class Result { PASS, CANCEL_CHILDREN, SWALLOW }

    private var armed = false
    private var startX = 0f
    private var startY = 0f

    fun feed(ev: MotionEvent): Result {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> armed = false
            MotionEvent.ACTION_POINTER_DOWN -> if (ev.pointerCount == 3 && !armed) {
                armed = true
                startX = ev.getX(0)
                startY = ev.getY(0)
                return Result.CANCEL_CHILDREN
            }
        }
        if (!armed) return Result.PASS
        val moved = abs(ev.getX(0) - startX) > slop || abs(ev.getY(0) - startY) > slop
        if (ev.actionMasked == MotionEvent.ACTION_UP && !moved && ev.eventTime - ev.downTime < 700) onTap()
        return Result.SWALLOW
    }
}
