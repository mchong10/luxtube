package com.luxtube.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Watched(val id: String, val title: String, val channel: String, val time: Long)

/** The newest videos watched, kept on this device only. YouTube offers none while signed out. */
class WatchHistory(context: Context) {
    private val prefs = context.getSharedPreferences("history", Context.MODE_PRIVATE)
    private var items: List<Watched> = load()

    fun all(): List<Watched> = items

    fun record(id: String, title: String, channel: String) {
        if (id.isEmpty() || title.isEmpty()) return
        val first = items.firstOrNull()
        if (first != null && first.id == id && first.title == title && first.channel == channel) return
        items = merge(items, Watched(id, title, channel, System.currentTimeMillis()))
        save()
    }

    fun clear() {
        items = emptyList()
        save()
    }

    private fun load(): List<Watched> = runCatching {
        val array = JSONArray(prefs.getString("items", "[]"))
        List(array.length()) { i ->
            val o = array.getJSONObject(i)
            Watched(o.getString("id"), o.getString("title"), o.optString("channel"), o.optLong("time"))
        }
    }.getOrDefault(emptyList())

    private fun save() {
        val array = JSONArray()
        items.forEach {
            array.put(JSONObject().put("id", it.id).put("title", it.title).put("channel", it.channel).put("time", it.time))
        }
        prefs.edit().putString("items", array.toString()).apply()
    }

    companion object {
        const val LIMIT = 200

        /** Newest first, one entry per video. */
        fun merge(items: List<Watched>, latest: Watched): List<Watched> =
            (listOf(latest) + items.filter { it.id != latest.id }).take(LIMIT)
    }
}
