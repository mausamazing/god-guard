package com.godguard.app

import com.godguard.app.engine.ClockGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockGuardTest {

    @Test
    fun detectsForwardClockSpoofAndRefusesEarlyDailyReset() {
        val twoMinutes = 2 * 60_000L
        val oneDay = 24 * 60 * 60_000L
        val result = ClockGuard.evaluate(
            lastWallMillis = 1_700_000_000_000L,
            lastElapsedMillis = 10_000L,
            lastResetDateKey = "2026-12-29",
            nowWallMillis = 1_700_000_000_000L + oneDay,
            nowElapsedMillis = 10_000L + twoMinutes,
            currentDateKey = "2026-12-30"
        )
        assertTrue(result.clockTampered)
        assertFalse(result.shouldResetDaily)
    }

    @Test
    fun allowsNormalOvernightRolloverWhenWallAndElapsedAlign() {
        val eightHours = 8 * 60 * 60_000L
        val result = ClockGuard.evaluate(
            lastWallMillis = 1_700_000_000_000L,
            lastElapsedMillis = 10_000L,
            lastResetDateKey = "2026-12-29",
            nowWallMillis = 1_700_000_000_000L + eightHours,
            nowElapsedMillis = 10_000L + eightHours,
            currentDateKey = "2026-12-30"
        )
        assertFalse(result.clockTampered)
        assertTrue(result.shouldResetDaily)
    }

    @Test
    fun allowsOvernightRolloverAfterDeviceRebootWhenElapsedResets() {
        val result = ClockGuard.evaluate(
            lastWallMillis = 1_700_000_000_000L,
            lastElapsedMillis = 5_000_000L,
            lastResetDateKey = "2026-12-29",
            nowWallMillis = 1_700_000_000_000L + 6 * 60 * 60_000L,
            nowElapsedMillis = 30_000L, // rebooted
            currentDateKey = "2026-12-30"
        )
        assertFalse(result.clockTampered)
        assertTrue(result.shouldResetDaily)
    }

    @Test
    fun detectsBackwardClockJumpWithoutReset() {
        val result = ClockGuard.evaluate(
            lastWallMillis = 1_700_000_000_000L,
            lastElapsedMillis = 10_000L,
            lastResetDateKey = "2026-12-29",
            nowWallMillis = 1_700_000_000_000L - 30 * 60_000L,
            nowElapsedMillis = 10_000L + 60_000L,
            currentDateKey = "2026-12-29"
        )
        assertTrue(result.clockTampered)
        assertFalse(result.shouldResetDaily)
    }

    @Test
    fun flagsLargeForwardJumpAcrossRebootWithoutResettingImmediately() {
        val result = ClockGuard.evaluate(
            lastWallMillis = 1_700_000_000_000L,
            lastElapsedMillis = 5_000_000L,
            lastResetDateKey = "2026-12-29",
            nowWallMillis = 1_700_000_000_000L + 5L * 24 * 60 * 60_000L,
            nowElapsedMillis = 30_000L,
            currentDateKey = "2027-01-03"
        )
        assertTrue(result.clockTampered)
        assertFalse(result.shouldResetDaily)
    }
}
