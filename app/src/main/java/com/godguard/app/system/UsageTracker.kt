package com.godguard.app.system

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

        val totals = mutableMapOf<String, Long>()
        val stats = runCatching { usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end) }.getOrNull().orEmpty()
        for (stat in stats) {
            if (stat.totalTimeInForeground > 0L && stat.lastTimeUsed >= start) {
                totals[stat.packageName] = (totals[stat.packageName] ?: 0L) + stat.totalTimeInForeground
            }
        }
        return totals.mapValues { (_, ms) -> (ms / 60_000L).toInt() }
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
                avgDailyMinutes = maxOf(avgMin, (todayMinutes[pkg] ?: 0) / 7)
            )
        }.sortedByDescending { maxOf(it.avgDailyMinutes, it.todayMinutes) }
    }
}
