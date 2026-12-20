package com.ghartv.app.ui

import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.view.Window
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.ghartv.app.R
import com.ghartv.app.data.PrefsManager
import com.ghartv.app.data.QualityMode
import com.ghartv.app.databinding.DialogSettingsBinding
import com.ghartv.app.util.LocaleHelper

class SettingsDialog(
    context: Context,
    private val prefs: PrefsManager,
    private val onSaved: (playlistChanged: Boolean, languageChanged: Boolean) -> Unit,
    private val onFavoritesCleared: () -> Unit
) : Dialog(context, R.style.TvDialog) {

    private lateinit var binding: DialogSettingsBinding
    private var selectedQuality: QualityMode = prefs.qualityMode
    private var selectedLanguage: String = prefs.appLanguage
    private var autoPlayLast: Boolean = prefs.autoPlayLastChannel

    override fun onStart() {
        super.onStart()
        val widthPx = (context.resources.displayMetrics.density * 720).toInt()
            .coerceAtMost((context.resources.displayMetrics.widthPixels * 0.90f).toInt())
        window?.setLayout(widthPx, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        binding = DialogSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.etPlaylistUrl.setText(prefs.playlistUrl)
        binding.etUpdateUrl.setText(prefs.updateManifestUrl)
        refreshLanguageButtons()
        refreshQualityButtons()
        refreshAutoPlayLabel()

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

        binding.btnToggleAutoPlay.setOnClickListener {
            autoPlayLast = !autoPlayLast
            refreshAutoPlayLabel()
        }

        binding.btnClearFavs.setOnClickListener {
            prefs.clearFavorites()
            onFavoritesCleared()
            Toast.makeText(context, context.getString(R.string.toast_favs_cleared), Toast.LENGTH_SHORT).show()
        }

        binding.btnResetPlaylist.setOnClickListener {
            binding.etPlaylistUrl.setText(PrefsManager.DEFAULT_PLAYLIST_URL)
            binding.etUpdateUrl.setText(PrefsManager.DEFAULT_UPDATE_URL)
            Toast.makeText(context, context.getString(R.string.toast_default_url_restored), Toast.LENGTH_SHORT).show()
        }

        binding.btnCloseSettings.setOnClickListener { dismiss() }

        val darkColor = ContextCompat.getColor(context, R.color.text_dark)
        val whiteColor = ContextCompat.getColor(context, R.color.text_primary)
        listOf(binding.btnClearFavs, binding.btnResetPlaylist, binding.btnSaveSettings).forEach { btn ->
            btn.setOnFocusChangeListener { _, hasFocus ->
                btn.setTextColor(if (hasFocus) darkColor else whiteColor)
            }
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
            val urlChanged = newUrl != prefs.playlistUrl
            val langChanged = selectedLanguage != prefs.appLanguage
            prefs.appLanguage = selectedLanguage
            prefs.qualityMode = selectedQuality
            prefs.autoPlayLastChannel = autoPlayLast
            prefs.playlistUrl = newUrl
            prefs.updateManifestUrl = binding.etUpdateUrl.text.toString().trim()
            onSaved(urlChanged, langChanged)
            dismiss()
        }

        if (selectedLanguage == LocaleHelper.LANG_HINDI) {
            binding.btnLangHi.requestFocus()
        } else {
            binding.btnLangEn.requestFocus()
        }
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

    private fun refreshAutoPlayLabel() {
        binding.tvAutoPlayState.text = context.getString(
            if (autoPlayLast) R.string.qual_on else R.string.qual_off
        )
        binding.tvAutoPlayState.setTextColor(
            ContextCompat.getColor(
                context,
                if (autoPlayLast) R.color.accent_green else R.color.text_muted
            )
        )
    }
}
