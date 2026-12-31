package com.godguard.app.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.godguard.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class AppReleaseInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val changelog: String
)

object UpdatePolicy {
    const val REPO_OWNER = "mausamazing"
    const val REPO_NAME = "god-guard"
    const val GITHUB_LATEST_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val ALLOWED_NO_DIGEST_PREFIX = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/download/"

    private val HEX_64 = Regex("^[0-9a-fA-F]{64}$")
    private val SEMVER = Regex("^v?(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?$")
    private val json = Json { ignoreUnknownKeys = true }

    fun parseVersionParts(version: String): Triple<Int, Int, Int>? {
        val m = SEMVER.matchEntire(version.trim()) ?: return null
        val major = m.groupValues[1].toIntOrNull() ?: return null
        val minor = m.groupValues[2].ifEmpty { "0" }.toIntOrNull() ?: return null
        val patch = m.groupValues[3].ifEmpty { "0" }.toIntOrNull() ?: return null
        return Triple(major, minor, patch)
    }

    fun isNewerVersion(currentVersionName: String, candidateVersionName: String): Boolean {
        val cur = parseVersionParts(currentVersionName) ?: return false
        val cand = parseVersionParts(candidateVersionName) ?: return false
        if (cand.first != cur.first) return cand.first > cur.first
        if (cand.second != cur.second) return cand.second > cur.second
        return cand.third > cur.third
    }

    fun isUpdateAvailable(currentVersionName: String, release: AppReleaseInfo?): Boolean {
        if (release == null) return false
        if (!isNewerVersion(currentVersionName, release.versionName)) return false
        val url = release.apkUrl.trim()
        if (!url.startsWith("https://", ignoreCase = true)) return false
        val hash = release.sha256.trim()
        if (hash.isNotEmpty()) {
            return HEX_64.matches(hash)
        }
        // Only allow missing digest for the official GitHub repo's HTTPS release asset URL
        return url.startsWith(ALLOWED_NO_DIGEST_PREFIX, ignoreCase = true)
    }

    fun parseGitHubRelease(rawJson: String): AppReleaseInfo? {
        return runCatching {
            val root = json.parseToJsonElement(rawJson).jsonObject
            val tag = root["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val cleanVersion = tag.removePrefix("v").removePrefix("V")
            if (parseVersionParts(cleanVersion) == null) return null

            val assets = root["assets"]?.jsonArray ?: return null
            val apkAsset = assets
                .map { it.jsonObject }
                .firstOrNull { obj ->
                    val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    name.endsWith(".apk", ignoreCase = true)
                } ?: return null

            val url = apkAsset["browser_download_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (!url.startsWith("https://", ignoreCase = true)) return null

            val rawDigest = apkAsset["digest"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val sha256 = rawDigest.removePrefix("sha256:").removePrefix("SHA256:").trim()
            val body = root["body"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

            AppReleaseInfo(
                versionCode = 0, // version comparison uses semantic versionName from GitHub tag
                versionName = cleanVersion,
                apkUrl = url,
                sha256 = sha256,
                changelog = body
            )
        }.getOrNull()
    }

    fun verifyFileSha256(file: File, expectedHex: String): Boolean {
        if (!file.exists() || !HEX_64.matches(expectedHex.trim())) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        val actualHex = digest.digest().joinToString("") { "%02x".format(it) }
        return MessageDigest.isEqual(
            actualHex.toByteArray(Charsets.UTF_8),
            expectedHex.trim().lowercase().toByteArray(Charsets.UTF_8)
        )
    }
}

object AppUpdater {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun fetchLatestRelease(@Suppress("UNUSED_PARAMETER") context: Context): Result<AppReleaseInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(UpdatePolicy.GITHUB_LATEST_URL)
                .addHeader("Accept", "application/vnd.github+json")
                .addHeader("User-Agent", "GodGuard-Updater/${BuildConfig.VERSION_NAME}")
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (response.code == 404) {
                    // No releases published yet on GitHub
                    return@runCatching null
                }
                if (!response.isSuccessful) {
                    throw IllegalStateException("GitHub API returned ${response.code}")
                }
                val body = response.body?.string().orEmpty()
                val release = UpdatePolicy.parseGitHubRelease(body) ?: return@runCatching null
                if (UpdatePolicy.isUpdateAvailable(BuildConfig.VERSION_NAME, release)) release else null
            }
        }
    }

    suspend fun downloadAndVerify(
        context: Context,
        release: AppReleaseInfo,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(UpdatePolicy.isUpdateAvailable(BuildConfig.VERSION_NAME, release)) {
                "Invalid release metadata."
            }
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { runCatching { it.delete() } }
            val safeFileVer = release.versionName.replace(Regex("[^0-9.]"), "_")
            val target = File(updatesDir, "godguard-$safeFileVer.apk")

            val request = Request.Builder()
                .url(release.apkUrl.trim())
                .addHeader("User-Agent", "GodGuard-Updater/${BuildConfig.VERSION_NAME}")
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Download failed (${response.code}).")
                }
                val body = response.body ?: throw IllegalStateException("Empty download response.")
                val totalBytes = body.contentLength()
                var downloaded = 0L
                body.byteStream().buffered().use { input ->
                    target.outputStream().buffered().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }

            if (release.sha256.isNotBlank() && !UpdatePolicy.verifyFileSha256(target, release.sha256)) {
                target.delete()
                throw SecurityException("Downloaded APK checksum mismatch. Update aborted for safety.")
            }
            onProgress(1f)
            target
        }
    }

    fun launchInstaller(context: Context, apkFile: File): Result<Unit> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(permIntent)
            throw IllegalStateException("Allow 'Install unknown apps' for God Guard, then tap Update Now again.")
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
    }
}
