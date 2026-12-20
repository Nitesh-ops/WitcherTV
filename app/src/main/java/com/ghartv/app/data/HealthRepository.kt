package com.ghartv.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Fetches optional playlist_health.json produced by the scheduled GitHub Action
 * so known-dead streams can be deprioritized/hidden before a user clicks them.
 */
object HealthRepository {

    private const val SYNC_INTERVAL_MS = 12L * 60L * 60L * 1000L

    @Volatile
    private var deadUrls: Set<String> = emptySet()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun isKnownDead(prefs: PrefsManager, channel: Channel): Boolean {
        return deadUrls.contains(channel.streamUrl) || prefs.isMarkedDead(channel.stableKey)
    }

    fun getRemoteDeadCount(): Int = deadUrls.size

    fun shouldRefresh(prefs: PrefsManager): Boolean {
        if (prefs.healthUrl.isBlank()) return false
        return (System.currentTimeMillis() - prefs.lastHealthSyncMs) > SYNC_INTERVAL_MS
    }

    suspend fun refresh(context: Context, healthUrl: String): Result<Int> =
        withContext(Dispatchers.IO) {
            if (healthUrl.isBlank() || (!healthUrl.startsWith("http://") && !healthUrl.startsWith("https://"))) {
                return@withContext Result.success(0)
            }
            runCatching {
                val sep = if (healthUrl.contains('?')) '&' else '?'
                val request = Request.Builder()
                    .url("${healthUrl}${sep}t=${System.currentTimeMillis()}")
                    .header("Cache-Control", "no-cache")
                    .header("User-Agent", "WitcherTV/1.1 (Android TV)")
                    .build()

                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) error("Health report returned HTTP ${resp.code}")
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val arr = json.optJSONArray("deadUrls")
                    val set = HashSet<String>()
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            arr.optString(i).trim().takeIf { it.isNotBlank() }?.let { set.add(it) }
                        }
                    }
                    deadUrls = set
                    PrefsManager(context).lastHealthSyncMs = System.currentTimeMillis()
                    set.size
                }
            }
        }
}
