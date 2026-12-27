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
                        (document.head || document.documentElement
