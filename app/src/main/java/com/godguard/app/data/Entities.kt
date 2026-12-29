package com.godguard.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "allowlist")
data class AllowlistEntity(
    @PrimaryKey val packageName: String,
    val appLabel: String
)

@Entity(tableName = "daily_limits")
data class DailyLimitEntity(
    @PrimaryKey val packageName: String,
    val appLabel: String,
    val limitMinutes: Int,
    val pendingLimitMinutes: Int? = null,
    val pendingRemove: Boolean = false,
    val updatedBy: String = "device"
)

@Entity(tableName = "tamper_events")
data class TamperEventEntity(
    @PrimaryKey val id: String,
    val type: String,
    val detail: String,
    val timestampMillis: Long,
    val synced: Boolean = false
)

@Entity(tableName = "pending_requests")
data class RemoteRequestEntity(
    @PrimaryKey val id: String,
    val type: String,
    val packageName: String,
    val appLabel: String,
    val requestedMinutes: Int?,
    val reason: String,
    val status: String,
    val createdAtMillis: Long
)

@Entity(tableName = "app_usage_cache")
data class AppUsageCacheEntity(
    @PrimaryKey val packageName: String,
    val appLabel: String,
    val todayMinutes: Int,
    val avgDailyMinutes: Int
)
