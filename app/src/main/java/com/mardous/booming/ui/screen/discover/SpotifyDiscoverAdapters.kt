package com.mardous.booming.ui.screen.discover

import android.widget.ImageView
import com.mardous.booming.ui.component.menu.newPopupMenu
import com.mardous.booming.data.model.Album
import com.mardous.booming.online.spotify.toSong
import com.mardous.booming.extensions.notifyChanges
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.annotation.LayoutRes
import androidx.core.view.isVisible
import androidx.core.view.isInvisible
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.textview.MaterialTextView
import com.mardous.booming.R
import com.mardous.booming.core.model.theme.AccentSchemes
import com.mardous.booming.core.PlayerAccentState
import com.mardous.booming.extensions.isNightMode
import com.mardous.booming.extensions.resources.RowSelectionStyle
import com.mardous.booming.extensions.resources.applyBadgePlayerAccent
import com.mardous.booming.extensions.resources.applyRowSelectionPlayerAccent
import com.mardous.booming.coil.DEFAULT_SONG_IMAGE
import com.mardous.booming.coil.placeholderDrawableRes
import com.mardous.booming.coil.songImage
import com.mardous.booming.data.model.UnindexedSong
import com.mardous.booming.online.data.spotify.SpotifyHomeItem
import com.mardous.booming.online.data.spotify.SpotifyTrack
import com.mardous.booming.online.data.spotify.thumbnailUrl
import com.mardous.booming.online.download.DownloadRegistry
import com.mardous.booming.ui.component.base.AbsMultiSelectAdapter
import com.mardous.booming.util.Preferences
import com.mardous.booming.util.SwipeToQueueCallback
import coil3.load
import kotlin.properties.Delegates

class SpotifyCardAdapter(
    @LayoutRes private val layout: Int = R.layout.item_spotify_card,
    /** Of the shelf: one album can be on two, and each picture needs a name of its own. */
    private val name: String,
    private val onClick: (SpotifyHomeItem, View) -> Unit
) : RecyclerView.Adapter<SpotifyCardAdapter.ViewHolder>() {

    var dataSet: List<SpotifyHomeItem> by Delegates.observable(emptyList()) { _, old, new ->
        notifyChanges(old, new) { it.uri }
    }

    /** Those of the phone, by the uri they have here: they have their own cover, and a badge. */
    var localAlbums: Map<String, Album> = emptyMap()

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val image: ShapeableImageView = itemView.findViewById(R.id.image)
        val title: MaterialTextView = itemView.findViewById(R.id.title)
        val text: MaterialTextView = itemView.findViewById(R.id.text)
        val badge: ImageView? = itemView.findViewById(R.id.badge)
        val squareShape = image.shapeAppearanceModel
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val holder = ViewHolder(LayoutInflater.from(parent.context).inflate(layout, parent, false))
        if (layout == R.layout.item_home_card) {
            // As in rustify: two cards and a third of the next one, whatever the phone.
            val density = parent.resources.displayMetrics.density
            val width = ((parent.resources.configuration.screenWidthDp - 40f) / 2.35f).coerceIn(124f, 168f).times(density).toInt()
            holder.itemView.layoutParams.width = width
            holder.image.layoutParams.height = width
        }
        return holder
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = dataSet[position]
        val look = item.look(holder.itemView.context)
        holder.title.text = look.title
        holder.text.text = look.text
        holder.image.shapeAppearanceModel = if (look.round) roundShape else holder.squareShape
        val local = localAlbums[item.uri]
        holder.image.load(local ?: look.image) {
            placeholderDrawableRes(holder.itemView.context, look.placeholder)
        }
        holder.badge?.isVisible = local != null
        if (local != null) holder.badge?.applyBadgePlayerAccent()
        holder.image.transitionName = "$name/${item.uri}"
        holder.itemView.setOnClickListener { onClick(item, holder.image) }
    }

    override fun getItemCount(): Int = dataSet.size
}

class SpotifyTrackAdapter(
    activity: androidx.fragment.app.FragmentActivity,
    private val onTrackClick: (Int) -> Unit,
    private val onPlayNext: (Int) -> Unit,
    private val onAddToQueue: (Int) -> Unit,
    private val onDownload: (Int) -> Unit = {},
    private val onLocalMenuItem: (com.mardous.booming.data.model.Song, MenuItem) -> Boolean = { _, _ -> false },
    private val onMultipleItemsAction: (MenuItem, List<com.mardous.booming.data.model.Song>) -> Unit = { _, _ -> }
) : AbsMultiSelectAdapter<SpotifyTrackAdapter.ViewHolder, com.mardous.booming.data.model.Song>(
    activity, R.menu.menu_media_selection
) {

    init {
        // Required: this adapter is wrapped in ConcatAdapters with
        // ISOLATED_STABLE_IDS on the unified Spotify detail pages,
        // which crashes at attach time unless every sub adapter has
        // stable IDs.
        setHasStableIds(true)
    }

    /** The songs of the phone among the tracks, by the id of the track. */
    var localSongs: Map<String, com.mardous.booming.data.model.Song> = emptyMap()

    var dataSet: List<SpotifyTrack> by Delegates.observable(emptyList()) { _, old, new ->
        notifyChanges(old, new) { it.id }
    }

    var downloadedTrackIds: Set<String> = emptySet()
        set(value) {
            val before = field
            field = value
            // Only the rows whose badge comes or goes.
            dataSet.forEachIndexed { index, track ->
                if ((track.id in before) != (track.id in value)) notifyItemChanged(index)
            }
        }

    /**
     * Accent from the playlist cover when present (detail page); badge
     * tint uses it over the player accent. 0 = no override.
     */
    var headerAccent: Int = 0
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    override fun getIdentifier(position: Int): com.mardous.booming.data.model.Song? {
        val item = dataSet.getOrNull(position) ?: return null
        if (item.id.isBlank()) return null
        return localSongs[item.id] ?: item.toSong()
    }

    override fun getName(item: com.mardous.booming.data.model.Song): String {
        return item.title
    }

    override fun onMultipleItemAction(menuItem: MenuItem, selection: List<com.mardous.booming.data.model.Song>) {
        onMultipleItemsAction(menuItem, selection)
    }

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView), SwipeToQueueCallback.Target {
        val image: ShapeableImageView = itemView.findViewById(R.id.image)
        val badge: ShapeableImageView = itemView.findViewById(R.id.badge)
        val title: MaterialTextView = itemView.findViewById(R.id.title)
        val text: MaterialTextView = itemView.findViewById(R.id.text)
        val menu: View = itemView.findViewById(R.id.menu)

        override val canSwipeToQueue: Boolean
            get() = !isInQuickSelectMode && bindingAdapterPosition != RecyclerView.NO_POSITION

        override fun onSwipeToQueue(playNext: Boolean) {
            val position = bindingAdapterPosition
            if (position == RecyclerView.NO_POSITION) return
            if (playNext) onPlayNext(position) else onAddToQueue(position)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_spotify_track, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val track = dataSet[position]
        val context = holder.itemView.context
        val identifier = getIdentifier(position)
        val isChecked = identifier?.let { isChecked(it) } == true
        holder.itemView.isActivated = isChecked
        val rowAccent = if (Preferences.followPlayerColor) {
            PlayerAccentState.accentColor.value
        } else {
            0
        }
        holder.itemView.applyRowSelectionPlayerAccent(rowAccent, isChecked, RowSelectionStyle.Plain)
        holder.title.text = track.name

        val parts = buildList {
            if (track.explicit) add("E")
            val artists = track.artists.joinToString { it.name }
            if (artists.isNotEmpty()) add(artists)
            add(formatDuration(track.durationMs))
            track.playcount?.let { add(java.text.NumberFormat.getIntegerInstance().format(it)) }
        }
        holder.text.text = parts.joinToString(" \u2022 ")

        val local = localSongs[track.id]
        val isDownloaded = downloadedTrackIds.contains(track.id)
        if (local != null) {
            holder.image.songImage(local)
        } else if (isDownloaded) {
            val localUri = DownloadRegistry.spotifyTrackUri(track.id)
            if (localUri != null) {
                holder.image.songImage(
                    UnindexedSong(
                        uri = android.net.Uri.parse(localUri),
                        id = track.id.hashCode().toLong(),
                        data = "yt:${track.id}",
                        title = track.name,
                        size = 0,
                        duration = track.durationMs.toLong(),
                        albumName = track.album?.name.orEmpty(),
                        artistName = track.artists.joinToString { it.name }
                    )
                )
            } else {
                holder.image.load(track.thumbnailUrl()) {
                    placeholderDrawableRes(context, DEFAULT_SONG_IMAGE)
                }
            }
        } else {
            holder.image.load(track.thumbnailUrl()) {
                placeholderDrawableRes(context, DEFAULT_SONG_IMAGE)
            }
        }

        holder.itemView.setOnClickListener {
            if (isInQuickSelectMode) {
                toggleChecked(position)
            } else {
                onTrackClick(position)
            }
        }
        holder.itemView.setOnLongClickListener {
            if (identifier != null) {
                toggleChecked(position)
            } else {
                holder.menu.callOnClick()
            }
            true
        }
        holder.badge.isVisible = isDownloaded || local != null
        val accent = if (headerAccent != 0) {
            headerAccent
        } else if (com.mardous.booming.util.Preferences.followPlayerColor) {
            com.mardous.booming.core.PlayerAccentState.accentColor.value
        } else {
            0
        }
        if (accent != 0) {
            val scheme = AccentSchemes.viewScheme(accent, context.isNightMode)
            holder.badge.applyBadgePlayerAccent(accent, scheme.primary, scheme.onPrimary)
        } else {
            holder.badge.applyBadgePlayerAccent(0, 0, 0)
        }
        holder.menu.isInvisible = isChecked
        holder.menu.setOnClickListener { view ->
            if (local != null) {
                newPopupMenu(view, R.menu.menu_item_song) { it.removeItem(R.id.action_play) }.apply {
                    setOnMenuItemClickListener { onLocalMenuItem(local, it) }
                    show()
                }
                return@setOnClickListener
            }
            val popup = android.widget.PopupMenu(context, view)
            popup.menu.add(0, 1, 0, context.getString(R.string.play_next_label))
            popup.menu.add(0, 2, 1, context.getString(R.string.add_to_queue_label))
            if (isDownloaded) {
                popup.menu.add(0, 3, 2, context.getString(R.string.download_refresh))
            } else {
                popup.menu.add(0, 3, 2, context.getString(R.string.download_started_label))
            }
            popup.setOnMenuItemClickListener { menuItem ->
                when (menuItem.itemId) {
                    1 -> onPlayNext(position)
                    2 -> onAddToQueue(position)
                    3 -> onDownload(position)
                }
                true
            }
            popup.show()
        }
    }

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        SwipeToQueueCallback.attach(recyclerView)
    }

    override fun getItemCount(): Int = dataSet.size

    // Stable per-track ids: the lists are deduped by id upstream.
    override fun getItemId(position: Int): Long =
        dataSet.getOrNull(position)?.id?.hashCode()?.toLong() ?: position.toLong()

    private fun formatDuration(durationMs: Int): String {
        val totalSeconds = durationMs / 1000
        return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
    }
}
