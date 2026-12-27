package com.vajra.focus.data

import android.content.Context
import android.os.SystemClock

class FocusPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var mode: FocusMode
        get() = FocusMode.fromName(prefs.getString(KEY_MODE, FocusMode.TIMER.name))
        set(value) = prefs.edit().putString(KEY_MODE, value.name).apply()

    var timerMinutes: Int
        get() = prefs.getInt(KEY_TIMER_MINUTES, DEFAULT_TIMER_MINUTES)
        set(value) = prefs.edit().putInt(KEY_TIMER_MINUTES, value).apply()

    var pomodoroRound: PomodoroRound
        get() = PomodoroRound.fromName(prefs.getString(KEY_POMODORO_ROUND, PomodoroRound.FOCUS.name))
        set(value) = prefs.edit().putString(KEY_POMODORO_ROUND, value.name).apply()

    var strictModeEnabled: Boolean
        get() = prefs.getBoolean(KEY_STRICT_MODE_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_STRICT_MODE_ENABLED, value).apply()

    var isRunning: Boolean
        get() = prefs.getBoolean(KEY_IS_RUNNING, false)
        private set(value) = prefs.edit().putBoolean(KEY_IS_RUNNING, value).apply()

    var isStrictSessionActive: Boolean
        get() = prefs.getBoolean(KEY_IS_STRICT_ACTIVE, false)
        private set(value) = prefs.edit().putBoolean(KEY_IS_STRICT_ACTIVE, value).apply()

    var startElapsedRealtimeMs: Long
        get() = prefs.getLong(KEY_START_ELAPSED_MS, 0L)
        private set(value) = prefs.edit().putLong(KEY_START_ELAPSED_MS, value).apply()

    var targetDurationMs: Long
        get() = prefs.getLong(KEY_TARGET_DURATION_MS, DEFAULT_TIMER_MINUTES * 60_000L)
        private set(value) = prefs.edit().putLong(KEY_TARGET_DURATION_MS, value).apply()

    var endElapsedRealtimeMs: Long
        get() = prefs.getLong(KEY_END_ELAPSED_MS, 0L)
        private set(value) = prefs.edit().putLong(KEY_END_ELAPSED_MS, value).apply()

    fun getSelectedDurationMs(): Long {
        return when (mode) {
            FocusMode.TIMER -> timerMinutes * 60_000L
            FocusMode.POMODORO -> pomodoroRound.durationMinutes * 60_000L
            FocusMode.STOPWATCH -> 0L
        }
    }

    fun startSession() {
        val now = SystemClock.elapsedRealtime()
        val selectedMode = mode
        val durationMs = getSelectedDurationMs()
        val endMs = if (selectedMode == FocusMode.STOPWATCH) 0L else now + durationMs

        prefs.edit()
            .putBoolean(KEY_IS_RUNNING, true)
            .putBoolean(KEY_IS_STRICT_ACTIVE, strictModeEnabled)
            .putLong(KEY_START_ELAPSED_MS, now)
            .putLong(KEY_TARGET_DURATION_MS, durationMs)
            .putLong(KEY_END_ELAPSED_MS, endMs)
            .apply()
    }

    fun stopSession() {
        prefs.edit()
            .putBoolean(KEY_IS_RUNNING, false)
            .putBoolean(KEY_IS_STRICT_ACTIVE, false)
            .putLong(KEY_START_ELAPSED_MS, 0L)
            .putLong(KEY_END_ELAPSED_MS, 0L)
            .apply()
    }

    fun getRemainingMs(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long {
        if (!isRunning || mode == FocusMode.STOPWATCH) {
            return getSelectedDurationMs()
        }
        if (nowElapsedMs < startElapsedRealtimeMs) {
            return 0L
        }
        return (endElapsedRealtimeMs - nowElapsedMs).coerceAtLeast(0L)
    }

    fun getStopwatchElapsedMs(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long {
        if (!isRunning || mode != FocusMode.STOPWATCH) {
            return 0L
        }
        if (nowElapsedMs < startElapsedRealtimeMs) {
            return 0L
        }
        return (nowElapsedMs - startElapsedRealtimeMs).coerceAtLeast(0L)
    }

    fun togglePomodoroRound() {
        pomodoroRound = if (pomodoroRound == PomodoroRound.FOCUS) {
            PomodoroRound.BREAK
        } else {
            PomodoroRound.FOCUS
        }
    }

    companion object {
        private const val PREFS_NAME = "vajra_focus_prefs"
        private const val DEFAULT_TIMER_MINUTES = 25

        private const val KEY_MODE = "key_mode"
        private const val KEY_TIMER_MINUTES = "key_timer_minutes"
        private const val KEY_POMODORO_ROUND = "key_pomodoro_round"
        private const val KEY_STRICT_MODE_ENABLED = "key_strict_mode_enabled"
        private const val KEY_IS_RUNNING = "key_is_running"
        private const val KEY_IS_STRICT_ACTIVE = "key_is_strict_active"
        private const val KEY_START_ELAPSED_MS = "key_start_elapsed_ms"
        private const val KEY_TARGET_DURATION_MS = "key_target_duration_ms"
        private const val KEY_END_ELAPSED_MS = "key_end_elapsed_ms"
    }
}
