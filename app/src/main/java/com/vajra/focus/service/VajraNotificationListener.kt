package com.vajra.focus.service

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.vajra.focus.data.LeaderboardStore
import com.vajra.focus.data.ProfileStore
import com.vajra.focus.data.StrictLockStore
import java.util.concurrent.ConcurrentHashMap

class VajraNotificationListener : NotificationListenerService() {

    private lateinit var store: StrictLockStore

    override fun onCreate() {
        super.onCreate()
        store = StrictLockStore(this)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        isConnected = true
        LeaderboardStore(this).ensureDayRollover()
        if (store.isStrictCurrentlyEnforced()) {
            clearActiveDistractingNotifications()
        }
    }

    override fun onListenerDisconnected() {
        isConnected = false
        if (instance === this) instance = null
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        isConnected = false
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return

        val isStrict = store.isStrictCurrentlyEnforced()
        val isNormal = !isStrict && store.isNormalFocusActive
        if (!isStrict && !isNormal) return

        if (isStrict) {
            LeaderboardStore(this).ensureDayRollover()
            if (sbn.packageName in WHATSAPP_PACKAGES) {
                if (store.blockIncomingCalls && isIncomingWhatsAppCall(sbn)) {
                    handleIncomingWhatsAppCall(sbn)
                    return
                }
                cacheMessageReplyAction(sbn)
                if (isReplyableWhatsAppMessage(sbn)) {
                    handleIncomingWhatsAppMessage(sbn)
                }
            }
        }

        if (!store.blockNotifications) return
        if (shouldKeepNotification(sbn)) return

        if (isStrict || sbn.packageName in store.getBlockedPackages()) {
            cancelSafely(sbn.key)
        }
    }

    fun clearActiveDistractingNotifications() {
        if (!isConnected) return
        val isStrict = store.isStrictCurrentlyEnforced()
        val isNormal = !isStrict && store.isNormalFocusActive
        if (!isStrict && !isNormal) return

        val currentNotifications = try {
            activeNotifications ?: return
        } catch (_: SecurityException) {
            return
        } catch (_: RuntimeException) {
            return
        }

        for (sbn in currentNotifications) {
            if (isStrict && sbn.packageName in WHATSAPP_PACKAGES) {
                cacheMessageReplyAction(sbn)
                if (store.blockIncomingCalls && isIncomingWhatsAppCall(sbn)) {
                    handleIncomingWhatsAppCall(sbn)
                    continue
                }
            }
            if (!store.blockNotifications) continue
            if (shouldKeepNotification(sbn)) continue
            if (isStrict || sbn.packageName in store.getBlockedPackages()) {
                cancelSafely(sbn.key)
            }
        }
    }

    private fun handleIncomingWhatsAppCall(sbn: StatusBarNotification) {
        val notification = sbn.notification ?: return
        val actions = notification.actions ?: emptyArray()
        val callerKey = extractSenderKey(sbn.packageName, notification)

        val now = System.currentTimeMillis()
        val lastDecline = lastDeclineTimes[callerKey] ?: 0L
        if (lastDecline == 0L || now < lastDecline || now - lastDecline >= DECLINE_COOLDOWN_MS) {
            val declineAction = findActionMatching(actions, DECLINE_KEYWORDS)
            if (declineAction != null) {
                try {
                    declineAction.actionIntent?.send()
                    lastDeclineTimes[callerKey] = now
                } catch (_: PendingIntent.CanceledException) {
                    // Call already ended or action expired.
                } catch (_: RuntimeException) {
                    // Ignore transient binder failure.
                }
            }
        }

        if (!callerKey.endsWith("|unknown")) {
            val replyAction = findReplyAction(actions) ?: getCachedReplyAction(callerKey, now)
            if (replyAction != null) {
                sendAutoReplyIfCooldownPassed(callerKey, replyAction, now)
            }
        }

        cancelSafely(sbn.key)
    }

    private fun handleIncomingWhatsAppMessage(sbn: StatusBarNotification) {
        val notification = sbn.notification ?: return
        val actions = notification.actions ?: return
        val senderKey = extractSenderKey(sbn.packageName, notification)
        if (senderKey.endsWith("|unknown")) return

        val replyAction = findReplyAction(actions) ?: return
        sendAutoReplyIfCooldownPassed(senderKey, replyAction, System.currentTimeMillis())
    }

    private fun sendAutoReplyIfCooldownPassed(
        callerKey: String,
        action: Notification.Action,
        now: Long
    ) {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val prefKey = LAST_REPLY_PREFIX + callerKey
        val lastSent = prefs.getLong(prefKey, 0L)
        if (lastSent > 0L && now >= lastSent && now - lastSent < REPLY_COOLDOWN_MS) {
            return
        }

        val remoteInputs = action.remoteInputs
        val pendingIntent = action.actionIntent
        if (remoteInputs.isNullOrEmpty() || pendingIntent == null) return

        val message = getAutoReplyMessage(this)
        val results = Bundle()
        var hasFreeForm = false
        for (input in remoteInputs) {
            if (input.allowFreeFormInput) {
                results.putCharSequence(input.resultKey, message)
                hasFreeForm = true
            }
        }
        if (!hasFreeForm) return

        val fillInIntent = Intent()
        RemoteInput.addResultsToIntent(remoteInputs, fillInIntent, results)

        try {
            pendingIntent.send(this, 0, fillInIntent)
            pruneOldCooldowns(prefs, now)
            prefs.edit().putLong(prefKey, now).apply()
        } catch (_: PendingIntent.CanceledException) {
            cachedReplyActions.remove(callerKey)
        } catch (_: SecurityException) {
            cachedReplyActions.remove(callerKey)
        } catch (_: RuntimeException) {
            // Keep cache for retry if binder call failed transiently.
        }
    }

    private fun cacheMessageReplyAction(sbn: StatusBarNotification) {
        if (!isReplyableWhatsAppMessage(sbn)) return
        val notification = sbn.notification ?: return
        val actions = notification.actions ?: return
        val replyAction = findReplyAction(actions) ?: return
        val senderKey = extractSenderKey(sbn.packageName, notification)
        if (senderKey.endsWith("|unknown")) return

        val now = System.currentTimeMillis()
        cachedReplyActions[senderKey] = CachedReply(replyAction, now)
        if (cachedReplyActions.size > MAX_CACHED_REPLIES) {
            val iterator = cachedReplyActions.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (now - entry.value.savedAtMs > REPLY_CACHE_TTL_MS) {
                    iterator.remove()
                }
            }
        }
    }

    private fun isReplyableWhatsAppMessage(sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification ?: return false
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return false
        if (notification.category == Notification.CATEGORY_CALL || notification.category == CATEGORY_MISSED_CALL) {
            return false
        }
        val extras = notification.extras ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
        ) {
            return false
        }
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val convTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
        if (convTitle.isNotEmpty() && !convTitle.equals(title, ignoreCase = true)) {
            return false
        }
        val actions = notification.actions ?: return false
        if (findReplyAction(actions) == null) return false
        val combined = listOfNotNull(title, extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
            .joinToString(" ").lowercase()
        if (combined.contains("missed call") ||
            combined.contains("missed voice") ||
            combined.contains("missed video") ||
            combined.contains("outgoing call")
        ) return false
        return true
    }

    private fun getCachedReplyAction(callerKey: String, now: Long): Notification.Action? {
        val cached = cachedReplyActions[callerKey] ?: return null
        if (now < cached.savedAtMs || now - cached.savedAtMs > REPLY_CACHE_TTL_MS) {
            cachedReplyActions.remove(callerKey)
            return null
        }
        return cached.action
    }

    private fun isIncomingWhatsAppCall(sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification ?: return false
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return false
        if (notification.category == CATEGORY_MISSED_CALL) return false

        val extras = notification.extras ?: return false
        val combinedText = listOfNotNull(
            extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        ).joinToString(" ").lowercase()

        if (combinedText.contains("missed") || combinedText.contains("outgoing")) return false

        val actions = notification.actions ?: emptyArray()
        val hasAnswer = findActionMatching(actions, ANSWER_KEYWORDS) != null
        val hasDecline = findActionMatching(actions, DECLINE_KEYWORDS) != null
        if (hasAnswer && hasDecline) return true

        val isIncomingText = combinedText.contains("incoming") || combinedText.contains("इनकमिंग")
        return notification.category == Notification.CATEGORY_CALL &&
            (isIncomingText || (notification.fullScreenIntent != null && hasDecline))
    }

    private fun extractSenderKey(pkg: String, notification: Notification): String {
        val extras = notification.extras ?: return "$pkg|unknown"
        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            ?: ""
        val cleaned = rawTitle.trim().lowercase()
            .replace(MESSAGE_COUNT_SUFFIX, "")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
        if (cleaned.isEmpty() || cleaned in GENERIC_TITLES) return "$pkg|unknown"
        return "$pkg|$cleaned"
    }

    private fun findActionMatching(actions: Array<Notification.Action>, keywords: List<String>): Notification.Action? {
        return actions.firstOrNull { action ->
            val label = action.title?.toString()?.trim()?.lowercase().orEmpty()
            label.isNotEmpty() && keywords.any { label.contains(it) }
        }
    }

    private fun findReplyAction(actions: Array<Notification.Action>): Notification.Action? {
        return actions.firstOrNull { action ->
            val inputs = action.remoteInputs
            !inputs.isNullOrEmpty() && inputs.any { it.allowFreeFormInput }
        }
    }

    private fun shouldKeepNotification(sbn: StatusBarNotification): Boolean {
        val pkg = sbn.packageName
        if (pkg == packageName || pkg in ALWAYS_ALLOWED_PACKAGES) return true
        val category = sbn.notification?.category
        if (category == Notification.CATEGORY_ALARM) return true
        if (!store.blockIncomingCalls && category == Notification.CATEGORY_CALL) return true
        return pkg in SYSTEM_PACKAGES && sbn.isOngoing
    }

    private fun cancelSafely(key: String) {
        try {
            cancelNotification(key)
        } catch (_: SecurityException) {
            // Notification access may have been revoked mid-event.
        } catch (_: RuntimeException) {
            // System binder call failed transiently.
        }
    }

    private fun pruneOldCooldowns(prefs: SharedPreferences, now: Long) {
        val all = prefs.all
        var editor: SharedPreferences.Editor? = null
        for ((k, v) in all) {
            if (!k.startsWith(LAST_REPLY_PREFIX)) continue
            val saved = v as? Long ?: continue
            if (now < saved || now - saved > COOLDOWN_PRUNE_AGE_MS) {
                if (editor == null) editor = prefs.edit()
                editor?.remove(k)
            }
        }
        editor?.apply()
    }

    private data class CachedReply(val action: Notification.Action, val savedAtMs: Long)

    companion object {
        @Volatile var isConnected: Boolean = false
            private set
        @Volatile private var instance: VajraNotificationListener? = null

        private const val PREFS_NAME = "vajra_auto_reply_prefs"
        private const val PREF_KEY_AUTO_REPLY = "whatsapp_auto_reply_message"
        private const val LAST_REPLY_PREFIX = "last_reply_"
        private const val CATEGORY_MISSED_CALL = "missed_call"
        private const val DEFAULT_AUTO_REPLY = ProfileStore.DEFAULT_WA_REPLY

        private const val REPLY_COOLDOWN_MS = 5 * 60 * 1000L
        private const val DECLINE_COOLDOWN_MS = 1500L
        private const val REPLY_CACHE_TTL_MS = 24 * 60 * 60 * 1000L
        private const val COOLDOWN_PRUNE_AGE_MS = 60 * 60 * 1000L
        private const val MAX_CACHED_REPLIES = 50

        private val MESSAGE_COUNT_SUFFIX = Regex("\\s*\\(\\d+\\s+messages?\\)\\s*$")
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val cachedReplyActions = ConcurrentHashMap<String, CachedReply>()
        private val lastDeclineTimes = ConcurrentHashMap<String, Long>()

        private val WHATSAPP_PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")
        private val DECLINE_KEYWORDS = listOf("decline", "reject", "hang up", "end call", "अस्वीकार")
        private val ANSWER_KEYWORDS = listOf("answer", "accept", "pick up", "जवाब", "उठाएं")
        private val GENERIC_TITLES = setOf("whatsapp", "whatsapp business", "new message", "messages")
        private val SYSTEM_PACKAGES = setOf("android", "com.android.systemui")
        private val ALWAYS_ALLOWED_PACKAGES = setOf(
            "com.android.server.telecom",
            "com.android.phone",
            "com.android.emergency"
        )

        fun getAutoReplyMessage(context: Context): String {
            val profileStore = ProfileStore(context)
            val profileMsg = profileStore.whatsappAutoReply.trim()
            if (profileStore.isSetupComplete && profileMsg.isNotEmpty()) {
                return profileMsg
            }
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val legacySaved = prefs.getString(PREF_KEY_AUTO_REPLY, null)?.trim()
            return when {
                !legacySaved.isNullOrEmpty() -> legacySaved
                profileMsg.isNotEmpty() -> profileMsg
                else -> DEFAULT_AUTO_REPLY
            }
        }

        fun setAutoReplyMessage(context: Context, message: String) {
            val cleaned = message.trim().ifEmpty { DEFAULT_AUTO_REPLY }
                        val profileStore = ProfileStore(context)
            profileStore.updateEditableDetails(
                targetMinutes = profileStore.dailyTargetMinutes,
                youtubeMinutes = profileStore.estYoutubeMinutes,
                instagramMinutes = profileStore.estInstagramMinutes,
                autoReply = cleaned,
                hinglish = profileStore.isHinglish,
                autoBreak = profileStore.autoBreakEnabled
            )
            
            
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(PREF_KEY_AUTO_REPLY, cleaned)
                .apply()
        }

        fun clearActiveNow() {
            instance?.clearActiveDistractingNotifications()
        }

        fun isPermissionGranted(context: Context): Boolean {
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            val target = ComponentName(context, VajraNotificationListener::class.java)
            return flat.split(":").any { entry ->
                ComponentName.unflattenFromString(entry) == target
            }
        }
    }
}
