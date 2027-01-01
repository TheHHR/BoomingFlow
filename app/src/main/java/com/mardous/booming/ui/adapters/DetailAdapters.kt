/*
 * Copyright (c) 2026 Christians Martínez Alvarado
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.mardous.booming.ui.adapters

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.mardous.booming.databinding.ItemDetailSectionHeaderBinding
import com.mardous.booming.databinding.ItemDetailWikiBinding
import com.mardous.booming.extensions.resources.setMarkdownText
import com.mardous.booming.extensions.resources.show

class SectionHeaderAdapter(
    private var title: String,
    private val onSortClick: ((View) -> Unit)? = null
) : RecyclerView.Adapter<SectionHeaderAdapter.ViewHolder>() {

    class ViewHolder(val binding: ItemDetailSectionHeaderBinding) : RecyclerView.ViewHolder(binding.root)

    private val stableId = View.generateViewId().toLong()
    private var visible = true

    init {
        setHasStableIds(true)
    }

    fun setVisible(visible: Boolean) {
        if (this.visible != visible) {
            this.visible = visible
            if (visible) notifyItemInserted(0) else notifyItemRemoved(0)
        }
    }

    fun updateTitle(title: String) {
        if (this.title == title) return
        this.title = title
        if (visible) notifyItemChanged(0)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        return ViewHolder(ItemDetailSectionHeaderBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.binding.title.text = title
        holder.binding.sortOrder.isVisible = onSortClick != null
        holder.binding.sortOrder.setOnClickListener { onSortClick?.invoke(it) }
    }

    override fun getItemCount(): Int = if (visible) 1 else 0

    override fun getItemId(position: Int): Long = stableId
}

class WikiAdapter : RecyclerView.Adapter<WikiAdapter.ViewHolder>() {

    class ViewHolder(val binding: ItemDetailWikiBinding) : RecyclerView.ViewHolder(binding.root)

    private val stableId = View.generateViewId().toLong()
    private var title: String? = null
    private var content: String? = null

    init {
        setHasStableIds(true)
    }

    @SuppressLint("NotifyDataSetChanged")
    fun update(title: String?, content: String?) {
        if (content == null) return
        this.title = title
        this.content = content
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        return ViewHolder(ItemDetailWikiBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.binding.wikiTitle.text = title
        if (content != null) {
            holder.binding.wiki.show()
            holder.binding.wiki.setMarkdownText(content!!)
            holder.binding.wiki.setOnClickListener {
                holder.binding.wiki.maxLines = (if (holder.binding.wiki.maxLines == 4) Integer.MAX_VALUE else 4)
            }
        } else {
            holder.binding.wiki.isVisible = false
        }
    }

    override fun getItemCount(): Int = if (title != null || content != null) 1 else 0

    override fun getItemId(position: Int): Long = stableId
}
