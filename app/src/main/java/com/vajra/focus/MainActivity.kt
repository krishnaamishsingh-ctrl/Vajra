package com.vajra.focus

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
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
import com.vajra.focus.service.VajraCallScreeningService
import com.vajra.focus.service.VajraDeviceAdminReceiver
import com.vajra.focus.service.VajraNotificationListener
import com.vajra.focus.ui.AuroraSkyView

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: FocusPreferences
    private lateinit var store: StrictLockStore

    private lateinit var auroraView: AuroraSkyView
    private lateinit var btnStudyHub: TextView
    private lateinit var btnPermissions: TextView
    private lateinit var btnFocusDesk: TextView
    private lateinit var btnScreenTime: TextView

    private val uiHandler = Handler(Looper.getMainLooper())
    private var isReceiverRegistered = false
    private var isUpdatingStrictSwitch = false

    private var isHoldingStrictExit = false
    private var strictHoldStartElapsedMs = 0L
    private var lastHoldFeedbackMs = 0L
    private var strictHoldRunnable: Runnable? = null
    private var pinLockoutRunnable: Runnable? = null
    private var emergencyPinDialog: AlertDialog? = null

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
                    cancelStrictHold(resetLabel = false)
                    dismissPinDialog()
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

        setContentView(wrapWithAuroraAndTopBar(binding.root))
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

    override fun onPause() {
        cancelStrictHold(resetLabel = store.isStrictCurrentlyEnforced())
        super.onPause()
    }

    override fun onStop() {
        cancelStrictHold(resetLabel = false)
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

    override fun onDestroy() {
        cancelStrictHold(resetLabel = false)
        cancelPinLockoutCountdown()
        dismissPinDialog()
        super.onDestroy()
    }

    private fun wrapWithAuroraAndTopBar(mainRoot: View): View {
        clearSolidRootBackground(mainRoot)

        val rootFrame = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor(COLOR_BG))
        }

        auroraView = AuroraSkyView(this)
        rootFrame.addView(
            auroraView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.TRANSPARENT)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(COLOR_SURFACE_GLASS))
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        btnStudyHub = createTopBarButton("Study Hub") {
            startActivity(Intent(this, StudyHubActivity::class.java))
        }
        btnPermissions = createTopBarButton("Shields") {
            startActivity(Intent(this, PermissionsSetupActivity::class.java))
        }

        row1.addView(
            btnStudyHub,
            LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(8) }
        )
        row1.addView(
            btnPermissions,
            LinearLayout.LayoutParams(0, dp(38), 1f)
        )

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        btnFocusDesk = createTopBarButton("Focus Desk") {
            startActivity(Intent(this, FocusDeskActivity::class.java))
        }
        btnScreenTime = createTopBarButton("Screen Time") {
            startActivity(Intent(this, ScreenTimeActivity::class.java))
        }

        row2.addView(
            btnFocusDesk,
            LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(8) }
        )
        row2.addView(
            btnScreenTime,
            LinearLayout.LayoutParams(0, dp(36), 1f)
        )

        topBar.addView(
            row1,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        topBar.addView(
            row2,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        )

        wrapper.addView(
            topBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val divider = View(this).apply {
            setBackgroundColor(Color.parseColor(COLOR_BORDER_AURORA))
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

        rootFrame.addView(
            wrapper,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        return rootFrame
    }

    private fun clearSolidRootBackground(root: View) {
        val bgColor = getColor(R.color.bg_primary)
        val rootBg = root.background
        if (rootBg is ColorDrawable && rootBg.color == bgColor) {
            root.background = null
        }
        if (root is ScrollView && root.childCount > 0) {
            val child = root.getChildAt(0)
            val childBg = child.background
            if (childBg is ColorDrawable && childBg.color == bgColor) {
                child.background = null
            }
        }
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
            ColorStateList.valueOf(Color.parseColor("#332DD4BF")),
            shape,
            shape
        )
        button.setTextColor(Color.parseColor(textHex))
    }
    @SuppressLint("ClickableViewAccessibility")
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

        binding.btnMainAction.setOnTouchListener { view, event ->
            if (!store.isStrictCurrentlyEnforced()) {
                if (isHoldingStrictExit) cancelStrictHold(resetLabel = false)
                return@setOnTouchListener false
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                    startStrictHold(view)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    view.parent?.requestDisallowInterceptTouchEvent(false)
                    val wasHolding = isHoldingStrictExit
                    cancelStrictHold(resetLabel = true)
                    if (wasHolding) {
                        lastHoldFeedbackMs = SystemClock.elapsedRealtime()
                        Toast.makeText(
                            this,
                            "Exit ke liye 5 second dabakar rakho",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    view.parent?.requestDisallowInterceptTouchEvent(false)
                    cancelStrictHold(resetLabel = true)
                    true
                }
                else -> true
            }
        }

        binding.btnMainAction.setOnClickListener {
            when {
                store.isStrictCurrentlyEnforced() -> {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastHoldFeedbackMs > 600L) {
                        Toast.makeText(
                            this,
                            "Exit ke liye button 5 second dabakar rakho",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                isNormalSessionRunning() -> stopFocusSessionService()
                else -> requestPermissionAndStartSession()
            }
        }
    }

    private fun startStrictHold(view: View) {
        cancelStrictHold(resetLabel = false)
        isHoldingStrictExit = true
        strictHoldStartElapsedMs = SystemClock.elapsedRealtime()
        binding.btnMainAction.isPressed = true
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)

        val tick = object : Runnable {
            override fun run() {
                if (!isHoldingStrictExit) return
                if (!store.isStrictCurrentlyEnforced()) {
                    cancelStrictHold(resetLabel = false)
                    renderUi()
                    return
                }
                val elapsed = SystemClock.elapsedRealtime() - strictHoldStartElapsedMs
                val remaining = StrictLockStore.STRICT_EXIT_HOLD_MS - elapsed
                if (remaining <= 0L) {
                    cancelStrictHold(resetLabel = true)
                    binding.btnMainAction.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    lastHoldFeedbackMs = SystemClock.elapsedRealtime()
                    showEmergencyExitPinDialog()
                    return
                }
                val secs = ((remaining + 99L) / 100L) / 10.0
                binding.btnMainAction.text = String.format(java.util.Locale.US, "Hold %.1fs to Exit", secs)
                uiHandler.postDelayed(this, HOLD_TICK_INTERVAL_MS)
            }
        }
        strictHoldRunnable = tick
        uiHandler.post(tick)
    }

    private fun cancelStrictHold(resetLabel: Boolean) {
        strictHoldRunnable?.let { uiHandler.removeCallbacks(it) }
        strictHoldRunnable = null
        isHoldingStrictExit = false
        if (::binding.isInitialized) {
            binding.btnMainAction.isPressed = false
            if (resetLabel && store.isStrictCurrentlyEnforced()) {
                binding.btnMainAction.text = STRICT_EXIT_BUTTON_LABEL
            }
        }
    }

    private fun showEmergencyExitPinDialog() {
        if (isFinishing || isDestroyed || !store.isStrictCurrentlyEnforced()) return
        dismissPinDialog()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(4))
        }

        val descView = TextView(this).apply {
            text = "Strict Mode band karne ke liye Emergency Exit PIN enter karo."
            setTextColor(Color.parseColor(COLOR_TEXT_SECONDARY))
            textSize = 13f
        }
        container.addView(descView)

        val inputPin = EditText(this).apply {
            hint = "Enter PIN"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(InputFilter.LengthFilter(8))
            setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
            setHintTextColor(Color.parseColor(COLOR_TEXT_SECONDARY))
            textSize = 18f
            gravity = Gravity.CENTER
        }
        container.addView(
            inputPin,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        )

        val errorView = TextView(this).apply {
            setTextColor(Color.parseColor(COLOR_STRICT))
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            visibility = View.GONE
        }
        container.addView(
            errorView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        )

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Emergency Exit")
            .setView(container)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Unlock", null)
            .create()

        dialog.setOnDismissListener {
            cancelPinLockoutCountdown()
            if (emergencyPinDialog === dialog) {
                emergencyPinDialog = null
            }
        }

        dialog.setOnShowListener {
            val unlockBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            updatePinLockoutUi(inputPin, errorView, unlockBtn)

            unlockBtn.setOnClickListener {
                if (!store.isStrictCurrentlyEnforced()) {
                    dialog.dismiss()
                    renderUi()
                    return@setOnClickListener
                }
                if (store.isPinLockedOut()) {
                    updatePinLockoutUi(inputPin, errorView, unlockBtn)
                    return@setOnClickListener
                }
                val entered = inputPin.text?.toString()?.trim().orEmpty()
                if (entered.isEmpty()) {
                    errorView.text = "Pehle PIN enter karo"
                    errorView.visibility = View.VISIBLE
                    return@setOnClickListener
                }
                if (store.clearStrictModeWithPin(entered)) {
                    dialog.dismiss()
                    stopSessionAfterStrictUnlock()
                    Toast.makeText(
                        this@MainActivity,
                        "Strict Mode unlock ho gaya",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    inputPin.text?.clear()
                    if (store.isPinLockedOut()) {
                        updatePinLockoutUi(inputPin, errorView, unlockBtn)
                    } else {
                        val left = store.getRemainingPinAttempts()
                        errorView.text = "Galat PIN! $left attempts bache hain."
                        errorView.visibility = View.VISIBLE
                    }
                }
            }
        }

        emergencyPinDialog = dialog
        dialog.show()
    }

    private fun updatePinLockoutUi(
        inputPin: EditText,
        errorView: TextView,
        unlockBtn: View
    ) {
        cancelPinLockoutCountdown()
        val remainingMs = store.getPinLockoutRemainingMs()
        if (remainingMs <= 0L) {
            inputPin.isEnabled = true
            unlockBtn.isEnabled = true
            errorView.visibility = View.GONE
            return
        }

        inputPin.isEnabled = false
        unlockBtn.isEnabled = false
        errorView.visibility = View.VISIBLE

        val tick = object : Runnable {
            override fun run() {
                val leftMs = store.getPinLockoutRemainingMs()
                if (leftMs <= 0L) {
                    inputPin.isEnabled = true
                    unlockBtn.isEnabled = true
                    errorView.visibility = View.GONE
                    pinLockoutRunnable = null
                    return
                }
                val secs = (leftMs + 999L) / 1000L
                errorView.text = "5 galat tries! ${secs}s baad dobara try karo."
                uiHandler.postDelayed(this, 1000L)
            }
        }
        pinLockoutRunnable = tick
        uiHandler.post(tick)
    }

    private fun cancelPinLockoutCountdown() {
        pinLockoutRunnable?.let { uiHandler.removeCallbacks(it) }
        pinLockoutRunnable = null
    }

    private fun dismissPinDialog() {
        cancelPinLockoutCountdown()
        try {
            emergencyPinDialog?.dismiss()
        } catch (_: IllegalArgumentException) {
            // Window already detached.
        }
        emergencyPinDialog = null
    }
    private fun stopSessionAfterStrictUnlock() {
        store.clearStrictMode()
        store.isNormalFocusActive = false
        val intent = Intent(this, FocusTimerService::class.java).apply {
            action = FocusTimerService.ACTION_STOP
        }
        try {
            startService(intent)
        } catch (_: RuntimeException) {
            // Ignore if service is not running.
        }
        prefs.stopSession()
        renderUi()
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (store.isStrictCurrentlyEnforced()) {
                    Toast.makeText(
                        this@MainActivity,
                        "Strict Mode active — Study Hub ya Focus Desk kholo, ya 5s hold karo",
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
        try {
            startService(intent)
        } catch (_: RuntimeException) {
            // Ignore if service is not running.
        }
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

        styleTopBarButton(
            button = btnFocusDesk,
            fillHex = COLOR_CYAN_DIM,
            textHex = COLOR_CYAN,
            strokeHex = COLOR_CYAN
        )

        val usageOn = ScreenTimeActivity.isUsageAccessGranted(this)
        btnScreenTime.text = if (usageOn) "Screen Time" else "Screen Time (!)"
        if (usageOn) {
            styleTopBarButton(
                button = btnScreenTime,
                fillHex = COLOR_OK_DIM,
                textHex = COLOR_OK,
                strokeHex = COLOR_OK
            )
        } else {
            styleTopBarButton(
                button = btnScreenTime,
                fillHex = COLOR_WARN_DIM,
                textHex = COLOR_WARN,
                strokeHex = COLOR_WARN
            )
        }

        val accOn = PermissionsSetupActivity.isAccessibilityEnabled(this)
        val notifOn = VajraNotificationListener.isPermissionGranted(this)
        val adminOn = VajraDeviceAdminReceiver.isAdminActive(this)
        val callSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val callRoleOn = callSupported && VajraCallScreeningService.isCallScreeningRoleHeld(this)
        val contactsOn = PermissionsSetupActivity.isContactsGranted(this)
        val postNotifOn = PermissionsSetupActivity.isPostNotificationsGranted(this)
        val batOn = PermissionsSetupActivity.isBatteryUnrestricted(this)
        val coreReady = accOn && notifOn && adminOn && postNotifOn && batOn
        val callReady = !callSupported || !store.blockIncomingCalls || (callRoleOn && contactsOn)
        val activeCount = listOf(accOn, notifOn, adminOn, postNotifOn, batOn).count { it } +
            if (callSupported) listOf(callRoleOn, contactsOn).count { it } else 0
        val totalCount = if (callSupported) 7 else 5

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
            coreReady && callReady -> {
                btnPermissions.text = if (isStrictRunning) "Shields Locked" else "Shields ($activeCount/$totalCount)"
                styleTopBarButton(
                    button = btnPermissions,
                    fillHex = COLOR_OK_DIM,
                    textHex = COLOR_OK,
                    strokeHex = COLOR_OK
                )
            }
            else -> {
                btnPermissions.text = "Shields ($activeCount/$totalCount)"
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
                button.isEnabled = true
                if (!isHoldingStrictExit) {
                    button.text = STRICT_EXIT_BUTTON_LABEL
                }
                button.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent_strict_dim))
                button.setTextColor(getColor(R.color.accent_strict))
                binding.tvStrictEscapeHint.text = "Study Hub & Desk open • Exit: 5s hold + PIN"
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
        private const val HOLD_TICK_INTERVAL_MS = 100L
        private const val STRICT_EXIT_BUTTON_LABEL = "Hold 5s: Emergency Exit"

        private const val COLOR_BG = "#050B14"
        private const val COLOR_SURFACE_GLASS = "#B3091B29"
        private const val COLOR_ELEVATED = "#112736"
        private const val COLOR_BORDER = "#1F4A59"
        private const val COLOR_BORDER_AURORA = "#4D2DD4BF"
        private const val COLOR_PRIMARY = "#2DD4BF"
        private const val COLOR_PRIMARY_DIM = "#262DD4BF"
        private const val COLOR_CYAN = "#22D3EE"
        private const val COLOR_CYAN_DIM = "#2622D3EE"
        private const val COLOR_OK = "#10B981"
        private const val COLOR_OK_DIM = "#2610B981"
        private const val COLOR_WARN = "#F59E0B"
        private const val COLOR_WARN_DIM = "#26F59E0B"
        private const val COLOR_STRICT = "#EF4444"
        private const val COLOR_TEXT_PRIMARY = "#F0FDFA"
        private const val COLOR_TEXT_SECONDARY = "#99B8C2"
    }
}
