package com.godguard.app.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.godguard.app.model.DeviceRole
import com.godguard.app.model.LockdownState
import com.godguard.app.model.MaintenanceWindow

class SecurePrefs(context: Context) {

    private val prefs: SharedPreferences = createEncryptedPrefs(context)

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "god_guard_secure_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            // Fallback on unusual keystore states (e.g. older MIUI edge cases)
            context.getSharedPreferences("god_guard_prefs_fallback", Context.MODE_PRIVATE)
        }
    }

    var deviceRole: DeviceRole
        get() = runCatching {
            DeviceRole.valueOf(prefs.getString(KEY_ROLE, DeviceRole.UNSET.name) ?: DeviceRole.UNSET.name)
        }.getOrDefault(DeviceRole.UNSET)
        set(value) = prefs.edit().putString(KEY_ROLE, value.name).apply()

    var deviceId: String
        get() = prefs.getString(KEY_DEVICE_ID, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DEVICE_ID, value).apply()

    var deviceDisplayName: String
        get() = prefs.getString(KEY_DISPLAY_NAME, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DISPLAY_NAME, value).apply()

    var adminUid: String
        get() = prefs.getString(KEY_ADMIN_UID, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ADMIN_UID, value).apply()

    var geminiApiKey: String
        get() = prefs.getString(KEY_GEMINI_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_GEMINI_API_KEY, value.trim()).apply()

    val hasBuiltInGeminiKey: Boolean
        get() = com.godguard.app.BuildConfig.DEFAULT_GEMINI_API_KEY.isNotBlank()

    fun effectiveGeminiApiKey(): String =
        geminiApiKey.ifBlank { com.godguard.app.BuildConfig.DEFAULT_GEMINI_API_KEY }

    var geminiModel: String
        get() {
            val saved = prefs.getString(KEY_GEMINI_MODEL, DEFAULT_GEMINI_MODEL) ?: DEFAULT_GEMINI_MODEL
            // Auto-migrate deprecated gemini-2.5-flash to gemini-3.5-flash-lite
            return if (saved.isBlank() || saved == "gemini-2.5-flash") DEFAULT_GEMINI_MODEL else saved
        }
        set(value) = prefs.edit().putString(KEY_GEMINI_MODEL, value.trim().ifEmpty { DEFAULT_GEMINI_MODEL }).apply()

    var aiAutoMonitorEnabled: Boolean
        get() = prefs.getBoolean(KEY_AI_AUTO_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_AI_AUTO_ENABLED, value).apply()

    var lastAiAutoRunDateKey: String
        get() = prefs.getString(KEY_AI_LAST_RUN_DATE, "") ?: ""
        set(value) = prefs.edit().putString(KEY_AI_LAST_RUN_DATE, value).apply()

    var latestAiSummary: String
        get() = prefs.getString(KEY_AI_LAST_SUMMARY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_AI_LAST_SUMMARY, value).apply()

    var studyGoal: String
        get() = prefs.getString(KEY_STUDY_GOAL, "Exam preparation — keep distracting apps strictly limited.")
            ?: "Exam preparation — keep distracting apps strictly limited."
        set(value) = prefs.edit().putString(KEY_STUDY_GOAL, value.trim()).apply()

    var friendAccountabilityEnabled: Boolean
        get() = prefs.getBoolean(KEY_FRIEND_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_FRIEND_ENABLED, value).apply()

    var friendPinHash: HashedSecret?
        get() = getHashed(KEY_FRIEND_PIN_HASH, KEY_FRIEND_PIN_SALT)
        set(value) = setHashed(KEY_FRIEND_PIN_HASH, KEY_FRIEND_PIN_SALT, value)

    var dynamicDisablePasswordHash: HashedSecret?
        get() = getHashed(KEY_DISABLE_HASH, KEY_DISABLE_SALT)
        set(value) = setHashed(KEY_DISABLE_HASH, KEY_DISABLE_SALT, value)

    var dynamicDisablePasswordVersion: Int
        get() = prefs.getInt(KEY_DISABLE_VERSION, 0)
        set(value) = prefs.edit().putInt(KEY_DISABLE_VERSION, value).apply()

    var godPasswordHash: HashedSecret
        get() = getHashed(KEY_GOD_HASH, KEY_GOD_SALT) ?: DEFAULT_GOD_PASSWORD_HASH
        set(value) = setHashed(KEY_GOD_HASH, KEY_GOD_SALT, value)

    var lockdownState: LockdownState
        get() = LockdownState(
            active = prefs.getBoolean(KEY_LOCK_ACTIVE, false),
            startedAtMillis = prefs.getLong(KEY_LOCK_START, 0L),
            endsAtMillis = prefs.getLong(KEY_LOCK_END, 0L),
            startedBy = prefs.getString(KEY_LOCK_BY, "device") ?: "device"
        )
        set(value) = prefs.edit()
            .putBoolean(KEY_LOCK_ACTIVE, value.active)
            .putLong(KEY_LOCK_START, value.startedAtMillis)
            .putLong(KEY_LOCK_END, value.endsAtMillis)
            .putString(KEY_LOCK_BY, value.startedBy)
            .apply()

    var maintenanceWindow: MaintenanceWindow
        get() = MaintenanceWindow(
            active = prefs.getBoolean(KEY_MAINT_ACTIVE, false),
            expiresAtMillis = prefs.getLong(KEY_MAINT_EXPIRES, 0L),
            usedGodPassword = prefs.getBoolean(KEY_MAINT_GOD, false)
        )
        set(value) = prefs.edit()
            .putBoolean(KEY_MAINT_ACTIVE, value.active)
            .putLong(KEY_MAINT_EXPIRES, value.expiresAtMillis)
            .putBoolean(KEY_MAINT_GOD, value.usedGodPassword)
            .apply()

    var lastWallMillis: Long
        get() = prefs.getLong(KEY_LAST_WALL, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_WALL, value).apply()

    var lastElapsedMillis: Long
        get() = prefs.getLong(KEY_LAST_ELAPSED, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_ELAPSED, value).apply()

    var lastResetDateKey: String
        get() = prefs.getString(KEY_LAST_RESET_DATE, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_RESET_DATE, value).apply()

    var lastAlertedEventId: String
        get() = prefs.getString(KEY_LAST_ALERT_EVENT_ID, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_ALERT_EVENT_ID, value).apply()

    var defaultsSeeded: Boolean
        get() = prefs.getBoolean(KEY_DEFAULTS_SEEDED, false)
        set(value) = prefs.edit().putBoolean(KEY_DEFAULTS_SEEDED, value).apply()

    private fun getHashed(hashKey: String, saltKey: String): HashedSecret? {
        val h = prefs.getString(hashKey, null) ?: return null
        val s = prefs.getString(saltKey, null) ?: return null
        return if (h.isNotEmpty() && s.isNotEmpty()) HashedSecret(h, s) else null
    }

    private fun setHashed(hashKey: String, saltKey: String, value: HashedSecret?) {
        val editor = prefs.edit()
        if (value == null) {
            editor.remove(hashKey).remove(saltKey)
        } else {
            editor.putString(hashKey, value.hashHex).putString(saltKey, value.saltHex)
        }
        editor.apply()
    }

    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite"

        private const val KEY_ROLE = "device_role"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DISPLAY_NAME = "device_display_name"
        private const val KEY_ADMIN_UID = "admin_uid"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_AI_AUTO_ENABLED = "ai_auto_enabled"
        private const val KEY_AI_LAST_RUN_DATE = "ai_last_run_date"
        private const val KEY_AI_LAST_SUMMARY = "ai_last_summary"
        private const val KEY_STUDY_GOAL = "study_goal"
        private const val KEY_FRIEND_ENABLED = "friend_enabled"
        private const val KEY_FRIEND_PIN_HASH = "friend_pin_hash"
        private const val KEY_FRIEND_PIN_SALT = "friend_pin_salt"
        private const val KEY_DISABLE_HASH = "disable_hash"
        private const val KEY_DISABLE_SALT = "disable_salt"
        private const val KEY_DISABLE_VERSION = "disable_version"
        private const val KEY_GOD_HASH = "god_hash"
        private const val KEY_GOD_SALT = "god_salt"
        private const val KEY_LOCK_ACTIVE = "lock_active"
        private const val KEY_LOCK_START = "lock_start"
        private const val KEY_LOCK_END = "lock_end"
        private const val KEY_LOCK_BY = "lock_by"
        private const val KEY_MAINT_ACTIVE = "maint_active"
        private const val KEY_MAINT_EXPIRES = "maint_expires"
        private const val KEY_MAINT_GOD = "maint_god"
        private const val KEY_LAST_WALL = "last_wall"
        private const val KEY_LAST_ELAPSED = "last_elapsed"
        private const val KEY_LAST_RESET_DATE = "last_reset_date"
        private const val KEY_LAST_ALERT_EVENT_ID = "last_alert_event_id"
        private const val KEY_DEFAULTS_SEEDED = "defaults_seeded"
    }
}
