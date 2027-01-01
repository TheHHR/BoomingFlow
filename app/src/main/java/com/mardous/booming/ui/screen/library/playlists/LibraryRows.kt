package com.mardous.booming.ui.screen.library.playlists

import com.mardous.booming.ui.component.FoldItemAnimator
import com.mardous.booming.extensions.notifyChanges
import com.mardous.booming.ui.component.base.MediaEntryViewHolder
import com.google.android.material.imageview.ShapeableImageView
import androidx.annotation.LayoutRes
import android.view.View
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import com.google.android.material.shape.ShapeAppearanceModel
import com.mardous.booming.R
import com.mardous.booming.coil.placeholderDrawableRes
import com.mardous.booming.databinding.ItemLibrarySectionBinding
import com.mardous.booming.ui.screen.discover.roundShape

/** What the Library tab is narrowed to. The names are written to the settings. */
enum class LibraryFilter(@StringRes val titleRes: Int) {
    All(R.string.discover_chip_all),
    Playlists(R.string.playlists_label),
    Albums(R.string.albums_label),
    Artists(R.string.artists_label),
    Folders(R.string.folders_label);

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
    /** Takes the picture, for the page to grow out of. */
    val onClick: (View?) -> Unit
)

/** Shows [items] in [itemLayoutRes], each as the [row] that is made of it when it comes on screen. */
class LibraryRowAdapter<T>(
    @LayoutRes private val itemLayoutRes: Int,
    private val key: (T) -> Any,
    private val row: (T) -> LibraryRow
) : RecyclerView.Adapter<LibraryRowAdapter.ViewHolder>() {

    var items: List<T> = emptyList()
        set(value) {
            val before = field
            field = value
            notifyChanges(before, value, key)
        }

    class ViewHolder(itemView: View) : MediaEntryViewHolder(itemView) {
        val square: ShapeAppearanceModel? = (image as? ShapeableImageView)?.shapeAppearanceModel
        var open: (View?) -> Unit = {}

        init {
            // These have no actions of their own.
            menu?.isVisible = false
            play?.isVisible = false
        }

        override fun onClick(view: View) = open(image)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(LayoutInflater.from(parent.context).inflate(itemLayoutRes, parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val row = row(items[position])
        holder.title?.text = row.title
        holder.text?.text = row.text
        (holder.image as? ShapeableImageView)?.let { image ->
            image.shapeAppearanceModel = if (row.round) roundShape else holder.square!!
            image.load(row.image) { placeholderDrawableRes(image.context, row.placeholder) }
        }
        holder.image?.transitionName = key(items[position]).toString()
        holder.open = row.onClick
    }

    override fun getItemCount(): Int = items.size
}

/** The sections of the Library tab. The names are remembered while a section is collapsed. */
enum class LibrarySection(@StringRes val titleRes: Int) {
    Spotify(R.string.playlists_section_spotify),
    Playlists(R.string.playlists_section_your),
    Albums(R.string.library_local_albums),
    Artists(R.string.library_local_artists)
}

/** The title of [section], which folds it up and out. */
class LibrarySectionAdapter(
    val section: LibrarySection,
    private val isCollapsed: () -> Boolean,
    private val onClick: () -> Unit
) : RecyclerView.Adapter<LibrarySectionAdapter.ViewHolder>() {

    var isVisible = false
        set(value) {
            if (field == value) return
            field = value
            if (value) notifyItemInserted(0) else notifyItemRemoved(0)
        }

    class ViewHolder(val binding: ItemLibrarySectionBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(ItemLibrarySectionBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.binding.title.setText(section.titleRes)
        turn(holder, animate = false)
        holder.itemView.setOnClickListener {
            onClick()
            turn(holder, animate = true)
        }
    }

    private fun turn(holder: ViewHolder, animate: Boolean) {
        val collapsed = isCollapsed()
        val angle = if (collapsed) -90f else 0f
        holder.binding.arrow.animate().cancel()
        if (animate) holder.binding.arrow.animate().setDuration(FoldItemAnimator.DURATION).rotation(angle) else holder.binding.arrow.rotation = angle
        ViewCompat.setStateDescription(
            holder.itemView,
            holder.itemView.context.getString(if (collapsed) R.string.section_collapsed else R.string.section_expanded)
        )
    }

    override fun getItemCount(): Int = if (isVisible) 1 else 0
}
