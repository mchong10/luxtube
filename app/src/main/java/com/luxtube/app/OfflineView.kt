package com.luxtube.app

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout

/** Shown instead of Chromium's error page when the main page fails to load. */
class OfflineView(context: Context, onRetry: () -> Unit) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(context.getColor(R.color.oled))
        isClickable = true
        addView(text(R.string.offline_title, 20f, R.color.text))
        addView(text(R.string.offline_body, 14f, R.color.text_dim))
        val button = Ui.button(context, context.getString(R.string.retry)) { onRetry() }
        addView(button, LayoutParams(context.dp(140), context.dp(48)).apply { topMargin = context.dp(24) })
        visibility = GONE
    }

    private fun text(res: Int, size: Float, color: Int) = Ui.text(context, context.getString(res), size, color).apply {
        gravity = Gravity.CENTER
        setPadding(context.dp(32), context.dp(4), context.dp(32), context.dp(4))
    }
}
