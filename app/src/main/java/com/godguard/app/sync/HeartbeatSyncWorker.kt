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

        // Lightweight daily AI check (strictly max 1 request per day per device to avoid overusing quota)
        val todayKey = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        val apiKey = app.securePrefs.effectiveGeminiApiKey()
        if (app.securePrefs.aiAutoMonitorEnabled &&
            apiKey.isNotBlank() &&
            app.securePrefs.lastAiAutoRunDateKey != todayKey
        ) {
            val stats = UsageTracker.getSevenDayStats(applicationContext)
            if (stats.any { it.avgDailyMinutes > 0 || it.todayMinutes > 0 }) {
                val aiRes = com.godguard.app.ai.GeminiClient.requestSafeLimits(
                    apiKey = apiKey,
                    model = app.securePrefs.geminiModel,
                    stats = stats,
                    studyGoal = app.securePrefs.studyGoal
                )
                aiRes.onSuccess { rec ->
                    app.securePrefs.lastAiAutoRunDateKey = todayKey
                    app.securePrefs.latestAiSummary = "${rec.summary} (Target: ${rec.targetTotalDailyMinutes}m/day)"
                    // On first check with no rules yet, auto-apply is kept user-confirmed; just record summary.
                }
            }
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
