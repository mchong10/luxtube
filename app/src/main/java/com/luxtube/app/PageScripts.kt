package com.luxtube.app

import android.content.Context
import org.json.JSONObject

/** Loads the injected CSS and JS from assets. Edit those files to restyle or fix selectors. */
class PageScripts(context: Context) {
    private fun read(context: Context, name: String) =
        context.assets.open(name).bufferedReader().use { it.readText() }

    /** Self-contained script, safe to run more than once on the same page. */
    val bundle: String = read(context, "inject.js")
        .replace("\"__LUXTUBE_CSS__\"", JSONObject.quote(read(context, "custom_theme.css")))
}
