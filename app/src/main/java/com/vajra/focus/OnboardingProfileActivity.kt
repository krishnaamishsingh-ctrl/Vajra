package com.vajra.focus

import android.app.Activity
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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.vajra.focus.data.ProfileStore
import com.vajra.focus.ui.AuroraSkyView

class OnboardingProfileActivity : AppCompatActivity() {

    private lateinit var profileStore: ProfileStore
    private lateinit var tvSubtitle: TextView
    private lateinit var btnLangEn: TextView
    private lateinit var btnLangHi: TextView
    private lateinit var tvNameLabel: TextView
    private lateinit var tvNameHint: TextView
    private lateinit var etName: EditText
    private lateinit var tvTargetLabel: TextView
    private lateinit var etTarget: EditText
    private lateinit var tvUsageLabel: TextView
    private lateinit var tvYtLabel: TextView
    private lateinit var etYoutube: EditText
    private lateinit var tvIgLabel: TextView
    private lateinit var etInstagram: EditText
    private lateinit var tvReplyLabel: TextView
    private lateinit var tvReplyHint: TextView
    private lateinit var etAutoReply: EditText
    private lateinit var tvRulebookTitle: TextView
    private lateinit var tvRulebookSub: TextView
    private lateinit var tvRulebookStatus: TextView
    private lateinit var tvError: TextView
    private lateinit var btnSave: TextView
    private val presetChips = mutableListOf<Pair<Int, TextView>>()

    private var isHinglish: Boolean = true
    private var isRulebookDone: Boolean = false

    private val rulebookLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK || profileStore.rulebookAccepted) {
            isRulebookDone = true
            hideError()
            updateRulebookCard()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        window.statusBarColor = Color.parseColor("#050B14")
        window.navigationBarColor = Color.parseColor("#050B14")

        profileStore = ProfileStore(this)
        if (profileStore.isSetupComplete) {
            openMainAndFinish()
            return
        }

        isHinglish = profileStore.isHinglish
        isRulebookDone = profileStore.rulebookAccepted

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

        val scrollView = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(22), dp(18), dp(20))
        }

        // Header + Language switch
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = "Vajra"
            textSize = 28f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
        })
        tvSubtitle = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#99B8C2"))
        }
        titleCol.addView(tvSubtitle)
        headerRow.addView(titleCol)

        val langWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = makeCardDrawable("#AA0A1722", "#442DD4BF", 12)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        btnLangEn = makeLangChip("EN") {
            if (isHinglish) {
                isHinglish = false
                applyLanguage()
            }
        }
        btnLangHi = makeLangChip("Hinglish") {
            if (!isHinglish) {
                isHinglish = true
                applyLanguage()
            }
        }
        langWrap.addView(btnLangEn)
        langWrap.addView(btnLangHi)
        headerRow.addView(langWrap)
        content.addView(headerRow)

        // Card 1: Permanent Unique Name
        val nameCard = makeGlassCard()
        tvNameLabel = makeLabel("#F1F5F9")
        nameCard.addView(tvNameLabel)
        etName = makeInputBox(maxLen = ProfileStore.MAX_NAME_LEN).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            if (profileStore.isNameLocked && profileStore.displayName.isNotBlank()) {
                setText(profileStore.displayName)
                isEnabled = false
                alpha = 0.7f
            }
        }
        nameCard.addView(etName)
        tvNameHint = TextView(this).apply {
            textSize = 11.5f
            setTextColor(Color.parseColor("#F59E0B"))
            setPadding(0, dp(6), 0, 0)
        }
        nameCard.addView(tvNameHint)
        content.addView(nameCard)

        // Card 2: Daily Study Target
        val targetCard = makeGlassCard()
        tvTargetLabel = makeLabel("#F1F5F9")
        targetCard.addView(tvTargetLabel)
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(8))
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
                    etTarget.setText(mins.toString())
                    etTarget.setSelection(etTarget.text.length)
                    updatePresetChips(mins)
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
        updatePresetChips(profileStore.dailyTargetMinutes)
        content.addView(targetCard)

        // Card 3: Estimated YouTube & Instagram Usage
        val usageCard = makeGlassCard()
        tvUsageLabel = makeLabel("#F1F5F9")
        usageCard.addView(tvUsageLabel)
        val usageRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, 0)
        }
        val ytCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(8)
            }
        }
        tvYtLabel = makeSmallLabel()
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
        tvIgLabel = makeSmallLabel()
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

        // Card 4: WhatsApp Auto-Reply
        val replyCard = makeGlassCard()
        tvReplyLabel = makeLabel("#F1F5F9")
        replyCard.addView(tvReplyLabel)
        etAutoReply = makeInputBox(maxLen = ProfileStore.MAX_REPLY_LEN, multiLine = true).apply {
            setText(profileStore.whatsappAutoReply)
        }
        replyCard.addView(etAutoReply)
        tvReplyHint = TextView(this).apply {
            textSize = 11.5f
            setTextColor(Color.parseColor("#99B8C2"))
            setPadding(0, dp(6), 0, 0)
        }
        replyCard.addView(tvReplyHint)
        content.addView(replyCard)

        // Card 5: Rulebook confirmation
        val ruleCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = makeCardDrawable("#B80C2229", "#5522D3EE", 16)
            setPadding(dp(15), dp(14), dp(15), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            setOnClickListener { openRulebook() }
        }
        val ruleTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(10)
            }
        }
        tvRulebookTitle = TextView(this).apply {
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
        }
        tvRulebookSub = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#99B8C2"))
            setPadding(0, dp(2), 0, 0)
        }
        ruleTextCol.addView(tvRulebookTitle)
        ruleTextCol.addView(tvRulebookSub)
        tvRulebookStatus = TextView(this).apply {
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        ruleCard.addView(ruleTextCol)
        ruleCard.addView(tvRulebookStatus)
        content.addView(ruleCard)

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

        // Bottom submit bar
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
            background = makeGradientButtonDrawable("#2DD4BF", "#22D3EE", 14)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { handleSave() }
        }
        bottomBar.addView(btnSave)
        container.addView(bottomBar)

        root.addView(container)
        setContentView(root)
        applyLanguage()
    }
    private fun applyLanguage() {
        tvSubtitle.text = if (isHinglish) {
            "Offline profile setup • Sirf ek baar"
        } else {
            "Offline profile setup • One-time only"
        }
        styleLangChip(btnLangEn, !isHinglish)
        styleLangChip(btnLangHi, isHinglish)

        tvNameLabel.text = if (isHinglish) "Unique Naam (Leaderboard)" else "Unique Name (Leaderboard)"
        etName.hint = if (isHinglish) "Apna naam likho (e.g. Krishna)" else "Enter your name (e.g. Krishna)"
        tvNameHint.text = if (isHinglish) {
            "Save hone ke baad yeh naam permanent lock ho jayega."
        } else {
            "Once saved, your name is permanently locked."
        }

        tvTargetLabel.text = if (isHinglish) "Roz Padhai Ka Target (minutes)" else "Daily Study Target (minutes)"
        etTarget.hint = if (isHinglish) "15 se 960 min" else "15 to 960 min"

        tvUsageLabel.text = if (isHinglish) "Andazan Daily Usage (minutes)" else "Estimated Daily Usage (minutes)"
        tvYtLabel.text = "YouTube (min)"
        tvIgLabel.text = "Instagram (min)"
        etYoutube.hint = "0 - 960"
        etInstagram.hint = "0 - 960"

        tvReplyLabel.text = "WhatsApp Auto-Reply Message"
        etAutoReply.hint = if (isHinglish) "Strict Mode ka auto-reply message..." else "Auto-reply for Strict Mode..."
        tvReplyHint.text = if (isHinglish) {
            "Ise baad mein Normal Mode ke Profile page se badal sakte ho."
        } else {
            "You can edit this later in Profile during Normal Mode."
        }

        tvRulebookTitle.text = "Vajra Rulebook"
        updateRulebookCard()
        btnSave.text = if (isHinglish) "Save & Shuru Karo" else "Save & Start Vajra"
    }

    private fun updateRulebookCard() {
        if (isRulebookDone) {
            tvRulebookSub.text = if (isHinglish) "Rules padh liye • Dobara dekho" else "Rules accepted • Tap to review"
            tvRulebookStatus.text = if (isHinglish) "Padh liya" else "Accepted"
            tvRulebookStatus.setTextColor(Color.parseColor("#041318"))
            tvRulebookStatus.background = makeCardDrawable("#6EE7B7", "#6EE7B7", 10)
        } else {
            tvRulebookSub.text = if (isHinglish) "Padhne aur accept karne ke liye tap karo" else "Tap to read and accept rules"
            tvRulebookStatus.text = "Open"
            tvRulebookStatus.setTextColor(Color.parseColor("#22D3EE"))
            tvRulebookStatus.background = makeCardDrawable("#22162C39", "#5522D3EE", 10)
        }
    }

    private fun openRulebook() {
        val intent = Intent(this, RulebookActivity::class.java).apply {
            putExtra(RulebookActivity.EXTRA_REQUIRE_ACK, true)
            putExtra(RulebookActivity.EXTRA_FORCE_HINGLISH, isHinglish)
        }
        rulebookLauncher.launch(intent)
    }

    private fun handleSave() {
        val rawName = if (profileStore.isNameLocked && profileStore.displayName.isNotBlank()) {
            profileStore.displayName
        } else {
            etName.text.toString()
        }
        val cleanName = ProfileStore.sanitizeName(rawName)
        if (cleanName.length < ProfileStore.MIN_NAME_LEN) {
            showError(if (isHinglish) "Kam se kam 2 letters ka naam likho." else "Enter a name with at least 2 characters.")
            return
        }

        val targetMin = etTarget.text.toString().trim().toIntOrNull()
        if (targetMin == null || targetMin !in 15..960) {
            showError(if (isHinglish) "Daily target 15 se 960 minutes ke beech rakho." else "Daily target must be between 15 and 960 minutes.")
            return
        }

        val ytMin = (etYoutube.text.toString().trim().toIntOrNull() ?: 0).coerceIn(0, 960)
        val igMin = (etInstagram.text.toString().trim().toIntOrNull() ?: 0).coerceIn(0, 960)
        val reply = etAutoReply.text.toString().trim().ifBlank { ProfileStore.DEFAULT_WA_REPLY }

        if (!isRulebookDone) {
            showError(if (isHinglish) "Pehle Vajra Rulebook khol kar accept karo." else "Please open and accept the Vajra Rulebook first.")
            return
        }

        val saved = profileStore.completeInitialSetup(
            name = cleanName,
            targetMinutes = targetMin,
            youtubeMinutes = ytMin,
            instagramMinutes = igMin,
            autoReply = reply,
            hinglish = isHinglish
        )
        if (!saved) {
            showError(if (isHinglish) "Naam save nahi hua. Dobara try karo." else "Could not save profile. Please try again.")
            return
        }

        hideError()
        Toast.makeText(
            this,
            if (isHinglish) "Swagat hai, $cleanName!" else "Welcome, $cleanName!",
            Toast.LENGTH_SHORT
        ).show()
        openMainAndFinish()
    }

    private fun openMainAndFinish() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        startActivity(intent)
        finish()
    }

    private fun showError(msg: String) {
        tvError.text = msg
        tvError.visibility = View.VISIBLE
    }

    private fun hideError() {
        tvError.visibility = View.GONE
    }

    private fun updatePresetChips(selectedMins: Int) {
        for ((mins, view) in presetChips) {
            val active = mins == selectedMins
            view.setTextColor(Color.parseColor(if (active) "#041318" else "#CBDCE4"))
            view.background = if (active) {
                makeGradientButtonDrawable("#2DD4BF", "#22D3EE", 10)
            } else {
                makeCardDrawable("#880A1722", "#332DD4BF", 10)
            }
        }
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
            makeGradientButtonDrawable("#2DD4BF", "#22D3EE", 9)
        } else {
            null
        }
    }

    private fun makeGlassCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardDrawable("#BF0E1A26", "#332DD4BF", 18)
            setPadding(dp(15), dp(14), dp(15), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
    }

    private fun makeLabel(colorHex: String): TextView {
        return TextView(this).apply {
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(colorHex))
            setPadding(0, 0, 0, dp(6))
        }
    }

    private fun makeSmallLabel(): TextView {
        return TextView(this).apply {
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

    private fun makeGradientButtonDrawable(startHex: String, endHex: String, radiusDp: Int): GradientDrawable {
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
