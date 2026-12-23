package com.luxtube.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * One YouTube page. There are two: while one keeps playing in the mini player, the other
 * is used to browse.
 */
@SuppressLint("SetJavaScriptEnabled")
class WebPane(context: Context, private val host: Host) {

    interface Host {
        fun intercept(request: WebResourceRequest): WebResourceResponse?
        fun onExternalLink(url: Uri)
        fun canDrag(pane: WebPane, startY: Float): Boolean
        fun onDragStart()
        fun onDrag(distance: Float)
        fun onDragEnd(distance: Float, speed: Float, cancelled: Boolean)
        fun onCommit(pane: WebPane)
        fun onStarted(pane: WebPane)
        fun onFinished(pane: WebPane, url: String)
        fun onFailed(pane: WebPane)
        fun onUrl(pane: WebPane, url: String)
        fun onRendererGone()
        fun onEnterFullscreen(pane: WebPane, view: View, callback: WebChromeClient.CustomViewCallback)
        fun onLeaveFullscreen()
        fun onTrack(pane: WebPane, track: Track)
        fun onVideoSize(pane: WebPane, width: Int, height: Int)
        fun onFilters(pane: WebPane, available: Boolean)
    }

    val view = BackgroundWebView(context)

    /** Plain mobile Chrome UA, derived from the installed engine so it never goes stale. */
    private val browserAgent = WebSettings.getDefaultUserAgent(context)
        .replace("; wv", "")
        .replace(Regex("""Version/\d+\.\d+ """), "")

    private var script = ""
    private var handler: ScriptHandler? = null
    private var forgetHistory = false

    val path: String? get() = view.url?.let(Uri::parse)?.path

    init {
        view.setBackgroundColor(context.getColor(R.color.oled))
        view.isVerticalScrollBarEnabled = false
        view.isHorizontalScrollBarEnabled = false
        view.dragger = object : BackgroundWebView.Dragger {
            override fun canDrag(startY: Float) = host.canDrag(this@WebPane, startY)
            override fun onDragStart() = host.onDragStart()
            override fun onDrag(distance: Float) = host.onDrag(distance)
            override fun onDragEnd(distance: Float, speed: Float, cancelled: Boolean) =
                host.onDragEnd(distance, speed, cancelled)
        }
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(false)
            userAgentString = browserAgent
        }
        view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        view.addJavascriptInterface(
            WebAppBridge(
                { host.onTrack(this, it) },
                { w, h -> host.onVideoSize(this, w, h) },
                { host.onFilters(this, it) },
            ),
            "AndroidBridge",
        )
        CookieManager.getInstance().setAcceptCookie(true)
        view.webViewClient = Client()
        view.webChromeClient = Chrome()
    }

    fun load(url: String) = view.loadUrl(url)

    /** Loads a page and drops everything before it from the back stack. */
    fun startAt(url: String) {
        forgetHistory = true
        view.loadUrl(url)
    }

    /** Google's sign-in page sees the app as what it is: an unmodified WebView. */
    fun signIn(url: String) {
        view.settings.userAgentString = WebSettings.getDefaultUserAgent(view.context)
        view.loadUrl(url)
    }

    fun setScript(next: String) {
        script = next
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            handler?.remove()
            handler = WebViewCompat.addDocumentStartJavaScript(view, next, setOf("https://*.youtube.com"))
        }
    }

    fun call(expression: String) = view.evaluateJavascript("window.__luxtube && window.__luxtube.$expression", null)

    /** Fallback for WebView versions without document-start scripts. */
    private fun inject() {
        if (handler == null) view.evaluateJavascript(script, null)
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) = host.intercept(request)

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
            if (UrlRules.staysInApp(url.scheme, url.host)) return false
            if (request.isForMainFrame && request.hasGesture() && url.scheme in listOf("http", "https")) {
                host.onExternalLink(url)
            }
            return true
        }

        override fun onPageCommitVisible(view: WebView, url: String) = host.onCommit(this@WebPane)

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            // Back from sign-in.
            val site = Uri.parse(url).host.orEmpty()
            if (site.endsWith("youtube.com") && !site.startsWith("accounts.") && view.settings.userAgentString != browserAgent) {
                view.settings.userAgentString = browserAgent
            }
            host.onStarted(this@WebPane)
            inject()
        }

        override fun onPageFinished(view: WebView, url: String) {
            inject()
            if (forgetHistory) {
                forgetHistory = false
                view.clearHistory()
            }
            host.onFinished(this@WebPane, url)
        }

        // Fires for YouTube's soft navigations too.
        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) = host.onUrl(this@WebPane, url)

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) host.onFailed(this@WebPane)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            host.onRendererGone()
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onShowCustomView(view: View, callback: CustomViewCallback) =
            host.onEnterFullscreen(this@WebPane, view, callback)

        override fun onHideCustomView() = host.onLeaveFullscreen()

        // Android's own placeholder is a grey play button; black blends into the player.
        override fun getDefaultVideoPoster(): Bitmap =
            Bitmap.createBitmap(16, 9, Bitmap.Config.RGB_565)
    }
}
