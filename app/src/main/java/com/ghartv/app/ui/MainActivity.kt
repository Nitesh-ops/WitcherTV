package com.ghartv.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.ghartv.app.R
import com.ghartv.app.data.Channel
import com.ghartv.app.data.ChannelCategory
import com.ghartv.app.data.ChannelRepository
import com.ghartv.app.data.PrefsManager
import com.ghartv.app.data.QualityMode
import com.ghartv.app.databinding.ActivityMainBinding
import com.ghartv.app.util.LocaleHelper
import com.ghartv.app.util.TimeFormat
import com.ghartv.app.util.VoiceAction
import com.ghartv.app.util.VoiceQueryMatcher
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PrefsManager
    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var channelAdapter: ChannelAdapter

    private var allChannels: List<Channel> = emptyList()
    private var visibleChannels: List<Channel> = emptyList()
    private var currentCategory: ChannelCategory = ChannelCategory.ALL
    private var searchQuery: String = ""
    private var autoPlayTriggered = false
    private var lastBackPressMs = 0L

    private val handler = Handler(Looper.getMainLooper())
    private val clockRunnable = object : Runnable {
        override fun run() {
            binding.tvClock.text = TimeFormat.nowTime()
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

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            openVoiceDialog()
        } else {
            // Even without inline mic permission, try system speech intent (handled by OS/remote!)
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
        autoPlayTriggered = savedInstanceState?.getBoolean(KEY_AUTO_PLAY_DONE, false) == true
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        setupHeaderActions()
        setupCategories()
        setupChannelsGrid()
        setupSearch()

        loadChannels()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_AUTO_PLAY_DONE, autoPlayTriggered)
    }

    override fun onResume() {
        super.onResume()
        handler.post(clockRunnable)
        updateQualityButton()
        if (allChannels.isNotEmpty()) {
            refreshFavoritesAndContinue()
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(clockRunnable)
        handler.removeCallbacks(numberTuneRunnable)
    }

    private fun setupHeaderActions() {
        updateQualityButton()

        binding.btnHomeQuality.setOnClickListener {
            val modes = QualityMode.entries
            val nextIdx = (modes.indexOf(prefs.qualityMode) + 1) % modes.size
            prefs.qualityMode = modes[nextIdx]
            updateQualityButton()
            Toast.makeText(
                this,
                getString(R.string.toast_quality_set, prefs.qualityMode.localizedLabel(this)),
                Toast.LENGTH_SHORT
            ).show()
        }

        binding.btnVoiceSearch.setOnClickListener { startVoiceSearch() }
        binding.btnSearch.setOnClickListener { toggleSearchBar() }

        binding.btnUpdate.setOnClickListener {
            UpdateDialog(
                context = this,
                scope = lifecycleScope,
                prefs = prefs,
                onChannelsUpdated = { updated ->
                    allChannels = updated
                    binding.tvSubtitle.text = getString(R.string.app_subtitle_count, allChannels.size)
                    binding.tvSyncStatus.text = getString(R.string.status_updated_count, updated.size)
                    refreshFavoritesAndContinue()
                    applyFilter()
                }
            ).show()
        }

        binding.btnSettings.setOnClickListener {
            SettingsDialog(
                context = this,
                prefs = prefs,
                onSaved = { playlistChanged, languageChanged ->
                    if (languageChanged) {
                        if (playlistChanged) {
                            ChannelRepository.clearCache(this)
                        }
                        // Prevent language switch recreation from auto-launching last channel
                        autoPlayTriggered = true
                        recreate()
                        return@SettingsDialog
                    }
                    updateQualityButton()
                    if (playlistChanged) {
                        ChannelRepository.clearCache(this)
                        refreshPlaylistFromNetwork(forceUserFeedback = true)
                    } else {
                        Toast.makeText(this, getString(R.string.toast_settings_saved), Toast.LENGTH_SHORT).show()
                    }
                },
                onFavoritesCleared = {
                    refreshFavoritesAndContinue()
                    applyFilter()
                }
            ).show()
        }

        val darkColor = ContextCompat.getColor(this, R.color.text_dark)
        val whiteColor = ContextCompat.getColor(this, R.color.text_primary)

        binding.btnHomeQuality.setOnFocusChangeListener { _, hasFocus ->
            binding.btnHomeQuality.setTextColor(if (hasFocus) darkColor else whiteColor)
        }
        binding.btnVoiceSearch.setOnFocusChangeListener { _, hasFocus ->
            binding.btnVoiceSearch.setColorFilter(if (hasFocus) darkColor else whiteColor)
        }
        binding.btnSearch.setOnFocusChangeListener { _, hasFocus ->
            val c = if (hasFocus) darkColor else whiteColor
            binding.tvSearchLabel.setTextColor(c)
            binding.ivSearchIcon.setColorFilter(c)
        }
        binding.btnUpdate.setOnFocusChangeListener { _, hasFocus ->
            val c = if (hasFocus) darkColor else whiteColor
            binding.tvUpdateLabel.setTextColor(c)
            binding.ivUpdateIcon.setColorFilter(c)
        }
        binding.btnSettings.setOnFocusChangeListener { _, hasFocus ->
            binding.btnSettings.setColorFilter(if (hasFocus) darkColor else whiteColor)
        }
        binding.btnClearSearch.setOnFocusChangeListener { _, hasFocus ->
            binding.btnClearSearch.setTextColor(if (hasFocus) darkColor else whiteColor)
        }
    }

    private fun updateQualityButton() {
        binding.btnHomeQuality.text = getString(
            R.string.quality_button,
            prefs.qualityMode.localizedShortLabel(this)
        )
    }

    private fun setupCategories() {
        categoryAdapter = CategoryAdapter(ChannelCategory.entries.toList()) { selected ->
            currentCategory = selected
            applyFilter()
        }
        binding.rvCategories.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvCategories.adapter = categoryAdapter
    }

    private fun setupChannelsGrid() {
        channelAdapter = ChannelAdapter(
            onPlay = { _, list, index ->
                val title = if (searchQuery.isNotEmpty()) {
                    getString(R.string.search_heading, searchQuery)
                } else {
                    currentCategory.localizedName(this)
                }
                launchPlayer(list, index, title)
            },
            onToggleFavorite = { ch -> toggleFavorite(ch) }
        )
        val spanCount = when {
            resources.configuration.screenWidthDp >= 900 -> 4
            resources.configuration.screenWidthDp >= 580 -> 3
            else -> 2
        }
        binding.rvChannels.layoutManager = GridLayoutManager(this, spanCount)
        binding.rvChannels.setHasFixedSize(false)
        binding.rvChannels.itemAnimator = null // Snappier on low-RAM Mi TV 4A
        binding.rvChannels.adapter = channelAdapter
    }

    private fun setupSearch() {
        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim().orEmpty()
                applyFilter()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                binding.rvChannels.requestFocus()
                true
            } else false
        }

        binding.btnClearSearch.setOnClickListener {
            binding.etSearch.setText("")
            searchQuery = ""
            hideKeyboard()
            applyFilter()
        }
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
            is VoiceAction.TuneNumber -> {
                tuneByChannelNumber(action.number)
            }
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
                searchQuery = ""
                binding.etSearch.setText("")
                binding.searchBarContainer.visibility = View.GONE
                currentCategory = action.category
                categoryAdapter.select(action.category)
                val catPos = ChannelCategory.entries.indexOf(action.category)
                if (catPos >= 0) binding.rvCategories.scrollToPosition(catPos)
                applyFilter()
                Toast.makeText(
                    this,
                    getString(R.string.voice_showing_results, action.category.localizedName(this)),
                    Toast.LENGTH_SHORT
                ).show()
            }
            is VoiceAction.FilterQuery -> {
                binding.searchBarContainer.visibility = View.VISIBLE
                binding.etSearch.setText(action.query)
                searchQuery = action.query
                applyFilter()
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
            binding.searchBarContainer.visibility = View.GONE
            binding.etSearch.setText("")
            searchQuery = ""
            hideKeyboard()
            applyFilter()
        } else {
            binding.searchBarContainer.visibility = View.VISIBLE
            binding.etSearch.requestFocus()
            val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(binding.etSearch, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etSearch.windowToken, 0)
    }

    private fun loadChannels() {
        lifecycleScope.launch {
            binding.tvSyncStatus.text = getString(R.string.status_loading_channels)
            val initial = ChannelRepository.loadInitialChannels(this@MainActivity)
            allChannels = initial
            binding.tvSubtitle.text = getString(R.string.app_subtitle_count, allChannels.size)
            refreshFavoritesAndContinue()
            applyFilter()
            binding.tvSyncStatus.text = ""

            // Focus first channel card right away so parents can press OK immediately
            binding.rvChannels.postDelayed({
                if (isFinishing || isDestroyed) return@postDelayed
                val firstCard = binding.rvChannels.layoutManager?.findViewByPosition(0)
                firstCard?.requestFocus() ?: binding.rvCategories.requestFocus()
            }, 120L)

            // Optional auto-play last watched channel for parents
            if (!autoPlayTriggered && prefs.autoPlayLastChannel && allChannels.isNotEmpty()) {
                val lastKey = prefs.lastChannelKey
                val idx = allChannels.indexOfFirst { it.stableKey == lastKey }
                if (idx >= 0) {
                    autoPlayTriggered = true
                    launchPlayer(allChannels, idx, ChannelCategory.ALL.localizedName(this@MainActivity))
                    return@launch
                }
            }

            // Refresh live Indian FTA list silently if stale
            if (ChannelRepository.shouldAutoRefresh(prefs)) {
                refreshPlaylistFromNetwork(forceUserFeedback = false)
            }
        }
    }

    private fun refreshPlaylistFromNetwork(forceUserFeedback: Boolean) {
        lifecycleScope.launch {
            binding.pbSync.visibility = View.VISIBLE
            binding.tvSyncStatus.text = getString(R.string.status_updating_channels)

            val result = ChannelRepository.refreshFromNetwork(this@MainActivity, prefs.playlistUrl)
            binding.pbSync.visibility = View.GONE

            result.onSuccess { updated ->
                allChannels = updated
                binding.tvSubtitle.text = getString(R.string.app_subtitle_count, allChannels.size)
                binding.tvSyncStatus.text = getString(R.string.status_updated_count, updated.size)
                refreshFavoritesAndContinue()
                applyFilter()
                if (forceUserFeedback) {
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.toast_updated_channels, updated.size),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }.onFailure { err ->
                binding.tvSyncStatus.text = getString(R.string.status_offline_list)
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
        val favKeys = prefs.getFavorites()
        val query = searchQuery.lowercase()

        val filtered = allChannels.filter { ch ->
            val categoryMatch = when {
                query.isNotEmpty() -> true
                currentCategory == ChannelCategory.ALL -> true
                currentCategory == ChannelCategory.FAVORITES -> favKeys.contains(ch.stableKey)
                else -> ch.category == currentCategory
            }
            val queryMatch = if (query.isEmpty()) true else {
                ch.name.lowercase().contains(query) ||
                    ch.category.matchesSearch(query) ||
                    ch.number.toString() == query
            }
            categoryMatch && queryMatch
        }

        visibleChannels = filtered
        channelAdapter.submitList(visibleChannels, favKeys)

        binding.tvCategoryHeading.text = if (query.isNotEmpty()) {
            getString(R.string.search_heading, searchQuery)
        } else {
            getString(R.string.category_heading, currentCategory.localizedName(this))
        }
        binding.tvChannelCount.text = "(${visibleChannels.size})"

        if (visibleChannels.isEmpty()) {
            binding.tvEmptyState.visibility = View.VISIBLE
            binding.tvEmptyState.text = if (currentCategory == ChannelCategory.FAVORITES && query.isEmpty()) {
                getString(R.string.no_favorites_yet)
            } else {
                getString(R.string.no_channels_in_category)
            }
        } else {
            binding.tvEmptyState.visibility = View.GONE
        }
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
            // Update only the toggled card so D-pad focus never jumps!
            channelAdapter.updateSingleFavorite(channel.stableKey, prefs.getFavorites())
        }
    }

    private fun refreshFavoritesAndContinue() {
        channelAdapter.updateFavorites(prefs.getFavorites())
        val lastKey = prefs.lastChannelKey
        val lastIdx = allChannels.indexOfFirst { it.stableKey == lastKey }
        if (lastIdx >= 0) {
            val ch = allChannels[lastIdx]
            binding.continueBanner.visibility = View.VISIBLE
            binding.tvContinueName.text = "${ch.number.toString().padStart(2, '0')}  ${ch.name}"
            binding.tvContinueMeta.text = getString(
                R.string.continue_meta,
                ch.category.localizedName(this)
            )
            binding.continueBanner.setOnClickListener {
                launchPlayer(allChannels, lastIdx, ChannelCategory.ALL.localizedName(this))
            }
        } else {
            binding.continueBanner.visibility = View.GONE
        }
    }

    private fun launchPlayer(playlist: List<Channel>, startIndex: Int, listTitle: String) {
        if (playlist.isEmpty()) return
        // Cancel any pending direct-number tuning before entering player
        handler.removeCallbacks(numberTuneRunnable)
        numberBuffer.clear()

        val safeIdx = startIndex.coerceIn(0, playlist.lastIndex)
        val ch = playlist[safeIdx]
        prefs.lastChannelKey = ch.stableKey

        // Store active playlist reference in singleton to avoid Intent Binder size limit (800+ channels!)
        PlayerActivity.activePlaylist = playlist
        val intent = Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_INDEX, safeIdx)
            putExtra(PlayerActivity.EXTRA_LIST_TITLE, listTitle)
        }
        startActivity(intent)
    }

    private fun tuneByChannelNumber(number: Int) {
        val idx = allChannels.indexOfFirst { it.number == number }
        if (idx >= 0) {
            launchPlayer(allChannels, idx, ChannelCategory.ALL.localizedName(this))
        } else {
            Toast.makeText(this, getString(R.string.toast_channel_not_found, number), Toast.LENGTH_SHORT).show()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            // Direct 0-9 number tuning from Home when not typing in search box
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
            if (event.keyCode == KeyEvent.KEYCODE_VOICE_ASSIST || event.keyCode == KeyEvent.KEYCODE_SEARCH) {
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

    companion object {
        private const val KEY_AUTO_PLAY_DONE = "key_auto_play_done"
    }
}
