package com.luxtube.app

import android.content.Context
import android.view.View
import android.webkit.WebView

/** Never tells Chromium the window is hidden, so media keeps playing with the screen off. */
class BackgroundWebView(context: Context) : WebView(context) {
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(View.VISIBLE)
    }
}
