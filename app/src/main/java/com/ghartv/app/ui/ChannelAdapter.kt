package com.ghartv.app.ui

import android.graphics.Outline
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import com.ghartv.app.R
import com.ghartv.app.data.Channel
import com.ghartv.app.data.EpgRepository
import com.ghartv.app.data.HealthRepository
import com.ghartv.app.data.PrefsManager
import com.ghartv.app.databinding.ItemChannelBinding
import com.ghartv.app.util.LogoLoader

class ChannelAdapter(
    private val prefs: PrefsManager,
    private val onPlay: (Channel, List<Channel>, Int) -> Unit,
    private val onChannelActions: (Channel) -> Unit,
    private val onPreviewFocus: ((Channel, FrameLayout, View) -> Unit)? = null,
    private val onPreviewClear: ((FrameLayout) -> Unit)? = null
) : RecyclerView.Adapter<ChannelAdapter.VH>() {

    private var channels: List<Channel> = emptyList()
    private var orderedFavorites: List<String> = emptyList()

    fun submitList(list: List<Channel>, orderedFavKeys: List<String>) {
        channels = list
        orderedFavorites = orderedFavKeys
        notifyDataSetChanged()
    }

    fun updateFavorites(orderedFavKeys: List<String>) {
        orderedFavorites = orderedFavKeys
        notifyDataSetChanged()
    }

    fun updateSingleFavorite(channelKey: String, orderedFavKeys: List<String>) {
        orderedFavorites = orderedFavKeys
        val idx = channels.indexOfFirst { it.stableKey == channelKey }
        if (idx >= 0) {
            notifyItemChanged(idx)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemChannelBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        val radiusPx = 13f * parent.resources.displayMetrics.density
        binding.logoStage.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
            }
        }
        binding.logoStage.clipToOutline = true
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val ch = channels[position]
        val b = holder.binding
        val ctx = b.root.context

        b.tvChannelNumber.text = ch.number.toString().padStart(2, '0')
        b.tvChannelName.text = ch.name

        val epgNow = EpgRepository.getNowNext(ch).now?.title
        b.tvChannelCategory.text = if (!epgNow.isNullOrBlank()) {
            ctx.getString(R.string.epg_now, epgNow)
        } else {
            "${ch.category.localizedName(ctx)} • ${ch.language}"
        }

        if (ch.resolutionHint.isNotBlank()) {
            b.tvResBadge.visibility = View.VISIBLE
            b.tvResBadge.text = ch.resolutionHint.uppercase()
        } else {
            b.tvResBadge.visibility = View.GONE
        }

        when {
            HealthRepository.isKnownDead(prefs, ch) -> {
                b.tvStatusBadge.visibility = View.VISIBLE
                b.tvStatusBadge.text = ctx.getString(R.string.badge_offline)
            }
            ch.isGeoBlocked -> {
                b.tvStatusBadge.visibility = View.VISIBLE
                b.tvStatusBadge.text = ctx.getString(R.string.badge_geo)
            }
            else -> b.tvStatusBadge.visibility = View.GONE
        }

        val favIdx = orderedFavorites.indexOf(ch.stableKey)
        if (favIdx >= 0) {
            b.ivFavorite.visibility = View.VISIBLE
            if (favIdx < 10) {
                b.tvFavRank.visibility = View.VISIBLE
                b.tvFavRank.text = "#${favIdx + 1}"
            } else {
                b.tvFavRank.visibility = View.GONE
            }
        } else {
            b.ivFavorite.visibility = View.GONE
            b.tvFavRank.visibility = View.GONE
        }

        LogoLoader.load(ch, b.ivLogo, b.tvLogoFallback)

        val focusedNow = b.cardRoot.hasFocus()
        b.cardRoot.scaleX = if (focusedNow) 1.06f else 1.0f
        b.cardRoot.scaleY = if (focusedNow) 1.06f else 1.0f
        b.cardRoot.elevation = if (focusedNow) 12f else 0f

        // Ensure recycled cards never carry stale live preview state
        b.previewContainer.alpha = 0f
        b.previewContainer.visibility = View.GONE
        b.previewLiveBadge.visibility = View.GONE

        b.cardRoot.setOnFocusChangeListener { v, hasFocus ->
            v.animate()
                .scaleX(if (hasFocus) 1.06f else 1.0f)
                .scaleY(if (hasFocus) 1.06f else 1.0f)
                .setDuration(120)
                .start()
            v.elevation = if (hasFocus) 12f else 0f

            val adapterPos = holder.bindingAdapterPosition
            if (hasFocus && adapterPos != RecyclerView.NO_POSITION) {
                onPreviewFocus?.invoke(channels[adapterPos], b.previewContainer, b.previewLiveBadge)
            } else {
                onPreviewClear?.invoke(b.previewContainer)
            }
        }

        b.cardRoot.setOnClickListener {
            val adapterPos = holder.bindingAdapterPosition
            if (adapterPos != RecyclerView.NO_POSITION) {
                onPlay(channels[adapterPos], channels, adapterPos)
            }
        }

        b.cardRoot.setOnLongClickListener {
            val adapterPos = holder.bindingAdapterPosition
            if (adapterPos != RecyclerView.NO_POSITION) {
                onChannelActions(channels[adapterPos])
            }
            true
        }

        b.cardRoot.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN &&
                (keyCode == KeyEvent.KEYCODE_MENU ||
                    keyCode == KeyEvent.KEYCODE_PROG_YELLOW ||
                    keyCode == KeyEvent.KEYCODE_BOOKMARK)
            ) {
                val adapterPos = holder.bindingAdapterPosition
                if (adapterPos != RecyclerView.NO_POSITION) {
                    onChannelActions(channels[adapterPos])
                }
                true
            } else {
                false
            }
        }
    }

    override fun onViewRecycled(holder: VH) {
        super.onViewRecycled(holder)
        onPreviewClear?.invoke(holder.binding.previewContainer)
    }

    override fun getItemCount(): Int = channels.size

    class VH(val binding: ItemChannelBinding) : RecyclerView.ViewHolder(binding.root)
}
