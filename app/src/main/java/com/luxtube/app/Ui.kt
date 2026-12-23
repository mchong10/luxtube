package com.luxtube.app

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView

/** The one panel style used by every native view: dark, lightly rounded, with a thin edge. */
object Ui {
    const val RADIUS = 6

    private var mono: Typeface? = null

    fun mono(context: Context): Typeface = mono ?: Typeface.createFromAsset(
        context.applicationContext.assets, "font/JetBrainsMono.ttf"
    ).also { mono = it }

    fun panel(context: Context, fill: Int = R.color.surface, edge: Int = R.color.line) =
        GradientDrawable().apply {
            cornerRadius = context.dp(RADIUS).toFloat()
            setColor(context.getColor(fill))
            setStroke(context.dp(1), context.getColor(edge))
        }

    fun text(context: Context, value: CharSequence, size: Float = 14f, color: Int = R.color.text) =
        TextView(context).apply {
            text = value
            textSize = size
            typeface = mono(context)
            setTextColor(context.getColor(color))
        }

    fun button(context: Context, value: CharSequence, onClick: (TextView) -> Unit) =
        text(context, value, 14f, R.color.red).apply {
            gravity = Gravity.CENTER
            minHeight = context.dp(48)
            background = panel(context, edge = R.color.red)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick(this) }
        }
}

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
