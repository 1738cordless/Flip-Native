package com.flipnative.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.flipnative.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkName: String,
    val apkSizeBytes: Long,
    val isNewer: Boolean
)

data class DownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val fraction: Float
)

object UpdateManager {
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/1738cordless/Flip-Native/releases/latest"

    suspend fun checkForUpdate(): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "FlipNative/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code == 404) {
                // No GitHub Release published yet — report up to date cleanly
                return@runCatching ReleaseInfo(
                    tagName = "v${BuildConfig.VERSION_NAME}-alpha",
                    versionName = BuildConfig.VERSION_NAME,
                    releaseNotes = "You are running the latest Flip Native build.",
                    apkDownloadUrl = "",
                    apkName = "flip-native.${BuildConfig.VERSION_NAME}.apk",
                    apkSizeBytes = 0L,
                    isNewer = false
                )
            }
            if (code !in 200..299) {
                error("GitHub API returned HTTP $code")
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val json = JSONObject(body)
            val tagName = json.optString("tag_name", "v${BuildConfig.VERSION_NAME}")
            val cleanVer = normalizeVersion(tagName)
            val notes = json.optString("body", "").ifBlank { "Performance, stability, and UI improvements." }
            val assets = json.optJSONArray("assets")

            var apkUrl = ""
            var apkName = "flip-native.$cleanVer.apk"
            var apkSize = 0L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val name = a.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = a.optString("browser_download_url", "")
                        apkName = name
                        apkSize = a.optLong("size", 0L)
                        break
                    }
                }
            }

            val newer = isRemoteVersionNewer(BuildConfig.VERSION_NAME, cleanVer) && apkUrl.isNotBlank()
            LogManager.i("Updater", "Checked updates: current=${BuildConfig.VERSION_NAME}, latest=$cleanVer (newer=$newer)")
            ReleaseInfo(
                tagName = tagName,
                versionName = cleanVer,
                releaseNotes = notes,
                apkDownloadUrl = apkUrl,
                apkName = apkName,
                apkSizeBytes = apkSize,
                isNewer = newer
            )
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: ReleaseInfo,
        onProgress: (DownloadProgress) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            // Clean old cached APKs
            updatesDir.listFiles()?.forEach { it.delete() }
            val outFile = File(updatesDir, release.apkName)

            val conn = (URL(release.apkDownloadUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "FlipNative/${BuildConfig.VERSION_NAME}")
            }
            if (conn.responseCode !in 200..299) {
                error("Download failed (HTTP ${conn.responseCode})")
            }

            val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.apkSizeBytes
            var downloaded = 0L
            conn.inputStream.use { input ->
                outFile.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        downloaded += n
                        val frac = if (total > 0) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                        onProgress(DownloadProgress(downloaded, total, frac))
                    }
                }
            }
            conn.disconnect()

            if (!outFile.exists() || outFile.length() < 100_000L) {
                error("Downloaded APK appears incomplete")
            }
            LogManager.i("Updater", "Downloaded ${outFile.name} (${outFile.length()} bytes)")
            outFile
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else true
    }

    fun openUnknownAppsSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun launchInstaller(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun normalizeVersion(raw: String): String {
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore("-")
            .trim()
    }

    private fun isRemoteVersionNewer(localVer: String, remoteVer: String): Boolean {
        val lParts = normalizeVersion(localVer).split(".").map { it.toIntOrNull() ?: 0 }
        val rParts = normalizeVersion(remoteVer).split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(lParts.size, rParts.size)
        for (i in 0 until maxLen) {
            val l = lParts.getOrElse(i) { 0 }
            val r = rParts.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }
}
