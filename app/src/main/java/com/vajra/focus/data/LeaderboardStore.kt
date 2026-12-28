package com.vajra.focus.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class LeaderboardStore(context: Context) {

    data class Entry(
        val deviceId: String,
        val name: String,
        val totalStrictMs: Long,
        val todayStrictMs: Long,
        val streakDays: Int,
        val isCurrentUser: Boolean
    )

    data class DayRecord(
        val dateKey: String,
        val label: String,
        val strictMs: Long
    )

    data class TierInfo(
        val title: String,
        val minHours: Int,
        val nextHours: Int?,
        val colorHex: String
    )

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val profileStore = ProfileStore(context)

    val totalStrictMs: Long
        get() = prefs.getLong(KEY_TOTAL_STRICT_MS, 0L).coerceAtLeast(0L)

    val todayStrictMs: Long
        get() {
            ensureDayRollover()
            return prefs.getLong(KEY_TODAY_STRICT_MS, 0L).coerceAtLeast(0L)
        }

    val totalSessionsCount: Int
        get() = prefs.getInt(KEY_TOTAL_SESSIONS, 0).coerceAtLeast(0)

    val streakDays: Int
        get() {
            ensureDayRollover()
            val savedStreak = prefs.getInt(KEY_STREAK_DAYS, 0).coerceAtLeast(0)
            val lastStudy = prefs.getString(KEY_LAST_STUDY_DATE, null) ?: return 0
            val today = getTodayDateKey()
            val yesterday = getOffsetDateKey(-1)
            return if (lastStudy == today || lastStudy == yesterday) savedStreak else 0
        }

    val activeSessionId: String?
        get() = prefs.getString(KEY_ACTIVE_SESSION_ID, null)?.takeIf { it.isNotBlank() }

    /**
     * Tracks ONLY Strict Mode duration. Stopwatch time must never be passed here.
     * Idempotent per sessionId so repeated ticks never double-count time.
     */
    @Synchronized
    fun syncActiveStrictSession(sessionId: String, elapsedSinceStartMs: Long) {
        if (sessionId.isBlank()) return
        ensureDayRollover()

        val clampedElapsed = elapsedSinceStartMs.coerceAtLeast(0L)
        val currentId = prefs.getString(KEY_ACTIVE_SESSION_ID, null)
        val lastCredited = if (currentId == sessionId) {
            prefs.getLong(KEY_ACTIVE_SESSION_CREDITED_MS, 0L).coerceAtLeast(0L)
        } else {
            0L
        }

        val delta = (clampedElapsed - lastCredited).coerceAtLeast(0L)
        val editor = prefs.edit()
        editor.putString(KEY_ACTIVE_SESSION_ID, sessionId)
        editor.putLong(KEY_ACTIVE_SESSION_CREDITED_MS, clampedElapsed.coerceAtLeast(lastCredited))

        if (delta > 0L) {
            creditStrictDelta(delta, editor)
        }
        editor.apply()
    }

    /**
     * Finishes a Strict Mode session, credits any remaining unrecorded delta,
     * and increments the completed session count once per sessionId.
     */
    @Synchronized
    fun finishStrictSession(sessionId: String, finalElapsedMs: Long, countAsSession: Boolean) {
        if (sessionId.isBlank()) return
        ensureDayRollover()

        val currentId = prefs.getString(KEY_ACTIVE_SESSION_ID, null)
        val lastCompletedId = prefs.getString(KEY_LAST_COMPLETED_SESSION_ID, null)
        val lastCredited = if (currentId == sessionId) {
            prefs.getLong(KEY_ACTIVE_SESSION_CREDITED_MS, 0L).coerceAtLeast(0L)
        } else {
            0L
        }

        val clampedFinal = finalElapsedMs.coerceAtLeast(lastCredited)
        val delta = (clampedFinal - lastCredited).coerceAtLeast(0L)

        val editor = prefs.edit()
        if (delta > 0L && lastCompletedId != sessionId) {
            creditStrictDelta(delta, editor)
        }
        if (countAsSession && lastCompletedId != sessionId && clampedFinal >= MIN_SESSION_MS) {
            val newSessions = prefs.getInt(KEY_TOTAL_SESSIONS, 0) + 1
            editor.putInt(KEY_TOTAL_SESSIONS, newSessions)
            editor.putString(KEY_LAST_COMPLETED_SESSION_ID, sessionId)
        }
        if (currentId == sessionId) {
            editor.remove(KEY_ACTIVE_SESSION_ID)
            editor.remove(KEY_ACTIVE_SESSION_CREDITED_MS)
        }
        editor.apply()
    }

    @Synchronized
    fun clearActiveSessionPointer() {
        prefs.edit()
            .remove(KEY_ACTIVE_SESSION_ID)
            .remove(KEY_ACTIVE_SESSION_CREDITED_MS)
            .apply()
    }

    /**
     * Resets today's counters automatically after 12:00 AM local time.
     * Lifetime totalStrictMs is never reset.
     */
    @Synchronized
    fun ensureDayRollover() {
        val today = getTodayDateKey()
        val storedDate = prefs.getString(KEY_TODAY_DATE, null)
        if (storedDate == today) return

        val editor = prefs.edit()
            .putString(KEY_TODAY_DATE, today)
            .putLong(KEY_TODAY_STRICT_MS, 0L)

        val lastStudy = prefs.getString(KEY_LAST_STUDY_DATE, null)
        val yesterday = getOffsetDateKey(-1)
        if (lastStudy != null && lastStudy != today && lastStudy != yesterday) {
            editor.putInt(KEY_STREAK_DAYS, 0)
        }
        editor.apply()
    }

    fun getLast7Days(): List<DayRecord> {
        ensureDayRollover()
        val map = readDailyHistoryMap()
        val cal = Calendar.getInstance()
        val keyFmt = SimpleDateFormat(DATE_PATTERN, Locale.US)
        val labelFmt = SimpleDateFormat("EEE", Locale.US)
        val result = mutableListOf<DayRecord>()

        cal.add(Calendar.DAY_OF_YEAR, -6)
        repeat(7) {
            val key = keyFmt.format(cal.time)
            val label = labelFmt.format(cal.time)
            result.add(DayRecord(key, label, map[key] ?: 0L))
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return result
    }

    fun getRankedEntries(): List<Entry> {
        ensureDayRollover()
        val currentId = profileStore.deviceId
        val currentName = profileStore.displayName.ifBlank { "Student" }
        val selfEntry = Entry(
            deviceId = currentId,
            name = currentName,
            totalStrictMs = totalStrictMs,
            todayStrictMs = todayStrictMs,
            streakDays = streakDays,
            isCurrentUser = true
        )

        val all = mutableListOf<Entry>()
        all.add(selfEntry)
        all.addAll(readPeerEntries().filter { it.deviceId != currentId })
        return all.sortedWith(
            compareByDescending<Entry> { it.totalStrictMs }
                .thenByDescending { it.todayStrictMs }
                .thenBy { it.name.lowercase(Locale.US) }
        )
    }

    fun getCurrentUserRank(): Int {
        val ranked = getRankedEntries()
        val idx = ranked.indexOfFirst { it.isCurrentUser }
        return if (idx >= 0) idx + 1 else 1
    }

    fun getTier(ms: Long = totalStrictMs): TierInfo {
        val hours = ms / MS_PER_HOUR
        return when {
            hours >= 100L -> TierInfo("Vajra Legend", 100, null, "#22D3EE")
            hours >= 50L -> TierInfo("Diamond", 50, 100, "#6EE7B7")
            hours >= 20L -> TierInfo("Gold", 20, 50, "#F59E0B")
            hours >= 5L -> TierInfo("Silver", 5, 20, "#99B8C2")
            else -> TierInfo("Starter", 0, 5, "#2DD4BF")
        }
    }

    fun getPeerCount(): Int = readPeerEntries().count { it.deviceId != profileStore.deviceId }

    private fun creditStrictDelta(deltaMs: Long, editor: android.content.SharedPreferences.Editor) {
        val safeDelta = deltaMs.coerceIn(0L, MAX_SINGLE_DELTA_MS)
        val newTotal = prefs.getLong(KEY_TOTAL_STRICT_MS, 0L).coerceAtLeast(0L) + safeDelta
        val newToday = prefs.getLong(KEY_TODAY_STRICT_MS, 0L).coerceAtLeast(0L) + safeDelta
        val today = getTodayDateKey()

        editor.putLong(KEY_TOTAL_STRICT_MS, newTotal)
        editor.putLong(KEY_TODAY_STRICT_MS, newToday)
        editor.putString(KEY_TODAY_DATE, today)

        val history = readDailyHistoryMap().toMutableMap()
        history[today] = (history[today] ?: 0L) + safeDelta
        val trimmed = history.entries
            .sortedByDescending { it.key }
            .take(MAX_HISTORY_DAYS)
            .associate { it.key to it.value }
        editor.putString(KEY_DAILY_HISTORY_JSON, encodeHistoryMap(trimmed))

        if (newToday >= MIN_STREAK_DAY_MS) {
            val lastStudy = prefs.getString(KEY_LAST_STUDY_DATE, null)
            if (lastStudy != today) {
                val yesterday = getOffsetDateKey(-1)
                val oldStreak = prefs.getInt(KEY_STREAK_DAYS, 0).coerceAtLeast(0)
                val newStreak = if (lastStudy == yesterday) oldStreak + 1 else 1
                editor.putInt(KEY_STREAK_DAYS, newStreak)
                editor.putString(KEY_LAST_STUDY_DATE, today)
            }
        }
    }

    private fun readDailyHistoryMap(): Map<String, Long> {
        val raw = prefs.getString(KEY_DAILY_HISTORY_JSON, null) ?: return emptyMap()
        val map = mutableMapOf<String, Long>()
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = obj.optLong(key, 0L)
                if (value > 0L) map[key] = value
            }
        } catch (_: Exception) {
            // Return empty map if stored JSON is corrupted.
        }
        return map
    }

    private fun encodeHistoryMap(map: Map<String, Long>): String {
        val obj = JSONObject()
        for ((key, value) in map) {
            obj.put(key, value)
        }
        return obj.toString()
    }

    private fun readPeerEntries(): List<Entry> {
        val raw = prefs.getString(KEY_PEERS_JSON, null) ?: return emptyList()
        val list = mutableListOf<Entry>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("deviceId").trim()
                val name = obj.optString("name").trim()
                if (id.isEmpty() || name.isEmpty()) continue
                list.add(
                    Entry(
                        deviceId = id,
                        name = name,
                        totalStrictMs = obj.optLong("totalStrictMs", 0L).coerceAtLeast(0L),
                        todayStrictMs = obj.optLong("todayStrictMs", 0L).coerceAtLeast(0L),
                        streakDays = obj.optInt("streakDays", 0).coerceAtLeast(0),
                        isCurrentUser = false
                    )
                )
            }
        } catch (_: Exception) {
            // Ignore malformed peer JSON.
        }
        return list
    }

    companion object {
        private const val PREFS_NAME = "vajra_leaderboard_store"

        private const val KEY_TOTAL_STRICT_MS = "total_strict_ms"
        private const val KEY_TODAY_STRICT_MS = "today_strict_ms"
        private const val KEY_TODAY_DATE = "today_date"
        private const val KEY_TOTAL_SESSIONS = "total_sessions"
        private const val KEY_STREAK_DAYS = "streak_days"
        private const val KEY_LAST_STUDY_DATE = "last_study_date"
        private const val KEY_ACTIVE_SESSION_ID = "active_session_id"
        private const val KEY_ACTIVE_SESSION_CREDITED_MS = "active_session_credited_ms"
        private const val KEY_LAST_COMPLETED_SESSION_ID = "last_completed_session_id"
        private const val KEY_DAILY_HISTORY_JSON = "daily_history_json"
        private const val KEY_PEERS_JSON = "peers_json"

        private const val DATE_PATTERN = "yyyy-MM-dd"
        private const val MAX_HISTORY_DAYS = 14
        private const val MS_PER_HOUR = 3_600_000L
        private const val MIN_SESSION_MS = 30_000L
        private const val MIN_STREAK_DAY_MS = 60_000L
        private const val MAX_SINGLE_DELTA_MS = 24L * 60L * 60L * 1000L

        fun getTodayDateKey(): String {
            return SimpleDateFormat(DATE_PATTERN, Locale.US).format(Date())
        }

        fun getOffsetDateKey(dayOffset: Int): String {
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, dayOffset)
            return SimpleDateFormat(DATE_PATTERN, Locale.US).format(cal.time)
        }

        fun formatHoursMinutes(ms: Long): String {
            val totalMins = (ms / 60_000L).coerceAtLeast(0L)
            val hours = totalMins / 60L
            val mins = totalMins % 60L
            val secs = ((ms / 1000L) % 60L).coerceAtLeast(0L)
            return when {
                hours > 0L && mins > 0L -> "${hours}h ${mins}m"
                hours > 0L -> "${hours}h"
                mins > 0L -> "${mins}m"
                else -> "${secs}s"
            }
        }
    }
}
