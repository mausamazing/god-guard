package com.godguard.app.system

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import com.godguard.app.model.AppUsageStat
import java.util.Calendar

object UsageTracker {

    fun getTodayUsageMinutes(context: Context): Map<String, Int> {
        if (!PermissionInspector.hasUsageStatsPermission(context)) return emptyMap()
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyMap()
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        val end = System.currentTimeMillis()
        if (end <= start) return emptyMap()

        // Use exact event stream from local midnight to now so prior-day buckets never leak across midnight.
        val totalsMs = mutableMapOf<String, Long>()
        val openSince = mutableMapOf<String, Long>()
        val event = UsageEvents.Event()
        val events = runCatching { usm.queryEvents(start, end) }.getOrNull() ?: return emptyMap()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName ?: continue
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    openSince[pkg] = event.timeStamp
                }
                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.ACTIVITY_STOPPED -> {
                    val started = openSince.remove(pkg)
                    if (started != null && event.timeStamp > started) {
                        totalsMs[pkg] = (totalsMs[pkg] ?: 0L) + (event.timeStamp - started)
                    }
                }
            }
        }
        // Account for an app currently in the foreground right now
        openSince.forEach { (pkg, started) ->
            if (end > started) {
                totalsMs[pkg] = (totalsMs[pkg] ?: 0L) + (end - started)
            }
        }
        return totalsMs.mapValues { (_, ms) -> (ms / 60_000L).toInt() }
    }

    fun getSevenDayStats(context: Context): List<AppUsageStat> {
        if (!PermissionInspector.hasUsageStatsPermission(context)) return emptyList()
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyList()
        val end = System.currentTimeMillis()
        val start = end - 7L * 24L * 60L * 60L * 1000L
        val todayMinutes = getTodayUsageMinutes(context)

        val weeklyMs = mutableMapOf<String, Long>()
        val stats = runCatching { usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end) }.getOrNull().orEmpty()
        for (stat in stats) {
            if (stat.totalTimeInForeground > 0L) {
                weeklyMs[stat.packageName] = (weeklyMs[stat.packageName] ?: 0L) + stat.totalTimeInForeground
            }
        }

        val launchable = AppCatalog.getLaunchableApps(context).associateBy { it.packageName }
        return launchable.map { (pkg, app) ->
            val avgMin = ((weeklyMs[pkg] ?: 0L) / 7L / 60_000L).toInt()
            AppUsageStat(
                packageName = pkg,
                appLabel = app.label,
                todayMinutes = todayMinutes[pkg] ?: 0,
                avgDailyMinutes = avgMin
            )
        }.sortedByDescending { maxOf(it.avgDailyMinutes, it.todayMinutes) }
    }
}
