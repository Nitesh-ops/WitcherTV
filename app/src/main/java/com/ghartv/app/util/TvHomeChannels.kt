package com.ghartv.app.util

import android.annotation.SuppressLint
import android.app.UiModeManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import androidx.tvprovider.media.tv.Channel as TvChannel
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import com.ghartv.app.R
import com.ghartv.app.data.Channel
import com.ghartv.app.data.PrefsManager
import com.ghartv.app.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Publishes WitcherTV Favorites & Recently Watched directly onto the Android TV / Mi TV
 * home screen launcher (API 26+ TV devices only; complete no-op on phones).
 */
object TvHomeChannels {

    private const val PREF_NAME = "witcher_tv_home_channels"
    private const val KEY_CHANNEL_ID = "fav_channel_id"

    fun isAndroidTv(context: Context): Boolean {
        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        return uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }

    @SuppressLint("RestrictedApi")
    suspend fun syncFavoritesRow(
        context: Context,
        allChannels: List<Channel>,
        prefs: PrefsManager
    ) = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isAndroidTv(context)) return@withContext
        try {
            val resolver = context.contentResolver
            val sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            var tvChannelId = sp.getLong(KEY_CHANNEL_ID, -1L)

            val launchIntent = Intent(context, MainActivity::class.java)
            if (tvChannelId <= 0L) {
                val builder = TvChannel.Builder()
                    .setType(TvContractCompat.Channels.TYPE_PREVIEW)
                    .setDisplayName(context.getString(R.string.app_name))
                    .setAppLinkIntent(launchIntent)
                val uri = resolver.insert(TvContractCompat.Channels.CONTENT_URI, builder.build().toContentValues())
                tvChannelId = if (uri != null) ContentUris.parseId(uri) else -1L
                if (tvChannelId <= 0L) return@withContext
                sp.edit().putLong(KEY_CHANNEL_ID, tvChannelId).apply()
                TvContractCompat.requestChannelBrowsable(context, tvChannelId)
            }

            // Build top 12 programs: Favorites first, then Recently Watched
            val byKey = allChannels.associateBy { it.stableKey }
            val orderedKeys = (prefs.getOrderedFavorites() + prefs.getRecentChannelKeys()).distinct()
            val featured = orderedKeys.mapNotNull { byKey[it] }.take(12)

            resolver.delete(
                TvContractCompat.buildPreviewProgramsUriForChannel(tvChannelId),
                null,
                null
            )

            for (ch in featured) {
                val deepIntent = Intent(context, MainActivity::class.java).apply {
                    putExtra(EXTRA_CHANNEL_KEY, ch.stableKey)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                val progBuilder = PreviewProgram.Builder()
                    .setChannelId(tvChannelId)
                    .setType(TvContractCompat.PreviewPrograms.TYPE_CHANNEL)
                    .setTitle(ch.name)
                    .setDescription("${ch.category.localizedName(context)} • ${ch.language}")
                    .setIntent(deepIntent)
                    .setLive(true)
                    .setInternalProviderId(ch.stableKey)
                if (ch.logoUrl.startsWith("http")) {
                    progBuilder.setPosterArtUri(Uri.parse(ch.logoUrl))
                }
                resolver.insert(TvContractCompat.PreviewPrograms.CONTENT_URI, progBuilder.build().toContentValues())
            }
        } catch (_: Throwable) {
            // Safe no-op on custom launchers or OEM TVs that restrict preview channels
        }
    }

    const val EXTRA_CHANNEL_KEY = "extra_tv_channel_key"
}
