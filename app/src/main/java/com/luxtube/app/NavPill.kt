package com.luxtube.app

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.MotionEvent
import android.widget.ImageView
import android.widget.LinearLayout

/** Floating bottom bar of icons. Swipe it down to put it away. */
class NavPill(
    context: Context,
    onTab: (Tab) -> Unit,
    onFilters: () -> Unit,
    private val onSwipedDown: () -> Unit,
) : LinearLayout(context) {

    enum class Tab(val label: String, val icon: Int, val needsAccount: Boolean = false) {
        HOME("Home", R.drawable.ic_home),
        SUBSCRIPTIONS("Subscriptions", R.drawable.ic_subs, true),
        CONTINUE("Continue watching", R.drawable.ic_continue),
        HISTORY("History", R.drawable.ic_history),
        LIBRARY("Library", R.drawable.ic_library, true),
        SETTINGS("Settings", R.drawable.ic_settings),
    }

    private val tabs: Map<Tab, ImageView>
    private val filters = item("Filters", R.drawable.ic_filter) { onFilters() }.apply {
        background = Ui.panel(context)
        visibility = GONE
    }
    private var downY = 0f
    private var current = Tab.HOME

    init {
        gravity = Gravity.CENTER_VERTICAL
        val pill = LinearLayout(context).apply {
            background = Ui.panel(context)
            setPadding(context.dp(4), context.dp(4), context.dp(4), context.dp(4))
        }
        tabs = Tab.entries.associateWith { tab ->
            item(tab.label, tab.icon) { onTab(tab) }.also { pill.addView(it, LayoutParams(context.dp(56), context.dp(44))) }
        }
        addView(pill)
        addView(filters, LayoutParams(context.dp(52), context.dp(52)).apply { marginStart = context.dp(8) })
        setSignedIn(false)
        select(Tab.HOME)
    }

    private fun item(label: String, icon: Int, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(icon)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = label
        imageTintList = ColorStateList.valueOf(context.getColor(R.color.text))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) downY = ev.rawY
        return ev.actionMasked == MotionEvent.ACTION_MOVE && ev.rawY - downY > context.dp(16)
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) downY = ev.rawY
        if (ev.actionMasked == MotionEvent.ACTION_UP && ev.rawY - downY > context.dp(16)) onSwipedDown()
        return true
    }

    fun repaint() = select(current)

    fun select(selected: Tab) {
        current = selected
        tabs.forEach { (tab, view) ->
            val on = tab == selected
            view.imageTintList = ColorStateList.valueOf(context.getColor(if (on) R.color.oled else R.color.text))
            view.background = if (on) Ui.panel(context, R.color.red) else null
        }
    }

    fun setSignedIn(signedIn: Boolean) {
        tabs.forEach { (tab, view) -> view.visibility = if (tab.needsAccount && !signedIn) GONE else VISIBLE }
    }

    fun showFilters(show: Boolean) {
        filters.visibility = if (show) VISIBLE else GONE
    }
}
