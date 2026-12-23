package com.luxtube.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/** Small translucent pill that shows the brightness or volume level. */
class HudView(context: Context) : LinearLayout(context) {
    private val label = TextView(context).apply {
        setTextColor(context.getColor(R.color.text))
        textSize = 14f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
    }
    private val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 100
        progressBackgroundTintList = ColorStateList.valueOf(context.getColor(R.color.track))
    }
    private val hide = Runnable { animate().alpha(0f).setDuration(180).withEndAction { visibility = GONE } }

    init {
        orientation = VERTICAL
        setPadding(context.dp(20), context.dp(12), context.dp(20), context.dp(12))
        background = GradientDrawable().apply {
            cornerRadius = context.dp(22).toFloat()
            setColor(context.getColor(R.color.surface))
        }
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

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
