package com.mardous.booming.extensions

import android.annotation.SuppressLint
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView

/** What is not alike at either end of two lists; more pairs than this are not worth comparing. */
private const val MAX_PAIRS = 4_000_000L

/**
 * Tells the list only what changed from [old] to [new]. Told that everything did, it loses its place,
 * which shows when songs of Spotify come in page by page above or below what is being looked at.
 */
@SuppressLint("NotifyDataSetChanged")
fun <T> RecyclerView.Adapter<*>.notifyChanges(old: List<T>, new: List<T>, key: (T) -> Any?) {
    if (old == new) return
    val shorter = minOf(old.size, new.size)
    var start = 0
    while (start < shorter && key(old[start]) == key(new[start])) start++
    var end = 0
    while (end < shorter - start && key(old[old.lastIndex - end]) == key(new[new.lastIndex - end])) end++
    if ((old.size - start - end).toLong() * (new.size - start - end) > MAX_PAIRS) {
        notifyDataSetChanged()
        return
    }
    DiffUtil.calculateDiff(object : DiffUtil.Callback() {
        override fun getOldListSize() = old.size
        override fun getNewListSize() = new.size
        override fun areItemsTheSame(oldItem: Int, newItem: Int) = key(old[oldItem]) == key(new[newItem])
        override fun areContentsTheSame(oldItem: Int, newItem: Int) = old[oldItem] == new[newItem]
    }, false).dispatchUpdatesTo(this)
}
