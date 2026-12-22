package com.ghartv.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.ghartv.app.R
import com.ghartv.app.data.Channel
import com.ghartv.app.data.EpgRepository
import com.ghartv.app.databinding.ItemQuickChannelBinding

class QuickChannelAdapter(
    private var items: List<Pair<Int, Channel>>,
    private var orderedFavorites: List<String>,
    private var activePlaylistIndex: Int,
    private val onPick: (playlistIndex: Int) -> Unit,
    private val onFocusPreview: ((playlistIndex: Int) -> Unit)? = null
) : RecyclerView.Adapter<QuickChannelAdapter.VH>() {

    private var boundEpgByUrl: Map<String, String?> = emptyMap()

    fun submit(
        newItems: List<Pair<Int, Channel>>,
        newActiveIndex: Int,
        newOrderedFavorites: List<String>
    ) {
        val oldItems = items
        val oldActive = activePlaylistIndex
        val oldEpg = boundEpgByUrl
        val newEpg = newItems.associate { (_, ch) -> ch.streamUrl to EpgRepository.getNowNext(ch).now?.title }
        val oldFavRank = orderedFavorites.withIndex().associate { it.value to it.index }
        val newFavRank = newOrderedFavorites.withIndex().associate { it.value to it.index }

        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldItems.size
            override fun getNewListSize(): Int = newItems.size

            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                return oldItems[oldItemPosition].second.streamUrl == newItems[newItemPosition].second.streamUrl
            }

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                val (oldIdx, oldCh) = oldItems[oldItemPosition]
                val (newIdx, newCh) = newItems[newItemPosition]
                return oldIdx == newIdx &&
                    oldCh == newCh &&
                    (oldIdx == oldActive) == (newIdx == newActiveIndex) &&
                    (oldFavRank[oldCh.stableKey] ?: -1) == (newFavRank[newCh.stableKey] ?: -1) &&
                    oldEpg[oldCh.streamUrl] == newEpg[newCh.streamUrl]
            }
        })

        items = newItems
        activePlaylistIndex = newActiveIndex
        orderedFavorites = newOrderedFavorites
        boundEpgByUrl = newEpg
        diff.dispatchUpdatesTo(this)
    }

    fun updateState(newActiveIndex: Int, newOrderedFavorites: List<String>) {
        val favsChanged = orderedFavorites != newOrderedFavorites
        val oldActive = activePlaylistIndex
        activePlaylistIndex = newActiveIndex
        orderedFavorites = newOrderedFavorites
        if (favsChanged) {
            notifyDataSetChanged()
            return
        }
        if (oldActive == newActiveIndex) return
        val oldPos = items.indexOfFirst { it.first == oldActive }
        val newPos = items.indexOfFirst { it.first == newActiveIndex }
        if (oldPos >= 0) notifyItemChanged(oldPos, PAYLOAD_SELECTED)
        if (newPos >= 0) notifyItemChanged(newPos, PAYLOAD_SELECTED)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemQuickChannelBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int, payloads: MutableList<Any>) {
        if (payloads.contains(PAYLOAD_SELECTED)) {
            val originalIdx = items[position].first
            holder.binding.quickRowRoot.isSelected = originalIdx == activePlaylistIndex
            return
        }
        super.onBindViewHolder(holder, position, payloads)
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

        b.quickRowRoot.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onFocusPreview?.invoke(items[pos].first)
                }
            }
        }

        b.quickRowRoot.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onPick(items[pos].first)
        }
    }

    override fun getItemCount(): Int = items.size

    class VH(val binding: ItemQuickChannelBinding) : RecyclerView.ViewHolder(binding.root)

    companion object {
        private const val PAYLOAD_SELECTED = "payload_selected"
    }
}
