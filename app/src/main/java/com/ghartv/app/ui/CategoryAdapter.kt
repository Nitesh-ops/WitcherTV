package com.ghartv.app.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.ghartv.app.R
import com.ghartv.app.data.ChannelCategory

class CategoryAdapter(
    private var categories: List<ChannelCategory>,
    private val onSelected: (ChannelCategory) -> Unit
) : RecyclerView.Adapter<CategoryAdapter.VH>() {

    var selectedCategory: ChannelCategory = ChannelCategory.ALL
        private set

    fun submitCategories(newList: List<ChannelCategory>, keepSelected: ChannelCategory) {
        categories = newList
        selectedCategory = if (newList.contains(keepSelected)) keepSelected else ChannelCategory.ALL
        notifyDataSetChanged()
    }

    fun select(category: ChannelCategory) {
        val oldIdx = categories.indexOf(selectedCategory)
        val newIdx = categories.indexOf(category)
        if (newIdx < 0) return
        selectedCategory = category
        if (oldIdx >= 0) notifyItemChanged(oldIdx)
        notifyItemChanged(newIdx)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val tv = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_category, parent, false) as TextView
        return VH(tv)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val category = categories[position]
        val tv = holder.textView
        tv.text = category.localizedName(tv.context)
        val focusedNow = tv.hasFocus()
        tv.isSelected = category == selectedCategory
        tv.scaleX = if (focusedNow) 1.07f else 1f
        tv.scaleY = if (focusedNow) 1.07f else 1f
        updateTextColor(tv, focusedNow)

        tv.setOnFocusChangeListener { _, hasFocus ->
            updateTextColor(tv, hasFocus)
            tv.animate().scaleX(if (hasFocus) 1.07f else 1f).scaleY(if (hasFocus) 1.07f else 1f)
                .setDuration(110).start()
            // Instant category preview when moving with remote D-pad — effortless for parents!
            // Post outside RecyclerView layout/focus pass to prevent IllegalStateException.
            if (hasFocus && category != selectedCategory) {
                tv.post {
                    if (tv.hasFocus() && category != selectedCategory) {
                        select(category)
                        onSelected(category)
                    }
                }
            }
        }

        tv.setOnClickListener {
            select(category)
            onSelected(category)
        }
    }

    private fun updateTextColor(tv: TextView, hasFocus: Boolean) {
        val colorRes = if (hasFocus) R.color.text_dark else R.color.text_primary
        tv.setTextColor(ContextCompat.getColor(tv.context, colorRes))
    }

    override fun getItemCount(): Int = categories.size

    class VH(val textView: TextView) : RecyclerView.ViewHolder(textView)
}
