package com.motorolatweaks.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.motorolatweaks.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val versionName: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val isNewer: Boolean
)

sealed class UpdateCheckResult {
    data class Available(val release: ReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

object OtaUpdateManager {

    fun getRepoSlug(): String {
        val owner = BuildConfig.GITHUB_OWNER.trim()
        val repo = BuildConfig.GITHUB_REPO.trim()
        if (owner.isBlank() || owner == "YOUR_GITHUB_USERNAME" || repo.isBlank()) {
            return ""
        }
        return "$owner/$repo"
    }

    suspend fun checkForUpdate(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val slug = getRepoSlug()
        if (slug.isBlank()) {
            return@withContext UpdateCheckResult.Error(
                "GitHub repo not configured. Set GITHUB_OWNER in app/build.gradle.kts."
            )
        }

        val apiUrl = "https://api.github.com/repos/$slug/releases/latest"
        var connection: HttpURLConnection? = null
        try {
            connection = openGetConnection(apiUrl).apply {
                setRequestProperty("Accept", "application/vnd.github+json")
            }

            val code = connection.responseCode
            if (code == 403 || code == 429) {
                connection.disconnect()
                connection = null
                return@withContext checkViaWebFallback(slug)
            }
            if (code == 404) {
                return@withContext UpdateCheckResult.Error(
                    "No releases found for $slug (404)."
                )
            }
            if (code !in 200..299) {
                return@withContext UpdateCheckResult.Error(
                    "GitHub API returned HTTP $code"
                )
            }

            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val rawTag = json.optString("tag_name", "").trim()
            val remoteVersion = rawTag.removePrefix("v").removePrefix("V")
            val notes = json.optString("body", "").trim()

            val assets = json.optJSONArray("assets")
            var apkUrl = ""
            var apkSize = 0L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", "")
                        apkSize = asset.optLong("size", 0L)
                        break
                    }
                }
            }

            if (apkUrl.isBlank()) {
                return@withContext UpdateCheckResult.Error(
                    "Release $rawTag has no .apk asset attached."
                )
            }

            val newer = isRemoteNewer(remoteVersion, BuildConfig.VERSION_NAME)
            if (newer) {
                UpdateCheckResult.Available(
                    ReleaseInfo(
                        versionName = remoteVersion,
                        releaseNotes = notes,
                        apkDownloadUrl = apkUrl,
                        apkSizeBytes = apkSize,
                        isNewer = true
                    )
                )
            } else {
                UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
            }
        } catch (t: Throwable) {
            UpdateCheckResult.Error(t.message ?: "Failed to check for updates")
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun downloadApk(
        context: Context,
        downloadUrl: String,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(updatesDir, "motorola-tweaks-update.apk")
            if (outFile.exists()) outFile.delete()

            connection = openFollowingRedirects(downloadUrl)

            val code = connection.responseCode
            if (code !in 200..299) {
                return@withContext Result.failure(IllegalStateException("Download failed: HTTP $code"))
            }

            val totalBytes = connection.contentLengthLong
            var downloaded = 0L

            connection.inputStream.use { input ->
                outFile.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0L) {
                            onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }

            onProgress(1f)
            Result.success(outFile)
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            connection?.disconnect()
        }
    }

    fun installApk(context: Context, apkFile: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(permIntent)
            return false
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(installIntent)
        return true
    }

    private fun openGetConnection(
        url: String,
        connectTimeoutMs: Int = 10_000,
        readTimeoutMs: Int = 10_000,
        followRedirects: Boolean = true
    ): HttpURLConnection {
        return (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = followRedirects
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            setRequestProperty("User-Agent", "MotorolaTweaks/${BuildConfig.VERSION_NAME}")
        }
    }

    private fun openFollowingRedirects(url: String, maxRedirects: Int = 5): HttpURLConnection {
        var currentUrl = url
        repeat(maxRedirects) {
            val conn = openGetConnection(
                url = currentUrl,
                connectTimeoutMs = 15_000,
                readTimeoutMs = 30_000,
                followRedirects = false
            )
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location").orEmpty()
                conn.disconnect()
                if (location.isBlank()) return conn
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        return openGetConnection(currentUrl, 15_000, 30_000, true)
    }

    /**
     * Fallback when api.github.com returns HTTP 403/429 (common on shared mobile CGNAT IPs).
     * Resolves the latest release tag via github.com/<owner>/<repo>/releases/latest redirect
     * and extracts the .apk asset URL from the expanded_assets HTML fragment.
     */
    private fun checkViaWebFallback(slug: String): UpdateCheckResult {
        var latestConn: HttpURLConnection? = null
        var assetsConn: HttpURLConnection? = null
        return try {
            latestConn = openGetConnection(
                url = "https://github.com/$slug/releases/latest",
                followRedirects = false
            )
            val code = latestConn.responseCode
            val location = latestConn.getHeaderField("Location").orEmpty()
            val resolvedTag = Regex("""/releases/tag/([^/?#]+)""")
                .find(location)
                ?.groupValues
                ?.getOrNull(1)
                ?.trim()

            if (code == 404 || (resolvedTag.isNullOrBlank() && location.endsWith("/releases"))) {
                return UpdateCheckResult.Error("No releases found for $slug.")
            }
            if (resolvedTag.isNullOrBlank()) {
                return UpdateCheckResult.Error("Could not resolve latest release tag (HTTP $code).")
            }

            val remoteVersion = resolvedTag.removePrefix("v").removePrefix("V")
            if (!isRemoteNewer(remoteVersion, BuildConfig.VERSION_NAME)) {
                return UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
            }

            assetsConn = openGetConnection("https://github.com/$slug/releases/expanded_assets/$resolvedTag")
            val assetsCode = assetsConn.responseCode
            if (assetsCode !in 200..299) {
                return UpdateCheckResult.Error("GitHub releases page returned HTTP $assetsCode.")
            }
            val html = assetsConn.inputStream.bufferedReader().use { it.readText() }
            val apkPath = Regex("""href="(/[^"]+/releases/download/[^"]+\.apk)"""", RegexOption.IGNORE_CASE)
                .find(html)
                ?.groupValues
                ?.getOrNull(1)

            if (apkPath.isNullOrBlank()) {
                return UpdateCheckResult.Error("Release $resolvedTag has no .apk asset attached.")
            }

            UpdateCheckResult.Available(
                ReleaseInfo(
                    versionName = remoteVersion,
                    releaseNotes = "",
                    apkDownloadUrl = "https://github.com$apkPath",
                    apkSizeBytes = 0L,
                    isNewer = true
                )
            )
        } catch (t: Throwable) {
            UpdateCheckResult.Error(t.message ?: "Failed to check for updates")
        } finally {
            latestConn?.disconnect()
            assetsConn?.disconnect()
        }
    }

    internal fun isRemoteNewer(remote: String, local: String): Boolean {
        val remoteParts = remote.split('.', '-', '_').mapNotNull { it.toIntOrNull() }
        val localParts = local.split('.', '-', '_').mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(remoteParts.size, localParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }
}
