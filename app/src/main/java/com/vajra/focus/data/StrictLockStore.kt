package com.vajra.focus.data

import android.content.Context
import android.content.SharedPreferences

class StrictLockStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var isStrictActive: Boolean
        get() = prefs.getBoolean(KEY_STRICT_ACTIVE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_STRICT_ACTIVE, value).commit()
        }

    var strictEndTimeMs: Long
        get() = prefs.getLong(KEY_STRICT_END_TIME, 0L)
        set(value) {
            prefs.edit().putLong(KEY_STRICT_END_TIME, value).commit()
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
        val endTime = strictEndTimeMs
        if (endTime > 0L && System.currentTimeMillis() >= endTime) {
            clearStrictMode()
            return false
        }
        return true
    }

    fun activateStrictMode(durationMs: Long) {
        val endTime = if (durationMs > 0L) System.currentTimeMillis() + durationMs else 0L
        prefs.edit()
            .putBoolean(KEY_STRICT_ACTIVE, true)
            .putLong(KEY_STRICT_END_TIME, endTime)
            .putBoolean(KEY_NORMAL_FOCUS_ACTIVE, false)
            .commit()
    }

    fun clearStrictMode() {
        prefs.edit()
            .putBoolean(KEY_STRICT_ACTIVE, false)
            .putLong(KEY_STRICT_END_TIME, 0L)
            .commit()
    }

    fun getRemainingMillis(): Long {
        val endTime = strictEndTimeMs
        if (!isStrictActive || endTime <= 0L) return 0L
        return (endTime - System.currentTimeMillis()).coerceAtLeast(0L)
    }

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
            else ->
                "@" + afterHost.substringBefore("/").lowercase()
        }
    }

    private fun normalizeDomain(rawInput: String): String? {
        var value = rawInput.trim()
        if (value.isEmpty() || value.contains(" ")) return null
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
        private const val PREFS_NAME = "vajra_strict_lock_prefs"
        private const val KEY_STRICT_ACTIVE = "strict_active"
        private const val KEY_STRICT_END_TIME = "strict_end_time_ms"
        private const val KEY_NORMAL_FOCUS_ACTIVE = "normal_focus_active"
        private const val KEY_BLOCK_NOTIFICATIONS = "block_notifications"
        private const val KEY_BLOCK_CALLS = "block_incoming_calls"
        private const val KEY_ALLOW_STUDY_SHORTS = "allow_study_channel_shorts"
        private const val KEY_BLOCKED_PACKAGES = "blocked_packages"
        private const val KEY_ALLOWED_CHANNELS = "allowed_channels"
        private const val KEY_ALLOWED_VIDEO_URLS = "allowed_video_urls"
        private const val KEY_ALLOWED_WEBSITES = "allowed_websites"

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
