package com.godguard.app.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.godguard.app.GodGuardApp
import com.godguard.app.ai.AiLimitsCoordinator
import com.godguard.app.ai.GeminiClient
import com.godguard.app.ai.RecommendedAppLimit
import com.godguard.app.ai.SafeLimitRecommendation
import com.godguard.app.engine.BlockingEngine
import com.godguard.app.engine.FetchResult
import com.godguard.app.engine.LimitEditResult
import com.godguard.app.engine.MaintenanceAuthEngine
import com.godguard.app.engine.MaintenanceAuthResult
import com.godguard.app.engine.OnlinePasswordFetcher
import com.godguard.app.model.AppUsageStat
import com.godguard.app.model.DailyLimitRule
import com.godguard.app.model.DeviceRole
import com.godguard.app.model.EventType
import com.godguard.app.model.LaunchableApp
import com.godguard.app.model.LockdownState
import com.godguard.app.model.MaintenanceWindow
import com.godguard.app.model.ProtectionHealth
import com.godguard.app.model.RemoteRequest
import com.godguard.app.model.TamperEvent
import com.godguard.app.security.PasswordHasher
import com.godguard.app.sync.HeartbeatSyncWorker
import com.godguard.app.system.AppCatalog
import com.godguard.app.system.PermissionInspector
import com.godguard.app.system.UsageTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as GodGuardApp
    val prefs = app.securePrefs
    val repo = app.repository
    val remoteSync = app.remoteSync

    val deviceRole = MutableStateFlow(prefs.deviceRole)
    val health = MutableStateFlow(PermissionInspector.inspect(application))
    val lockdownState = MutableStateFlow(prefs.lockdownState)
    val maintenanceWindow = MutableStateFlow(prefs.maintenanceWindow)
    val friendEnabled = MutableStateFlow(prefs.friendAccountabilityEnabled)
    val installedApps = MutableStateFlow<List<LaunchableApp>>(emptyList())
    val usageStats = MutableStateFlow<List<AppUsageStat>>(emptyList())
    val todayUsage = MutableStateFlow<Map<String, Int>>(emptyMap())

    val allowlistPackages: StateFlow<Set<String>> = repo.observeAllowlist()
        .map { list -> list.map { it.packageName }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val dailyLimits: StateFlow<List<DailyLimitRule>> = repo.observeDailyLimits()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentEvents: StateFlow<List<TamperEvent>> = repo.observeEvents()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val aiLoading = MutableStateFlow(false)
    val aiError = MutableStateFlow<String?>(null)
    val aiRecommendation = MutableStateFlow<SafeLimitRecommendation?>(null)
    val statusMessage = MutableStateFlow<String?>(null)

    val availableUpdate = MutableStateFlow<com.godguard.app.updater.AppReleaseInfo?>(null)
    val updateChecking = MutableStateFlow(false)
    val updateDownloading = MutableStateFlow(false)
    val updateProgress = MutableStateFlow(0f)
    val showUpdatePrompt = MutableStateFlow(false)
    private var lastUpdateCheckMillis = 0L

    init {
        refreshDeviceState()
        checkForUpdates(silent = true)
    }

    fun dismissUpdatePrompt() {
        showUpdatePrompt.value = false
    }

    fun checkForUpdatesIfDue() {
        val now = System.currentTimeMillis()
        if (now - lastUpdateCheckMillis > 15 * 60_000L) {
            checkForUpdates(silent = true)
        }
    }

    fun checkForUpdates(silent: Boolean = false) {
        if (updateChecking.value) return
        updateChecking.value = true
        lastUpdateCheckMillis = System.currentTimeMillis()
        viewModelScope.launch {
            val res = com.godguard.app.updater.AppUpdater.fetchLatestRelease(getApplication())
            updateChecking.value = false
            res.onSuccess { release ->
                availableUpdate.value = release
                if (release != null) {
                    showUpdatePrompt.value = true
                }
                if (!silent) {
                    statusMessage.value = if (release != null) {
                        "Update v${release.versionName} is ready!"
                    } else {
                        "You're on the latest version."
                    }
                }
            }.onFailure { err ->
                if (!silent) {
                    statusMessage.value = "Update check failed: ${err.message ?: "check internet"}"
                }
            }
        }
    }

    fun downloadAndInstallUpdate() {
        val release = availableUpdate.value ?: return
        if (updateDownloading.value) return
        updateDownloading.value = true
        updateProgress.value = 0f
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val downloadRes = com.godguard.app.updater.AppUpdater.downloadAndVerify(ctx, release) { p ->
                updateProgress.value = p
            }
            updateDownloading.value = false
            downloadRes.onSuccess { apkFile ->
                com.godguard.app.updater.AppUpdater.launchInstaller(ctx, apkFile).onFailure { err ->
                    statusMessage.value = err.message ?: "Could not open installer."
                }
            }.onFailure { err ->
                statusMessage.value = err.message ?: "Update download failed."
            }
        }
    }

    fun refreshDeviceState() {
        val ctx = getApplication<Application>()
        health.value = PermissionInspector.inspect(ctx)
        val now = System.currentTimeMillis()
        val maint = prefs.maintenanceWindow
        if (maint.active && now >= maint.expiresAtMillis) {
            prefs.maintenanceWindow = maint.copy(active = false)
        }
        maintenanceWindow.value = prefs.maintenanceWindow

        val lock = prefs.lockdownState
        if (lock.active && now >= lock.endsAtMillis) {
            prefs.lockdownState = lock.copy(active = false)
        }
        lockdownState.value = prefs.lockdownState
        deviceRole.value = prefs.deviceRole
        friendEnabled.value = prefs.friendAccountabilityEnabled

        viewModelScope.launch(Dispatchers.IO) {
            val apps = AppCatalog.getLaunchableApps(ctx)
            val usage = UsageTracker.getTodayUsageMinutes(ctx)
            val weekly = UsageTracker.getSevenDayStats(ctx)
            installedApps.value = apps
            todayUsage.value = usage
            usageStats.value = weekly
            if (weekly.isNotEmpty()) repo.replaceUsageCache(weekly)
        }
    }

    fun completeStandardSetup() {
        prefs.deviceRole = DeviceRole.STANDARD_ADMIN
        deviceRole.value = DeviceRole.STANDARD_ADMIN
        HeartbeatSyncWorker.schedule(getApplication())
    }

    fun bindManagedDevice(
        adminEmail: String,
        adminPassword: String,
        displayName: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        viewModelScope.launch {
            val res = remoteSync.bindAsManagedDevice(adminEmail, adminPassword, displayName)
            if (res.isSuccess) {
                deviceRole.value = DeviceRole.MANAGED
                HeartbeatSyncWorker.schedule(getApplication())
                remoteSync.startManagedRealtimeSync(app.appScope)
                statusMessage.value = "Managed device connected."
            }
            onResult(res)
        }
    }

    fun startLockdown(durationMinutes: Int) {
        val now = System.currentTimeMillis()
        val endsAt = now + durationMinutes * 60_000L
        val maintenanceActive = prefs.maintenanceWindow.isCurrentlyActive(now)
        if (!BlockingEngine.canStartLockdown(prefs.lockdownState, endsAt, now, maintenanceActive)) {
            statusMessage.value = "Cannot shorten an active lockdown. Wait until it ends or enter Maintenance Mode."
            return
        }
        val state = LockdownState(
            active = true,
            startedAtMillis = now,
            endsAtMillis = endsAt,
            startedBy = "device"
        )
        prefs.lockdownState = state
        lockdownState.value = state
        viewModelScope.launch {
            repo.recordEvent(EventType.LOCKDOWN_STARTED, "Started ${durationMinutes}m lockdown")
        }
    }

    fun toggleAllowlist(pkg: String, label: String, allowed: Boolean) {
        val maintenanceActive = prefs.maintenanceWindow.isCurrentlyActive(System.currentTimeMillis())
        val canEdit = BlockingEngine.canEditAllowlist(
            role = prefs.deviceRole,
            lockdownActive = prefs.lockdownState.active && System.currentTimeMillis() < prefs.lockdownState.endsAtMillis,
            isAdminRemote = false,
            maintenanceActive = maintenanceActive
        )
        if (!canEdit) {
            statusMessage.value = if (prefs.deviceRole == DeviceRole.MANAGED) {
                "Ask your admin or send a request to change allowed apps."
            } else {
                "Cannot change allowed apps during an active lockdown."
            }
            return
        }
        viewModelScope.launch {
            repo.setAllowlisted(pkg, label, allowed)
        }
    }

    fun editDailyLimit(pkg: String, label: String, newMinutes: Int?) {
        viewModelScope.launch {
            val existing = repo.getDailyLimit(pkg)
            val maintenanceActive = prefs.maintenanceWindow.isCurrentlyActive(System.currentTimeMillis())
            when (val res = BlockingEngine.applyLimitEdit(
                existing = existing,
                newLimitMinutes = newMinutes,
                role = prefs.deviceRole,
                isAdminRemote = false,
                maintenanceActive = maintenanceActive,
                packageName = pkg,
                appLabel = label
            )) {
                is LimitEditResult.Immediate -> {
                    repo.upsertDailyLimit(res.rule)
                    statusMessage.value = "Limit set: $label (${res.rule.limitMinutes}m/day)"
                }
                is LimitEditResult.QueuedNextDay -> {
                    repo.upsertDailyLimit(res.rule)
                    statusMessage.value = if (res.rule.pendingRemove) {
                        "Removal queued for tomorrow at midnight."
                    } else {
                        "Increase to ${res.rule.pendingLimitMinutes}m queued for midnight."
                    }
                }
                LimitEditResult.Removed -> {
                    repo.deleteDailyLimit(pkg)
                    statusMessage.value = "Limit removed for $label."
                }
                LimitEditResult.RequiresAdminRequest -> {
                    statusMessage.value = "Loosening limits requires an admin request."
                }
            }
        }
    }

    fun submitManagedRequest(type: String, pkg: String, label: String, minutes: Int?, reason: String) {
        viewModelScope.launch {
            val req = RemoteRequest(
                id = UUID.randomUUID().toString(),
                type = type,
                packageName = pkg,
                appLabel = label,
                requestedMinutes = minutes,
                reason = reason.trim().ifBlank { "Study request" },
                status = "PENDING",
                createdAtMillis = System.currentTimeMillis()
            )
            repo.saveRequest(req)
            val res = remoteSync.submitRequest(req)
            statusMessage.value = if (res.isSuccess) "Request sent to your admin." else "Saved locally; will send when online."
        }
    }

    fun analyzeWithGemini(apiKeyOverride: String, model: String, studyGoal: String) {
        if (apiKeyOverride.isNotBlank()) {
            prefs.geminiApiKey = apiKeyOverride.trim()
        }
        val effectiveKey = prefs.effectiveGeminiApiKey()
        prefs.geminiModel = model
        prefs.studyGoal = studyGoal
        aiLoading.value = true
        aiError.value = null
        viewModelScope.launch {
            val stats = withContext(Dispatchers.IO) {
                val fresh = UsageTracker.getSevenDayStats(getApplication())
                if (fresh.isNotEmpty()) fresh else repo.getUsageCache()
            }
            val result = GeminiClient.requestSafeLimits(effectiveKey, model, stats, studyGoal)
            aiLoading.value = false
            result.onSuccess {
                prefs.latestAiSummary = "${it.summary} (Target: ${it.targetTotalDailyMinutes}m/day)"
                prefs.lastAiAutoRunDateKey = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                aiRecommendation.value = it
            }.onFailure {
                aiError.value = it.message ?: "Failed to analyze usage with Gemini."
            }
        }
    }

    fun applyAiLimits(items: List<RecommendedAppLimit>) {
        viewModelScope.launch {
            val summary = AiLimitsCoordinator.applyRecommendations(
                items = items,
                repository = repo,
                role = prefs.deviceRole,
                maintenanceActive = prefs.maintenanceWindow.isCurrentlyActive(System.currentTimeMillis())
            )
            aiRecommendation.value = null
            statusMessage.value = buildString {
                append("AI safe limits applied: ${summary.appliedCount}")
                if (summary.queuedCount > 0) append(", queued for midnight: ${summary.queuedCount}")
                if (summary.skippedManagedCount > 0) append(", skipped (need admin): ${summary.skippedManagedCount}")
            }
        }
    }

    fun updateFriendAccountability(enabled: Boolean, newPin: String?) {
        val maintenanceActive = prefs.maintenanceWindow.isCurrentlyActive(System.currentTimeMillis())
        val lockActive = prefs.lockdownState.active && System.currentTimeMillis() < prefs.lockdownState.endsAtMillis
        val anyExhausted = dailyLimits.value.any { (todayUsage.value[it.packageName] ?: 0) >= it.limitMinutes }
        if ((lockActive || anyExhausted) && !maintenanceActive) {
            statusMessage.value = "Cannot change Friend Accountability while locked or a limit is exhausted."
            return
        }
        if (enabled && !newPin.isNullOrBlank()) {
            prefs.friendPinHash = PasswordHasher.hash(newPin.trim())
        }
        prefs.friendAccountabilityEnabled = enabled
        friendEnabled.value = enabled
        statusMessage.value = if (enabled) "Friend Accountability enabled." else "Friend Accountability disabled (Zero Early Exit)."
    }

    fun setLocalDisablePassword(newPassword: String) {
        val now = System.currentTimeMillis()
        val anyExhausted = dailyLimits.value.any { (todayUsage.value[it.packageName] ?: 0) >= it.limitMinutes }
        if (!BlockingEngine.canModifySecurityPasswords(prefs.lockdownState, anyExhausted, prefs.maintenanceWindow.isCurrentlyActive(now), now)) {
            statusMessage.value = "Unlock Maintenance Mode first to change the disabling password."
            return
        }
        if (newPassword.length < 4) {
            statusMessage.value = "Password must be at least 4 characters."
            return
        }
        prefs.dynamicDisablePasswordHash = PasswordHasher.hash(newPassword.trim())
        prefs.dynamicDisablePasswordVersion = prefs.dynamicDisablePasswordVersion + 1
        statusMessage.value = "Disabling password updated."
    }

    fun setLocalGodPassword(newPassword: String) {
        val now = System.currentTimeMillis()
        val anyExhausted = dailyLimits.value.any { (todayUsage.value[it.packageName] ?: 0) >= it.limitMinutes }
        if (!BlockingEngine.canModifySecurityPasswords(prefs.lockdownState, anyExhausted, prefs.maintenanceWindow.isCurrentlyActive(now), now)) {
            statusMessage.value = "Unlock Maintenance Mode first to change the God Password."
            return
        }
        if (newPassword.length < 4) {
            statusMessage.value = "God Password must be at least 4 characters."
            return
        }
        prefs.godPasswordHash = PasswordHasher.hash(newPassword.trim())
        statusMessage.value = "Offline God Password updated."
    }

    fun attemptMaintenanceUnlock(password: String, onResult: (MaintenanceAuthResult) -> Unit) {
        viewModelScope.launch {
            val fetcher = object : OnlinePasswordFetcher {
                override suspend fun fetchDynamicPasswordHash(): FetchResult =
                    remoteSync.fetchOnlineDisablePasswordHash()
            }
            val result = MaintenanceAuthEngine.attemptUnlock(
                input = password,
                isManagedOnlineMode = prefs.deviceRole == DeviceRole.MANAGED && remoteSync.isConfigured,
                fetcher = fetcher,
                localDynamicHash = prefs.dynamicDisablePasswordHash,
                godHash = prefs.godPasswordHash,
                nowWallMillis = System.currentTimeMillis()
            )
            if (result is MaintenanceAuthResult.Unlocked) {
                prefs.maintenanceWindow = result.window
                maintenanceWindow.value = result.window
                val event = repo.recordEvent(
                    result.eventType,
                    if (result.eventType == EventType.GOD_PASSWORD_USED) {
                        "Offline God Password used to open 15-min Maintenance Window"
                    } else {
                        "Disabling password used to open 15-min Maintenance Window"
                    }
                )
                // Attempt immediate sync of high-priority event when possible
                if (prefs.deviceRole == DeviceRole.MANAGED && remoteSync.isConfigured) {
                    val synced = remoteSync.pushHeartbeatAndEvents(
                        PermissionInspector.inspect(getApplication()),
                        emptyList(),
                        listOf(event)
                    )
                    synced.getOrNull()?.let { repo.markEventsSynced(it) }
                }
            }
            onResult(result)
        }
    }

    fun relockMaintenanceNow() {
        val closed = MaintenanceWindow(false, 0L, false)
        prefs.maintenanceWindow = closed
        maintenanceWindow.value = closed
        statusMessage.value = "Protection re-armed."
    }

    fun clearStatusMessage() {
        statusMessage.value = null
    }
}
