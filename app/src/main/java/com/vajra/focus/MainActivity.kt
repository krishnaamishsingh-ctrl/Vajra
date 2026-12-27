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
                renderStrictModeChecklist()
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
            renderStrictModeChecklist()
            renderActionButton()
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
        } else 
