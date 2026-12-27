package com.mardous.booming.ui.screen.library.playlists

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import com.google.android.material.shape.RelativeCornerSize
import com.google.android.material.shape.ShapeAppearanceModel
import com.mardous.booming.R
import com.mardous.booming.coil.placeholderDrawableRes
import com.mardous.booming.databinding.ItemListBinding

/** What the Library tab is narrowed to. The names are written to the settings. */
enum class LibraryFilter(@StringRes val titleRes: Int) {
    All(R.string.discover_chip_all),
    Playlists(R.string.playlists_label),
    Albums(R.string.albums_label),
    Artists(R.string.artists_label),
    Local(R.string.library_filter_local);

    companion object {
        fun of(name: String?): LibraryFilter = entries.firstOrNull { it.name == name } ?: All
    }
}

/** One playlist, album or artist, of Spotify or of the phone. [image] is anything Coil can load. */
class LibraryRow(
    val title: String,
    val text: String,
    val image: Any?,
    val placeholder: Int,
    val round: Boolean = false,
    val onClick: () -> Unit
)

class LibraryRowAdapter : RecyclerView.Adapter<LibraryRowAdapter.ViewHolder>() {

    var rows: List<LibraryRow> = emptyList()
        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            if (field.isEmpty() && value.isEmpty()) return
            field = value
            notifyDataSetChanged()
        }

    class ViewHolder(val binding: ItemListBinding) : RecyclerView.ViewHolder(binding.root) {
        val square: ShapeAppearanceModel = binding.image.shapeAppearanceModel
    }

    private val circle = ShapeAppearanceModel.builder().setAllCornerSizes(RelativeCornerSize(0.5f)).build()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(ItemListBinding.inflate(LayoutInflater.from(parent.context), parent, false)).apply {
            binding.menu.isVisible = false
            binding.dragView.isVisible = false
        }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val row = rows[position]
        holder.binding.title.text = row.title
        holder.binding.text.text = row.text
        holder.binding.image.shapeAppearanceModel = if (row.round) circle else holder.square
        holder.binding.image.load(row.image) {
            placeholderDrawableRes(holder.binding.root.context, row.placeholder)
        }
        holder.itemView.setOnClickListener { row.onClick() }
    }

    override fun getItemCount(): Int = rows.size
}
