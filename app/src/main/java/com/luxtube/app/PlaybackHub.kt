package com.luxtube.app

/** What the page is currently playing. */
data class Track(
    val videoId: String = "",
    val title: String = "",
    val channel: String = "",
    val durationMs: Long = 0,
    val positionMs: Long = 0,
    val playing: Boolean = false,
    val speed: Float = 1f,
)

/** Commands the media controls can send back to the page. */
interface PlayerControls {
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun next()
    fun previous()
}

/** In-process link between the activity (which owns the WebView) and the service. */
object PlaybackHub {
    var track = Track()
        private set
    var controls: PlayerControls? = null
    var listener: ((Track) -> Unit)? = null

    fun publish(next: Track) {
        track = next
        listener?.invoke(next)
    }

    fun clear() {
        track = Track()
        controls = null
    }
}
