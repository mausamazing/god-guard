package com.godguard.app.data

import androidx.room.withTransaction
import com.godguard.app.model.AppUsageStat
import com.godguard.app.model.DailyLimitRule
import com.godguard.app.model.EventType
import com.godguard.app.model.RemoteRequest
import com.godguard.app.model.TamperEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class AppRepository(private val db: GodGuardDatabase) {

    fun observeAllowlist(): Flow<List<AllowlistEntity>> = db.allowlistDao().observeAll()

    suspend fun getAllowlistPackages(): Set<String> = db.allowlistDao().getAllPackages().toSet()

    suspend fun setAllowlisted(packageName: String, appLabel: String, allowed: Boolean) {
        if (allowed) {
            db.allowlistDao().upsert(AllowlistEntity(packageName, appLabel))
        } else {
            db.allowlistDao().delete(packageName)
        }
    }

    suspend fun replaceAllowlist(items: List<AllowlistEntity>) {
        db.withTransaction {
            db.allowlistDao().clearAll()
            if (items.isNotEmpty()) {
                db.allowlistDao().upsertAll(items)
            }
        }
    }

    fun observeDailyLimits(): Flow<List<DailyLimitRule>> =
        db.dailyLimitDao().observeAll().map { list -> list.map { it.toModel() } }

    suspend fun getDailyLimitsMap(): Map<String, DailyLimitRule> =
        db.dailyLimitDao().getAll().associate { it.packageName to it.toModel() }

    suspend fun getDailyLimit(packageName: String): DailyLimitRule? =
        db.dailyLimitDao().getByPackage(packageName)?.toModel()

    suspend fun upsertDailyLimit(rule: DailyLimitRule) {
        db.dailyLimitDao().upsert(rule.toEntity())
    }

    suspend fun deleteDailyLimit(packageName: String) {
        db.dailyLimitDao().delete(packageName)
    }

    suspend fun replaceDailyLimits(rules: List<DailyLimitRule>) {
        db.withTransaction {
            db.dailyLimitDao().clearAll()
            if (rules.isNotEmpty()) {
                db.dailyLimitDao().upsertAll(rules.map { it.toEntity() })
            }
        }
    }

    suspend fun applyMidnightRollover() {
        val all = db.dailyLimitDao().getAll()
        for (entity in all) {
            when {
                entity.pendingRemove -> db.dailyLimitDao().delete(entity.packageName)
                entity.pendingLimitMinutes != null -> db.dailyLimitDao().upsert(
                    entity.copy(limitMinutes = entity.pendingLimitMinutes, pendingLimitMinutes = null)
                )
            }
        }
    }

    fun observeEvents(): Flow<List<TamperEvent>> =
        db.tamperEventDao().observeRecent().map { list -> list.mapNotNull { it.toModel() } }

    suspend fun recordEvent(type: EventType, detail: String, timestampMillis: Long = System.currentTimeMillis()): TamperEvent {
        val event = TamperEvent(
            id = UUID.randomUUID().toString(),
            type = type,
            detail = detail,
            timestampMillis = timestampMillis,
            synced = false
        )
        db.tamperEventDao().insert(
            TamperEventEntity(event.id, event.type.name, event.detail, event.timestampMillis, false)
        )
        return event
    }

    suspend fun getUnsyncedEvents(): List<TamperEvent> =
        db.tamperEventDao().getUnsynced().mapNotNull { it.toModel() }

    suspend fun markEventsSynced(ids: List<String>) {
        if (ids.isNotEmpty()) db.tamperEventDao().markSynced(ids)
    }

    fun observeRequests(): Flow<List<RemoteRequest>> =
        db.remoteRequestDao().observeAll().map { list ->
            list.map {
                RemoteRequest(
                    id = it.id,
                    type = it.type,
                    packageName = it.packageName,
                    appLabel = it.appLabel,
                    requestedMinutes = it.requestedMinutes,
                    reason = it.reason,
                    status = it.status,
                    createdAtMillis = it.createdAtMillis
                )
            }
        }

    suspend fun saveRequest(request: RemoteRequest) {
        db.remoteRequestDao().upsert(
            RemoteRequestEntity(
                id = request.id,
                type = request.type,
                packageName = request.packageName,
                appLabel = request.appLabel,
                requestedMinutes = request.requestedMinutes,
                reason = request.reason,
                status = request.status,
                createdAtMillis = request.createdAtMillis
            )
        )
    }

    suspend fun replaceUsageCache(stats: List<AppUsageStat>) {
        db.appUsageCacheDao().clearAll()
        if (stats.isNotEmpty()) {
            db.appUsageCacheDao().replaceAll(
                stats.map { AppUsageCacheEntity(it.packageName, it.appLabel, it.todayMinutes, it.avgDailyMinutes) }
            )
        }
    }

    suspend fun getUsageCache(): List<AppUsageStat> =
        db.appUsageCacheDao().getAll().map {
            AppUsageStat(it.packageName, it.appLabel, it.todayMinutes, it.avgDailyMinutes)
        }

    private fun DailyLimitEntity.toModel() = DailyLimitRule(
        packageName = packageName,
        appLabel = appLabel,
        limitMinutes = limitMinutes,
        pendingLimitMinutes = pendingLimitMinutes,
        pendingRemove = pendingRemove,
        updatedBy = updatedBy
    )

    private fun DailyLimitRule.toEntity() = DailyLimitEntity(
        packageName = packageName,
        appLabel = appLabel,
        limitMinutes = limitMinutes,
        pendingLimitMinutes = pendingLimitMinutes,
        pendingRemove = pendingRemove,
        updatedBy = updatedBy
    )

    private fun TamperEventEntity.toModel(): TamperEvent? {
        val eventType = runCatching { EventType.valueOf(type) }.getOrNull() ?: return null
        return TamperEvent(id, eventType, detail, timestampMillis, synced)
    }
}
