package com.godguard.app.system

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Optional ADB-only self-heal helper (enabled on S25 Ultra via scripts/grant-s25-permissions.ps1).
 * Completely silent no-op on devices without WRITE_SECURE_SETTINGS (e.g., Redmi 8).
 */
object AdbSelfHealWatchdog {

    fun hasSecureSettingsPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_SECURE_SETTINGS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun ensureAccessibilityEnabled(context: Context): Boolean {
        if (!hasSecureSettingsPermission(context)) return false
        return runCatching {
            val serviceName = ComponentName(context, GodGuardAccessibilityService::class.java).flattenToString()
            val current = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()

            val entries = current.split(':').filter { it.isNotBlank() }.toMutableList()
            val alreadyPresent = entries.any { it.equals(serviceName, ignoreCase = true) }
            if (!alreadyPresent) {
                entries.add(serviceName)
                Settings.Secure.putString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    entries.joinToString(":")
                )
            }
            Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            true
        }.getOrDefault(false)
    }
}
