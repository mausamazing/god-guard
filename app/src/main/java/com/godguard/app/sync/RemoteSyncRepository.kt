package com.godguard.app.sync

import com.godguard.app.engine.FetchResult
import com.godguard.app.model.AppUsageStat
import com.godguard.app.model.DailyLimitRule
import com.godguard.app.model.LockdownState
import com.godguard.app.model.ProtectionHealth
import com.godguard.app.model.RemoteRequest
import com.godguard.app.model.TamperEvent
import com.godguard.app.security.HashedSecret
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow

data class ManagedDeviceSummary(
    val deviceId: String,
    val displayName: String,
    val model: String,
    val androidVersion: String,
    val manufacturer: String,
    val lastSeenAtMillis: Long,
    val health: ProtectionHealth
)

data class RemoteCommand(
    val id: String,
    val type: String,
    val payloadJson: String,
    val createdAtMillis: Long
)

interface CommandTarget {
    suspend fun replaceAllowlist(packages: Set<String>)
    suspend fun replaceDailyLimits(rules: List<DailyLimitRule>)
    suspend fun setLockdownState(state: LockdownState)
    suspend fun setDisablePasswordHash(hash: HashedSecret, version: Int)
    suspend fun setGodPasswordHash(hash: HashedSecret)
    suspend fun setFriendPin(enabled: Boolean, hash: HashedSecret?)
    suspend fun requestAppSummaryRefresh()
}

interface RemoteSyncRepository {
    val isConfigured: Boolean
    val isAdminSignedIn: Boolean

    suspend fun signInAdmin(email: String, password: String): Result<String>
    fun signOutAdmin()

    suspend fun bindAsManagedDevice(
        adminEmail: String,
        adminPassword: String,
        displayName: String
    ): Result<Unit>

    fun startManagedRealtimeSync(scope: CoroutineScope)
    fun stopManagedRealtimeSync()

    suspend fun pushHeartbeatAndEvents(
        health: ProtectionHealth,
        apps: List<AppUsageStat>,
        unsyncedEvents: List<TamperEvent>
    ): Result<List<String>> // returns synced event IDs

    suspend fun fetchOnlineDisablePasswordHash(): FetchResult
    suspend fun pullMissedConfigAndCommands(): Result<Unit>
    suspend fun submitRequest(request: RemoteRequest): Result<Unit>

    // Admin read/write operations
    fun observeManagedDevices(): Flow<List<ManagedDeviceSummary>>
    fun observeDeviceEvents(deviceId: String): Flow<List<TamperEvent>>
    fun observeDeviceRequests(deviceId: String): Flow<List<RemoteRequest>>
    fun observeDeviceApps(deviceId: String): Flow<List<AppUsageStat>>
    fun observeDeviceAllowlist(deviceId: String): Flow<Set<String>>
    fun observeDeviceLimits(deviceId: String): Flow<List<DailyLimitRule>>

    suspend fun sendCommand(deviceId: String, type: String, payloadJson: String): Result<Unit>
    suspend fun updateRemoteAllowlist(deviceId: String, packages: Set<String>): Result<Unit>
    suspend fun updateRemoteDailyLimits(deviceId: String, rules: List<DailyLimitRule>): Result<Unit>
    suspend fun rotateDisablePassword(deviceId: String, newHash: HashedSecret): Result<Unit>
    suspend fun rotateGodPassword(deviceId: String, newHash: HashedSecret): Result<Unit>
    suspend fun resolveRequest(deviceId: String, request: RemoteRequest, approved: Boolean): Result<Unit>
}
