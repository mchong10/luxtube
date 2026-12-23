package com.luxtube.app

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Shown instead of Chromium's error page when the main page fails to load. */
class OfflineView(context: Context, onRetry: () -> Unit) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(context.getColor(R.color.oled))
        isClickable = true
        addView(text(R.string.offline_title, 20f, R.color.text))
        addView(text(R.string.offline_body, 14f, R.color.text_dim))
        val button = Button(context).apply {
            setText(R.string.retry)
            isAllCaps = false
            stateListAnimator = null
            setTextColor(context.getColor(R.color.oled))
            background = GradientDrawable().apply {
                cornerRadius = context.dp(24).toFloat()
                setColor(context.getColor(R.color.lavender))
            }
            setOnClickListener { onRetry() }
        }
        addView(button, LayoutParams(context.dp(140), context.dp(48)).apply { topMargin = context.dp(24) })
        visibility = GONE
    }

    private fun text(res: Int, size: Float, color: Int) = TextView(context).apply {
        setText(res)
        textSize = size
        setTextColor(context.getColor(color))
        gravity = Gravity.CENTER
        setPadding(context.dp(32), context.dp(4), context.dp(32), context.dp(4))
    }
}
