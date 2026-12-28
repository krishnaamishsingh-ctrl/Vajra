package com.vajra.focus

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.vajra.focus.data.LeaderboardStore
import com.vajra.focus.data.ProfileStore
import com.vajra.focus.data.StrictLockStore
import com.vajra.focus.ui.AuroraSkyView

class ProfileActivity : AppCompatActivity() {

    private lateinit var profileStore: ProfileStore
    private lateinit var leaderboardStore: LeaderboardStore
    private lateinit var strictLockStore: StrictLockStore

    private lateinit var tvSubtitle: TextView
    private lateinit var tvStrictBanner: TextView
    private lateinit var tvNameValue: TextView
    private lateinit var tvNameLockBadge: TextView
    private lateinit var tvDeviceId: TextView
    private lateinit var tvRankStat: TextView
    private lateinit var tvStrictStat: TextView
    private lateinit var tvStreakStat: TextView
    private lateinit var btnLangEn: TextView
    private lateinit var btnLangHi: TextView
    private lateinit var tvLangLabel: TextView
    private lateinit var tvTargetLabel: TextView
    private lateinit var etTarget: EditText
    private lateinit var tvUsageLabel: TextView
    private lateinit var tvYtLabel: TextView
    private lateinit var etYoutube: EditText
    private lateinit var tvIgLabel: TextView
    private lateinit var etInstagram: EditText
    private lateinit var tvReplyLabel: TextView
    private lateinit var etAutoReply: EditText
    private lateinit var tvAutoBreakTitle: TextView
    private lateinit var tvAutoBreakSub: TextView
    private lateinit var btnAutoBreakToggle: TextView
    private lateinit var tvLeaderboardTitle: TextView
    private lateinit var tvLeaderboardSub: TextView
    private lateinit var tvRulebookTitle: TextView
    private lateinit var tvRulebookSub: TextView
    private lateinit var tvError: TextView
    private lateinit var btnSave: TextView
    private val presetChips = mutableListOf<Pair<Int, TextView>>()

    private var isHinglish: Boolean = true
    private var autoBreakOn: Boolean = true
    private var isStrictLocked: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        window.statusBarColor = Color.parseColor("#050B14")
        window.navigationBarColor = Color.parseColor("#050B14")

        profileStore = ProfileStore(this)
        leaderboardStore = LeaderboardStore(this)
        strictLockStore = StrictLockStore(this)
        isHinglish = profileStore.isHinglish
        autoBreakOn = profileStore.autoBreakEnabled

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
            text = "Profile"
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
        })
        tvSubtitle = TextView(this).apply {
            textSize = 12.5f
            setTextColor(Color.parseColor("#99B8C2"))
        }
        headerTextWrap.addView(tvSubtitle)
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

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(6), dp(16), dp(20))
        }

        // Strict Mode warning banner
        tvStrictBanner = TextView(this).apply {
            visibility = View.GONE
            textSize = 12.5f
            setTextColor(Color.parseColor("#FDE68A"))
            background = makeCardDrawable("#4478350F", "#AAEF4444", 14)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        content.addView(tvStrictBanner)

        // Card 1: Identity & Locked Name + Stats
        val idCard = makeGlassCard("#CC0D202C", "#5522D3EE")
        val idTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val nameCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        tvNameValue = TextView(this).apply {
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
            isSingleLine = true
        }
        tvDeviceId = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#8FA9B5"))
            setPadding(0, dp(2), 0, 0)
        }
        nameCol.addView(tvNameValue)
        nameCol.addView(tvDeviceId)
        idTop.addView(nameCol)

        tvNameLockBadge = TextView(this).apply {
            text = "LOCKED"
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F59E0B"))
            background = makeCardDrawable("#26122B36", "#88F59E0B", 9)
            setPadding(dp(9), dp(4), dp(9), dp(4))
        }
        idTop.addView(tvNameLockBadge)
        idCard.addView(idTop)

        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14), 0, 0)
        }
        val rankPair = makeStatBox("#22D3EE", "Rank", 6)
        tvRankStat = rankPair.first
        statsRow.addView(rankPair.second)

        val strictPair = makeStatBox("#6EE7B7", "Strict", 6)
        tvStrictStat = strictPair.first
        statsRow.addView(strictPair.second)

        val streakPair = makeStatBox("#F59E0B", "Streak", 0)
        tvStreakStat = streakPair.first
        statsRow.addView(streakPair.second)

        idCard.addView(statsRow)
        content.addView(idCard)

        // Card 2: Language Switch
        val langCard = makeGlassCard("#BF0E1A26", "#332DD4BF")
        val langRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tvLangLabel = TextView(this).apply {
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        langRow.addView(tvLangLabel)

        val langWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = makeCardDrawable("#AA0A1722", "#442DD4BF", 12)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        btnLangEn = makeLangChip("EN") {
            if (!isStrictLocked && isHinglish) {
                isHinglish = false
                applyLanguageAndState()
            }
        }
        btnLangHi = makeLangChip("Hinglish") {
            if (!isStrictLocked && !isHinglish) {
                isHinglish = true
                applyLanguageAndState()
            }
        }
        langWrap.addView(btnLangEn)
        langWrap.addView(btnLangHi)
        langRow.addView(langWrap)
        langCard.addView(langRow)
        content.addView(langCard)

        // Card 3: Daily Study Target
        val targetCard = makeGlassCard("#BF0E1A26", "#332DD4BF")
        tvTargetLabel = makeLabel()
        targetCard.addView(tvTargetLabel)

        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, dp(8))
        }
        val presets = listOf(60, 120, 180, 240)
        for ((idx, mins) in presets.withIndex()) {
            val chip = TextView(this).apply {
                text = "${mins}m"
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(8), dp(8), dp(8))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < presets.lastIndex) rightMargin = dp(6)
                }
                setOnClickListener {
                    if (!isStrictLocked) {
                        etTarget.setText(mins.toString())
                        etTarget.setSelection(etTarget.text.length)
                        updatePresetChips(mins)
                    }
                }
            }
            presetChips.add(mins to chip)
            chipRow.addView(chip)
        }
        targetCard.addView(chipRow)
        etTarget = makeInputBox(maxLen = 3).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(profileStore.dailyTargetMinutes.toString())
        }
        targetCard.addView(etTarget)
        content.addView(targetCard)
        // Card 4: Estimated YouTube & Instagram Usage
        val usageCard = makeGlassCard("#BF0E1A26", "#332DD4BF")
        tvUsageLabel = makeLabel()
        usageCard.addView(tvUsageLabel)
        val usageRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, 0)
        }
        val ytCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(8)
            }
        }
        tvYtLabel = makeSmallLabel("YouTube (min)")
        etYoutube = makeInputBox(maxLen = 3).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(profileStore.estYoutubeMinutes.toString())
        }
        ytCol.addView(tvYtLabel)
        ytCol.addView(etYoutube)

        val igCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        tvIgLabel = makeSmallLabel("Instagram (min)")
        etInstagram = makeInputBox(maxLen = 3).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(profileStore.estInstagramMinutes.toString())
        }
        igCol.addView(tvIgLabel)
        igCol.addView(etInstagram)

        usageRow.addView(ytCol)
        usageRow.addView(igCol)
        usageCard.addView(usageRow)
        content.addView(usageCard)

        // Card 5: WhatsApp Auto-Reply
        val replyCard = makeGlassCard("#BF0E1A26", "#332DD4BF")
        tvReplyLabel = makeLabel()
        replyCard.addView(tvReplyLabel)
        etAutoReply = makeInputBox(maxLen = ProfileStore.MAX_REPLY_LEN, multiLine = true).apply {
            setText(profileStore.whatsappAutoReply)
        }
        replyCard.addView(etAutoReply)
        content.addView(replyCard)

        // Card 6: 30-second Auto-Break (Facts Only)
        val breakCard = makeGlassCard("#BF0E1A26", "#332DD4BF")
        val breakRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val breakTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(10)
            }
        }
        tvAutoBreakTitle = TextView(this).apply {
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
        }
        tvAutoBreakSub = TextView(this).apply {
            textSize = 11.5f
            setTextColor(Color.parseColor("#99B8C2"))
            setPadding(0, dp(2), 0, 0)
        }
        breakTextCol.addView(tvAutoBreakTitle)
        breakTextCol.addView(tvAutoBreakSub)

        btnAutoBreakToggle = TextView(this).apply {
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            minWidth = dp(60)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener {
                if (!isStrictLocked) {
                    autoBreakOn = !autoBreakOn
                    updateBreakToggleUI()
                }
            }
        }
        breakRow.addView(breakTextCol)
        breakRow.addView(btnAutoBreakToggle)
        breakCard.addView(breakRow)
        content.addView(breakCard)

        // Quick Links: Leaderboard & Rulebook
        val lbLink = makeActionRowCard("#5522D3EE") {
            startActivity(Intent(this, LeaderboardActivity::class.java))
        }
        tvLeaderboardTitle = lbLink.first
        tvLeaderboardSub = lbLink.second
        content.addView(lbLink.third)

        val rbLink = makeActionRowCard("#446EE7B7") {
            val intent = Intent(this, RulebookActivity::class.java).apply {
                putExtra(RulebookActivity.EXTRA_FORCE_HINGLISH, isHinglish)
            }
            startActivity(intent)
        }
        tvRulebookTitle = rbLink.first
        tvRulebookSub = rbLink.second
        content.addView(rbLink.third)

        // Error banner
        tvError = TextView(this).apply {
            visibility = View.GONE
            textSize = 12.5f
            setTextColor(Color.parseColor("#FCA5A5"))
            background = makeCardDrawable("#33EF4444", "#88EF4444", 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        content.addView(tvError)

        scrollView.addView(content)
        container.addView(scrollView)

        // Bottom save button
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(16))
            background = makeCardDrawable("#D906111B", "#222DD4BF", 0)
        }
        btnSave = TextView(this).apply {
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#041318"))
            gravity = Gravity.CENTER
            background = makeGradientDrawable("#2DD4BF", "#22D3EE", 14)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { handleSave() }
        }
        bottomBar.addView(btnSave)
        container.addView(bottomBar)

        root.addView(container)
        setContentView(root)
        refreshState()
    }

    override fun onResume() {
        super.onResume()
        if (::profileStore.isInitialized && ::strictLockStore.isInitialized) {
            refreshState()
        }
    }

    private fun refreshState() {
        leaderboardStore.ensureDayRollover()
        isStrictLocked = strictLockStore.isStrictCurrentlyEnforced()

        val name = profileStore.displayName.ifBlank { "Student" }
        val devId = profileStore.deviceId
        val shortId = if (devId.length > 14) "${devId.take(10)}...${devId.takeLast(4)}" else devId
        tvNameValue.text = name
        tvDeviceId.text = "ID: $shortId"
        tvRankStat.text = "#${leaderboardStore.getCurrentUserRank()}"
        tvStrictStat.text = LeaderboardStore.formatHoursMinutes(leaderboardStore.totalStrictMs)
        tvStreakStat.text = "${leaderboardStore.streakDays}d"

        etTarget.isEnabled = !isStrictLocked
        etYoutube.isEnabled = !isStrictLocked
        etInstagram.isEnabled = !isStrictLocked
        etAutoReply.isEnabled = !isStrictLocked
        btnSave.isEnabled = !isStrictLocked
        btnSave.alpha = if (isStrictLocked) 0.45f else 1f
        val dimAlpha = if (isStrictLocked) 0.65f else 1f
        etTarget.alpha = dimAlpha
        etYoutube.alpha = dimAlpha
        etInstagram.alpha = dimAlpha
        etAutoReply.alpha = dimAlpha

        updatePresetChips(etTarget.text.toString().trim().toIntOrNull() ?: profileStore.dailyTargetMinutes)
        applyLanguageAndState()
    }

    private fun applyLanguageAndState() {
        tvSubtitle.text = if (isHinglish) "Targets, language aur rulebook" else "Targets, language & rulebook"

        tvStrictBanner.visibility = if (isStrictLocked) View.VISIBLE else View.GONE
        tvStrictBanner.text = if (isHinglish) {
            "Strict Mode chal raha hai — profile settings sirf Normal Mode mein badli ja sakti hain."
        } else {
            "Strict Mode is active — profile changes are locked until Normal Mode."
        }

        tvLangLabel.text = "App Language"
        styleLangChip(btnLangEn, !isHinglish)
        styleLangChip(btnLangHi, isHinglish)

        tvTargetLabel.text = if (isHinglish) "Roz Padhai Ka Target (minutes)" else "Daily Study Target (minutes)"
        tvUsageLabel.text = if (isHinglish) "Andazan Daily Usage (minutes)" else "Estimated Daily Usage (minutes)"
        tvYtLabel.text = "YouTube (min)"
        tvIgLabel.text = "Instagram (min)"
        tvReplyLabel.text = "WhatsApp Auto-Reply Message"

        tvAutoBreakTitle.text = "30s Auto-Break (Facts Only)"
        tvAutoBreakSub.text = if (isHinglish) {
            "Chhote break par interesting facts dikhaye jaate hain."
        } else {
            "Shows interesting facts during short breaks."
        }
        updateBreakToggleUI()

        tvLeaderboardTitle.text = "Leaderboard"
        tvLeaderboardSub.text = if (isHinglish) {
            "Sirf Strict Mode timer ki permanent ranking dekho"
        } else {
            "View permanent ranking (Strict Mode timer only)"
        }

        tvRulebookTitle.text = "Vajra Rulebook"
        tvRulebookSub.text = if (isHinglish) {
            "Normal aur Strict Mode ke saare niyam padho"
        } else {
            "Review all Normal & Strict Mode rules"
        }

        btnSave.text = when {
            isStrictLocked && isHinglish -> "Strict Mode Active (Edit Band)"
            isStrictLocked -> "Locked in Strict Mode"
            isHinglish -> "Changes Save Karo"
            else -> "Save Changes"
        }
    }

    private fun handleSave() {
        if (isStrictLocked) return
        val targetMin = etTarget.text.toString().trim().toIntOrNull()
        if (targetMin == null || targetMin !in 15..960) {
            showError(if (isHinglish) "Daily target 15 se 960 minutes ke beech rakho." else "Daily target must be between 15 and 960 minutes.")
            return
        }
        val ytMin = (etYoutube.text.toString().trim().toIntOrNull() ?: 0).coerceIn(0, 960)
        val igMin = (etInstagram.text.toString().trim().toIntOrNull() ?: 0).coerceIn(0, 960)
        val reply = etAutoReply.text.toString().trim().ifBlank { ProfileStore.DEFAULT_WA_REPLY }

        profileStore.updateEditableDetails(
            targetMinutes = targetMin,
            youtubeMinutes = ytMin,
            instagramMinutes = igMin,
            autoReply = reply,
            hinglish = isHinglish,
            autoBreak = autoBreakOn
        )
        tvError.visibility = View.GONE
        updatePresetChips(targetMin)
        Toast.makeText(
            this,
            if (isHinglish) "Profile update ho gayi!" else "Profile updated!",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun showError(msg: String) {
        tvError.text = msg
        tvError.visibility = View.VISIBLE
    }

    private fun updateBreakToggleUI() {
        btnAutoBreakToggle.text = if (autoBreakOn) "ON" else "OFF"
        btnAutoBreakToggle.setTextColor(Color.parseColor(if (autoBreakOn) "#041318" else "#99B8C2"))
        btnAutoBreakToggle.background = if (autoBreakOn) {
            makeGradientDrawable("#6EE7B7", "#22D3EE", 10)
        } else {
            makeCardDrawable("#880A1722", "#33475569", 10)
        }
        btnAutoBreakToggle.alpha = if (isStrictLocked) 0.55f else 1f
    }

    private fun updatePresetChips(selectedMins: Int) {
        for ((mins, view) in presetChips) {
            val active = mins == selectedMins
            view.setTextColor(Color.parseColor(if (active) "#041318" else "#CBDCE4"))
            view.background = if (active) {
                makeGradientDrawable("#2DD4BF", "#22D3EE", 10)
            } else {
                makeCardDrawable("#880A1722", "#332DD4BF", 10)
            }
            view.alpha = if (isStrictLocked) 0.55f else 1f
        }
    }

    private fun makeStatBox(valueHex: String, label: String, rightMarginDp: Int): Pair<TextView, LinearLayout> {
        val tvVal = TextView(this).apply {
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(valueHex))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = makeCardDrawable("#8807131E", "#222DD4BF", 12)
            setPadding(dp(8), dp(9), dp(8), dp(9))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (rightMarginDp > 0) rightMargin = dp(rightMarginDp)
            }
            addView(tvVal)
            addView(TextView(this@ProfileActivity).apply {
                text = label
                textSize = 10.5f
                setTextColor(Color.parseColor("#99B8C2"))
                setPadding(0, dp(2), 0, 0)
            })
        }
        return tvVal to box
    }

    private fun makeActionRowCard(strokeHex: String, onClick: () -> Unit): Triple<TextView, TextView, LinearLayout> {
        val tvTitle = TextView(this).apply {
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
        }
        val tvSub = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#99B8C2"))
            setPadding(0, dp(2), 0, 0)
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = makeCardDrawable("#B80C2229", strokeHex, 16)
            setPadding(dp(15), dp(14), dp(15), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            setOnClickListener { onClick() }
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(tvTitle)
            addView(tvSub)
        }
        card.addView(textCol)
        card.addView(TextView(this).apply {
            text = ">"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#6EE7B7"))
        })
        return Triple(tvTitle, tvSub, card)
    }

    private fun makeLangChip(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { onClick() }
        }
    }

    private fun styleLangChip(view: TextView, active: Boolean) {
        view.setTextColor(Color.parseColor(if (active) "#041318" else "#99B8C2"))
        view.background = if (active) {
            makeGradientDrawable("#2DD4BF", "#22D3EE", 9)
        } else {
            null
        }
    }

    private fun makeGlassCard(fillHex: String, strokeHex: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardDrawable(fillHex, strokeHex, 18)
            setPadding(dp(15), dp(14), dp(15), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
    }

    private fun makeLabel(): TextView {
        return TextView(this).apply {
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
            setPadding(0, 0, 0, dp(6))
        }
    }

    private fun makeSmallLabel(label: String): TextView {
        return TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(Color.parseColor("#99B8C2"))
            setPadding(0, 0, 0, dp(4))
        }
    }

    private fun makeInputBox(maxLen: Int, multiLine: Boolean = false): EditText {
        return EditText(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#F1F5F9"))
            setHintTextColor(Color.parseColor("#64748B"))
            background = makeCardDrawable("#AA07131E", "#442DD4BF", 12)
            setPadding(dp(12), dp(11), dp(12), dp(11))
            filters = arrayOf(InputFilter.LengthFilter(maxLen))
            if (multiLine) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                minLines = 2
                maxLines = 4
                gravity = Gravity.TOP or Gravity.START
            } else {
                isSingleLine = true
            }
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
