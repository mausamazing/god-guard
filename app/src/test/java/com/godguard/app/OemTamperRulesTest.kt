package com.godguard.app

import com.godguard.app.engine.BounceDebouncer
import com.godguard.app.engine.OemFamily
import com.godguard.app.engine.OemTamperRules
import com.godguard.app.engine.TamperDecision
import com.godguard.app.engine.WindowSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OemTamperRulesTest {

    private val samsungRules = OemTamperRules(OemFamily.SAMSUNG_ONE_UI)
    private val miuiRules = OemTamperRules(OemFamily.XIAOMI_MIUI)

    @Test
    fun blocksGodGuardAppInfoForceStopAndClearData24x7() {
        val snapshot = WindowSnapshot(
            packageName = "com.android.settings",
            className = "com.android.settings.applications.InstalledAppDetails",
            visibleTexts = listOf("App info", "God Guard", "Uninstall", "Force stop", "Storage")
        )
        val decision = samsungRules.evaluate(snapshot, tierBActive = false, maintenanceActive = false)
        assertTrue(decision is TamperDecision.Block)
        assertEquals("TIER_A", (decision as TamperDecision.Block).tier)
    }

    @Test
    fun blocksSamsungSettingsSearchDuringLockdownOrExhaustedLimit() {
        val search = WindowSnapshot(
            packageName = "com.android.settings.intelligence",
            className = "com.android.settings.intelligence.search.SearchActivity",
            visibleTexts = listOf("Search settings")
        )
        assertEquals(TamperDecision.Allow, samsungRules.evaluate(search, tierBActive = false, maintenanceActive = false))
        val blocked = samsungRules.evaluate(search, tierBActive = true, maintenanceActive = false)
        assertTrue(blocked is TamperDecision.Block)
        assertEquals("TIER_B", (blocked as TamperDecision.Block).tier)
    }

    @Test
    fun blocksSamsungActiveAppsKillDialogAndDeviceCareTargetingGodGuard() {
        val activeApps = WindowSnapshot(
            packageName = "com.android.systemui",
            className = "android.app.Dialog",
            visibleTexts = listOf("Active apps", "God Guard", "Stop")
        )
        assertTrue(samsungRules.evaluate(activeApps, tierBActive = false, maintenanceActive = false) is TamperDecision.Block)

        val deviceCare = WindowSnapshot(
            packageName = "com.samsung.android.lool",
            className = "com.samsung.android.sm.battery.ui.BatteryActivity",
            visibleTexts = listOf("God Guard", "Deep sleeping apps", "Put to sleep")
        )
        assertTrue(samsungRules.evaluate(deviceCare, tierBActive = false, maintenanceActive = false) is TamperDecision.Block)

        val harmlessDeviceCare = WindowSnapshot(
            packageName = "com.samsung.android.lool",
            className = "com.samsung.android.sm.score.ui.ScoreBoardActivity",
            visibleTexts = listOf("Device care", "Great", "Battery", "Storage")
        )
        assertEquals(TamperDecision.Allow, samsungRules.evaluate(harmlessDeviceCare, tierBActive = false, maintenanceActive = false))
    }

    @Test
    fun blocksMiuiSecurityCenterAndPowerKeeperTargetingGodGuard() {
        val miuiAppInfo = WindowSnapshot(
            packageName = "com.miui.securitycenter",
            className = "com.miui.appmanager.ApplicationsDetailsActivity",
            visibleTexts = listOf("App info", "God Guard", "Clear data", "Force stop")
        )
        assertTrue(miuiRules.evaluate(miuiAppInfo, tierBActive = false, maintenanceActive = false) is TamperDecision.Block)

        val powerKeeper = WindowSnapshot(
            packageName = "com.miui.powerkeeper",
            className = "com.miui.powerkeeper.ui.HiddenAppsConfigActivity",
            visibleTexts = listOf("God Guard", "Battery saver", "Restrict background activity")
        )
        assertTrue(miuiRules.evaluate(powerKeeper, tierBActive = false, maintenanceActive = false) is TamperDecision.Block)
    }

    @Test
    fun allowsTierCSafeBasicSettingsAndOwnOverlayEvenWhenLocked() {
        val wifi = WindowSnapshot("com.android.settings", "com.android.settings.Settings\$WifiSettingsActivity", listOf("Wi-Fi", "Connections"))
        val display = WindowSnapshot("com.android.settings", "com.android.settings.DisplaySettings", listOf("Display", "Brightness"))
        val sound = WindowSnapshot("com.android.settings", "com.android.settings.SoundSettings", listOf("Sound and vibration"))
        val ownOverlay = WindowSnapshot("com.godguard.app", "com.godguard.app.system.BlockOverlayActivity", listOf("God Guard", "Force stop", "Clear data"))

        assertEquals(TamperDecision.AllowSafeSettings, samsungRules.evaluate(wifi, tierBActive = true, maintenanceActive = false))
        assertEquals(TamperDecision.AllowSafeSettings, samsungRules.evaluate(display, tierBActive = true, maintenanceActive = false))
        assertEquals(TamperDecision.AllowSafeSettings, samsungRules.evaluate(sound, tierBActive = true, maintenanceActive = false))
        assertEquals(TamperDecision.Allow, samsungRules.evaluate(ownOverlay, tierBActive = true, maintenanceActive = false))
    }

    @Test
    fun maintenanceWindowDisablesTamperBlockingTemporarily() {
        val snapshot = WindowSnapshot(
            packageName = "com.android.settings",
            className = "com.android.settings.applications.InstalledAppDetails",
            visibleTexts = listOf("God Guard", "Force stop", "Uninstall")
        )
        assertEquals(TamperDecision.Allow, samsungRules.evaluate(snapshot, tierBActive = true, maintenanceActive = true))
    }

    @Test
    fun debouncerSuppressesDuplicateBounceWithin400ms() {
        val debouncer = BounceDebouncer(cooldownMillis = 400L)
        assertTrue(debouncer.shouldTrigger("settings:appinfo", nowElapsedMillis = 1_000L))
        assertFalse(debouncer.shouldTrigger("settings:appinfo", nowElapsedMillis = 1_250L))
        assertTrue(debouncer.shouldTrigger("settings:appinfo", nowElapsedMillis = 1_400L))
    }

    @Test
    fun blocksOneUiSubSettingsAccessibilityAndDeviceAdminToggles() {
        val accessibilitySub = WindowSnapshot(
            packageName = "com.android.settings",
            className = "com.android.settings.SubSettings",
            visibleTexts = listOf("Installed apps", "God Guard Protection", "On", "Off")
        )
        assertTrue(samsungRules.evaluate(accessibilitySub, tierBActive = false, maintenanceActive = false) is TamperDecision.Block)

        val adminSub = WindowSnapshot(
            packageName = "com.android.settings",
            className = "com.android.settings.SubSettings",
            visibleTexts = listOf("Device admin apps", "God Guard", "Deactivate")
        )
        assertTrue(samsungRules.evaluate(adminSub, tierBActive = false, maintenanceActive = false) is TamperDecision.Block)
    }

    @Test
    fun allowsTopLevelSettingsHomepageEvenWhenDeveloperOptionsRowVisible() {
        val dashboard = WindowSnapshot(
            packageName = "com.android.settings",
            className = "com.android.settings.homepage.SettingsHomepageActivity",
            visibleTexts = listOf("Settings", "Connections", "Display", "Developer options", "About phone")
        )
        assertEquals(TamperDecision.Allow, samsungRules.evaluate(dashboard, tierBActive = true, maintenanceActive = false))
    }

    @Test
    fun allowsPackageInstallerUpdateDialogButBlocksUninstallDialog() {
        val updateDialog = WindowSnapshot(
            packageName = "com.google.android.packageinstaller",
            className = "com.android.packageinstaller.InstallStart",
            visibleTexts = listOf("God Guard", "Do you want to update this app?", "Update", "Cancel")
        )
        assertEquals(TamperDecision.Allow, samsungRules.evaluate(updateDialog, tierBActive = false, maintenanceActive = false))

        val uninstallDialog = WindowSnapshot(
            packageName = "com.google.android.packageinstaller",
            className = "com.android.packageinstaller.UninstallerActivity",
            visibleTexts = listOf("God Guard", "Do you want to uninstall this app?", "OK", "Cancel")
        )
        assertTrue(samsungRules.evaluate(uninstallDialog, tierBActive = false, maintenanceActive = false) is TamperDecision.Block)
    }

    @Test
    fun allowsActivatingDeviceAdminWhenNotYetEnabledButBlocksDeactivationOnceEnabled() {
        val activateScreen = WindowSnapshot(
            packageName = "com.android.settings",
            className = "com.samsung.android.settings.applications.specialaccess.SecDeviceAdminAdd",
            visibleTexts = listOf("Activate device admin app?", "God Guard", "Helps prevent accidental uninstallation of God Guard", "Activate", "Cancel")
        )
        assertEquals(
            TamperDecision.AllowSafeSettings,
            samsungRules.evaluate(activateScreen, tierBActive = true, maintenanceActive = false, deviceAdminEnabled = false)
        )

        val deactivateScreen = WindowSnapshot(
            packageName = "com.android.settings",
            className = "com.android.settings.applications.specialaccess.deviceadmin.DeviceAdminAdd",
            visibleTexts = listOf("Device admin app", "God Guard", "Deactivate this device admin app", "Cancel")
        )
        assertTrue(
            samsungRules.evaluate(deactivateScreen, tierBActive = false, maintenanceActive = false, deviceAdminEnabled = true) is TamperDecision.Block
        )

        // Even while Device Admin is not enabled, App Info Force Stop / Clear Data stays blocked 24/7!
        val appInfo = WindowSnapshot(
            packageName = "com.android.settings",
            className = "com.android.settings.applications.InstalledAppDetails",
            visibleTexts = listOf("App info", "God Guard", "Force stop", "Storage")
        )
        assertTrue(
            samsungRules.evaluate(appInfo, tierBActive = false, maintenanceActive = false, deviceAdminEnabled = false) is TamperDecision.Block
        )
    }
}
