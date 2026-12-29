package com.godguard.app.engine

import com.godguard.app.model.EventType
import com.godguard.app.model.MaintenanceWindow
import com.godguard.app.security.HashedSecret
import com.godguard.app.security.PasswordHasher

sealed interface FetchResult {
    data class Found(val hash: HashedSecret, val version: Int) : FetchResult
    data object NotConfigured : FetchResult
    data class Unreachable(val reason: String) : FetchResult
}

interface OnlinePasswordFetcher {
    suspend fun fetchDynamicPasswordHash(): FetchResult
}

sealed interface MaintenanceAuthResult {
    data class Unlocked(val window: MaintenanceWindow, val eventType: EventType) : MaintenanceAuthResult
    data class Denied(val message: String, val allowGodPasswordHint: Boolean) : MaintenanceAuthResult
}

object MaintenanceAuthEngine {
    const val DEFAULT_WINDOW_MILLIS = 15 * 60_000L

    suspend fun attemptUnlock(
        input: String,
        isManagedOnlineMode: Boolean,
        fetcher: OnlinePasswordFetcher,
        localDynamicHash: HashedSecret?,
        godHash: HashedSecret,
        nowWallMillis: Long,
        windowDurationMillis: Long = DEFAULT_WINDOW_MILLIS
    ): MaintenanceAuthResult {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            return MaintenanceAuthResult.Denied("Enter a password.", allowGodPasswordHint = false)
        }

        if (isManagedOnlineMode) {
            return when (val fetched = fetcher.fetchDynamicPasswordHash()) {
                is FetchResult.Found -> {
                    // Server is reachable: check STRICTLY against the live dynamic hash.
                    // Stale cached passwords and offline God Password are NOT accepted online.
                    if (PasswordHasher.verify(trimmed, fetched.hash)) {
                        MaintenanceAuthResult.Unlocked(
                            window = MaintenanceWindow(true, nowWallMillis + windowDurationMillis, usedGodPassword = false),
                            eventType = EventType.DISABLE_PASSWORD_USED
                        )
                    } else {
                        MaintenanceAuthResult.Denied(
                            message = "Incorrect disabling password. Ask your admin for today's current password.",
                            allowGodPasswordHint = false
                        )
                    }
                }
                is FetchResult.NotConfigured, is FetchResult.Unreachable -> {
                    // Offline or no dynamic password set yet: allow offline God Password fallback.
                    if (PasswordHasher.verify(trimmed, godHash)) {
                        MaintenanceAuthResult.Unlocked(
                            window = MaintenanceWindow(true, nowWallMillis + windowDurationMillis, usedGodPassword = true),
                            eventType = EventType.GOD_PASSWORD_USED
                        )
                    } else {
                        MaintenanceAuthResult.Denied(
                            message = "Couldn't verify online. Use the offline emergency God Password if authorized.",
                            allowGodPasswordHint = true
                        )
                    }
                }
            }
        }

        // Local-only mode (e.g., S25 Ultra Standard/Admin)
        if (localDynamicHash != null && PasswordHasher.verify(trimmed, localDynamicHash)) {
            return MaintenanceAuthResult.Unlocked(
                window = MaintenanceWindow(true, nowWallMillis + windowDurationMillis, usedGodPassword = false),
                eventType = EventType.DISABLE_PASSWORD_USED
            )
        }
        if (PasswordHasher.verify(trimmed, godHash)) {
            return MaintenanceAuthResult.Unlocked(
                window = MaintenanceWindow(true, nowWallMillis + windowDurationMillis, usedGodPassword = true),
                eventType = EventType.GOD_PASSWORD_USED
            )
        }
        return MaintenanceAuthResult.Denied("Incorrect password.", allowGodPasswordHint = true)
    }
}
