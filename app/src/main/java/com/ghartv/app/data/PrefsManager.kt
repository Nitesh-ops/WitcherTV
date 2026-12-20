package com.ghartv.app.data

import android.content.Context
import android.content.SharedPreferences

class PrefsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("ghar_tv_prefs", Context.MODE_PRIVATE)

    var qualityMode: QualityMode
        get() = QualityMode.fromId(prefs.getString(KEY_QUALITY, QualityMode.AUTO.id))
        set(value) = prefs.edit().putString(KEY_QUALITY, value.id).apply()

    var playlistUrl: String
        get() = prefs.getString(KEY_PLAYLIST_URL, DEFAULT_PLAYLIST_URL)
            ?.trim()
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?: DEFAULT_PLAYLIST_URL
        set(value) = prefs.edit().putString(KEY_PLAYLIST_URL, value.trim()).apply()

    var updateManifestUrl: String
        get() = prefs.getString(KEY_UPDATE_URL, DEFAULT_UPDATE_URL)
            ?.trim()
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?: DEFAULT_UPDATE_URL
        set(value) = prefs.edit().putString(KEY_UPDATE_URL, value.trim()).apply()

    var lastChannelKey: String?
        get() = prefs.getString(KEY_LAST_CHANNEL, null)
        set(value) = prefs.edit().putString(KEY_LAST_CHANNEL, value).apply()

    var autoPlayLastChannel: Boolean
        get() = prefs.getBoolean(KEY_AUTO_PLAY_LAST, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_PLAY_LAST, value).apply()

    /** Audio loudness boost in millibels (0 = off, 300 = +3dB, 600 = +6dB, 900 = +9dB, 1200 = +12dB) */
    var audioBoostMb: Int
        get() = prefs.getInt(KEY_AUDIO_BOOST_MB, 600)
        set(value) = prefs.edit().putInt(KEY_AUDIO_BOOST_MB, value.coerceIn(0, 1200)).apply()

    /** UI language: "en" (English) or "hi" (Hindi) */
    var appLanguage: String
        get() = prefs.getString(KEY_APP_LANGUAGE, "en")?.takeIf { it == "en" || it == "hi" } ?: "en"
        set(value) = prefs.edit().putString(KEY_APP_LANGUAGE, if (value == "hi") "hi" else "en").apply()

    var lastSyncTimeMs: Long
        get() = prefs.getLong(KEY_LAST_SYNC, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_SYNC, value).apply()

    fun getFavorites(): Set<String> {
        return prefs.getStringSet(KEY_FAVORITES, emptySet())?.toSet() ?: emptySet()
    }

    fun isFavorite(channelKey: String): Boolean {
        return prefs.getStringSet(KEY_FAVORITES, emptySet())?.contains(channelKey) == true
    }

    fun toggleFavorite(channelKey: String): Boolean {
        val current = HashSet(prefs.getStringSet(KEY_FAVORITES, emptySet()) ?: emptySet())
        val added = if (current.contains(channelKey)) {
            current.remove(channelKey)
            false
        } else {
            current.add(channelKey)
            true
        }
        prefs.edit().putStringSet(KEY_FAVORITES, current).apply()
        return added
    }

    fun clearFavorites() {
        prefs.edit().remove(KEY_FAVORITES).apply()
    }

    companion object {
        const val DEFAULT_PLAYLIST_URL = "https://iptv-org.github.io/iptv/countries/in.m3u"
        const val DEFAULT_UPDATE_URL = "https://raw.githubusercontent.com/Nitesh-ops/WitcherTV/main/update.json"

        private const val KEY_QUALITY = "quality_mode"
        private const val KEY_PLAYLIST_URL = "playlist_url"
        private const val KEY_UPDATE_URL = "update_manifest_url"
        private const val KEY_LAST_CHANNEL = "last_channel_key"
        private const val KEY_AUTO_PLAY_LAST = "auto_play_last"
        private const val KEY_AUDIO_BOOST_MB = "audio_boost_mb"
        private const val KEY_APP_LANGUAGE = "app_language"
        private const val KEY_LAST_SYNC = "last_sync_ms"
        private const val KEY_FAVORITES = "favorite_channels"
    }
}
