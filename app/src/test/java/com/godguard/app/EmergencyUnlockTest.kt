package com.godguard.app

import com.godguard.app.engine.EmergencyUnlockState
import com.godguard.app.engine.EmergencyUnlockStateMachine
import com.godguard.app.engine.TypingChallenge
import com.godguard.app.security.PasswordHasher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmergencyUnlockTest {

    @Test
    fun phrasePoolHasAtLeastTwelveLongPhrases() {
        assertTrue(TypingChallenge.phrases.size >= 12)
        for (phrase in TypingChallenge.phrases) {
            assertTrue("Phrase too short (${phrase.length}): $phrase", phrase.length >= 300)
        }
    }

    @Test
    fun singleTypoRejectsStage1AndExactMatchAdvancesToStage2() {
        val pinHash = PasswordHasher.hash("4829")
        val machine = EmergencyUnlockStateMachine(
            enabled = true,
            friendPinHash = pinHash,
            seed = 0
        )
        val start = machine.state
        assertTrue(start is EmergencyUnlockState.Stage1Phrase)
        val phrase = (start as EmergencyUnlockState.Stage1Phrase).phrase

        assertFalse(machine.submitPhrase(phrase.dropLast(1) + "X"))
        assertTrue(machine.state is EmergencyUnlockState.Stage1Phrase)

        assertFalse(machine.submitPin("4829")) // cannot bypass Stage 1
        assertTrue(machine.state is EmergencyUnlockState.Stage1Phrase)

        assertTrue(machine.submitPhrase(phrase))
        assertEquals(EmergencyUnlockState.Stage2FriendPin, machine.state)

        assertFalse(machine.submitPin("0000"))
        assertEquals(EmergencyUnlockState.Stage2FriendPin, machine.state)

        assertTrue(machine.submitPin("4829"))
        assertEquals(EmergencyUnlockState.Unlocked, machine.state)
    }

    @Test
    fun disabledWhenFriendAccountabilityIsOff() {
        val machine = EmergencyUnlockStateMachine(enabled = false, friendPinHash = null, seed = 1)
        assertEquals(EmergencyUnlockState.Disabled, machine.state)
        assertFalse(machine.submitPhrase("anything"))
        assertFalse(machine.submitPin("1234"))
    }
}
