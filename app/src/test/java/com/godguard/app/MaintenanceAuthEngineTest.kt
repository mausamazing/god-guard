package com.godguard.app

import com.godguard.app.engine.FetchResult
import com.godguard.app.engine.MaintenanceAuthEngine
import com.godguard.app.engine.MaintenanceAuthResult
import com.godguard.app.engine.OnlinePasswordFetcher
import com.godguard.app.model.EventType
import com.godguard.app.security.DEFAULT_GOD_PASSWORD_HASH
import com.godguard.app.security.PasswordHasher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MaintenanceAuthEngineTest {

    private class FakeFetcher(private val result: FetchResult) : OnlinePasswordFetcher {
        override suspend fun fetchDynamicPasswordHash(): FetchResult = result
    }

    @Test
    fun onlineDynamicPasswordMatchOpens15MinMaintenanceWindow() = runTest {
        val liveHash = PasswordHasher.hash("today-code-99")
        val result = MaintenanceAuthEngine.attemptUnlock(
            input = "today-code-99",
            isManagedOnlineMode = true,
            fetcher = FakeFetcher(FetchResult.Found(liveHash, version = 3)),
            localDynamicHash = PasswordHasher.hash("stale-old-code"),
            godHash = DEFAULT_GOD_PASSWORD_HASH,
            nowWallMillis = 1_000_000L
        )
        assertTrue(result is MaintenanceAuthResult.Unlocked)
        val unlocked = result as MaintenanceAuthResult.Unlocked
        assertEquals(EventType.DISABLE_PASSWORD_USED, unlocked.eventType)
        assertFalse(unlocked.window.usedGodPassword)
        assertEquals(1_000_000L + 15 * 60_000L, unlocked.window.expiresAtMillis)
    }

    @Test
    fun onlineRejectsStalePasswordAndRefusesGodPasswordWhenServerReachable() = runTest {
        val liveHash = PasswordHasher.hash("today-code-99")
        val staleResult = MaintenanceAuthEngine.attemptUnlock(
            input = "stale-old-code",
            isManagedOnlineMode = true,
            fetcher = FakeFetcher(FetchResult.Found(liveHash, version = 3)),
            localDynamicHash = PasswordHasher.hash("stale-old-code"),
            godHash = DEFAULT_GOD_PASSWORD_HASH,
            nowWallMillis = 1_000_000L
        )
        assertTrue(staleResult is MaintenanceAuthResult.Denied)

        val godWhileOnline = MaintenanceAuthEngine.attemptUnlock(
            input = "12345678",
            isManagedOnlineMode = true,
            fetcher = FakeFetcher(FetchResult.Found(liveHash, version = 3)),
            localDynamicHash = null,
            godHash = DEFAULT_GOD_PASSWORD_HASH,
            nowWallMillis = 1_000_000L
        )
        assertTrue(godWhileOnline is MaintenanceAuthResult.Denied)
        assertFalse((godWhileOnline as MaintenanceAuthResult.Denied).allowGodPasswordHint)
    }

    @Test
    fun offlineUnreachableAcceptsGodPasswordAndLogsHighPriorityEvent() = runTest {
        val ok = MaintenanceAuthEngine.attemptUnlock(
            input = "12345678",
            isManagedOnlineMode = true,
            fetcher = FakeFetcher(FetchResult.Unreachable("no network")),
            localDynamicHash = null,
            godHash = DEFAULT_GOD_PASSWORD_HASH,
            nowWallMillis = 500_000L
        )
        assertTrue(ok is MaintenanceAuthResult.Unlocked)
        val unlocked = ok as MaintenanceAuthResult.Unlocked
        assertEquals(EventType.GOD_PASSWORD_USED, unlocked.eventType)
        assertTrue(unlocked.window.usedGodPassword)

        val bad = MaintenanceAuthEngine.attemptUnlock(
            input = "wrong",
            isManagedOnlineMode = true,
            fetcher = FakeFetcher(FetchResult.Unreachable("no network")),
            localDynamicHash = null,
            godHash = DEFAULT_GOD_PASSWORD_HASH,
            nowWallMillis = 500_000L
        )
        assertTrue(bad is MaintenanceAuthResult.Denied)
        assertTrue((bad as MaintenanceAuthResult.Denied).allowGodPasswordHint)
    }
}
