package com.godguard.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AllowlistDao {
    @Query("SELECT * FROM allowlist ORDER BY appLabel ASC")
    fun observeAll(): Flow<List<AllowlistEntity>>

    @Query("SELECT packageName FROM allowlist")
    suspend fun getAllPackages(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AllowlistEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<AllowlistEntity>)

    @Query("DELETE FROM allowlist WHERE packageName = :packageName")
    suspend fun delete(packageName: String)

    @Query("DELETE FROM allowlist")
    suspend fun clearAll()
}

@Dao
interface DailyLimitDao {
    @Query("SELECT * FROM daily_limits ORDER BY appLabel ASC")
    fun observeAll(): Flow<List<DailyLimitEntity>>

    @Query("SELECT * FROM daily_limits")
    suspend fun getAll(): List<DailyLimitEntity>

    @Query("SELECT * FROM daily_limits WHERE packageName = :packageName LIMIT 1")
    suspend fun getByPackage(packageName: String): DailyLimitEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DailyLimitEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<DailyLimitEntity>)

    @Query("DELETE FROM daily_limits WHERE packageName = :packageName")
    suspend fun delete(packageName: String)

    @Query("DELETE FROM daily_limits")
    suspend fun clearAll()
}

@Dao
interface TamperEventDao {
    @Query("SELECT * FROM tamper_events ORDER BY timestampMillis DESC LIMIT 200")
    fun observeRecent(): Flow<List<TamperEventEntity>>

    @Query("SELECT * FROM tamper_events WHERE synced = 0 ORDER BY timestampMillis ASC")
    suspend fun getUnsynced(): List<TamperEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TamperEventEntity)

    @Query("UPDATE tamper_events SET synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)
}

@Dao
interface RemoteRequestDao {
    @Query("SELECT * FROM pending_requests ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<RemoteRequestEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RemoteRequestEntity)
}

@Dao
interface AppUsageCacheDao {
    @Query("SELECT * FROM app_usage_cache ORDER BY todayMinutes DESC")
    fun observeAll(): Flow<List<AppUsageCacheEntity>>

    @Query("SELECT * FROM app_usage_cache")
    suspend fun getAll(): List<AppUsageCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replaceAll(items: List<AppUsageCacheEntity>)

    @Query("DELETE FROM app_usage_cache")
    suspend fun clearAll()
}
