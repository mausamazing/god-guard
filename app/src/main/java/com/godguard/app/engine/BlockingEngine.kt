package com.godguard.app.engine

import com.godguard.app.model.DailyLimitRule
import com.godguard.app.model.DeviceRole
import com.godguard.app.model.LockdownState
import com.godguard.app.model.MaintenanceWindow

object DefaultAllowlist {
    val S25_STUDY_DEFAULTS = setOf(
        "com.touchify.tablet",     // Touchify
        "kr.co.rinasoft.yktime"    // Flip focus timer
    )

    val ESSENTIAL_SYSTEM_FIXED = setOf(
        "com.samsung.android.dialer",
        "com.samsung.android.incallui",
        "com.android.incallui",
        "com.android.server.telecom",
        "com.android.server.telecomui",
        "com.android.phone",
        "com.samsung.android.emergency",
        "com.samsung.android.app.contacts",
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.android.emergency",
        "com.google.android.dialer",
        "com.android.contacts",
        "com.android.dialer"
    )
}

sealed interface BlockDecision {
    data object Allow : BlockDecision
    data class BlockLockdown(val remainingMillis: Long) : BlockDecision
    data class BlockDailyLimit(val appLabel: String, val limitMinutes: Int) : BlockDecision
}

sealed interface LimitEditResult {
    data class Immediate(val rule: DailyLimitRule) : LimitEditResult
    data class QueuedNextDay(val rule: DailyLimitRule) : LimitEditResult
    data object RequiresAdminRequest : LimitEditResult
    data object Removed : LimitEditResult
}

object BlockingEngine {

    fun evaluate(
        packageName: String,
        essentialPackages: Set<String>,
        userAllowlist: Set<String>,
        dailyLimits: Map<String, DailyLimitRule>,
        todayUsageMinutes: Map<String, Int>,
        lockdownState: LockdownState,
        maintenance: MaintenanceWindow,
        nowWallMillis: Long
    ): BlockDecision {
        if (packageName.isBlank()) return BlockDecision.Allow
        if (maintenance.isCurrentlyActive(nowWallMillis)) return BlockDecision.Allow
        if (packageName in essentialPackages) return BlockDecision.Allow

        // Full Lockdown takes precedence over non-essential apps
        if (lockdownState.active && nowWallMillis < lockdownState.endsAtMillis) {
            if (packageName !in userAllowlist) {
                return BlockDecision.BlockLockdown(remainingMillis = lockdownState.endsAtMillis - nowWallMillis)
            }
        }

        // Daily limit enforcement
        val limitRule = dailyLimits[packageName]
        if (limitRule != null && limitRule.limitMinutes > 0) {
            val used = todayUsageMinutes[packageName] ?: 0
            if (used >= limitRule.limitMinutes) {
                return BlockDecision.BlockDailyLimit(
                    appLabel = limitRule.appLabel,
                    limitMinutes = limitRule.limitMinutes
                )
            }
        }

        return BlockDecision.Allow
    }

    fun applyLimitEdit(
        existing: DailyLimitRule?,
        newLimitMinutes: Int?,
        role: DeviceRole,
        isAdminRemote: Boolean,
        maintenanceActive: Boolean,
        packageName: String = existing?.packageName ?: "",
        appLabel: String = existing?.appLabel ?: packageName
    ): LimitEditResult {
        val clamped = newLimitMinutes?.coerceIn(1, 720)

        // Admin remote or active Maintenance Window applies immediately
        if (isAdminRemote || maintenanceActive) {
            return if (clamped == null) {
                LimitEditResult.Removed
            } else {
                LimitEditResult.Immediate(
                    DailyLimitRule(
                        packageName = packageName,
                        appLabel = appLabel,
                        limitMinutes = clamped,
                        pendingLimitMinutes = null,
                        pendingRemove = false,
                        updatedBy = if (isAdminRemote) "admin" else "device"
                    )
                )
            }
        }

        // Adding a new limit or tightening an existing limit always applies immediately
        if (existing == null) {
            return if (clamped == null) {
                LimitEditResult.Removed
            } else {
                LimitEditResult.Immediate(
                    DailyLimitRule(packageName, appLabel, clamped, null, false, "device")
                )
            }
        }

        if (clamped != null && clamped <= existing.limitMinutes) {
            return LimitEditResult.Immediate(
                existing.copy(limitMinutes = clamped, pendingLimitMinutes = null, pendingRemove = false)
            )
        }

        // Loosening or removing an existing limit
        return if (role == DeviceRole.MANAGED) {
            LimitEditResult.RequiresAdminRequest
        } else {
            if (clamped == null) {
                LimitEditResult.QueuedNextDay(existing.copy(pendingRemove = true, pendingLimitMinutes = null))
            } else {
                LimitEditResult.QueuedNextDay(existing.copy(pendingLimitMinutes = clamped, pendingRemove = false))
            }
        }
    }

    fun canEditAllowlist(
        role: DeviceRole,
        lockdownActive: Boolean,
        isAdminRemote: Boolean,
        maintenanceActive: Boolean
    ): Boolean {
        if (isAdminRemote || maintenanceActive) return true
        if (role == DeviceRole.MANAGED) return false
        return !lockdownActive
    }

    fun canStartLockdown(
        current: LockdownState,
        newEndsAtMillis: Long,
        nowWallMillis: Long,
        maintenanceActive: Boolean
    ): Boolean {
        if (maintenanceActive) return true
        if (!current.active || nowWallMillis >= current.endsAtMillis) return newEndsAtMillis > nowWallMillis
        // While a lockdown is active, only extending it is allowed (never shortening).
        return newEndsAtMillis >= current.endsAtMillis
    }

    fun canModifySecurityPasswords(
        lockdown: LockdownState,
        anyLimitExhausted: Boolean,
        maintenanceActive: Boolean,
        nowWallMillis: Long
    ): Boolean {
        if (maintenanceActive) return true
        val lockActive = lockdown.active && nowWallMillis < lockdown.endsAtMillis
        return !lockActive && !anyLimitExhausted
    }

    /**
     * Prevents non-launchable system/ad/SDK/overlay window events from kicking a user out
     * of an allowed foreground app (e.g. YouTube playback, ads, Cast, or MIUI system toasts),
     * while still blocking real launchable distracting apps opened in split-screen/pop-up.
     */
    fun shouldIgnoreBackgroundOverlayEvent(
        eventPackage: String,
        activeWindowPackage: String?,
        essentialPackages: Set<String>,
        userAllowlist: Set<String>,
        launchableApps: Set<String>
    ): Boolean {
        if (activeWindowPackage.isNullOrBlank() || activeWindowPackage == eventPackage) return false
        val activeIsAllowed = activeWindowPackage in essentialPackages || activeWindowPackage in userAllowlist
        if (!activeIsAllowed) return false
        // If event came from a real launchable user app (e.g. pop-up Instagram), still enforce blocking.
        return eventPackage !in launchableApps
    }
}
