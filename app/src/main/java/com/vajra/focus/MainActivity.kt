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
import com.vajra.focus.data.FactsBank
import com.vajra.focus.data.FocusMode
import com.vajra.focus.data.FocusPreferences
import com.vajra.focus.data.LeaderboardStore
import com.vajra.focus.data.PomodoroRound
import com.vajra.focus.data.ProfileStore
import com.vajra.focus.data.StrictLockStore
import com.vajra.focus.databinding.ActivityMainBinding
import com.vajra.focus.service.FocusTimerService
import com.vajra.focus.service.VajraCallScreeningService
import com.vajra.focus.service.VajraDeviceAdminReceiver
import com.vajra.focus.service.VajraNotificationListener
import com.vajra.focus.ui.AuroraSkyView
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: FocusPreferences
    private lateinit var store: StrictLockStore
    private lateinit var profileStore: ProfileStore
    private lateinit var leaderboardStore: LeaderboardStore

    private lateinit var auroraView: AuroraSkyView
    private lateinit var btnStudyHub: TextView
    private lateinit var btnPermissions: TextView
    private lateinit var btnFocusDesk: TextView
    private lateinit var btnScreenTime: TextView
    private lateinit var btnProfile: TextView
    private lateinit var btnLeaderboard: TextView
    private lateinit var btnStopwatchPage: TextView
    private lateinit var btnFactBreakStrip: TextView

    private lateinit var factBreakOverlay: FrameLayout
    private lateinit var tvBreakBadge: TextView
    private lateinit var tvBreakCountdown: TextView
    private lateinit var tvBreakFact: TextView
    private lateinit var btnBreakNextFact: TextView
    private lateinit var btnBreakResume: TextView

    private var hiddenExitTitleView: TextView? = null
    private val uiHandler = Handler(Looper.getMainLooper())
    private var isReceiverRegistered = false
    private var isUpdatingStrictSwitch = false

    private var isHoldingStrictExit = false
    private var strictHoldStartElapsedMs = 0L
    private var strictHoldRunnable: Runnable? = null
    private var pinLockoutRunnable: Runnable? = null
    private var emergencyPinDialog: AlertDialog? = null

    private var currentFactIndex = -1
    private var factBreakActive = false
    private var factBreakEndsElapsedMs = 0L
    private var factBreakRunnable: Runnable? = null
    private var lastAutoBreakMarkMs = 0L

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
                    cancelStrictHold()
                    dismissPinDialog()
                    dismissFactBreakOverlay()
                    lastAutoBreakMarkMs = 0L
                    store.isStrictCurrentlyEnforced()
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
        prefs = FocusPreferences(this)
        store = StrictLockStore(this)
        profileStore = ProfileStore(this)
        leaderboardStore = LeaderboardStore(this)

        if (!profileStore.isSetupComplete && !store.isStrictCurrentlyEnforced()) {
            startActivity(
                Intent(this, OnboardingProfileActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
            )
            finish()
            return
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        window.statusBarColor = Color.parseColor(COLOR_BG)
        window.navigationBarColor = Color.parseColor(COLOR_BG)

        setContentView(wrapWithAuroraAndTopBar(binding.root))
        setupHiddenExitOnTitle(binding.root)
        setupListeners()
        setupBackNavigation()
        renderUi()
    }

    override fun onStart() {
        super.onStart()
        if (!::binding.isInitialized) return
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
        leaderboardStore.ensureDayRollover()
        syncServiceIfStrictActive()
        renderUi()
    }

    override fun onResume() {
        super.onResume()
        if (!::binding.isInitialized) return
        leaderboardStore.ensureDayRollover()
        if (factBreakActive) {
            updateFactBreakUi()
            if (factBreakActive) startFactBreakTick()
        }
        renderUi()
    }

    override fun onPause() {
        cancelStrictHold()
        cancelFactBreakTick()
        super.onPause()
    }

    override fun onStop() {
        cancelStrictHold()
        cancelFactBreakTick()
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
        cancelStrictHold()
        cancelPinLockoutCountdown()
        cancelFactBreakTick()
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

        // Fallback title only if activity_main.xml has no "Vajra" TextView
        if (findVajraTitleView(mainRoot) == null) {
            hiddenExitTitleView = TextView(this).apply {
                text = "Vajra"
                textSize = 18f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, dp(8))
            }
            topBar.addView(
                hiddenExitTitleView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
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
        row1.addView(btnStudyHub, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(8) })
        row1.addView(btnPermissions, LinearLayout.LayoutParams(0, dp(38), 1f))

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
        row2.addView(btnFocusDesk, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(8) })
        row2.addView(btnScreenTime, LinearLayout.LayoutParams(0, dp(36), 1f))

        val row3 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        btnProfile = createTopBarButton("Profile") {
            startActivity(Intent(this, ProfileActivity::class.java))
        }
        btnLeaderboard = createTopBarButton("Leaderboard") {
            startActivity(Intent(this, LeaderboardActivity::class.java))
        }
        btnStopwatchPage = createTopBarButton("Stopwatch") {
            startActivity(Intent(this, StopwatchActivity::class.java))
        }
        row3.addView(btnProfile, LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(6) })
        row3.addView(btnLeaderboard, LinearLayout.LayoutParams(0, dp(34), 1.15f).apply { marginEnd = dp(6) })
        row3.addView(btnStopwatchPage, LinearLayout.LayoutParams(0, dp(34), 1f))

        topBar.addView(row1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        topBar.addView(row2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(7) })
        topBar.addView(row3, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(7) })

        wrapper.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        wrapper.addView(View(this).apply { setBackgroundColor(Color.parseColor(COLOR_BORDER_AURORA)) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))

        btnFactBreakStrip = TextView(this).apply {
            visibility = View.GONE
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(COLOR_EMERALD))
            gravity = Gravity.CENTER
            background = makeCardDrawable("#B80C2229", "#556EE7B7", 10)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            setOnClickListener { startFactBreak() }
        }
        wrapper.addView(
            btnFactBreakStrip,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(12), dp(8), dp(12), dp(2))
            }
        )

        wrapper.addView(mainRoot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        rootFrame.addView(wrapper, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        factBreakOverlay = buildFactBreakOverlay()
        rootFrame.addView(factBreakOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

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
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            isSingleLine = true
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

    private fun findVajraTitleView(root: View): TextView? {
        return findExactTitle(root) ?: findContainsTitle(root)
    }

    private fun findExactTitle(root: View): TextView? {
        if (root is TextView) {
            val label = root.text?.toString()?.trim().orEmpty()
            if (label.equals("vajra", ignoreCase = true)) return root
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findExactTitle(root.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    private fun findContainsTitle(root: View): TextView? {
        if (root is TextView) {
            val label = root.text?.toString()?.trim().orEmpty()
            if (label.contains("vajra", ignoreCase = true) &&
                root.id != binding.btnMainAction.id &&
                root.id != binding.tvStrictEscapeHint.id
            ) {
                return root
            }
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findContainsTitle(root.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    // Silent hidden 5-second hold on the "Vajra" title (no countdown or hint shown)
    @SuppressLint("ClickableViewAccessibility")
    private fun setupHiddenExitOnTitle(mainRoot: View) {
        val target = hiddenExitTitleView ?: findVajraTitleView(mainRoot) ?: return
        hiddenExitTitleView = target
        target.isClickable = true
        target.isLongClickable = false
        target.setOnTouchListener { view, event ->
            if (!store.isStrictCurrentlyEnforced()) {
                if (isHoldingStrictExit) cancelStrictHold()
                return@setOnTouchListener false
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                    startStrictHold(view)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.parent?.requestDisallowInterceptTouchEvent(false)
                    cancelStrictHold()
                    true
                }
                else -> true
            }
        }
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
                        if (profileStore.isHinglish) "Strict Mode sirf Timer aur Pomodoro mein chalta hai" else "Strict Mode works only with Timer or Pomodoro",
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
                    if (profileStore.isHinglish) "Stopwatch mein Strict Mode nahi lag sakta — Timer ya Pomodoro chuno" else "Strict Mode cannot run with Stopwatch — choose Timer or Pomodoro",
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
                        if (profileStore.isHinglish) "Strict Mode lock hai" else "Strict Mode is locked",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                isNormalSessionRunning() -> stopFocusSessionService()
                else -> requestPermissionAndStartSession()
            }
        }
    }

    private fun startStrictHold(view: View) {
        cancelStrictHold()
        isHoldingStrictExit = true
        strictHoldStartElapsedMs = SystemClock.elapsedRealtime()

        val tick = object : Runnable {
            override fun run() {
                if (!isHoldingStrictExit) return
                if (!store.isStrictCurrentlyEnforced()) {
                    cancelStrictHold()
                    renderUi()
                    return
                }
                val elapsed = SystemClock.elapsedRealtime() - strictHoldStartElapsedMs
                if (elapsed >= StrictLockStore.STRICT_EXIT_HOLD_MS) {
                    cancelStrictHold()
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    showEmergencyExitPinDialog()
                    return
                }
                uiHandler.postDelayed(this, HOLD_TICK_INTERVAL_MS)
            }
        }
        strictHoldRunnable = tick
        uiHandler.post(tick)
    }

    private fun cancelStrictHold() {
        strictHoldRunnable?.let { uiHandler.removeCallbacks(it) }
        strictHoldRunnable = null
        isHoldingStrictExit = false
    }

    private fun showEmergencyExitPinDialog() {
        if (isFinishing || isDestroyed || !store.isStrictCurrentlyEnforced()) return
        dismissPinDialog()
        val isHinglish = profileStore.isHinglish

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(8))
        }

        container.addView(TextView(this).apply {
            text = "Emergency Exit"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
        })

        container.addView(TextView(this).apply {
            text = if (isHinglish) {
                "Strict Mode band karne ke liye PIN enter karo."
            } else {
                "Enter your PIN to end Strict Mode."
            }
            setTextColor(Color.parseColor(COLOR_TEXT_SECONDARY))
            textSize = 12.5f
            setPadding(0, dp(4), 0, 0)
        })

        val inputPin = EditText(this).apply {
            hint = "Enter PIN"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(InputFilter.LengthFilter(8))
            setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
            setHintTextColor(Color.parseColor("#64748B"))
            background = makeCardDrawable("#AA07131E", "#5522D3EE", 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            textSize = 18f
            gravity = Gravity.CENTER
        }
        container.addView(inputPin, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })

        val errorView = TextView(this).apply {
            setTextColor(Color.parseColor("#FCA5A5"))
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            visibility = View.GONE
        }
        container.addView(errorView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        // Interesting Facts lockout card (shown on 5, 10, 15... wrong attempts — no quizzes)
        val factCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = makeCardDrawable("#B80C2229", "#5522D3EE", 14)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        factCard.addView(TextView(this).apply {
            text = "INTERESTING FACT • NO QUIZ"
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(COLOR_CYAN))
        })
        val tvLockoutFact = TextView(this).apply {
            textSize = 13f
            setLineSpacing(dp(2).toFloat(), 1f)
            setTextColor(Color.parseColor("#E2EFF5"))
            setPadding(0, dp(6), 0, dp(8))
        }
        factCard.addView(tvLockoutFact)
        val btnNextLockoutFact = TextView(this).apply {
            text = if (isHinglish) "Agla Fact" else "Next Fact"
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(COLOR_CYAN))
            gravity = Gravity.CENTER
            background = makeCardDrawable("#880A1722", "#5522D3EE", 9)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            setOnClickListener {
                val next = FactsBank.nextFact(currentFactIndex, profileStore.isHinglish)
                currentFactIndex = next.first
                tvLockoutFact.text = next.second
            }
        }
        factCard.addView(btnNextLockoutFact)
        container.addView(factCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(container)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Unlock", null)
            .create()

        dialog.setOnDismissListener {
            cancelPinLockoutCountdown()
            if (emergencyPinDialog === dialog) emergencyPinDialog = null
        }

        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(makeCardDrawable("#F20B1C28", "#6622D3EE", 20))
            val unlockBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val cancelBtn = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            cancelBtn.setTextColor(Color.parseColor(COLOR_TEXT_SECONDARY))
            unlockBtn.setTextColor(Color.parseColor(COLOR_EMERALD))

            updatePinLockoutUi(inputPin, errorView, factCard, tvLockoutFact, unlockBtn, pickFreshFact = store.isPinLockedOut())

            unlockBtn.setOnClickListener {
                if (!store.isStrictCurrentlyEnforced()) {
                    dialog.dismiss()
                    renderUi()
                    return@setOnClickListener
                }
                if (store.isPinLockedOut()) {
                    updatePinLockoutUi(inputPin, errorView, factCard, tvLockoutFact, unlockBtn, pickFreshFact = false)
                    return@setOnClickListener
                }
                val entered = inputPin.text?.toString()?.trim().orEmpty()
                if (entered.isEmpty()) {
                    errorView.text = if (isHinglish) "Pehle PIN enter karo" else "Please enter your PIN"
                    errorView.visibility = View.VISIBLE
                    return@setOnClickListener
                }
                if (store.clearStrictModeWithPin(entered)) {
                    dialog.dismiss()
                    stopSessionAfterStrictUnlock()
                    Toast.makeText(
                        this@MainActivity,
                        if (isHinglish) "Strict Mode unlock ho gaya" else "Strict Mode unlocked",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    inputPin.text?.clear()
                    if (store.isPinLockedOut()) {
                        updatePinLockoutUi(inputPin, errorView, factCard, tvLockoutFact, unlockBtn, pickFreshFact = true)
                    } else {
                        val left = store.getRemainingPinAttempts()
                        errorView.text = if (isHinglish) "Galat PIN! $left attempts bache hain." else "Wrong PIN! $left attempts left."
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
        factCard: View,
        tvLockoutFact: TextView,
        unlockBtn: TextView,
        pickFreshFact: Boolean
    ) {
        cancelPinLockoutCountdown()
        val remainingMs = store.getPinLockoutRemainingMs()
        if (remainingMs <= 0L) {
            inputPin.isEnabled = true
            unlockBtn.isEnabled = true
            unlockBtn.setTextColor(Color.parseColor(COLOR_EMERALD))
            errorView.visibility = View.GONE
            factCard.visibility = View.GONE
            return
        }

        if (pickFreshFact || tvLockoutFact.text.isNullOrBlank()) {
            val picked = FactsBank.randomFact(profileStore.isHinglish, currentFactIndex)
            currentFactIndex = picked.first
            tvLockoutFact.text = picked.second
        }

        inputPin.isEnabled = false
        unlockBtn.isEnabled = false
        unlockBtn.setTextColor(Color.parseColor("#475569"))
        errorView.visibility = View.VISIBLE
        factCard.visibility = View.VISIBLE

        val tick = object : Runnable {
            override fun run() {
                val leftMs = store.getPinLockoutRemainingMs()
                if (leftMs <= 0L) {
                    inputPin.isEnabled = true
                    unlockBtn.isEnabled = true
                    unlockBtn.setTextColor(Color.parseColor(COLOR_EMERALD))
                    errorView.visibility = View.GONE
                    factCard.visibility = View.GONE
                    pinLockoutRunnable = null
                    return
                }
                val secs = (leftMs + 999L) / 1000L
                val stage = store.getLastPinLockoutStage().coerceAtLeast(5)
                errorView.text = if (profileStore.isHinglish) {
                    "$stage galat tries! ${secs}s baad dobara try karo."
                } else {
                    "$stage wrong attempts! Try again in ${secs}s."
                }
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

    private fun buildFactBreakOverlay(): FrameLayout {
        val overlay = FrameLayout(this).apply {
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setBackgroundColor(Color.parseColor("#DC030811"))
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = makeCardDrawable("#F20B1C28", "#8822D3EE", 22)
            setPadding(dp(20), dp(22), dp(20), dp(20))
        }

        tvBreakBadge = TextView(this).apply {
            text = "30s FACT BREAK • NO QUIZ"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(COLOR_CYAN))
            background = makeCardDrawable("#26122B36", "#5522D3EE", 10)
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        card.addView(tvBreakBadge)

        tvBreakCountdown = TextView(this).apply {
            text = "30s"
            textSize = 44f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(Color.parseColor(COLOR_EMERALD))
            setPadding(0, dp(12), 0, dp(12))
        }
        card.addView(tvBreakCountdown)

        tvBreakFact = TextView(this).apply {
            textSize = 14.5f
            gravity = Gravity.CENTER
            setLineSpacing(dp(3).toFloat(), 1f)
            setTextColor(Color.parseColor("#E2EFF5"))
            background = makeCardDrawable("#8807131E", "#332DD4BF", 14)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        card.addView(tvBreakFact, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(16) })

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnBreakNextFact = TextView(this).apply {
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(COLOR_CYAN))
            gravity = Gravity.CENTER
            background = makeCardDrawable("#880A1722", "#5522D3EE", 12)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener {
                val next = FactsBank.nextFact(currentFactIndex, profileStore.isHinglish)
                currentFactIndex = next.first
                tvBreakFact.text = next.second
            }
        }
        btnBreakResume = TextView(this).apply {
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#041318"))
            gravity = Gravity.CENTER
            background = makeGradientDrawable(COLOR_PRIMARY, COLOR_CYAN, 12)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { dismissFactBreakOverlay() }
        }
        btnRow.addView(btnBreakNextFact, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        btnRow.addView(btnBreakResume, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(btnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        overlay.addView(
            card,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
                leftMargin = dp(22)
                rightMargin = dp(22)
            }
        )
        return overlay
    }

    private fun startFactBreak() {
        if (isFinishing || isDestroyed) return
        val isHinglish = profileStore.isHinglish
        val picked = FactsBank.randomFact(isHinglish, currentFactIndex)
        currentFactIndex = picked.first
        tvBreakFact.text = picked.second
        btnBreakNextFact.text = if (isHinglish) "Agla Fact" else "Next Fact"
        btnBreakResume.text = if (isHinglish) "Wapas Padho" else "Resume"
        factBreakActive = true
        factBreakEndsElapsedMs = SystemClock.elapsedRealtime() + FACT_BREAK_DURATION_MS
        lastAutoBreakMarkMs = SystemClock.elapsedRealtime()
        factBreakOverlay.visibility = View.VISIBLE
        btnFactBreakStrip.visibility = View.GONE
        updateFactBreakUi()
        startFactBreakTick()
    }

    private fun startFactBreakTick() {
        cancelFactBreakTick()
        val tick = object : Runnable {
            override fun run() {
                if (!factBreakActive) return
                updateFactBreakUi()
                if (factBreakActive) uiHandler.postDelayed(this, 250L)
            }
        }
        factBreakRunnable = tick
        uiHandler.postDelayed(tick, 250L)
    }

    private fun updateFactBreakUi() {
        val remMs = (factBreakEndsElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        if (remMs <= 0L) {
            dismissFactBreakOverlay()
            return
        }
        tvBreakCountdown.text = "${((remMs + 999L) / 1000L).toInt()}s"
    }

    private fun dismissFactBreakOverlay() {
        factBreakActive = false
        cancelFactBreakTick()
        lastAutoBreakMarkMs = SystemClock.elapsedRealtime()
        if (::factBreakOverlay.isInitialized) {
            factBreakOverlay.visibility = View.GONE
        }
    }

    private fun cancelFactBreakTick() {
        factBreakRunnable?.let { uiHandler.removeCallbacks(it) }
        factBreakRunnable = null
    }

    private fun checkAutoFactBreak(isRunning: Boolean) {
        if (!isRunning) {
            lastAutoBreakMarkMs = 0L
            return
        }
        if (!profileStore.autoBreakEnabled || factBreakActive || emergencyPinDialog?.isShowing == true) return
        val now = SystemClock.elapsedRealtime()
        if (lastAutoBreakMarkMs <= 0L || now < lastAutoBreakMarkMs) {
            lastAutoBreakMarkMs = now
            return
        }
        if (now - lastAutoBreakMarkMs >= AUTO_BREAK_INTERVAL_MS) {
            startFactBreak()
        }
    }

    private fun stopSessionAfterStrictUnlock() {
        store.clearStrictMode()
        store.isNormalFocusActive = false
        dismissFactBreakOverlay()
        lastAutoBreakMarkMs = 0L
        val intent = Intent(this, FocusTimerService::class.java).apply { action = FocusTimerService.ACTION_STOP }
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
                if (factBreakActive) {
                    dismissFactBreakOverlay()
                    return
                }
                if (store.isStrictCurrentlyEnforced()) {
                    Toast.makeText(
                        this@MainActivity,
                        if (profileStore.isHinglish) "Strict Mode active — Study Hub ya Focus Desk kholo" else "Strict Mode active — open Study Hub or Focus Desk",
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
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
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
                .setMessage("Asli Strict Mode lock (apps, Chrome, Shorts, Quick Settings aur Settings block) ke liye pehle Shields mein jaakar Vajra Accessibility ON karo.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open Shields") { _, _ -> startActivity(Intent(this, PermissionsSetupActivity::class.java)) }
                .show()
            return
        }
        val minutesText = FocusTimerService.formatClockSeconds(prefs.getSelectedDurationMs() / 1000L)
        MaterialAlertDialogBuilder(this)
            .setTitle("Strict Mode Lock Start karein?")
            .setMessage("Time: $minutesText\nTimer khatam hone se pehle app exit, Chrome, YouTube app, Quick Settings aur Settings band rahenge. Sirf upar 'Study Hub' ke saved lectures/websites open honge.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Lock & Start") { _, _ -> startFocusSessionService(strict = true) }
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
            if (prefs.mode == FocusMode.STOPWATCH) prefs.strictModeEnabled = false
            store.clearStrictMode()
            prefs.startSession()
            store.isNormalFocusActive = true
        }
        lastAutoBreakMarkMs = SystemClock.elapsedRealtime()
        if (store.blockNotifications) VajraNotificationListener.clearActiveNow()
        val intent = Intent(this, FocusTimerService::class.java).apply { action = FocusTimerService.ACTION_START }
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
        dismissFactBreakOverlay()
        lastAutoBreakMarkMs = 0L
        val intent = Intent(this, FocusTimerService::class.java).apply { action = FocusTimerService.ACTION_STOP }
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
        val intent = Intent(this, FocusTimerService::class.java).apply { action = FocusTimerService.ACTION_START }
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

    private fun isNormalSessionRunning(): Boolean =
        !store.isStrictCurrentlyEnforced() && prefs.isRunning && !prefs.isStrictSessionActive

    private fun isAnySessionRunning(): Boolean = syncExpiredState() || isNormalSessionRunning()
    private fun renderUi() {
        val isStrictRunning = syncExpiredState()
        val isNormalRunning = !isStrictRunning && prefs.isRunning && !prefs.isStrictSessionActive
        val isRunning = isStrictRunning || isNormalRunning

        btnFactBreakStrip.visibility = if (isRunning && !factBreakActive) View.VISIBLE else View.GONE
        btnFactBreakStrip.text = if (profileStore.isHinglish) "30s Fact Break Lo" else "Take 30s Fact Break"
        checkAutoFactBreak(isRunning)

        renderTopBarStatus(isStrictRunning)
        renderStatusBadge(isStrictRunning, isNormalRunning)
        renderModeSelector(isRunning)
        renderPresetsAndPomodoroLabel(isRunning, isStrictRunning)
        renderClockAndProgress(isStrictRunning, isNormalRunning)
        renderStrictModeChecklist(isRunning, isStrictRunning)
        renderActionButton(isStrictRunning, isNormalRunning)
    }

    private fun renderTopBarStatus(isStrictRunning: Boolean) {
        val totalSaved = store.getAllowedChannels().size + store.getAllowedVideoUrls().size + store.getAllowedWebsites().size
        btnStudyHub.text = if (totalSaved > 0) "Study Hub ($totalSaved)" else "Study Hub"
        styleTopBarButton(btnStudyHub, COLOR_PRIMARY_DIM, COLOR_PRIMARY, COLOR_PRIMARY)
        styleTopBarButton(btnFocusDesk, COLOR_CYAN_DIM, COLOR_CYAN, COLOR_CYAN)
        styleTopBarButton(btnProfile, COLOR_ELEVATED, COLOR_TEXT_PRIMARY, COLOR_BORDER_AURORA)
        styleTopBarButton(btnLeaderboard, COLOR_CYAN_DIM, COLOR_EMERALD, COLOR_CYAN)
        styleTopBarButton(btnStopwatchPage, COLOR_ELEVATED, COLOR_PRIMARY, COLOR_BORDER)

        val usageOn = ScreenTimeActivity.isUsageAccessGranted(this)
        btnScreenTime.text = if (usageOn) "Screen Time" else "Screen Time (!)"
        if (usageOn) {
            styleTopBarButton(btnScreenTime, COLOR_OK_DIM, COLOR_OK, COLOR_OK)
        } else {
            styleTopBarButton(btnScreenTime, COLOR_WARN_DIM, COLOR_WARN, COLOR_WARN)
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
                styleTopBarButton(btnPermissions, COLOR_WARN_DIM, COLOR_WARN, COLOR_WARN)
            }
            coreReady && callReady -> {
                btnPermissions.text = if (isStrictRunning) "Shields Locked" else "Shields ($activeCount/$totalCount)"
                styleTopBarButton(btnPermissions, COLOR_OK_DIM, COLOR_OK, COLOR_OK)
            }
            else -> {
                btnPermissions.text = "Shields ($activeCount/$totalCount)"
                styleTopBarButton(btnPermissions, COLOR_ELEVATED, COLOR_TEXT_PRIMARY, COLOR_BORDER)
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
        binding.layoutPresets.visibility = if (currentMode == FocusMode.TIMER) View.VISIBLE else View.GONE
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
        val indicatorColor = if (isStrictRunning) getColor(R.color.accent_strict) else getColor(R.color.accent_primary)
        binding.progressTimer.setIndicatorColor(indicatorColor)

        if (isStrictRunning) {
            val remainingMs = store.getRemainingMillis()
            val totalMs = prefs.targetDurationMs.coerceAtLeast(remainingMs).coerceAtLeast(1L)
            binding.tvTimerDisplay.text = FocusTimerService.formatClockSeconds((remainingMs + 999L) / 1000L)
            val elapsed = (totalMs - remainingMs).coerceIn(0L, totalMs)
            binding.progressTimer.setProgressCompat(((elapsed * PROGRESS_MAX) / totalMs).toInt(), false)
            return
        }
        if (prefs.mode == FocusMode.STOPWATCH) {
            val elapsedSeconds = (if (isNormalRunning) prefs.getStopwatchElapsedMs(now) else 0L) / 1000L
            binding.tvTimerDisplay.text = FocusTimerService.formatClockSeconds(elapsedSeconds)
            val cycleProgress = if (isNormalRunning) (((elapsedSeconds % 60L) * PROGRESS_MAX) / 60L).toInt() else 0
            binding.progressTimer.setProgressCompat(cycleProgress, false)
            return
        }
        val totalMs = (if (isNormalRunning) prefs.targetDurationMs else prefs.getSelectedDurationMs()).coerceAtLeast(1L)
        val remainingMs = if (isNormalRunning) prefs.getRemainingMs(now) else prefs.getSelectedDurationMs()
        val displaySeconds = if (isNormalRunning) (remainingMs + 999L) / 1000L else remainingMs / 1000L
        binding.tvTimerDisplay.text = FocusTimerService.formatClockSeconds(displaySeconds)
        val progress = if (isNormalRunning) (((totalMs - remainingMs).coerceIn(0L, totalMs) * PROGRESS_MAX) / totalMs).toInt() else 0
        binding.progressTimer.setProgressCompat(progress, false)
    }

    private fun renderStrictModeChecklist(isRunning: Boolean, isStrictRunning: Boolean) {
        val strictEnabled = if (isStrictRunning) true else prefs.strictModeEnabled && prefs.mode != FocusMode.STOPWATCH
        val accEnabled = PermissionsSetupActivity.isAccessibilityEnabled(this)

        isUpdatingStrictSwitch = true
        if (binding.switchStrictMode.isChecked != strictEnabled) binding.switchStrictMode.isChecked = strictEnabled
        isUpdatingStrictSwitch = false
        binding.switchStrictMode.isEnabled = !isRunning && prefs.mode != FocusMode.STOPWATCH

        listOf(
            binding.tvLockStatus1, binding.tvLockStatus2, binding.tvLockStatus3,
            binding.tvLockStatus4, binding.tvLockStatus5
        ).forEach { pill ->
            updateLockStatusPill(pill, strictEnabled, isStrictRunning, accEnabled)
        }
    }

    private fun updateLockStatusPill(pill: TextView, isStrictEnabled: Boolean, isStrictRunning: Boolean, isAccessibilityReady: Boolean) {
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
                button.text = STRICT_EXIT_BUTTON_LABEL
                button.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent_strict_dim))
                button.setTextColor(getColor(R.color.accent_strict))
                binding.tvStrictEscapeHint.text = if (profileStore.isHinglish) "Study Hub aur Focus Desk khule hain" else "Study Hub & Focus Desk remain open"
                binding.tvStrictEscapeHint.visibility = View.VISIBLE
            }
            isNormalRunning -> {
                button.text = getString(R.string.btn_stop_focus)
                button.isEnabled = true
                button.backgroundTintList = ColorStateList.valueOf(getColor(R.color.surface_elevated))
                button.setTextColor(getColor(R.color.text_primary))
                binding.tvStrictEscapeHint.text = if (profileStore.isHinglish) "Normal Focus ON — distracting apps & Shorts block hain" else "Normal Focus ON — distracting apps & Shorts blocked"
                binding.tvStrictEscapeHint.visibility = View.VISIBLE
            }
            else -> {
                val showStrictStyle = prefs.strictModeEnabled && prefs.mode != FocusMode.STOPWATCH
                button.text = getString(R.string.btn_start_focus)
                button.isEnabled = true
                button.backgroundTintList = ColorStateList.valueOf(getColor(if (showStrictStyle) R.color.accent_strict else R.color.accent_primary))
                button.setTextColor(getColor(if (showStrictStyle) R.color.text_primary else R.color.bg_primary))
                binding.tvStrictEscapeHint.visibility = View.GONE
            }
        }
    }

    private fun styleSelectorButton(button: MaterialButton, isSelected: Boolean, isInteractive: Boolean) {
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

    private fun makeCardDrawable(fillHex: String, strokeHex: String, radiusDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(fillHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    private fun makeGradientDrawable(startHex: String, endHex: String, radiusDp: Int): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.parseColor(startHex), Color.parseColor(endHex))
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val PROGRESS_MAX = 1000
        private const val HOLD_TICK_INTERVAL_MS = 100L
        private const val FACT_BREAK_DURATION_MS = 30_000L
        private const val AUTO_BREAK_INTERVAL_MS = 25 * 60_000L
        private const val STRICT_EXIT_BUTTON_LABEL = "Strict Mode Locked"

        private const val COLOR_BG = "#050B14"
        private const val COLOR_SURFACE_GLASS = "#B3091B29"
        private const val COLOR_ELEVATED = "#112736"
        private const val COLOR_BORDER = "#1F4A59"
        private const val COLOR_BORDER_AURORA = "#4D2DD4BF"
        private const val COLOR_PRIMARY = "#2DD4BF"
        private const val COLOR_PRIMARY_DIM = "#262DD4BF"
        private const val COLOR_EMERALD = "#6EE7B7"
        private const val COLOR_CYAN = "#22D3EE"
        private const val COLOR_CYAN_DIM = "#2622D3EE"
        private const val COLOR_OK = "#10B981"
        private const val COLOR_OK_DIM = "#2610B981"
        private const val COLOR_WARN = "#F59E0B"
        private const val COLOR_WARN_DIM = "#26F59E0B"
        private const val COLOR_TEXT_PRIMARY = "#F0FDFA"
        private const val COLOR_TEXT_SECONDARY = "#99B8C2"
    }
}
