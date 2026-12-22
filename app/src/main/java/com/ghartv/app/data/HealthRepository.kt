package com.ghartv.app.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.ghartv.app.util.NetworkHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Tracks dead/offline stream URLs from BOTH:
 * 1) Optional remote playlist_health.json produced by the scheduled GitHub Action
 * 2) Automatic in-app stream health checker that probes active playlist URLs in the background
 * 3) Local playback failure counter (PrefsManager)
 */
object HealthRepository {

    interface Listener {
        fun onHealthCheckProgress(checked: Int, total: Int, deadFound: Int) {}
        fun onHealthCheckFinished(total: Int, alive: Int, dead: Int, success: Boolean) {}
    }

    private const val SYNC_INTERVAL_MS = 12L * 60L * 60L * 1000L
    private const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
    private const val MAX_CONCURRENT_PROBES = 10

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<Listener>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val checking = AtomicBoolean(false)

    @Volatile
    private var remoteDeadUrls: Set<String> = emptySet()

    @Volatile
    private var autoDeadUrls: Set<String> = emptySet()

    @Volatile
    private var autoCacheLoaded: Boolean = false

    @Volatile
    private var lastChecked: Int = 0

    @Volatile
    private var lastTotal: Int = 0

    @Volatile
    private var lastDeadFound: Int = 0

    private val remoteClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val probeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(9, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(false)
            .build()
    }

    private const val CHROME_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private fun ensureAutoCacheLoaded(prefs: PrefsManager) {
        if (!autoCacheLoaded) {
            autoDeadUrls = prefs.getAutoDeadUrls()
            autoCacheLoaded = true
        }
    }

    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun isScanning(): Boolean = checking.get()

    fun getCurrentProgress(): Triple<Int, Int, Int> = Triple(lastChecked, lastTotal, lastDeadFound)

    fun isKnownDead(prefs: PrefsManager, channel: Channel): Boolean {
        ensureAutoCacheLoaded(prefs)
        val url = channel.streamUrl
        return remoteDeadUrls.contains(url) ||
            autoDeadUrls.contains(url) ||
            prefs.isMarkedDead(channel.stableKey)
    }

    fun getKnownDeadUrlCount(prefs: PrefsManager): Int {
        ensureAutoCacheLoaded(prefs)
        return (remoteDeadUrls + autoDeadUrls).size
    }

    fun getRemoteDeadCount(): Int = remoteDeadUrls.size

    fun markAlive(prefs: PrefsManager, streamUrl: String) {
        ensureAutoCacheLoaded(prefs)
        if (autoDeadUrls.contains(streamUrl)) {
            autoDeadUrls = autoDeadUrls - streamUrl
            prefs.removeAutoDeadUrl(streamUrl)
        }
    }

    fun clearAutoDead(prefs: PrefsManager) {
        autoDeadUrls = emptySet()
        autoCacheLoaded = true
        prefs.clearFailureStats()
        notifyFinished(0, 0, 0, success = true)
    }

    fun shouldRefresh(prefs: PrefsManager): Boolean {
        if (prefs.healthUrl.isBlank()) return false
        return (System.currentTimeMillis() - prefs.lastHealthSyncMs) > SYNC_INTERVAL_MS
    }

    fun shouldRunAutoCheck(prefs: PrefsManager): Boolean {
        if (!prefs.autoHealthCheckEnabled) return false
        val lastMs = prefs.lastAutoHealthCheckMs
        if (lastMs <= 0L) return true
        return (System.currentTimeMillis() - lastMs) > AUTO_CHECK_INTERVAL_MS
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
                    .header("User-Agent", "HomeTV/1.3 (Android)")
                    .build()

                remoteClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) error("Health report returned HTTP ${resp.code}")
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val arr = json.optJSONArray("deadUrls")
                    val set = HashSet<String>()
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            arr.optString(i).trim().takeIf { it.isNotBlank() }?.let { set.add(it) }
                        }
                    }
                    remoteDeadUrls = set
                    PrefsManager(context).lastHealthSyncMs = System.currentTimeMillis()
                    set.size
                }
            }
        }

    /**
     * Launches a gentle, non-blocking background stream health check over the active playlist.
     * Returns true if a new scan was started, false if already running or skipped.
     */
    fun startAutoHealthCheck(
        context: Context,
        channels: List<Channel>,
        force: Boolean = false
    ): Boolean {
        val appCtx = context.applicationContext
        val prefs = PrefsManager(appCtx)
        ensureAutoCacheLoaded(prefs)

        if (channels.isEmpty()) return false
        if (!force && !shouldRunAutoCheck(prefs)) return false
        if (!NetworkHelper.hasAnyTransport(appCtx)) return false
        if (!checking.compareAndSet(false, true)) return false

        val uniqueChannels = channels
            .filter { it.streamUrl.startsWith("http://") || it.streamUrl.startsWith("https://") }
            .distinctBy { it.streamUrl }

        if (uniqueChannels.isEmpty()) {
            checking.set(false)
            return false
        }

        lastChecked = 0
        lastTotal = uniqueChannels.size
        lastDeadFound = 0
        notifyProgress(0, uniqueChannels.size, 0)

        scope.launch {
            try {
                // Verify real internet access before probing so Wi-Fi hiccups never hide valid channels
                if (!NetworkHelper.checkInternetReachable(appCtx)) {
                    notifyFinished(uniqueChannels.size, 0, 0, success = false)
                    return@launch
                }

                val semaphore = Semaphore(MAX_CONCURRENT_PROBES)
                val checkedCounter = AtomicInteger(0)
                val deadCounter = AtomicInteger(0)
                val total = uniqueChannels.size
                val abortedForNetwork = AtomicBoolean(false)

                val results = uniqueChannels.map { ch ->
                    async {
                        semaphore.withPermit {
                            if (abortedForNetwork.get()) {
                                return@withPermit ch.streamUrl to true
                            }
                            val alive = probeStreamUrl(ch)
                            val done = checkedCounter.incrementAndGet()
                            val deadNow = if (!alive) deadCounter.incrementAndGet() else deadCounter.get()

                            // Safety abort if first 20 streams all fail and internet actually dropped
                            if (done == 20 && deadNow == 20 && !NetworkHelper.checkInternetReachable(appCtx)) {
                                abortedForNetwork.set(true)
                            }

                            lastChecked = done
                            lastTotal = total
                            lastDeadFound = deadNow
                            if (done == total || done % 5 == 0) {
                                notifyProgress(done, total, deadNow)
                            }
                            ch.streamUrl to alive
                        }
                    }
                }.awaitAll()

                if (abortedForNetwork.get()) {
                    notifyFinished(total, 0, 0, success = false)
                    return@launch
                }

                val deadSet = HashSet<String>()
                var aliveCount = 0
                for ((url, alive) in results) {
                    if (alive) aliveCount++ else deadSet.add(url)
                }

                // Safety guard: never wipe out the entire playlist due to a firewall/ISP block
                if (total >= 10 && aliveCount == 0) {
                    notifyFinished(total, 0, 0, success = false)
                    return@launch
                }

                autoDeadUrls = deadSet
                autoCacheLoaded = true
                prefs.saveAutoDeadUrls(deadSet, aliveCount)
                notifyFinished(total, aliveCount, deadSet.size, success = true)
            } catch (_: Throwable) {
                notifyFinished(lastTotal, 0, 0, success = false)
            } finally {
                checking.set(false)
            }
        }
        return true
    }

    private fun probeStreamUrl(ch: Channel): Boolean {
        val ua = ch.userAgent?.takeIf { it.isNotBlank() } ?: CHROME_UA
        val referrer = ch.referrer?.takeIf { it.isNotBlank() }

        for (method in arrayOf("HEAD", "GET")) {
            val reqBuilder = Request.Builder()
                .url(ch.streamUrl)
                .header("User-Agent", ua)
                .header("Accept", "*/*")
                .header("Connection", "close")
            if (referrer != null) {
                reqBuilder.header("Referer", referrer)
            }
            if (method == "GET") {
                reqBuilder.header("Range", "bytes=0-1024")
                reqBuilder.get()
            } else {
                reqBuilder.head()
            }

            try {
                probeClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val code = resp.code
                    if (code in 200..399) return true
                    // 401/403 may be geo-blocked or token/header-sensitive; 416 means live stream rejected Range header
                    if (code == 401 || code == 403 || code == 416) return true
                    if (code == 404 || code == 410) return false
                    if (method == "HEAD" && (code == 405 || code == 400 || code == 501)) {
                        // Retry with GET
                    } else if (method == "GET" && code >= 500) {
                        return false
                    } else if (method == "GET") {
                        return false
                    }
                }
            } catch (_: Throwable) {
                if (method == "HEAD") continue
                return false
            }
        }
        return false
    }

    private fun notifyProgress(checked: Int, total: Int, deadFound: Int) {
        mainHandler.post {
            listeners.toList().forEach { it.onHealthCheckProgress(checked, total, deadFound) }
        }
    }

    private fun notifyFinished(total: Int, alive: Int, dead: Int, success: Boolean) {
        mainHandler.post {
            listeners.toList().forEach { it.onHealthCheckFinished(total, alive, dead, success) }
        }
    }
}
