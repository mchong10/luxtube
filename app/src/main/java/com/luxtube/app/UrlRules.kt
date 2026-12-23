package com.luxtube.app

/** Pure URL decisions, kept free of Android types so they can be unit tested. */
object UrlRules {

    private val blockedHosts = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "google-analytics.com",
        "googletagmanager.com",
        "googletagservices.com",
        "adservice.google.com",
        "app-measurement.com",
    )

    private val blockedPaths = listOf(
        "/pagead/",
        "/api/stats/ads",
        "/ptracking",
        "/get_midroll_info",
    )

    /** Hosts allowed to load inside the app. Anything else opens in the browser. */
    private val inAppHosts = listOf(
        "youtube.com",
        "youtu.be",
        "consent.google.com",
        "accounts.google.com",
        "accounts.youtube.com",
    )

    private fun matches(host: String, domain: String) = host == domain || host.endsWith(".$domain")

    fun isAd(host: String?, path: String?): Boolean {
        val h = host?.lowercase() ?: return false
        if (blockedHosts.any { matches(h, it) }) return true
        val p = path ?: return false
        return blockedPaths.any { p.contains(it) }
    }

    fun staysInApp(scheme: String?, host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return scheme == "https" && inAppHosts.any { matches(h, it) }
    }

    /** Pulls the first YouTube link out of shared text, or null. */
    fun sharedLink(text: String?): String? =
        text?.let { Regex("""https://(?:(?:www|m)\.)?(?:youtube\.com|youtu\.be)/\S+""").find(it)?.value }

    fun isVideoId(id: String): Boolean = Regex("[A-Za-z0-9_-]{11}").matches(id)
}
