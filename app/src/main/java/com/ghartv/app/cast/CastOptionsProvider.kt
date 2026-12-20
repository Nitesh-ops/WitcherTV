package com.ghartv.app.cast

import android.content.Context
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider

/**
 * Provides Google Cast configuration using the Default Media Receiver so any
 * Chromecast, Google TV, or Android TV (Mi TV, Sony, TCL, etc.) with Cast built-in
 * can receive WitcherTV live streams with zero extra receiver setup.
 *
 * Only instantiated when CastContext.getSharedInstance() is called, which is strictly
 * guarded to phones/tablets only (never called on Android TV).
 */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions {
        return CastOptions.Builder()
            .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
            .setStopReceiverApplicationWhenEndingSession(true)
            .build()
    }

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}
