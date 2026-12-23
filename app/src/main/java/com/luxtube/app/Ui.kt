package com.luxtube.app

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView

/** The one panel style used by every native view: dark, lightly rounded, no outlines. */
object Ui {
    const val RADIUS = 8

    /** The chosen accent. R.color.red stands for it wherever a colour is named. */
    var accent: Int = 0xFFF38BA8.toInt()

    fun color(context: Context, id: Int) = if (id == R.color.red) accent else context.getColor(id)
    private val face = Typeface.create("sans-serif", Typeface.NORMAL)

    fun panel(context: Context, fill: Int = R.color.surface) = GradientDrawable().apply {
        cornerRadius = context.dp(RADIUS).toFloat()
        setColor(color(context, fill))
    }

    fun text(context: Context, value: CharSequence, size: Float = 14f, color: Int = R.color.text) =
        TextView(context).apply {
            text = value
            textSize = size
            typeface = face
            setTextColor(color(context, color))
        }

    fun button(context: Context, value: CharSequence, onClick: (TextView) -> Unit) =
        text(context, value, 14f, R.color.red).apply {
            gravity = Gravity.CENTER
            minHeight = context.dp(48)
            background = panel(context, R.color.surface2)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick(this) }
        }
}

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
