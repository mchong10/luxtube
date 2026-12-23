package com.luxtube.app

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar

/** Small translucent panel that shows the brightness or volume level. */
class HudView(context: Context) : LinearLayout(context) {
    private val label = Ui.text(context, "").apply { gravity = Gravity.CENTER }
    private val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 100
        progressBackgroundTintList = ColorStateList.valueOf(context.getColor(R.color.track))
    }
    private val hide = Runnable { animate().alpha(0f).setDuration(180).withEndAction { visibility = GONE } }

    init {
        orientation = VERTICAL
        setPadding(context.dp(20), context.dp(12), context.dp(20), context.dp(12))
        background = Ui.panel(context)
        addView(label, LayoutParams(context.dp(160), LayoutParams.WRAP_CONTENT))
        addView(bar, LayoutParams(context.dp(160), context.dp(14)).apply { topMargin = context.dp(6) })
        visibility = GONE
        alpha = 0f
    }

    fun show(name: String, percent: Int, color: Int) {
        removeCallbacks(hide)
        animate().cancel()
        visibility = VISIBLE
        alpha = 1f
        label.text = "$name  $percent%"
        bar.progressTintList = ColorStateList.valueOf(context.getColor(color))
        bar.progress = percent
    }

    fun dismissSoon() {
        removeCallbacks(hide)
        postDelayed(hide, 600)
    }
}
