package com.godguard.app

import com.godguard.app.updater.AppReleaseInfo
import com.godguard.app.updater.UpdatePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
            apkUrl = "https://github.com/mausamazing/god-guard/releases/download/v1.1.0/GodGuard.apk",
            sha256 = validHash,
            changelog = "Bug fixes"
        )
        assertTrue(UpdatePolicy.isUpdateAvailable(currentVersionName = "1.0.0", release = newer))
        assertFalse(UpdatePolicy.isUpdateAvailable(currentVersionName = "1.1.0", release = newer))
        assertFalse(UpdatePolicy.isUpdateAvailable(currentVersionName = "1.2.0", release = newer))
    }

    @Test
    fun comparesSemanticVersionsCorrectly() {
        assertTrue(UpdatePolicy.isNewerVersion("1.1.0", "1.2.0"))
        assertTrue(UpdatePolicy.isNewerVersion("1.2.0", "1.2.1"))
        assertTrue(UpdatePolicy.isNewerVersion("1.9.9", "2.0.0"))
        assertTrue(UpdatePolicy.isNewerVersion("1.0.0", "v1.2.0"))
        assertFalse(UpdatePolicy.isNewerVersion("1.2.0", "1.2.0"))
        assertFalse(UpdatePolicy.isNewerVersion("1.3.0", "1.2.9"))
        assertFalse(UpdatePolicy.isNewerVersion("1.2.0", "invalid"))
    }

    @Test
    fun parsesGitHubLatestReleaseJsonWithApkAndDigest() {
        val json = """
            {
              "tag_name": "v1.3.0",
              "body": "Faster blocking and UI polish",
              "assets": [
                {
                  "name": "notes.txt",
                  "browser_download_url": "https://github.com/mausamazing/god-guard/releases/download/v1.3.0/notes.txt"
                },
                {
                  "name": "GodGuard-v1.3.0.apk",
                  "digest": "sha256:$validHash",
                  "browser_download_url": "https://github.com/mausamazing/god-guard/releases/download/v1.3.0/GodGuard-v1.3.0.apk"
                }
              ]
            }
        """.trimIndent()

        val parsed = UpdatePolicy.parseGitHubRelease(json)
        assertNotNull(parsed)
        assertEquals("1.3.0", parsed!!.versionName)
        assertEquals("Faster blocking and UI polish", parsed.changelog)
        assertEquals(validHash, parsed.sha256)
        assertEquals("https://github.com/mausamazing/god-guard/releases/download/v1.3.0/GodGuard-v1.3.0.apk", parsed.apkUrl)
    }

    @Test
    fun rejectsInsecureHttpOrCorruptChecksumOrMissingApk() {
        val httpRelease = AppReleaseInfo(2, "1.1.0", "http://example.com/a.apk", validHash, "")
        val badHash = AppReleaseInfo(2, "1.1.0", "https://github.com/mausamazing/god-guard/releases/download/v1.1.0/a.apk", "short", "")
        val nonGithubNoHash = AppReleaseInfo(2, "1.1.0", "https://evil.example.com/a.apk", "", "")
        val githubNoHash = AppReleaseInfo(2, "1.1.0", "https://github.com/mausamazing/god-guard/releases/download/v1.1.0/a.apk", "", "")
        val noApkJson = """{"tag_name":"v1.3.0","assets":[{"name":"readme.md","browser_download_url":"https://github.com/mausamazing/god-guard/releases/download/v1.3.0/readme.md"}]}"""

        assertFalse(UpdatePolicy.isUpdateAvailable("1.0.0", httpRelease))
        assertFalse(UpdatePolicy.isUpdateAvailable("1.0.0", badHash))
        assertFalse(UpdatePolicy.isUpdateAvailable("1.0.0", nonGithubNoHash))
        assertTrue(UpdatePolicy.isUpdateAvailable("1.0.0", githubNoHash))
        assertNull(UpdatePolicy.parseGitHubRelease(noApkJson))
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
