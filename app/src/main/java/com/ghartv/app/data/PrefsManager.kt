package com.ghartv.app.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

class PrefsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("ghar_tv_prefs", Context.MODE_PRIVATE)

    var qualityMode: QualityMode
        get() = QualityMode.fromId(prefs.getString(KEY_QUALITY, QualityMode.AUTO.id))
        set(value) = prefs.edit().putString(KEY_QUALITY, value.id).apply()

    var aspectMode: AspectMode
        get() = AspectMode.fromId(prefs.getString(KEY_ASPECT_MODE, AspectMode.FIT.id))
        set(value) = prefs.edit().putString(KEY_ASPECT_MODE, value.id).apply()

    var playlistUrl: String
        get() = getActivePlaylist().url
        set(value) {
            val clean = value.trim()
            if (!clean.startsWith("http://") && !clean.startsWith("https://")) return
            val list = getPlaylists().toMutableList()
            val activeId = activePlaylistId
            val idx = list.indexOfFirst { it.id == activeId }
            if (idx >= 0) {
                list[idx] = list[idx].copy(url = clean)
            } else {
                list.add(0, PlaylistProfile(DEFAULT_PLAYLIST_ID, DEFAULT_PLAYLIST_NAME, clean))
                activePlaylistId = DEFAULT_PLAYLIST_ID
            }
            savePlaylists(list)
            prefs.edit().putString(KEY_PLAYLIST_URL, clean).apply()
        }

    var activePlaylistId: String
        get() = prefs.getString(KEY_ACTIVE_PLAYLIST_ID, DEFAULT_PLAYLIST_ID) ?: DEFAULT_PLAYLIST_ID
        set(value) = prefs.edit().putString(KEY_ACTIVE_PLAYLIST_ID, value).apply()

    var updateManifestUrl: String
        get() = prefs.getString(KEY_UPDATE_URL, DEFAULT_UPDATE_URL)
            ?.trim()
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?: DEFAULT_UPDATE_URL
        set(value) = prefs.edit().putString(KEY_UPDATE_URL, value.trim()).apply()

    var epgUrl: String
        get() = prefs.getString(KEY_EPG_URL, "").orEmpty().trim()
        set(value) = prefs.edit().putString(KEY_EPG_URL, value.trim()).apply()

    var healthUrl: String
        get() = prefs.getString(KEY_HEALTH_URL, DEFAULT_HEALTH_URL).orEmpty().trim()
        set(value) = prefs.edit().putString(KEY_HEALTH_URL, value.trim()).apply()

    var lastChannelKey: String?
        get() = prefs.getString(KEY_LAST_CHANNEL, null)
        set(value) = prefs.edit().putString(KEY_LAST_CHANNEL, value).apply()

    var previousChannelKey: String?
        get() = prefs.getString(KEY_PREV_CHANNEL, null)
        set(value) = prefs.edit().putString(KEY_PREV_CHANNEL, value).apply()

    var autoPlayLastChannel: Boolean
        get() = prefs.getBoolean(KEY_AUTO_PLAY_LAST, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_PLAY_LAST, value).apply()

    var navSoundsEnabled: Boolean
        get() = prefs.getBoolean(KEY_NAV_SOUNDS, true)
        set(value) = prefs.edit().putBoolean(KEY_NAV_SOUNDS, value).apply()

    var livePreviewEnabled: Boolean
        get() = prefs.getBoolean(KEY_LIVE_PREVIEW, true)
        set(value) = prefs.edit().putBoolean(KEY_LIVE_PREVIEW, value).apply()

    /** Highest app update versionCode for which the one-time fade notification was shown. */
    var lastNotifiedUpdateCode: Int
        get() = prefs.getInt(KEY_LAST_NOTIFIED_UPDATE_CODE, 0)
        set(value) = prefs.edit().putInt(KEY_LAST_NOTIFIED_UPDATE_CODE, value).apply()

    var hideGeoBlocked: Boolean
        get() = prefs.getBoolean(KEY_HIDE_GEO, false)
        set(value) = prefs.edit().putBoolean(KEY_HIDE_GEO, value).apply()

    var hideDeadChannels: Boolean
        get() = prefs.getBoolean(KEY_HIDE_DEAD, false)
        set(value) = prefs.edit().putBoolean(KEY_HIDE_DEAD, value).apply()

    var autoHealthCheckEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_HEALTH_CHECK, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_HEALTH_CHECK, value).apply()

    var lastAutoHealthCheckMs: Long
        get() = prefs.getLong(KEY_LAST_AUTO_HEALTH_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_AUTO_HEALTH_MS, value).apply()

    var lastAutoHealthAliveCount: Int
        get() = prefs.getInt(KEY_LAST_AUTO_HEALTH_ALIVE, 0)
        set(value) = prefs.edit().putInt(KEY_LAST_AUTO_HEALTH_ALIVE, value).apply()

    var autoSkipOffline: Boolean
        get() = prefs.getBoolean(KEY_AUTO_SKIP_OFFLINE, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_SKIP_OFFLINE, value).apply()

    var showStatsOverlay: Boolean
        get() = prefs.getBoolean(KEY_SHOW_STATS, false)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_STATS, value).apply()

    var autoLaunchOnBoot: Boolean
        get() = prefs.getBoolean(KEY_AUTO_LAUNCH_BOOT, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_LAUNCH_BOOT, value).apply()

    var enablePipOnLeave: Boolean
        get() = prefs.getBoolean(KEY_ENABLE_PIP, true)
        set(value) = prefs.edit().putBoolean(KEY_ENABLE_PIP, value).apply()

    var dialFavoritesFirst: Boolean
        get() = prefs.getBoolean(KEY_DIAL_FAVS_FIRST, false)
        set(value) = prefs.edit().putBoolean(KEY_DIAL_FAVS_FIRST, value).apply()

    /** Empty string = no parental lock. 4 digits = locked. */
    var parentalPin: String
        get() = prefs.getString(KEY_PARENTAL_PIN, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_PARENTAL_PIN, value.trim()).apply()

    val isParentalLockEnabled: Boolean
        get() = parentalPin.length == 4

    /** Audio loudness boost in millibels (0 = off, 300 = +3dB, 600 = +6dB, 900 = +9dB, 1200 = +12dB) */
    var audioBoostMb: Int
        get() = prefs.getInt(KEY_AUDIO_BOOST_MB, 600)
        set(value) = prefs.edit().putInt(KEY_AUDIO_BOOST_MB, value.coerceIn(0, 1200)).apply()

    /** UI language: "en" (English) or "hi" (Hindi) */
    var appLanguage: String
        get() = prefs.getString(KEY_APP_LANGUAGE, "en")?.takeIf { it == "en" || it == "hi" } ?: "en"
        set(value) = prefs.edit().putString(KEY_APP_LANGUAGE, if (value == "hi") "hi" else "en").apply()

    /** Language filter chip selected on Home: "All" or a language name from M3uParser */
    var selectedLanguageFilter: String
        get() = prefs.getString(KEY_LANG_FILTER, LANG_FILTER_ALL) ?: LANG_FILTER_ALL
        set(value) = prefs.edit().putString(KEY_LANG_FILTER, value).apply()

    var lastSyncTimeMs: Long
        get() = prefs.getLong(KEY_LAST_SYNC, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_SYNC, value).apply()

    var lastEpgSyncMs: Long
        get() = prefs.getLong(KEY_LAST_EPG_SYNC, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_EPG_SYNC, value).apply()

    var lastHealthSyncMs: Long
        get() = prefs.getLong(KEY_LAST_HEALTH_SYNC, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_HEALTH_SYNC, value).apply()

    // ----- Multi-Playlist Profiles -----

    fun getPlaylists(): List<PlaylistProfile> {
        val raw = prefs.getString(KEY_PLAYLISTS_JSON, null)
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                val out = ArrayList<PlaylistProfile>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.optString("id").trim()
                    val name = o.optString("name").trim()
                    val url = o.optString("url").trim()
                    if (id.isNotBlank() && url.startsWith("http")) {
                        out.add(PlaylistProfile(id, name.ifBlank { "Playlist ${i + 1}" }, url))
                    }
                }
                if (out.isNotEmpty()) return out
            } catch (_: Throwable) {
            }
        }
        val legacyUrl = prefs.getString(KEY_PLAYLIST_URL, DEFAULT_PLAYLIST_URL)
            ?.trim()
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?: DEFAULT_PLAYLIST_URL
        return listOf(PlaylistProfile(DEFAULT_PLAYLIST_ID, DEFAULT_PLAYLIST_NAME, legacyUrl))
    }

    fun savePlaylists(playlists: List<PlaylistProfile>) {
        val safeList = if (playlists.isEmpty()) {
            listOf(PlaylistProfile(DEFAULT_PLAYLIST_ID, DEFAULT_PLAYLIST_NAME, DEFAULT_PLAYLIST_URL))
        } else playlists
        val arr = JSONArray()
        for (p in safeList) {
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("url", p.url)
            })
        }
        val active = safeList.firstOrNull { it.id == activePlaylistId } ?: safeList.first()
        prefs.edit()
            .putString(KEY_PLAYLISTS_JSON, arr.toString())
            .putString(KEY_ACTIVE_PLAYLIST_ID, active.id)
            .putString(KEY_PLAYLIST_URL, active.url)
            .apply()
    }

    fun getActivePlaylist(): PlaylistProfile {
        val list = getPlaylists()
        val id = activePlaylistId
        return list.firstOrNull { it.id == id } ?: list.first()
    }

    // ----- Ordered Favorites (Pinned #1..#10+) -----

    fun getOrderedFavorites(): List<String> {
        val raw = prefs.getString(KEY_FAVORITES_ORDERED, null)
        if (raw != null) {
            return parseStringArray(raw)
        }
        // Seamless one-time migration from legacy Set<String>
        val legacy = prefs.getStringSet(KEY_FAVORITES, emptySet())?.toList().orEmpty()
        if (legacy.isNotEmpty()) {
            saveOrderedFavorites(legacy)
        }
        return legacy
    }

    private fun saveOrderedFavorites(ordered: List<String>) {
        val deduped = ordered.distinct()
        val arr = JSONArray()
        deduped.forEach { arr.put(it) }
        prefs.edit()
            .putString(KEY_FAVORITES_ORDERED, arr.toString())
            .putStringSet(KEY_FAVORITES, deduped.toSet())
            .apply()
    }

    fun getFavorites(): Set<String> = getOrderedFavorites().toSet()

    fun isFavorite(channelKey: String): Boolean = getOrderedFavorites().contains(channelKey)

    /** 1-based pinned favorite slot number, or null if not favorited. */
    fun getFavoriteRank(channelKey: String): Int? {
        val idx = getOrderedFavorites().indexOf(channelKey)
        return if (idx >= 0) idx + 1 else null
    }

    fun toggleFavorite(channelKey: String): Boolean {
        val current = getOrderedFavorites().toMutableList()
        val added = if (current.contains(channelKey)) {
            current.remove(channelKey)
            false
        } else {
            current.add(channelKey)
            true
        }
        saveOrderedFavorites(current)
        return added
    }

    fun moveFavorite(channelKey: String, delta: Int): Boolean {
        val current = getOrderedFavorites().toMutableList()
        val idx = current.indexOf(channelKey)
        if (idx < 0) return false
        val target = (idx + delta).coerceIn(0, current.lastIndex)
        if (target == idx) return false
        val item = current.removeAt(idx)
        current.add(target, item)
        saveOrderedFavorites(current)
        return true
    }

    fun pinFavoriteToTop(channelKey: String): Boolean {
        val current = getOrderedFavorites().toMutableList()
        if (!current.contains(channelKey)) current.add(0, channelKey)
        else {
            current.remove(channelKey)
            current.add(0, channelKey)
        }
        saveOrderedFavorites(current)
        return true
    }

    fun clearFavorites() {
        prefs.edit()
            .remove(KEY_FAVORITES_ORDERED)
            .remove(KEY_FAVORITES)
            .apply()
    }

    // ----- Recently Watched + Recall -----

    fun getRecentChannelKeys(): List<String> {
        val raw = prefs.getString(KEY_RECENT_CHANNELS, null) ?: return emptyList()
        return parseStringArray(raw)
    }

    fun recordWatched(channelKey: String) {
        val currentLast = lastChannelKey
        if (!currentLast.isNullOrBlank() && currentLast != channelKey) {
            previousChannelKey = currentLast
        }
        lastChannelKey = channelKey

        val recent = getRecentChannelKeys().toMutableList()
        recent.remove(channelKey)
        recent.add(0, channelKey)
        val trimmed = recent.take(MAX_RECENT_CHANNELS)
        val arr = JSONArray()
        trimmed.forEach { arr.put(it) }
        prefs.edit().putString(KEY_RECENT_CHANNELS, arr.toString()).apply()
    }

    // ----- Failure Tracking (Dead Stream Auto-Hide) -----

    private fun readFailuresMap(): JSONObject {
        val raw = prefs.getString(KEY_FAILURE_COUNTS, null) ?: return JSONObject()
        return try {
            JSONObject(raw)
        } catch (_: Throwable) {
            JSONObject()
        }
    }

    fun recordFailure(channelKey: String) {
        val map = readFailuresMap()
        val count = map.optInt(channelKey, 0) + 1
        map.put(channelKey, count.coerceAtMost(50))
        prefs.edit().putString(KEY_FAILURE_COUNTS, map.toString()).apply()
    }

    fun recordSuccess(channelKey: String) {
        val map = readFailuresMap()
        if (map.has(channelKey)) {
            map.remove(channelKey)
            prefs.edit().putString(KEY_FAILURE_COUNTS, map.toString()).apply()
        }
    }

    fun getFailureCount(channelKey: String): Int = readFailuresMap().optInt(channelKey, 0)

    fun isMarkedDead(channelKey: String): Boolean = getFailureCount(channelKey) >= DEAD_FAILURE_THRESHOLD

    fun clearFailureStats() {
        prefs.edit()
            .remove(KEY_FAILURE_COUNTS)
            .remove(KEY_AUTO_DEAD_URLS)
            .remove(KEY_LAST_AUTO_HEALTH_MS)
            .remove(KEY_LAST_AUTO_HEALTH_ALIVE)
            .apply()
    }

    // ----- Auto Stream Health Check Dead URLs -----

    fun getAutoDeadUrls(): Set<String> {
        val raw = prefs.getString(KEY_AUTO_DEAD_URLS, null) ?: return emptySet()
        return parseStringArray(raw).toSet()
    }

    fun saveAutoDeadUrls(deadUrls: Set<String>, aliveCount: Int) {
        val arr = JSONArray()
        deadUrls.forEach { arr.put(it) }
        prefs.edit()
            .putString(KEY_AUTO_DEAD_URLS, arr.toString())
            .putLong(KEY_LAST_AUTO_HEALTH_MS, System.currentTimeMillis())
            .putInt(KEY_LAST_AUTO_HEALTH_ALIVE, aliveCount)
            .apply()
    }

    fun removeAutoDeadUrl(url: String) {
        val current = getAutoDeadUrls()
        if (!current.contains(url)) return
        val updated = current - url
        val arr = JSONArray()
        updated.forEach { arr.put(it) }
        prefs.edit().putString(KEY_AUTO_DEAD_URLS, arr.toString()).apply()
    }

    // ----- Hidden Categories (Parental Lock) -----

    fun getHiddenCategories(): Set<String> {
        return prefs.getStringSet(KEY_HIDDEN_CATEGORIES, emptySet())?.toSet() ?: emptySet()
    }

    fun setHiddenCategories(categoryNames: Set<String>) {
        prefs.edit().putStringSet(KEY_HIDDEN_CATEGORIES, categoryNames).apply()
    }

    fun isCategoryHidden(category: ChannelCategory): Boolean {
        if (category == ChannelCategory.ALL || category == ChannelCategory.FAVORITES) return false
        return getHiddenCategories().contains(category.name)
    }

    // ----- JSON Backup / Restore -----

    fun exportToJson(): JSONObject {
        return JSONObject().apply {
            put("version", 1)
            put("exportedAt", System.currentTimeMillis())
            put("qualityMode", qualityMode.id)
            put("aspectMode", aspectMode.id)
            put("appLanguage", appLanguage)
            put("audioBoostMb", audioBoostMb)
            put("autoPlayLastChannel", autoPlayLastChannel)
            put("navSoundsEnabled", navSoundsEnabled)
            put("livePreviewEnabled", livePreviewEnabled)
            put("hideGeoBlocked", hideGeoBlocked)
            put("hideDeadChannels", hideDeadChannels)
            put("autoHealthCheckEnabled", autoHealthCheckEnabled)
            put("autoSkipOffline", autoSkipOffline)
            put("showStatsOverlay", showStatsOverlay)
            put("autoLaunchOnBoot", autoLaunchOnBoot)
            put("enablePipOnLeave", enablePipOnLeave)
            put("dialFavoritesFirst", dialFavoritesFirst)
            put("selectedLanguageFilter", selectedLanguageFilter)
            put("updateManifestUrl", updateManifestUrl)
            put("epgUrl", epgUrl)
            put("healthUrl", healthUrl)
            put("activePlaylistId", activePlaylistId)
            put("parentalPin", parentalPin)
            put("favorites", JSONArray(getOrderedFavorites()))
            put("recent", JSONArray(getRecentChannelKeys()))
            put("hiddenCategories", JSONArray(getHiddenCategories().toList()))
            val plArr = JSONArray()
            getPlaylists().forEach { p ->
                plArr.put(JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("url", p.url)
                })
            }
            put("playlists", plArr)
        }
    }

    fun importFromJson(json: JSONObject) {
        if (json.has("qualityMode")) qualityMode = QualityMode.fromId(json.optString("qualityMode"))
        if (json.has("aspectMode")) aspectMode = AspectMode.fromId(json.optString("aspectMode"))
        if (json.has("appLanguage")) appLanguage = json.optString("appLanguage")
        if (json.has("audioBoostMb")) audioBoostMb = json.optInt("audioBoostMb", 600)
        if (json.has("autoPlayLastChannel")) autoPlayLastChannel = json.optBoolean("autoPlayLastChannel")
        if (json.has("navSoundsEnabled")) navSoundsEnabled = json.optBoolean("navSoundsEnabled", true)
        if (json.has("livePreviewEnabled")) livePreviewEnabled = json.optBoolean("livePreviewEnabled", true)
        if (json.has("hideGeoBlocked")) hideGeoBlocked = json.optBoolean("hideGeoBlocked")
        if (json.has("hideDeadChannels")) hideDeadChannels = json.optBoolean("hideDeadChannels")
        if (json.has("autoHealthCheckEnabled")) autoHealthCheckEnabled = json.optBoolean("autoHealthCheckEnabled", true)
        if (json.has("autoSkipOffline")) autoSkipOffline = json.optBoolean("autoSkipOffline")
        if (json.has("showStatsOverlay")) showStatsOverlay = json.optBoolean("showStatsOverlay")
        if (json.has("autoLaunchOnBoot")) autoLaunchOnBoot = json.optBoolean("autoLaunchOnBoot")
        if (json.has("enablePipOnLeave")) enablePipOnLeave = json.optBoolean("enablePipOnLeave", true)
        if (json.has("dialFavoritesFirst")) dialFavoritesFirst = json.optBoolean("dialFavoritesFirst")
        if (json.has("selectedLanguageFilter")) selectedLanguageFilter = json.optString("selectedLanguageFilter", LANG_FILTER_ALL)
        if (json.has("updateManifestUrl")) updateManifestUrl = json.optString("updateManifestUrl")
        if (json.has("epgUrl")) epgUrl = json.optString("epgUrl")
        if (json.has("healthUrl")) healthUrl = json.optString("healthUrl")
        if (json.has("parentalPin")) parentalPin = json.optString("parentalPin")

        json.optJSONArray("favorites")?.let { arr ->
            val list = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
            saveOrderedFavorites(list)
        }
        json.optJSONArray("recent")?.let { arr ->
            val list = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.take(MAX_RECENT_CHANNELS)
            val out = JSONArray()
            list.forEach { out.put(it) }
            prefs.edit().putString(KEY_RECENT_CHANNELS, out.toString()).apply()
        }
        json.optJSONArray("hiddenCategories")?.let { arr ->
            val set = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toSet()
            setHiddenCategories(set)
        }
        json.optJSONArray("playlists")?.let { arr ->
            val profiles = ArrayList<PlaylistProfile>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val name = o.optString("name").trim()
                val url = o.optString("url").trim()
                if (id.isNotBlank() && url.startsWith("http")) {
                    profiles.add(PlaylistProfile(id, name.ifBlank { "Playlist ${i + 1}" }, url))
                }
            }
            if (profiles.isNotEmpty()) {
                val desiredActive = json.optString("activePlaylistId", DEFAULT_PLAYLIST_ID)
                activePlaylistId = if (profiles.any { it.id == desiredActive }) desiredActive else profiles.first().id
                savePlaylists(profiles)
            }
        }
    }

    private fun parseStringArray(raw: String): List<String> {
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    companion object {
        const val DEFAULT_PLAYLIST_ID = "default_india"
        const val DEFAULT_PLAYLIST_NAME = "India FTA (Default)"
        const val DEFAULT_PLAYLIST_URL = "https://iptv-org.github.io/iptv/countries/in.m3u"
        const val DEFAULT_UPDATE_URL = "https://raw.githubusercontent.com/Nitesh-ops/WitcherTV/main/update.json"
        const val DEFAULT_HEALTH_URL = "https://raw.githubusercontent.com/Nitesh-ops/WitcherTV/main/playlist_health.json"
        const val LANG_FILTER_ALL = "All"
        const val MAX_RECENT_CHANNELS = 10
        const val DEAD_FAILURE_THRESHOLD = 3

        private const val KEY_QUALITY = "quality_mode"
        private const val KEY_ASPECT_MODE = "aspect_mode"
        private const val KEY_PLAYLIST_URL = "playlist_url"
        private const val KEY_PLAYLISTS_JSON = "playlists_json"
        private const val KEY_ACTIVE_PLAYLIST_ID = "active_playlist_id"
        private const val KEY_UPDATE_URL = "update_manifest_url"
        private const val KEY_EPG_URL = "epg_url"
        private const val KEY_HEALTH_URL = "health_url"
        private const val KEY_LAST_CHANNEL = "last_channel_key"
        private const val KEY_PREV_CHANNEL = "prev_channel_key"
        private const val KEY_RECENT_CHANNELS = "recent_channels_json"
        private const val KEY_AUTO_PLAY_LAST = "auto_play_last"
        private const val KEY_NAV_SOUNDS = "nav_sounds_enabled"
        private const val KEY_LIVE_PREVIEW = "live_preview_enabled"
        private const val KEY_LAST_NOTIFIED_UPDATE_CODE = "last_notified_update_code"
        private const val KEY_HIDE_GEO = "hide_geo_blocked"
        private const val KEY_HIDE_DEAD = "hide_dead_channels"
        private const val KEY_AUTO_HEALTH_CHECK = "auto_health_check_enabled"
        private const val KEY_LAST_AUTO_HEALTH_MS = "last_auto_health_ms"
        private const val KEY_LAST_AUTO_HEALTH_ALIVE = "last_auto_health_alive"
        private const val KEY_AUTO_DEAD_URLS = "auto_dead_urls_json"
        private const val KEY_AUTO_SKIP_OFFLINE = "auto_skip_offline"
        private const val KEY_SHOW_STATS = "show_stats_overlay"
        private const val KEY_AUTO_LAUNCH_BOOT = "auto_launch_boot"
        private const val KEY_ENABLE_PIP = "enable_pip_on_leave"
        private const val KEY_DIAL_FAVS_FIRST = "dial_favs_first"
        private const val KEY_PARENTAL_PIN = "parental_pin"
        private const val KEY_HIDDEN_CATEGORIES = "hidden_categories"
        private const val KEY_AUDIO_BOOST_MB = "audio_boost_mb"
        private const val KEY_APP_LANGUAGE = "app_language"
        private const val KEY_LANG_FILTER = "selected_language_filter"
        private const val KEY_LAST_SYNC = "last_sync_ms"
        private const val KEY_LAST_EPG_SYNC = "last_epg_sync_ms"
        private const val KEY_LAST_HEALTH_SYNC = "last_health_sync_ms"
        private const val KEY_FAVORITES = "favorite_channels"
        private const val KEY_FAVORITES_ORDERED = "favorite_channels_ordered"
        private const val KEY_FAILURE_COUNTS = "channel_failure_counts"
    }
}
