package com.vajra.focus.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

class StrictLockStore(context: Context) {

    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var isStrictActive: Boolean
        get() = prefs.getBoolean(KEY_STRICT_ACTIVE, false)
        set(value) {
            if (!value) {
                clearStrictMode()
            } else {
                prefs.edit().putBoolean(KEY_STRICT_ACTIVE, true).commit()
            }
        }

    var strictEndTimeMs: Long
        get() = prefs.getLong(KEY_STRICT_END_TIME, 0L)
        set(value) {
            prefs.edit()
                .putLong(KEY_STRICT_END_TIME, value)
                .putLong(KEY_STRICT_END_ELAPSED, 0L)
                .putInt(KEY_STRICT_BOOT_COUNT, -1)
                .commit()
        }

    var isNormalFocusActive: Boolean
        get() = prefs.getBoolean(KEY_NORMAL_FOCUS_ACTIVE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_NORMAL_FOCUS_ACTIVE, value).commit()
        }

    var blockNotifications: Boolean
        get() = prefs.getBoolean(KEY_BLOCK_NOTIFICATIONS, true)
        set(value) = prefs.edit().putBoolean(KEY_BLOCK_NOTIFICATIONS, value).apply()

    var blockIncomingCalls: Boolean
        get() = prefs.getBoolean(KEY_BLOCK_CALLS, false)
        set(value) = prefs.edit().putBoolean(KEY_BLOCK_CALLS, value).apply()

    var allowStudyChannelShorts: Boolean
        get() = prefs.getBoolean(KEY_ALLOW_STUDY_SHORTS, false)
        set(value) = prefs.edit().putBoolean(KEY_ALLOW_STUDY_SHORTS, value).apply()

    fun isStrictCurrentlyEnforced(): Boolean {
        if (!isStrictActive) return false

        val endWall = strictEndTimeMs
        val endElapsed = prefs.getLong(KEY_STRICT_END_ELAPSED, 0L)
        if (endWall <= 0L && endElapsed <= 0L) return true

        val savedBoot = prefs.getInt(KEY_STRICT_BOOT_COUNT, -1)
        val currentBoot = getCurrentBootCount()
        if (endElapsed > 0L && savedBoot >= 0 && currentBoot == savedBoot) {
            if (SystemClock.elapsedRealtime() >= endElapsed) {
                clearStrictMode()
                return false
            }
            return true
        }

        if (endWall > 0L && System.currentTimeMillis() >= endWall) {
            clearStrictMode()
            return false
        }
        return true
    }

    fun activateStrictMode(durationMs: Long) {
        val endWall = if (durationMs > 0L) System.currentTimeMillis() + durationMs else 0L
        val endElapsed = if (durationMs > 0L) SystemClock.elapsedRealtime() + durationMs else 0L
        val bootCount = if (durationMs > 0L) getCurrentBootCount() else -1
        prefs.edit()
            .putBoolean(KEY_STRICT_ACTIVE, true)
            .putLong(KEY_STRICT_END_TIME, endWall)
            .putLong(KEY_STRICT_END_ELAPSED, endElapsed)
            .putInt(KEY_STRICT_BOOT_COUNT, bootCount)
            .putBoolean(KEY_NORMAL_FOCUS_ACTIVE, false)
            .commit()
    }

    fun clearStrictMode() {
        prefs.edit()
            .putBoolean(KEY_STRICT_ACTIVE, false)
            .putLong(KEY_STRICT_END_TIME, 0L)
            .putLong(KEY_STRICT_END_ELAPSED, 0L)
            .putInt(KEY_STRICT_BOOT_COUNT, -1)
            .commit()
    }

    fun getRemainingMillis(): Long {
        if (!isStrictActive) return 0L
        val endWall = strictEndTimeMs
        val endElapsed = prefs.getLong(KEY_STRICT_END_ELAPSED, 0L)
        if (endWall <= 0L && endElapsed <= 0L) return 0L

        val savedBoot = prefs.getInt(KEY_STRICT_BOOT_COUNT, -1)
        val currentBoot = getCurrentBootCount()
        if (endElapsed > 0L && savedBoot >= 0 && currentBoot == savedBoot) {
            return (endElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        }
        return (endWall - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    // --- Emergency Exit PIN (Default: 998877) ---

    fun hasCustomEmergencyPin(): Boolean {
        return prefs.contains(KEY_EMERGENCY_PIN_HASH) && prefs.contains(KEY_EMERGENCY_PIN_SALT)
    }

    fun getPinLockoutRemainingMs(): Long {
        val untilWall = prefs.getLong(KEY_PIN_LOCKOUT_UNTIL_WALL, 0L)
        val untilElapsed = prefs.getLong(KEY_PIN_LOCKOUT_UNTIL_ELAPSED, 0L)
        if (untilWall <= 0L && untilElapsed <= 0L) return 0L

        val savedBoot = prefs.getInt(KEY_PIN_LOCKOUT_BOOT, -1)
        val currentBoot = getCurrentBootCount()
        val remaining = if (untilElapsed > 0L && savedBoot >= 0 && currentBoot == savedBoot) {
            untilElapsed - SystemClock.elapsedRealtime()
        } else {
            (untilWall - System.currentTimeMillis()).coerceAtMost(PIN_LOCKOUT_DURATION_MS)
        }

        if (remaining <= 0L) {
            resetPinLockoutOnly()
            return 0L
        }
        return remaining
    }

    fun isPinLockedOut(): Boolean = getPinLockoutRemainingMs() > 0L

    fun getRemainingPinAttempts(): Int {
        if (isPinLockedOut()) return 0
        val failed = prefs.getInt(KEY_PIN_FAILED_ATTEMPTS, 0)
        return (MAX_PIN_ATTEMPTS - failed).coerceAtLeast(0)
    }

    fun verifyEmergencyPin(rawPin: String): Boolean {
        if (isPinLockedOut()) return false
        val candidate = rawPin.trim()
        if (candidate.isEmpty()) return false

        if (matchesStoredPin(candidate)) {
            resetPinAttemptsAndLockout()
            return true
        }

        val failed = prefs.getInt(KEY_PIN_FAILED_ATTEMPTS, 0) + 1
        if (failed >= MAX_PIN_ATTEMPTS) {
            prefs.edit()
                .putInt(KEY_PIN_FAILED_ATTEMPTS, 0)
                .putLong(KEY_PIN_LOCKOUT_UNTIL_WALL, System.currentTimeMillis() + PIN_LOCKOUT_DURATION_MS)
                .putLong(KEY_PIN_LOCKOUT_UNTIL_ELAPSED, SystemClock.elapsedRealtime() + PIN_LOCKOUT_DURATION_MS)
                .putInt(KEY_PIN_LOCKOUT_BOOT, getCurrentBootCount())
                .commit()
        } else {
            prefs.edit()
                .putInt(KEY_PIN_FAILED_ATTEMPTS, failed)
                .commit()
        }
        return false
    }

    fun clearStrictModeWithPin(rawPin: String): Boolean {
        if (!verifyEmergencyPin(rawPin)) return false
        clearStrictMode()
        return true
    }

    fun setEmergencyPin(currentPin: String, newPin: String): Boolean {
        if (isStrictCurrentlyEnforced()) return false
        val cleanNew = newPin.trim()
        if (cleanNew.length !in MIN_PIN_LENGTH..MAX_PIN_LENGTH || !cleanNew.all { it.isDigit() }) {
            return false
        }
        if (!verifyEmergencyPin(currentPin)) return false

        val salt = ByteArray(16)
        SecureRandom().nextBytes(salt)
        val hash = hashWithSalt(cleanNew, salt)
        prefs.edit()
            .putString(KEY_EMERGENCY_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_EMERGENCY_PIN_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .commit()
        resetPinAttemptsAndLockout()
        return true
    }

    private fun matchesStoredPin(candidate: String): Boolean {
        val storedHashB64 = prefs.getString(KEY_EMERGENCY_PIN_HASH, null)
        val storedSaltB64 = prefs.getString(KEY_EMERGENCY_PIN_SALT, null)
        return if (!storedHashB64.isNullOrEmpty() && !storedSaltB64.isNullOrEmpty()) {
            val expected = try {
                Base64.decode(storedHashB64, Base64.NO_WRAP)
            } catch (_: IllegalArgumentException) {
                return false
            }
            val salt = try {
                Base64.decode(storedSaltB64, Base64.NO_WRAP)
            } catch (_: IllegalArgumentException) {
                return false
            }
            MessageDigest.isEqual(hashWithSalt(candidate, salt), expected)
        } else {
            MessageDigest.isEqual(
                sha256(candidate.toByteArray(Charsets.UTF_8)),
                sha256(DEFAULT_EMERGENCY_PIN.toByteArray(Charsets.UTF_8))
            )
        }
    }

    private fun resetPinLockoutOnly() {
        prefs.edit()
            .putLong(KEY_PIN_LOCKOUT_UNTIL_WALL, 0L)
            .putLong(KEY_PIN_LOCKOUT_UNTIL_ELAPSED, 0L)
            .putInt(KEY_PIN_LOCKOUT_BOOT, -1)
            .apply()
    }

    private fun resetPinAttemptsAndLockout() {
        prefs.edit()
            .putInt(KEY_PIN_FAILED_ATTEMPTS, 0)
            .putLong(KEY_PIN_LOCKOUT_UNTIL_WALL, 0L)
            .putLong(KEY_PIN_LOCKOUT_UNTIL_ELAPSED, 0L)
            .putInt(KEY_PIN_LOCKOUT_BOOT, -1)
            .commit()
    }

    private fun hashWithSalt(pin: String, salt: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        return digest.digest(pin.toByteArray(Charsets.UTF_8))
    }

    private fun sha256(bytes: ByteArray): ByteArray {
        return MessageDigest.getInstance("SHA-256").digest(bytes)
    }

    private fun getCurrentBootCount(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                Settings.Global.getInt(
                    appContext.contentResolver,
                    Settings.Global.BOOT_COUNT,
                    -1
                )
            } catch (_: Exception) {
                -1
            }
        } else {
            -1
        }
    }

    // --- Blocked Apps ---

    fun getBlockedPackages(): Set<String> {
        val stored = prefs.getStringSet(KEY_BLOCKED_PACKAGES, null)
        return if (stored == null) DEFAULT_BLOCKED_PACKAGES else stored.toSet()
    }

    fun setBlockedPackages(packages: Set<String>) {
        prefs.edit().putStringSet(KEY_BLOCKED_PACKAGES, packages.toSet()).apply()
    }

    fun getStrictBlockedPackages(): Set<String> {
        return getBlockedPackages() + DEFAULT_BROWSER_PACKAGES
    }

    // --- Whitelisted YouTube Channels & Videos ---

    fun getAllowedChannels(): Set<String> {
        return prefs.getStringSet(KEY_ALLOWED_CHANNELS, emptySet())?.toSet() ?: emptySet()
    }

    fun addAllowedChannel(rawInput: String): String? {
        val normalized = normalizeChannelInput(rawInput) ?: return null
        val updated = getAllowedChannels().toMutableSet()
        updated.add(normalized)
        prefs.edit().putStringSet(KEY_ALLOWED_CHANNELS, updated).apply()
        return normalized
    }

    fun removeAllowedChannel(handleOrId: String) {
        val target = handleOrId.trim()
        val updated = getAllowedChannels().toMutableSet()
        updated.removeAll { it.equals(target, ignoreCase = true) }
        prefs.edit().putStringSet(KEY_ALLOWED_CHANNELS, updated).apply()
    }

    fun getAllowedVideoUrls(): Set<String> {
        return prefs.getStringSet(KEY_ALLOWED_VIDEO_URLS, emptySet())?.toSet() ?: emptySet()
    }

    fun addAllowedVideoUrl(url: String) {
        val clean = url.trim()
        if (clean.isEmpty()) return
        val updated = getAllowedVideoUrls().toMutableSet()
        updated.add(clean)
        prefs.edit().putStringSet(KEY_ALLOWED_VIDEO_URLS, updated).apply()
    }

    fun removeAllowedVideoUrl(url: String) {
        val updated = getAllowedVideoUrls().toMutableSet()
        updated.remove(url.trim())
        prefs.edit().putStringSet(KEY_ALLOWED_VIDEO_URLS, updated).apply()
    }

    // --- Whitelisted Study Websites ---

    fun getAllowedWebsites(): Set<String> {
        return prefs.getStringSet(KEY_ALLOWED_WEBSITES, emptySet())?.toSet() ?: emptySet()
    }

    fun addAllowedWebsite(rawInput: String): String? {
        val domain = normalizeDomain(rawInput) ?: return null
        val isBlockedYouTube = BLOCKED_DIRECT_DOMAINS.any {
            domain == it || domain.endsWith(".$it")
        }
        if (isBlockedYouTube) return null
        val updated = getAllowedWebsites().toMutableSet()
        updated.add(domain)
        prefs.edit().putStringSet(KEY_ALLOWED_WEBSITES, updated).apply()
        return domain
    }

    fun removeAllowedWebsite(domainOrUrl: String) {
        val target = normalizeDomain(domainOrUrl) ?: domainOrUrl.trim().lowercase()
        val updated = getAllowedWebsites().toMutableSet()
        updated.removeAll { it.equals(target, ignoreCase = true) }
        prefs.edit().putStringSet(KEY_ALLOWED_WEBSITES, updated).apply()
    }

    fun isWebsiteHostAllowed(rawHost: String): Boolean {
        val host = normalizeDomain(rawHost) ?: return false
        return getAllowedWebsites().any { allowed ->
            host == allowed || host.endsWith(".$allowed")
        }
    }

    private fun normalizeChannelInput(input: String): String? {
        val clean = input.trim()
            .substringBefore("?")
            .substringBefore("#")
            .trimEnd('/')
        if (clean.isEmpty() || clean.contains("youtu.be/", ignoreCase = true)) return null

        val ytIdx = clean.indexOf("youtube.com/", ignoreCase = true)
        val afterHost = if (ytIdx >= 0) {
            clean.substring(ytIdx + "youtube.com/".length)
        } else {
            clean
        }.trimStart('/')

        if (afterHost.isEmpty()) return null

        return when {
            afterHost.startsWith("@") ->
                "@" + afterHost.removePrefix("@").substringBefore("/").lowercase()
            afterHost.startsWith("channel/", ignoreCase = true) ->
                "channel/" + afterHost.substring("channel/".length).substringBefore("/")
            afterHost.startsWith("c/", ignoreCase = true) ->
                "c/" + afterHost.substring("c/".length).substringBefore("/").lowercase()
            afterHost.startsWith("user/", ignoreCase = true) ->
                "user/" + afterHost.substring("user/".length).substringBefore("/").lowercase()
            else ->
                "@" + afterHost.substringBefore("/").lowercase()
        }
    }

    private fun normalizeDomain(rawInput: String): String? {
        var value = rawInput.trim()
        if (value.isEmpty() || value.contains(" ") || value.contains("\\")) return null
        if (value.contains("://")) {
            value = value.substringAfter("://")
        }
        value = value
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore("#")
            .substringAfterLast("@")
            .substringBefore(":")
            .lowercase()
            .removePrefix("www.")
            .trimEnd('.')
        if (
            value.isEmpty() ||
            !value.contains(".") ||
            value.startsWith(".") ||
            value.contains("..")
        ) {
            return null
        }
        return value
    }

    companion object {
        const val STRICT_EXIT_HOLD_MS = 5000L
        private const val DEFAULT_EMERGENCY_PIN = "998877"
        private const val MAX_PIN_ATTEMPTS = 5
        private const val PIN_LOCKOUT_DURATION_MS = 60_000L
        private const val MIN_PIN_LENGTH = 4
        private const val MAX_PIN_LENGTH = 8

        private const val PREFS_NAME = "vajra_strict_lock_prefs"
        private const val KEY_STRICT_ACTIVE = "strict_active"
        private const val KEY_STRICT_END_TIME = "strict_end_time_ms"
        private const val KEY_STRICT_END_ELAPSED = "strict_end_elapsed_ms"
        private const val KEY_STRICT_BOOT_COUNT = "strict_boot_count"
        private const val KEY_NORMAL_FOCUS_ACTIVE = "normal_focus_active"
        private const val KEY_BLOCK_NOTIFICATIONS = "block_notifications"
        private const val KEY_BLOCK_CALLS = "block_incoming_calls"
        private const val KEY_ALLOW_STUDY_SHORTS = "allow_study_channel_shorts"
        private const val KEY_BLOCKED_PACKAGES = "blocked_packages"
        private const val KEY_ALLOWED_CHANNELS = "allowed_channels"
        private const val KEY_ALLOWED_VIDEO_URLS = "allowed_video_urls"
        private const val KEY_ALLOWED_WEBSITES = "allowed_websites"

        private const val KEY_EMERGENCY_PIN_HASH = "emergency_pin_hash"
        private const val KEY_EMERGENCY_PIN_SALT = "emergency_pin_salt"
        private const val KEY_PIN_FAILED_ATTEMPTS = "pin_failed_attempts"
        private const val KEY_PIN_LOCKOUT_UNTIL_WALL = "pin_lockout_until_wall_ms"
        private const val KEY_PIN_LOCKOUT_UNTIL_ELAPSED = "pin_lockout_until_elapsed_ms"
        private const val KEY_PIN_LOCKOUT_BOOT = "pin_lockout_boot_count"

        private val BLOCKED_DIRECT_DOMAINS = setOf(
            "youtube.com",
            "youtu.be",
            "youtube-nocookie.com"
        )

        val DEFAULT_BLOCKED_PACKAGES = setOf(
            "com.google.android.youtube",
            "com.instagram.android",
            "com.facebook.katana",
            "com.snapchat.android",
            "com.reddit.frontpage",
            "com.twitter.android",
            "com.zhiliaoapp.musically"
        )

        val DEFAULT_BROWSER_PACKAGES = setOf(
            "com.android.chrome",
            "com.brave.browser",
            "org.mozilla.firefox",
            "com.microsoft.emmx",
            "com.opera.browser",
            "com.sec.android.app.sbrowser",
            "com.vivo.browser",
            "com.duckduckgo.mobile.android"
        )
    }
}
