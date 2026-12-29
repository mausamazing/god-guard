package com.godguard.app.model

enum class DeviceRole {
    UNSET,
    STANDARD_ADMIN,
    MANAGED
}

data class DailyLimitRule(
    val packageName: String,
    val appLabel: String,
    val limitMinutes: Int,
    val pendingLimitMinutes: Int? = null,
    val pendingRemove: Boolean = false,
    val updatedBy: String = "device"
)

data class LockdownState(
    val active: Boolean,
    val startedAtMillis: Long,
    val endsAtMillis: Long,
    val startedBy: String = "device"
)

data class MaintenanceWindow(
    val active: Boolean,
    val expiresAtMillis: Long,
    val usedGodPassword: Boolean
) {
    fun isCurrentlyActive(nowWallMillis: Long): Boolean = active && nowWallMillis < expiresAtMillis
}

data class ProtectionHealth(
    val accessibility: Boolean,
    val usageStats: Boolean,
    val overlay: Boolean,
    val deviceAdmin: Boolean,
    val adbSelfHeal: Boolean,
    val ignoreBatteryOpt: Boolean
) {
    val coreHealthy: Boolean
        get() = accessibility && usageStats && overlay && deviceAdmin
}

enum class EventType {
    ACCESSIBILITY_DISABLED,
    SETTINGS_TAMPER_BLOCKED,
    CLOCK_CHANGED,
    EMERGENCY_UNLOCK_USED,
    DISABLE_PASSWORD_USED,
    GOD_PASSWORD_USED,
    LIMIT_REACHED,
    LOCKDOWN_STARTED,
    LOCKDOWN_ENDED,
    MAINTENANCE_STARTED
}

data class TamperEvent(
    val id: String,
    val type: EventType,
    val detail: String,
    val timestampMillis: Long,
    val synced: Boolean = false
)

data class AppUsageStat(
    val packageName: String,
    val appLabel: String,
    val todayMinutes: Int,
    val avgDailyMinutes: Int
)

data class RemoteRequest(
    val id: String,
    val type: String, // "ALLOW_APP" | "EXTRA_TIME"
    val packageName: String,
    val appLabel: String,
    val requestedMinutes: Int?,
    val reason: String,
    val status: String, // "PENDING" | "APPROVED" | "DENIED"
    val createdAtMillis: Long
)

data class LaunchableApp(
    val packageName: String,
    val label: String
)
