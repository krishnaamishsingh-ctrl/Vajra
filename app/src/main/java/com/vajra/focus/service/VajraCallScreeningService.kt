package com.vajra.focus.service

import android.app.role.RoleManager
import android.content.Context
import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import com.vajra.focus.data.StrictLockStore

class VajraCallScreeningService : CallScreeningService() {

    private lateinit var store: StrictLockStore

    override fun onCreate() {
        super.onCreate()
        store = StrictLockStore(this)
    }

    override fun onScreenCall(callDetails: Call.Details) {
        val isIncoming = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            callDetails.callDirection == Call.Details.DIRECTION_INCOMING
        } else {
            true
        }

        if (!isIncoming || isEmergencyCall(callDetails)) {
            respondToCall(callDetails, allowResponse())
            return
        }

        val shouldBlock = store.isStrictCurrentlyEnforced() && store.blockIncomingCalls
        val response = if (shouldBlock) {
            blockResponse()
        } else {
            allowResponse()
        }

        respondToCall(callDetails, response)
    }

    private fun allowResponse(): CallResponse {
        return CallResponse.Builder().build()
    }

    private fun blockResponse(): CallResponse {
        val builder = CallResponse.Builder()
            .setDisallowCall(true)
            .setRejectCall(true)
            .setSkipNotification(true)
            .setSkipCallLog(false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setSilenceCall(true)
        }
        return builder.build()
    }

    private fun isEmergencyCall(callDetails: Call.Details): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
            val isCallbackMode =
                (callDetails.callProperties and Call.Details.PROPERTY_EMERGENCY_CALLBACK_MODE) != 0
            if (isCallbackMode) return true
        }

        val normalized = extractNormalizedNumber(callDetails) ?: return false
        return normalized in ALLOWED_EMERGENCY_NUMBERS
    }

    private fun extractNormalizedNumber(callDetails: Call.Details): String? {
        val raw = callDetails.handle?.schemeSpecificPart
            ?.substringBefore(';')
            ?.substringBefore(',')
            ?.trim()
            .orEmpty()
        if (raw.isEmpty()) return null

        val cleaned = raw.filter { it.isDigit() || it == '+' }
        val digitsOnly = cleaned.filter { it.isDigit() }
        if (digitsOnly.isEmpty()) return null

        return if ((cleaned.startsWith("+91") || digitsOnly.startsWith("91")) &&
            digitsOnly.length == 5
        ) {
            digitsOnly.substring(2)
        } else {
            digitsOnly
        }
    }

    companion object {
        private val ALLOWED_EMERGENCY_NUMBERS = setOf(
            "112",
            "100",
            "108"
        )

        fun isCallScreeningRoleHeld(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val roleManager = context.getSystemService(RoleManager::class.java) ?: return false
                return roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) &&
                    roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
            }
            return false
        }
    }
}
