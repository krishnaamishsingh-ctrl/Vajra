package com.vajra.focus.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.vajra.focus.MainActivity
import com.vajra.focus.R
import com.vajra.focus.data.FocusMode
import com.vajra.focus.data.FocusPreferences
import com.vajra.focus.data.PomodoroRound
import com.vajra.focus.data.StrictLockStore
import java.util.Locale

class FocusTimerService : Service() {

    private lateinit var prefs: FocusPreferences
    private lateinit var store: StrictLockStore
    private var notificationManager: NotificationManager? = null
    private val handler = Handler(Looper.getMainLooper())
    private var isForegroundStarted = false

    private val tickRunnable = object : Runnable {
        override fun run() {
            onTick()
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = FocusPreferences(this)
        store = StrictLockStore(this)
        notificationManager = getSystemService(NotificationManager::class.java)
        ensureNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val keepRunning = when (intent?.action) {
            ACTION_START -> handleStart()
            ACTION_STOP -> handleStop()
            else -> handleRestoreOrStop()
        }
        return if (keepRunning) START_STICKY else START_NOT_STICKY
    }

    private fun handleStart(): Boolean {
        val wasStrict = store.isStrictActive
        val strictEnforced = store.isStrictCurrentlyEnforced()

        if (!strictEnforced && wasStrict) {
            completeFromForegroundStart()
            return false
        }

        if (strictEnforced) {
            store.isNormalFocusActive = false
            if (store.blockNotifications) {
                VajraNotificationListener.clearActiveNow()
            }
        } else {
            if (!prefs.isRunning) {
                prefs.startSession()
            }
            if (prefs.isStrictSessionActive) {
                // Never re-activate Strict Mode from service alone (avoids PIN-unlock & reboot races).
                if (prefs.mode != FocusMode.STOPWATCH) {
                    completeFromForegroundStart()
                    return false
                } else {
                    store.clearStrictMode()
                    store.isNormalFocusActive = true
                }
            } else if (SystemClock.elapsedRealtime() < prefs.startElapsedRealtimeMs) {
                // Stale normal session left over from before reboot.
                startForegroundCompat(buildOngoingNotification(formatClockSeconds(0L)))
                store.clearStrictMode()
                store.isNormalFocusActive = false
                prefs.stopSession()
                broadcastTick()
                stopForegroundAndSelf()
                return false
            } else {
                store.clearStrictMode()
                store.isNormalFocusActive = true
                if (store.blockNotifications) {
                    VajraNotificationListener.clearActiveNow()
                }
            }
        }

        startForegroundCompat(buildOngoingNotification(getCurrentClockText()))
        handler.removeCallbacks(tickRunnable)
        broadcastTick()
        scheduleNextTick(computeDelayToNextTick())
        return true
    }

    private fun handleStop(): Boolean {
        if (store.isStrictCurrentlyEnforced()) {
            // Strict Mode cannot be cancelled before timer completion (without PIN unlock).
            broadcastTick()
            return true
        }
        handler.removeCallbacks(tickRunnable)
        store.clearStrictMode()
        store.isNormalFocusActive = false
        prefs.stopSession()
        broadcastTick()
        stopForegroundAndSelf()
        return false
    }

    private fun handleRestoreOrStop(): Boolean {
        return when {
            store.isStrictCurrentlyEnforced() -> {
                store.isNormalFocusActive = false
                if (store.blockNotifications) {
                    VajraNotificationListener.clearActiveNow()
                }
                startForegroundCompat(buildOngoingNotification(getCurrentClockText()))
                broadcastTick()
                scheduleNextTick(computeDelayToNextTick())
                true
            }
            prefs.isRunning && !prefs.isStrictSessionActive -> {
                if (SystemClock.elapsedRealtime() < prefs.startElapsedRealtimeMs) {
                    store.isNormalFocusActive = false
                    prefs.stopSession()
                    broadcastTick()
                    stopForegroundAndSelf()
                    false
                } else {
                    store.isNormalFocusActive = true
                    startForegroundCompat(buildOngoingNotification(getCurrentClockText()))
                    broadcastTick()
                    scheduleNextTick(computeDelayToNextTick())
                    true
                }
            }
            prefs.isRunning && prefs.isStrictSessionActive -> {
                completeSession()
                false
            }
            else -> {
                store.isNormalFocusActive = false
                stopSelf()
                false
            }
        }
    }

    private fun completeFromForegroundStart() {
        startForegroundCompat(buildOngoingNotification(formatClockSeconds(0L)))
        completeSession()
    }

    private fun onTick() {
        val wasStrict = store.isStrictActive
        val strictEnforced = store.isStrictCurrentlyEnforced()

        if (wasStrict) {
            if (!strictEnforced) {
                completeSession()
                return
            }
            val remainingMs = store.getRemainingMillis()
            if (remainingMs <= 0L) {
                completeSession()
                return
            }
            val displaySeconds = (remainingMs + 999L) / 1000L
            notifySafely(
                ONGOING_NOTIFICATION_ID,
                buildOngoingNotification(formatClockSeconds(displaySeconds))
            )
            broadcastTick()
            val msIntoSecond = remainingMs % 1000L
            val delay = if (msIntoSecond == 0L) 1000L else msIntoSecond
            scheduleNextTick(delay.coerceIn(50L, 1000L))
            return
        }

        if (!prefs.isRunning) {
            store.isNormalFocusActive = false
            broadcastTick()
            stopForegroundAndSelf()
            return
        }

        if (prefs.isStrictSessionActive && prefs.mode != FocusMode.STOPWATCH) {
            completeSession()
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (now < prefs.startElapsedRealtimeMs) {
            store.isNormalFocusActive = false
            prefs.stopSession()
            broadcastTick()
            stopForegroundAndSelf()
            return
        }

        if (prefs.mode == FocusMode.STOPWATCH) {
            val elapsedMs = prefs.getStopwatchElapsedMs(now)
            notifySafely(
                ONGOING_NOTIFICATION_ID,
                buildOngoingNotification(formatClockSeconds(elapsedMs / 1000L))
            )
            broadcastTick()
            val delay = 1000L - (elapsedMs % 1000L)
            scheduleNextTick(delay.coerceIn(100L, 1000L))
            return
        }

        val remainingMs = prefs.getRemainingMs(now)
        if (remainingMs <= 0L) {
            completeSession()
            return
        }

        val displaySeconds = (remainingMs + 999L) / 1000L
        notifySafely(
            ONGOING_NOTIFICATION_ID,
            buildOngoingNotification(formatClockSeconds(displaySeconds))
        )
        broadcastTick()

        val msIntoSecond = remainingMs % 1000L
        val delay = if (msIntoSecond == 0L) 1000L else msIntoSecond
        scheduleNextTick(delay.coerceIn(50L, 1000L))
    }
    private fun completeSession() {
        handler.removeCallbacks(tickRunnable)
        val completedMode = if (prefs.mode == FocusMode.STOPWATCH) FocusMode.TIMER else prefs.mode
        val completedRound = prefs.pomodoroRound

        store.clearStrictMode()
        store.isNormalFocusActive = false
        prefs.stopSession()

        if (completedMode == FocusMode.POMODORO) {
            prefs.togglePomodoroRound()
        }

        showCompletionNotification(completedMode, completedRound)
        broadcastCompleted(completedMode, completedRound)
        stopForegroundAndSelf()
    }

    private fun computeDelayToNextTick(): Long {
        if (store.isStrictCurrentlyEnforced()) {
            val remainingMs = store.getRemainingMillis()
            val msIntoSecond = remainingMs % 1000L
            return (if (msIntoSecond == 0L) 1000L else msIntoSecond).coerceIn(50L, 1000L)
        }
        val now = SystemClock.elapsedRealtime()
        return if (prefs.mode == FocusMode.STOPWATCH) {
            val elapsedMs = prefs.getStopwatchElapsedMs(now)
            (1000L - (elapsedMs % 1000L)).coerceIn(100L, 1000L)
        } else {
            val remainingMs = prefs.getRemainingMs(now)
            val msIntoSecond = remainingMs % 1000L
            (if (msIntoSecond == 0L) 1000L else msIntoSecond).coerceIn(50L, 1000L)
        }
    }

    private fun scheduleNextTick(delayMs: Long) {
        handler.removeCallbacks(tickRunnable)
        handler.postDelayed(tickRunnable, delayMs)
    }

    private fun getCurrentClockText(): String {
        if (store.isStrictCurrentlyEnforced()) {
            val remainingMs = store.getRemainingMillis()
            return formatClockSeconds((remainingMs + 999L) / 1000L)
        }
        val now = SystemClock.elapsedRealtime()
        return if (prefs.mode == FocusMode.STOPWATCH) {
            formatClockSeconds(prefs.getStopwatchElapsedMs(now) / 1000L)
        } else {
            val remainingMs = prefs.getRemainingMs(now)
            val displaySeconds = (remainingMs + 999L) / 1000L
            formatClockSeconds(displaySeconds)
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    ONGOING_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(ONGOING_NOTIFICATION_ID, notification)
            }
            isForegroundStarted = true
        } catch (_: RuntimeException) {
            // Avoid crashing if OS temporarily blocks foreground promotion.
            isForegroundStarted = false
        }
    }

    private fun notifySafely(id: Int, notification: Notification) {
        try {
            notificationManager?.notify(id, notification)
        } catch (_: RuntimeException) {
            // Ignore transient notification posting failures.
        }
    }

    private fun stopForegroundAndSelf() {
        if (isForegroundStarted) {
            try {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            } catch (_: RuntimeException) {
                // Ignore if already detached from foreground.
            }
            isForegroundStarted = false
        }
        stopSelf()
    }

    private fun buildOngoingNotification(clockText: String): Notification {
        val isStrict = store.isStrictCurrentlyEnforced()
        val modeLabel = when {
            isStrict && prefs.mode == FocusMode.STOPWATCH -> getString(R.string.mode_timer)
            prefs.mode == FocusMode.TIMER -> getString(R.string.mode_timer)
            prefs.mode == FocusMode.POMODORO -> "${getString(R.string.mode_pomodoro)} (${prefs.pomodoroRound.label})"
            else -> getString(R.string.mode_stopwatch)
        }
        val statusPrefix = if (isStrict) {
            getString(R.string.status_strict_on)
        } else {
            getString(R.string.status_focus_on)
        }

        val timeDescription = if (prefs.mode == FocusMode.STOPWATCH && !isStrict) {
            getString(R.string.notif_elapsed_format, clockText)
        } else {
            getString(R.string.notif_remaining_format, clockText)
        }

        return NotificationCompat.Builder(this, CHANNEL_ONGOING_ID)
            .setSmallIcon(R.drawable.ic_vajra_bolt)
            .setContentTitle("$statusPrefix • $modeLabel")
            .setContentText(timeDescription)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(createMainActivityPendingIntent())
            .build()
    }

    private fun showCompletionNotification(mode: FocusMode, round: PomodoroRound) {
        val title = when (mode) {
            FocusMode.POMODORO -> {
                if (round == PomodoroRound.FOCUS) {
                    getString(R.string.notif_pomodoro_focus_done_title)
                } else {
                    getString(R.string.notif_pomodoro_break_done_title)
                }
            }
            else -> getString(R.string.notif_timer_done_title)
        }

        val body = when (mode) {
            FocusMode.POMODORO -> {
                if (round == PomodoroRound.FOCUS) {
                    getString(R.string.notif_pomodoro_focus_done_body)
                } else {
                    getString(R.string.notif_pomodoro_break_done_body)
                }
            }
            else -> getString(R.string.notif_timer_done_body)
        }

        val notification = NotificationCompat.Builder(this, CHANNEL_ALERT_ID)
            .setSmallIcon(R.drawable.ic_vajra_bolt)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(createMainActivityPendingIntent())
            .build()

        notifySafely(COMPLETION_NOTIFICATION_ID, notification)
    }

    private fun createMainActivityPendingIntent(): PendingIntent {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun broadcastTick() {
        val intent = Intent(ACTION_TICK_BROADCAST).apply {
            setPackage(packageName)
        }
        sendBroadcast(intent)
    }

    private fun broadcastCompleted(mode: FocusMode, round: PomodoroRound) {
        val intent = Intent(ACTION_COMPLETED_BROADCAST).apply {
            setPackage(packageName)
            putExtra(EXTRA_COMPLETED_MODE, mode.name)
            putExtra(EXTRA_COMPLETED_ROUND, round.name)
        }
        sendBroadcast(intent)
    }

    private fun ensureNotificationChannels() {
        val ongoingChannel = NotificationChannel(
            CHANNEL_ONGOING_ID,
            getString(R.string.channel_ongoing_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.channel_ongoing_desc)
            setShowBadge(false)
        }

        val alertChannel = NotificationChannel(
            CHANNEL_ALERT_ID,
            getString(R.string.channel_alert_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = getString(R.string.channel_alert_desc)
        }

        notificationManager?.createNotificationChannel(ongoingChannel)
        notificationManager?.createNotificationChannel(alertChannel)
    }

    override fun onDestroy() {
        handler.removeCallbacks(tickRunnable)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.vajra.focus.action.START"
        const val ACTION_STOP = "com.vajra.focus.action.STOP"
        const val ACTION_TICK_BROADCAST = "com.vajra.focus.action.TICK_UPDATE"
        const val ACTION_COMPLETED_BROADCAST = "com.vajra.focus.action.SESSION_COMPLETED"

        const val EXTRA_COMPLETED_MODE = "extra_completed_mode"
        const val EXTRA_COMPLETED_ROUND = "extra_completed_round"

        private const val CHANNEL_ONGOING_ID = "vajra_timer_ongoing"
        private const val CHANNEL_ALERT_ID = "vajra_timer_alerts"
        private const val ONGOING_NOTIFICATION_ID = 1001
        private const val COMPLETION_NOTIFICATION_ID = 1002

        fun formatClockSeconds(totalSeconds: Long): String {
            val safeSeconds = totalSeconds.coerceAtLeast(0L)
            val hours = safeSeconds / 3600L
            val minutes = (safeSeconds % 3600L) / 60L
            val seconds = safeSeconds % 60L
            return if (hours > 0L) {
                String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.US, "%02d:%02d", minutes, seconds)
            }
        }
    }
}
