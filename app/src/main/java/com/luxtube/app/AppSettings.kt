package com.luxtube.app

import android.content.Context

/** Everything that can be switched in the three-finger menu. */
enum class Feature(val key: String, val title: String, val hint: String, val default: Boolean) {
    AD_BLOCK("adBlock", "Ad blocking", "Block ad requests and skip video ads", true),
    BACKGROUND("background", "Background play", "Keep playing when the screen is off", true),
    GESTURES("gestures", "Swipe gestures", "Fullscreen brightness and volume", true),
    WIDE("wide", "Unfolded layout", "Video left, suggestions right", true),
    THEME("theme", "Custom theme", "Mono font, sharp corners, no red", true),
    HIDE_SHORTS("hideShorts", "Hide Shorts", "Shelves and tabs", true),
    HIDE_COMMENTS("hideComments", "Hide comments", "Comment section", false),
    HIDE_RELATED("hideRelated", "Hide suggestions", "Videos related to the one playing", false),
    HIDE_LIVE_CHAT("hideLiveChat", "Hide live chat", "Chat on streams and premieres", false),
}

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    // Read from WebView's network thread too; SharedPreferences is thread safe.
    operator fun get(feature: Feature) = prefs.getBoolean(feature.key, feature.default)

    operator fun set(feature: Feature, on: Boolean) = prefs.edit().putBoolean(feature.key, on).apply()

    fun snapshot(): Set<Feature> = Feature.entries.filter { this[it] }.toSet()

    /** True the first time it is called after installing. */
    fun firstRun(): Boolean {
        if (prefs.getBoolean("seenHint", false)) return false
        prefs.edit().putBoolean("seenHint", true).apply()
        return true
    }
}
