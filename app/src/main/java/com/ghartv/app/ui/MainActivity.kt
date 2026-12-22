package com.ghartv.app.ui

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.ghartv.app.R
import com.ghartv.app.cast.CastManager
import com.ghartv.app.data.BackupManager
import com.ghartv.app.data.Channel
import com.ghartv.app.data.ChannelCategory
import com.ghartv.app.data.ChannelRepository
import com.ghartv.app.data.EpgRepository
import com.ghartv.app.data.HealthRepository
import com.ghartv.app.data.M3uParser
import com.ghartv.app.data.PrefsManager
import com.ghartv.app.data.UpdateManager
import com.ghartv.app.databinding.ActivityMainBinding
import com.ghartv.app.databinding.ViewHomeHeaderBinding
import com.ghartv.app.util.BrandText
import com.ghartv.app.util.LivePreviewPlayer
import com.ghartv.app.util.LocaleHelper
import com.ghartv.app.util.LogoLoader
import com.ghartv.app.util.NetworkHelper
import com.ghartv.app.util.SoundEffects
import com.ghartv.app.util.TimeFormat
import com.ghartv.app.util.TvHomeChannels
import com.ghartv.app.util.TvLauncherHelper
import com.ghartv.app.util.VoiceAction
import com.ghartv.app.util.VoiceQueryMatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@androidx.annotation.OptIn(UnstableApi::class)
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var headerBinding: ViewHomeHeaderBinding
    private lateinit var prefs: PrefsManager
    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var channelAdapter: ChannelAdapter
    private lateinit var livePreview: LivePreviewPlayer
    private lateinit var offlineController: OfflineOverlayController
    private lateinit var networkMonitor: NetworkHelper.Monitor
    private var channelsLoadedOnce = false
    private var heldForOfflineOnLaunch = false

    private var allChannels: List<Channel> = emptyList()
    private var visibleChannels: List<Channel> = emptyList()
    private var currentCategory: ChannelCategory = ChannelCategory.ALL
    private var searchQuery: String = ""
    private var autoPlayTriggered = false
    private var splashShown = false
    private var splashStartMs = 0L
    private var splashRingAnimator: ObjectAnimator? = null
    private var splashGlowAnimator: ObjectAnimator? = null
    private var updateCheckStarted = false
    private var lastBackPressMs = 0L

    private val rvLoc = IntArray(2)
    private val spacerLoc = IntArray(2)
    private var stickyPinned: Boolean = false

    private val handler = Handler(Looper.getMainLooper())
    private val hideUpdateToastRunnable = Runnable { fadeOutUpdateToast() }
    private val clockRunnable = object : Runnable {
        override fun run() {
            headerBinding.tvClock.text = TimeFormat.nowTime()
            handler.postDelayed(this, 15_000L)
        }
    }

    private val numberBuffer = StringBuilder()
    private val numberTuneRunnable = Runnable {
        val targetNum = numberBuffer.toString().toIntOrNull()
        numberBuffer.clear()
        if (targetNum != null) {
            tuneByChannelNumber(targetNum)
        }
    }

    private val healthListener = object : HealthRepository.Listener {
        override fun onHealthCheckFinished(total: Int, alive: Int, dead: Int, success: Boolean) {
            if (isFinishing || isDestroyed) return
            if (success) {
                applyFilter()
                if (dead > 0) {
                    val msg = if (prefs.hideDeadChannels) {
                        getString(R.string.toast_health_scan_done_hidden, dead)
                    } else {
                        getString(R.string.toast_health_scan_done, dead)
                    }
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private val castListener = object : CastManager.Listener {
        override fun onCastConnected(deviceName: String) {
            updateCastBanner()
            Toast.makeText(
                this@MainActivity,
                getString(R.string.cast_connected, deviceName),
                Toast.LENGTH_SHORT
            ).show()
        }

        override fun onCastDisconnected() {
            updateCastBanner()
            Toast.makeText(
                this@MainActivity,
                getString(R.string.cast_disconnected),
                Toast.LENGTH_SHORT
            ).show()
        }

        override fun onCastLoadFailed(message: String) {
            Toast.makeText(
                this@MainActivity,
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

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            BackupManager.exportToUri(this, uri, prefs).onSuccess {
                Toast.makeText(this, getString(R.string.toast_backup_exported), Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(
                    this,
                    getString(R.string.toast_backup_failed, err.message ?: "error"),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            BackupManager.importFromUri(this, uri, prefs).onSuccess {
                Toast.makeText(this, getString(R.string.toast_backup_imported), Toast.LENGTH_SHORT).show()
                ChannelRepository.clearCache(this)
                autoPlayTriggered = true
                recreate()
            }.onFailure { err ->
                Toast.makeText(
                    this,
                    getString(R.string.toast_backup_failed, err.message ?: "error"),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        LocaleHelper.applyLocale(this)
        super.onCreate(savedInstanceState)
        autoPlayTriggered = savedInstanceState?.getBoolean(KEY_AUTO_PLAY_DONE, false) == true
        splashShown = savedInstanceState?.getBoolean(KEY_SPLASH_SHOWN, false) == true
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Inflate with null root: rvChannels has no LayoutManager yet, and SingleHeaderAdapter
        // assigns MATCH_PARENT x WRAP_CONTENT RecyclerView.LayoutParams on bind/create.
        headerBinding = ViewHomeHeaderBinding.inflate(layoutInflater)
        BrandText.apply(headerBinding.tvHeaderBrand)
        BrandText.apply(binding.tvSplashTitle)

        prefs = PrefsManager(this)
        TvLauncherHelper.ensureDisabledOnPhone(this)
        SoundEffects.init(this)
        livePreview = LivePreviewPlayer(this)
        offlineController = OfflineOverlayController(
            context = this,
            scope = lifecycleScope,
            root = binding.noInternetInclude.noInternetOverlay,
            onBackOnline = { handleInternetRestored() }
        )
        networkMonitor = NetworkHelper.Monitor(this) { isConnected ->
            if (!isConnected) {
                lifecycleScope.launch {
                    val reachable = NetworkHelper.checkInternetReachable(this@MainActivity)
                    if (!reachable && !isFinishing && !isDestroyed) {
                        handleInternetLost()
                    }
                }
            } else if (offlineController.isVisible) {
                offlineController.hide()
                handleInternetRestored()
            }
        }
        if (!splashShown) {
            startSplashAnimations()
        } else {
            binding.splashOverlay.visibility = View.GONE
        }
        setupHeaderActions()
        setupCategories()
        setupFilterButtons()
        setupChannelsGrid()
        setupSearch()

        loadChannels()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleTvDeepLink(intent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val newSpanCount = computeSpanCount()
        val glm = binding.rvChannels.layoutManager as? GridLayoutManager
        if (glm != null && glm.spanCount != newSpanCount) {
            glm.spanCount = newSpanCount
            glm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int {
                    return if (position == 0) newSpanCount else 1
                }
            }
            binding.rvChannels.invalidateItemDecorations()
        }
        val padH = ((if (newConfig.orientation == Configuration.ORIENTATION_PORTRAIT) 16 else 38) *
            resources.displayMetrics.density).toInt()
        binding.rvChannels.setPadding(
            padH, binding.rvChannels.paddingTop, padH, binding.rvChannels.paddingBottom
        )
        binding.rvCategories.setPadding(
            padH, binding.rvCategories.paddingTop, padH, binding.rvCategories.paddingBottom
        )
        binding.searchBarContainer.setPadding(
            padH, binding.searchBarContainer.paddingTop, padH, binding.searchBarContainer.paddingBottom
        )
        binding.stickyCategoryBar.post { updateStickyCategoryPosition() }
    }

    private fun computeSpanCount(): Int = when {
        resources.configuration.screenWidthDp >= 900 -> 4
        resources.configuration.screenWidthDp >= 580 -> 3
        else -> 2
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_AUTO_PLAY_DONE, autoPlayTriggered)
        outState.putBoolean(KEY_SPLASH_SHOWN, splashShown)
    }

    override fun onResume() {
        super.onResume()
        handler.post(clockRunnable)
        CastManager.addListener(castListener)
        HealthRepository.addListener(healthListener)
        networkMonitor.start()
        updateCastBanner()
        updateFilterButtons()
        if (allChannels.isNotEmpty()) {
            refreshFavoritesAndContinue()
            applyFilter()
        }
        if (channelsLoadedOnce && splashShown) {
            if (!NetworkHelper.isOnline(this)) {
                lifecycleScope.launch {
                    val reachable = NetworkHelper.checkInternetReachable(this@MainActivity)
                    if (!reachable && !isFinishing && !isDestroyed) {
                        handleInternetLost()
                    }
                }
            } else if (offlineController.isVisible) {
                offlineController.hide()
                handleInternetRestored()
            }
        }
    }

    override fun onPause() {
        super.onPause()
        livePreview.stop()
        networkMonitor.stop()
        CastManager.removeListener(castListener)
        HealthRepository.removeListener(healthListener)
        handler.removeCallbacks(clockRunnable)
        handler.removeCallbacks(numberTuneRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        livePreview.release()
        offlineController.release()
        stopSplashAnimations()
        handler.removeCallbacks(hideUpdateToastRunnable)
    }

    private fun startSplashAnimations() {
        splashStartMs = System.currentTimeMillis()
        binding.splashOverlay.visibility = View.VISIBLE
        binding.splashOverlay.alpha = 1f
        binding.splashOverlay.scaleX = 1f
        binding.splashOverlay.scaleY = 1f

        splashRingAnimator?.cancel()
        splashRingAnimator = ObjectAnimator.ofFloat(binding.splashLoaderRing, View.ROTATION, 0f, 360f).apply {
            duration = 1600L
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            start()
        }

        splashGlowAnimator?.cancel()
        val scaleX = PropertyValuesHolder.ofFloat(View.SCALE_X, 0.92f, 1.12f)
        val scaleY = PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.92f, 1.12f)
        val alpha = PropertyValuesHolder.ofFloat(View.ALPHA, 0.65f, 1.0f)
        splashGlowAnimator = ObjectAnimator.ofPropertyValuesHolder(binding.splashGlow, scaleX, scaleY, alpha).apply {
            duration = 1300L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }

        binding.tvSplashTitle.alpha = 0f
        binding.tvSplashTitle.translationY = 16f
        binding.tvSplashTitle.animate().alpha(1f).translationY(0f).setDuration(420L).start()

        binding.tvSplashTagline.alpha = 0f
        binding.tvSplashTagline.animate().alpha(1f).setStartDelay(160L).setDuration(420L).start()
    }

    private fun stopSplashAnimations() {
        splashRingAnimator?.cancel()
        splashRingAnimator = null
        splashGlowAnimator?.cancel()
        splashGlowAnimator = null
    }

    private fun revealHomeFromSplash(onRevealed: () -> Unit) {
        if (splashShown || binding.splashOverlay.visibility != View.VISIBLE) {
            splashShown = true
            binding.splashOverlay.visibility = View.GONE
            onRevealed()
            return
        }
        splashShown = true
        binding.splashOverlay.animate()
            .alpha(0f)
            .scaleX(1.04f)
            .scaleY(1.04f)
            .setDuration(380L)
            .withEndAction {
                stopSplashAnimations()
                binding.splashOverlay.visibility = View.GONE
                onRevealed()
            }
            .start()
    }

    private fun checkForAppUpdateNotification() {
        if (updateCheckStarted) return
        updateCheckStarted = true
        lifecycleScope.launch {
            val result = UpdateManager.checkAppUpdate(prefs.updateManifestUrl)
            result.onSuccess { info ->
                if (info != null && info.versionCode > prefs.lastNotifiedUpdateCode) {
                    prefs.lastNotifiedUpdateCode = info.versionCode
                    showOneTimeUpdateToast(info.versionName)
                }
            }
        }
    }

    private fun showOneTimeUpdateToast(versionName: String) {
        if (isFinishing || isDestroyed) return
        handler.removeCallbacks(hideUpdateToastRunnable)
        binding.tvUpdateToastTitle.text = getString(R.string.update_toast_title, versionName)
        binding.updateToastBanner.visibility = View.VISIBLE
        binding.updateToastBanner.alpha = 0f
        binding.updateToastBanner.translationY = -18f
        binding.updateToastBanner.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(300L)
            .start()
        handler.postDelayed(hideUpdateToastRunnable, 3000L)
    }

    private fun fadeOutUpdateToast() {
        if (binding.updateToastBanner.visibility != View.VISIBLE) return
        binding.updateToastBanner.animate()
            .alpha(0f)
            .translationY(-12f)
            .setDuration(380L)
            .withEndAction { binding.updateToastBanner.visibility = View.GONE }
            .start()
    }

    private fun updateCastBanner() {
        if (CastManager.isCasting()) {
            val device = CastManager.connectedDeviceName() ?: "TV"
            headerBinding.tvCastBannerText.text = getString(R.string.cast_home_banner, device)
            headerBinding.castStatusBanner.visibility = View.VISIBLE
        } else {
            headerBinding.castStatusBanner.visibility = View.GONE
        }
    }

    private fun setupHeaderActions() {
        CastManager.setupCastButton(this, headerBinding.btnCast)
        headerBinding.btnCastBannerStop.setOnClickListener { CastManager.stopCasting() }

        binding.updateToastBanner.setOnClickListener {
            handler.removeCallbacks(hideUpdateToastRunnable)
            fadeOutUpdateToast()
            headerBinding.btnUpdate.performClick()
        }

        headerBinding.btnVoiceSearch.setOnClickListener { startVoiceSearch() }
        headerBinding.btnSearch.setOnClickListener { toggleSearchBar() }

        headerBinding.btnUpdate.setOnClickListener {
            UpdateDialog(
                context = this,
                scope = lifecycleScope,
                prefs = prefs,
                onChannelsUpdated = { updated ->
                    allChannels = updated
                    headerBinding.tvSubtitle.text = getString(R.string.app_subtitle_count, allChannels.size)
                    headerBinding.tvSyncStatus.text = getString(R.string.status_updated_count, updated.size)
                    refreshFavoritesAndContinue()
                    applyFilter()
                    syncTvLauncherRow()
                }
            ).show()
        }

        headerBinding.btnSettings.setOnClickListener {
            if (prefs.isParentalLockEnabled) {
                PinDialog(this, isSettingNewPin = false, expectedPin = prefs.parentalPin) {
                    openSettingsDialog()
                }.show()
            } else {
                openSettingsDialog()
            }
        }

        val darkColor = ContextCompat.getColor(this, R.color.text_dark)
        val whiteColor = ContextCompat.getColor(this, R.color.text_primary)

        headerBinding.btnVoiceSearch.setOnFocusChangeListener { _, hasFocus ->
            headerBinding.btnVoiceSearch.setColorFilter(if (hasFocus) darkColor else whiteColor)
        }
        headerBinding.btnSearch.setOnFocusChangeListener { _, hasFocus ->
            val c = if (hasFocus) darkColor else whiteColor
            headerBinding.tvSearchLabel.setTextColor(c)
            headerBinding.ivSearchIcon.setColorFilter(c)
        }
        headerBinding.btnUpdate.setOnFocusChangeListener { _, hasFocus ->
            val c = if (hasFocus) darkColor else whiteColor
            headerBinding.tvUpdateLabel.setTextColor(c)
            headerBinding.ivUpdateIcon.setColorFilter(c)
        }
        headerBinding.btnSettings.setOnFocusChangeListener { _, hasFocus ->
            headerBinding.btnSettings.setColorFilter(if (hasFocus) darkColor else whiteColor)
        }
        binding.btnClearSearch.setOnFocusChangeListener { _, hasFocus ->
            binding.btnClearSearch.setTextColor(if (hasFocus) darkColor else whiteColor)
        }
        headerBinding.btnLanguageFilter.setOnFocusChangeListener { _, hasFocus ->
            headerBinding.btnLanguageFilter.setTextColor(if (hasFocus) darkColor else whiteColor)
        }
        headerBinding.btnQuickFilterClean.setOnFocusChangeListener { _, hasFocus ->
            headerBinding.btnQuickFilterClean.setTextColor(if (hasFocus) darkColor else whiteColor)
        }
    }

    private fun openSettingsDialog() {
        livePreview.stop()
        SettingsDialog(
            context = this,
            prefs = prefs,
            onSaved = { playlistChanged, languageChanged, epgChanged, healthChanged ->
                if (languageChanged) {
                    if (playlistChanged) ChannelRepository.clearCache(this)
                    autoPlayTriggered = true
                    recreate()
                    return@SettingsDialog
                }
                updateVisibleCategories()
                updateFilterButtons()
                if (playlistChanged) {
                    ChannelRepository.clearCache(this)
                    refreshPlaylistFromNetwork(forceUserFeedback = true)
                } else {
                    applyFilter()
                    Toast.makeText(this, getString(R.string.toast_settings_saved), Toast.LENGTH_SHORT).show()
                }
                if (epgChanged) refreshEpgInBackground(force = true)
                if (healthChanged) refreshHealthInBackground(force = true)
            },
            onFavoritesCleared = {
                refreshFavoritesAndContinue()
                applyFilter()
                syncTvLauncherRow()
            },
            onExportBackup = { triggerExportBackup() },
            onImportBackup = { triggerImportBackup() },
            onToggleChanged = {
                updateFilterButtons()
                applyFilter()
            }
        ).show()
    }

    private fun triggerExportBackup() {
        try {
            exportBackupLauncher.launch(BackupManager.BACKUP_FILENAME)
        } catch (_: Throwable) {
            BackupManager.exportToLocalFile(this, prefs).onSuccess { file ->
                Toast.makeText(
                    this,
                    "${getString(R.string.toast_backup_exported)}\n${file.absolutePath}",
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure { err ->
                Toast.makeText(
                    this,
                    getString(R.string.toast_backup_failed, err.message ?: "error"),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun triggerImportBackup() {
        try {
            importBackupLauncher.launch(arrayOf("application/json", "*/*"))
        } catch (_: Throwable) {
            BackupManager.importFromLocalFile(this, prefs).onSuccess {
                Toast.makeText(this, getString(R.string.toast_backup_imported), Toast.LENGTH_SHORT).show()
                ChannelRepository.clearCache(this)
                autoPlayTriggered = true
                recreate()
            }.onFailure { err ->
                Toast.makeText(
                    this,
                    getString(R.string.toast_backup_failed, err.message ?: "error"),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun setupFilterButtons() {
        updateFilterButtons()

        headerBinding.btnLanguageFilter.setOnClickListener {
            val languages = listOf(PrefsManager.LANG_FILTER_ALL) + M3uParser.availableLanguages(allChannels)
            val labels = languages.map { lang ->
                if (lang == PrefsManager.LANG_FILTER_ALL) getString(R.string.lang_filter_all) else lang
            }.toTypedArray()
            val currentIdx = languages.indexOf(prefs.selectedLanguageFilter).coerceAtLeast(0)

            AlertDialog.Builder(this)
                .setTitle(R.string.settings_language)
                .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                    prefs.selectedLanguageFilter = languages[which]
                    updateFilterButtons()
                    applyFilter()
                    dialog.dismiss()
                }
                .setNegativeButton(R.string.voice_btn_cancel, null)
                .show()
        }

        headerBinding.btnQuickFilterClean.setOnClickListener {
            val currentlyClean = prefs.hideGeoBlocked || prefs.hideDeadChannels
            prefs.hideGeoBlocked = !currentlyClean
            prefs.hideDeadChannels = !currentlyClean
            updateFilterButtons()
            applyFilter()
        }
    }

    private fun updateFilterButtons() {
        val lang = prefs.selectedLanguageFilter
        val langLabel = if (lang == PrefsManager.LANG_FILTER_ALL) {
            getString(R.string.cat_all)
        } else lang
        headerBinding.btnLanguageFilter.text = getString(R.string.lang_filter_label, langLabel)

        val cleanOn = prefs.hideGeoBlocked || prefs.hideDeadChannels
        headerBinding.btnQuickFilterClean.text = getString(
            R.string.btn_hide_geo_dead,
            getString(if (cleanOn) R.string.filter_clean else R.string.filter_all_shown)
        )
    }

    private fun visibleCategoriesList(): List<ChannelCategory> {
        return ChannelCategory.entries.filter { !prefs.isCategoryHidden(it) }
    }

    private fun setupCategories() {
        categoryAdapter = CategoryAdapter(visibleCategoriesList()) { selected ->
            currentCategory = selected
            applyFilter()
        }
        binding.rvCategories.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvCategories.adapter = categoryAdapter
        binding.stickyCategoryBar.post { updateStickyCategoryPosition() }
    }

    private fun updateStickyCategoryPosition() {
        val spacer = headerBinding.categorySpacer
        val pinned: Boolean
        if (!spacer.isAttachedToWindow) {
            binding.stickyCategoryBar.translationY = 0f
            pinned = true
        } else {
            binding.rvChannels.getLocationInWindow(rvLoc)
            spacer.getLocationInWindow(spacerLoc)
            val rawY = (spacerLoc[1] - rvLoc[1]).toFloat()
            if (rawY <= 2f) {
                binding.stickyCategoryBar.translationY = 0f
                pinned = true
            } else {
                binding.stickyCategoryBar.translationY = rawY
                pinned = false
            }
        }
        if (pinned != stickyPinned) {
            stickyPinned = pinned
            if (pinned) {
                binding.stickyCategoryBar.setBackgroundColor(android.graphics.Color.parseColor("#F009090C"))
                binding.stickyCategoryDivider.visibility = View.VISIBLE
            } else {
                binding.stickyCategoryBar.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                binding.stickyCategoryDivider.visibility = View.INVISIBLE
            }
        }
    }

    private fun updateVisibleCategories() {
        val cats = visibleCategoriesList()
        if (!cats.contains(currentCategory)) currentCategory = ChannelCategory.ALL
        categoryAdapter.submitCategories(cats, currentCategory)
    }

    private fun setupChannelsGrid() {
        channelAdapter = ChannelAdapter(
            prefs = prefs,
            onPlay = { _, list, index ->
                val title = if (searchQuery.isNotEmpty()) {
                    getString(R.string.search_heading, searchQuery)
                } else {
                    currentCategory.localizedName(this)
                }
                launchPlayer(list, index, title)
            },
            onChannelActions = { ch -> showChannelActionsDialog(ch) },
            onPreviewFocus = { ch, container, badge ->
                if (prefs.livePreviewEnabled &&
                    !isFinishing &&
                    !isDestroyed &&
                    binding.splashOverlay.visibility != View.VISIBLE &&
                    !offlineController.isVisible
                ) {
                    livePreview.schedulePreview(ch, container, badge)
                }
            },
            onPreviewClear = { container ->
                livePreview.clearIfMatches(container)
            }
        )
        val spanCount = computeSpanCount()
        val gridLayoutManager = GridLayoutManager(this, spanCount)
        gridLayoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int {
                return if (position == 0) spanCount else 1
            }
        }
        binding.rvChannels.layoutManager = gridLayoutManager
        binding.rvChannels.setHasFixedSize(false)
        binding.rvChannels.itemAnimator = null
        binding.rvChannels.adapter = ConcatAdapter(
            SingleHeaderAdapter(headerBinding.root),
            channelAdapter
        )
        binding.rvChannels.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                updateStickyCategoryPosition()
            }
        })
        headerBinding.root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            binding.stickyCategoryBar.post { updateStickyCategoryPosition() }
        }
    }

    private fun showChannelActionsDialog(ch: Channel) {
        val isFav = prefs.isFavorite(ch.stableKey)
        val actions = ArrayList<Pair<String, () -> Unit>>()
        actions.add(getString(R.string.fav_action_play) to {
            val idx = allChannels.indexOfFirst { it.stableKey == ch.stableKey }.coerceAtLeast(0)
            launchPlayer(allChannels, idx, ChannelCategory.ALL.localizedName(this))
        })
        if (isFav) {
            actions.add(getString(R.string.fav_action_pin_top) to {
                prefs.pinFavoriteToTop(ch.stableKey)
                Toast.makeText(this, getString(R.string.toast_fav_moved), Toast.LENGTH_SHORT).show()
                applyFilter()
                syncTvLauncherRow()
            })
            actions.add(getString(R.string.fav_action_move_up) to {
                if (prefs.moveFavorite(ch.stableKey, -1)) {
                    Toast.makeText(this, getString(R.string.toast_fav_moved), Toast.LENGTH_SHORT).show()
                    applyFilter()
                    syncTvLauncherRow()
                }
            })
            actions.add(getString(R.string.fav_action_move_down) to {
                if (prefs.moveFavorite(ch.stableKey, +1)) {
                    Toast.makeText(this, getString(R.string.toast_fav_moved), Toast.LENGTH_SHORT).show()
                    applyFilter()
                    syncTvLauncherRow()
                }
            })
            actions.add(getString(R.string.fav_action_remove) to { toggleFavorite(ch) })
        } else {
            actions.add(getString(R.string.fav_action_add) to { toggleFavorite(ch) })
        }

        val labels = actions.map { it.first }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.fav_actions_title, ch.name))
            .setItems(labels) { _, which -> actions[which].second() }
            .setNegativeButton(R.string.voice_btn_cancel, null)
            .show()
    }

    private fun setupSearch() {
        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val next = s?.toString()?.trim().orEmpty()
                if (next != searchQuery) {
                    searchQuery = next
                    applyFilter()
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.etSearch.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_ACTION_GO ||
                (event?.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_ENTER)
            ) {
                hideKeyboard()
                focusFirstChannelOrGrid()
                true
            } else {
                false
            }
        }

        binding.etSearch.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                hideKeyboard()
                focusFirstChannelOrGrid()
                true
            } else {
                false
            }
        }

        binding.etSearch.setOnClickListener {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(binding.etSearch, InputMethodManager.SHOW_IMPLICIT)
        }

        binding.btnClearSearch.setOnClickListener {
            if (binding.etSearch.text.isNullOrEmpty()) {
                if (searchQuery.isNotEmpty()) {
                    searchQuery = ""
                    applyFilter()
                }
            } else {
                binding.etSearch.setText("")
            }
            binding.etSearch.requestFocus()
        }
    }

    private fun focusFirstChannelOrGrid() {
        val firstCard = binding.rvChannels.layoutManager?.findViewByPosition(1)
        (firstCard ?: binding.rvChannels).requestFocus()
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
        hideKeyboard()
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
            if (binding.searchBarContainer.visibility != View.VISIBLE) {
                toggleSearchBar()
            }
        }
    }

    private fun handleVoiceQuery(spoken: String) {
        when (val action = VoiceQueryMatcher.resolve(spoken, allChannels)) {
            is VoiceAction.TuneNumber -> tuneByChannelNumber(action.number)
            is VoiceAction.PlayChannel -> {
                val idx = allChannels.indexOfFirst { it.stableKey == action.channel.stableKey }
                if (idx >= 0) {
                    Toast.makeText(
                        this,
                        getString(R.string.voice_opening_channel, action.channel.name),
                        Toast.LENGTH_SHORT
                    ).show()
                    launchPlayer(allChannels, idx, ChannelCategory.ALL.localizedName(this@MainActivity))
                }
            }
            is VoiceAction.OpenCategory -> {
                if (prefs.isCategoryHidden(action.category)) return
                binding.searchBarContainer.visibility = View.GONE
                val clearingText = !binding.etSearch.text.isNullOrEmpty()
                searchQuery = ""
                currentCategory = action.category
                categoryAdapter.select(action.category)
                val catPos = visibleCategoriesList().indexOf(action.category)
                if (catPos >= 0) binding.rvCategories.scrollToPosition(catPos)
                if (clearingText) {
                    binding.etSearch.setText("")
                }
                applyFilter()
                Toast.makeText(
                    this,
                    getString(R.string.voice_showing_results, action.category.localizedName(this)),
                    Toast.LENGTH_SHORT
                ).show()
            }
            is VoiceAction.FilterQuery -> {
                binding.rvChannels.scrollToPosition(0)
                binding.searchBarContainer.visibility = View.VISIBLE
                binding.etSearch.setText(action.query)
                binding.etSearch.setSelection(action.query.length)
                binding.stickyCategoryBar.post { updateStickyCategoryPosition() }
                Toast.makeText(
                    this,
                    getString(R.string.voice_showing_results, action.query),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun toggleSearchBar() {
        if (binding.searchBarContainer.visibility == View.VISIBLE) {
            hideKeyboard()
            binding.searchBarContainer.visibility = View.GONE
            if (!binding.etSearch.text.isNullOrEmpty()) {
                binding.etSearch.setText("")
            } else if (searchQuery.isNotEmpty()) {
                searchQuery = ""
                applyFilter()
            }
            binding.stickyCategoryBar.post { updateStickyCategoryPosition() }
            headerBinding.btnSearch.post {
                if (!isFinishing && !isDestroyed) headerBinding.btnSearch.requestFocus()
            }
        } else {
            binding.rvChannels.scrollToPosition(0)
            binding.searchBarContainer.visibility = View.VISIBLE
            binding.stickyCategoryBar.post { updateStickyCategoryPosition() }
            binding.etSearch.post {
                if (isFinishing || isDestroyed || binding.searchBarContainer.visibility != View.VISIBLE) return@post
                binding.etSearch.requestFocus()
                binding.etSearch.post {
                    if (binding.etSearch.hasFocus()) {
                        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
                        imm?.showSoftInput(binding.etSearch, InputMethodManager.SHOW_IMPLICIT)
                    }
                }
            }
        }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etSearch.windowToken, 0)
    }

    private fun loadChannels() {
        lifecycleScope.launch {
            headerBinding.tvSyncStatus.text = getString(R.string.status_loading_channels)
            val initial = ChannelRepository.loadInitialChannels(this@MainActivity)
            allChannels = initial
            headerBinding.tvSubtitle.text = getString(R.string.app_subtitle_count, allChannels.size)
            refreshFavoritesAndContinue()
            applyFilter()
            headerBinding.tvSyncStatus.text = ""
            channelsLoadedOnce = true

            val online = NetworkHelper.checkInternetReachable(this@MainActivity)

            if (!splashShown) {
                val elapsed = System.currentTimeMillis() - splashStartMs
                val remaining = (SPLASH_MIN_DURATION_MS - elapsed).coerceAtLeast(0L)
                if (remaining > 0L) delay(remaining)
            }

            if (!online) {
                heldForOfflineOnLaunch = true
                livePreview.stop()
                offlineController.showImmediate()
                revealHomeFromSplash {
                    if (isFinishing || isDestroyed) return@revealHomeFromSplash
                    offlineController.showImmediate()
                }
                return@launch
            }

            proceedAfterOnline()
        }
    }

    private fun proceedAfterOnline() {
        if (isFinishing || isDestroyed) return

        if (handleTvDeepLink(intent)) {
            stopSplashAnimations()
            binding.splashOverlay.visibility = View.GONE
            splashShown = true
            return
        }

        if (!autoPlayTriggered && prefs.autoPlayLastChannel && allChannels.isNotEmpty()) {
            val lastKey = prefs.lastChannelKey
            val idx = allChannels.indexOfFirst { it.stableKey == lastKey }
            if (idx >= 0) {
                autoPlayTriggered = true
                stopSplashAnimations()
                binding.splashOverlay.visibility = View.GONE
                splashShown = true
                launchPlayer(allChannels, idx, ChannelCategory.ALL.localizedName(this@MainActivity))
                return
            }
        }

        revealHomeFromSplash {
            if (isFinishing || isDestroyed) return@revealHomeFromSplash
            binding.rvChannels.postDelayed({
                if (isFinishing || isDestroyed || offlineController.isVisible) return@postDelayed
                val firstCard = binding.rvChannels.layoutManager?.findViewByPosition(1)
                firstCard?.requestFocus() ?: binding.rvCategories.requestFocus()
            }, 80L)
            checkForAppUpdateNotification()
        }

        if (ChannelRepository.shouldAutoRefresh(prefs)) {
            refreshPlaylistFromNetwork(forceUserFeedback = false)
        }
        refreshEpgInBackground(force = false)
        refreshHealthInBackground(force = false)
        syncTvLauncherRow()
    }

    private fun handleInternetLost() {
        if (isFinishing || isDestroyed) return
        livePreview.stop()
        if (binding.splashOverlay.visibility == View.VISIBLE) {
            heldForOfflineOnLaunch = true
            return
        }
        hideKeyboard()
        offlineController.show()
    }

    private fun handleInternetRestored() {
        if (isFinishing || isDestroyed) return
        if (heldForOfflineOnLaunch) {
            heldForOfflineOnLaunch = false
            proceedAfterOnline()
            return
        }
        binding.rvChannels.postDelayed({
            if (isFinishing || isDestroyed || offlineController.isVisible) return@postDelayed
            val firstCard = binding.rvChannels.layoutManager?.findViewByPosition(1)
            firstCard?.requestFocus() ?: binding.rvCategories.requestFocus()
        }, 100L)
        if (ChannelRepository.shouldAutoRefresh(prefs)) {
            refreshPlaylistFromNetwork(forceUserFeedback = false)
        }
        refreshEpgInBackground(force = false)
        refreshHealthInBackground(force = false)
        checkForAppUpdateNotification()
    }

    private fun handleTvDeepLink(launchIntent: Intent?): Boolean {
        val key = launchIntent?.getStringExtra(TvHomeChannels.EXTRA_CHANNEL_KEY) ?: return false
        if (allChannels.isEmpty()) return false
        val idx = allChannels.indexOfFirst { it.stableKey == key }
        if (idx >= 0) {
            launchIntent.removeExtra(TvHomeChannels.EXTRA_CHANNEL_KEY)
            autoPlayTriggered = true
            launchPlayer(allChannels, idx, ChannelCategory.ALL.localizedName(this))
            return true
        }
        return false
    }

    private fun refreshEpgInBackground(force: Boolean) {
        if (!force && !EpgRepository.shouldRefresh(prefs)) return
        if (prefs.epgUrl.isBlank()) {
            EpgRepository.clear()
            return
        }
        lifecycleScope.launch {
            val ids = allChannels.map { it.id }.filter { it.isNotBlank() }.toSet()
            EpgRepository.refresh(this@MainActivity, prefs.epgUrl, ids).onSuccess { count ->
                if (count > 0) applyFilter()
            }
        }
    }

    private fun refreshHealthInBackground(force: Boolean) {
        if (force || HealthRepository.shouldRefresh(prefs)) {
            if (prefs.healthUrl.isNotBlank()) {
                lifecycleScope.launch {
                    HealthRepository.refresh(this@MainActivity, prefs.healthUrl).onSuccess { deadCount ->
                        if (deadCount > 0 && prefs.hideDeadChannels) applyFilter()
                    }
                }
            }
        }
        if (allChannels.isNotEmpty() && (force || HealthRepository.shouldRunAutoCheck(prefs))) {
            HealthRepository.startAutoHealthCheck(this, allChannels, force = force)
        }
    }

    private fun syncTvLauncherRow() {
        if (allChannels.isEmpty()) return
        lifecycleScope.launch {
            TvHomeChannels.syncFavoritesRow(this@MainActivity, allChannels, prefs)
        }
    }

    private fun refreshPlaylistFromNetwork(forceUserFeedback: Boolean) {
        lifecycleScope.launch {
            headerBinding.pbSync.visibility = View.VISIBLE
            headerBinding.tvSyncStatus.text = getString(R.string.status_updating_channels)

            val result = ChannelRepository.refreshFromNetwork(this@MainActivity, prefs.playlistUrl)
            headerBinding.pbSync.visibility = View.GONE

            result.onSuccess { updated ->
                allChannels = updated
                headerBinding.tvSubtitle.text = getString(R.string.app_subtitle_count, allChannels.size)
                headerBinding.tvSyncStatus.text = getString(R.string.status_updated_count, updated.size)
                refreshFavoritesAndContinue()
                applyFilter()
                syncTvLauncherRow()
                if (prefs.autoHealthCheckEnabled) {
                    HealthRepository.startAutoHealthCheck(this@MainActivity, updated, force = true)
                }
                if (forceUserFeedback) {
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.toast_updated_channels, updated.size),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }.onFailure { err ->
                headerBinding.tvSyncStatus.text = getString(R.string.status_offline_list)
                if (forceUserFeedback) {
                    Toast.makeText(
                        this@MainActivity,
                        getString(
                            R.string.toast_refresh_failed,
                            err.message ?: getString(R.string.check_internet)
                        ),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun applyFilter() {
        val orderedFavs = prefs.getOrderedFavorites()
        val favSet = orderedFavs.toSet()
        val langFilter = prefs.selectedLanguageFilter
        val hideGeo = prefs.hideGeoBlocked
        val hideDead = prefs.hideDeadChannels
        val query = searchQuery.lowercase()

        var filtered = allChannels.filter { ch ->
            if (prefs.isCategoryHidden(ch.category)) return@filter false
            if (hideGeo && ch.isGeoBlocked) return@filter false
            if (hideDead && HealthRepository.isKnownDead(prefs, ch)) return@filter false

            val langMatch = langFilter == PrefsManager.LANG_FILTER_ALL ||
                ch.language.equals(langFilter, ignoreCase = true)

            val categoryMatch = when {
                query.isNotEmpty() -> true
                currentCategory == ChannelCategory.ALL -> true
                currentCategory == ChannelCategory.FAVORITES -> favSet.contains(ch.stableKey)
                else -> ch.category == currentCategory
            }
            val queryMatch = if (query.isEmpty()) true else {
                ch.name.lowercase().contains(query) ||
                    ch.category.matchesSearch(query) ||
                    ch.language.lowercase().contains(query) ||
                    ch.number.toString() == query
            }
            langMatch && categoryMatch && queryMatch
        }

        // Preserve pinned #1..#N ordering inside Favorites tab
        if (currentCategory == ChannelCategory.FAVORITES && query.isEmpty()) {
            val rankMap = orderedFavs.withIndex().associate { it.value to it.index }
            filtered = filtered.sortedBy { rankMap[it.stableKey] ?: Int.MAX_VALUE }
        }

        visibleChannels = filtered
        channelAdapter.submitList(visibleChannels, orderedFavs)

        headerBinding.tvCategoryHeading.text = if (query.isNotEmpty()) {
            getString(R.string.search_heading, searchQuery)
        } else {
            getString(R.string.category_heading, currentCategory.localizedName(this))
        }
        headerBinding.tvChannelCount.text = "(${visibleChannels.size})"

        if (visibleChannels.isEmpty()) {
            headerBinding.tvEmptyState.visibility = View.VISIBLE
            headerBinding.tvEmptyState.text = if (currentCategory == ChannelCategory.FAVORITES && query.isEmpty()) {
                getString(R.string.no_favorites_yet)
            } else {
                getString(R.string.no_channels_in_category)
            }
        } else {
            headerBinding.tvEmptyState.visibility = View.GONE
        }
        binding.stickyCategoryBar.post { updateStickyCategoryPosition() }
    }

    private fun toggleFavorite(channel: Channel) {
        val added = prefs.toggleFavorite(channel.stableKey)
        val msg = getString(
            if (added) R.string.toast_fav_added else R.string.toast_fav_removed,
            channel.name
        )
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        if (currentCategory == ChannelCategory.FAVORITES) {
            applyFilter()
        } else {
            channelAdapter.updateSingleFavorite(channel.stableKey, prefs.getOrderedFavorites())
        }
        syncTvLauncherRow()
    }

    private fun refreshFavoritesAndContinue() {
        // Continue Watching Cinema Hero Card
        val lastKey = prefs.lastChannelKey
        val lastIdx = allChannels.indexOfFirst { it.stableKey == lastKey }
        if (lastIdx >= 0) {
            val ch = allChannels[lastIdx]
            headerBinding.continueBanner.visibility = View.VISIBLE
            headerBinding.tvContinueName.text = ch.name
            headerBinding.tvContinueMeta.text = "CH ${ch.number.toString().padStart(2, '0')}  •  ${ch.category.localizedName(this)}  •  ${ch.language}"
            LogoLoader.load(ch, headerBinding.ivContinueLogo, headerBinding.tvContinueFallback)
            headerBinding.continueBanner.setOnFocusChangeListener { v, hasFocus ->
                v.animate()
                    .scaleX(if (hasFocus) 1.015f else 1.0f)
                    .scaleY(if (hasFocus) 1.015f else 1.0f)
                    .setDuration(140)
                    .start()
            }
            headerBinding.continueBanner.setOnClickListener {
                launchPlayer(allChannels, lastIdx, ChannelCategory.ALL.localizedName(this))
            }
        } else {
            headerBinding.continueBanner.visibility = View.GONE
        }
    }

    private fun launchPlayer(playlist: List<Channel>, startIndex: Int, listTitle: String) {
        if (playlist.isEmpty()) return
        livePreview.stop()
        handler.removeCallbacks(numberTuneRunnable)
        numberBuffer.clear()

        val safeIdx = startIndex.coerceIn(0, playlist.lastIndex)
        val ch = playlist[safeIdx]
        prefs.recordWatched(ch.stableKey)

        PlayerActivity.activePlaylist = playlist
        val intent = Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_INDEX, safeIdx)
            putExtra(PlayerActivity.EXTRA_LIST_TITLE, listTitle)
        }
        startActivity(intent)
    }

    private fun tuneByChannelNumber(number: Int) {
        if (prefs.dialFavoritesFirst && number in 1..10) {
            val favKey = prefs.getOrderedFavorites().getOrNull(number - 1)
            if (favKey != null) {
                val favIdx = allChannels.indexOfFirst { it.stableKey == favKey }
                if (favIdx >= 0) {
                    launchPlayer(allChannels, favIdx, ChannelCategory.FAVORITES.localizedName(this))
                    return
                }
            }
        }
        val idx = allChannels.indexOfFirst { it.number == number }
        if (idx >= 0) {
            launchPlayer(allChannels, idx, ChannelCategory.ALL.localizedName(this))
        } else {
            Toast.makeText(this, getString(R.string.toast_channel_not_found, number), Toast.LENGTH_SHORT).show()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (binding.splashOverlay.visibility == View.VISIBLE) {
                return event.keyCode != KeyEvent.KEYCODE_BACK
            }
            if (offlineController.isVisible) {
                SoundEffects.playForKeyEvent(event, prefs)
                return super.dispatchKeyEvent(event)
            }
            SoundEffects.playForKeyEvent(event, prefs)
            val inTextField = currentFocus is android.widget.EditText
            if (!inTextField && event.keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) {
                val digit = event.keyCode - KeyEvent.KEYCODE_0
                if (numberBuffer.length < 4) {
                    numberBuffer.append(digit)
                }
                Toast.makeText(
                    this,
                    getString(R.string.toast_tuning_channel, numberBuffer.toString()),
                    Toast.LENGTH_SHORT
                ).show()
                handler.removeCallbacks(numberTuneRunnable)
                handler.postDelayed(numberTuneRunnable, 1300L)
                return true
            }
            if (numberBuffer.isNotEmpty() &&
                (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER)
            ) {
                handler.removeCallbacks(numberTuneRunnable)
                numberTuneRunnable.run()
                return true
            }
            if (event.keyCode == KeyEvent.KEYCODE_VOICE_ASSIST ||
                (!inTextField && event.keyCode == KeyEvent.KEYCODE_SEARCH)
            ) {
                startVoiceSearch()
                return true
            }
            if (event.keyCode == KeyEvent.KEYCODE_CHANNEL_UP || event.keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN) {
                val lastIdx = allChannels.indexOfFirst { it.stableKey == prefs.lastChannelKey }.coerceAtLeast(0)
                if (allChannels.isNotEmpty()) {
                    launchPlayer(allChannels, lastIdx, ChannelCategory.ALL.localizedName(this))
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (numberBuffer.isNotEmpty()) {
            handler.removeCallbacks(numberTuneRunnable)
            numberBuffer.clear()
            return
        }
        if (binding.searchBarContainer.visibility == View.VISIBLE) {
            toggleSearchBar()
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastBackPressMs < 2000L) {
            super.onBackPressed()
        } else {
            lastBackPressMs = now
            Toast.makeText(this, getString(R.string.toast_back_to_exit), Toast.LENGTH_SHORT).show()
        }
    }

    /** Wraps the inflated home header so it scrolls smoothly with channels inside ConcatAdapter. */
    private class SingleHeaderAdapter(
        private val headerView: View
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        override fun getItemCount(): Int = 1

        override fun getItemViewType(position: Int): Int = HEADER_VIEW_TYPE

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            (headerView.parent as? ViewGroup)?.removeView(headerView)
            headerView.layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            return object : RecyclerView.ViewHolder(headerView) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit

        companion object {
            const val HEADER_VIEW_TYPE = 999
        }
    }

    companion object {
        private const val KEY_AUTO_PLAY_DONE = "key_auto_play_done"
        private const val KEY_SPLASH_SHOWN = "key_splash_shown"
        private const val SPLASH_MIN_DURATION_MS = 1450L
    }
}
