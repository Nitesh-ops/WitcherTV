package com.ghartv.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.ghartv.app.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val changelog: String,
    val playlistUrl: String? = null
)

data class ChannelUpdateSummary(
    val totalCount: Int,
    val addedCount: Int,
    val removedCount: Int,
    val updatedStreamCount: Int,
    val errorMessage: String? = null
)

/**
 * Checks for:
 *  1) Newly added / updated Indian TV channels & stream resources (M3U diff)
 *  2) Optional remote App APK updates via a JSON manifest (update.json)
 */
object UpdateManager {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun checkAndRefreshChannels(
        context: Context,
        playlistUrl: String
    ): Pair<List<Channel>?, ChannelUpdateSummary> = withContext(Dispatchers.IO) {
        val oldList = ChannelRepository.getCurrentChannels()
        val oldKeys = oldList.associateBy { it.stableKey }

        val result = ChannelRepository.refreshFromNetwork(context, playlistUrl)
        result.fold(
            onSuccess = { newList ->
                val newKeys = newList.associateBy { it.stableKey }
                val added = newKeys.keys.count { !oldKeys.containsKey(it) }
                val removed = oldKeys.keys.count { !newKeys.containsKey(it) }
                val changedStream = newKeys.entries.count { (k, ch) ->
                    val old = oldKeys[k]
                    old != null && (old.streamUrl != ch.streamUrl || old.logoUrl != ch.logoUrl)
                }
                newList to ChannelUpdateSummary(
                    totalCount = newList.size,
                    addedCount = if (oldList.isEmpty()) 0 else added,
                    removedCount = if (oldList.isEmpty()) 0 else removed,
                    updatedStreamCount = if (oldList.isEmpty()) 0 else changedStream
                )
            },
            onFailure = { err ->
                null to ChannelUpdateSummary(
                    totalCount = oldList.size,
                    addedCount = 0,
                    removedCount = 0,
                    updatedStreamCount = 0,
                    errorMessage = err.message ?: "Could not connect to channel server"
                )
            }
        )
    }

    suspend fun checkAppUpdate(manifestUrl: String): Result<AppUpdateInfo?> =
        withContext(Dispatchers.IO) {
            if (manifestUrl.isBlank() ||
                (!manifestUrl.startsWith("http://") && !manifestUrl.startsWith("https://"))
            ) {
                return@withContext Result.success(null)
            }
            runCatching {
                val sep = if (manifestUrl.contains('?')) '&' else '?'
                val freshUrl = "${manifestUrl}${sep}t=${System.currentTimeMillis()}"
                val request = Request.Builder()
                    .url(freshUrl)
                    .header("Cache-Control", "no-cache")
                    .header("User-Agent", "WitcherTV/${BuildConfig.VERSION_NAME} (Android TV)")
                    .build()

                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        error("Update server returned HTTP ${resp.code}")
                    }
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val remoteCode = json.optInt("versionCode", BuildConfig.VERSION_CODE)
                    val remoteName = json.optString("versionName", BuildConfig.VERSION_NAME)
                    val apkUrl = json.optString("apkUrl", "").trim()
                    val changelog = json.optString("changelog", "Bug fixes and improvements.")
                    val playlistOverride = json.optString("playlistUrl", "").trim().takeIf { it.isNotBlank() }

                    if (remoteCode > BuildConfig.VERSION_CODE && apkUrl.startsWith("http")) {
                        AppUpdateInfo(
                            versionCode = remoteCode,
                            versionName = remoteName,
                            apkUrl = apkUrl,
                            changelog = changelog,
                            playlistUrl = playlistOverride
                        )
                    } else {
                        null
                    }
                }
            }
        }

    suspend fun downloadAndInstallApk(
        context: Context,
        apkUrl: String,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val apkFile = File(updatesDir, "WitcherTV-update.apk")
            if (apkFile.exists()) apkFile.delete()

            val request = Request.Builder().url(apkUrl).build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) error("Download failed (HTTP ${resp.code})")
                val body = resp.body ?: error("Empty download response")
                val totalBytes = body.contentLength()
                var downloaded = 0L
                var lastPct = -1

                body.byteStream().use { input ->
                    apkFile.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0) {
                                val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    withContext(Dispatchers.Main) { onProgress(pct) }
                                }
                            }
                        }
                    }
                }
            }

            withContext(Dispatchers.Main) {
                launchApkInstaller(context, apkFile)
            }
            Result.success(apkFile)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun launchApkInstaller(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(settingsIntent)
            return
        }
        val apkUri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        } else {
            Uri.fromFile(apkFile)
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }
}
