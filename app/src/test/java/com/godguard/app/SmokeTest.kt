package com.godguard.app

import org.junit.Assert.assertEquals
import org.junit.Test

class SmokeTest {
    @Test
    fun appPackageIdIsCorrect() {
        assertEquals("com.godguard.app", BuildConfig.APPLICATION_ID)
    }
}
