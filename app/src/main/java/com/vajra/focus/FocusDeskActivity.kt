package com.vajra.focus

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.vajra.focus.data.FocusMode
import com.vajra.focus.data.FocusPreferences
import com.vajra.focus.data.StrictLockStore
import com.vajra.focus.service.FocusTimerService
import com.vajra.focus.ui.AuroraSkyView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FocusDeskActivity : AppCompatActivity() {

    private lateinit var prefs: FocusPreferences
    private lateinit var store: StrictLockStore

    private lateinit var auroraView: AuroraSkyView
    private lateinit var statusPill: TextView
    private lateinit var tvHeroTime: TextView
    private lateinit var tvSubInfo: TextView
    private lateinit var progressCard: LinearLayout
    private lateinit var progressFill: View
    private lateinit var progressSpacer: View
    private lateinit var btnToggleView: TextView
    private lateinit var btnToggleFx: TextView
    private lateinit var deskCard: LinearLayout

    private val uiHandler = Handler(Looper.getMainLooper())
    private val clockFormat = SimpleDateFormat("hh:mm a", Locale.US)
    private val clockSecFormat = SimpleDateFormat("hh:mm:ss a", Locale.US)
    private val dateFormat = SimpleDateFormat("EEE, dd MMM", Locale.US)

    private var isReceiverRegistered = false
    private var showWallClock = false
    private var auroraEnabled = true
    private var lastWeight = -1f

    private val clockTick = object : Runnable {
        override fun run() {
            renderDesk()
            uiHandler.postDelayed(this, 1000L)
        }
    }

    private val timerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                FocusTimerService.ACTION_TICK_BROADCAST,
                FocusTimerService.ACTION_COMPLETED_BROADCAST -> renderDesk()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = FocusPreferences(this)
        store = StrictLockStore(this)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.parseColor(COLOR_BG)
        window.navigationBarColor = Color.parseColor(COLOR_BG)

        setContentView(buildDeskLayout())
        hideSystemBars()
        renderDesk()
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
        uiHandler.removeCallbacks(clockTick)
        uiHandler.post(clockTick)
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        renderDesk()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onStop() {
        uiHandler.removeCallbacks(clockTick)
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

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun buildDeskLayout(): View {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor(COLOR_BG))
        }

        auroraView = AuroraSkyView(this)
        root.addView(
            auroraView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }
        root.addView(
            content,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // Top controls bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val btnBack = makeChip("← Back", COLOR_GLASS, COLOR_TEXT, COLOR_BORDER) {
            finish()
        }
        topBar.addView(
            btnBack,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36))
        )

        statusPill = TextView(this).apply {
            text = "FOCUS DESK"
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        topBar.addView(
            statusPill,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(10) }
        )

        topBar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        btnToggleView = makeChip("Clock", COLOR_GLASS, COLOR_MINT, COLOR_BORDER_AURORA) {
            showWallClock = !showWallClock
            renderDesk()
        }
        topBar.addView(
            btnToggleView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply {
                marginEnd = dp(8)
            }
        )

        btnToggleFx = makeChip("Aurora ON", COLOR_GLASS, COLOR_MINT, COLOR_BORDER_AURORA) {
            auroraEnabled = !auroraEnabled
            auroraView.setAnimationEnabled(auroraEnabled)
            btnToggleFx.text = if (auroraEnabled) "Aurora ON" else "Aurora OFF"
            val tint = if (auroraEnabled) COLOR_MINT else COLOR_MUTED
            val stroke = if (auroraEnabled) COLOR_BORDER_AURORA else COLOR_BORDER
            btnToggleFx.setTextColor(Color.parseColor(tint))
            btnToggleFx.background = rippleRounded(COLOR_GLASS, 10, stroke, 1)
        }
        topBar.addView(
            btnToggleFx,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36))
        )

        content.addView(
            topBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        // Center frosted glass clock card
        val centerHolder = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        content.addView(
            centerHolder,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
        deskCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = rounded(COLOR_GLASS_CARD, 22, COLOR_BORDER_AURORA, 1)
            setPadding(dp(36), dp(22), dp(36), dp(20))
        }

        tvHeroTime = TextView(this).apply {
            text = "00:00"
            setTextColor(Color.parseColor(COLOR_TEXT))
            textSize = 72f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
            includeFontPadding = false
            letterSpacing = 0.04f
        }
        deskCard.addView(tvHeroTime)

        tvSubInfo = TextView(this).apply {
            text = ""
            setTextColor(Color.parseColor(COLOR_SUB))
            textSize = 14f
            gravity = Gravity.CENTER
        }
        deskCard.addView(
            tvSubInfo,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        )

        progressCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 1000f
            background = rounded("#331F4A59", 4, null, 0)
        }
        progressFill = View(this).apply {
            background = rounded(COLOR_MINT, 4, null, 0)
        }
        progressSpacer = View(this)
        progressCard.addView(progressFill, LinearLayout.LayoutParams(0, dp(6), 0f))
        progressCard.addView(progressSpacer, LinearLayout.LayoutParams(0, dp(6), 1000f))

        deskCard.addView(
            progressCard,
            LinearLayout.LayoutParams(dp(280), dp(6)).apply { topMargin = dp(14) }
        )

        centerHolder.addView(
            deskCard,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        return root
    }

    private fun renderDesk() {
        val nowWall = Date()
        val nowElapsed = SystemClock.elapsedRealtime()
        val isStrict = store.isStrictCurrentlyEnforced()
        val isNormalRunning = !isStrict && prefs.isRunning && !prefs.isStrictSessionActive
        val isRunning = isStrict || isNormalRunning

        val accentHex = if (isStrict) COLOR_STRICT else COLOR_MINT
        val borderHex = if (isStrict) COLOR_STRICT_BORDER else COLOR_BORDER_AURORA
        val pillBg = if (isStrict) COLOR_STRICT_DIM else COLOR_MINT_DIM

        statusPill.text = when {
            isStrict -> "STRICT LOCK"
            isNormalRunning && prefs.mode == FocusMode.POMODORO -> "POMODORO • ${prefs.pomodoroRound.label.uppercase(Locale.US)}"
            isNormalRunning && prefs.mode == FocusMode.STOPWATCH -> "STOPWATCH"
            isNormalRunning -> "FOCUS ON"
            else -> "FOCUS DESK"
        }
        statusPill.setTextColor(Color.parseColor(accentHex))
        statusPill.background = rounded(pillBg, 10, borderHex, 1)
        deskCard.background = rounded(COLOR_GLASS_CARD, 22, borderHex, 1)
        progressFill.background = rounded(accentHex, 4, null, 0)

        btnToggleView.text = if (showWallClock) "Timer" else "Clock"

        if (showWallClock) {
            tvHeroTime.textSize = 54f
            tvHeroTime.text = clockSecFormat.format(nowWall)
            val dateText = dateFormat.format(nowWall)
            if (isRunning) {
                val timerText = computeTimerText(isStrict, isNormalRunning, nowElapsed)
                tvSubInfo.text = "$dateText  •  Session: $timerText"
            } else {
                tvSubInfo.text = dateText
            }
            progressCard.visibility = if (isRunning) View.VISIBLE else View.GONE
            if (isRunning) {
                updateProgressBar(computeProgressWeight(isStrict, isNormalRunning, nowElapsed))
            }
            return
        }

        val timerText = computeTimerText(isStrict, isNormalRunning, nowElapsed)
        tvHeroTime.textSize = if (timerText.length > 5) 58f else 78f
        tvHeroTime.text = timerText

        val wallTimeText = clockFormat.format(nowWall)
        val dateText = dateFormat.format(nowWall)
        tvSubInfo.text = when {
            isRunning -> "$wallTimeText  •  $dateText"
            prefs.mode == FocusMode.STOPWATCH -> "Ready (Stopwatch)  •  $wallTimeText"
            else -> "Ready (${prefs.mode.name})  •  $wallTimeText"
        }

        progressCard.visibility = if (isRunning) View.VISIBLE else View.GONE
        if (isRunning) {
            updateProgressBar(computeProgressWeight(isStrict, isNormalRunning, nowElapsed))
        }
    }

    private fun computeTimerText(
        isStrict: Boolean,
        isNormalRunning: Boolean,
        nowElapsed: Long
    ): String {
        if (isStrict) {
            val rem = store.getRemainingMillis()
            return FocusTimerService.formatClockSeconds((rem + 999L) / 1000L)
        }
        if (prefs.mode == FocusMode.STOPWATCH) {
            val elapsed = if (isNormalRunning) prefs.getStopwatchElapsedMs(nowElapsed) else 0L
            return FocusTimerService.formatClockSeconds(elapsed / 1000L)
        }
        val rem = if (isNormalRunning) prefs.getRemainingMs(nowElapsed) else prefs.getSelectedDurationMs()
        val secs = if (isNormalRunning) (rem + 999L) / 1000L else rem / 1000L
        return FocusTimerService.formatClockSeconds(secs)
    }

    private fun computeProgressWeight(
        isStrict: Boolean,
        isNormalRunning: Boolean,
        nowElapsed: Long
    ): Float {
        if (isStrict) {
            val rem = store.getRemainingMillis()
            val total = prefs.targetDurationMs.coerceAtLeast(rem).coerceAtLeast(1L)
            val elapsed = (total - rem).coerceIn(0L, total)
            return ((elapsed * 1000f) / total).coerceIn(0f, 1000f)
        }
        if (prefs.mode == FocusMode.STOPWATCH) {
            val secs = (prefs.getStopwatchElapsedMs(nowElapsed) / 1000L) % 60L
            return ((secs * 1000f) / 60f).coerceIn(0f, 1000f)
        }
        if (!isNormalRunning) return 0f
        val total = prefs.targetDurationMs.coerceAtLeast(1L)
        val rem = prefs.getRemainingMs(nowElapsed)
        val elapsed = (total - rem).coerceIn(0L, total)
        return ((elapsed * 1000f) / total).coerceIn(0f, 1000f)
    }

    private fun updateProgressBar(fillWeight: Float) {
        val clamped = fillWeight.coerceIn(0f, 1000f)
        if (clamped == lastWeight) return
        lastWeight = clamped
        val fillParams = progressFill.layoutParams as LinearLayout.LayoutParams
        val spacerParams = progressSpacer.layoutParams as LinearLayout.LayoutParams
        fillParams.weight = clamped
        spacerParams.weight = (1000f - clamped).coerceAtLeast(0f)
        progressFill.layoutParams = fillParams
        progressSpacer.layoutParams = spacerParams
    }

    private fun makeChip(
        text: String,
        fillHex: String,
        textHex: String,
        strokeHex: String,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(Color.parseColor(textHex))
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = rippleRounded(fillHex, 10, strokeHex, 1)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    private fun rippleRounded(
        fillHex: String,
        radiusDp: Int,
        strokeHex: String?,
        strokeDp: Int
    ): RippleDrawable {
        val shape = rounded(fillHex, radiusDp, strokeHex, strokeDp)
        return RippleDrawable(ColorStateList.valueOf(Color.parseColor("#332DD4BF")), shape, shape)
    }

    private fun rounded(
        fillHex: String,
        radiusDp: Int,
        strokeHex: String?,
        strokeDp: Int
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(fillHex))
            if (strokeHex != null && strokeDp > 0) {
                setStroke(dp(strokeDp), Color.parseColor(strokeHex))
            }
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    companion object {
        private const val COLOR_BG = "#050B14"
        private const val COLOR_GLASS = "#99091B29"
        private const val COLOR_GLASS_CARD = "#B3091B29"
        private const val COLOR_BORDER = "#1F4A59"
        private const val COLOR_BORDER_AURORA = "#662DD4BF"
        private const val COLOR_MINT = "#2DD4BF"
        private const val COLOR_MINT_DIM = "#332DD4BF"
        private const val COLOR_STRICT = "#EF4444"
        private const val COLOR_STRICT_DIM = "#33EF4444"
        private const val COLOR_STRICT_BORDER = "#80EF4444"
        private const val COLOR_TEXT = "#F0FDFA"
        private const val COLOR_SUB = "#99B8C2"
        private const val COLOR_MUTED = "#5F7D8A"
    }
}
