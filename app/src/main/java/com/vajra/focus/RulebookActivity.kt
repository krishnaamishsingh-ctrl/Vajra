package com.vajra.focus

import android.app.Activity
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
import com.vajra.focus.data.ProfileStore
import com.vajra.focus.ui.AuroraSkyView

class RulebookActivity : AppCompatActivity() {

    private data class RuleSection(
        val badge: String,
        val titleEn: String,
        val titleHi: String,
        val accentHex: String,
        val bulletsEn: List<String>,
        val bulletsHi: List<String>
    )

    private lateinit var profileStore: ProfileStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        window.statusBarColor = Color.parseColor("#050B14")
        window.navigationBarColor = Color.parseColor("#050B14")

        profileStore = ProfileStore(this)
        val isHinglish = intent.getBooleanExtra(EXTRA_FORCE_HINGLISH, profileStore.isHinglish)
        val requireAck = intent.getBooleanExtra(EXTRA_REQUIRE_ACK, false)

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
            text = "Vajra Rulebook"
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
        })

        headerTextWrap.addView(TextView(this).apply {
            text = if (isHinglish) {
                "Padhai aur Strict Mode ke saare pakke niyam"
            } else {
                "Clear rules for Study, Strict Mode & Rankings"
            }
            textSize = 12.5f
            setTextColor(Color.parseColor("#99B8C2"))
        })
        header.addView(headerTextWrap)
        container.addView(header)

        // Scrollable rules body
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
            setPadding(dp(16), dp(6), dp(16), dp(18))
        }

        val introBanner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardDrawable("#B80C2229", "#5522D3EE", 16)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        introBanner.addView(TextView(this).apply {
            text = "OFFLINE-FIRST • FAIR FOCUS"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#22D3EE"))
        })
        introBanner.addView(TextView(this).apply {
            text = if (isHinglish) {
                "Vajra tumhe focus mein rakhne ke liye bana hai. Strict Mode chalu hone par dhyan bhatkane wali cheezein ruk jaati hain taaki sirf padhai ho."
            } else {
                "Vajra is built to protect your study time. Once Strict Mode starts, distractions stay locked out so your session stays pure."
            }
            textSize = 13.5f
            setLineSpacing(dp(2).toFloat(), 1f)
            setTextColor(Color.parseColor("#D8E7EE"))
            setPadding(0, dp(6), 0, 0)
        })
        contentCol.addView(introBanner)

        for (section in buildSections()) {
            contentCol.addView(buildRuleCard(section, isHinglish))
        }

        scrollView.addView(contentCol)
        container.addView(scrollView)

        // Bottom action bar
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(16))
            background = makeCardDrawable("#D906111B", "#222DD4BF", 0)
        }
        val actionBtn = TextView(this).apply {
            text = when {
                requireAck && isHinglish -> "Main Niyam Samajh Gaya • Aage Badho"
                requireAck -> "I Understand • Continue"
                isHinglish -> "Band Karo"
                else -> "Close Rulebook"
            }
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#041318"))
            gravity = Gravity.CENTER
            background = makeGradientButtonDrawable("#2DD4BF", "#22D3EE", 14)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener {
                if (requireAck) {
                    profileStore.rulebookAccepted = true
                    setResult(Activity.RESULT_OK)
                }
                finish()
            }
        }
        bottomBar.addView(actionBtn)
        container.addView(bottomBar)

        root.addView(container)
        setContentView(root)
    }

    private fun buildRuleCard(section: RuleSection, isHinglish: Boolean): View {
        val accent = Color.parseColor(section.accentHex)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardDrawable("#BF0E1A26", "#332DD4BF", 18)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val badgeView = TextView(this).apply {
            text = section.badge
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(accent)
            background = makeCardDrawable("#22162C39", section.accentHex, 8)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        val titleView = TextView(this).apply {
            text = if (isHinglish) section.titleHi else section.titleEn
            textSize = 15.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
            setPadding(dp(10), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleRow.addView(badgeView)
        titleRow.addView(titleView)
        card.addView(titleRow)

        val bullets = if (isHinglish) section.bulletsHi else section.bulletsEn
        for ((idx, line) in bullets.withIndex()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, if (idx == 0) dp(10) else dp(7), 0, 0)
            }
            val dot = TextView(this).apply {
                text = "•"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(accent)
                setPadding(0, 0, dp(8), 0)
            }
            val body = TextView(this).apply {
                text = line
                textSize = 13f
                setLineSpacing(dp(2).toFloat(), 1f)
                setTextColor(Color.parseColor("#CBDCE4"))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(dot)
            row.addView(body)
            card.addView(row)
        }
        return card
    }

    private fun buildSections(): List<RuleSection> = listOf(
        RuleSection(
            badge = "01",
            titleEn = "Normal Mode vs Strict Mode",
            titleHi = "Normal Mode aur Strict Mode",
            accentHex = "#2DD4BF",
            bulletsEn = listOf(
                "Normal Mode: Free study with Timer, Pomodoro, Stopwatch, Profile editing, and Screen Time.",
                "Strict Mode: Blocks distracting apps, Chrome, YouTube Shorts/Reels, Quick Settings, Recents, Settings, and Play Store.",
                "Only Study Hub whitelisted content and Focus Desk stay open during Strict Mode."
            ),
            bulletsHi = listOf(
                "Normal Mode: Timer, Pomodoro, Stopwatch, Profile edit aur Screen Time aaram se use kar sakte ho.",
                "Strict Mode: Distracting apps, Chrome, Shorts/Reels, Quick Settings, Recents, Settings aur Play Store block ho jaate hain.",
                "Strict Mode mein sirf Study Hub ka allowed content aur Focus Desk hi khulte hain."
            )
        ),
        RuleSection(
            badge = "02",
            titleEn = "Leaderboard Timer Rule",
            titleHi = "Leaderboard Timer Ka Niyam",
            accentHex = "#22D3EE",
            bulletsEn = listOf(
                "ONLY Strict Mode active time counts toward your permanent leaderboard rank, hours, and streak.",
                "Stopwatch time never counts toward the leaderboard — even when running alongside Strict Mode.",
                "Daily stats reset at 12:00 AM local time. Your lifetime Strict Mode hours never reset."
            ),
            bulletsHi = listOf(
                "Leaderboard rank, total hours aur streak mein SIRF Strict Mode ka timer judta hai.",
                "Stopwatch ka time kabhi nahi judta — chahe Strict Mode ke saath hi kyun na chal raha ho.",
                "Daily stats raat 12:00 AM par reset hote hain, par lifetime Strict Mode hours hamesha save rehte hain."
            )
        ),
        RuleSection(
            badge = "03",
            titleEn = "Calls, Alerts & WhatsApp Auto-Reply",
            titleHi = "Calls, Notifications & WhatsApp Reply",
            accentHex = "#6EE7B7",
            bulletsEn = listOf(
                "Non-essential notifications stay silenced while Strict Mode is active.",
                "Incoming SIM and carrier video calls are blocked except emergency numbers: 112, 100, and 108.",
                "WhatsApp calls/messages use your custom auto-reply with a 5-minute cooldown (works when notification reply is available)."
            ),
            bulletsHi = listOf(
                "Strict Mode ke dauran faltu notifications chup rehte hain.",
                "Incoming SIM aur video calls block rahengi — sirf emergency numbers 112, 100 aur 108 allowed hain.",
                "WhatsApp ke liye tumhara custom auto-reply 5-minute cooldown ke saath bheja jata hai (jab notification reply support ho)."
            )
        ),
        RuleSection(
            badge = "04",
            titleEn = "Security & Anti-Bypass",
            titleHi = "Security aur Anti-Bypass",
            accentHex = "#F59E0B",
            bulletsEn = listOf(
                "Device Admin uninstall guard and force-stop protection stay active in Strict Mode.",
                "Restarting the phone or changing date/time will not clear an active Strict Mode lock.",
                "Ending Strict Mode early is protected against accidental or unauthorized unlocking."
            ),
            bulletsHi = listOf(
                "Strict Mode mein Device Admin uninstall guard aur force-stop protection chalu rehta hai.",
                "Phone restart karne ya date/time badalne se chalta hua Strict Mode lock nahi tutega.",
                "Strict Mode ko beech mein band karna protected rakha gaya hai taaki koi aasaani se lock na tod sake."
            )
        ),
        RuleSection(
            badge = "05",
            titleEn = "Breaks & Facts (No Quizzes)",
            titleHi = "Breaks aur Interesting Facts",
            accentHex = "#2DD4BF",
            bulletsEn = listOf(
                "Short 30-second study breaks show interesting science and space facts to refresh your mind.",
                "Repeated wrong unlock attempts trigger a 60-second cooldown with facts — no quizzes anywhere.",
                "You can turn 30-second auto-breaks ON or OFF anytime from Profile in Normal Mode."
            ),
            bulletsHi = listOf(
                "30-second ke chhote breaks par dimaag fresh rakhne ke liye interesting facts dikhaye jaate hain.",
                "Galat unlock attempts par 60-second cooldown ke dauran bhi sirf facts aate hain — quiz kahin nahi hota.",
                "Auto-break ON ya OFF karne ka option Normal Mode mein Profile page par milta hai."
            )
        ),
        RuleSection(
            badge = "06",
            titleEn = "Profile & Offline Privacy",
            titleHi = "Profile aur Offline Privacy",
            accentHex = "#22D3EE",
            bulletsEn = listOf(
                "No account or login needed. Your unique display name locks permanently after first setup.",
                "Your daily study target, estimated usage, auto-reply message, and language can be edited in Normal Mode.",
                "All study records stay locally on this device."
            ),
            bulletsHi = listOf(
                "Koi login nahi chahiye. Pehli baar save hone ke baad tumhara unique naam permanent lock ho jata hai.",
                "Daily target, estimated YouTube/Instagram usage, WhatsApp auto-reply aur language Normal Mode mein edit ho sakte hain.",
                "Saara data sirf tumhare phone par offline save rehta hai."
            )
        )
    )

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

    companion object {
        const val EXTRA_REQUIRE_ACK = "extra_require_ack"
        const val EXTRA_FORCE_HINGLISH = "extra_force_hinglish"
    }
}
