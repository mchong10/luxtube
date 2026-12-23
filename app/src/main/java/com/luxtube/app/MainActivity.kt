package com.luxtube.app

import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Rational
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.webkit.CookieManager
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewFeature
import androidx.window.java.layout.WindowInfoTrackerCallbackAdapter
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import java.io.ByteArrayInputStream
import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONTokener

class MainActivity :
    ComponentActivity(),
    PlayerControls,
    SwipeGestureLayout.Listener,
    SettingsMenu.Actions,
    WebPane.Host {

    private lateinit var root: FrameLayout
    private lateinit var content: FrameLayout
    private lateinit var fullscreenLayer: SwipeGestureLayout
    private lateinit var hud: HudView
    private lateinit var offline: OfflineView
    private lateinit var splash: View
    private lateinit var scrim: View
    private lateinit var nav: NavPill
    private lateinit var navHandle: View
    private lateinit var miniBar: MiniBar
    private lateinit var miniTouch: View
    private lateinit var miniBacking: View
    private lateinit var filterSheet: FilterSheet
    private lateinit var historyView: HistoryView
    private lateinit var watchHistory: WatchHistory
    private lateinit var scripts: PageScripts
    private lateinit var settings: AppSettings
    private lateinit var menu: SettingsMenu
    private lateinit var audio: AudioManager
    private lateinit var windowInfo: WindowInfoTrackerCallbackAdapter

    /** The page filling the screen. */
    private lateinit var active: WebPane

    /** The page still playing in the mini player, if any. */
    private var mini: WebPane? = null
    private var spare: WebPane? = null
    private val player get() = mini ?: active
    private val panes get() = listOfNotNull(active, mini, spare)

    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var script = ""
    private var signedIn = false
    private var settingsOnOpen = emptySet<Feature>()
    private var page = NavPill.Tab.HOME
    private var overlay: NavPill.Tab? = null
    private var keyboardOpen = false
    private var navPutAway = false
    private var navScrolledAway = false
    private var inPip = false
    private var moving = false
    private var serviceRunning = false
    private var videoRatio = Rational(16, 9)

    private var swipeStartBrightness = 0f
    private var swipeStartVolume = 0

    private val layoutConsumer = Consumer<WindowLayoutInfo> { onPostureChanged(it) }

    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            when {
                filterSheet.visibility == View.VISIBLE -> filterSheet.close()
                overlay != null -> showTab(page, navigate = false)
                fullscreenView != null -> exitFullscreen()
                canMinimise() -> minimise()
                active.view.canGoBack() -> active.view.goBack()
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
        Ui.accent = settings.accent.color
        watchHistory = WatchHistory(this)
        // YouTube's service worker makes requests that bypass the WebViewClient.
        ServiceWorkerController.getInstance().setServiceWorkerClient(object : ServiceWorkerClient() {
            override fun shouldInterceptRequest(request: WebResourceRequest) = intercept(request)
        })
        active = WebPane(this, this)
        buildViews()
        signedIn = isSignedIn()
        nav.setSignedIn(signedIn)
        applySettings()
        onBackPressedDispatcher.addCallback(this, backCallback)
        addOnPictureInPictureModeChangedListener(::onPipChanged)
        windowInfo = WindowInfoTrackerCallbackAdapter(WindowInfoTracker.getOrCreate(this))
        PlaybackHub.controls = this

        if (savedInstanceState == null || active.view.restoreState(savedInstanceState) == null) {
            active.load(linkFrom(intent) ?: HOME)
        }
    }

    // --- Views ---

    private fun buildViews() {
        root = FrameLayout(this).apply { setBackgroundColor(getColor(R.color.oled)) }
        content = FrameLayout(this)
        content.addView(active.view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        offline = OfflineView(this) {
            offline.visibility = View.GONE
            active.view.reload()
        }
        add(offline, 1, MATCH_PARENT, MATCH_PARENT)

        scrim = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xF0000000.toInt()))
        }
        add(scrim, 2, MATCH_PARENT, dp(96), Gravity.BOTTOM)

        historyView = HistoryView(this, watchHistory) { item ->
            showTab(NavPill.Tab.HOME, navigate = false)
            val from = if (item.unfinished) "&t=${item.positionSec}s" else ""
            active.load("${HOME}watch?v=${item.id}$from")
        }
        add(historyView, 4, MATCH_PARENT, MATCH_PARENT)
        menu = SettingsMenu(this, settings, this)
        add(menu, 4, MATCH_PARENT, MATCH_PARENT)

        // Solid from the mini player down, so the page does not show around it.
        miniBacking = View(this).apply {
            setBackgroundColor(getColor(R.color.oled))
            isClickable = true
        }
        add(miniBacking, 7, MATCH_PARENT, dp(MINI_BOTTOM + MiniBar.HEIGHT + 8), Gravity.BOTTOM)

        miniBar = MiniBar(this, ::expand, { if (PlaybackHub.track.playing) pause() else play() }, ::closeMini)
        add(miniBar, 8, MATCH_PARENT, dp(MiniBar.HEIGHT), Gravity.BOTTOM).apply { setMargins(dp(8), 0, dp(8), dp(MINI_BOTTOM)) }
        swipeAway(miniBar)
        // The shrunken page sits at elevation 9; this catches taps meant for it.
        miniTouch = View(this).apply { setOnClickListener { expand() } }
        swipeAway(miniTouch)
        add(miniTouch, 10, dp(MiniBar.VIDEO_WIDTH), dp(MiniBar.HEIGHT), Gravity.BOTTOM or Gravity.START)
            .apply { setMargins(dp(8), 0, 0, dp(MINI_BOTTOM)) }

        nav = NavPill(this, ::onTab, ::openFilters) {
            navPutAway = true
            arrange()
        }
        add(nav, 11, WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).bottomMargin = dp(12)
        navHandle = FrameLayout(this).apply {
            contentDescription = "Show navigation"
            addView(
                View(context).apply { background = Ui.panel(context, R.color.text_dim) },
                FrameLayout.LayoutParams(dp(48), dp(5), Gravity.CENTER),
            )
            setOnClickListener {
                navPutAway = false
                navScrolledAway = false
                arrange()
            }
        }
        add(navHandle, 11, dp(96), dp(28), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)

        filterSheet = FilterSheet(this)
        add(filterSheet, 12, MATCH_PARENT, MATCH_PARENT)

        splash = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            setColorFilter(Ui.accent)
            scaleType = ImageView.ScaleType.CENTER
            setBackgroundColor(getColor(R.color.oled))
        }
        add(splash, 14, MATCH_PARENT, MATCH_PARENT)
        splash.postDelayed(::hideSplash, SPLASH_LIMIT_MS)
        follow(active)

        fullscreenLayer = SwipeGestureLayout(this).apply {
            setBackgroundColor(getColor(R.color.oled))
            listener = this@MainActivity
            visibility = View.GONE
        }
        hud = HudView(this)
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
            if (inPip) view.setPadding(0, 0, 0, 0) else view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            keyboardOpen = insets.isVisible(WindowInsetsCompat.Type.ime())
            arrange()
            WindowInsetsCompat.CONSUMED
        }
        // The mini player is scaled from the full width, so follow folding and rotation.
        content.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) content.post(::arrange)
        }
        arrange()
    }

    private fun add(view: View, level: Int, width: Int, height: Int, gravity: Int = Gravity.NO_GRAVITY): FrameLayout.LayoutParams {
        val params = FrameLayout.LayoutParams(width, height, gravity)
        view.elevation = dp(level).toFloat()
        view.outlineProvider = null // order only, no shadows
        content.addView(view, params)
        return params
    }

    /** Puts every layer where the current state says it belongs. */
    private fun arrange() {
        if (moving) return
        val small = mini
        active.view.visibility = if (inPip && small != null) View.INVISIBLE else View.VISIBLE
        spare?.view?.visibility = View.GONE
        place(active.view, shrunk = false)
        small?.let {
            it.view.visibility = View.VISIBLE
            place(it.view, shrunk = !inPip)
        }

        val chrome = !inPip && !keyboardOpen
        val showNav = chrome && !navPutAway
        nav.visibility = if (showNav) View.VISIBLE else View.GONE
        scrim.visibility = if (showNav && !navScrolledAway) View.VISIBLE else View.GONE
        navHandle.visibility = if (chrome && navPutAway) View.VISIBLE else View.GONE
        nav.translationY = if (navScrolledAway && overlay == null && small == null) dp(96).toFloat() else 0f
        scrim.visibility = if (scrim.visibility == View.VISIBLE && small == null) View.VISIBLE else View.GONE

        val barShown = small != null && chrome
        miniBar.visibility = if (barShown) View.VISIBLE else View.GONE
        miniTouch.visibility = miniBar.visibility
        miniBacking.visibility = miniBar.visibility
        val drop = miniDrop()
        // The backing shrinks with the space below the mini player.
        miniBacking.translationY = drop
        miniBar.translationY = drop
        miniTouch.translationY = drop
        if (inPip) {
            offline.visibility = View.GONE
            filterSheet.close()
            historyView.visibility = View.GONE
            menu.visibility = View.GONE
        }
    }

    /** How far the mini player moves down when the bar below it is gone. */
    private fun miniDrop() = if (navPutAway) dp(MINI_BOTTOM - 28).toFloat() else 0f

    /** A tap opens the video again; a downward swipe closes it. */
    @SuppressLint("ClickableViewAccessibility")
    private fun swipeAway(view: View) {
        var downY = 0f
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> downY = event.rawY
                MotionEvent.ACTION_UP ->
                    if (event.rawY - downY > dp(24)) closeMini() else if (abs(event.rawY - downY) < dp(12)) v.performClick()
            }
            true
        }
    }

    // Swiping down from the video carries it to the corner under the finger.

    override fun canDrag(pane: WebPane, startY: Float): Boolean {
        if (pane !== active || moving || fullscreenView != null || overlay != null || !canMinimise()) return false
        val density = resources.displayMetrics.density
        val width = pane.view.width / density
        val wide = settings[Feature.WIDE] && !settings[Feature.HIDE_RELATED] && width >= 700
        val videoWidth = if (wide) width - maxOf(280f, width * 0.36f) else width
        return startY / density <= 48 + videoWidth * 9 / 16
    }

    override fun onDragStart() {
        // Swap the pages straight away, then hold the video where it was.
        minimise(slide = false)
        moving = true
        onDrag(0f)
    }

    override fun onDrag(distance: Float) {
        val view = mini?.view ?: return
        val full = fullPosition() ?: return
        val width = content.width - content.paddingLeft - content.paddingRight
        val small = dp(MiniBar.VIDEO_WIDTH).toFloat() / width
        val done = dragProgress(distance)
        fun between(from: Float, to: Float) = from + (to - from) * done
        view.scaleX = between(full.first, small)
        view.scaleY = view.scaleX
        view.translationX = between(0f, dp(8).toFloat())
        view.translationY = between(full.second, miniDrop())
        miniBar.alpha = done
        miniBacking.alpha = done
    }

    private fun dragProgress(distance: Float): Float {
        val travel = miniDrop() - (fullPosition()?.second ?: return 0f)
        return if (travel > 0) (distance / travel).coerceIn(0f, 1f) else 1f
    }

    override fun onDragEnd(distance: Float, speed: Float, cancelled: Boolean) {
        val view = mini?.view ?: return
        val fling = dp(500)
        val keep = !cancelled && speed > -fling && (speed > fling || dragProgress(distance) > 0.35f)
        if (!keep) {
            moving = false
            expand()
            return
        }
        val width = content.width - content.paddingLeft - content.paddingRight
        val small = dp(MiniBar.VIDEO_WIDTH).toFloat() / width
        listOf(miniBar, miniBacking).forEach { it.animate().alpha(1f).setStartDelay(0).setDuration(MOVE_MS).start() }
        view.animate().scaleX(small).scaleY(small).translationX(dp(8).toFloat()).translationY(miniDrop())
            .setStartDelay(0).setDuration(MOVE_MS).setInterpolator(DecelerateInterpolator(1.6f))
            .withEndAction {
                moving = false
                arrange()
            }
            .start()
    }

    private fun place(view: View, shrunk: Boolean) {
        val width = content.width - content.paddingLeft - content.paddingRight
        val params = view.layoutParams as FrameLayout.LayoutParams
        val height = if (shrunk && width > 0) width * 9 / 16 else MATCH_PARENT
        val gravity = if (shrunk) Gravity.BOTTOM or Gravity.START else Gravity.NO_GRAVITY
        if (params.height != height || params.gravity != gravity) {
            params.height = height
            params.gravity = gravity
            params.bottomMargin = if (shrunk) dp(MINI_BOTTOM) else 0
            view.layoutParams = params
        }
        // Scaling rather than resizing keeps the page at full width, so the player never re-flows.
        val scale = if (shrunk && width > 0) dp(MiniBar.VIDEO_WIDTH).toFloat() / width else 1f
        view.pivotX = 0f
        view.pivotY = if (shrunk) width * 9f / 16f else 0f
        view.scaleX = scale
        view.scaleY = scale
        view.translationX = if (shrunk) dp(8).toFloat() else 0f
        view.translationY = if (shrunk) miniDrop() else 0f
        view.elevation = if (shrunk) dp(9).toFloat() else 0f
        view.outlineProvider = null
    }

    private fun hideSplash() {
        splash.visibility = View.GONE
    }

    /** The bar steps aside while scrolling down and returns on the way up. */
    private fun follow(pane: WebPane) {
        pane.view.setOnScrollChangeListener { _, _, y, _, oldY ->
            if (pane !== active) return@setOnScrollChangeListener
            val away = if (y - oldY > dp(4)) true else if (oldY - y > dp(4) || y == 0) false else navScrolledAway
            if (away != navScrolledAway) {
                navScrolledAway = away
                arrange()
            }
        }
    }

    // --- Mini player ---

    /**
     * Where the shrunken page must be drawn so that its video sits where the watch page had it:
     * scale, and vertical offset from its resting place at the bottom.
     */
    private fun fullPosition(): Pair<Float, Float>? {
        val width = content.width - content.paddingLeft - content.paddingRight
        val height = content.height - content.paddingTop - content.paddingBottom
        if (width <= 0 || height <= 0) return null
        val widthDp = width / resources.displayMetrics.density
        val wide = settings[Feature.WIDE] && !settings[Feature.HIDE_RELATED] && widthDp >= 700
        val videoWidth = if (wide) width - maxOf(dp(280), (width * 0.36f).toInt()) else width
        val scale = videoWidth.toFloat() / width
        val bottom = dp(48) + videoWidth * 9f / 16f
        return scale to bottom - (height - dp(MINI_BOTTOM))
    }

    private fun slideIntoCorner(view: View) {
        val from = fullPosition() ?: return
        val scale = view.scaleX
        val x = view.translationX
        val y = view.translationY
        moving = true
        view.scaleX = from.first
        view.scaleY = from.first
        view.translationX = 0f
        view.translationY = from.second
        listOf(miniBar, miniBacking).forEach {
            it.alpha = 0f
            it.animate().alpha(1f).setStartDelay(SETTLE_MS).setDuration(MOVE_MS).start()
        }
        // A short wait lets the page rearrange itself around the video first.
        view.animate().scaleX(scale).scaleY(scale).translationX(x).translationY(y)
            .setStartDelay(SETTLE_MS).setDuration(MOVE_MS).setInterpolator(DecelerateInterpolator(1.6f))
            .withEndAction {
                moving = false
                arrange()
            }
            .start()
    }

    private fun canMinimise(): Boolean =
        settings[Feature.MINI] && mini == null && active.path == "/watch" && PlaybackHub.track.videoId.isNotEmpty()

    private fun minimise(slide: Boolean = true) {
        val playing = active
        val browser = spare ?: WebPane(this, this).also {
            it.view.keepAlive = settings[Feature.BACKGROUND]
            it.setScript(script)
            content.addView(it.view, 1, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            follow(it)
        }
        spare = null
        mini = playing
        active = browser
        val there = browser.view.url
        if (there == null || there == BLANK || browser.path == "/watch") browser.startAt(previousPage(playing))
        playing.call("setCompact(true)")
        browser.call("setBottom(176)")
        miniBar.show(PlaybackHub.track)
        page = NavPill.Tab.HOME
        nav.select(page)
        nav.showFilters(false)
        navScrolledAway = false
        arrange()
        if (slide) slideIntoCorner(playing.view)
        updatePip()
    }

    private fun expand() {
        if (moving) return
        val playing = mini ?: return
        val to = fullPosition()
        if (to == null || overlay != null) return finishExpand()
        moving = true
        miniBar.animate().alpha(0f).setStartDelay(0).setDuration(MOVE_MS).start()
        miniBacking.animate().alpha(0f).setStartDelay(0).setDuration(MOVE_MS).start()
        playing.view.animate().scaleX(to.first).scaleY(to.first).translationX(0f).translationY(to.second)
            .setStartDelay(0).setDuration(MOVE_MS).setInterpolator(DecelerateInterpolator(1.6f))
            .withEndAction {
                moving = false
                miniBar.alpha = 1f
                miniBacking.alpha = 1f
                finishExpand()
            }
            .start()
    }

    private fun finishExpand() {
        // Leaving Settings can itself close the mini player, so switch tabs first.
        showTab(NavPill.Tab.HOME, navigate = false)
        val playing = mini ?: return
        spare = active
        active = playing
        mini = null
        playing.call("setCompact(false)")
        playing.call("setBottom(96)")
        nav.showFilters(false)
        arrange()
    }

    private fun closeMini() {
        val playing = mini ?: return
        if (moving) {
            playing.view.animate().withEndAction(null).cancel()
            miniBar.animate().cancel()
            miniBacking.animate().cancel()
            miniBar.alpha = 1f
            miniBacking.alpha = 1f
            moving = false
        }
        mini = null
        spare = playing
        playing.call("setCompact(false)")
        playing.load(BLANK)
        active.call("setBottom(96)")
        stopPlaybackService()
        PlaybackHub.publish(Track())
        arrange()
        updatePip()
    }

    private fun previousPage(pane: WebPane): String {
        val stack = pane.view.copyBackForwardList()
        for (i in stack.currentIndex - 1 downTo 0) {
            val url = stack.getItemAtIndex(i).url
            if (url != BLANK && Uri.parse(url).path != "/watch") return url
        }
        return HOME
    }

    // --- Web pages ---

    override fun intercept(request: WebResourceRequest): WebResourceResponse? {
        val url = request.url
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

    override fun onExternalLink(url: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, url).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: ActivityNotFoundException) {
            // No browser installed; nothing useful to do.
        }
    }

    override fun onCommit(pane: WebPane) = hideSplash()

    override fun onStarted(pane: WebPane) {
        if (pane !== active) return
        offline.visibility = View.GONE
        nav.showFilters(false)
        navScrolledAway = false
        arrange()
    }

    override fun onFinished(pane: WebPane, url: String) {
        if (mini === pane) pane.call("setCompact(true)")
        if (mini != null && pane === active) pane.call("setBottom(176)")
        val now = isSignedIn()
        if (now != signedIn && Uri.parse(url).host?.endsWith("youtube.com") == true) {
            signedIn = now
            nav.setSignedIn(now)
            applySettings()
            pane.view.reload()
        }
    }

    override fun onFailed(pane: WebPane) {
        if (pane !== active) return
        hideSplash()
        offline.visibility = View.VISIBLE
    }

    override fun onUrl(pane: WebPane, url: String) {
        // Opening another video replaces the one in the mini player.
        if (pane === active && mini != null && Uri.parse(url).path == "/watch") closeMini()
    }

    override fun onRendererGone() {
        // The system reclaimed the web engine. Start again rather than crash.
        stopPlaybackService()
        recreate()
    }

    override fun onEnterFullscreen(pane: WebPane, view: View, callback: WebChromeClient.CustomViewCallback) {
        if (fullscreenView != null || pane !== active) {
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
        pane.call("reportSize()")
    }

    override fun onLeaveFullscreen() = leaveFullscreen()

    override fun onFilters(pane: WebPane, available: Boolean) {
        if (pane === active) nav.showFilters(available)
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
    override fun onVideoSize(pane: WebPane, width: Int, height: Int) {
        if (pane !== player || width <= 0 || height <= 0) return
        // Android accepts picture-in-picture shapes between 1:2.39 and 2.39:1.
        videoRatio = if (width.toFloat() / height in 0.42f..2.39f) Rational(width, height) else Rational(16, 9)
        updatePip()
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

    override fun onTrack(pane: WebPane, track: Track) {
        if (isDestroyed || pane !== player) return
        PlaybackHub.publish(track)
        miniBar.show(track)
        updatePip()
        if (settings[Feature.HISTORY]) watchHistory.record(track)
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

    override fun play() = player.call("play()")
    override fun pause() = player.call("pause()")
    override fun seekTo(positionMs: Long) = player.call("seek(${positionMs / 1000.0})")
    override fun next() = player.call("next()")
    override fun previous() = player.call("previous()")

    // --- Picture-in-picture ---

    private fun wantsPip() =
        settings[Feature.PIP] && PlaybackHub.track.playing && PlaybackHub.track.videoId.isNotEmpty()

    private fun pipParams(): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder().setAspectRatio(videoRatio)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setAutoEnterEnabled(wantsPip())
        return builder.build()
    }

    private fun updatePip() {
        // Some devices have picture-in-picture switched off and throw.
        runCatching { setPictureInPictureParams(pipParams()) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && wantsPip()) runCatching { enterPictureInPictureMode(pipParams()) }
    }

    private fun onPipChanged(info: PictureInPictureModeChangedInfo) {
        inPip = info.isInPictureInPictureMode
        if (moving) {
            mini?.view?.animate()?.withEndAction(null)?.cancel()
            miniBar.alpha = 1f
            miniBacking.alpha = 1f
            moving = false
        }
        if (fullscreenView == null) player.call("setCompact(${inPip || mini != null})")
        ViewCompat.requestApplyInsets(content)
        arrange()
        if (!inPip) {
            // The window was dismissed rather than opened up again.
            if (lifecycle.currentState == Lifecycle.State.CREATED) pause()
            else showTab(page, navigate = false)
        }
    }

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
        panes.forEach { it.view.post { it.view.evaluateJavascript("window.dispatchEvent(new Event('resize'))", null) } }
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
        player.call("setHeld(false)")
        windowInfo.addWindowLayoutInfoListener(this, mainExecutor, layoutConsumer)
    }

    override fun onStop() {
        windowInfo.removeWindowLayoutInfoListener(layoutConsumer)
        CookieManager.getInstance().flush()
        watchHistory.save()
        super.onStop()
        // With background play on, the WebView is intentionally left running.
        if (settings[Feature.BACKGROUND]) player.call("setHeld(true)") else pause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        linkFrom(intent)?.let {
            showTab(NavPill.Tab.HOME, navigate = false)
            exitFullscreen()
            active.load(it)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        player.view.saveState(outState)
    }

    override fun onDestroy() {
        stopPlaybackService()
        PlaybackHub.clear()
        historyView.release()
        panes.forEach {
            content.removeView(it.view)
            it.view.destroy()
        }
        super.onDestroy()
    }

    // --- Settings ---

    /** Pushes the current switches into the native views and the next page load. */
    private fun applySettings() {
        val background = settings[Feature.BACKGROUND]
        fullscreenLayer.swipesEnabled = settings[Feature.GESTURES]
        if (!background) stopPlaybackService()
        script = scripts.build(settings.snapshot(), signedIn, settings.accent)
        panes.forEach {
            it.view.keepAlive = background
            it.setScript(script)
        }
        updatePip()
    }

    // --- Tabs ---

    private fun onTab(next: NavPill.Tab) {
        filterSheet.close()
        when {
            next == NavPill.Tab.HOME && overlay == null -> goHome()
            next == NavPill.Tab.HOME && page == NavPill.Tab.HOME -> showTab(next, navigate = false)
            else -> showTab(next)
        }
    }

    private fun goHome() {
        showTab(NavPill.Tab.HOME, navigate = false)
        active.view.evaluateJavascript("!!(window.__luxtube && window.__luxtube.home())") {
            if (it != "true") active.load(HOME)
        }
    }

    /** History and Settings lie over the page; the other tabs are pages of their own. */
    private fun showTab(next: NavPill.Tab, navigate: Boolean = true) {
        val before = overlay
        overlay = next.takeIf {
            it == NavPill.Tab.HISTORY || it == NavPill.Tab.CONTINUE || it == NavPill.Tab.SETTINGS
        }
        if (overlay == null) {
            page = next
            if (navigate) {
                active.load(
                    when (next) {
                        NavPill.Tab.SUBSCRIPTIONS -> "${HOME}feed/subscriptions"
                        NavPill.Tab.LIBRARY -> "${HOME}feed/library"
                        else -> HOME
                    }
                )
            }
        }
        nav.select(overlay ?: page)
        navScrolledAway = false
        if (overlay == NavPill.Tab.HISTORY || overlay == NavPill.Tab.CONTINUE) {
            historyView.open(unfinished = overlay == NavPill.Tab.CONTINUE)
        } else {
            historyView.visibility = View.GONE
        }
        if (overlay == NavPill.Tab.SETTINGS && before != NavPill.Tab.SETTINGS) settingsOnOpen = settings.snapshot()
        if (overlay == NavPill.Tab.SETTINGS) menu.open() else menu.visibility = View.GONE
        arrange()
        if (before == NavPill.Tab.SETTINGS && overlay != NavPill.Tab.SETTINGS) applyChangedSettings()
    }

    private fun applyChangedSettings() {
        val changed = (settingsOnOpen - settings.snapshot()) + (settings.snapshot() - settingsOnOpen)
        if (changed.isEmpty()) return
        applySettings()
        if (!settings[Feature.MINI]) closeMini()
        // The rest are native; only these need the page loaded afresh.
        val native = setOf(Feature.GESTURES, Feature.HISTORY, Feature.MINI, Feature.PIP)
        if ((changed - native).isNotEmpty()) {
            closeMini()
            reloadInPlace()
        }
    }

    private fun openFilters() {
        showTab(page, navigate = false)
        active.view.evaluateJavascript("window.__luxtube ? window.__luxtube.filters() : []") { result ->
            val array = JSONTokener(result).nextValue() as? JSONArray ?: return@evaluateJavascript
            val filters = List(array.length()) {
                val o = array.getJSONObject(it)
                o.getString("label") to o.getBoolean("selected")
            }
            if (filters.isNotEmpty()) filterSheet.open(filters) { active.call("pickFilter($it)") }
        }
    }

    /** Reloads, returning to the same point in the video. */
    private fun reloadInPlace() {
        exitFullscreen()
        val web = active.view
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
        closeMini()
        val web = active.view
        fun startOver() {
            if (isDestroyed) return
            cookies.flush()
            showTab(NavPill.Tab.HOME, navigate = false)
            active.startAt(HOME)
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
        active.view.evaluateJavascript("window.__luxtube ? window.__luxtube.layoutReport() : ''") { result ->
            val report = JSONTokener(result).nextValue() as? String
            if (report.isNullOrEmpty()) return@evaluateJavascript
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
            startActivity(Intent.createChooser(send, "Share layout report"))
        }
    }

    override fun onAccent(accent: Accent) {
        settings.accent = accent
        Ui.accent = accent.color
        script = scripts.build(settings.snapshot(), signedIn, accent)
        panes.forEach {
            it.setScript(script)
            it.call("setAccent('${accent.hex}')")
        }
        nav.repaint()
        (splash as ImageView).setColorFilter(accent.color)
    }

    // --- Account ---

    override fun isSignedIn(): Boolean =
        CookieManager.getInstance().getCookie(HOME)?.split(';')?.any { it.trim().startsWith("SAPISID=") } == true

    override fun onSignIn() {
        closeMini()
        showTab(NavPill.Tab.HOME, navigate = false)
        active.signIn(SIGN_IN)
    }

    override fun onSignOut() {
        closeMini()
        CookieManager.getInstance().removeAllCookies {
            CookieManager.getInstance().flush()
            showTab(NavPill.Tab.HOME, navigate = false)
            active.startAt(HOME)
        }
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

    private companion object {
        const val HOME = "https://m.youtube.com/"
        const val BLANK = "about:blank"
        const val SIGN_IN =
            "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2F"
        const val SPLASH_LIMIT_MS = 6000L
        const val SETTLE_MS = 80L
        const val MOVE_MS = 240L

        /** Height in dp kept below the mini player for the navigation bar. */
        const val MINI_BOTTOM = 72
    }
}
