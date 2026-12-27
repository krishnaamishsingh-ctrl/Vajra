package com.vajra.focus.service

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import com.vajra.focus.MainActivity
import com.vajra.focus.data.StrictLockStore

class VajraAccessibilityService : AccessibilityService() {

    private lateinit var store: StrictLockStore
    private lateinit var keyguardManager: KeyguardManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var cachedImePackages: Set<String> = emptySet()
    private var lastImeRefreshMs: Long = 0L
    private var lastActionTimeMs: Long = 0L
    private var lastToastTimeMs: Long = 0L
    private var lastWindowCheckMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        store = StrictLockStore(this)
        keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isConnected = true
        refreshImePackages(force = true)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        isConnected = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        isConnected = false
        super.onDestroy()
    }

    override fun onInterrupt() {
        // No continuous feedback stream to interrupt.
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        val isStrict = store.isStrictCurrentlyEnforced()
        val isNormal = !isStrict && store.isNormalFocusActive
        if (!isStrict && !isNormal) return

        if (keyguardManager.isKeyguardLocked) return

        val eventPkg = event.packageName?.toString() ?: return
        val eventCls = event.className?.toString().orEmpty()
        val eventType = event.eventType

        if (isStrict) {
            handleStrictMode(eventPkg, eventCls, eventType)
        } else {
            handleNormalMode(eventPkg, eventType)
        }
    }

    private fun handleStrictMode(eventPkg: String, eventCls: String, eventType: Int) {
        refreshImePackages(force = false)

        if (eventPkg == SYSTEM_UI_PACKAGE) {
            if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                eventCls.contains("Recents", ignoreCase = true)
            ) {
                bringVajraToFront(withBack = false, toastText = "Strict Mode active")
                return
            }

            if (isShadeOrQuickSettingsOpen(eventCls, eventType)) {
                dismissNotificationShade()
            }
            return
        }

        if (eventPkg == VIVO_UPSLIDE_PACKAGE) {
            dismissNotificationShade()
            return
        }

        if (eventPkg == packageName) {
            checkVisibleSplitOrPipWindows(isStrict = true)
            return
        }

        if (eventPkg in cachedImePackages) return
        if (isCallPackageAllowedInStrictMode(eventPkg)) return

        if (eventPkg == ANDROID_SYSTEM_PACKAGE) {
            if (eventCls.contains("Chooser", ignoreCase = true) ||
                eventCls.contains("Resolver", ignoreCase = true)
            ) {
                bringVajraToFront(withBack = true, toastText = "Strict Mode: Sharing locked")
            }
            return
        }

        if (eventPkg in SETTINGS_OR_INSTALLER_PACKAGES) {
            bringVajraToFront(withBack = true, toastText = "Strict Mode: Settings locked")
            return
        }

        val strictBlocked = store.getStrictBlockedPackages()
        val shouldEnforce = eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            eventPkg in strictBlocked

        if (shouldEnforce) {
            val pressBackFirst = eventPkg in strictBlocked
            val message = if (eventPkg in strictBlocked) {
                "Blocked during Strict Mode"
            } else {
                "Strict Mode active"
            }
            bringVajraToFront(withBack = pressBackFirst, toastText = message)
        }
    }

    private fun handleNormalMode(eventPkg: String, eventType: Int) {
        if (eventPkg == packageName ||
            eventPkg == SYSTEM_UI_PACKAGE ||
            eventPkg == ANDROID_SYSTEM_PACKAGE
        ) {
            return
        }

        val blocked = store.getBlockedPackages()
        if (eventPkg in blocked) {
            if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            ) {
                bringVajraToFront(withBack = true, toastText = "Blocked during Focus Mode")
            }
            return
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
            eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED
        ) {
            if (isShortsOrReelsVisible(eventPkg)) {
                pressBackWithToast("Shorts / Reels blocked in Focus Mode")
            }
        }
    }

    private fun isShadeOrQuickSettingsOpen(eventCls: String, eventType: Int): Boolean {
        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (eventCls.contains("NotificationShade", ignoreCase = true) ||
                eventCls.contains("StatusBarExpanded", ignoreCase = true) ||
                eventCls.contains("QuickSettings", ignoreCase = true)
            ) {
                return true
            }
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            val root = rootInActiveWindow ?: return false
            return try {
                val rootPkg = root.packageName?.toString()
                rootPkg == SYSTEM_UI_PACKAGE && hasAnyViewId(root, QUICK_SETTINGS_VIEW_IDS)
            } finally {
                safeRecycle(root)
            }
        }
        return false
    }

    private fun isShortsOrReelsVisible(eventPkg: String): Boolean {
        val targetIds = when (eventPkg) {
            YOUTUBE_PACKAGE -> YOUTUBE_SHORTS_VIEW_IDS
            INSTAGRAM_PACKAGE -> INSTAGRAM_REELS_VIEW_IDS
            else -> return false
        }

        val root = rootInActiveWindow ?: return false
        return try {
            val rootPkg = root.packageName?.toString()
            rootPkg == eventPkg && hasAnyViewId(root, targetIds)
        } finally {
            safeRecycle(root)
        }
    }

    private fun checkVisibleSplitOrPipWindows(isStrict: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastWindowCheckMs < WINDOW_CHECK_COOLDOWN_MS) return
        lastWindowCheckMs = now

        val interactiveWindows = windows ?: return
        for (window in interactiveWindows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val root = window.root ?: continue
            val winPkg = try {
                root.packageName?.toString().orEmpty()
            } finally {
                safeRecycle(root)
            }

            if (winPkg.isEmpty() || winPkg == packageName || winPkg == SYSTEM_UI_PACKAGE) continue
            if (winPkg in cachedImePackages) continue
            if (isStrict && isCallPackageAllowedInStrictMode(winPkg)) continue

            if (isStrict) {
                bringVajraToFront(withBack = false, toastText = "Strict Mode: Multi-window blocked")
                return
            }
        }
    }

    private fun isCallPackageAllowedInStrictMode(pkg: String): Boolean {
        if (pkg in EMERGENCY_AND_INCALL_PACKAGES) return true
        return !store.blockIncomingCalls && pkg in DIALER_PACKAGES
    }

    private fun dismissNotificationShade() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastActionTimeMs < ACTION_COOLDOWN_MS) return
        lastActionTimeMs = now

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        } else {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }
        showToast("Quick Settings locked in Strict Mode")
    }

    private fun pressBackWithToast(message: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastActionTimeMs < ACTION_COOLDOWN_MS) return
        lastActionTimeMs = now

        performGlobalAction(GLOBAL_ACTION_BACK)
        showToast(message)
    }

    private fun bringVajraToFront(withBack: Boolean, toastText: String?) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastActionTimeMs < ACTION_COOLDOWN_MS) return
        lastActionTimeMs = now

        if (withBack) {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }

        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
        }
        startActivity(intent)

        if (!toastText.isNullOrEmpty()) {
            showToast(toastText)
        }
    }

    private fun showToast(message: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastToastTimeMs < TOAST_COOLDOWN_MS) return
        lastToastTimeMs = now

        mainHandler.post {
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshImePackages(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastImeRefreshMs < IME_CACHE_TTL_MS) return
        lastImeRefreshMs = now

        cachedImePackages = try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.enabledInputMethodList?.mapNotNull { it.packageName }?.toSet() ?: emptySet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun hasAnyViewId(root: AccessibilityNodeInfo, viewIds: List<String>): Boolean {
        for (id in viewIds) {
            val matches = root.findAccessibilityNodeInfosByViewId(id)
            if (!matches.isNullOrEmpty()) {
                matches.forEach { safeRecycle(it) }
                return true
            }
        }
        return false
    }

    @Suppress("DEPRECATION")
    private fun safeRecycle(node: AccessibilityNodeInfo?) {
        if (node != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            try {
                node.recycle()
            } catch (_: IllegalStateException) {
                // Already recycled by framework.
            }
        }
    }

    companion object {
        @Volatile
        var isConnected: Boolean = false
            private set

        private const val ACTION_COOLDOWN_MS = 550L
        private const val TOAST_COOLDOWN_MS = 2000L
        private const val WINDOW_CHECK_COOLDOWN_MS = 450L
        private const val IME_CACHE_TTL_MS = 30_000L

        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
        private const val ANDROID_SYSTEM_PACKAGE = "android"
        private const val VIVO_UPSLIDE_PACKAGE = "com.vivo.upslide"
        private const val YOUTUBE_PACKAGE = "com.google.android.youtube"
        private const val INSTAGRAM_PACKAGE = "com.instagram.android"

        private val SETTINGS_OR_INSTALLER_PACKAGES = setOf(
            "com.android.settings",
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.android.vending",
            "com.vivo.appstore"
        )

        private val EMERGENCY_AND_INCALL_PACKAGES = setOf(
            "com.android.incallui",
            "com.samsung.android.incallui",
            "com.vivo.incallui",
            "com.android.server.telecom",
            "com.android.phone",
            "com.android.emergency"
        )

        private val DIALER_PACKAGES = setOf(
            "com.google.android.dialer",
            "com.android.dialer"
        )

        private val QUICK_SETTINGS_VIEW_IDS = listOf(
            "com.android.systemui:id/qs_frame",
            "com.android.systemui:id/quick_settings_panel",
            "com.android.systemui:id/expanded_qs_scroll_view",
            "com.android.systemui:id/notification_stack_scroller",
            "com.android.systemui:id/qqs_header_bottom_container"
        )

        private val YOUTUBE_SHORTS_VIEW_IDS = listOf(
            "com.google.android.youtube:id/reel_player_page_container",
            "com.google.android.youtube:id/reel_recycler",
            "com.google.android.youtube:id/reel_progress_bar",
            "com.google.android.youtube:id/shorts_player_container"
        )

        private val INSTAGRAM_REELS_VIEW_IDS = listOf(
            "com.instagram.android:id/clips_viewer_view_pager",
            "com.instagram.android:id/clips_video_container"
        )
    }
}
