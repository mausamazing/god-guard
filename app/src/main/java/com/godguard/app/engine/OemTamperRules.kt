package com.godguard.app.engine

enum class OemFamily {
    SAMSUNG_ONE_UI,
    XIAOMI_MIUI,
    GENERIC_AOSP;

    companion object {
        fun detect(manufacturer: String): OemFamily {
            val m = manufacturer.lowercase()
            return when {
                m.contains("samsung") -> SAMSUNG_ONE_UI
                m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") -> XIAOMI_MIUI
                else -> GENERIC_AOSP
            }
        }
    }
}

data class WindowSnapshot(
    val packageName: String,
    val className: String,
    val visibleTexts: List<String>,
    val ownAppLabel: String = "God Guard"
)

sealed interface TamperDecision {
    data object Allow : TamperDecision
    data class Block(val tier: String, val reason: String) : TamperDecision
}

class BounceDebouncer(private val cooldownMillis: Long = 400L) {
    private val lastTriggers = mutableMapOf<String, Long>()

    fun shouldTrigger(key: String, nowElapsedMillis: Long): Boolean {
        val last = lastTriggers[key]
        if (last != null && nowElapsedMillis - last < cooldownMillis) {
            return false
        }
        lastTriggers[key] = nowElapsedMillis
        return true
    }
}

class OemTamperRules(val oemFamily: OemFamily) {

    fun evaluate(
        snapshot: WindowSnapshot,
        tierBActive: Boolean,
        maintenanceActive: Boolean
    ): TamperDecision {
        if (maintenanceActive) return TamperDecision.Allow
        val pkg = snapshot.packageName.lowercase()
        val cls = snapshot.className.lowercase()
        if (pkg == OWN_PACKAGE) return TamperDecision.Allow

        val combinedText = snapshot.visibleTexts.joinToString(" ").lowercase()
        val ownLabel = snapshot.ownAppLabel.lowercase()
        val mentionsSelf = combinedText.contains(ownLabel) || combinedText.contains(OWN_PACKAGE)

        // Tier C: Safe basic Settings always allowed (unless directly targeting God Guard)
        if (pkg == SETTINGS_PKG && !mentionsSelf && isTierCSafeSettings(cls)) {
            return TamperDecision.Allow
        }

        // Tier A (24/7): Protect God Guard's own tamper surfaces on all OEMs
        if (pkg in PACKAGE_INSTALLERS && mentionsSelf) {
            return TamperDecision.Block("TIER_A", "Uninstall dialog blocked")
        }
        if (pkg == SETTINGS_PKG && mentionsSelf) {
            if (hasAny(combinedText, APP_TAMPER_KEYWORDS) || hasAny(cls, APP_TAMPER_CLASSES)) {
                return TamperDecision.Block("TIER_A", "App protection settings blocked")
            }
        }
        if (pkg == SETTINGS_PKG && hasAny(cls, DEVICE_ADMIN_CLASSES) && mentionsSelf) {
            return TamperDecision.Block("TIER_A", "Device Admin page blocked")
        }
        if (pkg == SETTINGS_PKG && hasAny(cls, ACCESSIBILITY_CLASSES) && (mentionsSelf || combinedText.contains("installed apps"))) {
            if (mentionsSelf) {
                return TamperDecision.Block("TIER_A", "Accessibility toggle blocked")
            }
        }

        // Samsung One UI specifics
        if (oemFamily == OemFamily.SAMSUNG_ONE_UI) {
            if (pkg == "com.samsung.android.lool" && mentionsSelf) {
                return TamperDecision.Block("TIER_A", "Device Care control for God Guard blocked")
            }
            if (pkg == "com.android.systemui" && mentionsSelf && combinedText.contains("active apps") && combinedText.contains("stop")) {
                return TamperDecision.Block("TIER_A", "Active Apps stop dialog blocked")
            }
            if ((pkg == "com.android.vending" || pkg == "com.sec.android.app.samsungapps") && mentionsSelf && combinedText.contains("uninstall")) {
                return TamperDecision.Block("TIER_A", "Store uninstall blocked")
            }
        }

        // Xiaomi MIUI specifics (Redmi 8, Android 10 / MIUI 12.5)
        if (oemFamily == OemFamily.XIAOMI_MIUI) {
            if (pkg == "com.miui.securitycenter" && mentionsSelf) {
                return TamperDecision.Block("TIER_A", "MIUI Security Center control blocked")
            }
            if (pkg == "com.miui.powerkeeper" && mentionsSelf) {
                return TamperDecision.Block("TIER_A", "MIUI battery restriction page blocked")
            }
        }

        // Tier B (Active Full Lockdown or any exhausted Daily Limit)
        if (tierBActive) {
            if (pkg in SETTINGS_SEARCH_PACKAGES) {
                return TamperDecision.Block("TIER_B", "Settings search disabled during active lock")
            }
            if (pkg == SETTINGS_PKG) {
                if (hasAny(cls, TIER_B_SETTINGS_CLASSES) || hasAny(combinedText, TIER_B_SETTINGS_KEYWORDS)) {
                    return TamperDecision.Block("TIER_B", "Sensitive system setting disabled during active lock")
                }
            }
        }

        return TamperDecision.Allow
    }

    private fun isTierCSafeSettings(cls: String): Boolean {
        return TIER_C_SAFE_CLASSES.any { cls.contains(it) }
    }

    private fun hasAny(haystack: String, needles: List<String>): Boolean {
        return needles.any { haystack.contains(it) }
    }

    companion object {
        const val OWN_PACKAGE = "com.godguard.app"
        private const val SETTINGS_PKG = "com.android.settings"

        private val PACKAGE_INSTALLERS = setOf(
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller"
        )

        private val SETTINGS_SEARCH_PACKAGES = setOf(
            "com.android.settings.intelligence",
            "com.samsung.android.settings.intelligence"
        )

        private val APP_TAMPER_KEYWORDS = listOf(
            "force stop",
            "clear data",
            "clear storage",
            "clear cache",
            "uninstall",
            "disable",
            "deactivate",
            "remove admin"
        )

        private val APP_TAMPER_CLASSES = listOf(
            "installedappdetails",
            "storage",
            "appinfo",
            "deviceadmin",
            "accessibility"
        )

        private val DEVICE_ADMIN_CLASSES = listOf("deviceadmin")
        private val ACCESSIBILITY_CLASSES = listOf("accessibility")

        private val TIER_B_SETTINGS_CLASSES = listOf(
            "datetime",
            "dateandtime",
            "developeroptions",
            "developmentsettings",
            "masterclear",
            "factoryreset",
            "resetdashboard"
        )

        private val TIER_B_SETTINGS_KEYWORDS = listOf(
            "automatic date and time",
            "set date",
            "usb debugging",
            "developer options",
            "factory data reset",
            "erase all data"
        )

        private val TIER_C_SAFE_CLASSES = listOf(
            "wifisettings",
            "bluetoothsettings",
            "displaysettings",
            "soundsettings",
            "connectionssettings",
            "networkdashboard",
            "zenmodesettings"
        )
    }
}
