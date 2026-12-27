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
import java.util.Locale

class FocusTimerService : Service() {

    private lateinit var prefs: FocusPreferences
    private lateinit var notificationManager: NotificationManager
    private val handler = Handler(Looper.getMainLooper())

    private val tickRunnable = object : Runnable {
        override fun run() {
            onTick()
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = FocusPreferences(this)
        notificationManager = getSystemService(NotificationManager::class.java)
        ensureNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> handleStart()
            ACTION_STOP -> handleStop()
            else -> {
                if (prefs.isRunning) {
                    startForegroundCompat(buildOngoingNotification(getCurrentClockText()))
                    scheduleNextTick(0L)
                } else {
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    private fun handleStart() {
        if (!prefs.isRunning) {
            prefs.startSession()
        }
        startForegroundCompat(buildOngoingNotification(getCurrentClockText()))
        handler.removeCallbacks(tickRunnable)
        broadcastTick()
        scheduleNextTick(computeDelayToNextTick())
    }

    private fun handleStop() {
        handler.removeCallbacks(tickRunnable)
        prefs.stopSession()
        broadcastTick()
        stopForegroundAndSelf()
    }

    private fun onTick() {
        if (!prefs.isRunning) {
            broadcastTick()
            stopForegroundAndSelf()
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (now < prefs.startElapsedRealtimeMs) {
            prefs.stopSession()
            broadcastTick()
            stopForegroundAndSelf()
            return
        }

        if (prefs.mode == FocusMode.STOPWATCH) {
            val elapsedMs = prefs.getStopwatchElapsedMs(now)
            notificationManager.notify(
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
            val completedMode = prefs.mode
            val completedRound = prefs.pomodoroRound
            prefs.stopSession()
            if (completedMode == FocusMode.POMODORO) {
                prefs.togglePomodoroRound()
            }
            showCompletionNotification(completedMode, completedRound)
            broadcastCompleted(completedMode, completedRound)
            stopForegroundAndSelf()
            return
        }

        val displaySeconds = (remainingMs + 999L) / 1000L
        notificationManager.notify(
            ONGOING_NOTIFICATION_ID,
            buildOngoingNotification(formatClockSeconds(displaySeconds))
        )
        broadcastTick()

        val msIntoSecond = remainingMs % 1000L
        val delay = if (msIntoSecond == 0L) 1000L else msIntoSecond
        scheduleNextTick(delay.coerceIn(50L, 1000L))
    }

    private fun computeDelayToNextTick(): Long {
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                ONGOING_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(ONGOING_NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundAndSelf() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildOngoingNotification(clockText: String): Notification {
        val modeLabel = when (prefs.mode) {
            FocusMode.TIMER -> getString(R.string.mode_timer)
            FocusMode.POMODORO -> "${getString(R.string.mode_pomodoro)} (${prefs.pomodoroRound.label})"
            FocusMode.STOPWATCH -> getString(R.string.mode_stopwatch)
        }
        val statusPrefix = if (prefs.isStrictSessionActive) {
            getString(R.string.status_strict_on)
        } else {
            getString(R.string.status_focus_on)
        }

        val timeDescription = if (prefs.mode == FocusMode.STOPWATCH) {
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

        notificationManager.notify(COMPLETION_NOTIFICATION_ID, notification)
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

        notificationManager.createNotificationChannel(ongoingChannel)
        notificationManager.createNotificationChannel(alertChannel)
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
