package com.ghartv.app.data

import android.content.Context
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/**
 * Memory-safe XMLTV Now & Next EPG parser.
 * Streams through XMLTV (supports plain .xml and .xml.gz) and ONLY retains programs
 * within [now - 30 min, now + 4 hours] so RAM stays tiny on Mi TV 4A (1 GB RAM).
 */
object EpgRepository {

    private const val SYNC_INTERVAL_MS = 6L * 60L * 60L * 1000L
    private const val WINDOW_PAST_MS = 30L * 60L * 1000L
    private const val WINDOW_FUTURE_MS = 4L * 60L * 60L * 1000L

    @Volatile
    private var programsByChannelId: Map<String, List<EpgProgram>> = emptyMap()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun hasEpgData(): Boolean = programsByChannelId.isNotEmpty()

    fun getNowNext(channel: Channel): NowNextEpg {
        val idKey = channel.id.lowercase(Locale.ROOT)
        if (idKey.isBlank()) return NowNextEpg(null, null)
        val list = programsByChannelId[idKey] ?: return NowNextEpg(null, null)
        val nowMs = System.currentTimeMillis()
        val nowProg = list.firstOrNull { it.startMs <= nowMs && it.endMs > nowMs }
        val nextProg = list.firstOrNull { it.startMs >= (nowProg?.endMs ?: nowMs) }
        return NowNextEpg(nowProg, nextProg)
    }

    fun shouldRefresh(prefs: PrefsManager): Boolean {
        if (prefs.epgUrl.isBlank()) return false
        return (System.currentTimeMillis() - prefs.lastEpgSyncMs) > SYNC_INTERVAL_MS
    }

    suspend fun refresh(
        context: Context,
        epgUrl: String,
        knownChannelIds: Set<String>
    ): Result<Int> = withContext(Dispatchers.IO) {
        if (epgUrl.isBlank() || (!epgUrl.startsWith("http://") && !epgUrl.startsWith("https://"))) {
            return@withContext Result.success(0)
        }
        runCatching {
            val request = Request.Builder()
                .url(epgUrl)
                .header("User-Agent", "WitcherTV/1.1 (Android TV)")
                .build()

            val wantedIds = knownChannelIds.map { it.lowercase(Locale.ROOT) }.filter { it.isNotBlank() }.toSet()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) error("EPG server returned HTTP ${resp.code}")
                val body = resp.body ?: error("Empty EPG response")
                val rawStream: InputStream = body.byteStream()
                val stream = if (epgUrl.substringBefore('?').endsWith(".gz", ignoreCase = true)) {
                    GZIPInputStream(rawStream)
                } else {
                    rawStream
                }
                val parsed = stream.use { parseXmlTv(it, wantedIds) }
                programsByChannelId = parsed
                PrefsManager(context).lastEpgSyncMs = System.currentTimeMillis()
                parsed.values.sumOf { it.size }
            }
        }
    }

    fun clear() {
        programsByChannelId = emptyMap()
    }

    private fun parseXmlTv(input: InputStream, wantedIds: Set<String>): Map<String, List<EpgProgram>> {
        val nowMs = System.currentTimeMillis()
        val minKeep = nowMs - WINDOW_PAST_MS
        val maxKeep = nowMs + WINDOW_FUTURE_MS

        val map = HashMap<String, MutableList<EpgProgram>>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)

        var event = parser.eventType
        var inProgramme = false
        var currentChannelId = ""
        var currentStartMs = 0L
        var currentEndMs = 0L
        var currentTitle = ""
        var inTitle = false
        var programCount = 0

        while (event != XmlPullParser.END_DOCUMENT && programCount < 15_000) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "programme" -> {
                            val chId = parser.getAttributeValue(null, "channel")?.lowercase(Locale.ROOT).orEmpty()
                            val start = parseXmlTvTime(parser.getAttributeValue(null, "start"))
                            val stop = parseXmlTvTime(parser.getAttributeValue(null, "stop"))
                            val matchesFilter = wantedIds.isEmpty() || wantedIds.contains(chId)
                            val inWindow = start > 0L && stop > minKeep && start < maxKeep
                            if (matchesFilter && inWindow) {
                                inProgramme = true
                                currentChannelId = chId
                                currentStartMs = start
                                currentEndMs = stop
                                currentTitle = ""
                            } else {
                                inProgramme = false
                            }
                        }
                        "title" -> if (inProgramme) inTitle = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inProgramme && inTitle && currentTitle.isBlank()) {
                        currentTitle = parser.text?.trim().orEmpty()
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "title" -> inTitle = false
                        "programme" -> {
                            if (inProgramme && currentChannelId.isNotBlank() && currentTitle.isNotBlank()) {
                                val list = map.getOrPut(currentChannelId) { ArrayList(4) }
                                if (list.size < 6) {
                                    list.add(EpgProgram(currentChannelId, currentTitle, currentStartMs, currentEndMs))
                                    programCount++
                                }
                            }
                            inProgramme = false
                        }
                    }
                }
            }
            event = parser.next()
        }

        map.values.forEach { list -> list.sortBy { it.startMs } }
        return map
    }

    private fun parseXmlTvTime(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val clean = raw.trim()
        return try {
            val sdf = if (clean.length >= 20 && (clean.contains('+') || clean.lastIndexOf('-') >= 14)) {
                SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
            } else {
                SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
            }
            val normalized = if (clean.length >= 19 && clean[14] != ' ') {
                "${clean.substring(0, 14)} ${clean.substring(14).trim()}"
            } else {
                clean
            }
            sdf.parse(normalized)?.time ?: 0L
        } catch (_: Throwable) {
            0L
        }
    }
}
