package com.vajra.focus.service

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.vajra.focus.data.StrictLockStore

class VajraDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        val store = StrictLockStore(context)
        return if (store.isStrictCurrentlyEnforced()) {
            "Vajra Strict Mode active hai. Timer khatam hone se pehle Device Admin band mat karo."
        } else {
            "Device Admin band karne se Strict Mode mein uninstall guard kaam nahi karega."
        }
    }

    companion object {
        fun getComponentName(context: Context): ComponentName {
            return ComponentName(context, VajraDeviceAdminReceiver::class.java)
        }

        fun isAdminActive(context: Context): Boolean {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: return false
            return dpm.isAdminActive(getComponentName(context))
        }
    }
}
