package com.mardous.booming.ui.screen.discover

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import androidx.viewbinding.ViewBinding
import coil3.load
import com.google.android.material.chip.Chip
import com.mardous.booming.R
import com.mardous.booming.coil.DEFAULT_PLAYLIST_IMAGE
import com.mardous.booming.coil.placeholderDrawableRes
import com.mardous.booming.databinding.ItemSpotifyChipsBinding
import com.mardous.booming.databinding.ItemSpotifyShortcutBinding
import com.mardous.booming.databinding.ItemSpotifyShortcutsBinding
import com.mardous.booming.online.data.spotify.SpotifyHomeChip
import com.mardous.booming.online.data.spotify.SpotifyHomeItem

/** One row of a page, bound by [bind]. */
class SingleItemAdapter<B : ViewBinding>(
    private val inflate: (LayoutInflater, ViewGroup, Boolean) -> B,
    private val bind: (B) -> Unit
) : RecyclerView.Adapter<SingleItemAdapter.ViewHolder<B>>() {

    class ViewHolder<B : ViewBinding>(val binding: B) : RecyclerView.ViewHolder(binding.root)

    private val stableId = View.generateViewId().toLong()

    init {
        setHasStableIds(true)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder<B> =
        ViewHolder(inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: ViewHolder<B>, position: Int) = bind(holder.binding)

    override fun getItemCount(): Int = 1

    override fun getItemId(position: Int): Long = stableId
}

/** What narrows the home page to music, podcasts and so on. */
fun chipsAdapter(
    chips: List<SpotifyHomeChip>,
    chosen: String,
    onChoose: (String) -> Unit
) = SingleItemAdapter(ItemSpotifyChipsBinding::inflate) { binding ->
    binding.chipGroup.removeAllViews()
    val all = SpotifyHomeChip("", binding.root.context.getString(R.string.discover_chip_all))
    for (entry in listOf(all) + chips) {
        val chip = LayoutInflater.from(binding.root.context)
            .inflate(R.layout.item_spotify_chip, binding.chipGroup, false) as Chip
        chip.text = entry.label
        chip.isChecked = entry.id == chosen
        chip.setOnClickListener {
            // A second press on the chosen one must not leave none chosen.
            chip.isChecked = true
            if (entry.id != chosen) onChoose(entry.id)
        }
        binding.chipGroup.addView(chip)
    }
}

/** Two columns of small cards, for what the listener comes back to. */
fun shortcutsAdapter(
    items: List<SpotifyHomeItem>,
    onClick: (SpotifyHomeItem) -> Unit
) = SingleItemAdapter(ItemSpotifyShortcutsBinding::inflate) { binding ->
    val inflater = LayoutInflater.from(binding.root.context)
    val columns = listOf(binding.start, binding.end)
    columns.forEach { it.removeAllViews() }
    items.forEachIndexed { index, item ->
        val card = ItemSpotifyShortcutBinding.inflate(inflater, columns[index % 2], true)
        val look = item.look(binding.root.context)
        card.title.text = look.title
        card.image.load(look.imageUrl) {
            placeholderDrawableRes(card.root.context, DEFAULT_PLAYLIST_IMAGE)
        }
        card.root.setOnClickListener { onClick(item) }
    }
}

/** How an item of any kind is shown on a card. */
class CardLook(val title: String, val text: String, val imageUrl: String?, val round: Boolean = false)

fun SpotifyHomeItem.look(context: android.content.Context): CardLook = when (this) {
    is SpotifyHomeItem.Playlist ->
        CardLook(name, ownerName ?: context.getString(R.string.playlist_label), imageUrl)
    is SpotifyHomeItem.Album ->
        CardLook(name, artists.joinToString { it.name }.ifEmpty { context.getString(R.string.album) }, imageUrl)
    is SpotifyHomeItem.Artist ->
        CardLook(name, context.getString(R.string.artist), imageUrl, round = true)
    is SpotifyHomeItem.Track ->
        CardLook(track.name, track.artists.joinToString { it.name }, track.album?.images?.maxByOrNull { it.width ?: 0 }?.url)
}
