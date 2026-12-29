package com.godguard.app.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.godguard.app.GodGuardApp
import com.godguard.app.sync.HeartbeatSyncWorker

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? GodGuardApp ?: return
        HeartbeatSyncWorker.schedule(context)
        if (!app.securePrefs.maintenanceWindow.isCurrentlyActive(System.currentTimeMillis())) {
            AdbSelfHealWatchdog.ensureAccessibilityEnabled(context)
        }
    }
}
