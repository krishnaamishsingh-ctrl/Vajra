package com.vajra.focus

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.vajra.focus.data.StrictLockStore
import org.json.JSONArray

class StudyPlayerActivity : AppCompatActivity() {

    private lateinit var store: StrictLockStore
    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var headerBar: LinearLayout
    private lateinit var fullscreenContainer: FrameLayout

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private var mode: String = MODE_WEBSITE
    private var rawValue: String = ""
    private var initialUrl: String = ""
    private var lockedVideoId: String? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var ownerCheckAttempts = 0
    private var lastRedirectMs = 0L
    private var lastToastMs = 0L
    private var lastCheckedUrl = ""

    private val ownerCheckRunnable = Runnable {
        if (mode == MODE_CHANNEL && !isDestroyed) {
            runChannelOwnerCheck()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = StrictLockStore(this)

        mode = intent.getStringExtra(EXTRA_MODE).orEmpty()
        rawValue = intent.getStringExtra(EXTRA_VALUE).orEmpty().trim()

        val resolved = resolveInitialTarget()
        if (resolved == null) {
            showToast("Invalid ya blocked study link")
            finish()
            return
        }
        initialUrl = resolved

        window.statusBarColor = Color.parseColor(COLOR_BG)
        window.navigationBarColor = Color.parseColor(COLOR_BG)

        setContentView(buildContentView())
        configureWebView()
        setupBackNavigation()

        webView.loadUrl(initialUrl)
    }

    private fun resolveInitialTarget(): String? {
        if (rawValue.isEmpty()) return null
        return when (mode) {
            MODE_CHANNEL -> {
                val allowed = store.getAllowedChannels()
                val match = allowed.firstOrNull { it.equals(rawValue, ignoreCase = true) }
                    ?: return null
                "https://m.youtube.com/$match/videos"
            }
            MODE_VIDEO -> {
                val isWhitelisted = store.getAllowedVideoUrls()
                    .any { it.equals(rawValue, ignoreCase = true) }
                if (!isWhitelisted) return null

                val candidate = if (rawValue.contains("://")) rawValue else "https://$rawValue"
                val uri = Uri.parse(candidate)
                val path = uri.path.orEmpty().lowercase()
                val videoId = extractYouTubeVideoId(uri) ?: return null
                lockedVideoId = videoId

                if (path.startsWith("/shorts/")) {
                    if (!store.allowStudyChannelShorts) return null
                    "https://m.youtube.com/shorts/$videoId"
                } else {
                    "https://m.youtube.com/watch?v=$videoId"
                }
            }
            MODE_WEBSITE -> {
                if (!store.isWebsiteHostAllowed(rawValue)) return null
                val cleanHost = rawValue
                    .removePrefix("https://")
                    .removePrefix("http://")
                    .substringBefore("/")
                    .substringBefore("?")
                    .trim()
                "https://$cleanHost"
            }
            else -> null
        }
    }

    private fun buildContentView(): View {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor(COLOR_BG))
        }

        val mainColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        headerBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor(COLOR_SURFACE))
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }

        val btnBack = makeHeaderButton("←") { finish() }
        headerBar.addView(btnBack, LinearLayout.LayoutParams(dp(38), dp(36)))

        val titleView = TextView(this).apply {
            text = when (mode) {
                MODE_CHANNEL -> "Channel • $rawValue"
                MODE_VIDEO -> "Study Lecture"
                else -> rawValue
            }
            setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            setPadding(dp(10), 0, dp(8), 0)
        }
        headerBar.addView(
            titleView,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )

        val btnHome = makeHeaderButton("⌂") {
            cancelOwnerCheck()
            webView.loadUrl(initialUrl)
        }
        headerBar.addView(
            btnHome,
            LinearLayout.LayoutParams(dp(38), dp(36)).apply { marginEnd = dp(6) }
        )

        val btnReload = makeHeaderButton("↻") {
            webView.reload()
        }
        headerBar.addView(btnReload, LinearLayout.LayoutParams(dp(38), dp(36)))

        mainColumn.addView(
            headerBar,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressTintList = ColorStateList.valueOf(Color.parseColor(COLOR_PRIMARY))
            progressBackgroundTintList = ColorStateList.valueOf(Color.parseColor(COLOR_BORDER))
            visibility = View.GONE
        }
        mainColumn.addView(
            progressBar,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(3)
            )
        )

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor(COLOR_BG))
        }
        mainColumn.addView(
            webView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        root.addView(
            mainColumn,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        fullscreenContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }
        root.addView(
            fullscreenContainer,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        return root
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.setSupportMultipleWindows(false)
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        if (mode == MODE_CHANNEL) {
            webView.addJavascriptInterface(OwnerCheckBridge(), BRIDGE_NAME)
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress in 1..99) {
                    progressBar.visibility = View.VISIBLE
                    progressBar.progress = newProgress
                } else {
                    progressBar.visibility = View.GONE
                }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) return
                if (customView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customView = view
                customViewCallback = callback
                headerBar.visibility = View.GONE
                progressBar.visibility = View.GONE
                fullscreenContainer.addView(
                    view,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                fullscreenContainer.visibility = View.VISIBLE
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                setSystemBarsHidden(true)
            }

            override fun onHideCustomView() {
                exitFullscreenIfActive()
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return true
                val scheme = uri.scheme?.lowercase().orEmpty()
                if (scheme != "http" && scheme != "https") {
                    showToast("External app launch blocked hai")
                    return true
                }

                val url = uri.toString()
                if (!request.isForMainFrame) {
                    if (isBlockedSubframeUrl(uri)) {
                        return true
                    }
                    return false
                }

                return if (isAllowedMainFrameUrl(uri)) {
                    false
                } else {
                    showToast(getBlockedMessage())
                    true
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (url.isNullOrBlank() || url == "about:blank") return
                val uri = Uri.parse(url)
                if (!isAllowedMainFrameUrl(uri)) {
                    cancelOwnerCheck()
                    redirectToInitial(getBlockedMessage())
                    return
                }
                if (url != lastCheckedUrl) {
                    cancelOwnerCheck()
                    lastCheckedUrl = url
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url.isNullOrBlank() || url == "about:blank") return
                if (mode == MODE_CHANNEL || mode == MODE_VIDEO) {
                    injectYouTubeCleanupCss()
                    if (mode == MODE_CHANNEL && isYouTubeWatchOrShorts(Uri.parse(url))) {
                        scheduleOwnerCheck(resetAttempts = true)
                    }
                }
            }

            override fun doUpdateVisitedHistory(
                view: WebView?,
                url: String?,
                isReload: Boolean
            ) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (url.isNullOrBlank() || url == "about:blank") return
                val uri = Uri.parse(url)
                if (!isAllowedMainFrameUrl(uri)) {
                    cancelOwnerCheck()
                    redirectToInitial(getBlockedMessage())
                    return
                }
                if (mode == MODE_CHANNEL || mode == MODE_VIDEO) {
                    injectYouTubeCleanupCss()
                    if (mode == MODE_CHANNEL && isYouTubeWatchOrShorts(uri) && url != lastCheckedUrl) {
                        lastCheckedUrl = url
                        scheduleOwnerCheck(resetAttempts = true)
                    }
                }
            }
        }
    }

    private fun isBlockedSubframeUrl(uri: Uri): Boolean {
        val host = normalizeHost(uri.host) ?: return false
        val path = uri.path.orEmpty().lowercase()
        if (isYouTubeHost(host)) {
            if (path.startsWith("/shorts/") && !store.allowStudyChannelShorts) return true
            if (path == "/results" || path.startsWith("/feed")) return true
            if (mode == MODE_WEBSITE && !path.startsWith("/embed/")) return true
        }
        return false
    }

    private fun isAllowedMainFrameUrl(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "http" && scheme != "https") return false
        val host = normalizeHost(uri.host) ?: return false
        val path = uri.path.orEmpty().lowercase()

        return when (mode) {
            MODE_WEBSITE -> {
                if (store.isWebsiteHostAllowed(host)) return true
                if (!store.isStrictCurrentlyEnforced() && host in LOGIN_HOSTS_WHEN_NOT_STRICT) {
                    return true
                }
                false
            }
            MODE_VIDEO -> {
                if (!isYouTubeHost(host)) return false
                if (path.startsWith("/shorts/") && !store.allowStudyChannelShorts) return false
                val targetId = lockedVideoId ?: return false
                val currentId = extractYouTubeVideoId(uri)
                currentId != null && currentId == targetId
            }
            MODE_CHANNEL -> {
                if (!isYouTubeHost(host)) return false
                if (path.isEmpty() || path == "/") return false
                if (path == "/results" || path.startsWith("/feed")) return false
                if (path.startsWith("/shorts/")) {
                    return store.allowStudyChannelShorts
                }
                if (path == "/watch") {
                    return !uri.getQueryParameter("v").isNullOrBlank()
                }
                if (path == "/playlist") {
                    return !uri.getQueryParameter("list").isNullOrBlank()
                }
                if (path.startsWith("/embed/") || path.startsWith("/live/")) {
                    return true
                }
                isAllowedChannelPath(path)
            }
            else -> false
        }
    }

    private fun isAllowedChannelPath(lowerPath: String): Boolean {
        val trimmed = lowerPath.trimEnd('/')
        val allowed = store.getAllowedChannels()
        return allowed.any { entry ->
            val prefix = "/" + entry.lowercase().trimStart('/').trimEnd('/')
            trimmed == prefix || trimmed.startsWith("$prefix/")
        }
    }

    private fun isYouTubeWatchOrShorts(uri: Uri): Boolean {
        val host = normalizeHost(uri.host) ?: return false
        if (!isYouTubeHost(host)) return false
        val path = uri.path.orEmpty().lowercase()
        return path == "/watch" || path.startsWith("/shorts/")
    }

    private fun extractYouTubeVideoId(uri: Uri): String? {
        val host = normalizeHost(uri.host) ?: return null
        val path = uri.path.orEmpty()
        val rawId = when {
            host == "youtu.be" -> path.trimStart('/').substringBefore("/")
            host == "youtube.com" || host == "youtube-nocookie.com" -> {
                val lowerPath = path.lowercase()
                when {
                    lowerPath == "/watch" -> uri.getQueryParameter("v")
                    lowerPath.startsWith("/embed/") -> path.substring("/embed/".length).substringBefore("/")
                    lowerPath.startsWith("/live/") -> path.substring("/live/".length).substringBefore("/")
                    lowerPath.startsWith("/shorts/") -> path.substring("/shorts/".length).substringBefore("/")
                    else -> null
                }
            }
            else -> null
        }
        return rawId?.takeIf { it.isNotBlank() }
    }

    private fun isYouTubeHost(normalizedHost: String): Boolean {
        return normalizedHost == "youtube.com" ||
            normalizedHost == "youtu.be" ||
            normalizedHost == "youtube-nocookie.com"
    }

    private fun normalizeHost(rawHost: String?): String? {
        if (rawHost.isNullOrBlank()) return null
        return rawHost.lowercase()
            .removePrefix("www.")
            .removePrefix("m.")
            .trimEnd('.')
    }

    private fun getBlockedMessage(): String {
        return when (mode) {
            MODE_WEBSITE -> "Strict Mode: Sirf saved study websites allowed hain"
            MODE_VIDEO -> "Sirf yeh saved lecture video allowed hai"
            else -> "Sirf saved study channels ke videos allowed hain"
        }
    }

    private fun redirectToInitial(message: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastRedirectMs < REDIRECT_COOLDOWN_MS) return
        lastRedirectMs = now
        showToast(message)
        mainHandler.post {
            if (!isDestroyed) {
                webView.loadUrl(initialUrl)
            }
        }
    }

    private fun injectYouTubeCleanupCss() {
        val extraRules = buildString {
            append("ytm-pivot-bar-renderer, .pivot-bar-content, ytm-mobile-topbar-renderer .topbar-menu-button-avatar-button, ")
            append("button[aria-label=\"Search YouTube\"], button[aria-label=\"Search\"], ytm-searchbox, ")
            append(".mobile-topbar-header-content a[href=\"/\"] { display: none !important; pointer-events: none !important; } ")
            if (!store.allowStudyChannelShorts) {
                append("ytm-reel-shelf-renderer, a[href*=\"/shorts/\"] { display: none !important; pointer-events: none !important; } ")
            }
            if (mode == MODE_VIDEO) {
                append("ytm-item-section-renderer[section-identifier=\"related-items\"], ")
                append("ytm-watch-next-secondary-results-renderer, ytm-comment-section-renderer { display: none !important; } ")
            }
        }

        val js = """
            (function() {
                try {
                    var id = 'vajra-yt-guard-css';
                    var s = document.getElementById(id);
                    if (!s) {
                        s = document.createElement('style');
                        s.id = id;
                                                (document.head || document.documentElement).appendChild(s);
                    }
                    s.textContent = '$extraRules';
                } catch (e) {}
            })();
        """.trimIndent()

        webView.evaluateJavascript(js, null)
    }

    private fun scheduleOwnerCheck(resetAttempts: Boolean) {
        if (resetAttempts) ownerCheckAttempts = 0
        mainHandler.removeCallbacks(ownerCheckRunnable)
        mainHandler.postDelayed(ownerCheckRunnable, OWNER_CHECK_DELAY_MS)
    }

    private fun cancelOwnerCheck() {
        mainHandler.removeCallbacks(ownerCheckRunnable)
        ownerCheckAttempts = 0
    }

    private fun runChannelOwnerCheck() {
        val allowedJson = JSONArray(store.getAllowedChannels().toList()).toString()
        val js = """
            (function() {
                try {
                    var allowed = $allowedJson;
                    var lowerPath = (location.pathname || '').toLowerCase();
                    if (lowerPath.indexOf('/watch') !== 0 && lowerPath.indexOf('/shorts/') !== 0) {
                        return;
                    }
                    var selectors = [
                        'ytm-slim-owner-renderer a[href]',
                        'ytm-video-owner-renderer a[href]',
                        'a.slim-owner-icon-and-title[href]',
                        'ytd-video-owner-renderer a[href]',
                        'ytm-reel-video-renderer[is-active] a[href]',
                        'ytm-reel-player-header-renderer a[href]'
                    ];
                    var found = [];
                    for (var i = 0; i < selectors.length; i++) {
                        var nodes = document.querySelectorAll(selectors[i]);
                        for (var j = 0; j < nodes.length; j++) {
                            var href = nodes[j].getAttribute('href') || '';
                            href = href.split('?')[0].split('#')[0].replace(/\/+$/, '');
                            if (href.indexOf('http') === 0) {
                                var idx = href.toLowerCase().indexOf('youtube.com/');
                                if (idx >= 0) href = '/' + href.substring(idx + 12);
                            }
                            var lowerHref = href.toLowerCase();
                            if (lowerHref.indexOf('/@') === 0 || lowerHref.indexOf('/channel/') === 0 || lowerHref.indexOf('/c/') === 0) {
                                var norm = lowerHref.substring(1);
                                var parts = norm.split('/');
                                if (parts[0].charAt(0) === '@') {
                                    norm = parts[0];
                                } else if (parts.length >= 2) {
                                    norm = parts[0] + '/' + parts[1];
                                }
                                if (found.indexOf(norm) === -1) found.push(norm);
                            }
                        }
                    }
                    if (found.length === 0) {
                        window.$BRIDGE_NAME.onOwnerCheckResult(location.href, 'PENDING');
                        return;
                    }
                    var ok = false;
                    for (var a = 0; a < allowed.length; a++) {
                        var target = String(allowed[a]).toLowerCase();
                        for (var f = 0; f < found.length; f++) {
                            if (found[f] === target) { ok = true; break; }
                        }
                        if (ok) break;
                    }
                    window.$BRIDGE_NAME.onOwnerCheckResult(location.href, ok ? 'ALLOWED' : 'BLOCKED');
                } catch (e) {}
            })();
        """.trimIndent()

        webView.evaluateJavascript(js, null)
    }

    private inner class OwnerCheckBridge {
        @JavascriptInterface
        fun onOwnerCheckResult(checkedUrl: String, status: String) {
            mainHandler.post {
                if (isDestroyed || mode != MODE_CHANNEL) return@post
                val current = webView.url.orEmpty()
                if (checkedUrl != current) return@post

                when (status) {
                    "BLOCKED" -> {
                        cancelOwnerCheck()
                        redirectToInitial("Yeh video saved study channel ka nahi hai")
                    }
                    "PENDING" -> {
                        if (ownerCheckAttempts < MAX_OWNER_CHECK_ATTEMPTS) {
                            ownerCheckAttempts++
                            scheduleOwnerCheck(resetAttempts = false)
                        }
                    }
                    else -> cancelOwnerCheck()
                }
            }
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customView != null -> exitFullscreenIfActive()
                    webView.canGoBack() -> webView.goBack()
                    else -> finish()
                }
            }
        })
    }

    private fun exitFullscreenIfActive() {
        val view = customView ?: return
        fullscreenContainer.removeView(view)
        fullscreenContainer.visibility = View.GONE
        headerBar.visibility = View.VISIBLE
        customView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        setSystemBarsHidden(false)
    }

    @Suppress("DEPRECATION")
    private fun setSystemBarsHidden(hidden: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val controller = window.insetsController ?: return
            if (hidden) {
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                controller.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            }
        } else {
            window.decorView.systemUiVisibility = if (hidden) {
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            } else {
                View.SYSTEM_UI_FLAG_VISIBLE
            }
        }
    }

    private fun makeHeaderButton(label: String, onClick: () -> Unit): TextView {
        val shape = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(8).toFloat()
            setColor(Color.parseColor(COLOR_ELEVATED))
            setStroke(dp(1), Color.parseColor(COLOR_BORDER))
        }
        val ripple = RippleDrawable(
            ColorStateList.valueOf(Color.parseColor("#33FFFFFF")),
            shape,
            shape
        )
        return TextView(this).apply {
            text = label
            setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = ripple
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    private fun showToast(message: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastToastMs < TOAST_COOLDOWN_MS) return
        lastToastMs = now
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) {
            webView.onResume()
        }
    }

    override fun onPause() {
        if (::webView.isInitialized) {
            webView.onPause()
        }
        cancelOwnerCheck()
        super.onPause()
    }

    override fun onDestroy() {
        cancelOwnerCheck()
        exitFullscreenIfActive()
        if (::webView.isInitialized) {
            webView.stopLoading()
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.destroy()
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_VALUE = "extra_value"

        const val MODE_CHANNEL = "channel"
        const val MODE_VIDEO = "video"
        const val MODE_WEBSITE = "website"

        private const val BRIDGE_NAME = "VajraBridge"
        private const val OWNER_CHECK_DELAY_MS = 1400L
        private const val MAX_OWNER_CHECK_ATTEMPTS = 4
        private const val REDIRECT_COOLDOWN_MS = 900L
        private const val TOAST_COOLDOWN_MS = 1800L

        private val LOGIN_HOSTS_WHEN_NOT_STRICT = setOf(
            "accounts.google.com",
            "accounts.youtube.com"
        )

        private const val COLOR_BG = "#0B0F19"
        private const val COLOR_SURFACE = "#131A2B"
        private const val COLOR_ELEVATED = "#1C253B"
        private const val COLOR_BORDER = "#2A3654"
        private const val COLOR_PRIMARY = "#38BDF8"
        private const val COLOR_TEXT_PRIMARY = "#E2E8F0"
    }
}

