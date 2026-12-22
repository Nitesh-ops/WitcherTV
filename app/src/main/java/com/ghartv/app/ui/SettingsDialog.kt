package com.ghartv.app.ui

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.Window
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.ghartv.app.R
import com.ghartv.app.data.ChannelCategory
import com.ghartv.app.data.ChannelRepository
import com.ghartv.app.data.HealthRepository
import com.ghartv.app.data.PlaylistProfile
import com.ghartv.app.data.PrefsManager
import com.ghartv.app.data.QualityMode
import com.ghartv.app.databinding.DialogSettingsBinding
import com.ghartv.app.util.BrandText
import com.ghartv.app.util.LocaleHelper
import com.ghartv.app.util.NetworkHelper
import com.ghartv.app.util.TvLauncherHelper

class SettingsDialog(
    context: Context,
    private val prefs: PrefsManager,
    private val onSaved: (playlistChanged: Boolean, languageChanged: Boolean, epgChanged: Boolean, healthChanged: Boolean) -> Unit,
    private val onFavoritesCleared: () -> Unit,
    private val onExportBackup: () -> Unit,
    private val onImportBackup: () -> Unit,
    private val onToggleChanged: (() -> Unit)? = null
) : Dialog(context, R.style.TvDialog) {

    private lateinit var binding: DialogSettingsBinding
    private var selectedQuality: QualityMode = prefs.qualityMode
    private var selectedLanguage: String = prefs.appLanguage
    private var autoPlayLast: Boolean = prefs.autoPlayLastChannel
    private var navSounds: Boolean = prefs.navSoundsEnabled
    private var livePreview: Boolean = prefs.livePreviewEnabled
    private var hideDead: Boolean = prefs.hideDeadChannels
    private var autoHealthCheck: Boolean = prefs.autoHealthCheckEnabled
    private var autoBoot: Boolean = prefs.autoLaunchOnBoot

    private val healthListener = object : HealthRepository.Listener {
        override fun onHealthCheckProgress(checked: Int, total: Int, deadFound: Int) {
            if (!::binding.isInitialized || !isShowing) return
            binding.tvHealthCheckStatus.text = context.getString(
                R.string.health_status_checking,
                checked,
                total,
                deadFound
            )
            binding.btnRunHealthCheck.text = context.getString(R.string.settings_checking_streams)
            binding.btnRunHealthCheck.isEnabled = false
        }

        override fun onHealthCheckFinished(total: Int, alive: Int, dead: Int, success: Boolean) {
            if (!::binding.isInitialized || !isShowing) return
            binding.btnRunHealthCheck.isEnabled = true
            binding.btnRunHealthCheck.text = context.getString(R.string.settings_check_streams_now)
            refreshHealthStatusText()
            if (success && hideDead) {
                onToggleChanged?.invoke()
            }
        }
    }

    private var playlists: MutableList<PlaylistProfile> = prefs.getPlaylists().toMutableList()
    private var activePlaylistId: String = prefs.activePlaylistId
    private var hiddenCategories: MutableSet<String> = prefs.getHiddenCategories().toMutableSet()

    override fun onStart() {
        super.onStart()
        val widthPx = (context.resources.displayMetrics.density * 720).toInt()
            .coerceAtMost((context.resources.displayMetrics.widthPixels * 0.92f).toInt())
        val maxHeightPx = (context.resources.displayMetrics.heightPixels * 0.90f).toInt()
        window?.setLayout(widthPx, maxHeightPx)
        HealthRepository.addListener(healthListener)
        if (::binding.isInitialized) refreshHealthStatusText()
    }

    override fun onStop() {
        HealthRepository.removeListener(healthListener)
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::binding.isInitialized && TvLauncherHelper.isTv(context)) {
            refreshTvLauncherState()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        binding = DialogSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        BrandText.apply(
            binding.tvSettingsTitle,
            context.getString(R.string.settings_suffix),
            useBadgeH = true
        )
        applyCopyrightStyling()

        binding.etPlaylistUrl.setText(prefs.playlistUrl)
        binding.etUpdateUrl.setText(prefs.updateManifestUrl)
        binding.etEpgUrl.setText(prefs.epgUrl)
        binding.etHealthUrl.setText(prefs.healthUrl)

        refreshLanguageButtons()
        refreshQualityButtons()
        refreshAllToggles()
        refreshHealthStatusText()
        setupTvLauncherSection()
        refreshParentalButtons()
        renderPlaylists()

        binding.btnLangEn.setOnClickListener {
            selectedLanguage = LocaleHelper.LANG_ENGLISH
            refreshLanguageButtons()
        }
        binding.btnLangHi.setOnClickListener {
            selectedLanguage = LocaleHelper.LANG_HINDI
            refreshLanguageButtons()
        }

        binding.btnQualAuto.setOnClickListener { selectQuality(QualityMode.AUTO) }
        binding.btnQual1080.setOnClickListener { selectQuality(QualityMode.HD_1080) }
        binding.btnQual720.setOnClickListener { selectQuality(QualityMode.HD_720) }
        binding.btnQual480.setOnClickListener { selectQuality(QualityMode.SD_480) }

        // Persist toggles immediately so changes stick even if the user closes Settings with X or Back
        binding.btnToggleAutoPlay.setOnClickListener {
            autoPlayLast = !autoPlayLast
            prefs.autoPlayLastChannel = autoPlayLast
            refreshAllToggles(animate = true)
            onToggleChanged?.invoke()
        }
        binding.btnToggleLivePreview.setOnClickListener {
            livePreview = !livePreview
            prefs.livePreviewEnabled = livePreview
            refreshAllToggles(animate = true)
            onToggleChanged?.invoke()
        }
        binding.btnToggleHideDead.setOnClickListener {
            hideDead = !hideDead
            prefs.hideDeadChannels = hideDead
            refreshAllToggles(animate = true)
            refreshHealthStatusText()
            onToggleChanged?.invoke()
            Toast.makeText(
                context,
                context.getString(if (hideDead) R.string.toast_hide_dead_on else R.string.toast_hide_dead_off),
                Toast.LENGTH_SHORT
            ).show()
            if (hideDead && !HealthRepository.isScanning() &&
                (prefs.lastAutoHealthCheckMs <= 0L || HealthRepository.shouldRunAutoCheck(prefs))
            ) {
                triggerManualHealthScan(showAlreadyToast = false)
            }
        }
        binding.btnToggleAutoHealth.setOnClickListener {
            autoHealthCheck = !autoHealthCheck
            prefs.autoHealthCheckEnabled = autoHealthCheck
            refreshAllToggles(animate = true)
            if (autoHealthCheck && !HealthRepository.isScanning() && HealthRepository.shouldRunAutoCheck(prefs)) {
                triggerManualHealthScan(showAlreadyToast = false)
            }
        }
        binding.btnRunHealthCheck.setOnClickListener {
            triggerManualHealthScan(showAlreadyToast = true)
        }
        binding.btnToggleNavSounds.setOnClickListener {
            navSounds = !navSounds
            prefs.navSoundsEnabled = navSounds
            refreshAllToggles(animate = true)
            onToggleChanged?.invoke()
        }
        binding.btnToggleAutoBoot.setOnClickListener {
            autoBoot = !autoBoot
            prefs.autoLaunchOnBoot = autoBoot
            refreshAllToggles(animate = true)
            onToggleChanged?.invoke()
        }

        binding.btnSetPin.setOnClickListener {
            PinDialog(context, isSettingNewPin = true) { newPin ->
                prefs.parentalPin = newPin
                refreshParentalButtons()
                Toast.makeText(context, context.getString(R.string.toast_pin_set), Toast.LENGTH_SHORT).show()
            }.show()
        }

        binding.btnRemovePin.setOnClickListener {
            prefs.parentalPin = ""
            refreshParentalButtons()
            Toast.makeText(context, context.getString(R.string.toast_pin_cleared), Toast.LENGTH_SHORT).show()
        }

        binding.btnHiddenCategories.setOnClickListener { showHiddenCategoriesDialog() }

        binding.btnAddPlaylist.setOnClickListener {
            val name = binding.etNewPlaylistName.text.toString().trim()
            val url = binding.etNewPlaylistUrl.text.toString().trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                Toast.makeText(context, context.getString(R.string.toast_invalid_url), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val newId = "pl_${System.currentTimeMillis()}"
            val label = name.ifBlank { "Playlist ${playlists.size + 1}" }
            playlists.add(PlaylistProfile(newId, label, url))
            activePlaylistId = newId
            binding.etPlaylistUrl.setText(url)
            binding.etNewPlaylistName.setText("")
            binding.etNewPlaylistUrl.setText("")
            renderPlaylists()
            Toast.makeText(context, context.getString(R.string.toast_playlist_added), Toast.LENGTH_SHORT).show()
        }

        binding.btnExportBackup.setOnClickListener { onExportBackup() }
        binding.btnImportBackup.setOnClickListener {
            dismiss()
            onImportBackup()
        }
        binding.btnResetHealthStats.setOnClickListener {
            HealthRepository.clearAutoDead(prefs)
            refreshHealthStatusText()
            onToggleChanged?.invoke()
            Toast.makeText(context, context.getString(R.string.toast_health_reset), Toast.LENGTH_SHORT).show()
        }

        binding.btnClearFavs.setOnClickListener {
            prefs.clearFavorites()
            onFavoritesCleared()
            Toast.makeText(context, context.getString(R.string.toast_favs_cleared), Toast.LENGTH_SHORT).show()
        }

        binding.btnResetPlaylist.setOnClickListener {
            binding.etPlaylistUrl.setText(PrefsManager.DEFAULT_PLAYLIST_URL)
            binding.etUpdateUrl.setText(PrefsManager.DEFAULT_UPDATE_URL)
            binding.etHealthUrl.setText(PrefsManager.DEFAULT_HEALTH_URL)
            Toast.makeText(context, context.getString(R.string.toast_default_url_restored), Toast.LENGTH_SHORT).show()
        }

        binding.btnCloseSettings.setOnClickListener { dismiss() }

        val darkColor = ContextCompat.getColor(context, R.color.text_dark)
        val whiteColor = ContextCompat.getColor(context, R.color.text_primary)
        listOf(
            binding.btnClearFavs,
            binding.btnResetPlaylist,
            binding.btnSetPin,
            binding.btnRemovePin,
            binding.btnHiddenCategories,
            binding.btnAddPlaylist,
            binding.btnExportBackup,
            binding.btnImportBackup,
            binding.btnResetHealthStats,
            binding.btnRunHealthCheck,
            binding.btnChooseHomeApp,
            binding.btnOpenTvSettings,
            binding.btnOtherTvApps
        ).forEach { btn ->
            btn.setOnFocusChangeListener { _, hasFocus ->
                btn.setTextColor(if (hasFocus) darkColor else whiteColor)
            }
        }
        binding.btnSaveSettings.setOnFocusChangeListener { v, hasFocus ->
            v.animate()
                .scaleX(if (hasFocus) 1.05f else 1.0f)
                .scaleY(if (hasFocus) 1.05f else 1.0f)
                .setDuration(120L)
                .start()
        }
        binding.btnCloseSettings.setOnFocusChangeListener { _, hasFocus ->
            binding.btnCloseSettings.setColorFilter(if (hasFocus) darkColor else whiteColor)
        }

        binding.btnSaveSettings.setOnClickListener {
            val newUrl = binding.etPlaylistUrl.text.toString().trim()
            if (!newUrl.startsWith("http://") && !newUrl.startsWith("https://")) {
                Toast.makeText(context, context.getString(R.string.toast_invalid_url), Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }

            val oldUrl = prefs.playlistUrl
            val oldEpg = prefs.epgUrl
            val oldHealth = prefs.healthUrl
            val langChanged = selectedLanguage != prefs.appLanguage

            // Sync edited URL into active playlist profile
            val activeIdx = playlists.indexOfFirst { it.id == activePlaylistId }
            if (activeIdx >= 0) {
                playlists[activeIdx] = playlists[activeIdx].copy(url = newUrl)
            } else {
                playlists.add(0, PlaylistProfile(PrefsManager.DEFAULT_PLAYLIST_ID, PrefsManager.DEFAULT_PLAYLIST_NAME, newUrl))
                activePlaylistId = PrefsManager.DEFAULT_PLAYLIST_ID
            }

            prefs.activePlaylistId = activePlaylistId
            prefs.savePlaylists(playlists)
            prefs.appLanguage = selectedLanguage
            prefs.qualityMode = selectedQuality
            prefs.autoPlayLastChannel = autoPlayLast
            prefs.navSoundsEnabled = navSounds
            prefs.livePreviewEnabled = livePreview
            prefs.hideDeadChannels = hideDead
            prefs.autoHealthCheckEnabled = autoHealthCheck
            prefs.autoLaunchOnBoot = autoBoot
            prefs.setHiddenCategories(hiddenCategories)
            prefs.updateManifestUrl = binding.etUpdateUrl.text.toString().trim()

            val newEpg = binding.etEpgUrl.text.toString().trim()
            val newHealth = binding.etHealthUrl.text.toString().trim()
            prefs.epgUrl = newEpg
            prefs.healthUrl = newHealth

            onSaved(
                newUrl != oldUrl,
                langChanged,
                newEpg != oldEpg,
                newHealth != oldHealth
            )
            dismiss()
        }

        if (selectedLanguage == LocaleHelper.LANG_HINDI) {
            binding.btnLangHi.requestFocus()
        } else {
            binding.btnLangEn.requestFocus()
        }
    }

    private fun renderPlaylists() {
        val container = binding.playlistsContainer
        container.removeAllViews()
        val inflater = LayoutInflater.from(context)
        val activeColor = ContextCompat.getColor(context, R.color.accent_focus)
        val whiteColor = ContextCompat.getColor(context, R.color.text_primary)
        val darkColor = ContextCompat.getColor(context, R.color.text_dark)

        for (profile in playlists) {
            val row = inflater.inflate(R.layout.item_playlist_row, container, false)
            val tvName = row.findViewById<TextView>(R.id.tvPlaylistName)
            val tvUrl = row.findViewById<TextView>(R.id.tvPlaylistUrl)
            val tvActive = row.findViewById<TextView>(R.id.tvPlaylistActive)
            val selectArea = row.findViewById<View>(R.id.playlistSelectArea)
            val btnDelete = row.findViewById<TextView>(R.id.btnDeletePlaylist)

            val isActive = profile.id == activePlaylistId
            row.isSelected = isActive
            tvName.text = profile.name
            tvName.setTextColor(if (isActive) activeColor else whiteColor)
            tvUrl.text = profile.url
            tvActive.visibility = if (isActive) View.VISIBLE else View.GONE

            selectArea.setOnClickListener {
                activePlaylistId = profile.id
                binding.etPlaylistUrl.setText(profile.url)
                renderPlaylists()
            }

            btnDelete.setOnFocusChangeListener { _, hasFocus ->
                btnDelete.setTextColor(if (hasFocus) darkColor else whiteColor)
            }
            btnDelete.setOnClickListener {
                if (playlists.size <= 1) {
                    Toast.makeText(context, context.getString(R.string.toast_playlist_last), Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                playlists.removeAll { it.id == profile.id }
                if (activePlaylistId == profile.id) {
                    activePlaylistId = playlists.first().id
                    binding.etPlaylistUrl.setText(playlists.first().url)
                }
                renderPlaylists()
                Toast.makeText(context, context.getString(R.string.toast_playlist_deleted), Toast.LENGTH_SHORT).show()
            }
            container.addView(row)
        }
    }

    private fun showHiddenCategoriesDialog() {
        val hideable = ChannelCategory.hideableCategories
        val labels = hideable.map { it.localizedName(context) }.toTypedArray()
        val checked = BooleanArray(hideable.size) { idx ->
            hiddenCategories.contains(hideable[idx].name)
        }
        AlertDialog.Builder(context)
            .setTitle(context.getString(R.string.settings_hidden_cats_title))
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                if (isChecked) {
                    hiddenCategories.add(hideable[which].name)
                } else {
                    hiddenCategories.remove(hideable[which].name)
                }
            }
            .setPositiveButton(R.string.btn_done) { _, _ -> refreshParentalButtons() }
            .show()
    }

    private fun setupTvLauncherSection() {
        val isTv = TvLauncherHelper.isTv(context)
        binding.btnToggleAutoBoot.visibility = if (isTv) View.VISIBLE else View.GONE
        if (!isTv) {
            binding.tvLauncherSection.visibility = View.GONE
            return
        }
        binding.tvLauncherSection.visibility = View.VISIBLE
        refreshTvLauncherState()

        binding.btnToggleDefaultLauncher.setOnClickListener {
            val enableNow = !TvLauncherHelper.isHomeAliasEnabled(context)
            TvLauncherHelper.setHomeAliasEnabled(context, enableNow)
            refreshTvLauncherState(animate = true)
            if (enableNow) {
                Toast.makeText(context, context.getString(R.string.tv_launcher_enabled), Toast.LENGTH_LONG).show()
                TvLauncherHelper.openHomePicker(context)
            } else {
                Toast.makeText(context, context.getString(R.string.tv_launcher_disabled), Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnChooseHomeApp.setOnClickListener {
            if (!TvLauncherHelper.isHomeAliasEnabled(context)) {
                TvLauncherHelper.setHomeAliasEnabled(context, true)
                refreshTvLauncherState()
            }
            TvLauncherHelper.openHomePicker(context)
        }

        binding.btnOpenTvSettings.setOnClickListener {
            dismiss()
            TvLauncherHelper.openTvSettings(context)
        }

        binding.btnOtherTvApps.setOnClickListener {
            TvLauncherHelper.showOtherAppsDialog(context)
        }
    }

    private fun refreshTvLauncherState(animate: Boolean = false) {
        val enabled = TvLauncherHelper.isHomeAliasEnabled(context)
        val isDefault = TvLauncherHelper.isDefaultLauncher(context)
        binding.btnChooseHomeApp.visibility = if (enabled) View.VISIBLE else View.GONE
        binding.tvDefaultLauncherState.text = when {
            enabled && isDefault -> context.getString(R.string.tv_launcher_status_default)
            enabled -> context.getString(R.string.qual_on)
            else -> context.getString(R.string.qual_off)
        }
        binding.tvDefaultLauncherState.setTextColor(
            ContextCompat.getColor(
                context,
                if (enabled) R.color.accent_green else R.color.text_muted
            )
        )
        updateSwitchVisual(binding.trackDefaultLauncher, binding.thumbDefaultLauncher, enabled, animate)
    }

    private fun refreshParentalButtons() {
        val locked = prefs.isParentalLockEnabled
        binding.btnSetPin.setText(if (locked) R.string.settings_pin_change else R.string.settings_pin_set)
        binding.btnRemovePin.visibility = if (locked) View.VISIBLE else View.GONE
        binding.btnHiddenCategories.text = context.getString(
            R.string.settings_hidden_cats,
            hiddenCategories.size
        )
    }

    private fun refreshLanguageButtons() {
        val enSelected = selectedLanguage == LocaleHelper.LANG_ENGLISH
        binding.btnLangEn.isSelected = enSelected
        binding.btnLangHi.isSelected = !enSelected
        updateBtnStyle(binding.btnLangEn, enSelected)
        updateBtnStyle(binding.btnLangHi, !enSelected)
    }

    private fun selectQuality(mode: QualityMode) {
        selectedQuality = mode
        refreshQualityButtons()
    }

    private fun refreshQualityButtons() {
        val map = listOf(
            binding.btnQualAuto to QualityMode.AUTO,
            binding.btnQual1080 to QualityMode.HD_1080,
            binding.btnQual720 to QualityMode.HD_720,
            binding.btnQual480 to QualityMode.SD_480
        )
        for ((btn, mode) in map) {
            btn.isSelected = mode == selectedQuality
            updateBtnStyle(btn, mode == selectedQuality)
        }
    }

    private fun updateBtnStyle(btn: TextView, selected: Boolean) {
        btn.setTextColor(
            ContextCompat.getColor(
                context,
                if (selected) R.color.accent_focus else R.color.text_primary
            )
        )
    }

    private fun triggerManualHealthScan(showAlreadyToast: Boolean) {
        if (!NetworkHelper.isOnline(context)) {
            binding.tvHealthCheckStatus.text = context.getString(R.string.health_status_offline)
            Toast.makeText(context, context.getString(R.string.toast_health_scan_failed), Toast.LENGTH_SHORT).show()
            return
        }
        val channels = ChannelRepository.getCurrentChannels()
        val started = HealthRepository.startAutoHealthCheck(context, channels, force = true)
        if (started) {
            binding.btnRunHealthCheck.isEnabled = false
            binding.btnRunHealthCheck.text = context.getString(R.string.settings_checking_streams)
            if (showAlreadyToast) {
                Toast.makeText(context, context.getString(R.string.toast_health_scan_started), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun refreshHealthStatusText() {
        if (HealthRepository.isScanning()) {
            val (checked, total, deadFound) = HealthRepository.getCurrentProgress()
            binding.tvHealthCheckStatus.text = context.getString(
                R.string.health_status_checking,
                checked,
                total,
                deadFound
            )
            binding.btnRunHealthCheck.text = context.getString(R.string.settings_checking_streams)
            binding.btnRunHealthCheck.isEnabled = false
            return
        }
        binding.btnRunHealthCheck.isEnabled = true
        binding.btnRunHealthCheck.text = context.getString(R.string.settings_check_streams_now)
        val deadCount = HealthRepository.getKnownDeadUrlCount(prefs)
        val lastMs = prefs.lastAutoHealthCheckMs
        if (lastMs <= 0L && deadCount == 0) {
            binding.tvHealthCheckStatus.text = context.getString(R.string.health_status_none)
        } else {
            val aliveCount = prefs.lastAutoHealthAliveCount
            binding.tvHealthCheckStatus.text = context.getString(
                if (hideDead) R.string.health_status_summary_hidden else R.string.health_status_summary,
                deadCount,
                aliveCount
            )
        }
    }

    private fun applyCopyrightStyling() {
        val raw = context.getString(R.string.settings_copyright)
        val ssb = android.text.SpannableString(raw)
        val nameIdx = raw.indexOf("Nitesh")
        if (nameIdx >= 0) {
            ssb.setSpan(
                android.text.style.ForegroundColorSpan(
                    ContextCompat.getColor(context, R.color.text_primary)
                ),
                nameIdx,
                nameIdx + "Nitesh".length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        val hIdx = raw.indexOf("HomeTV")
        if (hIdx >= 0) {
            ssb.setSpan(
                android.text.style.ForegroundColorSpan(
                    ContextCompat.getColor(context, R.color.accent_focus)
                ),
                hIdx,
                hIdx + 1,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            ssb.setSpan(
                android.text.style.ForegroundColorSpan(
                    ContextCompat.getColor(context, R.color.text_secondary)
                ),
                hIdx + 1,
                hIdx + "HomeTV".length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        binding.tvSettingsCopyright.text = ssb
    }

    private fun refreshAllToggles(animate: Boolean = false) {
        setToggleState(binding.tvAutoPlayState, binding.trackAutoPlay, binding.thumbAutoPlay, autoPlayLast, animate)
        setToggleState(binding.tvLivePreviewState, binding.trackLivePreview, binding.thumbLivePreview, livePreview, animate)
        setToggleState(binding.tvHideDeadState, binding.trackHideDead, binding.thumbHideDead, hideDead, animate)
        setToggleState(binding.tvAutoHealthState, binding.trackAutoHealth, binding.thumbAutoHealth, autoHealthCheck, animate)
        setToggleState(binding.tvNavSoundsState, binding.trackNavSounds, binding.thumbNavSounds, navSounds, animate)
        setToggleState(binding.tvAutoBootState, binding.trackAutoBoot, binding.thumbAutoBoot, autoBoot, animate)
    }

    private fun setToggleState(
        tv: TextView,
        track: View,
        thumb: View,
        enabled: Boolean,
        animate: Boolean
    ) {
        tv.text = context.getString(if (enabled) R.string.qual_on else R.string.qual_off)
        tv.setTextColor(
            ContextCompat.getColor(
                context,
                if (enabled) R.color.accent_green else R.color.text_muted
            )
        )
        updateSwitchVisual(track, thumb, enabled, animate)
    }

    private fun updateSwitchVisual(
        track: View,
        thumb: View,
        enabled: Boolean,
        animate: Boolean
    ) {
        track.setBackgroundResource(
            if (enabled) R.drawable.bg_toggle_track_on else R.drawable.bg_toggle_track_off
        )
        val travelPx = context.resources.displayMetrics.density * 22f
        val targetX = if (enabled) travelPx else 0f
        if (animate) {
            thumb.animate()
                .translationX(targetX)
                .setDuration(140L)
                .start()
        } else {
            thumb.animate().cancel()
            thumb.translationX = targetX
        }
    }
}
