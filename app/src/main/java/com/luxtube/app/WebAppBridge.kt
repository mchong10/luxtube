package com.luxtube.app

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface

/**
 * Exposed to the page as `AndroidBridge`. Any script in the WebView can reach it, so it only
 * accepts display data, bounds every value, and never takes URLs.
 */
class WebAppBridge(
    private val onTrack: (Track) -> Unit,
    private val onFullscreenVideo: (Int, Int) -> Unit,
    private val onFiltersAvailable: (Boolean) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onPlayback(
        videoId: String?,
        title: String?,
        channel: String?,
        durationSec: Double,
        positionSec: Double,
        playing: Boolean,
        speed: Double,
    ) {
        val track = Track(
            videoId = videoId.orEmpty().takeIf(UrlRules::isVideoId).orEmpty(),
            title = title.orEmpty().take(200),
            channel = channel.orEmpty().take(100),
            durationMs = toMs(durationSec),
            positionMs = toMs(positionSec),
            playing = playing,
            speed = if (speed.isFinite()) speed.toFloat().coerceIn(0.1f, 16f) else 1f,
        )
        main.post { onTrack(track) }
    }

    @JavascriptInterface
    fun onVideoSize(width: Int, height: Int) {
        main.post { onFullscreenVideo(width, height) }
    }

    @JavascriptInterface
    fun onFilters(available: Boolean) {
        main.post { onFiltersAvailable(available) }
    }

    private fun toMs(seconds: Double) =
        if (seconds.isFinite() && seconds > 0) (seconds * 1000).toLong() else 0L
}
