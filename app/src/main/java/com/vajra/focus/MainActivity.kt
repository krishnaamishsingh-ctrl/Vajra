package com.vajra.focus

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.vajra.focus.data.FocusMode
import com.vajra.focus.data.FocusPreferences
import com.vajra.focus.data.PomodoroRound
import com.vajra.focus.databinding.ActivityMainBinding
import com.vajra.focus.service.FocusTimerService

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: FocusPreferences

    private val escapeHandler = Handler(Looper.getMainLooper())
    private var isHoldingTitleForEscape = false

    private val escapeRunnable = Runnable {
        if (isHoldingTitleForEscape && prefs.isRunning && prefs.isStrictSessionActive) {
            isHoldingTitleForEscape = false
            showStrictEscapeDialog()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startFocusSessionService()
        } else {
            Toast.makeText(
                this,
                getString(R.string.notification_permission_required),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val timerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                FocusTimerService.ACTION_TICK_BROADCAST -> renderUi()
                FocusTimerService.ACTION_COMPLETED_BROADCAST -> {
                    renderUi()
                    val modeName = intent.getStringExtra(FocusTimerService.EXTRA_COMPLETED_MODE)
                    val mode = FocusMode.fromName(modeName)
                    val message = if (mode == FocusMode.POMODORO) {
                        getString(R.string.toast_pomodoro_round_complete)
                    } else {
                        getString(R.string.toast_timer_complete)
                    }
                    Toast.makeText(this@MainActivity, message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = FocusPreferences(this)
        setupListeners()
        renderUi()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(FocusTimerService.ACTION_TICK_BROADCAST)
            addAction(FocusTimerService.ACTION_COMPLETED_BROADCAST)
        }
        ContextCompat.registerReceiver(
            this,
            timerReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        renderUi()
    }

    override fun onStop() {
        escapeHandler.removeCallbacks(escapeRunnable)
        isHoldingTitleForEscape = false
        unregisterReceiver(timerReceiver)
        super.onStop()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupListeners() {
        binding.btnModeTimer.setOnClickListener {
            if (!prefs.isRunning) {
                prefs.mode = FocusMode.TIMER
                renderUi()
            }
        }

        binding.btnModePomodoro.setOnClickListener {
            if (!prefs.isRunning) {
                prefs.mode = FocusMode.POMODORO
                renderUi()
            }
        }

        binding.btnModeStopwatch.setOnClickListener {
            if (!prefs.isRunning) {
                prefs.mode = FocusMode.STOPWATCH
                renderUi()
            }
        }

        binding.btnPreset15.setOnClickListener { selectTimerPreset(15) }
        binding.btnPreset25.setOnClickListener { selectTimerPreset(25) }
        binding.btnPreset45.setOnClickListener { selectTimerPreset(45) }
        binding.btnPreset60.setOnClickListener { selectTimerPreset(60) }

        binding.tvPomodoroRound.setOnClickListener {
            if (!prefs.isRunning && prefs.mode == FocusMode.POMODORO) {
                prefs.togglePomodoroRound()
                renderUi()
            }
        }

        binding.switchStrictMode.setOnCheckedChangeListener { _, isChecked ->
            if (!prefs.isRunning) {
                prefs.strictModeEnabled = isChecked
                renderStrictModeChecklist()
                renderActionButton()
            }
        }

        binding.btnMainAction.setOnClickListener {
            if (prefs.isRunning) {
                if (!prefs.isStrictSessionActive) {
                    stopFocusSessionService()
                }
            } else {
                requestPermissionAndStartSession()
            }
        }

        binding.tvTitle.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (prefs.isRunning && prefs.isStrictSessionActive) {
                        isHoldingTitleForEscape = true
                        escapeHandler.removeCallbacks(escapeRunnable)
                        escapeHandler.postDelayed(escapeRunnable, STRICT_ESCAPE_HOLD_MS)
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isHoldingTitleForEscape && !isPointInsideView(view, event.x, event.y)) {
                        cancelEscapeHold()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    cancelEscapeHold()
                    true
                }
                else -> false
            }
        }
    }

    private fun cancelEscapeHold() {
        isHoldingTitleForEscape = false
        escapeHandler.removeCallbacks(escapeRunnable)
    }

    private fun isPointInsideView(view: View, x: Float, y: Float): Boolean {
        return x >= 0f && x <= view.width && y >= 0f && y <= view.height
    }

    private fun selectTimerPreset(minutes: Int) {
        if (!prefs.isRunning) {
            prefs.timerMinutes = minutes
            renderUi()
        }
    }

    private fun requestPermissionAndStartSession() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        startFocusSessionService()
    }

    private fun startFocusSessionService() {
        prefs.startSession()
        val intent = Intent(this, FocusTimerService::class.java).apply {
            action = FocusTimerService.ACTION_START
        }
        ContextCompat.startForegroundService(this, intent)
        renderUi()
    }

    private fun stopFocusSessionService() {
        val intent = Intent(this, FocusTimerService::class.java).apply {
            action = FocusTimerService.ACTION_STOP
        }
        startService(intent)
        prefs.stopSession()
        renderUi()
    }

    private fun showStrictEscapeDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.escape_dialog_title))
            .setMessage(getString(R.string.escape_dialog_message))
            .setNegativeButton(getString(R.string.escape_dialog_keep), null)
            .setPositiveButton(getString(R.string.escape_dialog_end)) { _, _ ->
                stopFocusSessionService()
                Toast.makeText(
                    this,
                    getString(R.string.toast_strict_session_ended),
                    Toast.LENGTH_SHORT
                ).show()
            }
            .show()
    }

    private fun renderUi() {
        renderStatusBadge()
        renderModeSelector()
        renderPresetsAndPomodoroLabel()
        renderClockAndProgress()
        renderStrictModeChecklist()
        renderActionButton()
    }

    private fun renderStatusBadge() {
        val badge = binding.tvStatusBadge
        when {
            prefs.isRunning && prefs.isStrictSessionActive -> {
                badge.text = getString(R.string.status_strict_on)
                badge.setTextColor(getColor(R.color.accent_strict))
                badge.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent_strict_dim))
            }
            prefs.isRunning -> {
                badge.text = getString(R.string.status_focus_on)
                badge.setTextColor(getColor(R.color.accent_primary))
                badge.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent_primary_dim))
            }
            else -> {
                badge.text = getString(R.string.status_ready)
                badge.setTextColor(getColor(R.color.text_secondary))
                badge.backgroundTintList = ColorStateList.valueOf(getColor(R.color.surface_elevated))
            }
        }
    }

    private fun renderModeSelector() {
        val running = prefs.isRunning
        val currentMode = prefs.mode

        styleSelectorButton(binding.btnModeTimer, currentMode == FocusMode.TIMER, !running)
        styleSelectorButton(binding.btnModePomodoro, currentMode == FocusMode.POMODORO, !running)
        styleSelectorButton(binding.btnModeStopwatch, currentMode == FocusMode.STOPWATCH, !running)
    }

    private fun renderPresetsAndPomodoroLabel() {
        val running = prefs.isRunning
        val currentMode = prefs.mode

        binding.layoutPresets.visibility = if (currentMode == FocusMode.TIMER) {
            View.VISIBLE
        } else {
            View.GONE
        }

        if (currentMode == FocusMode.TIMER) {
            val minutes = prefs.timerMinutes
            styleSelectorButton(binding.btnPreset15, minutes == 15, !running)
            styleSelectorButton(binding.btnPreset25, minutes == 25, !running)
            styleSelectorButton(binding.btnPreset45, minutes == 45, !running)
            styleSelectorButton(binding.btnPreset60, minutes == 60, !running)
        }

        if (currentMode == FocusMode.POMODORO) {
            binding.tvPomodoroRound.visibility = View.VISIBLE
            binding.tvPomodoroRound.text = when (prefs.pomodoroRound) {
                PomodoroRound.FOCUS -> getString(R.string.pomodoro_focus_round)
                PomodoroRound.BREAK -> getString(R.string.pomodoro_break_round)
            }
            binding.tvPomodoroRound.alpha = if (running) 0.7f else 1.0f
        } else {
            binding.tvPomodoroRound.visibility = View.GONE
        }
    }

    private fun renderClockAndProgress() {
        val now = SystemClock.elapsedRealtime()
        val indicatorColor = if (prefs.isRunning && prefs.isStrictSessionActive) {
            getColor(R.color.accent_strict)
        } else {
            getColor(R.color.accent_primary)
        }
        binding.progressTimer.setIndicatorColor(indicatorColor)

        if (prefs.mode == FocusMode.STOPWATCH) {
            val elapsedMs = if (prefs.isRunning) prefs.getStopwatchElapsedMs(now) else 0L
            val elapsedSeconds = elapsedMs / 1000L
            binding.tvTimerDisplay.text = FocusTimerService.formatClockSeconds(elapsedSeconds)
            val cycleProgress = if (prefs.isRunning) {
                (((elapsedSeconds % 60L) * PROGRESS_MAX) / 60L).toInt()
            } else {
                0
            }
            binding.progressTimer.setProgressCompat(cycleProgress, false)
            return
        }

        val totalMs = if (prefs.isRunning) {
            prefs.targetDurationMs.coerceAtLeast(1L)
        } else {
            prefs.getSelectedDurationMs().coerceAtLeast(1L)
        }

        val remainingMs = if (prefs.isRunning) {
            prefs.getRemainingMs(now)
        } else {
            prefs.getSelectedDurationMs()
        }

        val displaySeconds = if (prefs.isRunning) {
            (remainingMs + 999L) / 1000L
        } else {
            remainingMs / 1000L
        }

        binding.tvTimerDisplay.text = FocusTimerService.formatClockSeconds(displaySeconds)

        val progress = if (prefs.isRunning) {
            val elapsed = (totalMs - remainingMs).coerceIn(0L, totalMs)
            ((elapsed * PROGRESS_MAX) / totalMs).toInt()
        } else {
            0
        }
        binding.progressTimer.setProgressCompat(progress, false)
    }

    private fun renderStrictModeChecklist() {
        val strictEnabled = prefs.strictModeEnabled
        if (binding.switchStrictMode.isChecked != strictEnabled) {
            binding.switchStrictMode.isChecked = strictEnabled
        }
        binding.switchStrictMode.isEnabled = !prefs.isRunning

        val lockPills = listOf(
            binding.tvLockStatus1,
            binding.tvLockStatus2,
            binding.tvLockStatus3,
            binding.tvLockStatus4,
            binding.tvLockStatus5
        )

        lockPills.forEach { pill ->
            updateLockStatusPill(
                pill = pill,
                isStrictEnabled = strictEnabled,
                isStrictRunning = prefs.isRunning && prefs.isStrictSessionActive
            )
        }
    }

    private fun updateLockStatusPill(
        pill: TextView,
        isStrictEnabled: Boolean,
        isStrictRunning: Boolean
    ) {
        when {
            isStrictRunning -> {
                pill.text = getString(R.string.lock_status_ready_v2)
                pill.setTextColor(getColor(R.color.accent_strict))
                pill.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent_strict_dim))
            }
            isStrictEnabled -> {
                pill.text = getString(R.string.lock_status_ready_v2)
                pill.setTextColor(getColor(R.color.accent_amber))
                pill.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent_amber_dim))
            }
            else -> {
                pill.text = getString(R.string.lock_status_off)
                pill.setTextColor(getColor(R.color.text_secondary))
                pill.backgroundTintList = ColorStateList.valueOf(getColor(R.color.surface_elevated))
            }
        }
    }

    private fun renderActionButton() {
        val button = binding.btnMainAction
        when {
            prefs.isRunning && prefs.isStrictSessionActive -> {
                button.text = getString(R.string.btn_strict_locked)
                button.isEnabled = false
                button.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent_strict_dim))
                button.setTextColor(getColor(R.color.accent_strict))
                binding.tvStrictEscapeHint.visibility = View.VISIBLE
            }
            prefs.isRunning -> {
                button.text = getString(R.string.btn_stop_focus)
                button.isEnabled = true
                button.backgroundTintList = ColorStateList.valueOf(getColor(R.color.surface_elevated))
                button.setTextColor(getColor(R.color.text_primary))
                binding.tvStrictEscapeHint.visibility = View.GONE
            }
            else -> {
                button.text = getString(R.string.btn_start_focus)
                button.isEnabled = true
                val bgColor = if (prefs.strictModeEnabled) {
                    getColor(R.color.accent_strict)
                } else {
                    getColor(R.color.accent_primary)
                }
                val textColor = if (prefs.strictModeEnabled) {
                    getColor(R.color.text_primary)
                } else {
                    getColor(R.color.bg_primary)
                }
                button.backgroundTintList = ColorStateList.valueOf(bgColor)
                button.setTextColor(textColor)
                binding.tvStrictEscapeHint.visibility = View.GONE
            }
        }
    }

    private fun styleSelectorButton(
        button: MaterialButton,
        isSelected: Boolean,
        isInteractive: Boolean
    ) {
        button.isEnabled = isInteractive
        if (isSelected) {
            button.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent_primary_dim))
            button.strokeColor = ColorStateList.valueOf(getColor(R.color.accent_primary))
            button.setTextColor(getColor(R.color.accent_primary))
        } else {
            button.backgroundTintList = ColorStateList.valueOf(getColor(R.color.surface_elevated))
            button.strokeColor = ColorStateList.valueOf(getColor(R.color.border_subtle))
            button.setTextColor(getColor(R.color.text_secondary))
        }
        button.alpha = if (isInteractive) 1.0f else 0.6f
    }

    companion object {
        private const val STRICT_ESCAPE_HOLD_MS = 3000L
        private const val PROGRESS_MAX = 1000
    }
}
