package com.luxtube.app

import android.content.Context
import org.json.JSONObject

/** Builds the injected script from assets. Edit those files to restyle or fix selectors. */
class PageScripts(private val context: Context) {
    private fun read(name: String) = context.assets.open(name).bufferedReader().use { it.readText() }

    /** Self-contained script, safe to run more than once on the same page. */
    fun build(enabled: Set<Feature>, signedIn: Boolean, accent: Accent): String {
        val sheets = listOfNotNull(
            "base",
            "signedout".takeIf { !signedIn },
            "ads".takeIf { Feature.AD_BLOCK in enabled },
            "theme".takeIf { Feature.THEME in enabled },
            "shorts".takeIf { Feature.HIDE_SHORTS in enabled },
            "comments".takeIf { Feature.HIDE_COMMENTS in enabled },
            "related".takeIf { Feature.HIDE_RELATED in enabled },
            "livechat".takeIf { Feature.HIDE_LIVE_CHAT in enabled },
            "wide".takeIf { Feature.WIDE in enabled },
        )
        val css = sheets.joinToString("\n") { read("css/$it.css") }.replace(Accent.RED.hex, accent.hex)
        val config = JSONObject().put("accent", accent.hex)
        Feature.entries.forEach { config.put(it.key, it in enabled) }
        return read("inject.js")
            .replace("\"__LUXTUBE_CSS__\"", JSONObject.quote(css))
            .replace("\"__LUXTUBE_CONFIG__\"", config.toString())
    }
}
