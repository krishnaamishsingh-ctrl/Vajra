package com.vajra.focus.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import java.util.Locale
import java.util.UUID

class ProfileStore(context: Context) {

    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val deviceId: String
        get() {
            val saved = prefs.getString(KEY_DEVICE_ID, null)?.trim()
            if (!saved.isNullOrEmpty()) return saved
            val generated = createPersistentDeviceId()
            prefs.edit().putString(KEY_DEVICE_ID, generated).commit()
            return generated
        }

    var isSetupComplete: Boolean
        get() = prefs.getBoolean(KEY_SETUP_COMPLETE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_SETUP_COMPLETE, value).commit()
        }

    var isNameLocked: Boolean
        get() = prefs.getBoolean(KEY_NAME_LOCKED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_NAME_LOCKED, value).commit()
        }

    var displayName: String
        get() = prefs.getString(KEY_DISPLAY_NAME, "").orEmpty()
        set(value) {
            if (!isNameLocked) {
                val clean = sanitizeName(value)
                prefs.edit().putString(KEY_DISPLAY_NAME, clean).commit()
            }
        }

    var dailyTargetMinutes: Int
        get() = prefs.getInt(KEY_DAILY_TARGET_MIN, DEFAULT_DAILY_TARGET_MIN).coerceIn(15, 960)
        set(value) {
            prefs.edit().putInt(KEY_DAILY_TARGET_MIN, value.coerceIn(15, 960)).apply()
        }

    var estYoutubeMinutes: Int
        get() = prefs.getInt(KEY_EST_YOUTUBE_MIN, DEFAULT_YOUTUBE_MIN).coerceIn(0, 960)
        set(value) {
            prefs.edit().putInt(KEY_EST_YOUTUBE_MIN, value.coerceIn(0, 960)).apply()
        }

    var estInstagramMinutes: Int
        get() = prefs.getInt(KEY_EST_INSTAGRAM_MIN, DEFAULT_INSTAGRAM_MIN).coerceIn(0, 960)
        set(value) {
            prefs.edit().putInt(KEY_EST_INSTAGRAM_MIN, value.coerceIn(0, 960)).apply()
        }

    var whatsappAutoReply: String
        get() {
            val saved = prefs.getString(KEY_WA_AUTO_REPLY, null)?.trim()
            return if (!saved.isNullOrEmpty()) saved else DEFAULT_WA_REPLY
        }
        set(value) {
            val clean = value.trim().take(MAX_REPLY_LEN).ifBlank { DEFAULT_WA_REPLY }
            prefs.edit().putString(KEY_WA_AUTO_REPLY, clean).apply()
        }

    var isHinglish: Boolean
        get() = prefs.getBoolean(KEY_IS_HINGLISH, true)
        set(value) {
            prefs.edit().putBoolean(KEY_IS_HINGLISH, value).apply()
        }

    var autoBreakEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_BREAK_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_BREAK_ENABLED, value).apply()
        }

    var rulebookAccepted: Boolean
        get() = prefs.getBoolean(KEY_RULEBOOK_ACCEPTED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_RULEBOOK_ACCEPTED, value).commit()
        }

    fun completeInitialSetup(
        name: String,
        targetMinutes: Int,
        youtubeMinutes: Int,
        instagramMinutes: Int,
        autoReply: String,
        hinglish: Boolean
    ): Boolean {
        val finalName = if (isNameLocked && displayName.isNotBlank()) {
            displayName
        } else {
            sanitizeName(name)
        }
        if (finalName.length < MIN_NAME_LEN) return false

        val cleanReply = autoReply.trim().take(MAX_REPLY_LEN).ifBlank { DEFAULT_WA_REPLY }
        val persistentId = deviceId

        return prefs.edit()
            .putString(KEY_DEVICE_ID, persistentId)
            .putString(KEY_DISPLAY_NAME, finalName)
            .putBoolean(KEY_NAME_LOCKED, true)
            .putInt(KEY_DAILY_TARGET_MIN, targetMinutes.coerceIn(15, 960))
            .putInt(KEY_EST_YOUTUBE_MIN, youtubeMinutes.coerceIn(0, 960))
            .putInt(KEY_EST_INSTAGRAM_MIN, instagramMinutes.coerceIn(0, 960))
            .putString(KEY_WA_AUTO_REPLY, cleanReply)
            .putBoolean(KEY_IS_HINGLISH, hinglish)
            .putBoolean(KEY_RULEBOOK_ACCEPTED, true)
            .putBoolean(KEY_SETUP_COMPLETE, true)
            .commit()
    }

    fun updateEditableDetails(
        targetMinutes: Int,
        youtubeMinutes: Int,
        instagramMinutes: Int,
        autoReply: String,
        hinglish: Boolean,
        autoBreak: Boolean
    ) {
        val cleanReply = autoReply.trim().take(MAX_REPLY_LEN).ifBlank { DEFAULT_WA_REPLY }
        prefs.edit()
            .putInt(KEY_DAILY_TARGET_MIN, targetMinutes.coerceIn(15, 960))
            .putInt(KEY_EST_YOUTUBE_MIN, youtubeMinutes.coerceIn(0, 960))
            .putInt(KEY_EST_INSTAGRAM_MIN, instagramMinutes.coerceIn(0, 960))
            .putString(KEY_WA_AUTO_REPLY, cleanReply)
            .putBoolean(KEY_IS_HINGLISH, hinglish)
            .putBoolean(KEY_AUTO_BREAK_ENABLED, autoBreak)
            .commit()
    }

    @SuppressLint("HardwareIds")
    private fun createPersistentDeviceId(): String {
        val androidId = try {
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
                ?.trim()
                .orEmpty()
        } catch (_: Exception) {
            ""
        }
        val raw = if (androidId.isNotEmpty() && !androidId.equals("9774d56d682e549c", ignoreCase = true)) {
            androidId
        } else {
            UUID.randomUUID().toString().replace("-", "")
        }
        return "VJ-${raw.take(12).uppercase(Locale.US)}"
    }

    companion object {
        const val MIN_NAME_LEN = 2
        const val MAX_NAME_LEN = 24
        const val MAX_REPLY_LEN = 200
        const val DEFAULT_WA_REPLY = "Abhi Strict Mode ON hai, timer ke baad call/message karunga."

        private const val DEFAULT_DAILY_TARGET_MIN = 120
        private const val DEFAULT_YOUTUBE_MIN = 60
        private const val DEFAULT_INSTAGRAM_MIN = 30

        private const val PREFS_NAME = "vajra_profile_store"
        private const val KEY_DEVICE_ID = "profile_device_id"
        private const val KEY_SETUP_COMPLETE = "profile_setup_complete"
        private const val KEY_NAME_LOCKED = "profile_name_locked"
        private const val KEY_DISPLAY_NAME = "profile_display_name"
        private const val KEY_DAILY_TARGET_MIN = "profile_daily_target_min"
        private const val KEY_EST_YOUTUBE_MIN = "profile_est_youtube_min"
        private const val KEY_EST_INSTAGRAM_MIN = "profile_est_instagram_min"
        private const val KEY_WA_AUTO_REPLY = "profile_wa_auto_reply"
        private const val KEY_IS_HINGLISH = "profile_is_hinglish"
        private const val KEY_AUTO_BREAK_ENABLED = "profile_auto_break_enabled"
        private const val KEY_RULEBOOK_ACCEPTED = "profile_rulebook_accepted"

        fun sanitizeName(raw: String): String {
            val collapsed = raw.trim()
                .replace(Regex("[\\r\\n\\t]+"), " ")
                .replace(Regex("\\s+"), " ")
            return if (collapsed.length > MAX_NAME_LEN) {
                collapsed.substring(0, MAX_NAME_LEN).trim()
            } else {
                collapsed
            }
        }
    }
}
