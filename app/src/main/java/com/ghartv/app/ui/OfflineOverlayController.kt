package com.ghartv.app.ui

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleCoroutineScope
import com.ghartv.app.R
import com.ghartv.app.util.BrandText
import com.ghartv.app.util.NetworkHelper
import kotlinx.coroutines.launch

/**
 * Controls the themed full-screen "Your internet is not working" overlay shared by
 * MainActivity and PlayerActivity.
 */
class OfflineOverlayController(
    private val context: Context,
    private val scope: LifecycleCoroutineScope,
    private val root: View,
    private val onBackOnline: () -> Unit
) {
    private val glowView: View = root.findViewById(R.id.offlineGlow)
    private val checkingRow: View = root.findViewById(R.id.offlineCheckingRow)
    private val tvChecking: TextView = root.findViewById(R.id.tvOfflineChecking)
    private val btnRetry: View = root.findViewById(R.id.btnOfflineRetry)
    private val btnSettings: View = root.findViewById(R.id.btnOfflineSettings)
    private val ivWifi: ImageView = root.findViewById(R.id.ivOfflineWifiIcon)
    private val tvSettingsLabel: TextView = root.findViewById(R.id.tvOfflineSettingsLabel)
    private val tvOfflineBrand: TextView? = root.findViewById(R.id.tvOfflineBrand)

    private var glowAnimator: ObjectAnimator? = null
    private var checking = false

    val isVisible: Boolean
        get() = root.visibility == View.VISIBLE

    init {
        tvOfflineBrand?.let { BrandText.apply(it) }
        btnRetry.setOnClickListener { triggerManualRetry() }
        btnSettings.setOnClickListener { openWifiSettings() }

        val whiteColor = ContextCompat.getColor(context, R.color.text_primary)
        btnRetry.setOnFocusChangeListener { v, hasFocus ->
            v.animate()
                .scaleX(if (hasFocus) 1.05f else 1.0f)
                .scaleY(if (hasFocus) 1.05f else 1.0f)
                .setDuration(120L)
                .start()
        }
        btnSettings.setOnFocusChangeListener { v, hasFocus ->
            v.animate()
                .scaleX(if (hasFocus) 1.04f else 1.0f)
                .scaleY(if (hasFocus) 1.04f else 1.0f)
                .setDuration(120L)
                .start()
            tvSettingsLabel.setTextColor(whiteColor)
            ivWifi.setColorFilter(whiteColor)
        }
    }

    fun show() {
        if (root.visibility == View.VISIBLE) return
        checkingRow.visibility = View.INVISIBLE
        checking = false
        root.visibility = View.VISIBLE
        root.alpha = 0f
        root.animate().alpha(1f).setDuration(220L).start()
        startGlow()
        btnRetry.post {
            if (root.visibility == View.VISIBLE) {
                btnRetry.requestFocus()
            }
        }
    }

    fun showImmediate() {
        checkingRow.visibility = View.INVISIBLE
        checking = false
        root.animate().cancel()
        root.alpha = 1f
        root.visibility = View.VISIBLE
        startGlow()
        btnRetry.post {
            if (root.visibility == View.VISIBLE) {
                btnRetry.requestFocus()
            }
        }
    }

    fun hide() {
        checking = false
        checkingRow.visibility = View.INVISIBLE
        stopGlow()
        if (root.visibility != View.VISIBLE) return
        root.animate()
            .alpha(0f)
            .setDuration(200L)
            .withEndAction { root.visibility = View.GONE }
            .start()
    }

    fun hideImmediate() {
        checking = false
        checkingRow.visibility = View.INVISIBLE
        stopGlow()
        root.animate().cancel()
        root.visibility = View.GONE
        root.alpha = 1f
    }

    fun release() {
        stopGlow()
    }

    private fun triggerManualRetry() {
        if (checking) return
        checking = true
        checkingRow.visibility = View.VISIBLE
        tvChecking.text = context.getString(R.string.offline_checking)

        scope.launch {
            val reachable = NetworkHelper.checkInternetReachable(context)
            checking = false
            if (reachable) {
                hide()
                onBackOnline()
            } else {
                tvChecking.text = context.getString(R.string.offline_still_offline)
                Toast.makeText(
                    context,
                    context.getString(R.string.offline_still_offline),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun openWifiSettings() {
        val candidates = listOf(
            Settings.ACTION_WIFI_SETTINGS,
            Settings.ACTION_WIRELESS_SETTINGS,
            Settings.ACTION_SETTINGS
        )
        for (action in candidates) {
            try {
                val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return
            } catch (_: Throwable) {
            }
        }
        Toast.makeText(
            context,
            context.getString(R.string.wifi_settings_unavailable),
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun startGlow() {
        stopGlow()
        val scaleX = PropertyValuesHolder.ofFloat(View.SCALE_X, 0.90f, 1.12f)
        val scaleY = PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.90f, 1.12f)
        val alpha = PropertyValuesHolder.ofFloat(View.ALPHA, 0.55f, 1.0f)
        glowAnimator = ObjectAnimator.ofPropertyValuesHolder(glowView, scaleX, scaleY, alpha).apply {
            duration = 1700L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    private fun stopGlow() {
        glowAnimator?.cancel()
        glowAnimator = null
    }
}
