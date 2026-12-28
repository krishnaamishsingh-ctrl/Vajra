package com.vajra.focus.service

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect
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
    private var lastCallDeclineTimeMs: Long = 0L

    private var pendingEnforceRunnable: Runnable? = null
    private var pendingShadeDismissRunnable: Runnable? = null
    private var pendingPostDeclineRunnable: Runnable? = null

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
        clearPendingRunnables()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        isConnected = false
        clearPendingRunnables()
        super.onDestroy()
    }

    override fun onInterrupt() {
        // No continuous feedback stream to interrupt.
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        val isStrict = store.isStrictCurrentlyEnforced()
        val isNormal = !isStrict && store.isNormalFocusActive
        if (!isStrict && !isNormal) {
            clearPendingRunnables()
            return
        }

        if (keyguardManager.isKeyguardLocked) {
            clearPendingRunnables()
            return
        }

        val eventType = event.eventType
        if (eventType !in UI_ENFORCEMENT_EVENTS) return

        val eventPkg = event.packageName?.toString() ?: return
        val eventCls = event.className?.toString().orEmpty()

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
                val activePkg = getActiveForegroundPackage()
                if (activePkg != null && activePkg != packageName) {
                    bringVajraToFront(withBack = false, toastText = "Strict Mode active")
                } else {
                    scheduleForegroundVerify(eventPkg, eventCls)
                }
                return
            }

            if (isShadeOrQuickSettingsOpen(eventCls, eventType)) {
                dismissNotificationShade(expectedPkg = SYSTEM_UI_PACKAGE)
            }
            return
        }

        if (eventPkg == VIVO_UPSLIDE_PACKAGE) {
            if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                dismissNotificationShade(expectedPkg = VIVO_UPSLIDE_PACKAGE)
            }
            return
        }

        if (eventPkg == packageName) {
            checkVisibleSplitOrPipWindows()
            return
        }

        if (eventPkg in cachedImePackages) return
        if (isCallPackageAllowedInStrictMode(eventPkg)) return

        if (eventPkg == ANDROID_SYSTEM_PACKAGE) {
            if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                (eventCls.contains("Chooser", ignoreCase = true) ||
                    eventCls.contains("Resolver", ignoreCase = true))
            ) {
                val activePkg = getActiveForegroundPackage()
                if (activePkg == ANDROID_SYSTEM_PACKAGE) {
                    bringVajraToFront(withBack = true, toastText = "Strict Mode: Sharing locked")
                } else {
                    scheduleForegroundVerify(eventPkg, eventCls)
                }
            }
            return
        }

        val strictBlocked = store.getStrictBlockedPackages()
        val isWhatsApp = eventPkg in WHATSAPP_PACKAGES

        val shouldConsiderEnforce = eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                (eventPkg in strictBlocked || (isWhatsApp && store.blockIncomingCalls)))

        if (!shouldConsiderEnforce) return

        val activePkg = getActiveForegroundPackage()

        // If Vajra (or null during a toast/heads-up popup) is active, do NOT bounce immediately.
        // Re-check briefly later so real app launches are still caught.
        if (activePkg == null || activePkg == packageName) {
            if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                scheduleForegroundVerify(eventPkg, eventCls)
            }
            return
        }

        // Ignore background content events from apps that are not actually in the foreground.
        if (activePkg != eventPkg) return

        enforceActiveExternalPackage(activePkg, eventCls, strictBlocked)
    }

    private fun enforceActiveExternalPackage(
        activePkg: String,
        eventCls: String,
        strictBlocked: Set<String>
    ) {
        if (activePkg == packageName ||
            activePkg in cachedImePackages ||
            isCallPackageAllowedInStrictMode(activePkg)
        ) {
            return
        }

        if (activePkg == SYSTEM_UI_PACKAGE) {
            if (eventCls.contains("Recents", ignoreCase = true)) {
                bringVajraToFront(withBack = false, toastText = "Strict Mode active")
            }
            return
        }

        if (activePkg == VIVO_UPSLIDE_PACKAGE) {
            dismissNotificationShade(expectedPkg = VIVO_UPSLIDE_PACKAGE)
            return
        }

        if (activePkg == ANDROID_SYSTEM_PACKAGE) {
            if (eventCls.contains("Chooser", ignoreCase = true) ||
                eventCls.contains("Resolver", ignoreCase = true)
            ) {
                bringVajraToFront(withBack = true, toastText = "Strict Mode: Sharing locked")
            }
            return
        }

        if (activePkg in SETTINGS_OR_INSTALLER_PACKAGES) {
            bringVajraToFront(withBack = true, toastText = "Strict Mode: Settings locked")
            return
        }

        // Backup auto-decline for WhatsApp / WhatsApp Business incoming call screen.
        if (activePkg in WHATSAPP_PACKAGES && store.blockIncomingCalls) {
            val declined = tryDeclineWhatsAppCall(eventCls)
            if (declined) {
                scheduleBringBackAfterDecline()
                return
            }
        }

        val pressBackFirst = activePkg in strictBlocked
        val message = if (activePkg in strictBlocked) {
            "Blocked during Strict Mode"
        } else {
            "Strict Mode active"
        }
        bringVajraToFront(withBack = pressBackFirst, toastText = message)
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
                val activePkg = getActiveForegroundPackage()
                if (activePkg == eventPkg) {
                    bringVajraToFront(withBack = true, toastText = "Blocked during Focus Mode")
                } else if (activePkg == null && eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                    scheduleNormalBlockedVerify(eventPkg)
                }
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

    private fun scheduleForegroundVerify(expectedPkg: String, eventCls: String) {
        pendingEnforceRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable {
            pendingEnforceRunnable = null
            if (!store.isStrictCurrentlyEnforced() || keyguardManager.isKeyguardLocked) return@Runnable

            val activePkg = getActiveForegroundPackage() ?: return@Runnable
            if (activePkg == packageName ||
                activePkg in cachedImePackages ||
                isCallPackageAllowedInStrictMode(activePkg)
            ) {
                return@Runnable
            }

            if (activePkg == expectedPkg || activePkg in SETTINGS_OR_INSTALLER_PACKAGES) {
                enforceActiveExternalPackage(
                    activePkg = activePkg,
                    eventCls = eventCls,
                    strictBlocked = store.getStrictBlockedPackages()
                )
            }
        }
        pendingEnforceRunnable = runnable
        mainHandler.postDelayed(runnable, FOREGROUND_VERIFY_DELAY_MS)
    }

    private fun scheduleNormalBlockedVerify(expectedPkg: String) {
        pendingEnforceRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable {
            pendingEnforceRunnable = null
            if (store.isStrictCurrentlyEnforced() || !store.isNormalFocusActive) return@Runnable
            if (keyguardManager.isKeyguardLocked) return@Runnable

            val activePkg = getActiveForegroundPackage() ?: return@Runnable
            if (activePkg == expectedPkg && activePkg in store.getBlockedPackages()) {
                bringVajraToFront(withBack = true, toastText = "Blocked during Focus Mode")
            }
        }
        pendingEnforceRunnable = runnable
        mainHandler.postDelayed(runnable, FOREGROUND_VERIFY_DELAY_MS)
    }

    private fun scheduleBringBackAfterDecline() {
        pendingPostDeclineRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable {
            pendingPostDeclineRunnable = null
            if (!store.isStrictCurrentlyEnforced() || keyguardManager.isKeyguardLocked) return@Runnable
            val activePkg = getActiveForegroundPackage()
            if (activePkg != null && activePkg in WHATSAPP_PACKAGES) {
                bringVajraToFront(withBack = false, toastText = "Blocked during Strict Mode")
            }
        }
        pendingPostDeclineRunnable = runnable
        mainHandler.postDelayed(runnable, POST_DECLINE_RETURN_DELAY_MS)
    }

    private fun tryDeclineWhatsAppCall(eventCls: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastCallDeclineTimeMs < CALL_DECLINE_COOLDOWN_MS) return false

        val root = rootInActiveWindow ?: return false
        val collectedNodes = mutableListOf<AccessibilityNodeInfo>()
        return try {
            val rootPkg = root.packageName?.toString() ?: return false
            if (rootPkg !in WHATSAPP_PACKAGES) return false

            var hasIncomingCue = isWhatsAppCallActivity(eventCls)
            var declineNode: AccessibilityNodeInfo? = null

            collectNodesBounded(root, maxDepth = 8, maxNodes = 80, out = collectedNodes)
            for (node in collectedNodes) {
                if (!node.isVisibleToUser) continue
                val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
                val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                val resId = node.viewIdResourceName?.lowercase().orEmpty()

                if (!hasIncomingCue && (
                        text in WHATSAPP_INCOMING_CUES ||
                            desc in WHATSAPP_INCOMING_CUES ||
                            desc.contains("answer") ||
                            desc.contains("accept") ||
                            resId.contains("accept_call") ||
                            resId.contains("answer_call")
                        )
                ) {
                    hasIncomingCue = true
                }

                if (declineNode == null && (
                        text in WHATSAPP_DECLINE_LABELS ||
                            desc in WHATSAPP_DECLINE_LABELS ||
                            resId.contains("reject_call") ||
                            resId.contains("decline_call") ||
                            resId.contains("call_decline") ||
                            resId.contains("end_call")
                        )
                ) {
                    declineNode = node
                }
            }

            if (hasIncomingCue && declineNode != null) {
                val ok = clickNodeOrClickableParent(declineNode, root)
                if (ok) {
                    lastCallDeclineTimeMs = now
                    showToast("Strict Mode: WhatsApp call declined")
                }
                ok
            } else {
                false
            }
        } finally {
            for (node in collectedNodes) {
                if (node !== root) safeRecycle(node)
            }
            safeRecycle(root)
        }
    }

    private fun isWhatsAppCallActivity(eventCls: String): Boolean {
        if (eventCls.isEmpty()) return false
        val lower = eventCls.lowercase()
        if (lower.contains("calllog") || lower.contains("callstab") || lower.contains("callhistory")) {
            return false
        }
        return lower.contains("voip") || lower.contains("callactivity") || lower.contains("callscreen")
    }

    private fun clickNodeOrClickableParent(
        node: AccessibilityNodeInfo,
        root: AccessibilityNodeInfo
    ): Boolean {
        if (node.isClickable) {
            return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        val parent = node.parent ?: return false
        return try {
            if (parent !== root && parent.isClickable) {
                parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            } else {
                false
            }
        } finally {
            if (parent !== root) safeRecycle(parent)
        }
    }

    private fun collectNodesBounded(
        root: AccessibilityNodeInfo,
        maxDepth: Int,
        maxNodes: Int,
        out: MutableList<AccessibilityNodeInfo>
    ) {
        val queue = mutableListOf<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var idx = 0

        while (idx < queue.size && out.size < maxNodes) {
            val (current, depth) = queue[idx++]
            if (depth >= maxDepth) continue

            val count = current.childCount
            for (i in 0 until count) {
                if (out.size >= maxNodes) break
                val child = current.getChild(i) ?: continue
                out.add(child)
                queue.add(child to (depth + 1))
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
                rootPkg == SYSTEM_UI_PACKAGE && hasAnyVisibleViewId(root, QUICK_SETTINGS_VIEW_IDS)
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
            rootPkg == eventPkg && hasAnyVisibleViewId(root, targetIds)
        } finally {
            safeRecycle(root)
        }
    }

    private fun checkVisibleSplitOrPipWindows() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastWindowCheckMs < WINDOW_CHECK_COOLDOWN_MS) return
        lastWindowCheckMs = now

        val interactiveWindows = windows ?: return
        val bounds = Rect()
        for (window in interactiveWindows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            window.getBoundsInScreen(bounds)
            if (bounds.width() < MIN_APP_WINDOW_SIZE_PX || bounds.height() < MIN_APP_WINDOW_SIZE_PX) {
                continue
            }

            val root = window.root ?: continue
            val winPkg = try {
                root.packageName?.toString().orEmpty()
            } finally {
                safeRecycle(root)
            }

            if (winPkg.isEmpty() ||
                winPkg == packageName ||
                winPkg == SYSTEM_UI_PACKAGE ||
                winPkg == ANDROID_SYSTEM_PACKAGE
            ) {
                continue
            }
            if (winPkg in cachedImePackages) continue
            if (isCallPackageAllowedInStrictMode(winPkg)) continue

            // Only interrupt if an unauthorized app window is genuinely visible alongside Vajra.
            bringVajraToFront(
                withBack = false,
                forceFromSplitWindow = true,
                toastText = "Strict Mode: Multi-window blocked"
            )
            return
        }
    }

    private fun isCallPackageAllowedInStrictMode(pkg: String): Boolean {
        if (pkg in EMERGENCY_AND_INCALL_PACKAGES) return true
        return !store.blockIncomingCalls && pkg in DIALER_PACKAGES
    }

    private fun dismissNotificationShade(expectedPkg: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastActionTimeMs < ACTION_COOLDOWN_MS) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Safe on Android 12+: never fires BACK on the active study screen.
            lastActionTimeMs = now
            performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
            showToast("Quick Settings locked in Strict Mode")
            return
        }

        // Android 11 and below: only press BACK if the shade/upslide package is actually active.
        val activePkg = getActiveForegroundPackage()
        if (activePkg == expectedPkg) {
            lastActionTimeMs = now
            performGlobalAction(GLOBAL_ACTION_BACK)
                        showToast("Quick Settings locked in Strict Mode")
            return
        }

        pendingShadeDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable {
            pendingShadeDismissRunnable = null
            if (!store.isStrictCurrentlyEnforced() || keyguardManager.isKeyguardLocked) return@Runnable
            if (getActiveForegroundPackage() == expectedPkg) {
                val innerNow = SystemClock.elapsedRealtime()
                if (innerNow - lastActionTimeMs < ACTION_COOLDOWN_MS) return@Runnable
                lastActionTimeMs = innerNow
                performGlobalAction(GLOBAL_ACTION_BACK)
                showToast("Quick Settings locked in Strict Mode")
            }
        }
        pendingShadeDismissRunnable = runnable
        mainHandler.postDelayed(runnable, FOREGROUND_VERIFY_DELAY_MS)
    }

    private fun pressBackWithToast(message: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastActionTimeMs < ACTION_COOLDOWN_MS) return
        lastActionTimeMs = now

        performGlobalAction(GLOBAL_ACTION_BACK)
        showToast(message)
    }

    private fun bringVajraToFront(
        withBack: Boolean,
        toastText: String?,
        forceFromSplitWindow: Boolean = false
    ) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastActionTimeMs < ACTION_COOLDOWN_MS) return

        val activePkg = getActiveForegroundPackage()
        if (!forceFromSplitWindow && activePkg == packageName) return

        lastActionTimeMs = now

        if (withBack && activePkg != null && activePkg != packageName) {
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

    private fun getActiveForegroundPackage(): String? {
        val root = rootInActiveWindow ?: return null
        return try {
            root.packageName?.toString()
        } finally {
            safeRecycle(root)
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

    private fun hasAnyVisibleViewId(root: AccessibilityNodeInfo, viewIds: List<String>): Boolean {
        for (id in viewIds) {
            val matches = root.findAccessibilityNodeInfosByViewId(id)
            if (!matches.isNullOrEmpty()) {
                var foundVisible = false
                for (node in matches) {
                    if (node.isVisibleToUser) {
                        foundVisible = true
                    }
                    safeRecycle(node)
                }
                if (foundVisible) return true
            }
        }
        return false
    }

    private fun clearPendingRunnables() {
        pendingEnforceRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingEnforceRunnable = null
        pendingShadeDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingShadeDismissRunnable = null
        pendingPostDeclineRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingPostDeclineRunnable = null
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
        private const val CALL_DECLINE_COOLDOWN_MS = 1500L
        private const val FOREGROUND_VERIFY_DELAY_MS = 180L
        private const val POST_DECLINE_RETURN_DELAY_MS = 300L
        private const val IME_CACHE_TTL_MS = 30_000L
        private const val MIN_APP_WINDOW_SIZE_PX = 120

        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
        private const val ANDROID_SYSTEM_PACKAGE = "android"
        private const val VIVO_UPSLIDE_PACKAGE = "com.vivo.upslide"
        private const val YOUTUBE_PACKAGE = "com.google.android.youtube"
        private const val INSTAGRAM_PACKAGE = "com.instagram.android"

        private val UI_ENFORCEMENT_EVENTS = setOf(
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED
        )

        private val WHATSAPP_PACKAGES = setOf(
            "com.whatsapp",
            "com.whatsapp.w4b"
        )

        private val WHATSAPP_DECLINE_LABELS = setOf(
            "decline",
            "reject",
            "dismiss",
            "hang up",
            "end call"
        )

        private val WHATSAPP_INCOMING_CUES = setOf(
            "answer",
            "accept",
            "incoming voice call",
            "incoming video call",
            "whatsapp voice call",
            "whatsapp video call",
            "calling…"
        )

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
