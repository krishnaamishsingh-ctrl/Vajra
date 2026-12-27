package com.vajra.focus.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.vajra.focus.data.StrictLockStore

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
        if (store.isStrictCurrentlyEnforced() && store.blockNotifications) {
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
        if (!store.blockNotifications) return

        val isStrict = store.isStrictCurrentlyEnforced()
        val isNormal = !isStrict && store.isNormalFocusActive
        if (!isStrict && !isNormal) return

        if (shouldKeepNotification(sbn)) return

        val shouldCancel = isStrict || sbn.packageName in store.getBlockedPackages()
        if (shouldCancel) {
            try {
                cancelNotification(sbn.key)
            } catch (_: SecurityException) {
                // Notification access may have been revoked mid-event.
            } catch (_: RuntimeException) {
                // System binder call failed transiently.
            }
        }
    }

    fun clearActiveDistractingNotifications() {
        if (!isConnected || !store.blockNotifications) return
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
            if (shouldKeepNotification(sbn)) continue
            val shouldCancel = isStrict || sbn.packageName in store.getBlockedPackages()
            if (shouldCancel) {
                try {
                    cancelNotification(sbn.key)
                } catch (_: RuntimeException) {
                    // Ignore transient cancel failure.
                }
            }
        }
    }

    private fun shouldKeepNotification(sbn: StatusBarNotification): Boolean {
        val pkg = sbn.packageName
        if (pkg == packageName) return true
        if (pkg in ALWAYS_ALLOWED_PACKAGES) return true

        val category = sbn.notification?.category
        if (category == Notification.CATEGORY_ALARM) return true
        if (!store.blockIncomingCalls && category == Notification.CATEGORY_CALL) return true

        if (pkg in SYSTEM_PACKAGES && sbn.isOngoing) return true
        return false
    }

    companion object {
        @Volatile
        var isConnected: Boolean = false
            private set

        @Volatile
        private var instance: VajraNotificationListener? = null

        private val SYSTEM_PACKAGES = setOf(
            "android",
            "com.android.systemui"
        )

        private val ALWAYS_ALLOWED_PACKAGES = setOf(
            "com.android.server.telecom",
            "com.android.phone",
            "com.android.emergency"
        )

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
