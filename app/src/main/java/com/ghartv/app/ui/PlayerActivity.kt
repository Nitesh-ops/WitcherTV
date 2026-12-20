package com.ghartv.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.audiofx.LoudnessEnhancer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.recyclerview.widget.LinearLayoutManager
import com.ghartv.app.R
import com.ghartv.app.data.Channel
import com.ghartv.app.data.ChannelRepository
import com.ghartv.app.data.PrefsManager
import com.ghartv.app.data.QualityMode
import com.ghartv.app.databinding.ActivityPlayerBinding
import com.ghartv.app.util.LocaleHelper
import com.ghartv.app.util.LogoLoader
import com.ghartv.app.util.TimeFormat
import com.ghartv.app.util.VoiceAction
import com.ghartv.app.util.VoiceQueryMatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlayerBinding
    private lateinit var prefs: PrefsManager
    private lateinit var quickAdapter: QuickChannelAdapter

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

    private val handler = Handler(Looper.getMainLooper())
    private var retryRunnable: Runnable? = null
    private val hideOsdRunnable = Runnable { hideOsd() }
    private val hideZapRunnable = Runnable { binding.zapBanner.visibility = View.GONE }
    private val clockRunnable = object : Runnable {
        override fun run() {
            binding.tvPlayerClock.text = TimeFormat.nowTime()
            handler.postDelayed(this, 15_000L)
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

        prefs = PrefsManager(this)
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
        setupQualityOptions()
        initPlayer()
        playChannel(currentIndex, showZap = false)
    }

    override fun onResume() {
        super.onResume()
        hideSystemUi()
        handler.post(clockRunnable)
        if (player == null && playlist.isNotEmpty()) {
            initPlayer()
            playChannel(currentIndex, showZap = false)
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(clockRunnable)
        handler.removeCallbacks(hideOsdRunnable)
        handler.removeCallbacks(hideZapRunnable)
        handler.removeCallbacks(numberTuneRunnable)
        cancelPendingRetry()
        releasePlayer()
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

        // Balanced buffer settings for smooth live TV on 1GB RAM Mi TV 4A
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 12_000,
                /* maxBufferMs = */ 35_000,
                /* bufferForPlaybackMs = */ 2_000,
                /* bufferForPlaybackAfterRebufferMs = */ 4_000
            )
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
                        updateQualityLabels()
                    }
                    Player.STATE_ENDED -> {
                        // Live stream closed unexpectedly — retry once
                        if (!autoRetriedForCurrent) {
                            autoRetriedForCurrent = true
                            playChannel(currentIndex, showZap = false, resetRetry = false)
                        } else {
                            showError(getString(R.string.error_ended))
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
                val backup = findUntriedSiblingBackup(currentChannel())
                val isHttpDead = error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS

                // If a channel returns 404/403 or already failed once, try a sibling HD/SD stream first!
                if ((isHttpDead || autoRetriedForCurrent) && backup != null) {
                    val backupUrlKey = backup.streamUrl
                    triedBackupKeys.add(currentChannel().streamUrl)
                    triedBackupKeys.add(backupUrlKey)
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
                    showError(reason)
                }
            }
        })

        player = exo
        binding.playerView.player = exo
        applyQualityMode(prefs.qualityMode, showToast = false)
        attachLoudnessEnhancer(exo.audioSessionId)
        updateBoostButtonLabel()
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
            // Safe fallback on devices that disallow audio effects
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
        currentIndex = ((index % playlist.size) + playlist.size) % playlist.size
        val ch = currentChannel()
        prefs.lastChannelKey = ch.stableKey
        detectedHeight = 0
        if (resetRetry) {
            autoRetriedForCurrent = false
            useAlternateUserAgent = false
        }
        if (!isBackupSwitch) {
            triedBackupKeys.clear()
        }

        binding.errorOverlay.visibility = View.GONE
        binding.loadingOverlay.visibility = View.VISIBLE
        binding.tvLoadingText.text = getString(R.string.loading_named, ch.name)

        updateOsdInfo(ch)
        quickAdapter.updateState(currentIndex, prefs.getFavorites())

        if (showZap) {
            showZapBanner(ch)
        }

        playChannelDirect(ch)
    }

    private fun playChannelDirect(ch: Channel) {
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
        // Explicit HLS MIME hint helps CDNs serving .m3u8 as text/plain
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
        binding.tvOsdChannelMeta.text = "${ch.category.localizedName(this)}$playingPart"
    }

    private fun updateOsdInfo(ch: Channel) {
        binding.tvOsdChannelName.text = "${ch.number.toString().padStart(2, '0')}  ${ch.name}"
        LogoLoader.load(ch, binding.ivOsdLogo, binding.tvOsdLogoFallback)
        updateFavoriteButton(ch)
        updateQualityLabels()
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
        binding.tvZapMeta.text = "${ch.category.localizedName(this)}  •  ${prefs.qualityMode.localizedShortLabel(this)}"
        binding.zapBanner.visibility = View.VISIBLE
        handler.removeCallbacks(hideZapRunnable)
        handler.postDelayed(hideZapRunnable, 3000L)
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

    private fun openDrawer() {
        hideOsd()
        binding.qualityPanel.visibility = View.GONE
        binding.channelDrawer.visibility = View.VISIBLE
        binding.etDrawerSearch.setText("")
        updateDrawerList("")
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
                ch.number.toString() == q
            ) idx to ch else null
        }
        quickAdapter.submit(filtered, currentIndex, prefs.getFavorites())
    }

    private fun closeDrawer() {
        binding.channelDrawer.visibility = View.GONE
    }

    private fun openQualityPanel() {
        hideOsd()
        binding.channelDrawer.visibility = View.GONE
        binding.qualityPanel.visibility = View.VISIBLE
        setupQualityOptions()
        binding.qualityOptionsContainer.getChildAt(
            QualityMode.entries.indexOf(prefs.qualityMode).coerceAtLeast(0)
        )?.requestFocus()
    }

    private fun closeQualityPanel() {
        binding.qualityPanel.visibility = View.GONE
    }

    private fun setupDrawer() {
        quickAdapter = QuickChannelAdapter(
            items = playlist.mapIndexed { idx, ch -> idx to ch },
            favorites = prefs.getFavorites(),
            activePlaylistIndex = currentIndex,
            onPick = { pickedIdx ->
                closeDrawer()
                playChannel(pickedIdx, showZap = true)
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

        binding.btnDrawerVoice.setOnClickListener { startVoiceSearch() }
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
                updateDrawerList(action.query)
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
            isMuted = !isMuted
            player?.volume = if (isMuted) 0f else 1f
            binding.btnMute.setImageResource(
                if (isMuted) R.drawable.ic_volume_off else R.drawable.ic_volume_on
            )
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

        binding.btnErrorRetry.setOnClickListener { playChannel(currentIndex, showZap = false) }
        binding.btnErrorNext.setOnClickListener { playChannel(currentIndex + 1, showZap = true) }

        // High-contrast dark text & icons when amber focus ring lights up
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
            binding.btnToggleFavorite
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

        // Clicking screen (mouse/touch in emulator) toggles OSD
        binding.playerView.setOnClickListener {
            if (binding.channelDrawer.visibility == View.VISIBLE) {
                closeDrawer()
            } else if (binding.qualityPanel.visibility == View.VISIBLE) {
                closeQualityPanel()
            } else if (binding.osdOverlay.visibility == View.VISIBLE) {
                hideOsd()
            } else {
                showOsd()
            }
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
        val idx = playlist.indexOfFirst { it.number == number }
        if (idx >= 0) {
            playChannel(idx, showZap = true)
        } else {
            // Try global channel list if user typed a number from another category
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
            val keyCode = event.keyCode
            val osdOpen = binding.osdOverlay.visibility == View.VISIBLE
            val drawerOpen = binding.channelDrawer.visibility == View.VISIBLE
            val qualityOpen = binding.qualityPanel.visibility == View.VISIBLE
            val errorOpen = binding.errorOverlay.visibility == View.VISIBLE

            // Always allow hardware Channel Up/Down zapping even if OSD/error is showing
            when (keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    playChannel(currentIndex + 1, showZap = true)
                    return true
                }
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    playChannel(currentIndex - 1, showZap = true)
                    return true
                }
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> {
                    if (osdOpen) hideOsd() else showOsd()
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_MUTE -> {
                    isMuted = !isMuted
                    player?.volume = if (isMuted) 0f else 1f
                    binding.btnMute.setImageResource(
                        if (isMuted) R.drawable.ic_volume_off else R.drawable.ic_volume_on
                    )
                    return true
                }
                KeyEvent.KEYCODE_VOICE_ASSIST, KeyEvent.KEYCODE_SEARCH -> {
                    startVoiceSearch()
                    return true
                }
            }

            // Direct 0-9 channel number entry (skip when typing inside drawer search box)
            val inDrawerSearch = currentFocus is android.widget.EditText
            if (!inDrawerSearch && keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) {
                val digit = keyCode - KeyEvent.KEYCODE_0
                if (numberBuffer.length < 4) numberBuffer.append(digit)
                binding.tvNumberEntry.text = getString(R.string.ch_badge, numberBuffer.toString())
                binding.tvNumberEntry.visibility = View.VISIBLE
                handler.removeCallbacks(numberTuneRunnable)
                handler.postDelayed(numberTuneRunnable, 1400L)
                return true
            }

            // Confirm pending number immediately on OK
            if (numberBuffer.isNotEmpty() && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)) {
                handler.removeCallbacks(numberTuneRunnable)
                numberTuneRunnable.run()
                return true
            }

            // When OSD, Drawer, Quality panel, and Error overlay are all closed -> effortless TV remote mode!
            if (!osdOpen && !drawerOpen && !qualityOpen && !errorOpen) {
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
                // Keep OSD alive while navigating controls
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
            binding.channelDrawer.visibility == View.VISIBLE -> closeDrawer()
            binding.qualityPanel.visibility == View.VISIBLE -> closeQualityPanel()
            binding.osdOverlay.visibility == View.VISIBLE -> hideOsd()
            else -> super.onBackPressed()
        }
    }

    companion object {
        const val EXTRA_INDEX = "extra_index"
        const val EXTRA_LIST_TITLE = "extra_list_title"

        @Volatile
        var activePlaylist: List<Channel> = emptyList()

        // Shared across zaps & player restarts to save RAM and reuse TCP/TLS connections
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
