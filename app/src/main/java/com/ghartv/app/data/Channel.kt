package com.ghartv.app.data

import android.content.Context
import androidx.annotation.StringRes
import com.ghartv.app.R

/**
 * Video quality cap selected by the user.
 * AUTO lets ExoPlayer adapt smoothly to current internet speed.
 */
enum class QualityMode(
    val id: String,
    @StringRes val labelRes: Int,
    @StringRes val shortLabelRes: Int?,
    val fixedShortLabel: String,
    val maxWidth: Int,
    val maxHeight: Int,
    @StringRes val descRes: Int
) {
    AUTO("auto", R.string.qual_auto_label, R.string.qual_auto_short, "AUTO", Int.MAX_VALUE, Int.MAX_VALUE, R.string.qual_auto_desc),
    HD_1080("1080p", R.string.qual_1080_label, null, "1080p", 1920, 1080, R.string.qual_1080_desc),
    HD_720("720p", R.string.qual_720_label, null, "720p", 1280, 720, R.string.qual_720_desc),
    SD_480("480p", R.string.qual_480_label, null, "480p", 854, 480, R.string.qual_480_desc);

    fun localizedLabel(context: Context): String = context.getString(labelRes)

    fun localizedShortLabel(context: Context): String =
        shortLabelRes?.let { context.getString(it) } ?: fixedShortLabel

    fun localizedDesc(context: Context): String = context.getString(descRes)

    companion object {
        fun fromId(id: String?): QualityMode {
            return entries.firstOrNull { it.id == id } ?: AUTO
        }
    }
}

/**
 * Player screen aspect ratio / resize mode.
 */
enum class AspectMode(
    val id: String,
    @StringRes val labelRes: Int
) {
    FIT("fit", R.string.aspect_fit),
    FILL("fill", R.string.aspect_fill),
    ZOOM("zoom", R.string.aspect_zoom);

    fun localizedLabel(context: Context): String = context.getString(labelRes)

    companion object {
        fun fromId(id: String?): AspectMode = entries.firstOrNull { it.id == id } ?: FIT
    }
}

/**
 * Parent-friendly Indian TV categories shown along the top strip.
 */
enum class ChannelCategory(
    val displayName: String,
    @StringRes val labelRes: Int,
    val hindiName: String
) {
    ALL("All", R.string.cat_all, "सभी"),
    FAVORITES("Favorites", R.string.cat_favorites, "पसंदीदा"),
    NEWS("News", R.string.cat_news, "समाचार"),
    SPORTS("Sports", R.string.cat_sports, "खेल"),
    MOVIES("Movies", R.string.cat_movies, "फ़िल्में"),
    ENTERTAINMENT("Entertainment", R.string.cat_entertainment, "मनोरंजन"),
    MUSIC("Music", R.string.cat_music, "संगीत"),
    DEVOTIONAL("Devotional", R.string.cat_devotional, "भक्ति"),
    KIDS("Kids", R.string.cat_kids, "बच्चे"),
    EDUCATION("Education", R.string.cat_education, "शिक्षा"),
    GENERAL("General", R.string.cat_general, "सामान्य"),
    OTHER("Other", R.string.cat_other, "अन्य");

    fun localizedName(context: Context): String = context.getString(labelRes)

    fun matchesSearch(queryLower: String): Boolean {
        return displayName.lowercase().contains(queryLower) ||
            hindiName.lowercase().contains(queryLower)
    }

    companion object {
        /** Categories that can be hidden via parental controls. */
        val hideableCategories: List<ChannelCategory> = entries.filter {
            it != ALL && it != FAVORITES
        }
    }
}

/**
 * Named M3U playlist profile (supports multiple playlists).
 */
data class PlaylistProfile(
    val id: String,
    val name: String,
    val url: String
)

/**
 * Lightweight Now / Next program info from XMLTV EPG feed.
 */
data class EpgProgram(
    val channelId: String,
    val title: String,
    val startMs: Long,
    val endMs: Long
)

data class NowNextEpg(
    val now: EpgProgram?,
    val next: EpgProgram?
)

data class Channel(
    val number: Int,
    val id: String,
    val name: String,
    val streamUrl: String,
    val logoUrl: String,
    val category: ChannelCategory,
    val rawGroup: String,
    val resolutionHint: String,
    val userAgent: String? = null,
    val referrer: String? = null,
    val isGeoBlocked: Boolean = false,
    val isNot24x7: Boolean = false,
    val language: String = "Other"
) {
    /** Stable key for Favorites, Recent, Failure tracking, and Last Watched persistence */
    val stableKey: String
        get() = if (id.isNotBlank()) id else streamUrl

    fun initials(): String {
        val cleaned = name.replace(Regex("[^A-Za-z0-9 ]"), " ").trim()
        val words = cleaned.split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            words.size >= 2 -> "${words[0].first()}${words[1].first()}".uppercase()
            words.size == 1 -> words[0].take(2).uppercase()
            else -> "TV"
        }
    }
}
