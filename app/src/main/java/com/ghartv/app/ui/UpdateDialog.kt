package com.ghartv.app.ui

import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.Window
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide
import com.ghartv.app.BuildConfig
import com.ghartv.app.R
import com.ghartv.app.data.AppUpdateInfo
import com.ghartv.app.data.Channel
import com.ghartv.app.data.PrefsManager
import com.ghartv.app.data.UpdateManager
import com.ghartv.app.databinding.DialogUpdateBinding
import com.ghartv.app.util.BrandText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class UpdateDialog(
    context: Context,
    private val scope: CoroutineScope,
    private val prefs: PrefsManager,
    private val onChannelsUpdated: (List<Channel>) -> Unit
) : Dialog(context, R.style.TvDialog) {

    private lateinit var binding: DialogUpdateBinding
    private var pendingAppUpdate: AppUpdateInfo? = null
    private var updateJob: Job? = null
    private var downloadJob: Job? = null

    override fun onStart() {
        super.onStart()
        val widthPx = (context.resources.displayMetrics.density * 620).toInt()
            .coerceAtMost((context.resources.displayMetrics.widthPixels * 0.88f).toInt())
        window?.setLayout(widthPx, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        binding = DialogUpdateBinding.inflate(layoutInflater)
        setContentView(binding.root)

        BrandText.apply(
            binding.tvUpdateTitle,
            context.getString(R.string.update_suffix),
            useBadgeH = true
        )

        binding.tvAppVersionBadge.text = "v${BuildConfig.VERSION_NAME}"

        applyFocusTextColor(binding.btnCloseUpdate)
        applyFocusTextColor(binding.btnRefreshLogos)
        applyFocusTextColor(binding.btnInstallAppUpdate)

        binding.btnCloseUpdate.setOnClickListener { dismiss() }

        binding.btnRefreshLogos.setOnClickListener {
            scope.launch(Dispatchers.IO) {
                try {
                    Glide.get(context).clearDiskCache()
                } catch (_: Throwable) {
                }
                withContext(Dispatchers.Main) {
                    try {
                        Glide.get(context).clearMemory()
                    } catch (_: Throwable) {
                    }
                    Toast.makeText(context, context.getString(R.string.toast_logos_cleared), Toast.LENGTH_SHORT).show()
                }
            }
        }

        binding.btnInstallAppUpdate.setOnClickListener {
            val info = pendingAppUpdate ?: return@setOnClickListener
            startApkDownload(info)
        }

        setOnDismissListener {
            updateJob?.cancel()
            downloadJob?.cancel()
            updateJob = null
            downloadJob = null
        }

        binding.btnCloseUpdate.requestFocus()
        runUpdates()
    }

    private fun applyFocusTextColor(tv: TextView) {
        tv.setOnFocusChangeListener { _, hasFocus ->
            tv.setTextColor(
                ContextCompat.getColor(
                    context,
                    if (hasFocus) R.color.text_dark else R.color.text_primary
                )
            )
        }
    }

    private fun runUpdates() {
        updateJob?.cancel()
        updateJob = scope.launch {
            binding.pbUpdateCheck.visibility = View.VISIBLE
            binding.tvUpdateStatusTitle.text = context.getString(R.string.update_checking)

            // 1. Update live channel list & resources
            val (updatedList, summary) = UpdateManager.checkAndRefreshChannels(context, prefs.playlistUrl)
            if (!isShowing) return@launch
            if (updatedList != null) {
                onChannelsUpdated(updatedList)
                val details = buildString {
                    append(context.getString(R.string.update_channels_total, summary.totalCount))
                    when {
                        summary.addedCount > 0 ->
                            append(context.getString(R.string.update_channels_added, summary.addedCount))
                        summary.updatedStreamCount > 0 ->
                            append(context.getString(R.string.update_channels_refreshed, summary.updatedStreamCount))
                        else ->
                            append(context.getString(R.string.update_channels_latest))
                    }
                    if (summary.removedCount > 0) {
                        append(context.getString(R.string.update_channels_removed, summary.removedCount))
                    }
                }
                binding.tvChannelUpdateDetail.text = details
                binding.tvChannelUpdateDetail.setTextColor(
                    ContextCompat.getColor(context, R.color.accent_green)
                )
            } else {
                binding.tvChannelUpdateDetail.text = context.getString(
                    R.string.update_channels_error,
                    summary.errorMessage ?: context.getString(R.string.check_internet),
                    summary.totalCount
                )
                binding.tvChannelUpdateDetail.setTextColor(
                    ContextCompat.getColor(context, R.color.text_secondary)
                )
            }

            // 2. Check optional remote App APK update manifest
            val manifestUrl = prefs.updateManifestUrl
            if (manifestUrl.isBlank()) {
                binding.tvAppUpdateDetail.text = context.getString(
                    R.string.update_app_local,
                    BuildConfig.VERSION_NAME
                )
            } else {
                val appResult = UpdateManager.checkAppUpdate(manifestUrl)
                if (!isShowing) return@launch
                appResult.onSuccess { info ->
                    if (info != null) {
                        pendingAppUpdate = info
                        binding.tvAppUpdateDetail.text = context.getString(
                            R.string.update_app_available,
                            info.versionName,
                            info.changelog
                        )
                        binding.tvAppUpdateDetail.setTextColor(
                            ContextCompat.getColor(context, R.color.accent_focus)
                        )
                        binding.btnInstallAppUpdate.visibility = View.VISIBLE
                        binding.btnInstallAppUpdate.requestFocus()
                    } else {
                        binding.tvAppUpdateDetail.text = context.getString(
                            R.string.update_app_latest,
                            BuildConfig.VERSION_NAME
                        )
                        binding.tvAppUpdateDetail.setTextColor(
                            ContextCompat.getColor(context, R.color.accent_green)
                        )
                    }
                }.onFailure { err ->
                    binding.tvAppUpdateDetail.text = context.getString(
                        R.string.update_app_error,
                        err.message ?: context.getString(R.string.check_internet),
                        BuildConfig.VERSION_NAME
                    )
                }
            }

            binding.pbUpdateCheck.visibility = View.GONE
            binding.tvUpdateStatusTitle.text = context.getString(
                when {
                    pendingAppUpdate != null -> R.string.update_ready_title
                    updatedList != null -> R.string.update_done_all_latest
                    else -> R.string.update_done_finished
                }
            )
        }
    }

    private fun startApkDownload(info: AppUpdateInfo) {
        binding.btnInstallAppUpdate.isEnabled = false
        binding.btnInstallAppUpdate.text = context.getString(R.string.btn_downloading)
        binding.pbApkDownload.visibility = View.VISIBLE
        binding.pbApkDownload.progress = 0

        downloadJob?.cancel()
        downloadJob = scope.launch {
            val res = UpdateManager.downloadAndInstallApk(context, info.apkUrl) { pct ->
                if (!isShowing) return@downloadAndInstallApk
                binding.pbApkDownload.progress = pct
                binding.btnInstallAppUpdate.text = context.getString(R.string.btn_downloading_pct, pct)
            }
            if (!isShowing) return@launch
            res.onSuccess {
                binding.btnInstallAppUpdate.text = context.getString(R.string.btn_opening_installer)
                dismiss()
            }.onFailure { err ->
                binding.pbApkDownload.visibility = View.GONE
                binding.btnInstallAppUpdate.isEnabled = true
                binding.btnInstallAppUpdate.text = context.getString(R.string.btn_retry_download)
                Toast.makeText(
                    context,
                    context.getString(R.string.toast_download_failed, err.message ?: ""),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}
