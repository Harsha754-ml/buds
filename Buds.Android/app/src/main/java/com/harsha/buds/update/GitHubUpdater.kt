package com.harsha.buds.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.harsha.buds.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkSizeBytes: Long
)

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val currentVersion: String, val checkedTag: String) : UpdateUiState
    data class UpdateAvailable(val release: ReleaseInfo) : UpdateUiState
    data class Downloading(val release: ReleaseInfo, val progress: Float?, val bytesDownloaded: Long) : UpdateUiState
    data class ReadyToInstall(val release: ReleaseInfo, val apkFile: File) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

/**
 * Opt-in GitHub Releases update checker and APK downloader.
 * Only makes network requests when explicitly triggered by the user.
 */
object GitHubUpdater {
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/Harsha754-ml/buds/releases/latest"
    private const val ALLOWED_MAX_APK_BYTES = 100L * 1024L * 1024L // 100 MB safety cap

    suspend fun checkForUpdate(currentVersion: String = BuildConfig.VERSION_NAME): UpdateUiState =
        withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "Buds-Android/$currentVersion")
                }

                val code = conn.responseCode
                if (code == 404) return@withContext UpdateUiState.Error("No published releases found on GitHub yet.")
                if (code == 403) return@withContext UpdateUiState.Error("GitHub rate limit reached. Try again later.")
                if (code !in 200..299) return@withContext UpdateUiState.Error("Update check failed (HTTP $code).")

                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val release = parseReleaseJson(body)
                    ?: return@withContext UpdateUiState.Error("Could not parse latest release metadata.")

                if (compareVersions(release.versionName, currentVersion) > 0) {
                    UpdateUiState.UpdateAvailable(release)
                } else {
                    UpdateUiState.UpToDate(currentVersion, release.tagName)
                }
            } catch (t: Throwable) {
                UpdateUiState.Error(t.message?.takeIf { it.isNotBlank() } ?: "Offline or unable to reach GitHub.")
            } finally {
                conn?.disconnect()
            }
        }

    suspend fun downloadApk(
        context: Context,
        release: ReleaseInfo,
        onProgress: (Float?, Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val rawUrl = release.apkDownloadUrl
            ?: return@withContext Result.failure(IllegalStateException("This release has no Android APK asset."))

        if (!isAllowedDownloadUrl(rawUrl)) {
            return@withContext Result.failure(SecurityException("Blocked unexpected download host."))
        }

        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "buds-update.apk")
        if (target.exists()) target.delete()

        var conn: HttpURLConnection? = null
        try {
            var currentUrl = rawUrl
            var redirects = 0
            while (true) {
                ensureActive()
                conn?.disconnect()
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "Buds-Android/${BuildConfig.VERSION_NAME}")
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                        ?: return@withContext Result.failure(IllegalStateException("Redirect missing Location header."))
                    if (++redirects > 5 || !isAllowedDownloadUrl(location)) {
                        return@withContext Result.failure(SecurityException("Unsafe redirect while downloading APK."))
                    }
                    currentUrl = location
                    continue
                }
                if (code !in 200..299) {
                    return@withContext Result.failure(IllegalStateException("Download failed (HTTP $code)."))
                }
                break
            }

            val total = conn!!.contentLengthLong.takeIf { it > 0 } ?: release.apkSizeBytes
            if (total > ALLOWED_MAX_APK_BYTES) {
                return@withContext Result.failure(IllegalStateException("APK size exceeds safety limit."))
            }

            var downloaded = 0L
            conn.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (downloaded > ALLOWED_MAX_APK_BYTES) {
                            target.delete()
                            return@withContext Result.failure(IllegalStateException("APK download exceeded safety limit."))
                        }
                        val progress = if (total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else null
                        onProgress(progress, downloaded)
                    }
                }
            }

            if (downloaded < 10_000L) {
                target.delete()
                return@withContext Result.failure(IllegalStateException("Downloaded APK appears incomplete."))
            }

            Result.success(target)
        } catch (t: Throwable) {
            target.delete()
            Result.failure(t)
        } finally {
            conn?.disconnect()
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            runCatching {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
            return "Enable \"Install unknown apps\" for Buds, then tap Install again."
        }

        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            null
        }.getOrElse { t ->
            "Could not open installer: ${t.message ?: t.javaClass.simpleName}"
        }
    }

    fun parseReleaseJson(raw: String): ReleaseInfo? = runCatching {
        val obj = JSONObject(raw)
        val tag = obj.optString("tag_name").trim()
        if (tag.isEmpty()) return null
        val version = tag.removePrefix("v").removePrefix("V")
        val title = obj.optString("name").ifBlank { tag }
        val notes = obj.optString("body").trim()
        val htmlUrl = obj.optString("html_url").ifBlank { "https://github.com/Harsha754-ml/buds/releases" }

        var apkUrl: String? = null
        var apkSize = 0L
        val assets = obj.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                    apkSize = asset.optLong("size", 0L)
                    if (name.contains("universal", ignoreCase = true)) break
                }
            }
        }

        ReleaseInfo(tag, version, title, notes, htmlUrl, apkUrl, apkSize)
    }.getOrNull()

    fun isAllowedDownloadUrl(rawUrl: String): Boolean {
        val lower = rawUrl.lowercase()
        return lower.startsWith("https://github.com/") ||
            lower.startsWith("https://objects.githubusercontent.com/") ||
            lower.startsWith("https://release-assets.githubusercontent.com/")
    }

    /** Compares semantic versions like "1.2.0" vs "v1.0.0-beta" safely. */
    fun compareVersions(candidate: String, current: String): Int {
        val a = parseVersionParts(candidate)
        val b = parseVersionParts(current)
        val maxLen = maxOf(a.size, b.size)
        for (i in 0 until maxLen) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }

    private fun parseVersionParts(version: String): List<Int> {
        val clean = version.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
        return clean.split('.').map { it.toIntOrNull() ?: 0 }
    }
}
