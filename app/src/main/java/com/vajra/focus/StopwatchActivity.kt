package com.vajra.focus

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.vajra.focus.data.FactsBank
import com.vajra.focus.data.ProfileStore
import com.vajra.focus.data.StrictLockStore
import com.vajra.focus.ui.AuroraSkyView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class StopwatchActivity : AppCompatActivity() {

    private data class LapEntry(
        val number: Int,
        val splitMs: Long,
        val totalMs: Long
    )

    private lateinit var profileStore: ProfileStore
    private lateinit var strictLockStore: StrictLockStore
    private lateinit var auroraBg: AuroraSkyView

    private lateinit var btnAurora: TextView
    private lateinit var tvSubtitle: TextView
    private lateinit var tvStrictBadge: TextView
    private lateinit var tvRuleBanner: TextView
    private lateinit var tvTimeMain: TextView
    private lateinit var tvTimeTenths: TextView
    private lateinit var tvStatusLabel: TextView
    private lateinit var btnStartPause: TextView
    private lateinit var btnLap: TextView
    private lateinit var btnReset: TextView
    private lateinit var btnFactBreak: TextView
    private lateinit var tvLapsTitle: TextView
    private lateinit var lapsContainer: LinearLayout

    private lateinit var factOverlay: FrameLayout
    private lateinit var tvBreakBadge: TextView
    private lateinit var tvBreakCountdown: TextView
    private lateinit var tvBreakFact: TextView
    private lateinit var btnBreakNextFact: TextView
    private lateinit var btnBreakResume: TextView

    private val handler = Handler(Looper.getMainLooper())
    private val laps = mutableListOf<LapEntry>()

    private var isHinglish: Boolean = true
    private var auroraOn: Boolean = true
    private var isRunning: Boolean = false
    private var baseElapsedMs: Long = 0L
    private var accumulatedMs: Long = 0L
    private var lastLapTotalMs: Long = 0L

    private var breakActive: Boolean = false
    private var breakEndsElapsedMs: Long = 0L
    private var resumeAfterBreak: Boolean = false
    private var currentFactIndex: Int = -1

    private val timerTickRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return
            updateTimerDisplay()
            handler.postDelayed(this, TICK_INTERVAL_MS)
        }
    }

    private val breakTickRunnable = object : Runnable {
        override fun run() {
            if (!breakActive) return
            updateBreakUi()
            if (breakActive) {
                handler.postDelayed(this, BREAK_TICK_MS)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        window.statusBarColor = Color.parseColor("#050B14")
        window.navigationBarColor = Color.parseColor("#050B14")

        profileStore = ProfileStore(this)
        strictLockStore = StrictLockStore(this)
        isHinglish = profileStore.isHinglish
        loadState()

        val root = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#050B14"))
            fitsSystemWindows = true
        }

        auroraBg = AuroraSkyView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setAnimationEnabled(auroraOn)
        }
        root.addView(auroraBg)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Header bar
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(10))
        }

        val backBtn = TextView(this).apply {
            text = "<"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#6EE7B7"))
            gravity = Gravity.CENTER
            background = makeCardDrawable("#AA0E1E2B", "#446EE7B7", 12)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            setOnClickListener { finish() }
        }
        header.addView(backBtn)

        val headerTextWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerTextWrap.addView(TextView(this).apply {
            text = "Stopwatch"
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
        })
        tvSubtitle = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#99B8C2"))
        }
        headerTextWrap.addView(tvSubtitle)
        header.addView(headerTextWrap)

        btnAurora = TextView(this).apply {
            text = "Aurora ON"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#6EE7B7"))
            background = makeCardDrawable("#AA0E1E2B", "#552DD4BF", 10)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            setOnClickListener {
                auroraOn = !auroraOn
                auroraBg.setAnimationEnabled(auroraOn)
                text = if (auroraOn) "Aurora ON" else "Aurora OFF"
                setTextColor(Color.parseColor(if (auroraOn) "#6EE7B7" else "#99B8C2"))
            }
        }
        header.addView(btnAurora)
        container.addView(header)

        val scrollView = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val contentCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(6), dp(16), dp(24))
        }

        // Strict vs Normal status & Leaderboard exclusion rule
        val ruleCard = makeGlassCard("#B80C2229", "#5522D3EE", 15)
        val ruleTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tvStrictBadge = TextView(this).apply {
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        ruleTop.addView(tvStrictBadge)
        ruleCard.addView(ruleTop)

        tvRuleBanner = TextView(this).apply {
            textSize = 12f
            setLineSpacing(dp(2).toFloat(), 1f)
            setTextColor(Color.parseColor("#CBDCE4"))
            setPadding(0, dp(6), 0, 0)
        }
        ruleCard.addView(tvRuleBanner)
        contentCol.addView(ruleCard)

        // Main timer display card
        val timerCard = makeGlassCard("#CC0D202C", "#552DD4BF", 20).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(28), dp(18), dp(24))
        }
        tvStatusLabel = TextView(this).apply {
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#99B8C2"))
            setPadding(0, 0, 0, dp(10))
        }
        timerCard.addView(tvStatusLabel)

        val timeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        }
        tvTimeMain = TextView(this).apply {
            text = "00:00"
            textSize = 50f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
        }
        tvTimeTenths = TextView(this).apply {
            text = ".0"
            textSize = 24f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(Color.parseColor("#22D3EE"))
            setPadding(dp(2), 0, 0, dp(7))
        }
        timeRow.addView(tvTimeMain)
        timeRow.addView(tvTimeTenths)
        timerCard.addView(timeRow)

        val primaryBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        }
        btnStartPause = TextView(this).apply {
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(13), dp(14), dp(13))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f).apply {
                rightMargin = dp(8)
            }
            setOnClickListener { toggleStartPause() }
        }
        btnLap = TextView(this).apply {
            text = "Lap"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#E2E8F0"))
            gravity = Gravity.CENTER
            background = makeCardDrawable("#880A1722", "#4422D3EE", 13)
            setPadding(dp(12), dp(13), dp(12), dp(13))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(8)
            }
            setOnClickListener { recordLap() }
        }
        btnReset = TextView(this).apply {
            text = "Reset"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FCA5A5"))
            gravity = Gravity.CENTER
            background = makeCardDrawable("#33451A1A", "#66EF4444", 13)
            setPadding(dp(12), dp(13), dp(12), dp(13))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { resetStopwatch() }
        }
        primaryBtnRow.addView(btnStartPause)
        primaryBtnRow.addView(btnLap)
        primaryBtnRow.addView(btnReset)
        timerCard.addView(primaryBtnRow)
        contentCol.addView(timerCard)

        // 30s Fact Break button card
        btnFactBreak = TextView(this).apply {
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#6EE7B7"))
            gravity = Gravity.CENTER
            background = makeCardDrawable("#B80C2229", "#556EE7B7", 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            setOnClickListener { startFactBreak() }
        }
        contentCol.addView(btnFactBreak)

        // Laps card
        val lapsCard = makeGlassCard("#BF0E1A26", "#332DD4BF", 18)
        tvLapsTitle = TextView(this).apply {
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
            setPadding(0, 0, 0, dp(8))
        }
        lapsCard.addView(tvLapsTitle)
        lapsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        lapsCard.addView(lapsContainer)
        contentCol.addView(lapsCard)

        scrollView.addView(contentCol)
        container.addView(scrollView)
        root.addView(container)

        // 30-second Fact Break overlay (facts only, no quiz)
        factOverlay = buildFactOverlay()
        root.addView(factOverlay)

        setContentView(root)
        applyStaticLanguage()
        refreshStrictBanner()
        updateTimerDisplay()
        updateButtonsAndState()
        renderLaps()
    }

    override fun onResume() {
        super.onResume()
        if (!::profileStore.isInitialized) return
        isHinglish = profileStore.isHinglish
        if (isRunning && SystemClock.elapsedRealtime() < baseElapsedMs) {
            isRunning = false
            baseElapsedMs = 0L
            saveState()
        }
        applyStaticLanguage()
        refreshStrictBanner()
        updateTimerDisplay()
        updateButtonsAndState()
        updateKeepScreenOn()
        if (isRunning) startTicking()
        if (breakActive) {
            updateBreakUi()
            if (breakActive) {
                handler.removeCallbacks(breakTickRunnable)
                handler.postDelayed(breakTickRunnable, BREAK_TICK_MS)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        stopTicking()
        handler.removeCallbacks(breakTickRunnable)
        if (::profileStore.isInitialized) {
            saveState()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
    }
    private fun buildFactOverlay(): FrameLayout {
        val overlay = FrameLayout(this).apply {
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setBackgroundColor(Color.parseColor("#DC030811"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val card = makeGlassCard("#F20B1C28", "#8822D3EE", 22).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(22), dp(20), dp(20))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply {
                leftMargin = dp(22)
                rightMargin = dp(22)
            }
        }

        tvBreakBadge = TextView(this).apply {
            text = "30s FACT BREAK"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#22D3EE"))
            background = makeCardDrawable("#26122B36", "#5522D3EE", 10)
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        card.addView(tvBreakBadge)

        tvBreakCountdown = TextView(this).apply {
            text = "30s"
            textSize = 44f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(Color.parseColor("#6EE7B7"))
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
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
        }
        card.addView(tvBreakFact)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        btnBreakNextFact = TextView(this).apply {
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#22D3EE"))
            gravity = Gravity.CENTER
            background = makeCardDrawable("#880A1722", "#5522D3EE", 12)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(8)
            }
            setOnClickListener { showNextFact() }
        }
        btnBreakResume = TextView(this).apply {
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#041318"))
            gravity = Gravity.CENTER
            background = makeGradientDrawable("#2DD4BF", "#22D3EE", 12)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { endFactBreak(resumeIfPaused = true) }
        }
        btnRow.addView(btnBreakNextFact)
        btnRow.addView(btnBreakResume)
        card.addView(btnRow)

        overlay.addView(card)
        return overlay
    }

    private fun applyStaticLanguage() {
        tvSubtitle.text = if (isHinglish) "Alag study timer • Offline" else "Dedicated study timer • Offline"
        btnFactBreak.text = if (isHinglish) "30s Fact Break Lo (No Quiz)" else "Take a 30s Fact Break (No Quiz)"
        tvLapsTitle.text = if (isHinglish) "Laps" else "Lap History"
        btnBreakNextFact.text = if (isHinglish) "Agla Fact" else "Next Fact"
        btnBreakResume.text = if (isHinglish) "Wapas Padho" else "Resume Now"
    }

    private fun refreshStrictBanner() {
        val strictOn = strictLockStore.isStrictCurrentlyEnforced()
        if (strictOn) {
            tvStrictBadge.text = "STRICT ON"
            tvStrictBadge.setTextColor(Color.parseColor("#6EE7B7"))
            tvStrictBadge.background = makeCardDrawable("#26122B36", "#886EE7B7", 8)
            tvRuleBanner.text = if (isHinglish) {
                "Strict Mode chalu hai — Leaderboard mein SIRF Strict Mode timer jud raha hai. Yeh Stopwatch time kabhi count nahi hoga."
            } else {
                "Strict Mode is active — ONLY Strict Mode time counts toward Leaderboard. This Stopwatch time is excluded."
            }
        } else {
            tvStrictBadge.text = "NORMAL MODE"
            tvStrictBadge.setTextColor(Color.parseColor("#22D3EE"))
            tvStrictBadge.background = makeCardDrawable("#26122B36", "#5522D3EE", 8)
            tvRuleBanner.text = if (isHinglish) {
                "Leaderboard rule: Stopwatch time kabhi count nahi hota — chahe Strict Mode ke saath chal raha ho."
            } else {
                "Leaderboard rule: Stopwatch time never counts — even when running alongside Strict Mode."
            }
        }
    }

    private fun toggleStartPause() {
        if (isRunning) {
            accumulatedMs = getCurrentElapsedMs()
            baseElapsedMs = 0L
            isRunning = false
            stopTicking()
        } else {
            baseElapsedMs = SystemClock.elapsedRealtime()
            isRunning = true
            startTicking()
        }
        saveState()
        updateTimerDisplay()
        updateButtonsAndState()
        updateKeepScreenOn()
    }

    private fun recordLap() {
        val total = getCurrentElapsedMs()
        if (total <= 0L || total <= lastLapTotalMs) return
        val split = (total - lastLapTotalMs).coerceAtLeast(0L)
        lastLapTotalMs = total
        val nextNumber = (laps.firstOrNull()?.number ?: 0) + 1
        laps.add(0, LapEntry(nextNumber, split, total))
        if (laps.size > MAX_LAPS) {
            laps.removeAt(laps.lastIndex)
        }
        saveState()
        renderLaps()
    }

    private fun resetStopwatch() {
        stopTicking()
        isRunning = false
        baseElapsedMs = 0L
        accumulatedMs = 0L
        lastLapTotalMs = 0L
        laps.clear()
        saveState()
        updateTimerDisplay()
        updateButtonsAndState()
        updateKeepScreenOn()
        renderLaps()
    }

    private fun startFactBreak() {
        if (isRunning) {
            resumeAfterBreak = true
            accumulatedMs = getCurrentElapsedMs()
            baseElapsedMs = 0L
            isRunning = false
            stopTicking()
            saveState()
            updateButtonsAndState()
            updateKeepScreenOn()
        } else {
            resumeAfterBreak = false
        }

        val picked = FactsBank.randomFact(isHinglish, currentFactIndex)
        currentFactIndex = picked.first
        tvBreakFact.text = picked.second
        tvBreakBadge.text = if (isHinglish) "30s FACT BREAK • NO QUIZ" else "30s FACT BREAK • NO QUIZ"
        breakActive = true
        breakEndsElapsedMs = SystemClock.elapsedRealtime() + BREAK_DURATION_MS
        factOverlay.visibility = View.VISIBLE
        updateBreakUi()
        handler.removeCallbacks(breakTickRunnable)
        handler.postDelayed(breakTickRunnable, BREAK_TICK_MS)
    }

    private fun showNextFact() {
        val next = FactsBank.nextFact(currentFactIndex, isHinglish)
        currentFactIndex = next.first
        tvBreakFact.text = next.second
    }

    private fun updateBreakUi() {
        val remMs = (breakEndsElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        if (remMs <= 0L) {
            endFactBreak(resumeIfPaused = true)
            return
        }
        val remSec = ((remMs + 999L) / 1000L).toInt()
        tvBreakCountdown.text = "${remSec}s"
    }

    private fun endFactBreak(resumeIfPaused: Boolean) {
        breakActive = false
        handler.removeCallbacks(breakTickRunnable)
        factOverlay.visibility = View.GONE
        if (resumeIfPaused && resumeAfterBreak && !isRunning) {
            baseElapsedMs = SystemClock.elapsedRealtime()
            isRunning = true
            startTicking()
            saveState()
            updateButtonsAndState()
            updateKeepScreenOn()
        }
        resumeAfterBreak = false
    }

    private fun getCurrentElapsedMs(): Long {
        if (!isRunning) return accumulatedMs.coerceAtLeast(0L)
        val now = SystemClock.elapsedRealtime()
        return if (now >= baseElapsedMs) {
            (accumulatedMs + (now - baseElapsedMs)).coerceAtLeast(0L)
        } else {
            accumulatedMs.coerceAtLeast(0L)
        }
    }

    private fun updateTimerDisplay() {
        val elapsed = getCurrentElapsedMs()
        val tenths = ((elapsed / 100L) % 10L).toInt()
        tvTimeMain.text = formatMainTime(elapsed)
        tvTimeTenths.text = ".$tenths"
    }

    private fun updateButtonsAndState() {
        val hasTime = getCurrentElapsedMs() > 0L
        tvStatusLabel.text = when {
            isRunning && isHinglish -> "CHAL RAHA HAI"
            isRunning -> "RUNNING"
            hasTime && isHinglish -> "PAUSE PAR HAI"
            hasTime -> "PAUSED"
            isHinglish -> "SHURU KARNE KE LIYE READY"
            else -> "READY TO START"
        }
        tvStatusLabel.setTextColor(Color.parseColor(if (isRunning) "#6EE7B7" else "#99B8C2"))

        btnStartPause.text = when {
            isRunning -> "Pause"
            hasTime -> "Resume"
            else -> "Start"
        }
        if (isRunning) {
            btnStartPause.setTextColor(Color.parseColor("#FDE68A"))
            btnStartPause.background = makeCardDrawable("#5578350F", "#AAF59E0B", 13)
        } else {
            btnStartPause.setTextColor(Color.parseColor("#041318"))
            btnStartPause.background = makeGradientDrawable("#2DD4BF", "#22D3EE", 13)
        }

        val canLap = hasTime && getCurrentElapsedMs() > lastLapTotalMs
        btnLap.alpha = if (canLap) 1f else 0.45f
        btnLap.isEnabled = canLap
        btnReset.alpha = if (hasTime || laps.isNotEmpty()) 1f else 0.45f
        btnReset.isEnabled = hasTime || laps.isNotEmpty()
    }

    private fun renderLaps() {
        lapsContainer.removeAllViews()
        if (laps.isEmpty()) {
            lapsContainer.addView(TextView(this).apply {
                text = if (isHinglish) {
                    "Abhi koi lap nahi hai. Timer chalu karke 'Lap' dabao."
                } else {
                    "No laps recorded yet. Start the timer and tap 'Lap'."
                }
                textSize = 12.5f
                setTextColor(Color.parseColor("#8FA9B5"))
                setPadding(0, dp(4), 0, dp(2))
            })
            return
        }

        for ((idx, lap) in laps.withIndex()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = makeCardDrawable("#77091520", "#222DD4BF", 10)
                setPadding(dp(12), dp(9), dp(12), dp(9))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { if (idx < laps.lastIndex) bottomMargin = dp(7) }
            }
            row.addView(TextView(this).apply {
                text = "Lap ${lap.number}"
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#6EE7B7"))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(this).apply {
                text = "+${formatFullTime(lap.splitMs)}"
                textSize = 12.5f
                setTypeface(Typeface.MONOSPACE, Typeface.NORMAL)
                setTextColor(Color.parseColor("#22D3EE"))
                setPadding(0, 0, dp(12), 0)
            })
            row.addView(TextView(this).apply {
                text = formatFullTime(lap.totalMs)
                textSize = 13f
                setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                setTextColor(Color.parseColor("#F1F5F9"))
            })
            lapsContainer.addView(row)
        }
    }

    private fun startTicking() {
        handler.removeCallbacks(timerTickRunnable)
        handler.post(timerTickRunnable)
    }

    private fun stopTicking() {
        handler.removeCallbacks(timerTickRunnable)
    }

    private fun updateKeepScreenOn() {
        if (isRunning) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun saveState() {
        val arr = JSONArray()
        for (lap in laps) {
            arr.put(
                JSONObject().apply {
                    put("n", lap.number)
                    put("s", lap.splitMs)
                    put("t", lap.totalMs)
                }
            )
        }
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_RUNNING, isRunning)
            .putLong(KEY_BASE_ELAPSED, baseElapsedMs)
            .putLong(KEY_ACCUMULATED, accumulatedMs)
            .putLong(KEY_LAST_LAP_TOTAL, lastLapTotalMs)
            .putString(KEY_LAPS_JSON, arr.toString())
            .apply()
    }

    private fun loadState() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        isRunning = prefs.getBoolean(KEY_RUNNING, false)
        baseElapsedMs = prefs.getLong(KEY_BASE_ELAPSED, 0L)
        accumulatedMs = prefs.getLong(KEY_ACCUMULATED, 0L).coerceAtLeast(0L)
        lastLapTotalMs = prefs.getLong(KEY_LAST_LAP_TOTAL, 0L).coerceAtLeast(0L)

        if (isRunning && (baseElapsedMs <= 0L || SystemClock.elapsedRealtime() < baseElapsedMs)) {
            isRunning = false
            baseElapsedMs = 0L
        }

        laps.clear()
        val raw = prefs.getString(KEY_LAPS_JSON, null) ?: return
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                laps.add(LapEntry(obj.optInt("n", i + 1), obj.optLong("s", 0L), obj.optLong("t", 0L)))
            }
        } catch (_: Exception) {
            // Ignore invalid cached lap JSON.
        }
    }

    private fun formatMainTime(ms: Long): String {
        val totalSecs = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSecs / 3600L
        val mins = (totalSecs % 3600L) / 60L
        val secs = totalSecs % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    private fun formatFullTime(ms: Long): String {
        val tenths = ((ms / 100L) % 10L).toInt()
        return "${formatMainTime(ms)}.$tenths"
    }

    private fun makeGlassCard(fillHex: String, strokeHex: String, radiusDp: Int): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardDrawable(fillHex, strokeHex, radiusDp)
            setPadding(dp(15), dp(14), dp(15), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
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

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    companion object {
        private const val PREFS_NAME = "vajra_stopwatch_store"
        private const val KEY_RUNNING = "sw_running"
        private const val KEY_BASE_ELAPSED = "sw_base_elapsed"
        private const val KEY_ACCUMULATED = "sw_accumulated"
        private const val KEY_LAST_LAP_TOTAL = "sw_last_lap_total"
        private const val KEY_LAPS_JSON = "sw_laps_json"

        private const val TICK_INTERVAL_MS = 100L
        private const val BREAK_TICK_MS = 250L
        private const val BREAK_DURATION_MS = 30_000L
        private const val MAX_LAPS = 50
    }
}
