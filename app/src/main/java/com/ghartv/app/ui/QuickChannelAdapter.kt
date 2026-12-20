package com.ghartv.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.ghartv.app.data.Channel
import com.ghartv.app.databinding.ItemQuickChannelBinding

class QuickChannelAdapter(
    private var items: List<Pair<Int, Channel>>,
    private var favorites: Set<String>,
    private var activePlaylistIndex: Int,
    private val onPick: (playlistIndex: Int) -> Unit
) : RecyclerView.Adapter<QuickChannelAdapter.VH>() {

    fun submit(newItems: List<Pair<Int, Channel>>, newActiveIndex: Int, newFavorites: Set<String>) {
        items = newItems
        activePlaylistIndex = newActiveIndex
        favorites = newFavorites
        notifyDataSetChanged()
    }

    fun updateState(newActiveIndex: Int, newFavorites: Set<String>) {
        activePlaylistIndex = newActiveIndex
        favorites = newFavorites
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemQuickChannelBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val (originalIdx, ch) = items[position]
        val b = holder.binding
        b.tvQuickNumber.text = ch.number.toString().padStart(2, '0')
        b.tvQuickName.text = ch.name
        b.tvQuickCategory.text = ch.category.localizedName(b.root.context) +
            if (ch.resolutionHint.isNotBlank()) "  •  ${ch.resolutionHint.uppercase()}" else ""
        b.ivQuickFav.visibility = if (favorites.contains(ch.stableKey)) View.VISIBLE else View.GONE
        b.quickRowRoot.isSelected = originalIdx == activePlaylistIndex

        b.quickRowRoot.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onPick(items[pos].first)
        }
    }

    override fun getItemCount(): Int = items.size

    class VH(val binding: ItemQuickChannelBinding) : RecyclerView.ViewHolder(binding.root)
}
