package com.godguard.app

import com.godguard.app.updater.AppReleaseInfo
import com.godguard.app.updater.UpdatePolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class AppUpdaterTest {

    private val validHash = "a".repeat(64)

    @Test
    fun detectsNewerValidHttpsReleaseWithSha256() {
        val newer = AppReleaseInfo(
            versionCode = 2,
            versionName = "1.1.0",
            apkUrl = "https://github.com/user/god-guard/releases/download/v1.1.0/GodGuard.apk",
            sha256 = validHash,
            changelog = "Bug fixes"
        )
        assertTrue(UpdatePolicy.isUpdateAvailable(currentVersionCode = 1, release = newer))
        assertFalse(UpdatePolicy.isUpdateAvailable(currentVersionCode = 2, release = newer))
        assertFalse(UpdatePolicy.isUpdateAvailable(currentVersionCode = 3, release = newer))
    }

    @Test
    fun rejectsInsecureHttpOrMissingChecksum() {
        val httpRelease = AppReleaseInfo(2, "1.1.0", "http://example.com/a.apk", validHash, "")
        val badHash = AppReleaseInfo(2, "1.1.0", "https://example.com/a.apk", "short", "")
        assertFalse(UpdatePolicy.isUpdateAvailable(1, httpRelease))
        assertFalse(UpdatePolicy.isUpdateAvailable(1, badHash))
        assertFalse(UpdatePolicy.isUpdateAvailable(1, null))
    }

    @Test
    fun verifiesFileSha256Accurately() {
        val tmp = File.createTempFile("gg_update_test", ".apk")
        try {
            val content = "god-guard-apk-bytes".toByteArray()
            tmp.writeBytes(content)
            val expected = MessageDigest.getInstance("SHA-256")
                .digest(content)
                .joinToString("") { "%02x".format(it) }
            assertTrue(UpdatePolicy.verifyFileSha256(tmp, expected))
            assertTrue(UpdatePolicy.verifyFileSha256(tmp, expected.uppercase()))
            assertFalse(UpdatePolicy.verifyFileSha256(tmp, "0".repeat(64)))
        } finally {
            tmp.delete()
        }
    }
}
