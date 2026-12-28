package com.vajra.focus

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.vajra.focus.data.StrictLockStore
import com.vajra.focus.ui.AuroraSkyView
import java.util.Calendar
import java.util.Locale

class ScreenTimeActivity : AppCompatActivity() {

    private enum class Category {
        STUDY,
        DISTRACTING,
        OTHER
    }

    private data class AppUsageRow(
        val packageName: String,
        val label: String,
        val durationMs: Long,
        val category: Category
    )

    private data class UsageSnapshot(
        val totalMs: Long,
        val studyMs: Long,
        val distractingMs: Long,
        val rows: List<AppUsageRow>
    )

    private lateinit var store: StrictLockStore
    private lateinit var auroraView: AuroraSkyView
    private lateinit var permCard: LinearLayout
    private lateinit var contentContainer: LinearLayout
    private lateinit var tabToday: TextView
    private lateinit var tabWeek: TextView
    private lateinit var tvTotalTime: TextView
    private lateinit var tvRangeSubtitle: TextView
    private lateinit var tvStudyStat: TextView
    private lateinit var tvDistractingStat: TextView
    private lateinit var barStudy: View
    private lateinit var barOther: View
    private lateinit var barDistracting: View
    private lateinit var listHeader: TextView
    private lateinit var appListContainer: LinearLayout
    private lateinit var tvEmptyState: TextView

    private var showWeek = false
    @Volatile
    private var loadToken = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = StrictLockStore(this)

        window.statusBarColor = Color.parseColor(COLOR_BG)
        window.navigationBarColor = Color.parseColor(COLOR_BG)

        setContentView(buildLayout())
        refreshScreenTime()
    }

    override fun onResume() {
        super.onResume()
        refreshScreenTime()
    }

    private fun buildLayout(): View {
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

        val scroll = ScrollView(this).apply {
            isFillViewport = true
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(28))
        }
        scroll.addView(body)
        root.addView(
            scroll,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            makeButton("← Back", COLOR_GLASS, COLOR_TEXT, COLOR_BORDER) { finish() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38))
        )
        header.addView(
            TextView(this).apply {
                text = "Screen Time"
                setTextColor(Color.parseColor(COLOR_TEXT))
                textSize = 20f
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(12), 0, 0, 0)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(
            makeButton("Refresh", COLOR_GLASS, COLOR_MINT, COLOR_BORDER_AURORA) {
                refreshScreenTime()
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36))
        )
        body.addView(header)

        // Permission prompt card
        permCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(COLOR_GLASS_CARD, 16, COLOR_WARN_BORDER, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            visibility = View.GONE
        }
        permCard.addView(
            TextView(this).apply {
                text = "Usage Access Permission Chahiye"
                setTextColor(Color.parseColor(COLOR_WARN))
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
            }
        )
        permCard.addView(
            TextView(this).apply {
                text = "Aaj aur pichle 7 din ka Screen Time aur distracting apps dekhne ke liye Vajra ko Usage Access allow karo. Yeh data sirf phone par hi rehta hai."
                setTextColor(Color.parseColor(COLOR_SUB))
                textSize = 12f
            },
            marginTopParams(6)
        )
        permCard.addView(
            makeButton("Allow Usage Access", COLOR_MINT, COLOR_BG, null) {
                openUsageAccessSettings()
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)).apply {
                topMargin = dp(12)
            }
        )
        body.addView(permCard, marginTopParams(16))

        // Main content container
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        body.addView(contentContainer, marginTopParams(14))

        // Range tabs
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        tabToday = makeButton("Today", COLOR_MINT_DIM, COLOR_MINT, COLOR_BORDER_AURORA) {
            if (showWeek) {
                showWeek = false
                renderTabStyles()
                refreshScreenTime()
            }
        }
        tabWeek = makeButton("Last 7 Days", COLOR_GLASS, COLOR_SUB, COLOR_BORDER) {
            if (!showWeek) {
                showWeek = true
                renderTabStyles()
                refreshScreenTime()
            }
        }
        tabRow.addView(tabToday, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(8) })
        tabRow.addView(tabWeek, LinearLayout.LayoutParams(0, dp(38), 1f))
        contentContainer.addView(tabRow)

        // Summary card
        val summaryCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(COLOR_GLASS_CARD, 18, COLOR_BORDER_AURORA, 1)
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        tvRangeSubtitle = TextView(this).apply {
            text = "TOTAL TODAY"
            setTextColor(Color.parseColor(COLOR_MINT))
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        summaryCard.addView(tvRangeSubtitle)

        tvTotalTime = TextView(this).apply {
            text = "0m"
            setTextColor(Color.parseColor(COLOR_TEXT))
            textSize = 36f
            setTypeface(typeface, Typeface.BOLD)
        }
        summaryCard.addView(tvTotalTime, marginTopParams(2))

        // Split bar (Study / Other / Distracting)
        val splitBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 1000f
            background = rounded("#331F4A59", 5, null, 0)
        }
        barStudy = View(this).apply { background = rounded(COLOR_MINT, 5, null, 0) }
        barOther = View(this).apply { background = rounded("#4D99B8C2", 0, null, 0) }
        barDistracting = View(this).apply { background = rounded(COLOR_STRICT, 5, null, 0) }
        splitBar.addView(barStudy, LinearLayout.LayoutParams(0, dp(8), 0f))
        splitBar.addView(barOther, LinearLayout.LayoutParams(0, dp(8), 1000f))
        splitBar.addView(barDistracting, LinearLayout.LayoutParams(0, dp(8), 0f))
        summaryCard.addView(
            splitBar,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8)).apply {
                topMargin = dp(12)
            }
        )

        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        tvStudyStat = TextView(this).apply {
            text = "Study: 0m"
            setTextColor(Color.parseColor(COLOR_MINT))
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
        }
        tvDistractingStat = TextView(this).apply {
            text = "Distracting: 0m"
            setTextColor(Color.parseColor(COLOR_STRICT))
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.END
        }
        statsRow.addView(tvStudyStat, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        statsRow.addView(tvDistractingStat, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        summaryCard.addView(statsRow, marginTopParams(10))
        contentContainer.addView(summaryCard, marginTopParams(12))

        listHeader = TextView(this).apply {
            text = "TOP APPS"
            setTextColor(Color.parseColor(COLOR_SUB))
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        contentContainer.addView(listHeader, marginTopParams(16))

        appListContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        contentContainer.addView(appListContainer, marginTopParams(8))

        tvEmptyState = TextView(this).apply {
            text = "Abhi koi usage data nahi mila."
            setTextColor(Color.parseColor(COLOR_SUB))
            textSize = 13f
            gravity = Gravity.CENTER
            background = rounded(COLOR_GLASS_CARD, 14, COLOR_BORDER, 1)
            setPadding(dp(16), dp(20), dp(16), dp(20))
            visibility = View.GONE
        }
        contentContainer.addView(tvEmptyState, marginTopParams(8))

        renderTabStyles()
        return root
    }
    private fun renderTabStyles() {
        if (showWeek) {
            tabToday.background = rippleRounded(COLOR_GLASS, 10, COLOR_BORDER, 1)
            tabToday.setTextColor(Color.parseColor(COLOR_SUB))
            tabWeek.background = rippleRounded(COLOR_MINT_DIM, 10, COLOR_BORDER_AURORA, 1)
            tabWeek.setTextColor(Color.parseColor(COLOR_MINT))
            tvRangeSubtitle.text = "TOTAL LAST 7 DAYS"
        } else {
            tabToday.background = rippleRounded(COLOR_MINT_DIM, 10, COLOR_BORDER_AURORA, 1)
            tabToday.setTextColor(Color.parseColor(COLOR_MINT))
            tabWeek.background = rippleRounded(COLOR_GLASS, 10, COLOR_BORDER, 1)
            tabWeek.setTextColor(Color.parseColor(COLOR_SUB))
            tvRangeSubtitle.text = "TOTAL TODAY"
        }
    }

    private fun refreshScreenTime() {
        val granted = isUsageAccessGranted(this)
        permCard.visibility = if (granted) View.GONE else View.VISIBLE
        contentContainer.visibility = if (granted) View.VISIBLE else View.GONE
        if (!granted) return

        val weekMode = showWeek
        val token = ++loadToken
        val blockedSet = store.getStrictBlockedPackages()

        Thread {
            val snapshot = loadUsageSnapshot(weekMode, blockedSet)
            runOnUiThread {
                if (isFinishing || isDestroyed || token != loadToken) return@runOnUiThread
                renderSnapshot(snapshot)
            }
        }.start()
    }

    private fun loadUsageSnapshot(weekMode: Boolean, blockedSet: Set<String>): UsageSnapshot {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return UsageSnapshot(0L, 0L, 0L, emptyList())

        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (weekMode) add(Calendar.DAY_OF_YEAR, -6)
        }
        val startMs = cal.timeInMillis

        val totals = if (weekMode) {
            queryAggregatedTotals(usm, startMs, now)
        } else {
            val fromEvents = queryTodayFromEvents(usm, startMs, now)
            if (fromEvents.isNotEmpty()) fromEvents else queryAggregatedTotals(usm, startMs, now)
        }

        val homePkg = resolveHomePackage()
        val rows = mutableListOf<AppUsageRow>()
        var totalMs = 0L
        var studyMs = 0L
        var distractingMs = 0L

        for ((pkg, durationMs) in totals) {
            if (durationMs < MIN_DISPLAY_MS) continue
            if (pkg == "android" || pkg == "com.android.systemui" || pkg == homePkg) continue
            val category = classifyPackage(pkg, blockedSet)
            totalMs += durationMs
            when (category) {
                Category.STUDY -> studyMs += durationMs
                Category.DISTRACTING -> distractingMs += durationMs
                Category.OTHER -> Unit
            }
            rows.add(AppUsageRow(pkg, resolveAppLabel(pkg), durationMs, category))
        }

        rows.sortByDescending { it.durationMs }
        return UsageSnapshot(totalMs, studyMs, distractingMs, rows.take(MAX_ROWS))
    }

    private fun queryTodayFromEvents(
        usm: UsageStatsManager,
        startMs: Long,
        endMs: Long
    ): Map<String, Long> {
        val totals = mutableMapOf<String, Long>()
        val events = try {
            usm.queryEvents(startMs, endMs)
        } catch (_: SecurityException) {
            return totals
        } ?: return totals

        val event = UsageEvents.Event()
        var activePkg: String? = null
        var activeStart = 0L

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName ?: continue
            val ts = event.timeStamp
            val type = event.eventType

            val isResume = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                type == UsageEvents.Event.ACTIVITY_RESUMED
            } else {
                @Suppress("DEPRECATION")
                type == UsageEvents.Event.MOVE_TO_FOREGROUND
            }
            val isPause = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                type == UsageEvents.Event.ACTIVITY_PAUSED
            } else {
                @Suppress("DEPRECATION")
                type == UsageEvents.Event.MOVE_TO_BACKGROUND
            }
            val isScreenStop = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                (type == UsageEvents.Event.SCREEN_NON_INTERACTIVE || type == UsageEvents.Event.KEYGUARD_SHOWN)

            when {
                isResume -> {
                    val current = activePkg
                    if (current != null && current != pkg && ts > activeStart) {
                        totals[current] = (totals[current] ?: 0L) + (ts - activeStart)
                    }
                    if (current != pkg) {
                        activePkg = pkg
                        activeStart = ts
                    }
                }
                isPause && activePkg == pkg -> {
                    if (ts > activeStart) {
                        totals[pkg] = (totals[pkg] ?: 0L) + (ts - activeStart)
                    }
                    activePkg = null
                    activeStart = 0L
                }
                isScreenStop -> {
                    val current = activePkg
                    if (current != null && ts > activeStart) {
                        totals[current] = (totals[current] ?: 0L) + (ts - activeStart)
                    }
                    activePkg = null
                    activeStart = 0L
                }
            }
        }

        val remainingPkg = activePkg
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (remainingPkg != null && activeStart > 0L && endMs > activeStart && pm?.isInteractive == true) {
            totals[remainingPkg] = (totals[remainingPkg] ?: 0L) + (endMs - activeStart)
        }
        return totals
    }

    private fun queryAggregatedTotals(
        usm: UsageStatsManager,
        startMs: Long,
        endMs: Long
    ): Map<String, Long> {
        val totals = mutableMapOf<String, Long>()
        val stats = try {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startMs, endMs)
        } catch (_: SecurityException) {
            return totals
        } ?: return totals
        for (item in stats) {
            if (item.lastTimeUsed < startMs) continue
            val ms = item.totalTimeInForeground
            if (ms > 0L) {
                totals[item.packageName] = (totals[item.packageName] ?: 0L) + ms
            }
        }
        return totals
    }

    private fun renderSnapshot(snapshot: UsageSnapshot) {
        tvTotalTime.text = formatDuration(snapshot.totalMs)
        tvStudyStat.text = "Study: ${formatDuration(snapshot.studyMs)}"
        tvDistractingStat.text = "Distracting: ${formatDuration(snapshot.distractingMs)}"

        val safeTotal = snapshot.totalMs.coerceAtLeast(1L).toFloat()
        val studyW = ((snapshot.studyMs / safeTotal) * 1000f).coerceIn(0f, 1000f)
        val distractW = ((snapshot.distractingMs / safeTotal) * 1000f).coerceIn(0f, 1000f - studyW)
        val otherW = if (snapshot.totalMs == 0L) 1000f else (1000f - studyW - distractW).coerceAtLeast(0f)
        setWeight(barStudy, studyW)
        setWeight(barOther, otherW)
        setWeight(barDistracting, distractW)

        appListContainer.removeAllViews()
        if (snapshot.rows.isEmpty()) {
            listHeader.visibility = View.GONE
            tvEmptyState.visibility = View.VISIBLE
            return
        }

        listHeader.visibility = View.VISIBLE
        tvEmptyState.visibility = View.GONE
        listHeader.text = "TOP APPS (${snapshot.rows.size})"

        val maxMs = snapshot.rows.first().durationMs.coerceAtLeast(1L).toFloat()
        for (row in snapshot.rows) {
            appListContainer.addView(buildAppRow(row, maxMs), marginTopParams(8))
        }
    }

    private fun buildAppRow(row: AppUsageRow, maxMs: Float): View {
        val (tagText, accentHex, tagBgHex) = when (row.category) {
            Category.STUDY -> Triple("STUDY", COLOR_MINT, COLOR_MINT_DIM)
            Category.DISTRACTING -> Triple("DISTRACTING", COLOR_STRICT, COLOR_STRICT_DIM)
            Category.OTHER -> Triple("APP", COLOR_SUB, "#221F4A59")
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(COLOR_GLASS_CARD, 14, COLOR_BORDER, 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(
            TextView(this).apply {
                text = row.label
                setTextColor(Color.parseColor(COLOR_TEXT))
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        top.addView(
            TextView(this).apply {
                text = tagText
                setTextColor(Color.parseColor(accentHex))
                textSize = 9f
                setTypeface(typeface, Typeface.BOLD)
                background = rounded(tagBgHex, 6, accentHex, 1)
                setPadding(dp(6), dp(2), dp(6), dp(2))
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8)
            }
        )
        top.addView(
            TextView(this).apply {
                text = formatDuration(row.durationMs)
                setTextColor(Color.parseColor(COLOR_TEXT))
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.END
                minWidth = dp(52)
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8)
            }
        )
        card.addView(top)

        val barTrack = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 1000f
            background = rounded("#2A1F4A59", 3, null, 0)
        }
        val ratio = ((row.durationMs / maxMs) * 1000f).coerceIn(20f, 1000f)
        barTrack.addView(
            View(this).apply { background = rounded(accentHex, 3, null, 0) },
            LinearLayout.LayoutParams(0, dp(5), ratio)
        )
        barTrack.addView(View(this), LinearLayout.LayoutParams(0, dp(5), (1000f - ratio).coerceAtLeast(0f)))
        card.addView(
            barTrack,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(5)).apply {
                topMargin = dp(8)
            }
        )

        return card
    }
        private fun classifyPackage(pkg: String, blockedSet: Set<String>): Category {
        if (pkg == packageName) return Category.STUDY
        if (pkg in blockedSet) return Category.DISTRACTING
        val lower = pkg.lowercase(Locale.US)
        if (STUDY_KEYWORDS.any { lower.contains(it) }) return Category.STUDY
        return Category.OTHER
    }

    private fun resolveAppLabel(pkg: String): String {
        if (pkg == packageName) return "Vajra"
        return try {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString().ifBlank { fallbackLabel(pkg) }
        } catch (_: Exception) {
            fallbackLabel(pkg)
        }
    }

    private fun fallbackLabel(pkg: String): String {
        val tail = pkg.substringAfterLast(".").replace('_', ' ').replace('-', ' ')
        return tail.replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
        }
    }

    private fun resolveHomePackage(): String? {
        return try {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName
        } catch (_: Exception) {
            null
        }
    }

    private fun openUsageAccessSettings() {
        val direct = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
        }
        try {
            startActivity(direct)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(this, "Usage Access settings open nahi hui", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setWeight(view: View, weight: Float) {
        val params = view.layoutParams as LinearLayout.LayoutParams
        params.weight = weight
        view.layoutParams = params
    }

    private fun makeButton(
        text: String,
        fillHex: String,
        textHex: String,
        strokeHex: String?,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(Color.parseColor(textHex))
            textSize = 13f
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

    private fun marginTopParams(topDp: Int): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(topDp) }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    companion object {
        private const val MIN_DISPLAY_MS = 10_000L
        private const val MAX_ROWS = 25

        private val STUDY_KEYWORDS = listOf(
            "physicswala",
            "penpencil",
            "nexttopper",
            "unacademy",
            "vedantu",
            "khanacademy",
            "classroom",
            "duolingo",
            "coursera",
            "dictionary",
            "calculator",
            "kindle"
        )

        private const val COLOR_BG = "#050B14"
        private const val COLOR_GLASS = "#99091B29"
        private const val COLOR_GLASS_CARD = "#B3091B29"
        private const val COLOR_BORDER = "#1F4A59"
        private const val COLOR_BORDER_AURORA = "#662DD4BF"
        private const val COLOR_MINT = "#2DD4BF"
        private const val COLOR_MINT_DIM = "#332DD4BF"
        private const val COLOR_STRICT = "#EF4444"
        private const val COLOR_STRICT_DIM = "#33EF4444"
        private const val COLOR_WARN = "#F59E0B"
        private const val COLOR_WARN_BORDER = "#80F59E0B"
        private const val COLOR_TEXT = "#F0FDFA"
        private const val COLOR_SUB = "#99B8C2"

        fun isUsageAccessGranted(context: Context): Boolean {
            return try {
                val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
                    ?: return false
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    appOps.unsafeCheckOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(),
                        context.packageName
                    )
                } else {
                    @Suppress("DEPRECATION")
                    appOps.checkOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(),
                        context.packageName
                    )
                }
                if (mode == AppOpsManager.MODE_DEFAULT) {
                    context.checkCallingOrSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) ==
                        PackageManager.PERMISSION_GRANTED
                } else {
                    mode == AppOpsManager.MODE_ALLOWED
                }
            } catch (_: Exception) {
                false
            }
        }

        fun formatDuration(ms: Long): String {
            val totalSecs = (ms / 1000L).coerceAtLeast(0L)
            val hours = totalSecs / 3600L
            val mins = (totalSecs % 3600L) / 60L
            val secs = totalSecs % 60L
            return when {
                hours > 0L && mins > 0L -> "${hours}h ${mins}m"
                hours > 0L -> "${hours}h"
                mins > 0L -> "${mins}m"
                else -> "${secs}s"
            }
        }
    }
}

