package com.ghartv.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.ghartv.app.R
import com.ghartv.app.data.Channel
import com.ghartv.app.data.EpgRepository
import com.ghartv.app.databinding.ItemQuickChannelBinding

class QuickChannelAdapter(
    private var items: List<Pair<Int, Channel>>,
    private var orderedFavorites: List<String>,
    private var activePlaylistIndex: Int,
    private val onPick: (playlistIndex: Int) -> Unit
) : RecyclerView.Adapter<QuickChannelAdapter.VH>() {

    fun submit(
        newItems: List<Pair<Int, Channel>>,
        newActiveIndex: Int,
        newOrderedFavorites: List<String>
    ) {
        items = newItems
        activePlaylistIndex = newActiveIndex
        orderedFavorites = newOrderedFavorites
        notifyDataSetChanged()
    }

    fun updateState(newActiveIndex: Int, newOrderedFavorites: List<String>) {
        activePlaylistIndex = newActiveIndex
        orderedFavorites = newOrderedFavorites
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
        val ctx = b.root.context
        b.tvQuickNumber.text = ch.number.toString().padStart(2, '0')
        b.tvQuickName.text = ch.name

        val epgNow = EpgRepository.getNowNext(ch).now?.title
        b.tvQuickCategory.text = if (!epgNow.isNullOrBlank()) {
            ctx.getString(R.string.epg_now, epgNow)
        } else {
            val resPart = if (ch.resolutionHint.isNotBlank()) "  •  ${ch.resolutionHint.uppercase()}" else ""
            "${ch.category.localizedName(ctx)} • ${ch.language}$resPart"
        }

        val favIdx = orderedFavorites.indexOf(ch.stableKey)
        if (favIdx >= 0) {
            b.ivQuickFav.visibility = View.VISIBLE
            if (favIdx < 10) {
                b.tvQuickFavRank.visibility = View.VISIBLE
                b.tvQuickFavRank.text = "#${favIdx + 1}"
            } else {
                b.tvQuickFavRank.visibility = View.GONE
            }
        } else {
            b.ivQuickFav.visibility = View.GONE
            b.tvQuickFavRank.visibility = View.GONE
        }

        b.quickRowRoot.isSelected = originalIdx == activePlaylistIndex

        b.quickRowRoot.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onPick(items[pos].first)
        }
    }

    override fun getItemCount(): Int = items.size

    class VH(val binding: ItemQuickChannelBinding) : RecyclerView.ViewHolder(binding.root)
}
