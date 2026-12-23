package com.luxtube.app

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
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
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.window.java.layout.WindowInfoTrackerCallbackAdapter
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import java.io.ByteArrayInputStream
import kotlin.math.roundToInt

class MainActivity : ComponentActivity(), PlayerControls, SwipeGestureLayout.Listener {

    private lateinit var root: FrameLayout
    private lateinit var web: BackgroundWebView
    private lateinit var fullscreenLayer: SwipeGestureLayout
    private lateinit var hud: HudView
    private lateinit var offline: OfflineView
    private lateinit var progress: ProgressBar
    private lateinit var scripts: PageScripts
    private lateinit var audio: AudioManager
    private lateinit var windowInfo: WindowInfoTrackerCallbackAdapter

    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var documentStartInjection = false
    private var serviceRunning = false
    private var mainFrameFailed = false

    private var swipeStartBrightness = 0f
    private var swipeStartVolume = 0

    private val layoutConsumer = Consumer<WindowLayoutInfo> { onPostureChanged(it) }

    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            when {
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
        buildViews()
        configureWebView()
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
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(getColor(R.color.lavender))
            progressBackgroundTintList = ColorStateList.valueOf(getColor(R.color.oled))
            visibility = View.GONE
        }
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
        content.addView(progress, FrameLayout.LayoutParams(MATCH_PARENT, dp(3), Gravity.TOP))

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
            WindowInsetsCompat.CONSUMED
        }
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
        web.addJavascriptInterface(WebAppBridge(::onTrack, ::onVideoSize), "AndroidBridge")

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, scripts.bundle, setOf("https://*.youtube.com"))
            documentStartInjection = true
        }

        web.webViewClient = Client()
        web.webChromeClient = Chrome()
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url
            if (!UrlRules.isAd(url.host, url.path)) return null
            return WebResourceResponse(
                "text/plain",
                "utf-8",
                200,
                "OK",
                mapOf("Access-Control-Allow-Origin" to "https://m.youtube.com", "Access-Control-Allow-Credentials" to "true"),
                ByteArrayInputStream(ByteArray(0)),
            )
        }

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

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            mainFrameFailed = false
            inject()
        }

        override fun onPageFinished(view: WebView, url: String) {
            inject()
            if (!mainFrameFailed) offline.visibility = View.GONE
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) {
                mainFrameFailed = true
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
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            progress.progress = newProgress
            progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
        }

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
            hud.show(getString(R.string.volume), actual * 100 / max, R.color.mint)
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
        if (track.playing && !serviceRunning) {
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
        // WebView is intentionally not paused, so audio continues.
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        linkFrom(intent)?.let {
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
        (web.parent as? FrameLayout)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }

    /** Fallback for WebView versions without document-start scripts. */
    private fun inject() {
        if (documentStartInjection) return
        web.evaluateJavascript(scripts.bundle, null)
    }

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
    }
}
