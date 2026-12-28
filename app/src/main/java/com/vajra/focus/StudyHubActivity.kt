package com.vajra.focus

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.vajra.focus.data.StrictLockStore

class StudyHubActivity : AppCompatActivity() {

    private lateinit var store: StrictLockStore

    private lateinit var lockBanner: TextView
    private lateinit var switchShorts: SwitchCompat

    private lateinit var inputChannel: EditText
    private lateinit var btnAddChannel: TextView
    private lateinit var channelsContainer: LinearLayout

    private lateinit var inputVideo: EditText
    private lateinit var btnAddVideo: TextView
    private lateinit var videosContainer: LinearLayout

    private lateinit var inputWebsite: EditText
    private lateinit var btnAddWebsite: TextView
    private lateinit var websitesContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = StrictLockStore(this)

        window.statusBarColor = Color.parseColor(COLOR_BG)
        window.navigationBarColor = Color.parseColor(COLOR_BG)

        setContentView(buildContentView())
        renderAll()
    }

    override fun onResume() {
        super.onResume()
        renderAll()
    }

    private fun buildContentView(): View {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor(COLOR_BG))
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(28))
        }
        scroll.addView(root)

        // Header bar
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val btnBack = makeButton(
            text = "← Back",
            fillHex = COLOR_ELEVATED,
            textHex = COLOR_TEXT_PRIMARY,
            strokeHex = COLOR_BORDER
        ) { finish() }
        header.addView(
            btnBack,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(38)
            )
        )

        val titleView = TextView(this).apply {
            text = "Study Hub (Whitelist)"
            setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(12), 0, 0, 0)
        }
        header.addView(
            titleView,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        root.addView(header)

        // Lock banner shown during Strict Mode
        lockBanner = TextView(this).apply {
            text = "Strict Mode ON — Whitelist locked hai. Sirf saved items open honge."
            setTextColor(Color.parseColor(COLOR_STRICT))
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            background = roundedShape(COLOR_STRICT_DIM, 12, COLOR_STRICT, 1)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            visibility = View.GONE
        }
        root.addView(lockBanner, marginTopParams(14))

        // Study Channel Shorts toggle card
        val shortsCard = createCardContainer()
        val shortsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val shortsTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        shortsTextCol.addView(TextView(this).apply {
            text = "Allow Study Channel Shorts"
            setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
        })
        shortsTextCol.addView(TextView(this).apply {
            text = "OFF rakhna best hai. ON karne par sirf saved channels ke Shorts allow honge."
            setTextColor(Color.parseColor(COLOR_TEXT_SECONDARY))
            textSize = 12f
            setPadding(0, dp(2), dp(8), 0)
        })
        shortsRow.addView(
            shortsTextCol,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        switchShorts = SwitchCompat(this)
        shortsRow.addView(switchShorts)
        shortsCard.addView(shortsRow)
        root.addView(shortsCard, marginTopParams(14))

        // Section 1: Whitelisted YouTube Channels
        val channelsCard = createCardContainer()
        addSectionHeader(
            parent = channelsCard,
            title = "YouTube Study Channels",
            subtitle = "Handle ya link daalo (jaise @PhysicsWallah)"
        )
        inputChannel = createInput("e.g. @PhysicsWallah")
        btnAddChannel = makeButton("Add", COLOR_PRIMARY, COLOR_BG) { onAddChannelClicked() }
        channelsCard.addView(createInputRow(inputChannel, btnAddChannel), marginTopParams(10))
        channelsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        channelsCard.addView(channelsContainer, marginTopParams(10))
        root.addView(channelsCard, marginTopParams(14))

        // Section 2: Specific YouTube Lecture URLs
        val videosCard = createCardContainer()
        addSectionHeader(
            parent = videosCard,
            title = "YouTube Lecture Videos",
            subtitle = "Kisi specific lecture video ka link paste karo"
        )
        inputVideo = createInput("https://youtu.be/... ya watch?v=...")
        btnAddVideo = makeButton("Add", COLOR_PRIMARY, COLOR_BG) { onAddVideoClicked() }
        videosCard.addView(createInputRow(inputVideo, btnAddVideo), marginTopParams(10))
        videosContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        videosCard.addView(videosContainer, marginTopParams(10))
        root.addView(videosCard, marginTopParams(14))

        // Section 3: Whitelisted Study Websites
        val websitesCard = createCardContainer()
        addSectionHeader(
            parent = websitesCard,
            title = "Study Websites",
            subtitle = "Domain daalo (jaise learntopper.com, pw.live, ncert.nic.in). YouTube yahan mat daalo."
        )
        inputWebsite = createInput("e.g. learntopper.com")
        btnAddWebsite = makeButton("Add", COLOR_PRIMARY, COLOR_BG) { onAddWebsiteClicked() }
        websitesCard.addView(createInputRow(inputWebsite, btnAddWebsite), marginTopParams(10))
        websitesContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        websitesCard.addView(websitesContainer, marginTopParams(10))
        root.addView(websitesCard, marginTopParams(14))

        return scroll
    }

    private fun renderAll() {
        val isLocked = store.isStrictCurrentlyEnforced()

        lockBanner.visibility = if (isLocked) View.VISIBLE else View.GONE

        switchShorts.setOnCheckedChangeListener(null)
        switchShorts.isChecked = store.allowStudyChannelShorts
        switchShorts.isEnabled = !isLocked
        switchShorts.alpha = if (isLocked) 0.55f else 1f
        switchShorts.setOnCheckedChangeListener { _, isChecked ->
            if (!store.isStrictCurrentlyEnforced()) {
                store.allowStudyChannelShorts = isChecked
            } else {
                switchShorts.isChecked = store.allowStudyChannelShorts
                toast("Strict Mode mein change nahi kar sakte")
            }
        }

        setInputLocked(inputChannel, btnAddChannel, isLocked)
        setInputLocked(inputVideo, btnAddVideo, isLocked)
        setInputLocked(inputWebsite, btnAddWebsite, isLocked)

        renderItems(
            container = channelsContainer,
            items = store.getAllowedChannels().sorted(),
            emptyText = "Abhi koi YouTube channel add nahi hai.",
            isLocked = isLocked,
            mode = StudyPlayerActivity.MODE_CHANNEL,
            onDelete = { item ->
                store.removeAllowedChannel(item)
                renderAll()
            }
        )

        renderItems(
            container = videosContainer,
            items = store.getAllowedVideoUrls().sorted(),
            emptyText = "Abhi koi lecture video link add nahi hai.",
            isLocked = isLocked,
            mode = StudyPlayerActivity.MODE_VIDEO,
            onDelete = { item ->
                store.removeAllowedVideoUrl(item)
                renderAll()
            }
        )

        renderItems(
            container = websitesContainer,
            items = store.getAllowedWebsites().sorted(),
            emptyText = "Abhi koi study website add nahi hai.",
            isLocked = isLocked,
            mode = StudyPlayerActivity.MODE_WEBSITE,
            onDelete = { item ->
                store.removeAllowedWebsite(item)
                renderAll()
            }
        )
    }

    private fun onAddChannelClicked() {
        if (store.isStrictCurrentlyEnforced()) {
            toast("Strict Mode ON hai — channel add nahi ho sakta")
            return
        }
        val raw = inputChannel.text.toString().trim()
        val added = store.addAllowedChannel(raw)
        if (added == null) {
            toast("Valid channel handle ya link daalo (jaise @PhysicsWallah)")
            return
        }
        inputChannel.setText("")
        toast("Added: $added")
        renderAll()
    }

    private fun onAddVideoClicked() {
        if (store.isStrictCurrentlyEnforced()) {
            toast("Strict Mode ON hai — video add nahi ho sakta")
            return
        }
        val raw = inputVideo.text.toString().trim()
        val result = validateYouTubeVideoUrl(raw, store.allowStudyChannelShorts)
        if (result.first == null) {
            toast(result.second ?: "Valid YouTube video URL daalo")
            return
        }
        store.addAllowedVideoUrl(result.first!!)
        inputVideo.setText("")
        toast("Lecture link add ho gaya")
        renderAll()
    }

    private fun onAddWebsiteClicked() {
        if (store.isStrictCurrentlyEnforced()) {
            toast("Strict Mode ON hai — website add nahi ho sakti")
            return
        }
        val raw = inputWebsite.text.toString().trim()
        val added = store.addAllowedWebsite(raw)
        if (added == null) {
            toast("Valid website domain daalo (YouTube links upar wale section mein daalo)")
            return
        }
        inputWebsite.setText("")
        toast("Added: $added")
        renderAll()
    }

    private fun validateYouTubeVideoUrl(raw: String, allowShorts: Boolean): Pair<String?, String?> {
        if (raw.isEmpty() || raw.contains(" ")) {
            return null to "Valid YouTube video URL daalo"
        }
        val candidate = if (raw.contains("://")) raw else "https://$raw"
        return try {
            val uri = Uri.parse(candidate)
            val host = uri.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.")
                ?: return null to "Invalid URL"
            val path = uri.path.orEmpty().lowercase()
            when {
                host == "youtu.be" && path.length > 1 -> candidate to null
                host == "youtube.com" || host == "youtube-nocookie.com" -> {
                    when {
                        path.startsWith("/shorts/") -> {
                            if (allowShorts) candidate to null
                            else null to "Shorts OFF hain — sirf lecture URL daalo ya Shorts toggle ON karo"
                        }
                        path == "/watch" && !uri.getQueryParameter("v").isNullOrBlank() -> candidate to null
                        path.startsWith("/embed/") || path.startsWith("/live/") -> candidate to null
                        else -> null to "Sirf YouTube video ka link daalo (watch, youtu.be ya live)"
                    }
                }
                else -> null to "Yeh YouTube video link nahi lag raha"
            }
        } catch (_: Exception) {
            null to "Invalid URL"
        }
    }

    private fun renderItems(
        container: LinearLayout,
        items: List<String>,
        emptyText: String,
        isLocked: Boolean,
        mode: String,
        onDelete: (String) -> Unit
    ) {
        container.removeAllViews()
        if (items.isEmpty()) {
            container.addView(TextView(this).apply {
                text = emptyText
                setTextColor(Color.parseColor(COLOR_TEXT_SECONDARY))
                textSize = 12f
                setPadding(dp(2), dp(4), dp(2), dp(2))
            })
            return
        }

        items.forEach { item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedShape(COLOR_ELEVATED, 10, COLOR_BORDER, 1)
                setPadding(dp(12), dp(8), dp(8), dp(8))
            }

            val label = TextView(this).apply {
                text = item
                setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
                textSize = 13f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
                setOnClickListener { openInStudyPlayer(mode, item) }
            }
            row.addView(
                label,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )

            val btnOpen = makeButton("Open", COLOR_PRIMARY_DIM, COLOR_PRIMARY, COLOR_PRIMARY) {
                openInStudyPlayer(mode, item)
            }
            row.addView(
                btnOpen,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)).apply {
                    marginStart = dp(8)
                }
            )

            if (!isLocked) {
                val btnDel = makeButton("✕", COLOR_STRICT_DIM, COLOR_STRICT) {
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Remove item?")
                        .setMessage(item)
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Remove") { _, _ -> onDelete(item) }
                        .show()
                }
                row.addView(
                    btnDel,
                    LinearLayout.LayoutParams(dp(34), dp(32)).apply {
                        marginStart = dp(6)
                    }
                )
            }

            container.addView(row, marginTopParams(8))
        }
    }

    private fun openInStudyPlayer(mode: String, value: String) {
        val intent = Intent(this, StudyPlayerActivity::class.java).apply {
            putExtra(StudyPlayerActivity.EXTRA_MODE, mode)
            putExtra(StudyPlayerActivity.EXTRA_VALUE, value)
        }
        startActivity(intent)
    }

    private fun setInputLocked(input: EditText, button: TextView, locked: Boolean) {
        input.isEnabled = !locked
        input.alpha = if (locked) 0.5f else 1f
        button.isEnabled = !locked
        button.alpha = if (locked) 0.45f else 1f
    }

    private fun createCardContainer(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedShape(COLOR_SURFACE, 14, COLOR_BORDER, 1)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
    }

    private fun addSectionHeader(parent: LinearLayout, title: String, subtitle: String) {
        parent.addView(TextView(this).apply {
            text = title
            setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
        })
        parent.addView(TextView(this).apply {
            text = subtitle
            setTextColor(Color.parseColor(COLOR_TEXT_SECONDARY))
            textSize = 12f
            setPadding(0, dp(2), 0, 0)
        })
    }

    private fun createInput(hintText: String): EditText {
        return EditText(this).apply {
            hint = hintText
            setHintTextColor(Color.parseColor(COLOR_TEXT_SECONDARY))
            setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
            textSize = 13f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            background = roundedShape(COLOR_ELEVATED, 10, COLOR_BORDER, 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
    }

    private fun createInputRow(input: EditText, button: TextView): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                input,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            addView(
                button,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(42)).apply {
                    marginStart = dp(8)
                }
            )
        }
    }

    private fun makeButton(
        text: String,
        fillHex: String,
        textHex: String,
        strokeHex: String? = null,
        onClick: () -> Unit
    ): TextView {
        val shape = roundedShape(fillHex, 10, strokeHex, 1)
        val ripple = RippleDrawable(
            ColorStateList.valueOf(Color.parseColor("#33FFFFFF")),
            shape,
            shape
        )
        return TextView(this).apply {
            this.text = text
            setTextColor(Color.parseColor(textHex))
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = ripple
            setPadding(dp(14), dp(6), dp(14), dp(6))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    private fun roundedShape(
        fillHex: String,
        radiusDp: Int,
        strokeHex: String? = null,
        strokeDp: Int = 1
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(fillHex))
            if (strokeHex != null) {
                setStroke(dp(strokeDp), Color.parseColor(strokeHex))
            }
        }
    }

    private fun marginTopParams(topDp: Int): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(topDp)
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val COLOR_BG = "#0B0F19"
        private const val COLOR_SURFACE = "#131A2B"
        private const val COLOR_ELEVATED = "#1C253B"
        private const val COLOR_BORDER = "#2A3654"
        private const val COLOR_PRIMARY = "#38BDF8"
        private const val COLOR_PRIMARY_DIM = "#16324A"
        private const val COLOR_STRICT = "#EF4444"
        private const val COLOR_STRICT_DIM = "#3A161D"
                private const val COLOR_TEXT_PRIMARY = "#E2E8F0"
        private const val COLOR_TEXT_SECONDARY = "#94A3B8"
    }
}

