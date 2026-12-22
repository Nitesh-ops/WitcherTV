package com.ghartv.app.ui

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.View
import android.view.Window
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import androidx.core.content.ContextCompat
import com.ghartv.app.R
import com.ghartv.app.data.PrefsManager
import com.ghartv.app.databinding.DialogVoiceBinding
import com.ghartv.app.util.LocaleHelper

/**
 * TV-friendly Voice Search dialog supporting BOTH English (en-IN) and Hindi (hi-IN).
 * Uses in-app SpeechRecognizer with live partial transcripts; if unavailable on device,
 * notifies caller so it can fall back to RecognizerIntent.
 */
class VoiceSearchDialog(
    context: Context,
    private val prefs: PrefsManager,
    private val onResult: (spokenText: String) -> Unit,
    private val onFallbackToIntent: (languageTag: String) -> Unit
) : Dialog(context, R.style.TvDialog) {

    private lateinit var binding: DialogVoiceBinding
    private var recognizer: SpeechRecognizer? = null
    private var voiceLangTag: String =
        if (prefs.appLanguage == LocaleHelper.LANG_HINDI) "hi-IN" else "en-IN"
    private var delivered = false

    override fun onStart() {
        super.onStart()
        val widthPx = (context.resources.displayMetrics.density * 560).toInt()
            .coerceAtMost((context.resources.displayMetrics.widthPixels * 0.86f).toInt())
        window?.setLayout(widthPx, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        binding = DialogVoiceBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val darkColor = ContextCompat.getColor(context, R.color.text_dark)
        val whiteColor = ContextCompat.getColor(context, R.color.text_primary)
        listOf(binding.btnVoiceLangToggle, binding.btnVoiceRetry, binding.btnVoiceCancel).forEach { btn ->
            btn.setOnFocusChangeListener { _, hasFocus ->
                btn.setTextColor(if (hasFocus) darkColor else whiteColor)
            }
        }

        updateLangButton()

        binding.btnVoiceLangToggle.setOnClickListener {
            voiceLangTag = if (voiceLangTag == "hi-IN") "en-IN" else "hi-IN"
            updateLangButton()
            startListening()
        }

        binding.btnVoiceRetry.setOnClickListener {
            startListening()
        }

        binding.btnVoiceCancel.setOnClickListener {
            dismiss()
        }

        setOnDismissListener { destroyRecognizer() }

        binding.btnVoiceCancel.requestFocus()
        startListening()
    }

    private fun updateLangButton() {
        val label = if (voiceLangTag == "hi-IN") {
            context.getString(R.string.voice_lang_hi)
        } else {
            context.getString(R.string.voice_lang_en)
        }
        binding.btnVoiceLangToggle.text = context.getString(R.string.voice_lang_toggle, label)
    }

    private fun startListening() {
        delivered = false
        destroyRecognizer()

        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            safeDismiss()
            onFallbackToIntent(voiceLangTag)
            return
        }

        try {
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            recognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (!isShowing || delivered) return
                    binding.tvVoiceStatus.text = context.getString(R.string.voice_listening)
                    binding.tvVoiceTranscript.visibility = View.GONE
                    startPulse()
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) {
                    if (!isShowing || delivered) return
                    val scale = (1.0f + (rmsdB.coerceIn(0f, 10f) / 45f))
                    binding.micPulseRing.scaleX = scale
                    binding.micPulseRing.scaleY = scale
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    if (!isShowing) return
                    stopPulse()
                }

                override fun onError(error: Int) {
                    if (!isShowing) return
                    stopPulse()
                    if (delivered) return
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                            binding.tvVoiceStatus.text = context.getString(R.string.voice_no_match)
                            binding.btnVoiceRetry.requestFocus()
                        }
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                            destroyRecognizer()
                            binding.tvVoiceStatus.text = context.getString(R.string.voice_tap_to_speak)
                            binding.btnVoiceRetry.requestFocus()
                        }
                        SpeechRecognizer.ERROR_CLIENT,
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            binding.tvVoiceStatus.text = context.getString(R.string.voice_permission_needed)
                        }
                        else -> {
                            // Try system voice intent as smooth fallback on Android TV remotes
                            delivered = true
                            safeDismiss()
                            onFallbackToIntent(voiceLangTag)
                        }
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (!isShowing || delivered) return
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    if (!partial.isNullOrBlank()) {
                        binding.tvVoiceTranscript.visibility = View.VISIBLE
                        binding.tvVoiceTranscript.text = "\"$partial\""
                    }
                }

                override fun onResults(results: Bundle?) {
                    if (!isShowing) return
                    stopPulse()
                    val best = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                    if (!best.isNullOrBlank() && !delivered) {
                        delivered = true
                        binding.tvVoiceTranscript.visibility = View.VISIBLE
                        binding.tvVoiceTranscript.text = "\"$best\""
                        safeDismiss()
                        onResult(best)
                    } else if (!delivered) {
                        binding.tvVoiceStatus.text = context.getString(R.string.voice_no_match)
                        binding.btnVoiceRetry.requestFocus()
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, voiceLangTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, voiceLangTag)
                putExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", arrayOf("en-IN", "hi-IN"))
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            }
            sr.startListening(intent)
        } catch (_: Throwable) {
            safeDismiss()
            onFallbackToIntent(voiceLangTag)
        }
    }

    private fun startPulse() {
        val pulse = AlphaAnimation(1.0f, 0.55f).apply {
            duration = 650
            repeatMode = Animation.REVERSE
            repeatCount = Animation.INFINITE
        }
        binding.micPulseRing.startAnimation(pulse)
    }

    private fun stopPulse() {
        binding.micPulseRing.clearAnimation()
        binding.micPulseRing.scaleX = 1f
        binding.micPulseRing.scaleY = 1f
    }

    private fun safeDismiss() {
        try {
            if (isShowing) dismiss()
        } catch (_: Throwable) {
        }
    }

    private fun destroyRecognizer() {
        try {
            stopPulse()
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Throwable) {
        }
        recognizer = null
    }
}
