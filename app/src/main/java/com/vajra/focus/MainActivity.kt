package com.vajra.focus

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.vajra.focus.data.FocusMode
import com.vajra.focus.data.FocusPreferences
import com.vajra.focus.data.PomodoroRound
import com.vajra.focus.data.StrictLockStore
import com.vajra.focus.databinding.ActivityMainBinding
import com.vajra.focus.service.FocusTimerService
import com.vajra.focus.service.VajraDeviceAdminReceiver
import com.vajra.focus.service.VajraNotificationListener

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: FocusPreferences
    private lateinit var store: StrictLockStore

    private lateinit var btnStudyHub: TextView
    private lateinit var btnPermissions: TextView

    private var isReceiverRegistered = false
    private var isUpdatingStrictSwitch = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            confirmAndStartSession()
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
        prefs = FocusPreferences(this)
        store = StrictLockStore(this)

        window.statusBarColor = Color.parseColor(COLOR_BG)
        window.navigationBarColor = Color.parseColor(COLOR_BG)

        setContentView(wrapWithV2TopBar(binding.root))
        setupListeners()
        setupBackNavigation()
        renderUi()
    }

    override fun onStart() {
        super.onStart()
        if (!isReceiverRegistered) {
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
            isReceiverRegistered = true
        }
        syncServiceIfStrictActive()
        renderUi()
    }

    override fun onResume() {
        super.onResume()
        renderUi()
    }

    override fun onStop() {
        if (isReceiverRegistered) {
            try {
                unregisterReceiver(timerReceiver)
            } catch (_: IllegalArgumentException) {
                // Already unregistered.
            }
            isReceiverRegistered = false
        }
        super.onStop()
    }

    private fun wrapWithV2TopBar(mainRoot: View): View {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(COLOR_BG))
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor(COLOR_SURFACE))
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        btnStudyHub = createTopBarButton("Study Hub") {
            startActivity(Intent(this, StudyHubActivity::class.java))
        }
        btnPermissions = createTopBarButton("Shields") {
            startActivity(Intent(this, PermissionsSetupActivity::class.java))
        }

        topBar.addView(
            btnStudyHub,
            LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(8) }
        )
        topBar.addView(
            btnPermissions,
            LinearLayout.LayoutParams(0, dp(38), 1f)
        )

        wrapper.addView(
            topBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val divider = View(this).apply {
            setBackgroundColor(Color.parseColor(COLOR_BORDER))
        }
        wrapper.addView(
            divider,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        )

        wrapper.addView(
            mainRoot,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        return wrapper
    }

    private fun createTopBarButton(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    private fun styleTopBarButton(
        button: TextView,
        fillHex: String,
        textHex: String,
        strokeHex: String
    ) {
        val shape = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            setColor(Color.parseColor(fillHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
        button.background = RippleDrawable(
            ColorStateList.valueOf(Color.parseColor("#33FFFFFF")),
            shape,
            shape
        )
        button.setTextColor(Color.parseColor(textHex))
    }

    private fun setupListeners() {
        binding.btnModeTimer.setOnClickListener {
            if (!isAnySessionRunning()) {
                prefs.mode = FocusMode.TIMER
                renderUi()
            }
        }

        binding.btnModePomodoro.setOnClickListener {
            if (!isAnySessionRunning()) {
                prefs.mode = FocusMode.POMODORO
                renderUi()
            }
        }

        binding.btnModeStopwatch.setOnClickListener {
            if (!isAnySessionRunning()) {
                prefs.mode = FocusMode.STOPWATCH
                if (prefs.strictModeEnabled) {
                    prefs.strictModeEnabled = false
                    Toast.makeText(
                        this,
                        "Strict Mode sirf Timer aur Pomodoro mein chalta hai",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                renderUi()
            }
        }

        binding.btnPreset15.setOnClickListener { selectTimerPreset(15) }
        binding.btnPreset25.setOnClickListener { selectTimerPreset(25) }
        binding.btnPreset45.setOnClickListener { selectTimerPreset(45) }
        binding.btnPreset60.setOnClickListener { selectTimerPreset(60) }

        binding.tvPomodoroRound.setOnClickListener {
            if (!isAnySessionRunning() && prefs.mode == FocusMode.POMODORO) {
                prefs.togglePomodoroRound()
                renderUi()
            }
        }

        binding.switchStrictMode.setOnCheckedChangeListener { _, isChecked ->
            if (isUpdatingStrictSwitch) return@setOnCheckedChangeListener
            if (isAnySessionRunning()) {
                renderUi()
                return@setOnCheckedChangeListener
            }
            if (isChecked && prefs.mode == FocusMode.STOPWATCH) {
                isUpdatingStrictSwitch = true
                binding.switchStrictMode.isChecked = false
                isUpdatingStrictSwitch = false
                prefs.strictModeEnabled = false
                Toast.makeText(
                    this,
                    "Stopwatch mein Strict Mode nahi lag sakta — Timer ya Pomodoro chuno",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnCheckedChangeListener
            }
            prefs.strictModeEnabled = isChecked
            renderUi()
        }

        binding.btnMainAction.setOnClickListener {
            when {
                store.isStrictCurrentlyEnforced() -> {
                    Toast.makeText(
                        this,
                        "Strict Mode active hai — timer khatam hone tak band nahi hoga",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                isNormalSessionRunning() -> stopFocusSessionService()
                else -> requestPermissionAndStartSession()
            }
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (store.isStrictCurrentlyEnforced()) {
                    Toast.makeText(
                        this@MainActivity,
                        "Strict Mode active — Study Hub upar se open karo",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
    }

    private fun selectTimerPreset(minutes: Int) {
        if (!isAnySessionRunning()) {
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
        confirmAndStartSession()
    }

    private fun confirmAndStartSession() {
        val wantsStrict = prefs.strictModeEnabled && prefs.mode != FocusMode.STOPWATCH
        if (!wantsStrict) {
            startFocusSessionService(strict = false)
            return
        }

        if (!PermissionsSetupActivity.isAccessibilityEnabled(this)) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Accessibility Blocker OFF hai")
                .setMessage(
                    "Asli Strict Mode lock (apps, Chrome, Shorts, Quick Settings aur Settings block) ke liye pehle Shields mein jaakar Vajra Accessibility ON karo."
                )
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open Shields") { _, _ ->
                    startActivity(Intent(this, PermissionsSetupActivity::class.java))
                }
                .show()
            return
        }

        val minutesText = FocusTimerService.formatClockSeconds(prefs.getSelectedDurationMs() / 1000L)
        MaterialAlertDialogBuilder(this)
            .setTitle("Strict Mode Lock Start karein?")
            .setMessage(
                "Time: $minutesText\nTimer khatam hone se pehle app exit, Chrome, YouTube app, Quick Settings aur Settings band rahenge. Sirf upar 'Study Hub' ke saved lectures/websites open honge."
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Lock & Start") { _, _ ->
                startFocusSessionService(strict = true)
            }
            .show()
    }

    private fun startFocusSessionService(strict: Boolean) {
        if (strict) {
            val durationMs = prefs.getSelectedDurationMs()
            if (durationMs <= 0L) {
                Toast.makeText(this, "Valid timer select karo", Toast.LENGTH_SHORT).show()
                return
            }
            prefs.strictModeEnabled = true
            prefs.startSession()
            store.activateStrictMode(durationMs)
        } else {
            if (prefs.mode == FocusMode.STOPWATCH) {
                prefs.strictModeEnabled = false
            }
            store.clearStrictMode()
            prefs.startSession()
            store.isNormalFocusActive = true
        }

        if (store.blockNotifications) {
            VajraNotificationListener.clearActiveNow()
        }

        val intent = Intent(this, FocusTimerService::class.java).apply {
            action = FocusTimerService.ACTION_START
        }
        try {
            ContextCompat.startForegroundService(this, intent)
        } catch (_: RuntimeException) {
            // AccessibilityService still enforces lock if OS delays service launch.
        }
        renderUi()
    }

    private fun stopFocusSessionService() {
        if (store.isStrictCurrentlyEnforced()) return
        store.clearStrictMode()
        store.isNormalFocusActive = false
        val intent = Intent(this, FocusTimerService::class.java).apply {
            action = FocusTimerService.ACTION_STOP
        }
        startService(intent)
        prefs.stopSession()
        renderUi()
    }

    private fun syncServiceIfStrictActive() {
        if (!store.isStrictCurrentlyEnforced()) return
        val intent = Intent(this, FocusTimerService::class.java).apply {
            action = FocusTimerService.ACTION_START
        }
        try {
            ContextCompat.startForegroundService(this, intent)
        } catch (_: RuntimeException) {
            // Ignore transient start restriction.
        }
    }

    private fun syncExpiredState(): Boolean {
        val isStrictRunning = store.isStrictCurrentlyEnforced()
        if (!isStrictRunning && prefs.isRunning && prefs.isStrictSessionActive) {
            prefs.stopSession()
            store.isNormalFocusActive = false
        }
        return isStrictRunning
    }

    private fun isNormalSessionRunning(): Boolean {
        return !store.isStrictCurrentlyEnforced() &&
            prefs.isRunning &&
            !prefs.isStrictSessionActive
    }

    private fun isAnySessionRunning(): Boolean {
        return syncExpiredState() || isNormalSessionRunning()
    }

    private fun renderUi() {
        val isStrictRunning = syncExpiredState()
        val isNormalRunning = !isStrictRunning && prefs.isRunning && !prefs.isStrictSessionActive
        val isRunning = isStrictRunning || isNormalRunning

        renderTopBarStatus(isStrictRunning)
        renderStatusBadge(isStrictRunning, isNormalRunning)
        renderModeSelector(isRunning)
        renderPresetsAndPomodoroLabel(isRunning, isStrictRunning)
        renderClockAndProgress(isStrictRunning, isNormalRunning)
        renderStrictModeChecklist(isRunning, isStrictRunning)
        renderActionButton(isStrictRunning, isNormalRunning)
    }

    private fun renderTopBarStatus(isStrictRunning: Boolean) {
        val totalSaved = store.getAllowedChannels().size +
            store.getAllowedVideoUrls().size +
            store.getAllowedWebsites().size
        btnStudyHub.text = if (totalSaved > 0) "Study Hub ($totalSaved)" else "Study Hub"
        styleTopBarButton(
            button = btnStudyHub,
            fillHex = COLOR_PRIMARY_DIM,
            textHex = COLOR_PRIMARY,
            strokeHex = COLOR_PRIMARY
        )

        val accOn = PermissionsSetupActivity.isAccessibilityEnabled(this)
        val notifOn = VajraNotificationListener.isPermissionGranted(this)
        val adminOn = VajraDeviceAdminReceiver.isAdminActive(this)
        val batOn = PermissionsSetupActivity.isBatteryUnrestricted(this)
        val activeCount = listOf(accOn, notifOn, adminOn, batOn).count { it }

        when {
            !accOn -> {
                btnPermissions.text = "⚠ Setup Shields"
                styleTopBarButton(
                    button = btnPermissions,
                    fillHex = COLOR_WARN_DIM,
                    textHex = COLOR_WARN,
                    strokeHex = COLOR_WARN
                )
            }
            activeCount == 4 -> {
                btnPermissions.text = if (isStrictRunning) "Shields Locked" else "Shields (4/4)"
                styleTopBarButton(
                    button = btnPermissions,
                    fillHex = COLOR_OK_DIM,
                    textHex = COLOR_OK,
                    strokeHex = COLOR_OK
                )
            }
            else -> {
                btnPermissions.text = "Shields ($activeCount/4)"
                styleTopBarButton(
                    button = btnPermissions,
                    fillHex = COLOR_ELEVATED,
                    textHex = COLOR_TEXT_PRIMARY,
                    strokeHex = COLOR_BORDER
                )
            }
        }
    }

    private fun renderStatusBadge(isStrictRunning: Boolean, isNormalRunning: Boolean) {
        val badge = binding.tvStatusBadge
        when {
            isStrictRunning -> {
                badge.text = getString(R.string.status_strict_on)
                badge.setTextColor(getColor(R.color.accent_strict))
                badge.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent_strict_dim))
            }
            isNormalRunning -> {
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

    private fun renderModeSelector(isRunning: Boolean) {
        val currentMode = prefs.mode
        styleSelectorButton(binding.btnModeTimer, currentMode == FocusMode.TIMER, !isRunning)
        styleSelectorButton(binding.btnModePomodoro, currentMode == FocusMode.POMODORO, !isRunning)
        styleSelectorButton(binding.btnModeStopwatch, currentMode == FocusMode.STOPWATCH, !isRunning)
    }

    private fun renderPresetsAndPomodoroLabel(isRunning: Boolean, isStrictRunning: Boolean) {
        val currentMode = prefs.mode

        binding.layoutPresets.visibility = if (currentMode == FocusMode.TIMER) {
            View.VISIBLE
                } else {
            View.GONE
        }

        if (currentMode == FocusMode.TIMER) {
            val minutes = prefs.timerMinutes
            styleSelectorButton(binding.btnPreset15, minutes == 15, !isRunning)
            styleSelectorButton(binding.btnPreset25, minutes == 25, !isRunning)
            styleSelectorButton(binding.btnPreset45, minutes == 45, !isRunning)
            styleSelectorButton(binding.btnPreset60, minutes == 60, !isRunning)
        }

        if (currentMode == FocusMode.POMODORO && (!isStrictRunning || prefs.isRunning)) {
            binding.tvPomodoroRound.visibility = View.VISIBLE
            binding.tvPomodoroRound.text = when (prefs.pomodoroRound) {
                PomodoroRound.FOCUS -> getString(R.string.pomodoro_focus_round)
                PomodoroRound.BREAK -> getString(R.string.pomodoro_break_round)
            }
            binding.tvPomodoroRound.alpha = if (isRunning) 0.7f else 1.0f
        } else {
            binding.tvPomodoroRound.visibility = View.GONE
        }
    }

    private fun renderClockAndProgress(isStrictRunning: Boolean, isNormalRunning: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val indicatorColor = if (isStrictRunning) {
            getColor(R.color.accent_strict)
        } else {
            getColor(R.color.accent_primary)
        }
        binding.progressTimer.setIndicatorColor(indicatorColor)

        if (isStrictRunning) {
            val remainingMs = store.getRemainingMillis()
            val totalMs = prefs.targetDurationMs.coerceAtLeast(remainingMs).coerceAtLeast(1L)
            val displaySeconds = (remainingMs + 999L) / 1000L
            binding.tvTimerDisplay.text = FocusTimerService.formatClockSeconds(displaySeconds)
            val elapsed = (totalMs - remainingMs).coerceIn(0L, totalMs)
            val progress = ((elapsed * PROGRESS_MAX) / totalMs).toInt()
            binding.progressTimer.setProgressCompat(progress, false)
            return
        }

        if (prefs.mode == FocusMode.STOPWATCH) {
            val elapsedMs = if (isNormalRunning) prefs.getStopwatchElapsedMs(now) else 0L
            val elapsedSeconds = elapsedMs / 1000L
            binding.tvTimerDisplay.text = FocusTimerService.formatClockSeconds(elapsedSeconds)
            val cycleProgress = if (isNormalRunning) {
                (((elapsedSeconds % 60L) * PROGRESS_MAX) / 60L).toInt()
            } else {
                0
            }
            binding.progressTimer.setProgressCompat(cycleProgress, false)
            return
        }

        val totalMs = if (isNormalRunning) {
            prefs.targetDurationMs.coerceAtLeast(1L)
        } else {
            prefs.getSelectedDurationMs().coerceAtLeast(1L)
        }

        val remainingMs = if (isNormalRunning) {
            prefs.getRemainingMs(now)
        } else {
            prefs.getSelectedDurationMs()
        }

        val displaySeconds = if (isNormalRunning) {
            (remainingMs + 999L) / 1000L
        } else {
            remainingMs / 1000L
        }

        binding.tvTimerDisplay.text = FocusTimerService.formatClockSeconds(displaySeconds)

        val progress = if (isNormalRunning) {
            val elapsed = (totalMs - remainingMs).coerceIn(0L, totalMs)
            ((elapsed * PROGRESS_MAX) / totalMs).toInt()
        } else {
            0
        }
        binding.progressTimer.setProgressCompat(progress, false)
    }

    private fun renderStrictModeChecklist(isRunning: Boolean, isStrictRunning: Boolean) {
        val strictEnabled = if (isStrictRunning) {
            true
        } else {
            prefs.strictModeEnabled && prefs.mode != FocusMode.STOPWATCH
        }
        val accEnabled = PermissionsSetupActivity.isAccessibilityEnabled(this)

        isUpdatingStrictSwitch = true
        if (binding.switchStrictMode.isChecked != strictEnabled) {
            binding.switchStrictMode.isChecked = strictEnabled
        }
        isUpdatingStrictSwitch = false
        binding.switchStrictMode.isEnabled = !isRunning && prefs.mode != FocusMode.STOPWATCH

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
                isStrictRunning = isStrictRunning,
                isAccessibilityReady = accEnabled
            )
        }
    }

    private fun updateLockStatusPill(
        pill: TextView,
        isStrictEnabled: Boolean,
        isStrictRunning: Boolean,
        isAccessibilityReady: Boolean
    ) {
        when {
            isStrictRunning && isAccessibilityReady -> {
                pill.text = "LOCKED"
                pill.setTextColor(getColor(R.color.accent_strict))
                pill.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent_strict_dim))
            }
            isStrictRunning -> {
                pill.text = "CHECK"
                pill.setTextColor(getColor(R.color.accent_amber))
                pill.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent_amber_dim))
            }
            isStrictEnabled && isAccessibilityReady -> {
                pill.text = "READY"
                pill.setTextColor(getColor(R.color.accent_primary))
                pill.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent_primary_dim))
            }
            isStrictEnabled -> {
                pill.text = "SETUP"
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

    private fun renderActionButton(isStrictRunning: Boolean, isNormalRunning: Boolean) {
        val button = binding.btnMainAction
        when {
            isStrictRunning -> {
                button.text = getString(R.string.btn_strict_locked)
                button.isEnabled = false
                button.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent_strict_dim))
                button.setTextColor(getColor(R.color.accent_strict))
                binding.tvStrictEscapeHint.text = "Strict Mode locked — sirf Study Hub open hoga"
                binding.tvStrictEscapeHint.visibility = View.VISIBLE
            }
            isNormalRunning -> {
                button.text = getString(R.string.btn_stop_focus)
                button.isEnabled = true
                button.backgroundTintList = ColorStateList.valueOf(getColor(R.color.surface_elevated))
                button.setTextColor(getColor(R.color.text_primary))
                binding.tvStrictEscapeHint.text = "Normal Focus ON — distracting apps & Shorts blocked"
                binding.tvStrictEscapeHint.visibility = View.VISIBLE
            }
            else -> {
                val showStrictStyle = prefs.strictModeEnabled && prefs.mode != FocusMode.STOPWATCH
                button.text = getString(R.string.btn_start_focus)
                button.isEnabled = true
                val bgColor = if (showStrictStyle) {
                    getColor(R.color.accent_strict)
                } else {
                    getColor(R.color.accent_primary)
                }
                val textColor = if (showStrictStyle) {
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

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    companion object {
        private const val PROGRESS_MAX = 1000

        private const val COLOR_BG = "#0B0F19"
        private const val COLOR_SURFACE = "#131A2B"
        private const val COLOR_ELEVATED = "#1C253B"
        private const val COLOR_BORDER = "#2A3654"
        private const val COLOR_PRIMARY = "#38BDF8"
        private const val COLOR_PRIMARY_DIM = "#16324A"
        private const val COLOR_OK = "#22C55E"
        private const val COLOR_OK_DIM = "#113322"
        private const val COLOR_WARN = "#F59E0B"
        private const val COLOR_WARN_DIM = "#3A280B"
        private const val COLOR_TEXT_PRIMARY = "#E2E8F0"
    }
}

