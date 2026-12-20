package com.ghartv.app.data

import android.content.Context
import com.ghartv.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Loads channels instantaneously from local cache (per active playlist URL) or bundled default_channels.m3u,
 * and refreshes the latest playlist from the configured URL in the background.
 */
object ChannelRepository {

    private const val CACHE_FILE = "playlist_cache.m3u"
    private const val SYNC_INTERVAL_MS = 24L * 60L * 60L * 1000L

    @Volatile
    private var memoryChannels: List<Channel> = emptyList()

    @Volatile
    private var memoryPlaylistUrl: String? = null

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun getCurrentChannels(): List<Channel> = memoryChannels

    private fun cacheFileFor(context: Context, url: String): File {
        return if (url == PrefsManager.DEFAULT_PLAYLIST_URL) {
            File(context.filesDir, CACHE_FILE)
        } else {
            val hash = url.hashCode().toUInt().toString(16)
            File(context.filesDir, "playlist_cache_$hash.m3u")
        }
    }

    suspend fun loadInitialChannels(context: Context): List<Channel> = withContext(Dispatchers.IO) {
        val activeUrl = PrefsManager(context).playlistUrl
        if (memoryChannels.isNotEmpty() && memoryPlaylistUrl == activeUrl) {
            return@withContext memoryChannels
        }

        val cacheFile = cacheFileFor(context, activeUrl)
        val rawText = if (cacheFile.exists() && cacheFile.length() > 100L) {
            runCatching { cacheFile.readText(Charsets.UTF_8) }.getOrNull()
        } else {
            null
        } ?: if (activeUrl == PrefsManager.DEFAULT_PLAYLIST_URL) {
            readBundledPlaylist(context)
        } else {
            // Fall back to bundled list until custom playlist downloads
            readBundledPlaylist(context)
        }

        val parsed = M3uParser.parse(rawText)
        memoryChannels = parsed
        memoryPlaylistUrl = activeUrl
        parsed
    }

    fun shouldAutoRefresh(prefs: PrefsManager): Boolean {
        val elapsed = System.currentTimeMillis() - prefs.lastSyncTimeMs
        return elapsed > SYNC_INTERVAL_MS
    }

    suspend fun refreshFromNetwork(context: Context, url: String): Result<List<Channel>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "WitcherTV/1.1 (Android TV)")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("Playlist server returned HTTP ${response.code}")
                    }
                    val body = response.body?.string().orEmpty()
                    if (body.length < 50 || !body.contains("#EXTINF", ignoreCase = true)) {
                        error("Downloaded file is not a valid M3U playlist")
                    }
                    val parsed = M3uParser.parse(body)
                    if (parsed.isEmpty()) {
                        error("No playable channels found in playlist")
                    }

                    val cacheFile = cacheFileFor(context, url)
                    cacheFile.writeText(body, Charsets.UTF_8)
                    PrefsManager(context).lastSyncTimeMs = System.currentTimeMillis()
                    memoryChannels = parsed
                    memoryPlaylistUrl = url
                    parsed
                }
            }
        }

    fun clearCache(context: Context) {
        val activeUrl = PrefsManager(context).playlistUrl
        val cacheFile = cacheFileFor(context, activeUrl)
        if (cacheFile.exists()) cacheFile.delete()
        memoryChannels = emptyList()
        memoryPlaylistUrl = null
    }

    private fun readBundledPlaylist(context: Context): String {
        return context.resources.openRawResource(R.raw.default_channels)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
    }
}
