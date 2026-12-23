package com.luxtube.app

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Full-screen overlay, so the video keeps playing underneath. */
class SettingsMenu(
    context: Context,
    private val settings: AppSettings,
    private val actions: Actions,
) : ScrollView(context) {

    enum class Clear(val label: String) {
        HISTORY("Clear history and site data"),
        COOKIES("Clear cookies"),
        CACHE("Clear cache"),
        EVERYTHING("Clear everything"),
    }

    interface Actions {
        fun onClear(what: Clear)
        fun onShareLayoutReport()
        fun isSignedIn(): Boolean
        fun onSignIn()
        fun onSignOut()
        fun onAccent(accent: Accent)
    }

    private val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dp(16), context.dp(16), context.dp(16), context.dp(104))
    }

    init {
        setBackgroundColor(context.getColor(R.color.oled))
        isClickable = true
        isVerticalScrollBarEnabled = false
        isFillViewport = true
        // Keep a readable width on the unfolded screen.
        val width = minOf(resources.displayMetrics.widthPixels, context.dp(520))
        addView(column, LayoutParams(width, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        visibility = GONE
    }

    fun open() {
        column.removeAllViews()
        column.addView(Ui.text(context, "Settings", 24f, R.color.text))
        section("Account")
        val signedIn = actions.isSignedIn()
        column.addView(Ui.button(context, if (signedIn) "Sign out" else "Sign in with Google") {
            if (signedIn) actions.onSignOut() else actions.onSignIn()
        }, spaced())
        column.addView(Ui.text(context, "Google may refuse sign-in inside apps.", 11f, R.color.text_dim), spaced())
        section("Accent colour")
        Accent.entries.chunked(7).forEach { column.addView(swatches(it), spaced()) }
        section("Features")
        Feature.entries.forEach { column.addView(toggle(it), spaced()) }
        section("Data")
        Clear.entries.forEach { column.addView(clearButton(it), spaced()) }
        section("Troubleshooting")
        column.addView(Ui.button(context, "Share layout report") { actions.onShareLayoutReport() }, spaced())
        scrollTo(0, 0)
        visibility = View.VISIBLE
    }

    private fun section(title: String) {
        column.addView(Ui.text(context, title, 12f, R.color.text_dim), spaced(context.dp(20)))
    }

    private fun swatches(row: List<Accent>) = LinearLayout(context).apply {
        row.forEach { accent ->
            val chosen = settings.accent == accent
            val dot = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accent.color)
                    if (chosen) setStroke(context.dp(3), context.getColor(R.color.text))
                }
            }
            val cell = FrameLayout(context).apply {
                contentDescription = accent.name.lowercase() + if (chosen) ", selected" else ""
                addView(dot, FrameLayout.LayoutParams(context.dp(30), context.dp(30), Gravity.CENTER))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    val y = scrollY
                    actions.onAccent(accent)
                    open()
                    scrollTo(0, y)
                }
            }
            addView(cell, LinearLayout.LayoutParams(0, context.dp(44), 1f))
        }
    }

    private fun toggle(feature: Feature): View {
        val state = Ui.text(context, "", 14f)
        fun paint() {
            val on = settings[feature]
            state.text = if (on) "On" else "Off"
            state.setTextColor(context.getColor(if (on) R.color.green else R.color.text_dim))
        }
        paint()
        val labels = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(context, feature.title, 14f))
            addView(Ui.text(context, feature.hint, 11f, R.color.text_dim))
        }
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.panel(context)
            setPadding(context.dp(16), context.dp(12), context.dp(16), context.dp(12))
            addView(labels, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(state)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                settings[feature] = !settings[feature]
                paint()
            }
        }
    }

    /** Two taps, so nothing is wiped by accident. */
    private fun clearButton(what: Clear): View {
        var armed = false
        return Ui.button(context, what.label) { button: TextView ->
            if (armed) {
                actions.onClear(what)
                button.text = "Done"
            } else {
                button.text = "Tap again to confirm"
                button.postDelayed({ button.text = what.label; armed = false }, 3000)
            }
            armed = !armed
        }
    }

    private fun spaced(top: Int = context.dp(8)) =
        LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = top }
}
