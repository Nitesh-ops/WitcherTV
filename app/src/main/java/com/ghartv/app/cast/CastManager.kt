package com.ghartv.app.cast

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.mediarouter.app.MediaRouteButton
import com.ghartv.app.data.Channel
import com.ghartv.app.util.TvHomeChannels
import com.google.android.gms.cast.MediaError
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.images.WebImage

/**
 * Central manager for Chromecast / Google Cast support on Android phones and tablets.
 *
 * On Android TV devices (or leanback-only TV boxes without a touchscreen), every method
 * is a strict no-op: the Cast button stays hidden and CastContext is never initialized.
 */
object CastManager {

    interface Listener {
        fun onCastConnected(deviceName: String) {}
        fun onCastDisconnected() {}
        fun onCastMediaStateChanged(isPlaying: Boolean) {}
        fun onCastLoadFailed(message: String) {}
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<Listener>()

    private var castContext: CastContext? = null
    private var sessionListenerRegistered = false
    private var attachedMediaClient: RemoteMediaClient? = null
    private var currentCastChannelKey: String? = null
    private var castInitFailed = false
    private var lastKnownPlaying = false

    @Suppress("DEPRECATION")
    fun isTvDevice(context: Context): Boolean {
        if (TvHomeChannels.isAndroidTv(context)) return true
        val pm = context.packageManager
        return pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION) ||
            pm.hasSystemFeature("android.software.leanback_only") ||
            pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }

    fun isCastSupported(context: Context): Boolean {
        if (castInitFailed || isTvDevice(context)) return false
        return try {
            GoogleApiAvailability.getInstance()
                .isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
        } catch (_: Throwable) {
            false
        }
    }

    fun initialize(context: Context): Boolean {
        if (!isCastSupported(context)) return false
        castContext?.let { return true }
        return try {
            val ctx = CastContext.getSharedInstance(context.applicationContext)
            castContext = ctx
            registerSessionListener(ctx)
            attachRemoteMediaCallback(ctx.sessionManager.currentCastSession)
            true
        } catch (_: Throwable) {
            castInitFailed = true
            false
        }
    }

    /**
     * Attaches Google Cast routing to a MediaRouteButton on phones/tablets.
     * Strictly hides the button on Android TV or devices without Google Play Services.
     */
    fun setupCastButton(context: Context, button: MediaRouteButton) {
        if (!initialize(context)) {
            button.visibility = View.GONE
            return
        }
        try {
            CastButtonFactory.setUpMediaRouteButton(context, button)
            // Keep the Cast icon visible on phones/tablets so users can always open the device picker
            @Suppress("DEPRECATION")
            button.setAlwaysVisible(true)
            button.visibility = View.VISIBLE
        } catch (_: Throwable) {
            button.visibility = View.GONE
        }
    }

    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun isCasting(): Boolean {
        return try {
            castContext?.sessionManager?.currentCastSession?.isConnected == true
        } catch (_: Throwable) {
            false
        }
    }

    fun connectedDeviceName(): String? {
        return try {
            castContext?.sessionManager?.currentCastSession?.castDevice?.friendlyName
        } catch (_: Throwable) {
            null
        }
    }

    fun currentChannelKey(): String? = currentCastChannelKey

    fun isRemotePlaying(): Boolean {
        val client = currentMediaClient() ?: return lastKnownPlaying
        return client.isPlaying || client.isBuffering
    }

    fun loadChannel(context: Context, channel: Channel, forceReload: Boolean = false): Boolean {
        if (!isCasting()) return false
        if (!forceReload && currentCastChannelKey == channel.stableKey && isRemotePlaying()) {
            return true
        }
        val client = currentMediaClient() ?: return false

        val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_TV_SHOW).apply {
            putString(MediaMetadata.KEY_TITLE, channel.name)
            putString(
                MediaMetadata.KEY_SUBTITLE,
                "${channel.category.localizedName(context)} • ${channel.language}"
            )
            if (channel.logoUrl.startsWith("http", ignoreCase = true)) {
                try {
                    addImage(WebImage(Uri.parse(channel.logoUrl)))
                } catch (_: Throwable) {
                }
            }
        }

        val mimeType = detectMimeType(channel.streamUrl)
        val mediaInfo = MediaInfo.Builder(channel.streamUrl)
            .setStreamType(MediaInfo.STREAM_TYPE_LIVE)
            .setContentType(mimeType)
            .setMetadata(metadata)
            .build()

        val loadRequest = MediaLoadRequestData.Builder()
            .setMediaInfo(mediaInfo)
            .setAutoplay(true)
            .build()

        currentCastChannelKey = channel.stableKey
        lastKnownPlaying = true
        notifyMediaState(true)

        return try {
            client.load(loadRequest).setResultCallback { result ->
                if (!result.status.isSuccess) {
                    val detail = result.status.statusMessage
                        ?: result.mediaError?.detailedErrorCode?.let { "Error code $it" }
                        ?: "Stream could not play on TV"
                    notifyLoadFailed(detail)
                }
            }
            true
        } catch (t: Throwable) {
            notifyLoadFailed(t.message ?: "Failed to cast stream")
            false
        }
    }

    fun togglePlayPause() {
        val client = currentMediaClient() ?: return
        try {
            if (client.isPlaying || client.isBuffering) {
                client.pause()
            } else {
                client.play()
            }
        } catch (_: Throwable) {
        }
    }

    fun setMuted(muted: Boolean) {
        val session = castContext?.sessionManager?.currentCastSession ?: return
        try {
            session.isMute = muted
        } catch (_: Throwable) {
        }
    }

    fun stopCasting() {
        try {
            castContext?.sessionManager?.endCurrentSession(true)
        } catch (_: Throwable) {
        }
    }

    private fun currentMediaClient(): RemoteMediaClient? {
        val session = try {
            castContext?.sessionManager?.currentCastSession
        } catch (_: Throwable) {
            null
        } ?: return null
        return if (session.isConnected) session.remoteMediaClient else null
    }

    private fun detectMimeType(url: String): String {
        val clean = url.substringBefore('?').lowercase()
        return when {
            clean.endsWith(".mpd") -> "application/dash+xml"
            clean.endsWith(".mp4") -> "video/mp4"
            clean.endsWith(".webm") -> "video/webm"
            clean.endsWith(".ts") -> "video/mp2t"
            else -> "application/x-mpegURL"
        }
    }

    private fun registerSessionListener(ctx: CastContext) {
        if (sessionListenerRegistered) return
        sessionListenerRegistered = true
        ctx.sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
    }

    private fun attachRemoteMediaCallback(session: CastSession?) {
        attachedMediaClient?.unregisterCallback(mediaCallback)
        attachedMediaClient = null
        val client = session?.remoteMediaClient ?: return
        attachedMediaClient = client
        client.registerCallback(mediaCallback)
    }

    private val mediaCallback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() {
            val client = attachedMediaClient ?: return
            val state = client.playerState
            val playing = state == MediaStatus.PLAYER_STATE_PLAYING ||
                state == MediaStatus.PLAYER_STATE_BUFFERING ||
                state == MediaStatus.PLAYER_STATE_LOADING
            lastKnownPlaying = playing
            notifyMediaState(playing)

            if (state == MediaStatus.PLAYER_STATE_IDLE &&
                client.idleReason == MediaStatus.IDLE_REASON_ERROR
            ) {
                notifyLoadFailed("Cast receiver error")
            }
        }
    }

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) = Unit

        override fun onSessionStarted(session: CastSession, sessionId: String) {
            attachRemoteMediaCallback(session)
            notifyConnected(session.castDevice?.friendlyName ?: "TV")
        }

        override fun onSessionStartFailed(session: CastSession, error: Int) {
            currentCastChannelKey = null
            notifyLoadFailed("Cast connection failed (code $error)")
        }

        override fun onSessionEnding(session: CastSession) = Unit

        override fun onSessionEnded(session: CastSession, error: Int) {
            attachRemoteMediaCallback(null)
            currentCastChannelKey = null
            lastKnownPlaying = false
            notifyDisconnected()
        }

        override fun onSessionResuming(session: CastSession, sessionId: String) = Unit

        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            attachRemoteMediaCallback(session)
            notifyConnected(session.castDevice?.friendlyName ?: "TV")
        }

        override fun onSessionResumeFailed(session: CastSession, error: Int) {
            currentCastChannelKey = null
            notifyDisconnected()
        }

        override fun onSessionSuspended(session: CastSession, reason: Int) = Unit
    }

    private fun notifyConnected(deviceName: String) {
        mainHandler.post {
            listeners.toList().forEach { it.onCastConnected(deviceName) }
        }
    }

    private fun notifyDisconnected() {
        mainHandler.post {
            listeners.toList().forEach { it.onCastDisconnected() }
        }
    }

    private fun notifyMediaState(isPlaying: Boolean) {
        mainHandler.post {
            listeners.toList().forEach { it.onCastMediaStateChanged(isPlaying) }
        }
    }

    private fun notifyLoadFailed(reason: String) {
        mainHandler.post {
            // Suppress generic empty message
            val clean = if (reason == MediaError.DetailedErrorCode.MEDIA_UNKNOWN.toString()) {
                "Stream unsupported on TV"
            } else reason
            listeners.toList().forEach { it.onCastLoadFailed(clean) }
        }
    }
}
