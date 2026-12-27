package com.vajra.focus.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.vajra.focus.data.FocusPreferences
import com.vajra.focus.data.StrictLockStore

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val receivedAction = intent?.action ?: return
        if (receivedAction !in SUPPORTED_ACTIONS) return

        val store = StrictLockStore(context)
        val prefs = FocusPreferences(context)

        if (store.isStrictCurrentlyEnforced()) {
            val serviceIntent = Intent(context, FocusTimerService::class.java).apply {
                action = FocusTimerService.ACTION_START
            }
            try {
                ContextCompat.startForegroundService(context, serviceIntent)
            } catch (_: RuntimeException) {
                // Background start restricted by Android/OEM; AccessibilityService still enforces lock.
            }
        } else {
            if (store.isNormalFocusActive) {
                store.isNormalFocusActive = false
            }
            if (prefs.isRunning) {
                prefs.stopSession()
            }
        }
    }

    companion object {
        private val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON"
        )
    }
}
