package com.godguard.app.system

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

class GodGuardDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return "Disabling God Guard Device Admin weakens uninstall protection. Use Maintenance Mode inside God Guard if you need to update or remove it."
    }
}
