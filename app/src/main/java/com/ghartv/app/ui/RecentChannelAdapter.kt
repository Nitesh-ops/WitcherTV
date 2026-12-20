package com.ghartv.app.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.ghartv.app.data.Channel
import com.ghartv.app.databinding.ItemRecentChannelBinding
import com.ghartv.app.util.LogoLoader

class RecentChannelAdapter(
    private val onPick: (Channel) -> Unit
) : RecyclerView.Adapter<RecentChannelAdapter.VH>() {

    private var items: List<Channel> = emptyList()

    fun submit(list: List<Channel>) {
        items = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemRecentChannelBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val ch = items[position]
        val b = holder.binding
        b.tvRecentName.text = ch.name
        b.tvRecentMeta.text = "${ch.number.toString().padStart(2, '0')} • ${ch.language}"
        LogoLoader.load(ch, b.ivRecentLogo, b.tvRecentFallback)
        b.recentCardRoot.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onPick(items[pos])
        }
    }

    override fun getItemCount(): Int = items.size

    class VH(val binding: ItemRecentChannelBinding) : RecyclerView.ViewHolder(binding.root)
}
