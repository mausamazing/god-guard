package com.godguard.app.engine

import kotlin.math.abs

data class ClockEvaluation(
    val shouldResetDaily: Boolean,
    val clockTampered: Boolean
)

object ClockGuard {
    private const val MAX_ALLOWED_DRIFT_MILLIS = 15 * 60_000L // 15 minutes tolerance
    private const val MAX_TRUSTED_REBOOT_JUMP_MILLIS = 3L * 24 * 60 * 60_000L // 3 days

    fun evaluate(
        lastWallMillis: Long,
        lastElapsedMillis: Long,
        lastResetDateKey: String,
        nowWallMillis: Long,
        nowElapsedMillis: Long,
        currentDateKey: String
    ): ClockEvaluation {
        if (lastWallMillis <= 0L || lastResetDateKey.isBlank()) {
            return ClockEvaluation(shouldResetDaily = false, clockTampered = false)
        }

        val wallDelta = nowWallMillis - lastWallMillis
        val rebooted = nowElapsedMillis < lastElapsedMillis

        // Backward wall-clock jump indicates manual tampering (even if same date key)
        if (wallDelta < -MAX_ALLOWED_DRIFT_MILLIS) {
            return ClockEvaluation(shouldResetDaily = false, clockTampered = true)
        }

        // Without reboot, wall-clock delta must roughly track monotonic elapsedRealtime()
        if (!rebooted && lastElapsedMillis > 0L) {
            val elapsedDelta = nowElapsedMillis - lastElapsedMillis
            val drift = abs(wallDelta - elapsedDelta)
            if (drift > MAX_ALLOWED_DRIFT_MILLIS) {
                return ClockEvaluation(shouldResetDaily = false, clockTampered = true)
            }
        } else if (rebooted && wallDelta > MAX_TRUSTED_REBOOT_JUMP_MILLIS) {
            // Guard against jump-forward + reboot spoofing daily rollover
            return ClockEvaluation(shouldResetDaily = false, clockTampered = true)
        }

        val isNewDay = currentDateKey > lastResetDateKey
        return ClockEvaluation(shouldResetDaily = isNewDay, clockTampered = false)
    }
}
