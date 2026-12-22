package com.ghartv.app.ui

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.TextWatcher
import android.util.Rational
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import com.ghartv.app.R
import com.ghartv.app.cast.CastManager
import com.ghartv.app.data.AspectMode
import com.ghartv.app.data.Channel
import com.ghartv.app.data.ChannelRepository
import com.ghartv.app.data.EpgRepository
import com.ghartv.app.data.HealthRepository
import com.ghartv.app.data.PrefsManager
import com.ghartv.app.data.QualityMode
import com.ghartv.app.databinding.ActivityPlayerBinding
import com.ghartv.app.util.BrandText
import com.ghartv.app.util.LocaleHelper
import com.ghartv.app.util.NetworkHelper
import com.ghartv.app.util.SoundEffects
import com.ghartv.app.util.LogoLoader
import com.ghartv.app.util.TimeFormat
import com.ghartv.app.util.TvHomeChannels
import com.ghartv.app.util.VoiceAction
import com.ghartv.app.util.VoiceQueryMatcher
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlayerBinding
    private lateinit var prefs: PrefsManager
    private lateinit var quickAdapter: QuickChannelAdapter
    private lateinit var audioManager: AudioManager
    private lateinit var offlineController: OfflineOverlayController
    private lateinit var networkMonitor: NetworkHelper.Monitor
    private var castGlowAnimator: ObjectAnimator? = null

    private var player: ExoPlayer? = null
    private var trackSelector: DefaultTrackSelector? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null

    private var playlist: List<Channel> = emptyList()
    private var currentIndex: Int = 0
    private var isMuted: Boolean = false
    private var autoRetriedForCurrent: Boolean = false
    private var triedBackupKeys: MutableSet<String> = HashSet()
    private var useAlternateUserAgent: Boolean = false
    private var detectedHeight: Int = 0
    private var autoSkipAttempts: Int = 0
    private var lastZapDirection: Int = 1
    private var networkLostDuringPlayback: Boolean = false

    // Sleep timer state
    private var sleepEndTimeMs: Long = 0L
    private var sleepOneMinWarned: Boolean = false

    // Touch gesture & phone lock state
    private val isTvDevice: Boolean by lazy { CastManager.isTvDevice(this) }
    private var isTouchLocked: Boolean = false
    private var lastLockedBackMs: Long = 0L
    private var gestureStartX: Float = 0f
    private var gestureStartY: Float = 0f
    private var gestureMode: Int = GESTURE_NONE
    private var gestureStartVolume: Int = 0
    private var gestureStartBrightness: Float = 0.5f

    private val handler = Handler(Looper.getMainLooper())
    private var retryRunnable: Runnable? = null
    private val hideOsdRunnable = Runnable { hideOsd() }
    private val hideUnlockRunnable = Runnable { binding.phoneUnlockOverlay.visibility = View.GONE }
    private val hideZapRunnable = Runnable { binding.zapBanner.visibility = View.GONE }
    private val hideGestureHudRunnable = Runnable { binding.tvGestureHud.visibility = View.GONE }
    private val clockRunnable = object : Runnable {
        override fun run() {
            binding.tvPlayerClock.text = TimeFormat.nowTime()
            updateSleepUi()
            handler.postDelayed(this, 15_000L)
        }
    }

    private val sleepTickRunnable = object : Runnable {
        override fun run() {
            if (sleepEndTimeMs <= 0L) return
            val remainingMs = sleepEndTimeMs - System.currentTimeMillis()
            if (remainingMs <= 0L) {
                sleepEndTimeMs = 0L
                updateSleepUi()
                Toast.makeText(
                    this@PlayerActivity,
                    getString(R.string.toast_sleep_finished),
                    Toast.LENGTH_LONG
                ).show()
                player?.pause()
                finish()
                return
            }
            if (!sleepOneMinWarned && remainingMs <= 60_000L) {
                sleepOneMinWarned = true
                Toast.makeText(
                    this@PlayerActivity,
                    getString(R.string.toast_sleep_one_min),
                    Toast.LENGTH_LONG
                ).show()
            }
            updateSleepUi()
            handler.postDelayed(this, 10_000L)
        }
    }

    private val statsTickRunnable = object : Runnable {
        override fun run() {
            if (!prefs.showStatsOverlay || isFinishing || isDestroyed) {
                binding.tvStatsOverlay.visibility = View.GONE
                return
            }
            updateStatsOverlay()
            handler.postDelayed(this, 1_000L)
        }
    }

    private val numberBuffer = StringBuilder()
    private val numberTuneRunnable = Runnable {
        val targetNum = numberBuffer.toString().toIntOrNull()
        numberBuffer.clear()
        binding.tvNumberEntry.visibility = View.GONE
        if (targetNum != null) {
            tuneByChannelNumber(targetNum)
        }
    }

    private val castListener = object : CastManager.Listener {
        override fun onCastConnected(deviceName: String) {
            if (isFinishing || isDestroyed) return
            cancelPendingRetry()
            releasePlayer()
            binding.loadingOverlay.visibility = View.GONE
            binding.errorOverlay.visibility = View.GONE
            updateCastOverlay()
            CastManager.loadChannel(this@PlayerActivity, currentChannel(), forceReload = true)
            Toast.makeText(
                this@PlayerActivity,
                getString(R.string.cast_connected, deviceName),
                Toast.LENGTH_SHORT
            ).show()
        }

        override fun onCastDisconnected() {
            if (isFinishing || isDestroyed) return
            stopCastGlow()
            binding.castOverlay.visibility = View.GONE
            Toast.makeText(
                this@PlayerActivity,
                getString(R.string.cast_disconnected),
                Toast.LENGTH_SHORT
            ).show()
            if (offlineController.isVisible) return
            if (player == null && playlist.isNotEmpty()) {
                initPlayer()
                playChannel(currentIndex, showZap = false)
            }
        }

        override fun onCastMediaStateChanged(isPlaying: Boolean) {
            if (isFinishing || isDestroyed) return
            updateCastOverlayState(isPlaying)
        }

        override fun onCastLoadFailed(message: String) {
            if (isFinishing || isDestroyed) return
            Toast.makeText(
                this@PlayerActivity,
                getString(R.string.cast_load_failed, message),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            openVoiceDialog()
        } else {
            launchSystemVoiceIntent(if (prefs.appLanguage == LocaleHelper.LANG_HINDI) "hi-IN" else "en-IN")
        }
    }

    private val voiceIntentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrBlank()) {
                handleVoiceQuery(spoken)
            }
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        LocaleHelper.applyLocale(this)
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemUi()

        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        BrandText.apply(binding.tvCastFooterBrand)

        prefs = PrefsManager(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        offlineController = OfflineOverlayController(
            context = this,
            scope = lifecycleScope,
            root = binding.noInternetInclude.noInternetOverlay,
            onBackOnline = { handleInternetRestored() }
        )
        networkMonitor = NetworkHelper.Monitor(this) { isConnected ->
            if (!isConnected) {
                lifecycleScope.launch {
                    val reachable = NetworkHelper.checkInternetReachable(this@PlayerActivity)
                    if (!reachable && !isFinishing && !isDestroyed) {
                        handleInternetLost()
                    }
                }
            } else if (offlineController.isVisible || networkLostDuringPlayback) {
                handleInternetRestored()
            }
        }

        playlist = activePlaylist.ifEmpty { ChannelRepository.getCurrentChannels() }
        if (playlist.isEmpty()) {
            finish()
            return
        }

        currentIndex = intent.getIntExtra(EXTRA_INDEX, 0).coerceIn(0, playlist.lastIndex)
        val listTitle = intent.getStringExtra(EXTRA_LIST_TITLE) ?: getString(R.string.btn_channels)
        binding.tvDrawerTitle.text = getString(R.string.drawer_title_count, listTitle, playlist.size)

        setupDrawer()
        setupControls()
        setupPhoneControls()
        setupCastControls()
        setupTouchGestures()
        setupQualityOptions()
        setupSleepOptions()
        if (!NetworkHelper.isOnline(this)) {
            lifecycleScope.launch {
                val reachable = NetworkHelper.checkInternetReachable(this@PlayerActivity)
                if (isFinishing || isDestroyed) return@launch
                if (!reachable) {
                    handleInternetLost(immediate = true)
                } else {
                    if (!CastManager.isCasting()) initPlayer()
                    applyAspectMode(prefs.aspectMode, showToast = false)
                    playChannel(currentIndex, showZap = false)
                }
            }
        } else {
            if (!CastManager.isCasting()) {
                initPlayer()
            }
            applyAspectMode(prefs.aspectMode, showToast = false)
            playChannel(currentIndex, showZap = false)
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemUi()
        handler.post(clockRunnable)
        CastManager.addListener(castListener)
        networkMonitor.start()
        if (prefs.showStatsOverlay) {
            handler.removeCallbacks(statsTickRunnable)
            handler.post(statsTickRunnable)
        }
        if (sleepEndTimeMs > 0L) {
            handler.removeCallbacks(sleepTickRunnable)
            handler.post(sleepTickRunnable)
        }
        if (!NetworkHelper.isOnline(this)) {
            lifecycleScope.launch {
                val reachable = NetworkHelper.checkInternetReachable(this@PlayerActivity)
                if (!reachable && !isFinishing && !isDestroyed) {
                    handleInternetLost()
                }
            }
            return
        }
        if (offlineController.isVisible) {
            handleInternetRestored()
            return
        }
        if (CastManager.isCasting()) {
            if (player != null) releasePlayer()
            binding.loadingOverlay.visibility = View.GONE
            binding.errorOverlay.visibility = View.GONE
            updateCastOverlay()
            if (CastManager.currentChannelKey() != currentChannel().stableKey) {
                CastManager.loadChannel(this, currentChannel())
            }
        } else {
            stopCastGlow()
            binding.castOverlay.visibility = View.GONE
            if (player == null && playlist.isNotEmpty()) {
                initPlayer()
                playChannel(currentIndex, showZap = false)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        CastManager.removeListener(castListener)
        stopCastGlow()
        handler.removeCallbacks(clockRunnable)
        handler.removeCallbacks(hideOsdRunnable)
        handler.removeCallbacks(hideUnlockRunnable)
        handler.removeCallbacks(drawerPreviewRunnable)
        handler.removeCallbacks(hideZapRunnable)
        handler.removeCallbacks(hideGestureHudRunnable)
        handler.removeCallbacks(numberTuneRunnable)
        handler.removeCallbacks(statsTickRunnable)
        handler.removeCallbacks(sleepTickRunnable)
        cancelPendingRetry()
        networkMonitor.stop()

        val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode
        if (!inPip) {
            releasePlayer()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopCastGlow()
        offlineController.release()
    }

    override fun onStop() {
        super.onStop()
        // If user dismissed PiP window, release resources cleanly
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode) {
            releasePlayer()
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (prefs.enablePipOnLeave &&
            !isTvDevice &&
            !CastManager.isCasting() &&
            player?.isPlaying == true
        ) {
            enterPipMode(showErrorIfUnsupported = false)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        hideSystemUi()
        if (!isTvDevice) {
            updatePhoneResponsiveLayout(newConfig.orientation)
        }
        binding.playerView.resizeMode = when (prefs.aspectMode) {
            AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            AspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            hideOsd()
            closeAllSidePanels()
            handler.removeCallbacks(hideUnlockRunnable)
            binding.phoneUnlockOverlay.visibility = View.GONE
            binding.zapBanner.visibility = View.GONE
            binding.tvStatsOverlay.visibility = View.GONE
            binding.tvGestureHud.visibility = View.GONE
        } else {
            hideSystemUi()
            if (prefs.showStatsOverlay) handler.post(statsTickRunnable)
        }
    }

    private fun enterPipMode(showErrorIfUnsupported: Boolean) {
        if (CastManager.isCasting()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            try {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
                return
            } catch (_: Throwable) {
            }
        }
        if (showErrorIfUnsupported) {
            Toast.makeText(this, getString(R.string.toast_pip_unavailable), Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleInternetLost(immediate: Boolean = false) {
        if (isFinishing || isDestroyed) return
        networkLostDuringPlayback = true
        cancelPendingRetry()
        stopCastGlow()
        hideOsd()
        closeAllSidePanels()
        binding.zapBanner.visibility = View.GONE
        binding.loadingOverlay.visibility = View.GONE
        binding.errorOverlay.visibility = View.GONE
        player?.pause()
        if (immediate) {
            offlineController.showImmediate()
        } else {
            offlineController.show()
        }
    }

    private fun handleInternetRestored() {
        if (isFinishing || isDestroyed) return
        networkLostDuringPlayback = false
        offlineController.hide()
        Toast.makeText(
            this,
            getString(R.string.network_restored),
            Toast.LENGTH_SHORT
        ).show()
        if (CastManager.isCasting()) {
            updateCastOverlay()
            CastManager.loadChannel(this, currentChannel(), forceReload = true)
        } else {
            if (player == null && playlist.isNotEmpty()) {
                initPlayer()
                applyAspectMode(prefs.aspectMode, showToast = false)
            }
            if (playlist.isNotEmpty()) {
                playChannel(currentIndex, showZap = false)
            }
        }
    }

    private fun cancelPendingRetry() {
        retryRunnable?.let { handler.removeCallbacks(it) }
        retryRunnable = null
    }

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )
    }

    private fun initPlayer() {
        val selector = DefaultTrackSelector(this)
        trackSelector = selector

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(12_000, 35_000, 2_000, 4_000)
            .build()

        val exo = ExoPlayer.Builder(this)
            .setTrackSelector(selector)
            .setLoadControl(loadControl)
            .build()

        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_BUFFERING -> {
                        binding.loadingOverlay.visibility = View.VISIBLE
                        binding.tvLoadingText.text = getString(R.string.buffering_named, currentChannel().name)
                        binding.errorOverlay.visibility = View.GONE
                    }
                    Player.STATE_READY -> {
                        binding.loadingOverlay.visibility = View.GONE
                        binding.errorOverlay.visibility = View.GONE
                        autoRetriedForCurrent = false
                        autoSkipAttempts = 0
                        networkLostDuringPlayback = false
                        prefs.recordSuccess(currentChannel().stableKey)
                        HealthRepository.markAlive(prefs, currentChannel().streamUrl)
                        updateQualityLabels()
                    }
                    Player.STATE_ENDED -> {
                        if (!autoRetriedForCurrent) {
                            autoRetriedForCurrent = true
                            playChannel(currentIndex, showZap = false, resetRetry = false)
                        } else {
                            handleStreamFailed(getString(R.string.error_ended))
                        }
                    }
                    Player.STATE_IDLE -> Unit
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.height > 0) {
                    detectedHeight = videoSize.height
                    updateQualityLabels()
                }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                attachLoudnessEnhancer(audioSessionId)
            }

            override fun onPlayerError(error: PlaybackException) {
                val isNetError =
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT

                if (isNetError && !NetworkHelper.isOnline(this@PlayerActivity)) {
                    lifecycleScope.launch {
                        val reachable = NetworkHelper.checkInternetReachable(this@PlayerActivity)
                        if (isFinishing || isDestroyed) return@launch
                        if (!reachable) {
                            handleInternetLost()
                        } else {
                            handleStreamFailed(getString(R.string.error_network))
                        }
                    }
                    return
                }

                val backup = findUntriedSiblingBackup(currentChannel())
                val isHttpDead = error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS

                if ((isHttpDead || autoRetriedForCurrent) && backup != null) {
                    triedBackupKeys.add(currentChannel().streamUrl)
                    triedBackupKeys.add(backup.streamUrl)
                    autoRetriedForCurrent = true
                    useAlternateUserAgent = false

                    val backupIdx = playlist.indexOfFirst { it.streamUrl == backup.streamUrl }
                    Toast.makeText(
                        this@PlayerActivity,
                        getString(R.string.toast_switched_backup, backup.name),
                        Toast.LENGTH_SHORT
                    ).show()
                    if (backupIdx >= 0) {
                        playChannel(backupIdx, showZap = true, resetRetry = false, isBackupSwitch = true)
                    } else {
                        updateOsdInfo(backup)
                        showZapBanner(backup)
                        playChannelDirect(backup)
                    }
                    return
                }

                if (!autoRetriedForCurrent) {
                    autoRetriedForCurrent = true
                    useAlternateUserAgent = true
                    binding.loadingOverlay.visibility = View.VISIBLE
                    binding.tvLoadingText.text = getString(R.string.reconnecting)
                    cancelPendingRetry()
                    val task = Runnable {
                        retryRunnable = null
                        if (!isFinishing && !isDestroyed && player != null) {
                            playChannel(currentIndex, showZap = false, resetRetry = false, isBackupSwitch = true)
                        }
                    }
                    retryRunnable = task
                    handler.postDelayed(task, 700L)
                } else {
                    val reason = when (error.errorCode) {
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                            getString(R.string.error_network)
                        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                            getString(R.string.error_http)
                        else -> getString(R.string.channel_error_hint)
                    }
                    handleStreamFailed(reason)
                }
            }
        })

        player = exo
        binding.playerView.player = exo
        applyQualityMode(prefs.qualityMode, showToast = false)
        attachLoudnessEnhancer(exo.audioSessionId)
        updateBoostButtonLabel()
    }

    private fun handleStreamFailed(reason: String) {
        val failedCh = currentChannel()
        prefs.recordFailure(failedCh.stableKey)

        if (prefs.autoSkipOffline && autoSkipAttempts < MAX_AUTO_SKIP_ATTEMPTS && playlist.size > 1) {
            autoSkipAttempts++
            val nextIdx = findNextHealthyIndex(currentIndex, lastZapDirection)
            Toast.makeText(
                this,
                getString(R.string.toast_auto_skipping, failedCh.name),
                Toast.LENGTH_SHORT
            ).show()
            playChannel(nextIdx, showZap = true, resetRetry = true)
            return
        }
        autoSkipAttempts = 0
        showError(reason)
    }

    private fun findNextHealthyIndex(fromIdx: Int, direction: Int): Int {
        val dir = if (direction >= 0) 1 else -1
        for (step in 1..playlist.size) {
            val candidateIdx = ((fromIdx + step * dir) % playlist.size + playlist.size) % playlist.size
            if (!HealthRepository.isKnownDead(prefs, playlist[candidateIdx])) {
                return candidateIdx
            }
        }
        Toast.makeText(this, getString(R.string.toast_all_offline), Toast.LENGTH_SHORT).show()
        return ((fromIdx + dir) % playlist.size + playlist.size) % playlist.size
    }

    private fun attachLoudnessEnhancer(sessionId: Int) {
        releaseLoudnessEnhancer()
        if (sessionId == C.AUDIO_SESSION_ID_UNSET) return
        try {
            val enhancer = LoudnessEnhancer(sessionId)
            val gainMb = prefs.audioBoostMb
            enhancer.setTargetGain(gainMb)
            enhancer.enabled = gainMb > 0
            loudnessEnhancer = enhancer
        } catch (_: Throwable) {
        }
    }

    private fun releaseLoudnessEnhancer() {
        try {
            loudnessEnhancer?.release()
        } catch (_: Throwable) {
        }
        loudnessEnhancer = null
    }

    private fun updateBoostButtonLabel() {
        val db = prefs.audioBoostMb / 100
        binding.btnAudioBoost.text = if (db <= 0) {
            getString(R.string.btn_boost_off)
        } else {
            getString(R.string.btn_boost_db, db)
        }
    }

    private fun releasePlayer() {
        releaseLoudnessEnhancer()
        binding.playerView.player = null
        player?.release()
        player = null
        trackSelector = null
    }

    private fun currentChannel(): Channel = playlist[currentIndex.coerceIn(0, playlist.lastIndex)]

    private fun normalizeChannelBaseName(name: String): String {
        return name.lowercase()
            .replace(Regex("""\b(hd|sd|uhd|fhd|4k|plus|live|backup|alt)\b"""), " ")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }

    private fun findUntriedSiblingBackup(current: Channel): Channel? {
        val base = normalizeChannelBaseName(current.name)
        if (base.length < 3) return null
        val pool = ChannelRepository.getCurrentChannels().ifEmpty { playlist }
        return pool.firstOrNull { candidate ->
            candidate.streamUrl != current.streamUrl &&
                !triedBackupKeys.contains(candidate.streamUrl) &&
                normalizeChannelBaseName(candidate.name) == base
        }
    }

    private fun playChannel(
        index: Int,
        showZap: Boolean,
        resetRetry: Boolean = true,
        isBackupSwitch: Boolean = false
    ) {
        if (playlist.isEmpty()) return
        cancelPendingRetry()
        val wrapped = ((index % playlist.size) + playlist.size) % playlist.size
        if (wrapped != currentIndex) {
            lastZapDirection = if (index >= currentIndex) 1 else -1
        }
        currentIndex = wrapped
        val ch = currentChannel()
        prefs.recordWatched(ch.stableKey)
        detectedHeight = 0
        if (resetRetry) {
            autoRetriedForCurrent = false
            useAlternateUserAgent = false
        }
        if (!isBackupSwitch) {
            triedBackupKeys.clear()
        }

        binding.errorOverlay.visibility = View.GONE
        if (CastManager.isCasting()) {
            binding.loadingOverlay.visibility = View.GONE
        } else {
            binding.loadingOverlay.visibility = View.VISIBLE
            binding.tvLoadingText.text = getString(R.string.loading_named, ch.name)
        }

        updateOsdInfo(ch)
        quickAdapter.updateState(currentIndex, prefs.getOrderedFavorites())

        if (showZap) {
            showZapBanner(ch)
        }

        playChannelDirect(ch)
    }

    private fun recallPreviousChannel() {
        val prevKey = prefs.previousChannelKey
        if (prevKey.isNullOrBlank()) {
            Toast.makeText(this, getString(R.string.toast_no_prev_channel), Toast.LENGTH_SHORT).show()
            return
        }
        val idxInPlaylist = playlist.indexOfFirst { it.stableKey == prevKey }
        if (idxInPlaylist >= 0) {
            playChannel(idxInPlaylist, showZap = true)
            return
        }
        val all = ChannelRepository.getCurrentChannels()
        val allIdx = all.indexOfFirst { it.stableKey == prevKey }
        if (allIdx >= 0) {
            playlist = all
            playChannel(allIdx, showZap = true)
        } else {
            Toast.makeText(this, getString(R.string.toast_no_prev_channel), Toast.LENGTH_SHORT).show()
        }
    }

    private fun playChannelDirect(ch: Channel) {
        if (CastManager.isCasting()) {
            binding.loadingOverlay.visibility = View.GONE
            binding.errorOverlay.visibility = View.GONE
            updateCastOverlay()
            CastManager.loadChannel(this, ch, forceReload = true)
            return
        }
        val exo = player ?: return

        val headers = HashMap<String, String>()
        headers["Accept"] = "*/*"
        if (!ch.referrer.isNullOrBlank()) {
            headers["Referer"] = ch.referrer
        }
        val chromeUa =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        val userAgent = if (useAlternateUserAgent) {
            chromeUa
        } else {
            ch.userAgent?.takeIf { it.isNotBlank() } ?: chromeUa
        }

        val dsFactory = OkHttpDataSource.Factory(sharedHttpClient)
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(headers)

        val mediaSourceFactory = DefaultMediaSourceFactory(dsFactory)
        val itemBuilder = MediaItem.Builder().setUri(ch.streamUrl)
        if (ch.streamUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) {
            itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        val mediaSource = mediaSourceFactory.createMediaSource(itemBuilder.build())

        exo.setMediaSource(mediaSource)
        exo.volume = if (isMuted) 0f else 1f
        exo.playWhenReady = true
        exo.prepare()
    }

    private fun showError(detail: String) {
        binding.loadingOverlay.visibility = View.GONE
        binding.errorOverlay.visibility = View.VISIBLE
        binding.tvErrorTitle.text = getString(R.string.channel_unavailable_named, currentChannel().name)
        binding.tvErrorDetail.text = detail
        binding.btnErrorRetry.requestFocus()
    }

    private fun applyQualityMode(mode: QualityMode, showToast: Boolean) {
        prefs.qualityMode = mode
        val selector = trackSelector ?: return

        val paramsBuilder: TrackSelectionParameters.Builder = selector.buildUponParameters()
        if (mode == QualityMode.AUTO) {
            paramsBuilder
                .clearVideoSizeConstraints()
                .setForceHighestSupportedBitrate(false)
        } else {
            paramsBuilder
                .setMaxVideoSize(mode.maxWidth, mode.maxHeight)
                .setForceHighestSupportedBitrate(false)
        }
        selector.setParameters(paramsBuilder.build())

        updateQualityLabels()
        setupQualityOptions()

        if (showToast) {
            Toast.makeText(
                this,
                getString(R.string.toast_quality_set, mode.localizedLabel(this)),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun applyAspectMode(mode: AspectMode, showToast: Boolean) {
        prefs.aspectMode = mode
        binding.playerView.resizeMode = when (mode) {
            AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            AspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        }
        binding.tvAspectBtnLabel.text = getString(R.string.btn_aspect, mode.localizedLabel(this))
        binding.tvPhoneFitLabel.text = mode.localizedLabel(this).uppercase()
        if (showToast) {
            Toast.makeText(
                this,
                getString(R.string.toast_aspect_set, mode.localizedLabel(this)),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun updateStatsOverlay() {
        val exo = player ?: return
        val videoFmt = exo.videoFormat
        val audioFmt = exo.audioFormat
        val res = if (videoFmt != null && videoFmt.height > 0) {
            "${videoFmt.width}x${videoFmt.height}"
        } else "—"
        val bitrateKbps = if ((videoFmt?.bitrate ?: -1) > 0) "${videoFmt!!.bitrate / 1000} kbps" else "—"
        val vCodec = videoFmt?.sampleMimeType?.substringAfter('/') ?: "—"
        val aCodec = audioFmt?.sampleMimeType?.substringAfter('/') ?: "—"
        val bufMs = (exo.bufferedPosition - exo.currentPosition).coerceAtLeast(0L)
        val dropped = exo.videoDecoderCounters?.droppedBufferCount ?: 0
        val boostDb = prefs.audioBoostMb / 100
        val fails = prefs.getFailureCount(currentChannel().stableKey)

        binding.tvStatsOverlay.visibility = View.VISIBLE
        binding.tvStatsOverlay.text =
            "RES: $res  BIT: $bitrateKbps\n" +
            "V: $vCodec  A: $aCodec\n" +
            "BUF: ${bufMs}ms  DROP: $dropped\n" +
            "BOOST: +${boostDb}dB  ERR: $fails"
    }

    private fun updateQualityLabels() {
        val mode = prefs.qualityMode
        val shortMode = mode.localizedShortLabel(this)
        val actualText = when {
            detectedHeight >= 1000 -> "1080p"
            detectedHeight >= 680 -> "720p"
            detectedHeight >= 420 -> "480p"
            detectedHeight > 0 -> "${detectedHeight}p"
            else -> ""
        }

        val badgeText = if (mode == QualityMode.AUTO && actualText.isNotEmpty()) {
            "$shortMode • $actualText"
        } else {
            shortMode
        }
        binding.tvOsdQualityBadge.text = badgeText
        binding.tvQualityBtnLabel.text = getString(R.string.quality_button, shortMode)

        val streamInfo = if (actualText.isNotEmpty()) {
            getString(R.string.quality_now_playing, actualText, shortMode)
        } else {
            getString(R.string.quality_mode_only, mode.localizedLabel(this))
        }
        binding.tvQualityCurrentStream.text = streamInfo

        val ch = currentChannel()
        val playingPart = if (actualText.isNotEmpty()) getString(R.string.playing_part, actualText) else ""
        binding.tvOsdChannelMeta.text = "${ch.category.localizedName(this)} • ${ch.language}$playingPart"
    }

    private fun updateOsdInfo(ch: Channel) {
        binding.tvOsdChannelName.text = "${ch.number.toString().padStart(2, '0')}  ${ch.name}"
        LogoLoader.load(ch, binding.ivOsdLogo, binding.tvOsdLogoFallback)
        updateFavoriteButton(ch)
        updateQualityLabels()
        updateSleepUi()

        val epg = EpgRepository.getNowNext(ch)
        val epgText = buildString {
            if (epg.now != null) append(getString(R.string.epg_now, epg.now.title))
            if (epg.next != null) {
                if (isNotEmpty()) append("   •   ")
                append(getString(R.string.epg_next, epg.next.title))
            }
        }
        if (epgText.isNotEmpty()) {
            binding.tvOsdEpg.text = epgText
            binding.tvOsdEpg.visibility = View.VISIBLE
        } else {
            binding.tvOsdEpg.visibility = View.GONE
        }
    }

    private fun updateSleepUi() {
        val remainingMs = (sleepEndTimeMs - System.currentTimeMillis()).coerceAtLeast(0L)
        if (sleepEndTimeMs > 0L && remainingMs > 0L) {
            val mins = ((remainingMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
            val txt = getString(R.string.btn_sleep_active, mins)
            binding.tvSleepBtnLabel.text = txt
            binding.tvOsdSleepBadge.text = txt
            binding.tvOsdSleepBadge.visibility = View.VISIBLE
        } else {
            binding.tvSleepBtnLabel.text = getString(R.string.btn_sleep)
            binding.tvOsdSleepBadge.visibility = View.GONE
        }
    }

    private fun updateFavoriteButton(ch: Channel) {
        val isFav = prefs.isFavorite(ch.stableKey)
        binding.ivOsdFav.setImageResource(
            if (isFav) R.drawable.ic_star_filled else R.drawable.ic_star_outline
        )
        if (binding.btnToggleFavorite.hasFocus()) {
            binding.ivOsdFav.setColorFilter(ContextCompat.getColor(this, R.color.text_dark))
        } else if (isFav) {
            binding.ivOsdFav.clearColorFilter()
        } else {
            binding.ivOsdFav.setColorFilter(ContextCompat.getColor(this, R.color.text_primary))
        }
        binding.tvOsdFavLabel.text = getString(if (isFav) R.string.btn_favorited else R.string.btn_favorite)
    }

    private fun showZapBanner(ch: Channel) {
        binding.tvZapNumber.text = ch.number.toString().padStart(2, '0')
        binding.tvZapName.text = ch.name
        binding.tvZapMeta.text =
            "${ch.category.localizedName(this)} • ${ch.language} • ${prefs.qualityMode.localizedShortLabel(this)}"
        val epgNow = EpgRepository.getNowNext(ch).now?.title
        if (!epgNow.isNullOrBlank()) {
            binding.tvZapEpg.text = getString(R.string.epg_now, epgNow)
            binding.tvZapEpg.visibility = View.VISIBLE
        } else {
            binding.tvZapEpg.visibility = View.GONE
        }
        binding.zapBanner.visibility = View.VISIBLE
        handler.removeCallbacks(hideZapRunnable)
        handler.postDelayed(hideZapRunnable, 3000L)
    }

    private fun showGestureHud(text: String) {
        binding.tvGestureHud.text = text
        binding.tvGestureHud.visibility = View.VISIBLE
        handler.removeCallbacks(hideGestureHudRunnable)
        handler.postDelayed(hideGestureHudRunnable, 1200L)
    }

    private fun showOsd(autoHide: Boolean = true) {
        binding.zapBanner.visibility = View.GONE
        binding.osdOverlay.visibility = View.VISIBLE
        updateOsdInfo(currentChannel())
        binding.btnNextChannel.requestFocus()
        scheduleOsdHide(autoHide)
    }

    private fun hideOsd() {
        binding.osdOverlay.visibility = View.GONE
        handler.removeCallbacks(hideOsdRunnable)
    }

    private fun scheduleOsdHide(autoHide: Boolean = true) {
        handler.removeCallbacks(hideOsdRunnable)
        if (autoHide) {
            handler.postDelayed(hideOsdRunnable, 6000L)
        }
    }

    private fun closeAllSidePanels() {
        hideDrawerKeyboard()
        handler.removeCallbacks(drawerPreviewRunnable)
        pendingDrawerPreviewIndex = -1
        binding.channelDrawer.visibility = View.GONE
        binding.qualityPanel.visibility = View.GONE
        binding.sleepPanel.visibility = View.GONE
        binding.tracksPanel.visibility = View.GONE
    }

    private fun hideDrawerKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etDrawerSearch.windowToken, 0)
    }

    private fun anySidePanelOpen(): Boolean {
        return binding.channelDrawer.visibility == View.VISIBLE ||
            binding.qualityPanel.visibility == View.VISIBLE ||
            binding.sleepPanel.visibility == View.VISIBLE ||
            binding.tracksPanel.visibility == View.VISIBLE
    }

    private fun openDrawer() {
        hideOsd()
        closeAllSidePanels()
        binding.channelDrawer.visibility = View.VISIBLE
        if (binding.etDrawerSearch.text.isNullOrEmpty()) {
            updateDrawerList("")
        } else {
            binding.etDrawerSearch.setText("")
        }
        binding.rvQuickChannels.scrollToPosition(currentIndex)
        binding.rvQuickChannels.post {
            binding.rvQuickChannels.layoutManager?.findViewByPosition(currentIndex)?.requestFocus()
                ?: binding.rvQuickChannels.requestFocus()
        }
    }

    private fun updateDrawerList(query: String) {
        val q = query.trim().lowercase()
        val filtered = playlist.mapIndexedNotNull { idx, ch ->
            if (q.isEmpty() ||
                ch.name.lowercase().contains(q) ||
                ch.category.matchesSearch(q) ||
                ch.language.lowercase().contains(q) ||
                ch.number.toString() == q
            ) idx to ch else null
        }
        quickAdapter.submit(filtered, currentIndex, prefs.getOrderedFavorites())
    }

    private var pendingDrawerPreviewIndex: Int = -1
    private val drawerPreviewRunnable = Runnable {
        val target = pendingDrawerPreviewIndex
        pendingDrawerPreviewIndex = -1
        if (target in playlist.indices &&
            target != currentIndex &&
            binding.channelDrawer.visibility == View.VISIBLE
        ) {
            playChannel(target, showZap = false)
        }
    }

    private fun closeDrawer() {
        hideDrawerKeyboard()
        handler.removeCallbacks(drawerPreviewRunnable)
        pendingDrawerPreviewIndex = -1
        binding.channelDrawer.visibility = View.GONE
    }

    private fun openQualityPanel() {
        hideOsd()
        closeAllSidePanels()
        binding.qualityPanel.visibility = View.VISIBLE
        setupQualityOptions()
        binding.qualityOptionsContainer.getChildAt(
            QualityMode.entries.indexOf(prefs.qualityMode).coerceAtLeast(0)
        )?.requestFocus()
    }

    private fun closeQualityPanel() {
        binding.qualityPanel.visibility = View.GONE
    }

    private fun openSleepPanel() {
        hideOsd()
        closeAllSidePanels()
        binding.sleepPanel.visibility = View.VISIBLE
        setupSleepOptions()
        binding.sleepOptionsContainer.getChildAt(0)?.requestFocus()
    }

    private fun setupSleepOptions() {
        val container = binding.sleepOptionsContainer
        container.removeAllViews()
        val inflater = LayoutInflater.from(this)
        val options = listOf(0, 15, 30, 60, 90)
        val activeColor = ContextCompat.getColor(this, R.color.accent_focus)
        val whiteColor = ContextCompat.getColor(this, R.color.text_primary)
        val darkColor = ContextCompat.getColor(this, R.color.text_dark)
        val active = sleepEndTimeMs > System.currentTimeMillis()

        for (mins in options) {
            val row = inflater.inflate(R.layout.item_option_row, container, false)
            val tvTitle = row.findViewById<TextView>(R.id.tvOptionTitle)
            val tvBadge = row.findViewById<TextView>(R.id.tvOptionBadge)
            tvTitle.text = if (mins == 0) getString(R.string.sleep_off) else getString(R.string.sleep_minutes, mins)
            val isOffSelected = mins == 0 && !active
            row.isSelected = isOffSelected
            tvBadge.visibility = if (isOffSelected) View.VISIBLE else View.GONE
            tvTitle.setTextColor(if (isOffSelected) activeColor else whiteColor)

            row.setOnFocusChangeListener { _, hasFocus ->
                tvTitle.setTextColor(if (hasFocus) darkColor else if (row.isSelected) activeColor else whiteColor)
            }
            row.setOnClickListener {
                handler.removeCallbacks(sleepTickRunnable)
                sleepOneMinWarned = false
                if (mins == 0) {
                    sleepEndTimeMs = 0L
                    Toast.makeText(this, getString(R.string.toast_sleep_cancelled), Toast.LENGTH_SHORT).show()
                } else {
                    sleepEndTimeMs = System.currentTimeMillis() + mins * 60_000L
                    handler.postDelayed(sleepTickRunnable, 10_000L)
                    Toast.makeText(this, getString(R.string.toast_sleep_set, mins), Toast.LENGTH_SHORT).show()
                }
                updateSleepUi()
                closeAllSidePanels()
            }
            container.addView(row)
        }
    }

    private fun openTracksPanel() {
        if (player == null) {
            Toast.makeText(this, getString(R.string.tracks_none), Toast.LENGTH_SHORT).show()
            return
        }
        hideOsd()
        closeAllSidePanels()
        populateTracksPanel()
        binding.tracksPanel.visibility = View.VISIBLE
        binding.audioTracksContainer.getChildAt(0)?.requestFocus()
    }

    private fun populateTracksPanel() {
        val exo = player ?: return
        val selector = trackSelector ?: return
        val inflater = LayoutInflater.from(this)
        val audioBox = binding.audioTracksContainer
        val subBox = binding.subTracksContainer
        audioBox.removeAllViews()
        subBox.removeAllViews()

        val activeColor = ContextCompat.getColor(this, R.color.accent_focus)
        val whiteColor = ContextCompat.getColor(this, R.color.text_primary)
        val darkColor = ContextCompat.getColor(this, R.color.text_dark)

        fun addRow(
            parent: ViewGroup,
            title: String,
            selected: Boolean,
            onClick: () -> Unit
        ) {
            val row = inflater.inflate(R.layout.item_option_row, parent, false)
            val tvTitle = row.findViewById<TextView>(R.id.tvOptionTitle)
            val tvBadge = row.findViewById<TextView>(R.id.tvOptionBadge)
            tvTitle.text = title
            row.isSelected = selected
            tvBadge.visibility = if (selected) View.VISIBLE else View.GONE
            tvTitle.setTextColor(if (selected) activeColor else whiteColor)
            row.setOnFocusChangeListener { _, hasFocus ->
                tvTitle.setTextColor(if (hasFocus) darkColor else if (selected) activeColor else whiteColor)
            }
            row.setOnClickListener {
                onClick()
                closeAllSidePanels()
            }
            parent.addView(row)
        }

        val currentParams = selector.parameters
        val audioGroups = exo.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val textGroups = exo.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }

        // Audio tracks
        addRow(
            audioBox,
            getString(R.string.tracks_auto_default),
            !currentParams.overrides.values.any { it.type == C.TRACK_TYPE_AUDIO }
        ) {
            selector.setParameters(
                selector.buildUponParameters().clearOverridesOfType(C.TRACK_TYPE_AUDIO).build()
            )
            Toast.makeText(
                this,
                getString(R.string.toast_track_selected, getString(R.string.tracks_auto_default)),
                Toast.LENGTH_SHORT
            ).show()
        }

        var audioCount = 0
        for (group in audioGroups) {
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val fmt = group.getTrackFormat(i)
                val label = fmt.label?.takeIf { it.isNotBlank() }
                    ?: fmt.language?.uppercase()?.takeIf { it.isNotBlank() }
                    ?: "Audio ${audioCount + 1}"
                val channels = if (fmt.channelCount > 0) " (${fmt.channelCount}ch)" else ""
                val display = "$label$channels"
                val isSelected = group.isTrackSelected(i) &&
                    currentParams.overrides.values.any { it.type == C.TRACK_TYPE_AUDIO }
                addRow(audioBox, display, isSelected) {
                    selector.setParameters(
                        selector.buildUponParameters()
                            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                            .addOverride(TrackSelectionOverride(group.mediaTrackGroup, listOf(i)))
                            .build()
                    )
                    Toast.makeText(this, getString(R.string.toast_track_selected, display), Toast.LENGTH_SHORT).show()
                }
                audioCount++
            }
        }

        // Subtitle / CC tracks
        val subDisabled = currentParams.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        addRow(subBox, getString(R.string.tracks_sub_off), subDisabled || textGroups.isEmpty()) {
            selector.setParameters(
                selector.buildUponParameters()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            )
            Toast.makeText(
                this,
                getString(R.string.toast_track_selected, getString(R.string.tracks_sub_off)),
                Toast.LENGTH_SHORT
            ).show()
        }

        var subCount = 0
        for (group in textGroups) {
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val fmt = group.getTrackFormat(i)
                val display = fmt.label?.takeIf { it.isNotBlank() }
                    ?: fmt.language?.uppercase()?.takeIf { it.isNotBlank() }
                    ?: "CC ${subCount + 1}"
                val isSelected = !subDisabled && group.isTrackSelected(i)
                addRow(subBox, display, isSelected) {
                    selector.setParameters(
                        selector.buildUponParameters()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                            .addOverride(TrackSelectionOverride(group.mediaTrackGroup, listOf(i)))
                            .build()
                    )
                    Toast.makeText(this, getString(R.string.toast_track_selected, display), Toast.LENGTH_SHORT).show()
                }
                subCount++
            }
        }

        if (audioCount == 0 && subCount == 0) {
            val emptyTv = TextView(this).apply {
                text = getString(R.string.tracks_none)
                setTextColor(ContextCompat.getColor(this@PlayerActivity, R.color.text_muted))
                textSize = 12f
                setPadding(4, 6, 4, 4)
            }
            subBox.addView(emptyTv)
        }
    }

    private fun setupDrawer() {
        quickAdapter = QuickChannelAdapter(
            items = playlist.mapIndexed { idx, ch -> idx to ch },
            orderedFavorites = prefs.getOrderedFavorites(),
            activePlaylistIndex = currentIndex,
            onPick = { pickedIdx ->
                handler.removeCallbacks(drawerPreviewRunnable)
                pendingDrawerPreviewIndex = -1
                val alreadyPlaying = pickedIdx == currentIndex
                closeDrawer()
                if (!alreadyPlaying) {
                    playChannel(pickedIdx, showZap = true)
                }
            },
            onFocusPreview = { focusedIdx ->
                if (binding.channelDrawer.visibility == View.VISIBLE) {
                    handler.removeCallbacks(drawerPreviewRunnable)
                    if (focusedIdx != currentIndex) {
                        pendingDrawerPreviewIndex = focusedIdx
                        handler.postDelayed(drawerPreviewRunnable, 450L)
                    } else {
                        pendingDrawerPreviewIndex = -1
                    }
                }
            }
        )
        binding.rvQuickChannels.layoutManager = LinearLayoutManager(this)
        binding.rvQuickChannels.itemAnimator = null
        binding.rvQuickChannels.adapter = quickAdapter

        binding.etDrawerSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                updateDrawerList(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.etDrawerSearch.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_ACTION_GO ||
                (event?.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_ENTER)
            ) {
                hideDrawerKeyboard()
                val firstRow = binding.rvQuickChannels.layoutManager?.findViewByPosition(0)
                (firstRow ?: binding.rvQuickChannels).requestFocus()
                true
            } else {
                false
            }
        }

        binding.etDrawerSearch.setOnClickListener {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(binding.etDrawerSearch, InputMethodManager.SHOW_IMPLICIT)
        }

        binding.btnDrawerVoice.setOnClickListener { startVoiceSearch() }
    }

    private fun setupPhoneControls() {
        if (isTvDevice) {
            // Strictly hide phone-only rotation, touch lock, fit cluster, and corner PiP on Android TV
            binding.phoneTopRightControls.visibility = View.GONE
            binding.btnPhonePip.visibility = View.GONE
            binding.phoneUnlockOverlay.visibility = View.GONE
            binding.btnAspectRatio.visibility = View.VISIBLE
            binding.btnPip.visibility = View.VISIBLE
            binding.tvPlayerHints.visibility = View.VISIBLE
            return
        }

        binding.phoneTopRightControls.visibility = View.VISIBLE
        binding.btnPhonePip.visibility = View.VISIBLE
        binding.tvPlayerHints.visibility = View.GONE
        // Avoid duplicating Fit & PiP in the scrollable strip on phone
        binding.btnAspectRatio.visibility = View.GONE
        binding.btnPip.visibility = View.GONE

        binding.btnPhoneFit.setOnClickListener {
            val modes = AspectMode.entries
            val next = modes[(modes.indexOf(prefs.aspectMode) + 1) % modes.size]
            applyAspectMode(next, showToast = true)
            scheduleOsdHide()
        }

        binding.btnPhoneLock.setOnClickListener {
            isTouchLocked = true
            hideOsd()
            closeAllSidePanels()
            showUnlockOverlayTemporarily()
            showGestureHud(getString(R.string.toast_touch_locked))
        }

        binding.phoneUnlockOverlay.setOnClickListener {
            isTouchLocked = false
            handler.removeCallbacks(hideUnlockRunnable)
            binding.phoneUnlockOverlay.visibility = View.GONE
            showGestureHud(getString(R.string.toast_touch_unlocked))
            showOsd()
        }

        binding.btnPhoneRotate.setOnClickListener {
            togglePhoneRotation()
            scheduleOsdHide()
        }

        binding.btnPhonePip.setOnClickListener {
            enterPipMode(showErrorIfUnsupported = true)
        }

        updatePhoneResponsiveLayout(resources.configuration.orientation)
    }

    private fun showUnlockOverlayTemporarily() {
        binding.phoneUnlockOverlay.visibility = View.VISIBLE
        handler.removeCallbacks(hideUnlockRunnable)
        handler.postDelayed(hideUnlockRunnable, 3500L)
    }

    private fun togglePhoneRotation() {
        if (isTvDevice) return
        val currentlyLandscape =
            resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (currentlyLandscape) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            showGestureHud(getString(R.string.toast_rotated_portrait))
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            showGestureHud(getString(R.string.toast_rotated_landscape))
        }
    }

    private fun updatePhoneResponsiveLayout(orientation: Int) {
        val density = resources.displayMetrics.density
        val isPortrait = orientation == Configuration.ORIENTATION_PORTRAIT
        val topPadH = ((if (isPortrait) 14 else 20) * density).toInt()
        val topPadTop = ((if (isPortrait) 16 else 14) * density).toInt()
        val topPadBottom = (24 * density).toInt()
        binding.osdTopBar.setPadding(topPadH, topPadTop, topPadH, topPadBottom)

        val bottomPadH = ((if (isPortrait) 16 else 22) * density).toInt()
        val bottomPadTop = (28 * density).toInt()
        val bottomPadBottom = ((if (isPortrait) 20 else 18) * density).toInt()
        binding.osdBottomBar.setPadding(bottomPadH, bottomPadTop, bottomPadH, bottomPadBottom)

        // Hide clock on narrow portrait phone screens so top-right Fit/Lock/Rotate never crowd
        binding.tvPlayerClock.visibility = if (isPortrait) View.GONE else View.VISIBLE
        binding.tvPlayerClock.textSize = if (isPortrait) 15f else 18f
        binding.tvLiveBadge.textSize = if (isPortrait) 12f else 14f
        binding.tvOsdQualityBadge.textSize = if (isPortrait) 11f else 13f
        val badgePadH = ((if (isPortrait) 8 else 12) * density).toInt()
        val badgePadV = ((if (isPortrait) 3 else 4) * density).toInt()
        binding.tvOsdQualityBadge.setPadding(badgePadH, badgePadV, badgePadH, badgePadV)
        binding.tvOsdChannelName.textSize = if (isPortrait) 19f else 24f

        val castLp = binding.btnCast.layoutParams as? ViewGroup.MarginLayoutParams
        if (castLp != null) {
            val castSize = ((if (isPortrait) 36 else 40) * density).toInt()
            castLp.width = castSize
            castLp.height = castSize
            castLp.marginEnd = ((if (isPortrait) 6 else 8) * density).toInt()
            binding.btnCast.layoutParams = castLp
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouchGestures() {
        val gestureDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    if (isTouchLocked) {
                        if (binding.phoneUnlockOverlay.visibility == View.VISIBLE) {
                            handler.removeCallbacks(hideUnlockRunnable)
                            binding.phoneUnlockOverlay.visibility = View.GONE
                        } else {
                            showUnlockOverlayTemporarily()
                        }
                        return true
                    }
                    if (anySidePanelOpen()) {
                        closeAllSidePanels()
                    } else if (binding.osdOverlay.visibility == View.VISIBLE) {
                        hideOsd()
                    } else {
                        showOsd()
                    }
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (isTouchLocked) {
                        showUnlockOverlayTemporarily()
                        return true
                    }
                    toggleMute()
                    showGestureHud(
                        getString(if (isMuted) R.string.gesture_muted else R.string.gesture_unmuted)
                    )
                    return true
                }
            }
        )

        val density = resources.displayMetrics.density
        val dragThreshold = 18f * density
        val zapThreshold = 90f * density

        binding.playerView.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            if (isTouchLocked || anySidePanelOpen()) return@setOnTouchListener true

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    gestureStartX = event.x
                    gestureStartY = event.y
                    gestureMode = GESTURE_NONE
                    gestureStartVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    gestureStartBrightness = window.attributes.screenBrightness.let {
                        if (it < 0f) 0.5f else it
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - gestureStartX
                    val dy = gestureStartY - event.y // upward = positive
                    if (gestureMode == GESTURE_NONE) {
                        if (abs(dy) > dragThreshold && abs(dy) > abs(dx)) {
                            gestureMode = if (gestureStartX < binding.playerView.width / 2f) {
                                GESTURE_BRIGHTNESS
                            } else {
                                GESTURE_VOLUME
                            }
                        } else if (abs(dx) > dragThreshold && abs(dx) > abs(dy)) {
                            gestureMode = GESTURE_SWIPE_ZAP
                        }
                    }

                    val height = binding.playerView.height.coerceAtLeast(1)
                    when (gestureMode) {
                        GESTURE_BRIGHTNESS -> {
                            val delta = dy / (height * 0.65f)
                            val newBright = (gestureStartBrightness + delta).coerceIn(0.05f, 1.0f)
                            val lp = window.attributes
                            lp.screenBrightness = newBright
                            window.attributes = lp
                            showGestureHud(getString(R.string.gesture_brightness, (newBright * 100).toInt()))
                        }
                        GESTURE_VOLUME -> {
                            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            val deltaVol = ((dy / (height * 0.65f)) * maxVol).toInt()
                            val newVol = (gestureStartVolume + deltaVol).coerceIn(0, maxVol)
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0)
                            val pct = ((newVol.toFloat() / maxVol) * 100).toInt()
                            showGestureHud(getString(R.string.gesture_volume, pct))
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (gestureMode == GESTURE_SWIPE_ZAP) {
                        val dx = event.x - gestureStartX
                        if (dx < -zapThreshold) {
                            playChannel(currentIndex + 1, showZap = true)
                        } else if (dx > zapThreshold) {
                            playChannel(currentIndex - 1, showZap = true)
                        }
                    }
                    gestureMode = GESTURE_NONE
                }
            }
            true
        }
    }

    private fun toggleMute() {
        isMuted = !isMuted
        if (CastManager.isCasting()) {
            CastManager.setMuted(isMuted)
        } else {
            player?.volume = if (isMuted) 0f else 1f
        }
        binding.btnMute.setImageResource(
            if (isMuted) R.drawable.ic_volume_off else R.drawable.ic_volume_on
        )
    }

    private fun setupCastControls() {
        CastManager.setupCastButton(this, binding.btnCast)
        binding.castOverlay.setOnClickListener { showOsd() }
        binding.btnCastPrev.setOnClickListener { playChannel(currentIndex - 1, showZap = false) }
        binding.btnCastNext.setOnClickListener { playChannel(currentIndex + 1, showZap = false) }
        binding.btnCastPlayPause.setOnClickListener { CastManager.togglePlayPause() }
        binding.btnCastChannels.setOnClickListener { openDrawer() }
        binding.btnCastStop.setOnClickListener { CastManager.stopCasting() }
    }

    private fun updateCastOverlay() {
        if (!CastManager.isCasting()) {
            stopCastGlow()
            binding.castOverlay.visibility = View.GONE
            return
        }
        val ch = currentChannel()
        binding.castOverlay.visibility = View.VISIBLE
        binding.tvCastChannelNumber.text = getString(
            R.string.ch_badge,
            ch.number.toString().padStart(2, '0')
        )
        binding.tvCastChannelName.text = ch.name
        binding.tvCastChannelMeta.text = "${ch.category.localizedName(this)}  •  ${ch.language}"
        LogoLoader.load(ch, binding.ivCastLogo, binding.tvCastLogoFallback)
        updateCastOverlayState(CastManager.isRemotePlaying())
    }

    private fun updateCastOverlayState(isPlaying: Boolean) {
        val device = CastManager.connectedDeviceName() ?: "TV"
        binding.tvCastBadge.text = getString(
            if (isPlaying) R.string.cast_badge_live else R.string.cast_badge_paused
        )
        binding.castLiveDot.alpha = if (isPlaying) 1f else 0.35f
        binding.tvCastDeviceTitle.text = getString(
            if (isPlaying) R.string.cast_playing_on else R.string.cast_paused_on,
            device
        )
        binding.btnCastPlayPause.setImageResource(
            if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        )
        binding.btnCastPlayPause.contentDescription = getString(
            if (isPlaying) R.string.cast_pause else R.string.cast_play
        )
        if (isPlaying && binding.castOverlay.visibility == View.VISIBLE) {
            startCastGlow()
        } else {
            stopCastGlow()
        }
    }

    private fun startCastGlow() {
        if (castGlowAnimator?.isRunning == true) return
        stopCastGlow()
        val scaleX = PropertyValuesHolder.ofFloat(View.SCALE_X, 0.90f, 1.14f)
        val scaleY = PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.90f, 1.14f)
        val alpha = PropertyValuesHolder.ofFloat(View.ALPHA, 0.55f, 1.0f)
        castGlowAnimator = ObjectAnimator.ofPropertyValuesHolder(binding.castGlow, scaleX, scaleY, alpha).apply {
            duration = 1800L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    private fun stopCastGlow() {
        castGlowAnimator?.cancel()
        castGlowAnimator = null
    }

    private fun startVoiceSearch() {
        val hasPerm = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            openVoiceDialog()
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun openVoiceDialog() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etDrawerSearch.windowToken, 0)
        VoiceSearchDialog(
            context = this,
            prefs = prefs,
            onResult = { spoken -> handleVoiceQuery(spoken) },
            onFallbackToIntent = { langTag -> launchSystemVoiceIntent(langTag) }
        ).show()
    }

    private fun launchSystemVoiceIntent(langTag: String) {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, langTag)
                putExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", arrayOf("en-IN", "hi-IN"))
                putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.voice_listening))
            }
            voiceIntentLauncher.launch(intent)
        } catch (_: Throwable) {
            Toast.makeText(this, getString(R.string.voice_unavailable), Toast.LENGTH_LONG).show()
        }
    }

    private fun handleVoiceQuery(spoken: String) {
        val searchPool = ChannelRepository.getCurrentChannels().ifEmpty { playlist }
        when (val action = VoiceQueryMatcher.resolve(spoken, searchPool)) {
            is VoiceAction.TuneNumber -> {
                closeDrawer()
                tuneByChannelNumber(action.number)
            }
            is VoiceAction.PlayChannel -> {
                closeDrawer()
                val idxInPlaylist = playlist.indexOfFirst { it.stableKey == action.channel.stableKey }
                if (idxInPlaylist >= 0) {
                    playChannel(idxInPlaylist, showZap = true)
                } else {
                    val idxAll = searchPool.indexOfFirst { it.stableKey == action.channel.stableKey }
                    if (idxAll >= 0) {
                        playlist = searchPool
                        playChannel(idxAll, showZap = true)
                    }
                }
            }
            is VoiceAction.OpenCategory -> {
                val filtered = searchPool.filter { it.category == action.category }
                if (filtered.isNotEmpty()) {
                    playlist = filtered
                    binding.tvDrawerTitle.text = getString(
                        R.string.drawer_title_count,
                        action.category.localizedName(this),
                        filtered.size
                    )
                    openDrawer()
                    Toast.makeText(
                        this,
                        getString(R.string.voice_showing_results, action.category.localizedName(this)),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            is VoiceAction.FilterQuery -> {
                if (binding.channelDrawer.visibility != View.VISIBLE) openDrawer()
                binding.etDrawerSearch.setText(action.query)
                binding.etDrawerSearch.setSelection(action.query.length)
            }
        }
    }

    private fun setupControls() {
        binding.btnPrevChannel.setOnClickListener {
            playChannel(currentIndex - 1, showZap = false)
            scheduleOsdHide()
        }
        binding.btnNextChannel.setOnClickListener {
            playChannel(currentIndex + 1, showZap = false)
            scheduleOsdHide()
        }
        binding.btnOpenChannels.setOnClickListener { openDrawer() }
        binding.btnOpenQuality.setOnClickListener { openQualityPanel() }
        binding.btnToggleFavorite.setOnClickListener {
            val ch = currentChannel()
            val added = prefs.toggleFavorite(ch.stableKey)
            updateFavoriteButton(ch)
            Toast.makeText(
                this,
                getString(if (added) R.string.toast_fav_added_short else R.string.toast_fav_removed_short),
                Toast.LENGTH_SHORT
            ).show()
            scheduleOsdHide()
        }
        binding.btnMute.setOnClickListener {
            toggleMute()
            scheduleOsdHide()
        }
        binding.btnAudioBoost.setOnClickListener {
            val steps = listOf(0, 300, 600, 900, 1200)
            val curIdx = steps.indexOf(prefs.audioBoostMb).let { if (it < 0) 2 else it }
            val nextMb = steps[(curIdx + 1) % steps.size]
            prefs.audioBoostMb = nextMb
            try {
                loudnessEnhancer?.setTargetGain(nextMb)
                loudnessEnhancer?.enabled = nextMb > 0
            } catch (_: Throwable) {
                player?.audioSessionId?.let { attachLoudnessEnhancer(it) }
            }
            updateBoostButtonLabel()
            val msg = if (nextMb == 0) {
                getString(R.string.toast_boost_off)
            } else {
                getString(R.string.toast_boost_db, nextMb / 100)
            }
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            scheduleOsdHide()
        }
        binding.btnReloadStream.setOnClickListener {
            playChannel(currentIndex, showZap = false)
            scheduleOsdHide()
        }
        binding.btnRecallChannel.setOnClickListener {
            recallPreviousChannel()
            scheduleOsdHide()
        }
        binding.btnAspectRatio.setOnClickListener {
            val modes = AspectMode.entries
            val next = modes[(modes.indexOf(prefs.aspectMode) + 1) % modes.size]
            applyAspectMode(next, showToast = true)
            scheduleOsdHide()
        }
        binding.btnSleepTimer.setOnClickListener { openSleepPanel() }
        binding.btnTracks.setOnClickListener { openTracksPanel() }
        binding.btnToggleStats.setOnClickListener {
            prefs.showStatsOverlay = !prefs.showStatsOverlay
            handler.removeCallbacks(statsTickRunnable)
            if (prefs.showStatsOverlay) {
                handler.post(statsTickRunnable)
            } else {
                binding.tvStatsOverlay.visibility = View.GONE
            }
            scheduleOsdHide()
        }
        binding.btnPip.setOnClickListener {
            enterPipMode(showErrorIfUnsupported = true)
        }

        binding.btnErrorRetry.setOnClickListener { playChannel(currentIndex, showZap = false) }
        binding.btnErrorNext.setOnClickListener { playChannel(currentIndex + 1, showZap = true) }

        val darkColor = ContextCompat.getColor(this, R.color.text_dark)
        val whiteColor = ContextCompat.getColor(this, R.color.text_primary)
        val tintFocusGroup: (ViewGroup) -> Unit = { group ->
            group.setOnFocusChangeListener { _, hasFocus ->
                val c = if (hasFocus) darkColor else whiteColor
                for (i in 0 until group.childCount) {
                    val child = group.getChildAt(i)
                    if (child is TextView) child.setTextColor(c)
                    if (child is ImageView) {
                        if (child.id == R.id.ivOsdFav && !hasFocus && prefs.isFavorite(currentChannel().stableKey)) {
                            child.clearColorFilter()
                        } else {
                            child.setColorFilter(c)
                        }
                    }
                }
            }
        }
        listOf(
            binding.btnPrevChannel,
            binding.btnNextChannel,
            binding.btnOpenChannels,
            binding.btnOpenQuality,
            binding.btnToggleFavorite,
            binding.btnRecallChannel,
            binding.btnAspectRatio,
            binding.btnSleepTimer,
            binding.btnTracks,
            binding.btnToggleStats,
            binding.btnPip
        ).forEach(tintFocusGroup)

        binding.btnMute.setOnFocusChangeListener { _, hasFocus ->
            binding.btnMute.setColorFilter(if (hasFocus) darkColor else whiteColor)
        }
        binding.btnAudioBoost.setOnFocusChangeListener { _, hasFocus ->
            binding.btnAudioBoost.setTextColor(if (hasFocus) darkColor else whiteColor)
        }
        binding.btnReloadStream.setOnFocusChangeListener { _, hasFocus ->
            binding.btnReloadStream.setColorFilter(if (hasFocus) darkColor else whiteColor)
        }
        binding.btnDrawerVoice.setOnFocusChangeListener { _, hasFocus ->
            binding.btnDrawerVoice.setColorFilter(if (hasFocus) darkColor else whiteColor)
        }
        binding.btnErrorRetry.setOnFocusChangeListener { _, hasFocus ->
            binding.btnErrorRetry.setTextColor(if (hasFocus) darkColor else whiteColor)
        }
        binding.btnErrorNext.setOnFocusChangeListener { _, hasFocus ->
            binding.btnErrorNext.setTextColor(if (hasFocus) darkColor else whiteColor)
        }
    }

    private fun setupQualityOptions() {
        val container = binding.qualityOptionsContainer
        container.removeAllViews()
        val inflater = LayoutInflater.from(this)
        val currentMode = prefs.qualityMode

        for (mode in QualityMode.entries) {
            val row = inflater.inflate(R.layout.item_quality_option, container, false)
            val tvTitle = row.findViewById<TextView>(R.id.tvQualityTitle)
            val tvDesc = row.findViewById<TextView>(R.id.tvQualityDesc)
            val tvActive = row.findViewById<TextView>(R.id.tvQualityActive)

            tvTitle.text = mode.localizedLabel(this)
            tvDesc.text = mode.localizedDesc(this)
            val isActive = mode == currentMode
            row.isSelected = isActive
            tvActive.text = getString(R.string.qual_on)
            tvActive.visibility = if (isActive) View.VISIBLE else View.GONE
            if (isActive) {
                tvTitle.setTextColor(ContextCompat.getColor(this, R.color.accent_focus))
            }

            row.setOnClickListener {
                applyQualityMode(mode, showToast = true)
                closeQualityPanel()
            }
            container.addView(row)
        }
    }

    private fun tuneByChannelNumber(number: Int) {
        if (prefs.dialFavoritesFirst && number in 1..10) {
            val favKey = prefs.getOrderedFavorites().getOrNull(number - 1)
            if (favKey != null) {
                val all = ChannelRepository.getCurrentChannels().ifEmpty { playlist }
                val idx = playlist.indexOfFirst { it.stableKey == favKey }
                if (idx >= 0) {
                    playChannel(idx, showZap = true)
                    return
                }
                val allIdx = all.indexOfFirst { it.stableKey == favKey }
                if (allIdx >= 0) {
                    playlist = all
                    playChannel(allIdx, showZap = true)
                    return
                }
            }
        }
        val idx = playlist.indexOfFirst { it.number == number }
        if (idx >= 0) {
            playChannel(idx, showZap = true)
        } else {
            val all = ChannelRepository.getCurrentChannels()
            val allIdx = all.indexOfFirst { it.number == number }
            if (allIdx >= 0) {
                playlist = all
                playChannel(allIdx, showZap = true)
            } else {
                Toast.makeText(this, getString(R.string.toast_channel_not_found, number), Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            SoundEffects.playForKeyEvent(event, prefs)
            if (offlineController.isVisible) {
                return super.dispatchKeyEvent(event)
            }
            val keyCode = event.keyCode
            val osdOpen = binding.osdOverlay.visibility == View.VISIBLE
            val sidePanelOpen = anySidePanelOpen()
            val errorOpen = binding.errorOverlay.visibility == View.VISIBLE

            when (keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    playChannel(currentIndex + 1, showZap = true)
                    return true
                }
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    playChannel(currentIndex - 1, showZap = true)
                    return true
                }
                KeyEvent.KEYCODE_LAST_CHANNEL -> {
                    recallPreviousChannel()
                    return true
                }
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> {
                    if (osdOpen) hideOsd() else showOsd()
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_MUTE -> {
                    toggleMute()
                    return true
                }
            }

            val inDrawerSearch = currentFocus is android.widget.EditText
            if (keyCode == KeyEvent.KEYCODE_VOICE_ASSIST ||
                (!inDrawerSearch && keyCode == KeyEvent.KEYCODE_SEARCH)
            ) {
                startVoiceSearch()
                return true
            }
            if (!inDrawerSearch && keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) {
                val digit = keyCode - KeyEvent.KEYCODE_0
                if (numberBuffer.length < 4) numberBuffer.append(digit)
                binding.tvNumberEntry.text = getString(R.string.ch_badge, numberBuffer.toString())
                binding.tvNumberEntry.visibility = View.VISIBLE
                handler.removeCallbacks(numberTuneRunnable)
                handler.postDelayed(numberTuneRunnable, 1400L)
                return true
            }

            if (numberBuffer.isNotEmpty() && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)) {
                handler.removeCallbacks(numberTuneRunnable)
                numberTuneRunnable.run()
                return true
            }

            if (!osdOpen && !sidePanelOpen && !errorOpen) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        playChannel(currentIndex + 1, showZap = true)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        playChannel(currentIndex - 1, showZap = true)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        openDrawer()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        openQualityPanel()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        showOsd()
                        return true
                    }
                }
            } else if (osdOpen) {
                scheduleOsdHide()
            } else if (errorOpen && (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN)) {
                playChannel(if (keyCode == KeyEvent.KEYCODE_DPAD_UP) currentIndex + 1 else currentIndex - 1, showZap = true)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        handler.removeCallbacks(numberTuneRunnable)
        numberBuffer.clear()
        binding.tvNumberEntry.visibility = View.GONE
        when {
            offlineController.isVisible -> super.onBackPressed()
            isTouchLocked -> {
                val now = System.currentTimeMillis()
                if (now - lastLockedBackMs < 2000L) {
                    isTouchLocked = false
                    binding.phoneUnlockOverlay.visibility = View.GONE
                    super.onBackPressed()
                } else {
                    lastLockedBackMs = now
                    showUnlockOverlayTemporarily()
                    Toast.makeText(this, getString(R.string.toast_locked_back_hint), Toast.LENGTH_SHORT).show()
                }
            }
            anySidePanelOpen() -> closeAllSidePanels()
            binding.osdOverlay.visibility == View.VISIBLE -> hideOsd()
            else -> super.onBackPressed()
        }
    }

    companion object {
        const val EXTRA_INDEX = "extra_index"
        const val EXTRA_LIST_TITLE = "extra_list_title"

        private const val MAX_AUTO_SKIP_ATTEMPTS = 6
        private const val GESTURE_NONE = 0
        private const val GESTURE_BRIGHTNESS = 1
        private const val GESTURE_VOLUME = 2
        private const val GESTURE_SWIPE_ZAP = 3

        @Volatile
        var activePlaylist: List<Channel> = emptyList()

        private val sharedHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
                .build()
        }
    }
}
