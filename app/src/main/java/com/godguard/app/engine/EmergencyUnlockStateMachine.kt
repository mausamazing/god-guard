package com.godguard.app.engine

import com.godguard.app.security.HashedSecret
import com.godguard.app.security.PasswordHasher

sealed interface EmergencyUnlockState {
    data object Disabled : EmergencyUnlockState
    data class Stage1Phrase(val phrase: String) : EmergencyUnlockState
    data object Stage2FriendPin : EmergencyUnlockState
    data object Unlocked : EmergencyUnlockState
}

class EmergencyUnlockStateMachine(
    private val enabled: Boolean,
    private val friendPinHash: HashedSecret?,
    seed: Int = (System.currentTimeMillis() % 10_000).toInt()
) {
    var state: EmergencyUnlockState = if (enabled && friendPinHash != null) {
        EmergencyUnlockState.Stage1Phrase(TypingChallenge.pickPhrase(seed))
    } else {
        EmergencyUnlockState.Disabled
    }
        private set

    fun submitPhrase(typed: String): Boolean {
        val current = state as? EmergencyUnlockState.Stage1Phrase ?: return false
        return if (TypingChallenge.matchesExact(current.phrase, typed)) {
            state = EmergencyUnlockState.Stage2FriendPin
            true
        } else {
            false
        }
    }

    fun submitPin(pin: String): Boolean {
        if (state !is EmergencyUnlockState.Stage2FriendPin) return false
        val expected = friendPinHash ?: return false
        return if (PasswordHasher.verify(pin.trim(), expected)) {
            state = EmergencyUnlockState.Unlocked
            true
        } else {
            false
        }
    }
}
