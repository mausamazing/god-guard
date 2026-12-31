package com.godguard.app.system

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import com.godguard.app.engine.DefaultAllowlist
import com.godguard.app.model.LaunchableApp

object AppCatalog {

    fun getLaunchableApps(context: Context): List<LaunchableApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        val ownPkg = context.packageName
        return resolved
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == ownPkg) return@mapNotNull null
                val label = info.loadLabel(pm)?.toString()?.ifBlank { pkg } ?: pkg
                LaunchableApp(packageName = pkg, label = label)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun getAppLabel(context: Context, packageName: String): String {
        return runCatching {
            val info = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(packageName)
    }

    fun resolveEssentialPackages(context: Context): Set<String> {
        val result = mutableSetOf<String>()
        result.addAll(DefaultAllowlist.ESSENTIAL_SYSTEM_FIXED)
        result.add(context.packageName)

        // Default dialer
        runCatching {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            tm?.defaultDialerPackage?.takeIf { it.isNotBlank() }?.let { result.add(it) }
        }

        // Default SMS app
        runCatching {
            Telephony.Sms.getDefaultSmsPackage(context)?.takeIf { it.isNotBlank() }?.let { result.add(it) }
        }

        // Active launcher / home screen
        runCatching {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolved = context.packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            resolved?.activityInfo?.packageName?.takeIf { it.isNotBlank() }?.let { result.add(it) }
            // Also include all installed launchers to avoid blocking recents/home switches
            val allHomes = context.packageManager.queryIntentActivities(homeIntent, 0)
            allHomes.forEach { it.activityInfo?.packageName?.let { p -> result.add(p) } }
        }

        // Active keyboard (IME)
        runCatching {
            val ime = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ime?.substringBefore("/")?.takeIf { it.isNotBlank() }?.let { result.add(it) }
        }

        // Android system runtime/overlay helpers so allowed apps (e.g. YouTube) never get closed by ads/dialogs/toasts
        result.add("android")
        result.add("com.android.systemui")
        result.add("com.google.android.gms")
        result.add("com.google.android.gsf")
        result.add("com.google.android.webview")
        result.add("com.android.webview")
        result.add("com.android.permissioncontroller")
        result.add("com.google.android.permissioncontroller")
        result.add("com.android.captiveportallogin")
        return result
    }
}
