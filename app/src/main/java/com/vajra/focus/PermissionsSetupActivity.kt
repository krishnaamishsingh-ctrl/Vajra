package com.vajra.focus

import android.Manifest
import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.app.role.RoleManager
import android.content.ComponentName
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
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.vajra.focus.data.StrictLockStore
import com.vajra.focus.service.VajraAccessibilityService
import com.vajra.focus.service.VajraCallScreeningService
import com.vajra.focus.service.VajraDeviceAdminReceiver
import com.vajra.focus.service.VajraNotificationListener

class PermissionsSetupActivity : AppCompatActivity() {

    private data class PermissionRowRefs(
        val badge: TextView,
        val button: TextView
    )

    private lateinit var store: StrictLockStore
    private lateinit var lockBanner: TextView
    private lateinit var summaryCard: LinearLayout
    private lateinit var summaryTitle: TextView
    private lateinit var summaryDetail: TextView

    private lateinit var accessibilityRow: PermissionRowRefs
    private lateinit var notifAccessRow: PermissionRowRefs
    private lateinit var deviceAdminRow: PermissionRowRefs
    private lateinit var callRoleRow: PermissionRowRefs
    private lateinit var contactsRow: PermissionRowRefs
    private lateinit var postNotifRow: PermissionRowRefs
    private lateinit var batteryRow: PermissionRowRefs

    private lateinit var switchBlockNotifications: SwitchCompat
    private lateinit var switchBlockCalls: SwitchCompat

    private val postNotifLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        toast(if (granted) "Notification permission ON" else "Notification permission denied")
        renderAll()
    }

    private val contactsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        toast(if (granted) "Contacts permission ON" else "Contacts permission denied")
        renderAll()
    }

    private val callRoleLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        renderAll()
    }

    private val deviceAdminLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        renderAll()
    }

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
        header.addView(
            makeButton("← Back", COLOR_ELEVATED, COLOR_TEXT_PRIMARY, COLOR_BORDER) { finish() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(38))
        )
        header.addView(
            TextView(this).apply {
                text = "Permissions & Shields"
                setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
                textSize = 20f
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(12), 0, 0, 0)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        root.addView(header)

        // Subtitle
        root.addView(
            TextView(this).apply {
                text = "Asli Strict Mode lock ke liye neeche wale shields ON karo."
                setTextColor(Color.parseColor(COLOR_TEXT_SECONDARY))
                textSize = 13f
            },
            marginTopParams(10)
        )

        // A-to-Z Shields summary card
        summaryCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedShape(COLOR_SURFACE, 12, COLOR_BORDER, 1)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        summaryTitle = TextView(this).apply {
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
        }
        summaryDetail = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor(COLOR_TEXT_SECONDARY))
        }
        summaryCard.addView(summaryTitle)
        summaryCard.addView(summaryDetail, marginTopParams(4))
        root.addView(summaryCard, marginTopParams(12))

        // Strict lock banner
        lockBanner = TextView(this).apply {
            text = "Strict Mode ON hai — ab permissions ya shields change nahi honge."
            setTextColor(Color.parseColor(COLOR_STRICT))
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            background = roundedShape(COLOR_STRICT_DIM, 12, COLOR_STRICT, 1)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            visibility = View.GONE
        }
        root.addView(lockBanner, marginTopParams(12))

        // 1. Accessibility Blocker
        val (accCard, accRefs) = buildPermissionCard(
            title = "1. Accessibility Blocker (Zaroori)",
            desc = "Apps, Shorts/Reels, Chrome, Recent Apps, Quick Settings aur Settings bypass ko block karta hai.",
            buttonText = "Open Settings"
        ) {
            if (guardNotStrict()) {
                openIntentSafely(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                toast("List mein Vajra dhoondh kar ON karo")
            }
        }
        accessibilityRow = accRefs
        root.addView(accCard, marginTopParams(14))

        // 2. Notification Shield + toggle
        val (notifCard, notifRefs) = buildPermissionCard(
            title = "2. Notification Access",
            desc = "Strict Mode mein distracting notifications, pop-ups hatata hai aur WhatsApp call decline/auto-reply handle karta hai.",
            buttonText = "Allow Access"
        ) {
            if (guardNotStrict()) {
                openIntentSafely(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                toast("Vajra Notification Shield ON karo")
            }
        }
        notifAccessRow = notifRefs
        switchBlockNotifications = SwitchCompat(this)
        notifCard.addView(
            createToggleRow("Block notifications during Focus/Strict Mode", switchBlockNotifications),
            marginTopParams(10)
        )
        root.addView(notifCard, marginTopParams(12))

        // 3. Device Admin Uninstall Guard
        val (adminCard, adminRefs) = buildPermissionCard(
            title = "3. Uninstall Guard (Device Admin)",
            desc = "Strict Mode mein galti se ya jaldi mein Vajra uninstall hone se bachata hai.",
            buttonText = "Activate"
        ) {
            if (!guardNotStrict()) return@buildPermissionCard
            if (VajraDeviceAdminReceiver.isAdminActive(this)) {
                toast("Uninstall Guard pehle se ON hai")
            } else {
                val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                    putExtra(
                        DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                        VajraDeviceAdminReceiver.getComponentName(this@PermissionsSetupActivity)
                    )
                    putExtra(
                        DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "Strict Mode active hone par Vajra ko uninstall hone se protect karta hai."
                    )
                }
                try {
                    deviceAdminLauncher.launch(intent)
                } catch (_: Exception) {
                    toast("Device Admin screen open nahi hui")
                }
            }
        }
        deviceAdminRow = adminRefs
        root.addView(adminCard, marginTopParams(12))

        // 4. Call Screening + toggle
        val (callCard, callRefs) = buildPermissionCard(
            title = "4. Incoming Call Blocker (Optional)",
            desc = "Toggle ON rakhne par Strict Mode mein SIM aur video calls reject hongi (sirf 112, 100, 108 allow; call log save rahega).",
            buttonText = "Set Role"
        ) {
            if (!guardNotStrict()) return@buildPermissionCard
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                toast("Call blocking Android 10+ par supported hai")
                return@buildPermissionCard
            }
            if (VajraCallScreeningService.isCallScreeningRoleHeld(this)) {
                toast("Call screening role pehle se ON hai")
                return@buildPermissionCard
            }
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
                try {
                    callRoleLauncher.launch(
                        roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
                    )
                } catch (_: Exception) {
                    toast("Call Screening screen open nahi hui")
                }
            } else {
                toast("Is device par Call Screening role available nahi hai")
            }
        }
        callRoleRow = callRefs
        switchBlockCalls = SwitchCompat(this)
        callCard.addView(
            createToggleRow("Reject incoming calls in Strict Mode", switchBlockCalls),
            marginTopParams(10)
        )
        root.addView(callCard, marginTopParams(12))

        // 5. Contacts Access (Call Screening helper)
        val (contactsCard, contactsRefs) = buildPermissionCard(
            title = "5. Contacts Access (Call Blocker Helper)",
            desc = "Android 10+ par saved contacts ki SIM/video calls reject karne ke liye zaroori hai. Vajra contacts save ya share nahi karta.",
            buttonText = "Allow Contacts"
        ) {
            if (!guardNotStrict()) return@buildPermissionCard
            if (isContactsGranted(this)) {
                toast("Contacts permission pehle se allowed hai")
                return@buildPermissionCard
            }
            requestRuntimePermissionOrSettings(
                permission = Manifest.permission.READ_CONTACTS,
                askedKey = KEY_ASKED_CONTACTS,
                launcher = contactsLauncher,
                settingsHint = "App Info → Permissions → Contacts → Allow karo"
            )
        }
        contactsRow = contactsRefs
        root.addView(contactsCard, marginTopParams(12))

        // 6. Foreground Timer Notifications
        val (postCard, postRefs) = buildPermissionCard(
            title = "6. Timer Notifications",
            desc = "Running timer aur session complete alerts dikhane ke liye zaroori hai.",
            buttonText = "Allow"
        ) {
            if (isPostNotificationsGranted(this)) {
                toast("Timer notifications pehle se allowed hain")
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requestRuntimePermissionOrSettings(
                    permission = Manifest.permission.POST_NOTIFICATIONS,
                    askedKey = KEY_ASKED_POST_NOTIF,
                    launcher = postNotifLauncher,
                    settingsHint = "App Info → Notifications → Allow karo"
                )
            }
        }
        postNotifRow = postRefs
        root.addView(postCard, marginTopParams(12))

        // 7. Battery Optimization & Vivo background tip
        val (batCard, batRefs) = buildPermissionCard(
            title = "7. Battery Optimization (Vivo ke liye zaroori)",
            desc = "Unrestricted rakhne se background mein timer aur blocker service jaldi kill nahi hoti.",
            buttonText = "Unrestrict"
        ) {
            if (!guardNotStrict()) return@buildPermissionCard
            if (isBatteryUnrestricted(this)) {
                toast("Battery optimization pehle se unrestricted hai")
            } else {
                requestIgnoreBatteryOptimizations()
            }
        }
        batteryRow = batRefs
        val btnAppInfo = makeButton(
            text = "Open App Info (Autostart / Background)",
            fillHex = COLOR_ELEVATED,
            textHex = COLOR_TEXT_SECONDARY,
            strokeHex = COLOR_BORDER
        ) {
            if (guardNotStrict()) {
                openAppInfoSettings()
            }
        }
        batCard.addView(
            btnAppInfo,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(38)
            ).apply {
                topMargin = dp(10)
            }
        )
        root.addView(batCard, marginTopParams(12))

        // Bottom note for Vivo / Restricted Settings
        root.addView(
            TextView(this).apply {
                text = "Tip: Agar phone Accessibility/Notification toggle ko 'Restricted setting' bole, toh App Info → upar ⋮ → Allow restricted settings ON karke wapas try karna. Vivo mein Battery/Autostart ko bhi allow rakhna."
                setTextColor(Color.parseColor(COLOR_TEXT_SECONDARY))
                textSize = 12f
                background = roundedShape(COLOR_SURFACE, 12, COLOR_BORDER, 1)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            },
            marginTopParams(14)
        )

        return scroll
    }

    private fun renderAll() {
        val isLocked = store.isStrictCurrentlyEnforced()
        lockBanner.visibility = if (isLocked) View.VISIBLE else View.GONE

        val accOn = isAccessibilityEnabled(this)
        val notifOn = VajraNotificationListener.isPermissionGranted(this)
        val adminOn = VajraDeviceAdminReceiver.isAdminActive(this)
        val callSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val callRoleOn = callSupported && VajraCallScreeningService.isCallScreeningRoleHeld(this)
        val contactsOn = isContactsGranted(this)
        val postNotifOn = isPostNotificationsGranted(this)
        val batteryOn = isBatteryUnrestricted(this)

        renderSummary(
            accOn = accOn,
            notifOn = notifOn,
            adminOn = adminOn,
            callSupported = callSupported,
            callRoleOn = callRoleOn,
            contactsOn = contactsOn,
            postNotifOn = postNotifOn,
            batteryOn = batteryOn
        )

        renderRowState(
            refs = accessibilityRow,
            isGranted = accOn,
            grantedText = "ACTIVE",
            pendingText = "OFF",
            actionWhenPending = "Open Settings",
            isLocked = isLocked
        )

        renderRowState(
            refs = notifAccessRow,
            isGranted = notifOn,
            grantedText = "ACTIVE",
            pendingText = "OFF",
            actionWhenPending = "Allow Access",
            isLocked = isLocked
        )

        renderRowState(
            refs = deviceAdminRow,
            isGranted = adminOn,
            grantedText = "ACTIVE",
            pendingText = "OFF",
            actionWhenPending = "Activate",
            isLocked = isLocked
        )

        renderRowState(
            refs = callRoleRow,
            isGranted = callRoleOn,
            grantedText = "ACTIVE",
            pendingText = if (callSupported) "OFF" else "N/A",
            actionWhenPending = if (callSupported) "Set Role" else "Android 10+",
            isLocked = isLocked || !callSupported
        )

        renderRowState(
            refs = contactsRow,
            isGranted = contactsOn,
            grantedText = "ACTIVE",
            pendingText = if (callSupported) "OFF" else "OPTIONAL",
            actionWhenPending = "Allow Contacts",
            isLocked = isLocked
        )

        renderRowState(
            refs = postNotifRow,
            isGranted = postNotifOn,
            grantedText = "ACTIVE",
            pendingText = "OFF",
            actionWhenPending = "Allow",
            isLocked = false
        )

        renderRowState(
            refs = batteryRow,
            isGranted = batteryOn,
            grantedText = "ACTIVE",
            pendingText = "RESTRICTED",
            actionWhenPending = "Unrestrict",
            isLocked = isLocked
        )

        switchBlockNotifications.setOnCheckedChangeListener(null)
        switchBlockNotifications.isChecked = store.blockNotifications
        switchBlockNotifications.isEnabled = !isLocked
        switchBlockNotifications.alpha = if (isLocked) 0.55f else 1f
        switchBlockNotifications.setOnCheckedChangeListener { _, isChecked ->
            if (!store.isStrictCurrentlyEnforced()) {
                store.blockNotifications = isChecked
                if (isChecked && !VajraNotificationListener.isPermissionGranted(this)) {
                    toast("Notification Access bhi ON kar dena")
                }
            } else {
                renderAll()
                toast("Strict Mode mein change nahi kar sakte")
            }
        }

        switchBlockCalls.setOnCheckedChangeListener(null)
        switchBlockCalls.isChecked = store.blockIncomingCalls
        switchBlockCalls.isEnabled = !isLocked && callSupported
        switchBlockCalls.alpha = if (isLocked || !callSupported) 0.55f else 1f
        switchBlockCalls.setOnCheckedChangeListener { _, isChecked ->
            if (!store.isStrictCurrentlyEnforced()) {
                store.blockIncomingCalls = isChecked
                if (isChecked) {
                    val roleMissing = !VajraCallScreeningService.isCallScreeningRoleHeld(this)
                    val contactsMissing = !isContactsGranted(this)
                    when {
                        roleMissing && contactsMissing ->
                            toast("Call role aur Contacts permission dono ON karo")
                        roleMissing ->
                            toast("Call Screening role bhi ON karo")
                        contactsMissing ->
                            toast("Saved calls ke liye Contacts permission bhi ON karo")
                    }
                }
            } else {
                renderAll()
                toast("Strict Mode mein change nahi kar sakte")
            }
        }
    }

    private fun renderSummary(
        accOn: Boolean,
        notifOn: Boolean,
        adminOn: Boolean,
        callSupported: Boolean,
        callRoleOn: Boolean,
        contactsOn: Boolean,
        postNotifOn: Boolean,
        batteryOn: Boolean
    ) {
        val activeCount = listOf(
            accOn,
            notifOn,
            adminOn,
            postNotifOn,
            batteryOn
                ).count { it } + if (callSupported) {
            listOf(callRoleOn, contactsOn).count { it }
        } else {
            0
        }
        val totalCount = if (callSupported) 7 else 5

        val coreMissing = mutableListOf<String>()
        if (!accOn) coreMissing.add("Accessibility")
        if (!notifOn) coreMissing.add("Notification Access")
        if (!adminOn) coreMissing.add("Uninstall Guard")
        if (!postNotifOn) coreMissing.add("Timer Notif")
        if (!batteryOn) coreMissing.add("Battery")

        val callMissing = mutableListOf<String>()
        if (callSupported && store.blockIncomingCalls) {
            if (!callRoleOn) callMissing.add("Call Role")
            if (!contactsOn) callMissing.add("Contacts")
        }

        val disconnected = mutableListOf<String>()
        if (accOn && !VajraAccessibilityService.isConnected) disconnected.add("Accessibility")
        if (notifOn && !VajraNotificationListener.isConnected) disconnected.add("Notification")

        val allRequiredReady = coreMissing.isEmpty() && callMissing.isEmpty() && disconnected.isEmpty()

        summaryTitle.text = "Shields Status: $activeCount / $totalCount ACTIVE"
        if (allRequiredReady) {
            summaryCard.background = roundedShape(COLOR_OK_DIM, 12, COLOR_OK, 1)
            summaryTitle.setTextColor(Color.parseColor(COLOR_OK))
            summaryDetail.text = if (activeCount == totalCount) {
                "Sab shields ready hain — Strict Mode lock ke liye full protection ON hai."
            } else {
                "Core shields ready hain. Call blocker use karna ho toh Call Role aur Contacts ON karo."
            }
        } else {
            summaryCard.background = roundedShape(COLOR_WARN_DIM, 12, COLOR_WARN, 1)
            summaryTitle.setTextColor(Color.parseColor(COLOR_WARN))
            val parts = mutableListOf<String>()
            if (coreMissing.isNotEmpty()) parts.add("Off: ${coreMissing.joinToString(", ")}")
            if (callMissing.isNotEmpty()) parts.add("Call shield off: ${callMissing.joinToString(", ")}")
            if (disconnected.isNotEmpty()) parts.add("Reconnect: ${disconnected.joinToString(", ")}")
            summaryDetail.text = parts.joinToString(" • ")
        }
    }

    private fun renderRowState(
        refs: PermissionRowRefs,
        isGranted: Boolean,
        grantedText: String,
        pendingText: String,
        actionWhenPending: String,
        isLocked: Boolean
    ) {
        if (isGranted) {
            refs.badge.text = grantedText
            refs.badge.setTextColor(Color.parseColor(COLOR_OK))
            refs.badge.background = roundedShape(COLOR_OK_DIM, 8, COLOR_OK, 1)
            refs.button.text = "ON ✓"
            refs.button.setTextColor(Color.parseColor(COLOR_OK))
            refs.button.background = roundedShape(COLOR_OK_DIM, 10, COLOR_OK, 1)
            refs.button.isEnabled = !isLocked
            refs.button.alpha = if (isLocked) 0.65f else 1f
        } else {
            refs.badge.text = pendingText
            refs.badge.setTextColor(Color.parseColor(COLOR_WARN))
            refs.badge.background = roundedShape(COLOR_WARN_DIM, 8, COLOR_WARN, 1)
            refs.button.text = actionWhenPending
            refs.button.setTextColor(Color.parseColor(COLOR_BG))
            refs.button.background = roundedShape(COLOR_PRIMARY, 10)
            refs.button.isEnabled = !isLocked
            refs.button.alpha = if (isLocked) 0.45f else 1f
        }
    }

    private fun requestRuntimePermissionOrSettings(
        permission: String,
        askedKey: String,
        launcher: androidx.activity.result.ActivityResultLauncher<String>,
        settingsHint: String
    ) {
        val prefs = getSharedPreferences(PERM_PREFS_NAME, Context.MODE_PRIVATE)
        val askedBefore = prefs.getBoolean(askedKey, false)
        val showRationale = ActivityCompat.shouldShowRequestPermissionRationale(this, permission)
        if (askedBefore && !showRationale) {
            openAppInfoSettings()
            toast(settingsHint)
        } else {
            prefs.edit().putBoolean(askedKey, true).apply()
            launcher.launch(permission)
        }
    }

    private fun openAppInfoSettings() {
        val appInfoIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
        }
        openIntentSafely(appInfoIntent)
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimizations() {
        val directIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        val fallbackIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        openIntentSafely(directIntent, fallbackIntent)
    }

    private fun openIntentSafely(intent: Intent, fallbackIntent: Intent? = null) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            if (fallbackIntent != null) {
                try {
                    startActivity(fallbackIntent)
                } catch (_: Exception) {
                    toast("Is phone par settings screen seedha open nahi hui")
                }
            } else {
                toast("Is phone par settings screen seedha open nahi hui")
            }
        }
    }

    private fun guardNotStrict(): Boolean {
        if (store.isStrictCurrentlyEnforced()) {
            toast("Strict Mode ON hai — settings locked hain")
            return false
        }
        return true
    }

    private fun buildPermissionCard(
        title: String,
        desc: String,
        buttonText: String,
        onClick: () -> Unit
    ): Pair<LinearLayout, PermissionRowRefs> {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedShape(COLOR_SURFACE, 14, COLOR_BORDER, 1)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(
            TextView(this).apply {
                text = title
                setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )

        val badge = TextView(this).apply {
            text = "OFF"
            textSize = 10f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        topRow.addView(
            badge,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8) }
        )
        card.addView(topRow)

        card.addView(
            TextView(this).apply {
                text = desc
                setTextColor(Color.parseColor(COLOR_TEXT_SECONDARY))
                textSize = 12f
            },
            marginTopParams(6)
        )

        val button = makeButton(buttonText, COLOR_PRIMARY, COLOR_BG) { onClick() }
        card.addView(
            button,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(40)
            ).apply { topMargin = dp(10) }
        )

        return card to PermissionRowRefs(badge = badge, button = button)
    }

    private fun createToggleRow(labelText: String, switchView: SwitchCompat): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedShape(COLOR_ELEVATED, 10, COLOR_BORDER, 1)
            setPadding(dp(12), dp(8), dp(10), dp(8))
            addView(
                TextView(this@PermissionsSetupActivity).apply {
                    text = labelText
                    setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
                    textSize = 12f
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            addView(switchView)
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
        private const val PERM_PREFS_NAME = "vajra_perm_ui_prefs"
        private const val KEY_ASKED_CONTACTS = "asked_read_contacts"
        private const val KEY_ASKED_POST_NOTIF = "asked_post_notifications"

        private const val COLOR_BG = "#0B0F19"
        private const val COLOR_SURFACE = "#131A2B"
        private const val COLOR_ELEVATED = "#1C253B"
        private const val COLOR_BORDER = "#2A3654"
        private const val COLOR_PRIMARY = "#38BDF8"
        private const val COLOR_OK = "#22C55E"
        private const val COLOR_OK_DIM = "#113322"
        private const val COLOR_WARN = "#F59E0B"
        private const val COLOR_WARN_DIM = "#3A280B"
        private const val COLOR_STRICT = "#EF4444"
        private const val COLOR_STRICT_DIM = "#3A161D"
        private const val COLOR_TEXT_PRIMARY = "#E2E8F0"
        private const val COLOR_TEXT_SECONDARY = "#94A3B8"

        fun isAccessibilityEnabled(context: Context): Boolean {
            if (VajraAccessibilityService.isConnected) return true
            return try {
                val enabled = Settings.Secure.getInt(
                    context.contentResolver,
                    Settings.Secure.ACCESSIBILITY_ENABLED,
                    0
                )
                if (enabled != 1) return false
                val flat = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ) ?: return false
                val target = ComponentName(context, VajraAccessibilityService::class.java)
                flat.split(":").any { entry ->
                    ComponentName.unflattenFromString(entry) == target
                }
            } catch (_: Exception) {
                false
            }
        }

        fun isContactsGranted(context: Context): Boolean {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CONTACTS
            ) == PackageManager.PERMISSION_GRANTED
        }

        fun isPostNotificationsGranted(context: Context): Boolean {
            return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
        }

        fun isBatteryUnrestricted(context: Context): Boolean {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                ?: return false
            return pm.isIgnoringBatteryOptimizations(context.packageName)
        }
    }
}
