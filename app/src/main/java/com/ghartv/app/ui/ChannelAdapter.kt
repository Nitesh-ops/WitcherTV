package com.ghartv.app.ui

import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.ghartv.app.data.Channel
import com.ghartv.app.databinding.ItemChannelBinding
import com.ghartv.app.util.LogoLoader

class ChannelAdapter(
    private val onPlay: (Channel, List<Channel>, Int) -> Unit,
    private val onToggleFavorite: (Channel) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.VH>() {

    private var channels: List<Channel> = emptyList()
    private var favorites: Set<String> = emptySet()

    fun submitList(list: List<Channel>, favoriteKeys: Set<String>) {
        channels = list
        favorites = favoriteKeys
        notifyDataSetChanged()
    }

    fun updateFavorites(favoriteKeys: Set<String>) {
        favorites = favoriteKeys
        notifyDataSetChanged()
    }

    fun updateSingleFavorite(channelKey: String, favoriteKeys: Set<String>) {
        favorites = favoriteKeys
        val idx = channels.indexOfFirst { it.stableKey == channelKey }
        if (idx >= 0) {
            notifyItemChanged(idx)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemChannelBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val ch = channels[position]
        val b = holder.binding

        b.tvChannelNumber.text = ch.number.toString().padStart(2, '0')
        b.tvChannelName.text = ch.name
        b.tvChannelCategory.text = ch.category.localizedName(b.root.context)

        if (ch.resolutionHint.isNotBlank()) {
            b.tvResBadge.visibility = View.VISIBLE
            b.tvResBadge.text = ch.resolutionHint.uppercase()
        } else {
            b.tvResBadge.visibility = View.GONE
        }

        b.ivFavorite.visibility = if (favorites.contains(ch.stableKey)) View.VISIBLE else View.GONE

        LogoLoader.load(ch, b.ivLogo, b.tvLogoFallback)

        val focusedNow = b.cardRoot.hasFocus()
        b.cardRoot.scaleX = if (focusedNow) 1.06f else 1.0f
        b.cardRoot.scaleY = if (focusedNow) 1.06f else 1.0f
        b.cardRoot.elevation = if (focusedNow) 12f else 0f

        b.cardRoot.setOnFocusChangeListener { v, hasFocus ->
            v.animate()
                .scaleX(if (hasFocus) 1.06f else 1.0f)
                .scaleY(if (hasFocus) 1.06f else 1.0f)
                .setDuration(120)
                .start()
            v.elevation = if (hasFocus) 12f else 0f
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
                onToggleFavorite(channels[adapterPos])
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
                    onToggleFavorite(channels[adapterPos])
                }
                true
            } else {
                false
            }
        }
    }

    override fun getItemCount(): Int = channels.size

    class VH(val binding: ItemChannelBinding) : RecyclerView.ViewHolder(binding.root)
}
