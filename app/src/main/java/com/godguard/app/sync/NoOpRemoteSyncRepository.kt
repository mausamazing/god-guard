package com.godguard.app.sync

import com.godguard.app.engine.FetchResult
import com.godguard.app.model.AppUsageStat
import com.godguard.app.model.DailyLimitRule
import com.godguard.app.model.ProtectionHealth
import com.godguard.app.model.RemoteRequest
import com.godguard.app.model.TamperEvent
import com.godguard.app.security.HashedSecret
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

class NoOpRemoteSyncRepository : RemoteSyncRepository {
    override val isConfigured: Boolean = false
    override val isAdminSignedIn: Boolean = false

    private val notConfigured get() = IllegalStateException("Cloud Sync is not configured yet. Add app/google-services.json first.")

    override suspend fun signInAdmin(email: String, password: String): Result<String> = Result.failure(notConfigured)
    override fun signOutAdmin() = Unit
    override suspend fun bindAsManagedDevice(adminEmail: String, adminPassword: String, displayName: String): Result<Unit> = Result.failure(notConfigured)
    override fun startManagedRealtimeSync(scope: CoroutineScope) = Unit
    override fun stopManagedRealtimeSync() = Unit
    override suspend fun pushHeartbeatAndEvents(health: ProtectionHealth, apps: List<AppUsageStat>, unsyncedEvents: List<TamperEvent>): Result<List<String>> = Result.success(emptyList())
    override suspend fun fetchOnlineDisablePasswordHash(): FetchResult = FetchResult.NotConfigured
    override suspend fun pullMissedConfigAndCommands(): Result<Unit> = Result.success(Unit)
    override suspend fun submitRequest(request: RemoteRequest): Result<Unit> = Result.failure(notConfigured)

    override fun observeManagedDevices(): Flow<List<ManagedDeviceSummary>> = flowOf(emptyList())
    override fun observeDeviceEvents(deviceId: String): Flow<List<TamperEvent>> = flowOf(emptyList())
    override fun observeDeviceRequests(deviceId: String): Flow<List<RemoteRequest>> = flowOf(emptyList())
    override fun observeDeviceApps(deviceId: String): Flow<List<AppUsageStat>> = flowOf(emptyList())
    override fun observeDeviceAllowlist(deviceId: String): Flow<Set<String>> = flowOf(emptySet())
    override fun observeDeviceLimits(deviceId: String): Flow<List<DailyLimitRule>> = flowOf(emptyList())

    override suspend fun sendCommand(deviceId: String, type: String, payloadJson: String): Result<Unit> = Result.failure(notConfigured)
    override suspend fun updateRemoteAllowlist(deviceId: String, packages: Set<String>): Result<Unit> = Result.failure(notConfigured)
    override suspend fun updateRemoteDailyLimits(deviceId: String, rules: List<DailyLimitRule>): Result<Unit> = Result.failure(notConfigured)
    override suspend fun rotateDisablePassword(deviceId: String, newHash: HashedSecret): Result<Unit> = Result.failure(notConfigured)
    override suspend fun rotateGodPassword(deviceId: String, newHash: HashedSecret): Result<Unit> = Result.failure(notConfigured)
    override suspend fun resolveRequest(deviceId: String, request: RemoteRequest, approved: Boolean): Result<Unit> = Result.failure(notConfigured)
}
