package com.godguard.app

import com.godguard.app.sync.CommandTarget
import com.godguard.app.sync.RemoteCommand
import com.godguard.app.sync.RemoteCommandHandler
import com.godguard.app.model.DailyLimitRule
import com.godguard.app.model.LockdownState
import com.godguard.app.security.HashedSecret
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteCommandHandlerTest {

    private class FakeTarget : CommandTarget {
        var allowlist: Set<String> = emptySet()
        var limits: List<DailyLimitRule> = emptyList()
        var lockdown: LockdownState = LockdownState(false, 0L, 0L)
        var disableHash: HashedSecret? = null
        var disableVersion: Int = 0
        var godHash: HashedSecret? = null
        var friendPinHash: HashedSecret? = null
        var friendEnabled: Boolean = false
        var refreshRequested: Boolean = false

        override suspend fun replaceAllowlist(packages: Set<String>) { allowlist = packages }
        override suspend fun replaceDailyLimits(rules: List<DailyLimitRule>) { limits = rules }
        override suspend fun setLockdownState(state: LockdownState) { lockdown = state }
        override suspend fun setDisablePasswordHash(hash: HashedSecret, version: Int) {
            disableHash = hash; disableVersion = version
        }
        override suspend fun setGodPasswordHash(hash: HashedSecret) { godHash = hash }
        override suspend fun setFriendPin(enabled: Boolean, hash: HashedSecret?) {
            friendEnabled = enabled; friendPinHash = hash
        }
        override suspend fun requestAppSummaryRefresh() { refreshRequested = true }
    }

    @Test
    fun appliesStartAndEndLockdownCommands() = kotlinx.coroutines.test.runTest {
        val target = FakeTarget()
        val start = RemoteCommand(
            id = "c1",
            type = "START_LOCKDOWN",
            payloadJson = """{"startedAtMillis":1000,"endsAtMillis":61000}""",
            createdAtMillis = 1000L
        )
        assertTrue(RemoteCommandHandler.apply(start, target).isSuccess)
        assertTrue(target.lockdown.active)
        assertEquals("admin", target.lockdown.startedBy)
        assertEquals(61000L, target.lockdown.endsAtMillis)

        val end = RemoteCommand("c2", "END_LOCKDOWN", "{}", 2000L)
        assertTrue(RemoteCommandHandler.apply(end, target).isSuccess)
        assertFalse(target.lockdown.active)
    }

    @Test
    fun appliesAllowlistAndRotateDisablePasswordAndRejectsUnknown() = kotlinx.coroutines.test.runTest {
        val target = FakeTarget()
        val allow = RemoteCommand("c3", "SET_ALLOWLIST", """{"packages":["com.touchify.tablet","kr.co.rinasoft.yktime"]}""", 100L)
        assertTrue(RemoteCommandHandler.apply(allow, target).isSuccess)
        assertEquals(setOf("com.touchify.tablet", "kr.co.rinasoft.yktime"), target.allowlist)

        val rotate = RemoteCommand("c4", "ROTATE_DISABLE_PASSWORD", """{"hashHex":"abc","saltHex":"def","version":2}""", 200L)
        assertTrue(RemoteCommandHandler.apply(rotate, target).isSuccess)
        assertEquals(HashedSecret("abc", "def"), target.disableHash)
        assertEquals(2, target.disableVersion)

        val unknown = RemoteCommand("c5", "UNKNOWN_OP", "{}", 300L)
        assertTrue(RemoteCommandHandler.apply(unknown, target).isFailure)
    }

    @Test
    fun rejectsBlankPasswordHashCommands() = kotlinx.coroutines.test.runTest {
        val target = FakeTarget()
        val blankDisable = RemoteCommand("c6", "ROTATE_DISABLE_PASSWORD", """{"hashHex":"","saltHex":"","version":3}""", 300L)
        val blankGod = RemoteCommand("c7", "SET_GOD_PASSWORD", """{"hashHex":" ","saltHex":"def"}""", 400L)
        assertTrue(RemoteCommandHandler.apply(blankDisable, target).isFailure)
        assertTrue(RemoteCommandHandler.apply(blankGod, target).isFailure)
    }
}
