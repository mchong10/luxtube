package com.luxtube.app

import android.content.Context
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject

data class Watched(
    val id: String,
    val title: String,
    val channel: String,
    val time: Long,
    val positionSec: Long = 0,
    val durationSec: Long = 0,
) {
    /** Started, but not watched to the end. */
    val unfinished get() = positionSec >= WatchHistory.MIN_POSITION && positionSec < durationSec * 95 / 100
}

/** The newest videos watched, kept on this device only. YouTube offers none while signed out. */
class WatchHistory(context: Context) {
    private val prefs = context.getSharedPreferences("history", Context.MODE_PRIVATE)
    private var items: List<Watched> = load()
    private var removed = ""
    private var savedAt = 0L

    fun all(): List<Watched> = items

    fun unfinished(): List<Watched> = items.filter { it.unfinished }

    /** Called about once a second while a video plays, and again when it pauses. */
    fun record(track: Track) {
        val id = track.videoId
        if (id.isEmpty() || track.title.isEmpty() || id == removed) return
        val old = items.firstOrNull { it.id == id }
        // A pause is not a viewing by itself.
        if (old == null && !track.playing) return
        removed = ""
        val isNew = items.firstOrNull()?.id != id
        items = merge(
            items,
            Watched(
                id, track.title, track.channel, System.currentTimeMillis(),
                position(old?.positionSec ?: 0, track.positionMs / 1000), track.durationMs / 1000,
            ),
        )
        if (isNew || !track.playing || SystemClock.elapsedRealtime() - savedAt > 5000) save()
    }

    fun remove(id: String) {
        removed = id
        items = items.filter { it.id != id }
        save()
    }

    fun clear() {
        items = emptyList()
        save()
    }

    fun save() {
        savedAt = SystemClock.elapsedRealtime()
        val array = JSONArray()
        items.forEach {
            array.put(
                JSONObject().put("id", it.id).put("title", it.title).put("channel", it.channel).put("time", it.time)
                    .put("position", it.positionSec).put("duration", it.durationSec)
            )
        }
        prefs.edit().putString("items", array.toString()).apply()
    }

    private fun load(): List<Watched> = runCatching {
        val array = JSONArray(prefs.getString("items", "[]"))
        List(array.length()) { i ->
            val o = array.getJSONObject(i)
            Watched(
                o.getString("id"), o.getString("title"), o.optString("channel"), o.optLong("time"),
                o.optLong("position"), o.optLong("duration"),
            )
        }
    }.getOrDefault(emptyList())

    companion object {
        const val LIMIT = 200
        const val MIN_POSITION = 15L

        /** Newest first, one entry per video. */
        fun merge(items: List<Watched>, latest: Watched): List<Watched> =
            (listOf(latest) + items.filter { it.id != latest.id }).take(LIMIT)

        /** Opening a video and leaving at once must not lose the place reached last time. */
        fun position(saved: Long, now: Long): Long = if (now < MIN_POSITION) saved else now
    }
}
