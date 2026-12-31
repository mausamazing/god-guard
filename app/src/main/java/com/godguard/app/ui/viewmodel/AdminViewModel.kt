package com.godguard.app.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.godguard.app.GodGuardApp
import com.godguard.app.model.AppUsageStat
import com.godguard.app.model.DailyLimitRule
import com.godguard.app.model.RemoteRequest
import com.godguard.app.model.TamperEvent
import com.godguard.app.security.PasswordHasher
import com.godguard.app.sync.ManagedDeviceSummary
import com.godguard.app.system.AdminAlertNotifier
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class AdminViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as GodGuardApp
    private val sync = app.remoteSync
    private val prefs = app.securePrefs

    val isConfigured: Boolean = sync.isConfigured
    val isSignedIn = MutableStateFlow(sync.isAdminSignedIn)
    val devices = MutableStateFlow<List<ManagedDeviceSummary>>(emptyList())
    val selectedDeviceId = MutableStateFlow<String?>(null)
    val events = MutableStateFlow<List<TamperEvent>>(emptyList())
    val requests = MutableStateFlow<List<RemoteRequest>>(emptyList())
    val apps = MutableStateFlow<List<AppUsageStat>>(emptyList())
    val allowlist = MutableStateFlow<Set<String>>(emptySet())
    val limits = MutableStateFlow<List<DailyLimitRule>>(emptyList())
    val feedback = MutableStateFlow<String?>(null)

    private var devicesJob: Job? = null
    private var detailsJob: Job? = null
    private val alertedEventIds = mutableSetOf<String>()

    init {
        if (sync.isConfigured && sync.isAdminSignedIn) {
            observeDevices()
        }
    }

    fun signIn(email: String, password: String) {
        viewModelScope.launch {
            sync.signInAdmin(email, password).onSuccess {
                isSignedIn.value = true
                observeDevices()
                feedback.value = "Signed in as Admin."
            }.onFailure {
                feedback.value = it.message ?: "Admin login failed."
            }
        }
    }

    fun signOut() {
        sync.signOutAdmin()
        isSignedIn.value = false
        devicesJob?.cancel()
        detailsJob?.cancel()
        devices.value = emptyList()
        selectedDeviceId.value = null
    }

    private fun observeDevices() {
        devicesJob?.cancel()
        devicesJob = viewModelScope.launch {
            sync.observeManagedDevices().collect { list ->
                // Never list the current S25 Ultra itself even if ever misconfigured
                val filtered = list.filter { it.deviceId != prefs.deviceId }
                devices.value = filtered
                if (selectedDeviceId.value == null && filtered.isNotEmpty()) {
                    selectDevice(filtered.first().deviceId)
                }
            }
        }
    }

    fun selectDevice(deviceId: String) {
        selectedDeviceId.value = deviceId
        detailsJob?.cancel()
        detailsJob = viewModelScope.launch {
            launch {
                sync.observeDeviceEvents(deviceId).collect { list ->
                    events.value = list
                    for (ev in list.take(10)) {
                        if (AdminAlertNotifier.isHighPriority(ev.type) &&
                            ev.id != prefs.lastAlertedEventId &&
                            alertedEventIds.add(ev.id)
                        ) {
                            prefs.lastAlertedEventId = ev.id
                            AdminAlertNotifier.showAlert(
                                getApplication(),
                                "God Guard Alert: ${ev.type.name}",
                                ev.detail,
                                ev.id.hashCode()
                            )
                        }
                    }
                }
            }
            launch { sync.observeDeviceRequests(deviceId).collect { requests.value = it } }
            launch { sync.observeDeviceApps(deviceId).collect { apps.value = it } }
            launch { sync.observeDeviceAllowlist(deviceId).collect { allowlist.value = it } }
            launch { sync.observeDeviceLimits(deviceId).collect { limits.value = it } }
        }
    }

    fun toggleRemoteAllowlist(packageName: String, allowed: Boolean) {
        val deviceId = selectedDeviceId.value ?: return
        val next = allowlist.value.toMutableSet().apply {
            if (allowed) add(packageName) else remove(packageName)
        }
        viewModelScope.launch {
            sync.updateRemoteAllowlist(deviceId, next)
                .onSuccess { feedback.value = "Updated remote allowlist." }
                .onFailure { feedback.value = it.message }
        }
    }

    fun setRemoteLimit(packageName: String, appLabel: String, minutes: Int?) {
        val deviceId = selectedDeviceId.value ?: return
        val next = limits.value.filterNot { it.packageName == packageName }.toMutableList()
        if (minutes != null && minutes > 0) {
            next.add(DailyLimitRule(packageName, appLabel, minutes, null, false, "admin"))
        }
        viewModelScope.launch {
            sync.updateRemoteDailyLimits(deviceId, next)
                .onSuccess { feedback.value = "Updated remote daily limits." }
                .onFailure { feedback.value = it.message }
        }
    }

    fun startRemoteLockdown(minutes: Int) {
        val deviceId = selectedDeviceId.value ?: return
        val safeMinutes = minutes.coerceIn(1, 1440)
        val now = System.currentTimeMillis()
        val payload = buildJsonObject {
            put("startedAtMillis", now)
            put("endsAtMillis", now + safeMinutes * 60_000L)
        }.toString()
        val label = when {
            safeMinutes >= 60 && safeMinutes % 60 == 0 -> "${safeMinutes / 60}h"
            safeMinutes > 60 -> "${safeMinutes / 60}h ${safeMinutes % 60}m"
            else -> "${safeMinutes}m"
        }
        viewModelScope.launch {
            sync.sendCommand(deviceId, "START_LOCKDOWN", payload)
                .onSuccess { feedback.value = "Remote $label lockdown sent." }
                .onFailure { feedback.value = it.message }
        }
    }

    fun endRemoteLockdown() {
        val deviceId = selectedDeviceId.value ?: return
        viewModelScope.launch {
            sync.sendCommand(deviceId, "END_LOCKDOWN", "{}")
                .onSuccess { feedback.value = "End lockdown command sent." }
                .onFailure { feedback.value = it.message }
        }
    }

    fun rotateDisablePassword(newPassword: String) {
        val deviceId = selectedDeviceId.value ?: return
        if (newPassword.length < 4) {
            feedback.value = "Password must be at least 4 characters."
            return
        }
        viewModelScope.launch {
            val hash = PasswordHasher.hash(newPassword.trim())
            sync.rotateDisablePassword(deviceId, hash)
                .onSuccess { feedback.value = "Dynamic disabling password rotated." }
                .onFailure { feedback.value = it.message }
        }
    }

    fun rotateGodPassword(newPassword: String) {
        val deviceId = selectedDeviceId.value ?: return
        if (newPassword.length < 4) {
            feedback.value = "God Password must be at least 4 characters."
            return
        }
        viewModelScope.launch {
            val hash = PasswordHasher.hash(newPassword.trim())
            sync.rotateGodPassword(deviceId, hash)
                .onSuccess { feedback.value = "Offline God Password updated." }
                .onFailure { feedback.value = it.message }
        }
    }

    fun resolveRequest(request: RemoteRequest, approved: Boolean) {
        val deviceId = selectedDeviceId.value ?: return
        viewModelScope.launch {
            sync.resolveRequest(deviceId, request, approved)
                .onSuccess { feedback.value = if (approved) "Request approved." else "Request denied." }
                .onFailure { feedback.value = it.message }
        }
    }

    fun clearFeedback() { feedback.value = null }
}
