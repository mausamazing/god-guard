package com.godguard.app

import com.godguard.app.security.DEFAULT_GOD_PASSWORD_HASH
import com.godguard.app.security.PasswordHasher
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordHasherTest {

    @Test
    fun hashAndVerifyMatchesOriginalSecret() {
        val hashed = PasswordHasher.hash("StudyHard!2026")
        assertTrue(PasswordHasher.verify("StudyHard!2026", hashed))
    }

    @Test
    fun verifyRejectsWrongSecret() {
        val hashed = PasswordHasher.hash("StudyHard!2026")
        assertFalse(PasswordHasher.verify("StudyHard!2025", hashed))
        assertFalse(PasswordHasher.verify("", hashed))
    }

    @Test
    fun hashingSameSecretTwiceUsesDistinctSalts() {
        val first = PasswordHasher.hash("sameSecret")
        val second = PasswordHasher.hash("sameSecret")
        assertNotEquals(first.saltHex, second.saltHex)
        assertNotEquals(first.hashHex, second.hashHex)
        assertTrue(PasswordHasher.verify("sameSecret", first))
        assertTrue(PasswordHasher.verify("sameSecret", second))
    }

    @Test
    fun defaultGodPasswordHashMatches12345678Only() {
        assertTrue(PasswordHasher.verify("12345678", DEFAULT_GOD_PASSWORD_HASH))
        assertFalse(PasswordHasher.verify("12345679", DEFAULT_GOD_PASSWORD_HASH))
        assertFalse(PasswordHasher.verify("00000000", DEFAULT_GOD_PASSWORD_HASH))
    }
}
