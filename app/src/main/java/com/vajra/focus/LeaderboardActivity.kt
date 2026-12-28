package com.vajra.focus

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.vajra.focus.data.LeaderboardStore
import com.vajra.focus.data.ProfileStore
import com.vajra.focus.ui.AuroraSkyView

class LeaderboardActivity : AppCompatActivity() {

    private lateinit var profileStore: ProfileStore
    private lateinit var leaderboardStore: LeaderboardStore
    private lateinit var contentCol: LinearLayout
    private var isHinglish: Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        window.statusBarColor = Color.parseColor("#050B14")
        window.navigationBarColor = Color.parseColor("#050B14")

        profileStore = ProfileStore(this)
        leaderboardStore = LeaderboardStore(this)
        isHinglish = profileStore.isHinglish

        val root = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#050B14"))
            fitsSystemWindows = true
        }

        val auroraBg = AuroraSkyView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setAnimationEnabled(true)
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
            setPadding(dp(12), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerTextWrap.addView(TextView(this).apply {
            text = "Leaderboard"
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
        })
        headerTextWrap.addView(TextView(this).apply {
            text = if (isHinglish) {
                "Permanent rank • Sirf Strict Mode hours"
            } else {
                "Permanent rank • Strict Mode hours only"
            }
            textSize = 12.5f
            setTextColor(Color.parseColor("#99B8C2"))
        })
        header.addView(headerTextWrap)
        container.addView(header)

        val scrollView = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        contentCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(6), dp(16), dp(24))
        }

        scrollView.addView(contentCol)
        container.addView(scrollView)
        root.addView(container)
        setContentView(root)
        renderContent()
    }

    override fun onResume() {
        super.onResume()
        if (::profileStore.isInitialized && ::leaderboardStore.isInitialized) {
            isHinglish = profileStore.isHinglish
            renderContent()
        }
    }

    private fun renderContent() {
        leaderboardStore.ensureDayRollover()
        contentCol.removeAllViews()

        contentCol.addView(buildHeroCard())
        contentCol.addView(buildRuleNoteCard())
        contentCol.addView(buildDailyTargetCard())
        contentCol.addView(buildWeeklyChartCard())
        contentCol.addView(buildRankingsCard())
    }

    private fun buildHeroCard(): View {
        val totalMs = leaderboardStore.totalStrictMs
        val todayMs = leaderboardStore.todayStrictMs
        val streak = leaderboardStore.streakDays
        val sessions = leaderboardStore.totalSessionsCount
        val rank = leaderboardStore.getCurrentUserRank()
        val tier = leaderboardStore.getTier(totalMs)
        val tierColor = Color.parseColor(tier.colorHex)
        val name = profileStore.displayName.ifBlank { "Student" }
        val devId = profileStore.deviceId
        val shortId = if (devId.length > 14) "${devId.take(10)}...${devId.takeLast(4)}" else devId

        val card = makeGlassCard("#CC0D202C", tier.colorHex, 18)

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val rankBadge = TextView(this).apply {
            text = "#$rank"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#041318"))
            gravity = Gravity.CENTER
            background = makeGradientDrawable("#2DD4BF", "#22D3EE", 12)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        topRow.addView(rankBadge)

        val nameCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        nameCol.addView(TextView(this).apply {
            text = name
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
            isSingleLine = true
        })
        nameCol.addView(TextView(this).apply {
            text = "ID: $shortId"
            textSize = 11f
            setTextColor(Color.parseColor("#8FA9B5"))
        })
        topRow.addView(nameCol)

        val tierPill = TextView(this).apply {
            text = tier.title
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(tierColor)
            background = makeCardDrawable("#26122B36", tier.colorHex, 10)
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }
        topRow.addView(tierPill)
        card.addView(topRow)

        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(16), 0, dp(12))
        }
        statsRow.addView(makeStatTile(
            value = LeaderboardStore.formatHoursMinutes(totalMs),
            label = if (isHinglish) "Kul Strict" else "Total Strict",
            valueHex = "#6EE7B7",
            rightMarginDp = 6
        ))
        statsRow.addView(makeStatTile(
            value = LeaderboardStore.formatHoursMinutes(todayMs),
            label = if (isHinglish) "Aaj Strict" else "Today",
            valueHex = "#22D3EE",
            rightMarginDp = 6
        ))
        statsRow.addView(makeStatTile(
            value = "${streak}d",
            label = "Streak",
            valueHex = "#F59E0B",
            rightMarginDp = 0
        ))
        card.addView(statsRow)

        val nextH = tier.nextHours
        val progressFraction: Float
        val progressText: String
        if (nextH == null) {
            progressFraction = 1f
            progressText = if (isHinglish) {
                "Top tier unlock ho chuka hai • $sessions sessions pure"
            } else {
                "Max tier reached • $sessions sessions completed"
            }
        } else {
            val minMs = tier.minHours * 3_600_000L
            val maxMs = nextH * 3_600_000L
            val span = (maxMs - minMs).coerceAtLeast(1L)
            progressFraction = ((totalMs - minMs).toFloat() / span.toFloat()).coerceIn(0f, 1f)
            val remainingMs = (maxMs - totalMs).coerceAtLeast(0L)
            progressText = if (isHinglish) {
                "Next tier (${nextH}h) ke liye ${LeaderboardStore.formatHoursMinutes(remainingMs)} baaki • $sessions sessions"
            } else {
                "${LeaderboardStore.formatHoursMinutes(remainingMs)} to ${nextH}h tier • $sessions sessions"
            }
        }

        card.addView(makeProgressBar(progressFraction, "#2DD4BF", "#22D3EE"))
        card.addView(TextView(this).apply {
            text = progressText
            textSize = 11.5f
            setTextColor(Color.parseColor("#99B8C2"))
            setPadding(0, dp(7), 0, 0)
        })

        return card
    }
    private fun buildRuleNoteCard(): View {
        val card = makeGlassCard("#B80C2229", "#5522D3EE", 15)
        card.addView(TextView(this).apply {
            text = "STRICT MODE ONLY"
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#22D3EE"))
        })
        card.addView(TextView(this).apply {
            text = if (isHinglish) {
                "Leaderboard mein SIRF Strict Mode ka timer judta hai. Stopwatch ka time kabhi count nahi hota — chahe Strict Mode ke saath chal raha ho. Daily stats raat 12:00 AM par reset hote hain."
            } else {
                "ONLY Strict Mode timer counts on the leaderboard. Stopwatch time is never counted — even alongside Strict Mode. Daily totals reset at 12:00 AM while lifetime hours stay saved."
            }
            textSize = 12.5f
            setLineSpacing(dp(2).toFloat(), 1f)
            setTextColor(Color.parseColor("#CBDCE4"))
            setPadding(0, dp(5), 0, 0)
        })
        return card
    }

    private fun buildDailyTargetCard(): View {
        val targetMin = profileStore.dailyTargetMinutes.coerceAtLeast(15)
        val targetMs = targetMin * 60_000L
        val todayMs = leaderboardStore.todayStrictMs
        val pct = ((todayMs.toFloat() / targetMs.toFloat()) * 100f).toInt().coerceIn(0, 100)
        val fraction = (todayMs.toFloat() / targetMs.toFloat()).coerceIn(0f, 1f)

        val card = makeGlassCard("#BF0E1A26", "#332DD4BF", 18)
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
        }
        headerRow.addView(TextView(this).apply {
            text = if (isHinglish) "Aaj Ka Target" else "Today's Target"
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        headerRow.addView(TextView(this).apply {
            text = "$pct%"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(if (pct >= 100) "#6EE7B7" else "#22D3EE"))
        })
        card.addView(headerRow)

        card.addView(makeProgressBar(fraction, "#6EE7B7", "#22D3EE"))

        card.addView(TextView(this).apply {
            text = "${LeaderboardStore.formatHoursMinutes(todayMs)} / ${LeaderboardStore.formatHoursMinutes(targetMs)}"
            textSize = 12f
            setTextColor(Color.parseColor("#99B8C2"))
            setPadding(0, dp(7), 0, 0)
        })
        return card
    }

    private fun buildWeeklyChartCard(): View {
        val days = leaderboardStore.getLast7Days()
        val maxMs = days.maxOfOrNull { it.strictMs }?.coerceAtLeast(1L) ?: 1L
        val barAreaMaxDp = 88

        val card = makeGlassCard("#BF0E1A26", "#332DD4BF", 18)
        card.addView(TextView(this).apply {
            text = if (isHinglish) "Pichle 7 Din (Strict Mode)" else "Last 7 Days (Strict Mode)"
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
            setPadding(0, 0, 0, dp(12))
        })

        val chartRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val todayKey = LeaderboardStore.getTodayDateKey()
        for (record in days) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val mins = record.strictMs / 60_000L
            val topVal = TextView(this).apply {
                text = when {
                    record.strictMs <= 0L -> "-"
                    mins >= 60L -> "${mins / 60L}h"
                    mins > 0L -> "${mins}m"
                    else -> "<1m"
                }
                textSize = 9.5f
                setTextColor(Color.parseColor("#99B8C2"))
                setPadding(0, 0, 0, dp(4))
            }
            col.addView(topVal)

            val trackFrame = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(barAreaMaxDp))
                background = makeCardDrawable("#660A1722", "#222DD4BF", 6)
            }

            val isToday = record.dateKey == todayKey
            val heightPx = if (record.strictMs > 0L) {
                ((record.strictMs.toFloat() / maxMs.toFloat()) * dp(barAreaMaxDp)).toInt().coerceAtLeast(dp(6))
            } else {
                dp(3)
            }
            val barView = View(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    heightPx,
                    Gravity.BOTTOM
                )
                background = when {
                    record.strictMs <= 0L -> makeCardDrawable("#33334155", "#00000000", 6)
                    isToday -> makeGradientDrawable("#6EE7B7", "#22D3EE", 6)
                    else -> makeGradientDrawable("#1E7B73", "#2DD4BF", 6)
                }
            }
            trackFrame.addView(barView)
            col.addView(trackFrame)

            val dayLbl = TextView(this).apply {
                text = record.label
                textSize = 10.5f
                setTypeface(null, if (isToday) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(Color.parseColor(if (isToday) "#6EE7B7" else "#99B8C2"))
                setPadding(0, dp(6), 0, 0)
            }
            col.addView(dayLbl)
            chartRow.addView(col)
        }

        card.addView(chartRow)
        return card
    }

    private fun buildRankingsCard(): View {
        val entries = leaderboardStore.getRankedEntries()
        val peerCount = leaderboardStore.getPeerCount()

        val card = makeGlassCard("#BF0E1A26", "#332DD4BF", 18)
        card.addView(TextView(this).apply {
            text = "Permanent Standings"
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
            setPadding(0, 0, 0, dp(10))
        })

        for ((index, entry) in entries.withIndex()) {
            val rankNum = index + 1
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = if (entry.isCurrentUser) {
                    makeCardDrawable("#8811313D", "#6622D3EE", 12)
                } else {
                    makeCardDrawable("#66091520", "#222DD4BF", 12)
                }
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { if (index < entries.lastIndex) bottomMargin = dp(8) }
            }

            row.addView(TextView(this).apply {
                text = "#$rankNum"
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(when (rankNum) {
                    1 -> "#F59E0B"
                    2 -> "#E2E8F0"
                    3 -> "#6EE7B7"
                    else -> "#99B8C2"
                }))
                layoutParams = LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT)
            })

            val midCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val youTag = if (entry.isCurrentUser) (if (isHinglish) " (Tum)" else " (You)") else ""
            midCol.addView(TextView(this).apply {
                text = "${entry.name}$youTag"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#F1F5F9"))
                isSingleLine = true
            })
            midCol.addView(TextView(this).apply {
                val todayText = LeaderboardStore.formatHoursMinutes(entry.todayStrictMs)
                text = if (isHinglish) {
                    "Aaj: $todayText • Streak: ${entry.streakDays}d"
                } else {
                    "Today: $todayText • Streak: ${entry.streakDays}d"
                }
                textSize = 11f
                setTextColor(Color.parseColor("#99B8C2"))
            })
            row.addView(midCol)

            row.addView(TextView(this).apply {
                text = LeaderboardStore.formatHoursMinutes(entry.totalStrictMs)
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#6EE7B7"))
            })
            card.addView(row)
        }

        if (peerCount == 0) {
            card.addView(TextView(this).apply {
                text = if (isHinglish) {
                    "Offline mode: abhi sirf tumhara device-locked record yahan save hai. Total Strict hours delete nahi honge."
                } else {
                    "Offline mode: showing your permanent local device-locked record. Lifetime Strict hours never reset."
                }
                textSize = 11.5f
                setTextColor(Color.parseColor("#8FA9B5"))
                setPadding(0, dp(10), 0, 0)
            })
        }

        return card
    }

    private fun makeStatTile(value: String, label: String, valueHex: String, rightMarginDp: Int): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = makeCardDrawable("#8807131E", "#222DD4BF", 12)
            setPadding(dp(8), dp(10), dp(8), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (rightMarginDp > 0) rightMargin = dp(rightMarginDp)
            }
            addView(TextView(this@LeaderboardActivity).apply {
                text = value
                textSize = 15.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(valueHex))
            })
            addView(TextView(this@LeaderboardActivity).apply {
                text = label
                textSize = 10.5f
                setTextColor(Color.parseColor("#99B8C2"))
                setPadding(0, dp(2), 0, 0)
            })
        }
    }

    private fun makeProgressBar(fraction: Float, startHex: String, endHex: String): View {
        val track = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(9)
            )
            background = makeCardDrawable("#AA07131E", "#222DD4BF", 6)
        }
        val fill = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT)
            background = makeGradientDrawable(startHex, endHex, 6)
        }
        track.addView(fill)
        track.post {
            val clamped = fraction.coerceIn(0f, 1f)
            val widthPx = (track.width * clamped).toInt()
            fill.layoutParams = FrameLayout.LayoutParams(
                if (clamped > 0f) widthPx.coerceAtLeast(dp(6)) else 0,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        return track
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
}
