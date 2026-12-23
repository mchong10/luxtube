package com.luxtube.app

import android.content.Context

/** Everything that can be switched in the settings tab. */
enum class Feature(val key: String, val title: String, val hint: String, val default: Boolean) {
    AD_BLOCK("adBlock", "Ad blocking", "Block ad requests and skip video ads", true),
    BACKGROUND("background", "Background play", "Keep playing when the screen is off", true),
    GESTURES("gestures", "Swipe gestures", "Fullscreen brightness and volume", true),
    WIDE("wide", "Unfolded layout", "Video left, suggestions right", true),
    THEME("theme", "Custom theme", "OLED black, pastel accent, cards", true),
    MINI("mini", "Mini player", "Swipe back to keep watching in a bar", true),
    PIP("pip", "Picture-in-picture", "Float the video when you leave the app", true),
    HISTORY("history", "Watch history", "Saved on this device only", true),
    LIKES("likes", "Like count", "Show it beside the like button", true),
    HIDE_SHORTS("hideShorts", "Hide Shorts", "Shelves and tabs", true),
    HIDE_COMMENTS("hideComments", "Hide comments", "Comment section", false),
    HIDE_RELATED("hideRelated", "Hide suggestions", "Videos related to the one playing", false),
    HIDE_LIVE_CHAT("hideLiveChat", "Hide live chat", "Chat on streams and premieres", false),
}

/** Catppuccin Mocha. */
enum class Accent(val hex: String) {
    ROSEWATER("#f5e0dc"), FLAMINGO("#f2cdcd"), PINK("#f5c2e7"), MAUVE("#cba6f7"), RED("#f38ba8"),
    MAROON("#eba0ac"), PEACH("#fab387"), YELLOW("#f9e2af"), GREEN("#a6e3a1"), TEAL("#94e2d5"),
    SKY("#89dceb"), SAPPHIRE("#74c7ec"), BLUE("#89b4fa"), LAVENDER("#b4befe");

    val color: Int get() = android.graphics.Color.parseColor(hex)
}

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    // Read from WebView's network thread too; SharedPreferences is thread safe.
    operator fun get(feature: Feature) = prefs.getBoolean(feature.key, feature.default)

    operator fun set(feature: Feature, on: Boolean) = prefs.edit().putBoolean(feature.key, on).apply()

    var accent: Accent
        get() = Accent.entries.firstOrNull { it.name == prefs.getString("accent", null) } ?: Accent.RED
        set(value) = prefs.edit().putString("accent", value.name).apply()

    fun snapshot(): Set<Feature> = Feature.entries.filter { this[it] }.toSet()
}
