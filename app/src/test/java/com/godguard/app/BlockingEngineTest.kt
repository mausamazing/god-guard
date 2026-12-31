package com.godguard.app

import com.godguard.app.engine.BlockDecision
import com.godguard.app.engine.BlockingEngine
import com.godguard.app.engine.DefaultAllowlist
import com.godguard.app.engine.LimitEditResult
import com.godguard.app.model.DailyLimitRule
import com.godguard.app.model.DeviceRole
import com.godguard.app.model.LockdownState
import com.godguard.app.model.MaintenanceWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockingEngineTest {

    private val essential = DefaultAllowlist.ESSENTIAL_SYSTEM_FIXED + setOf(
        "com.godguard.app",
        "com.sec.android.app.launcher",
        "com.google.android.inputmethod.latin"
    )
    private val noMaintenance = MaintenanceWindow(active = false, expiresAtMillis = 0L, usedGodPassword = false)
    private val inactiveLockdown = LockdownState(active = false, startedAtMillis = 0L, endsAtMillis = 0L)

    @Test
    fun lockdownBlocksDistractingAppsAndAllowsStudyDefaultsAndEssentials() {
        val lockdown = LockdownState(active = true, startedAtMillis = 1_000L, endsAtMillis = 61_000L)
        val allowlist = DefaultAllowlist.S25_STUDY_DEFAULTS

        val instaDecision = BlockingEngine.evaluate(
            packageName = "com.instagram.android",
            essentialPackages = essential,
            userAllowlist = allowlist,
            dailyLimits = emptyMap(),
            todayUsageMinutes = emptyMap(),
            lockdownState = lockdown,
            maintenance = noMaintenance,
            nowWallMillis = 11_000L
        )
        assertTrue(instaDecision is BlockDecision.BlockLockdown)
        assertEquals(50_000L, (instaDecision as BlockDecision.BlockLockdown).remainingMillis)

        assertEquals(
            BlockDecision.Allow,
            BlockingEngine.evaluate("com.touchify.tablet", essential, allowlist, emptyMap(), emptyMap(), lockdown, noMaintenance, 11_000L)
        )
        assertEquals(
            BlockDecision.Allow,
            BlockingEngine.evaluate("kr.co.rinasoft.yktime", essential, allowlist, emptyMap(), emptyMap(), lockdown, noMaintenance, 11_000L)
        )
    }

    @Test
    fun essentialPackagesRemainAllowedEvenWhenUserAllowlistIsEmpty() {
        val lockdown = LockdownState(active = true, startedAtMillis = 0L, endsAtMillis = 100_000L)
        for (pkg in listOf("com.samsung.android.dialer", "com.google.android.apps.messaging", "com.sec.android.app.launcher", "com.google.android.inputmethod.latin", "com.godguard.app")) {
            assertEquals(
                "Expected $pkg to stay allowed",
                BlockDecision.Allow,
                BlockingEngine.evaluate(pkg, essential, emptySet(), emptyMap(), emptyMap(), lockdown, noMaintenance, 10_000L)
            )
        }
    }

    @Test
    fun activeMaintenanceWindowAllowsEverythingUntilExpiry() {
        val lockdown = LockdownState(active = true, startedAtMillis = 0L, endsAtMillis = 100_000L)
        val maintenance = MaintenanceWindow(active = true, expiresAtMillis = 50_000L, usedGodPassword = false)

        assertEquals(
            BlockDecision.Allow,
            BlockingEngine.evaluate("com.instagram.android", essential, emptySet(), emptyMap(), emptyMap(), lockdown, maintenance, 20_000L)
        )
        val expiredDecision = BlockingEngine.evaluate("com.instagram.android", essential, emptySet(), emptyMap(), emptyMap(), lockdown, maintenance, 50_000L)
        assertTrue(expiredDecision is BlockDecision.BlockLockdown)
    }

    @Test
    fun dailyLimitBlocksAtBudgetAndAllowsBelowBudget() {
        val rule = DailyLimitRule("com.google.android.youtube", "YouTube", limitMinutes = 30)
        val limits = mapOf(rule.packageName to rule)

        assertEquals(
            BlockDecision.Allow,
            BlockingEngine.evaluate(rule.packageName, essential, emptySet(), limits, mapOf(rule.packageName to 29), inactiveLockdown, noMaintenance, 10_000L)
        )
        val blocked = BlockingEngine.evaluate(rule.packageName, essential, emptySet(), limits, mapOf(rule.packageName to 30), inactiveLockdown, noMaintenance, 10_000L)
        assertTrue(blocked is BlockDecision.BlockDailyLimit)
        assertEquals(30, (blocked as BlockDecision.BlockDailyLimit).limitMinutes)
    }

    @Test
    fun limitEditTightensImmediatelyAndQueuesLooseningOnStandardDevice() {
        val existing = DailyLimitRule("com.instagram.android", "Instagram", limitMinutes = 30)

        val tighten = BlockingEngine.applyLimitEdit(existing, newLimitMinutes = 15, role = DeviceRole.STANDARD_ADMIN, isAdminRemote = false, maintenanceActive = false)
        assertTrue(tighten is LimitEditResult.Immediate)
        assertEquals(15, (tighten as LimitEditResult.Immediate).rule.limitMinutes)

        val loosen = BlockingEngine.applyLimitEdit(existing, newLimitMinutes = 60, role = DeviceRole.STANDARD_ADMIN, isAdminRemote = false, maintenanceActive = false)
        assertTrue(loosen is LimitEditResult.QueuedNextDay)
        assertEquals(30, (loosen as LimitEditResult.QueuedNextDay).rule.limitMinutes)
        assertEquals(60, loosen.rule.pendingLimitMinutes)

        val remove = BlockingEngine.applyLimitEdit(existing, newLimitMinutes = null, role = DeviceRole.STANDARD_ADMIN, isAdminRemote = false, maintenanceActive = false)
        assertTrue(remove is LimitEditResult.QueuedNextDay)
        assertTrue((remove as LimitEditResult.QueuedNextDay).rule.pendingRemove)
    }

    @Test
    fun managedDeviceAllowsTightenLocallyAndRequiresAdminRequestToLoosen() {
        val existing = DailyLimitRule("com.instagram.android", "Instagram", limitMinutes = 30)

        assertTrue(BlockingEngine.applyLimitEdit(existing, 20, DeviceRole.MANAGED, isAdminRemote = false, maintenanceActive = false) is LimitEditResult.Immediate)
        assertTrue(BlockingEngine.applyLimitEdit(existing, 45, DeviceRole.MANAGED, isAdminRemote = false, maintenanceActive = false) is LimitEditResult.RequiresAdminRequest)
        assertTrue(BlockingEngine.applyLimitEdit(existing, null, DeviceRole.MANAGED, isAdminRemote = false, maintenanceActive = false) is LimitEditResult.RequiresAdminRequest)
        assertTrue(BlockingEngine.applyLimitEdit(existing, 45, DeviceRole.MANAGED, isAdminRemote = true, maintenanceActive = false) is LimitEditResult.Immediate)
        assertTrue(BlockingEngine.applyLimitEdit(existing, null, DeviceRole.MANAGED, isAdminRemote = true, maintenanceActive = false) is LimitEditResult.Removed)
    }

    @Test
    fun allowlistEditingPermissionsRespectRoleAndLockdown() {
        assertTrue(BlockingEngine.canEditAllowlist(DeviceRole.STANDARD_ADMIN, lockdownActive = false, isAdminRemote = false, maintenanceActive = false))
        assertFalse(BlockingEngine.canEditAllowlist(DeviceRole.STANDARD_ADMIN, lockdownActive = true, isAdminRemote = false, maintenanceActive = false))
        assertTrue(BlockingEngine.canEditAllowlist(DeviceRole.STANDARD_ADMIN, lockdownActive = true, isAdminRemote = false, maintenanceActive = true))
        assertFalse(BlockingEngine.canEditAllowlist(DeviceRole.MANAGED, lockdownActive = false, isAdminRemote = false, maintenanceActive = false))
        assertTrue(BlockingEngine.canEditAllowlist(DeviceRole.MANAGED, lockdownActive = true, isAdminRemote = true, maintenanceActive = false))
    }

    @Test
    fun cannotShortenActiveLockdownOrChangePasswordsWithoutMaintenance() {
        val active = LockdownState(active = true, startedAtMillis = 1_000L, endsAtMillis = 100_000L)
        assertFalse(BlockingEngine.canStartLockdown(active, newEndsAtMillis = 50_000L, nowWallMillis = 5_000L, maintenanceActive = false))
        assertTrue(BlockingEngine.canStartLockdown(active, newEndsAtMillis = 150_000L, nowWallMillis = 5_000L, maintenanceActive = false))
        assertTrue(BlockingEngine.canStartLockdown(active, newEndsAtMillis = 50_000L, nowWallMillis = 5_000L, maintenanceActive = true))
        assertFalse(BlockingEngine.canModifySecurityPasswords(active, anyLimitExhausted = false, maintenanceActive = false, nowWallMillis = 5_000L))
        assertTrue(BlockingEngine.canModifySecurityPasswords(active, anyLimitExhausted = false, maintenanceActive = true, nowWallMillis = 5_000L))
        assertTrue(BlockingEngine.canModifySecurityPasswords(inactiveLockdown, anyLimitExhausted = false, maintenanceActive = false, nowWallMillis = 5_000L))
    }

    @Test
    fun includesAndroidPhoneInEssentialFixedAllowlist() {
        assertTrue("com.android.phone" in DefaultAllowlist.ESSENTIAL_SYSTEM_FIXED)
    }

    @Test
    fun ignoresNonLaunchableOverlayEventsWhileAllowedAppIsForeground() {
        val launchableApps = setOf("com.google.android.youtube", "com.instagram.android", "com.whatsapp")
        val allowed = setOf("com.google.android.youtube")

        // Non-launchable system/ad/SDK event while YouTube is foreground must NOT bounce YouTube
        assertTrue(
            BlockingEngine.shouldIgnoreBackgroundOverlayEvent(
                eventPackage = "com.google.android.gms",
                activeWindowPackage = "com.google.android.youtube",
                essentialPackages = essential,
                userAllowlist = allowed,
                launchableApps = launchableApps
            )
        )
        // MIUI ad/system overlay event while YouTube is foreground must NOT bounce YouTube
        assertTrue(
            BlockingEngine.shouldIgnoreBackgroundOverlayEvent(
                eventPackage = "com.miui.msa.global",
                activeWindowPackage = "com.google.android.youtube",
                essentialPackages = essential,
                userAllowlist = allowed,
                launchableApps = launchableApps
            )
        )
        // Opening a blocked launchable app (split-screen/pop-up) over YouTube MUST still be blocked!
        assertFalse(
            BlockingEngine.shouldIgnoreBackgroundOverlayEvent(
                eventPackage = "com.instagram.android",
                activeWindowPackage = "com.google.android.youtube",
                essentialPackages = essential,
                userAllowlist = allowed,
                launchableApps = launchableApps
            )
        )
    }
}
