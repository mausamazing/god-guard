package com.godguard.app.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.godguard.app.GodGuardApp
import com.godguard.app.model.DeviceRole
import com.godguard.app.system.AdbSelfHealWatchdog
import com.godguard.app.system.PermissionInspector
import com.godguard.app.system.UsageTracker
import java.util.concurrent.TimeUnit

class HeartbeatSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? GodGuardApp ?: return Result.success()

        // Optional S25 Ultra self-heal check (silent no-op on Redmi 8)
        if (!app.securePrefs.maintenanceWindow.isCurrentlyActive(System.currentTimeMillis())) {
            AdbSelfHealWatchdog.ensureAccessibilityEnabled(applicationContext)
        }

        if (app.securePrefs.deviceRole == DeviceRole.MANAGED && app.remoteSync.isConfigured) {
            app.remoteSync.pullMissedConfigAndCommands()
            val health = PermissionInspector.inspect(applicationContext)
            val apps = UsageTracker.getSevenDayStats(applicationContext)
            val unsynced = app.repository.getUnsyncedEvents()
            val result = app.remoteSync.pushHeartbeatAndEvents(health, apps, unsynced)
            result.getOrNull()?.let { ids -> app.repository.markEventsSynced(ids) }
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "god_guard_heartbeat_sync"

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<HeartbeatSyncWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }
    }
}
