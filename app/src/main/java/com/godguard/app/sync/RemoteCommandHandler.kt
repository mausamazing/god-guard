package com.godguard.app.sync

import com.godguard.app.model.DailyLimitRule
import com.godguard.app.model.LockdownState
import com.godguard.app.security.HashedSecret
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class PackagesPayload(val packages: List<String> = emptyList())

@Serializable
private data class LimitsPayload(val rules: List<RawLimitDto> = emptyList())

@Serializable
private data class RawLimitDto(
    val packageName: String,
    val appLabel: String = "",
    val limitMinutes: Int
)

@Serializable
private data class LockdownPayload(val startedAtMillis: Long = 0L, val endsAtMillis: Long = 0L)

@Serializable
private data class PasswordHashPayload(
    val hashHex: String = "",
    val saltHex: String = "",
    val version: Int = 1
)

@Serializable
private data class FriendPinPayload(
    val enabled: Boolean = false,
    val hashHex: String = "",
    val saltHex: String = ""
)

object RemoteCommandHandler {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun apply(command: RemoteCommand, target: CommandTarget): Result<Unit> = runCatching {
        when (command.type) {
            "SET_ALLOWLIST" -> {
                val payload = json.decodeFromString(PackagesPayload.serializer(), command.payloadJson)
                target.replaceAllowlist(payload.packages.toSet())
            }
            "SET_DAILY_LIMITS" -> {
                val payload = json.decodeFromString(LimitsPayload.serializer(), command.payloadJson)
                target.replaceDailyLimits(
                    payload.rules.map {
                        DailyLimitRule(
                            packageName = it.packageName,
                            appLabel = it.appLabel.ifBlank { it.packageName },
                            limitMinutes = it.limitMinutes.coerceIn(1, 720),
                            pendingLimitMinutes = null,
                            pendingRemove = false,
                            updatedBy = "admin"
                        )
                    }
                )
            }
            "START_LOCKDOWN" -> {
                val payload = json.decodeFromString(LockdownPayload.serializer(), command.payloadJson)
                if (payload.endsAtMillis <= payload.startedAtMillis) {
                    throw IllegalArgumentException("Invalid lockdown duration.")
                }
                target.setLockdownState(
                    LockdownState(
                        active = true,
                        startedAtMillis = payload.startedAtMillis,
                        endsAtMillis = payload.endsAtMillis,
                        startedBy = "admin"
                    )
                )
            }
            "END_LOCKDOWN" -> {
                target.setLockdownState(LockdownState(false, 0L, 0L, startedBy = "admin"))
            }
            "ROTATE_DISABLE_PASSWORD" -> {
                val payload = json.decodeFromString(PasswordHashPayload.serializer(), command.payloadJson)
                require(payload.hashHex.isNotBlank() && payload.saltHex.isNotBlank()) { "Blank disabling password hash." }
                target.setDisablePasswordHash(HashedSecret(payload.hashHex, payload.saltHex), payload.version)
            }
            "SET_GOD_PASSWORD" -> {
                val payload = json.decodeFromString(PasswordHashPayload.serializer(), command.payloadJson)
                require(payload.hashHex.isNotBlank() && payload.saltHex.isNotBlank()) { "Blank God Password hash." }
                target.setGodPasswordHash(HashedSecret(payload.hashHex, payload.saltHex))
            }
            "SET_FRIEND_PIN" -> {
                val payload = json.decodeFromString(FriendPinPayload.serializer(), command.payloadJson)
                val hash = if (payload.hashHex.isNotBlank() && payload.saltHex.isNotBlank()) {
                    HashedSecret(payload.hashHex, payload.saltHex)
                } else null
                target.setFriendPin(payload.enabled, hash)
            }
            "REFRESH_APPS" -> {
                target.requestAppSummaryRefresh()
            }
            else -> throw IllegalArgumentException("Unknown command type: ${command.type}")
        }
    }
}
