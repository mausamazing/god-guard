package com.godguard.app.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.godguard.app.BuildConfig
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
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
    private val HEX_64 = Regex("^[0-9a-fA-F]{64}$")

    fun isUpdateAvailable(currentVersionCode: Int, release: AppReleaseInfo?): Boolean {
        if (release == null) return false
        if (release.versionCode <= currentVersionCode) return false
        if (!release.apkUrl.trim().startsWith("https://", ignoreCase = true)) return false
        if (!HEX_64.matches(release.sha256.trim())) return false
        return true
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

    suspend fun fetchLatestRelease(context: Context): Result<AppReleaseInfo?> = withContext(Dispatchers.IO) {
        if (!com.godguard.app.sync.FirebaseProvider.hasGoogleServicesResource(context)) {
            return@withContext Result.success(null)
        }
        runCatching {
            val snap = FirebaseFirestore.getInstance()
                .collection("appMeta").document("latest")
                .get(Source.SERVER)
                .await()
            if (!snap.exists()) return@runCatching null
            val release = AppReleaseInfo(
                versionCode = snap.getLong("latestVersionCode")?.toInt() ?: 0,
                versionName = snap.getString("latestVersionName").orEmpty(),
                apkUrl = snap.getString("apkUrl").orEmpty(),
                sha256 = snap.getString("sha256").orEmpty(),
                changelog = snap.getString("changelog").orEmpty()
            )
            if (UpdatePolicy.isUpdateAvailable(BuildConfig.VERSION_CODE, release)) release else null
        }
    }

    suspend fun downloadAndVerify(
        context: Context,
        release: AppReleaseInfo,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(UpdatePolicy.isUpdateAvailable(BuildConfig.VERSION_CODE, release)) {
                "Invalid release metadata."
            }
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            // Remove older cached APKs
            updatesDir.listFiles()?.forEach { runCatching { it.delete() } }
            val target = File(updatesDir, "godguard-${release.versionCode}.apk")

            val request = Request.Builder().url(release.apkUrl.trim()).build()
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

            if (!UpdatePolicy.verifyFileSha256(target, release.sha256)) {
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
