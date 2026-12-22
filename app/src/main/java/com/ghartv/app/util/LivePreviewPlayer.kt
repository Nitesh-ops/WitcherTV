package com.ghartv.app.util

import android.app.Activity
import android.content.Context
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.ghartv.app.data.Channel
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Single shared muted ExoPlayer for rendering a live video preview directly
 * inside the currently focused channel card on the Home screen.
 * Safe for Mi TV 4A (1 GB RAM): at most ONE decoder is ever active, capped at 480p,
 * debounced so fast D-pad scrolling never wastes bandwidth or stutters.
 */
@UnstableApi
class LivePreviewPlayer(private val context: Context) {

    private val handler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var textureView: TextureView? = null
    private var activeContainer: FrameLayout? = null
    private var activeBadge: View? = null
    private var activeChannelKey: String? = null
    private var pendingRunnable: Runnable? = null
    private var lastVideoWidth = 0
    private var lastVideoHeight = 0

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val listener = object : Player.Listener {
        override fun onRenderedFirstFrame() {
            val container = activeContainer ?: return
            applyCenterCrop()
            container.animate().alpha(1f).setDuration(260L).start()
            activeBadge?.let { badge ->
                badge.alpha = 0f
                badge.visibility = View.VISIBLE
                badge.animate().alpha(1f).setDuration(260L).start()
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                lastVideoWidth = videoSize.width
                lastVideoHeight = videoSize.height
                applyCenterCrop()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // Gracefully fall back to the channel logo without disrupting navigation
            hideActivePreviewUi()
        }
    }

    fun schedulePreview(channel: Channel, container: FrameLayout, liveBadge: View) {
        if (activeChannelKey == channel.stableKey && activeContainer === container) return
        stop()

        activeChannelKey = channel.stableKey
        activeContainer = container
        activeBadge = liveBadge

        val runnable = Runnable {
            if (activeContainer !== container || activeChannelKey != channel.stableKey) return@Runnable
            startInternal(channel, container)
        }
        pendingRunnable = runnable
        handler.postDelayed(runnable, FOCUS_DEBOUNCE_MS)
    }

    fun clearIfMatches(container: FrameLayout) {
        if (activeContainer === container) {
            stop()
        }
    }

    fun stop() {
        pendingRunnable?.let { handler.removeCallbacks(it) }
        pendingRunnable = null
        hideActivePreviewUi()
        try {
            player?.playWhenReady = false
            player?.stop()
            player?.clearMediaItems()
            player?.clearVideoTextureView(textureView)
        } catch (_: Throwable) {
        }
        detachTextureView()
        activeContainer = null
        activeBadge = null
        activeChannelKey = null
        lastVideoWidth = 0
        lastVideoHeight = 0
    }

    fun release() {
        stop()
        try {
            player?.removeListener(listener)
            player?.release()
        } catch (_: Throwable) {
        }
        player = null
        textureView = null
    }

    private fun startInternal(channel: Channel, container: FrameLayout) {
        if (context is Activity && (context.isFinishing || context.isDestroyed)) {
            hideActivePreviewUi()
            return
        }
        val exo = ensurePlayer()
        val tv = textureView ?: TextureView(context).also { textureView = it }

        detachTextureView()
        container.addView(
            tv,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        container.alpha = 0f
        container.visibility = View.VISIBLE

        val ua = channel.userAgent?.takeIf { it.isNotBlank() } ?: DEFAULT_USER_AGENT
        val headers = HashMap<String, String>()
        channel.referrer?.takeIf { it.isNotBlank() }?.let { headers["Referer"] = it }

        val dsFactory = OkHttpDataSource.Factory(httpClient)
            .setUserAgent(ua)
            .setDefaultRequestProperties(headers)
        val itemBuilder = MediaItem.Builder().setUri(channel.streamUrl)
        if (channel.streamUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) {
            itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        val mediaSource = DefaultMediaSourceFactory(dsFactory)
            .createMediaSource(itemBuilder.build())

        try {
            exo.setVideoTextureView(tv)
            exo.setMediaSource(mediaSource)
            exo.prepare()
            exo.playWhenReady = true
        } catch (_: Throwable) {
            hideActivePreviewUi()
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val selector = DefaultTrackSelector(context).apply {
            setParameters(
                buildUponParameters()
                    .setMaxVideoSize(854, 480)
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            )
        }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(2_000, 6_000, 800, 1_500)
            .build()
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        return ExoPlayer.Builder(context)
            .setTrackSelector(selector)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttrs, false)
            .build()
            .also {
                it.volume = 0f
                it.addListener(listener)
                player = it
            }
    }

    private fun hideActivePreviewUi() {
        activeContainer?.let {
            it.animate().cancel()
            it.alpha = 0f
            it.visibility = View.GONE
        }
        activeBadge?.let {
            it.animate().cancel()
            it.visibility = View.GONE
        }
    }

    private fun detachTextureView() {
        val tv = textureView ?: return
        (tv.parent as? ViewGroup)?.removeView(tv)
    }

    private fun applyCenterCrop() {
        val tv = textureView ?: return
        val viewW = tv.width.toFloat()
        val viewH = tv.height.toFloat()
        if (viewW <= 0f || viewH <= 0f || lastVideoWidth <= 0 || lastVideoHeight <= 0) return

        val videoRatio = lastVideoWidth.toFloat() / lastVideoHeight.toFloat()
        val viewRatio = viewW / viewH
        val scaleX: Float
        val scaleY: Float
        if (videoRatio > viewRatio) {
            scaleX = videoRatio / viewRatio
            scaleY = 1f
        } else {
            scaleX = 1f
            scaleY = viewRatio / videoRatio
        }
        val matrix = Matrix()
        matrix.setScale(scaleX, scaleY, viewW / 2f, viewH / 2f)
        tv.setTransform(matrix)
    }

    companion object {
        private const val FOCUS_DEBOUNCE_MS = 650L
        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}
