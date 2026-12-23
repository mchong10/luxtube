package com.luxtube.app

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

/** The feed's filter chips, listed in a panel above the bottom bar. */
class FilterSheet(context: Context) : FrameLayout(context) {
    private val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
    }

    init {
        setBackgroundColor(context.getColor(R.color.oled) and 0x99FFFFFF.toInt())
        val scroll = ScrollView(context).apply {
            background = Ui.panel(context)
            isClickable = true
            addView(column)
        }
        addView(scroll, LayoutParams(context.dp(260), WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            setMargins(0, context.dp(48), 0, context.dp(84))
        })
        setOnClickListener { close() }
        visibility = GONE
    }

    fun open(filters: List<Pair<String, Boolean>>, onPick: (Int) -> Unit) {
        column.removeAllViews()
        filters.forEachIndexed { index, (label, selected) ->
            val button = Ui.button(context, label) {
                close()
                onPick(index)
            }
            if (selected) {
                button.background = Ui.panel(context, R.color.red)
                button.setTextColor(context.getColor(R.color.oled))
            } else {
                button.background = Ui.panel(context, R.color.surface2)
                button.setTextColor(context.getColor(R.color.text))
            }
            column.addView(button, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = context.dp(4) })
        }
        visibility = VISIBLE
    }

    fun close() {
        visibility = GONE
    }
}
