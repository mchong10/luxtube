package com.luxtube.app

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView

/** Floating bottom bar: the three tabs, plus a filter button when the page offers filters. */
class NavPill(
    context: Context,
    onTab: (Tab) -> Unit,
    onFilters: () -> Unit,
) : LinearLayout(context) {

    enum class Tab(val label: String) { HOME("Home"), HISTORY("History"), SETTINGS("Settings") }

    private val tabs: Map<Tab, TextView>
    private val filters = item("Filters") { onFilters() }.apply {
        background = Ui.panel(context)
        visibility = GONE
    }

    init {
        gravity = Gravity.CENTER_VERTICAL
        val pill = LinearLayout(context).apply {
            background = Ui.panel(context)
            setPadding(context.dp(4), context.dp(4), context.dp(4), context.dp(4))
        }
        tabs = Tab.entries.associateWith { tab ->
            item(tab.label) { onTab(tab) }.also { pill.addView(it, LayoutParams(WRAP_CONTENT, context.dp(44))) }
        }
        addView(pill)
        addView(filters, LayoutParams(WRAP_CONTENT, context.dp(52)).apply { marginStart = context.dp(8) })
        select(Tab.HOME)
    }

    private fun item(label: String, onClick: () -> Unit) = Ui.text(context, label, 13f).apply {
        gravity = Gravity.CENTER
        setPadding(context.dp(14), 0, context.dp(14), 0)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    fun select(selected: Tab) {
        tabs.forEach { (tab, view) ->
            val on = tab == selected
            view.setTextColor(context.getColor(if (on) R.color.crust else R.color.text))
            view.background = if (on) Ui.panel(context, R.color.red, R.color.red) else null
        }
    }

    fun showFilters(show: Boolean) {
        filters.visibility = if (show) VISIBLE else GONE
    }
}
