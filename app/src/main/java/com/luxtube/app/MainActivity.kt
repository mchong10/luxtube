package com.luxtube.app

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.ScriptHandler
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.window.java.layout.WindowInfoTrackerCallbackAdapter
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import java.io.ByteArrayInputStream
import org.json.JSONArray
import org.json.JSONTokener
import kotlin.math.roundToInt

class MainActivity : ComponentActivity(), PlayerControls, SwipeGestureLayout.Listener, SettingsMenu.Actions {

    private lateinit var root: FrameLayout
    private lateinit var web: BackgroundWebView
    private lateinit var fullscreenLayer: SwipeGestureLayout
    private lateinit var hud: HudView
    private lateinit var offline: OfflineView
    private lateinit var splash: View
    private lateinit var nav: NavPill
    private lateinit var filterSheet: FilterSheet
    private lateinit var historyView: HistoryView
    private lateinit var watchHistory: WatchHistory
    private lateinit var scripts: PageScripts
    private lateinit var settings: AppSettings
    private lateinit var menu: SettingsMenu
    private lateinit var audio: AudioManager
    private lateinit var windowInfo: WindowInfoTrackerCallbackAdapter

    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var script = ""
    private var scriptHandler: ScriptHandler? = null
    private var settingsOnOpen = emptySet<Feature>()
    private var forgetHistory = false
    private var tab = NavPill.Tab.HOME
    private var keyboardOpen = false
    private var serviceRunning = false
    private var mainFrameFailed = false

    private var swipeStartBrightness = 0f
    private var swipeStartVolume = 0

    private val layoutConsumer = Consumer<WindowLayoutInfo> { onPostureChanged(it) }

    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            when {
                filterSheet.visibility == View.VISIBLE -> filterSheet.close()
                tab != NavPill.Tab.HOME -> showTab(NavPill.Tab.HOME)
                fullscreenView != null -> exitFullscreen()
                web.canGoBack() -> web.goBack()
                // Keep playing behind the launcher instead of destroying the player.
                else -> moveTaskToBack(true)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        audio = getSystemService(AudioManager::class.java)
        scripts = PageScripts(this)
        settings = AppSettings(this)
        watchHistory = WatchHistory(this)
        buildViews()
        configureWebView()
        applySettings()
        onBackPressedDispatcher.addCallback(this, backCallback)
        windowInfo = WindowInfoTrackerCallbackAdapter(WindowInfoTracker.getOrCreate(this))
        PlaybackHub.controls = this

        if (savedInstanceState == null || web.restoreState(savedInstanceState) == null) {
            web.loadUrl(linkFrom(intent) ?: HOME)
        }
    }

    private fun buildViews() {
        root = FrameLayout(this).apply { setBackgroundColor(getColor(R.color.oled)) }
        web = BackgroundWebView(this)
        offline = OfflineView(this) {
            mainFrameFailed = false
            offline.visibility = View.GONE
            web.reload()
        }
        fullscreenLayer = SwipeGestureLayout(this).apply {
            setBackgroundColor(getColor(R.color.oled))
            listener = this@MainActivity
            visibility = View.GONE
        }
        hud = HudView(this)

        val content = FrameLayout(this)
        content.addView(web, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        content.addView(offline, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        splash = Ui.text(this, "LUXTUBE", 24f, R.color.red).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(getColor(R.color.oled))
        }
        content.addView(splash, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        splash.postDelayed(::hideSplash, SPLASH_LIMIT_MS)
        historyView = HistoryView(this, watchHistory) { item ->
            showTab(NavPill.Tab.HOME)
            web.loadUrl("${HOME}watch?v=${item.id}")
        }
        content.addView(historyView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        menu = SettingsMenu(this, settings, this)
        content.addView(menu, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        filterSheet = FilterSheet(this)
        content.addView(filterSheet, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        nav = NavPill(this, ::onTab, ::openFilters)
        content.addView(nav, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(12)
        })
        // Get out of the way while scrolling down, come back on the way up.
        web.setOnScrollChangeListener { _, _, y, _, oldY ->
            if (y - oldY > dp(4)) moveNav(false) else if (oldY - y > dp(4) || y == 0) moveNav(true)
        }

        root.addView(content, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(fullscreenLayer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(hud, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply {
            topMargin = dp(48)
        })
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            keyboardOpen = insets.isVisible(WindowInsetsCompat.Type.ime())
            nav.visibility = if (keyboardOpen) View.GONE else View.VISIBLE
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun hideSplash() {
        splash.visibility = View.GONE
    }

    private fun moveNav(show: Boolean) {
        val to = if (show || tab != NavPill.Tab.HOME) 0f else dp(96).toFloat()
        if (nav.tag == to) return
        nav.tag = to
        nav.animate().translationY(to).setDuration(160).start()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        web.setBackgroundColor(getColor(R.color.oled))
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(false)
            // Plain mobile Chrome UA, derived from the installed engine so it never goes stale.
            userAgentString = WebSettings.getDefaultUserAgent(this@MainActivity)
                .replace("; wv", "")
                .replace(Regex("""Version/\d+\.\d+ """), "")
        }
        CookieManager.getInstance().setAcceptCookie(true)
        web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        web.addJavascriptInterface(WebAppBridge(::onTrack, ::onVideoSize) { nav.showFilters(it) }, "AndroidBridge")

        // YouTube's service worker makes requests that bypass the WebViewClient.
        ServiceWorkerController.getInstance().setServiceWorkerClient(object : ServiceWorkerClient() {
            override fun shouldInterceptRequest(request: WebResourceRequest) = intercept(request)
        })
        web.webViewClient = Client()
        web.webChromeClient = Chrome()
    }

    /** Serves the bundled font and drops ad requests. Called off the main thread. */
    private fun intercept(request: WebResourceRequest): WebResourceResponse? {
        val url = request.url
        if (url.path == FONT_PATH && UrlRules.staysInApp(url.scheme, url.host)) return fontResponse()
        if (!settings[Feature.AD_BLOCK] || !UrlRules.isAd(url.host, url.path)) return null
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            200,
            "OK",
            mapOf("Access-Control-Allow-Origin" to "https://m.youtube.com", "Access-Control-Allow-Credentials" to "true"),
            ByteArrayInputStream(ByteArray(0)),
        )
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) = intercept(request)

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
            if (UrlRules.staysInApp(url.scheme, url.host)) return false
            // Sign-in is intentionally unsupported; other links go to the browser.
            if (url.host == "accounts.google.com") return true
            if (request.isForMainFrame && request.hasGesture() && url.scheme in listOf("http", "https")) {
                openExternally(url)
            }
            return true
        }

        override fun onPageCommitVisible(view: WebView, url: String) = hideSplash()

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            mainFrameFailed = false
            nav.showFilters(false)
            moveNav(true)
            inject()
        }

        override fun onPageFinished(view: WebView, url: String) {
            inject()
            if (forgetHistory) {
                forgetHistory = false
                view.clearHistory()
            }
            if (!mainFrameFailed) offline.visibility = View.GONE
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) {
                mainFrameFailed = true
                hideSplash()
                offline.visibility = View.VISIBLE
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // The system reclaimed the web engine. Start again rather than crash.
            stopPlaybackService()
            recreate()
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (fullscreenView != null) {
                callback.onCustomViewHidden()
                return
            }
            fullscreenView = view
            fullscreenCallback = callback
            fullscreenLayer.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            fullscreenLayer.visibility = View.VISIBLE
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
            web.evaluateJavascript("window.__luxtube && window.__luxtube.reportSize()", null)
        }

        override fun onHideCustomView() = leaveFullscreen()
    }

    private fun exitFullscreen() {
        val callback = fullscreenCallback
        leaveFullscreen()
        callback?.onCustomViewHidden()
    }

    private fun leaveFullscreen() {
        if (fullscreenView == null) return
        fullscreenLayer.removeAllViews()
        fullscreenLayer.visibility = View.GONE
        fullscreenView = null
        fullscreenCallback = null
        hud.dismissSoon()
        setBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
    }

    /** On the cover screen, turn to match a landscape video. The inner screen is left alone. */
    private fun onVideoSize(width: Int, height: Int) {
        if (fullscreenView == null) return
        val compact = resources.configuration.smallestScreenWidthDp < 600
        requestedOrientation = if (compact && width > height) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // --- Swipe gestures ---

    override fun onSwipeStart(side: SwipeGestureLayout.Side) {
        swipeStartBrightness = currentBrightness()
        swipeStartVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
    }

    override fun onSwipe(side: SwipeGestureLayout.Side, fraction: Float) {
        if (side == SwipeGestureLayout.Side.LEFT) {
            val level = (swipeStartBrightness + fraction).coerceIn(0.01f, 1f)
            setBrightness(level)
            hud.show(getString(R.string.brightness), (level * 100).roundToInt(), R.color.peach)
        } else {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val level = (swipeStartVolume + fraction * max).roundToInt().coerceIn(0, max)
            // Throws when Do Not Disturb forbids the change.
            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0) }
            val actual = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            hud.show(getString(R.string.volume), actual * 100 / max, R.color.green)
        }
    }

    override fun onSwipeEnd() = hud.dismissSoon()

    private fun currentBrightness(): Float {
        val own = window.attributes.screenBrightness
        if (own >= 0) return own
        val system = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        return (system / 255f).coerceIn(0.01f, 1f)
    }

    private fun setBrightness(value: Float) {
        window.attributes = window.attributes.apply { screenBrightness = value }
    }

    // --- Playback ---

    private fun onTrack(track: Track) {
        if (isDestroyed) return
        PlaybackHub.publish(track)
        if (track.playing && settings[Feature.HISTORY]) watchHistory.record(track.videoId, track.title, track.channel)
        if (track.playing && !serviceRunning && settings[Feature.BACKGROUND]) {
            // Android only allows this while we are visible; if refused, try on the next update.
            serviceRunning = runCatching {
                ContextCompat.startForegroundService(this, Intent(this, PlaybackService::class.java))
            }.isSuccess
        } else if (!track.playing && track.videoId.isEmpty() && track.title.isEmpty()) {
            stopPlaybackService()
        }
    }

    private fun stopPlaybackService() {
        stopService(Intent(this, PlaybackService::class.java))
        serviceRunning = false
    }

    private fun player(call: String) =
        web.evaluateJavascript("window.__luxtube && window.__luxtube.$call", null)

    override fun play() = player("play()")
    override fun pause() = player("pause()")
    override fun seekTo(positionMs: Long) = player("seek(${positionMs / 1000.0})")
    override fun next() = player("next()")
    override fun previous() = player("previous()")

    // --- Foldables and lifecycle ---

    private fun onPostureChanged(info: WindowLayoutInfo) {
        val fold = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
        val large = resources.configuration.smallestScreenWidthDp >= 600
        // The inner screen is tall, so a shorter swipe covers the full range and the zones
        // sit nearer the edges, within thumb reach.
        fullscreenLayer.swipeRange = if (large) 0.5f else 0.7f
        fullscreenLayer.zoneWidth = if (large) 0.35f else 0.5f
        // Half open on a table: keep the HUD on the upper, upright half.
        (hud.layoutParams as FrameLayout.LayoutParams).topMargin =
            if (fold?.state == FoldingFeature.State.HALF_OPENED) dp(24) else dp(48)
        hud.requestLayout()
        notifyResize()
    }

    private fun notifyResize() {
        web.post { web.evaluateJavascript("window.dispatchEvent(new Event('resize'))", null) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val large = newConfig.smallestScreenWidthDp >= 600
        fullscreenLayer.swipeRange = if (large) 0.5f else 0.7f
        fullscreenLayer.zoneWidth = if (large) 0.35f else 0.5f
        if (large && fullscreenView != null) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        ViewCompat.requestApplyInsets(root)
        notifyResize()
    }

    override fun onStart() {
        super.onStart()
        windowInfo.addWindowLayoutInfoListener(this, mainExecutor, layoutConsumer)
    }

    override fun onStop() {
        windowInfo.removeWindowLayoutInfoListener(layoutConsumer)
        CookieManager.getInstance().flush()
        super.onStop()
        // With background play on, the WebView is intentionally left running.
        if (!settings[Feature.BACKGROUND]) pause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        linkFrom(intent)?.let {
            showTab(NavPill.Tab.HOME)
            exitFullscreen()
            web.loadUrl(it)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onDestroy() {
        stopPlaybackService()
        PlaybackHub.clear()
        historyView.release()
        (web.parent as? FrameLayout)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }

    /** Fallback for WebView versions without document-start scripts. */
    private fun inject() {
        if (scriptHandler != null) return
        web.evaluateJavascript(script, null)
    }

    // --- Settings ---

    /** Pushes the current switches into the native views and the next page load. */
    private fun applySettings() {
        web.keepAlive = settings[Feature.BACKGROUND]
        fullscreenLayer.swipesEnabled = settings[Feature.GESTURES]
        if (!settings[Feature.BACKGROUND]) stopPlaybackService()
        script = scripts.build(settings.snapshot())
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            scriptHandler?.remove()
            scriptHandler = WebViewCompat.addDocumentStartJavaScript(web, script, setOf("https://*.youtube.com"))
        }
    }

    // --- Tabs ---

    private fun onTab(next: NavPill.Tab) {
        filterSheet.close()
        if (next == NavPill.Tab.HOME && tab == NavPill.Tab.HOME) goHome()
        else showTab(next)
    }

    private fun goHome() {
        web.evaluateJavascript("!!(window.__luxtube && window.__luxtube.home())") {
            if (it != "true") web.loadUrl(HOME)
        }
    }

    private fun showTab(next: NavPill.Tab) {
        val leavingSettings = tab == NavPill.Tab.SETTINGS && next != NavPill.Tab.SETTINGS
        val enteringSettings = tab != NavPill.Tab.SETTINGS && next == NavPill.Tab.SETTINGS
        tab = next
        nav.select(next)
        moveNav(true)
        if (next == NavPill.Tab.HISTORY) historyView.open() else historyView.visibility = View.GONE
        if (enteringSettings) settingsOnOpen = settings.snapshot()
        if (next == NavPill.Tab.SETTINGS) menu.open() else menu.visibility = View.GONE
        if (leavingSettings) applyChangedSettings()
    }

    private fun applyChangedSettings() {
        val changed = (settingsOnOpen - settings.snapshot()) + (settings.snapshot() - settingsOnOpen)
        if (changed.isEmpty()) return
        applySettings()
        // Gestures and history are native; everything else needs the page loaded afresh.
        if ((changed - setOf(Feature.GESTURES, Feature.HISTORY)).isNotEmpty()) reloadInPlace()
    }

    private fun openFilters() {
        if (tab != NavPill.Tab.HOME) showTab(NavPill.Tab.HOME)
        web.evaluateJavascript("window.__luxtube ? window.__luxtube.filters() : []") { result ->
            val array = JSONTokener(result).nextValue() as? JSONArray ?: return@evaluateJavascript
            val filters = List(array.length()) {
                val o = array.getJSONObject(it)
                o.getString("label") to o.getBoolean("selected")
            }
            if (filters.isNotEmpty()) filterSheet.open(filters) { player("pickFilter($it)") }
        }
    }

    /** Reloads, returning to the same point in the video. */
    private fun reloadInPlace() {
        exitFullscreen()
        web.evaluateJavascript("window.__luxtube ? window.__luxtube.position() : 0") { result ->
            val seconds = result?.toIntOrNull() ?: 0
            val url = web.url?.let(Uri::parse)
            if (url == null || url.path != "/watch" || seconds <= 0) {
                web.reload()
                return@evaluateJavascript
            }
            val next = url.buildUpon().clearQuery()
            url.queryParameterNames.filter { it != "t" }.forEach { next.appendQueryParameter(it, url.getQueryParameter(it)) }
            next.appendQueryParameter("t", "${seconds}s")
            web.loadUrl(next.build().toString())
        }
    }

    override fun onClear(what: SettingsMenu.Clear) {
        val cookies = CookieManager.getInstance()
        fun startOver() {
            if (isDestroyed) return
            cookies.flush()
            forgetHistory = true
            web.loadUrl(HOME)
        }
        stopPlaybackService()
        if (what == SettingsMenu.Clear.HISTORY || what == SettingsMenu.Clear.EVERYTHING) watchHistory.clear()
        when (what) {
            SettingsMenu.Clear.HISTORY -> {
                web.evaluateJavascript("window.__luxtube && window.__luxtube.clearSiteData()", null)
                web.postDelayed(::startOver, 500)
            }
            SettingsMenu.Clear.COOKIES -> cookies.removeAllCookies { startOver() }
            SettingsMenu.Clear.CACHE -> {
                web.clearCache(true)
                startOver()
            }
            SettingsMenu.Clear.EVERYTHING -> {
                web.evaluateJavascript("window.__luxtube && window.__luxtube.clearSiteData()", null)
                web.clearCache(true)
                web.clearFormData()
                if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
                    WebStorageCompat.deleteBrowsingData(WebStorage.getInstance()) {
                        cookies.removeAllCookies { startOver() }
                    }
                } else {
                    WebStorage.getInstance().deleteAllData()
                    web.postDelayed({ cookies.removeAllCookies { startOver() } }, 500)
                }
            }
        }
    }

    override fun onShareLayoutReport() {
        web.evaluateJavascript("window.__luxtube ? window.__luxtube.layoutReport() : ''") { result ->
            val report = JSONTokener(result).nextValue() as? String
            if (report.isNullOrEmpty()) return@evaluateJavascript
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
            startActivity(Intent.createChooser(send, "Share layout report"))
        }
    }

    private fun fontResponse() = WebResourceResponse(
        "font/ttf",
        null,
        200,
        "OK",
        mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "max-age=31536000"),
        assets.open("font/JetBrainsMono.ttf"),
    )

    private fun linkFrom(intent: Intent?): String? {
        intent ?: return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
                ?.takeIf { UrlRules.staysInApp(it.scheme, it.host) }
                ?.toString()
            Intent.ACTION_SEND -> UrlRules.sharedLink(intent.getStringExtra(Intent.EXTRA_TEXT))
            else -> null
        }
    }

    private fun openExternally(url: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, url).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: ActivityNotFoundException) {
            // No browser installed; nothing useful to do.
        }
    }

    private companion object {
        const val HOME = "https://m.youtube.com/"
        const val SPLASH_LIMIT_MS = 6000L
        const val FONT_PATH = "/__luxtube__/font.ttf"
    }
}
