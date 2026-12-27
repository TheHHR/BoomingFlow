/*
 * Copyright (c) 2024 Christians MartA-nez Alvarado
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

package com.mardous.booming.ui.screen.library.playlists

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import androidx.core.content.edit
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mardous.booming.R
import com.mardous.booming.coil.DEFAULT_ALBUM_IMAGE
import com.mardous.booming.coil.DEFAULT_ARTIST_IMAGE
import com.mardous.booming.coil.DEFAULT_PLAYLIST_IMAGE
import com.mardous.booming.core.model.GridViewType
import com.mardous.booming.core.model.sort.SortKey
import com.mardous.booming.core.sort.PlaylistSortMode
import com.mardous.booming.data.local.room.PlaylistWithSongs
import com.mardous.booming.data.model.Album
import com.mardous.booming.data.model.Artist
import com.mardous.booming.extensions.launchAndRepeatWithViewLifecycle
import com.mardous.booming.extensions.media.displayArtistName
import com.mardous.booming.extensions.media.displayName
import com.mardous.booming.extensions.navigation.albumDetailArgs
import com.mardous.booming.extensions.navigation.artistDetailArgs
import com.mardous.booming.extensions.navigation.playlistDetailArgs
import com.mardous.booming.extensions.navigation.spotifyPlaylistArgs
import com.mardous.booming.extensions.resources.FastScrollGate
import com.mardous.booming.extensions.resources.createGatedFastScroller
import com.mardous.booming.online.data.spotify.SpotifyHomeChip
import com.mardous.booming.online.data.spotify.SpotifyHomeItem
import com.mardous.booming.online.viewmodel.SpotifyAuthState
import com.mardous.booming.ui.IPlaylistCallback
import com.mardous.booming.ui.adapters.PlaylistAdapter
import com.mardous.booming.ui.adapters.SectionHeaderAdapter
import com.mardous.booming.ui.component.base.AbsRecyclerViewCustomGridSizeFragment
import com.mardous.booming.ui.component.menu.onPlaylistMenu
import com.mardous.booming.ui.component.menu.onPlaylistsMenu
import com.mardous.booming.ui.dialogs.playlists.CreatePlaylistDialog
import com.mardous.booming.ui.dialogs.playlists.ImportPlaylistDialog
import com.mardous.booming.ui.screen.discover.SpotifyPlaylistFragment
import com.mardous.booming.ui.screen.discover.chipsAdapter
import com.mardous.booming.ui.screen.discover.look
import com.mardous.booming.ui.screen.discover.openSpotifyItem
import com.mardous.booming.ui.screen.library.ReloadType
import com.mardous.booming.online.viewmodel.StreamingAuthViewModel
import com.mardous.booming.util.Preferences
import kotlinx.coroutines.launch
import me.zhanghai.android.fastscroll.FastScroller
import org.koin.androidx.viewmodel.ext.android.activityViewModel
import org.koin.androidx.viewmodel.ext.android.viewModel

/**
 * @author Christians M. A. (mardous)
 */
class PlaylistListFragment : AbsRecyclerViewCustomGridSizeFragment<RecyclerView.Adapter<*>, GridLayoutManager>(),
    IPlaylistCallback {

    override val titleRes: Int = R.string.library_header
    override val isShuffleVisible: Boolean = false
    override val emptyMessageRes: Int
        get() = when (sectionsViewModel.filter.value) {
            LibraryFilter.Albums -> R.string.no_albums_label
            LibraryFilter.Artists -> R.string.no_artists_label
            else -> R.string.no_device_playlists
        }

    // The filters are always there.
    override val isListEmpty: Boolean
        get() = (adapter?.itemCount ?: 0) <= 1

    private val sectionsViewModel: PlaylistsSectionsViewModel by viewModel()
    private val authViewModel: StreamingAuthViewModel by activityViewModel()

    private var playlistAdapter: PlaylistAdapter? = null
    private var yourHeaderAdapter: SectionHeaderAdapter? = null
    private var likedRowAdapter: LikedSongsRowAdapter? = null
    private var spotifyHeaderAdapter: SectionHeaderAdapter? = null
    private var spotifyRows: LibraryRowAdapter? = null
    private var albumsHeaderAdapter: SectionHeaderAdapter? = null
    private var albumRows: LibraryRowAdapter? = null
    private var artistsHeaderAdapter: SectionHeaderAdapter? = null
    private var artistRows: LibraryRowAdapter? = null
    private var fastScrollGate: FastScrollGate? = null

    private var playlists: List<PlaylistWithSongs> = emptyList()
    private var albums: List<Album> = emptyList()
    private var artists: List<Artist> = emptyList()
    private var likedTotal: Int? = null
    private var saved: List<SpotifyHomeItem> = emptyList()
    private var spotifyConnected = false

    override val maxGridSize: Int
        get() = if (isLandscape) resources.getInteger(R.integer.max_playlist_columns_land)
        else resources.getInteger(R.integer.max_playlist_columns)

    override val itemLayoutRes: Int
        get() = if (isGridMode) R.layout.item_playlist
        else R.layout.item_list

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        libraryViewModel.getPlaylists().observe(viewLifecycleOwner) { list ->
            playlists = list
            // Skip dataset swaps mid-drag: they invalidate every holder,
            // abort the drag and snap the item back to its old spot. The
            // next reload (after the drag-end save) delivers the order.
            if (playlistAdapter?.isDragging == true) return@observe
            refreshSections()
        }
        libraryViewModel.getAlbums().observe(viewLifecycleOwner) { list ->
            albums = list
            refreshSections()
        }
        libraryViewModel.getArtists().observe(viewLifecycleOwner) { list ->
            artists = list
            refreshSections()
        }
        updateReorderState()
        viewLifecycleOwner.launchAndRepeatWithViewLifecycle {
            launch {
                authViewModel.authState.collect { state ->
                    // A stored session counts as connected for display:
                    // the shelf is cached and must not wait for the
                    // live verifySession() roundtrip (or its offline
                    // timeout). Only an explicit NOT_CONNECTED hides it.
                    val hasStoredSession = com.mardous.booming.online.data.spotify.SpotifyPrefs
                        .isConnected(requireContext())
                    spotifyConnected = state == SpotifyAuthState.CONNECTED ||
                        (hasStoredSession && state != SpotifyAuthState.NOT_CONNECTED)
                    // The Playlists tab skips the sections load entirely when
                    // the Spotify library lives on Discover instead: no
                    // network round-trips for data nothing here displays.
                    if (spotifyConnected && Preferences.showSpotifyLibraryInPlaylists) {
                        sectionsViewModel.load()
                    }
                    refreshSections()
                }
            }
            launch {
                sectionsViewModel.likedTotal.collect { total ->
                    likedTotal = total
                    refreshSections()
                }
            }
            launch {
                sectionsViewModel.saved.collect { list ->
                    saved = list
                    refreshSections()
                }
            }
        }
    }

    private val filter: LibraryFilter get() = sectionsViewModel.filter.value

    /** Whether the playlists of the phone are among what is shown. */
    private val showsPlaylists: Boolean
        get() = filter != LibraryFilter.Albums && filter != LibraryFilter.Artists

    private fun choose(name: String) {
        // Mid-drag the list must stay as it is.
        if (playlistAdapter?.isDragging == true) return
        playlistAdapter?.actionMode?.finish()
        sectionsViewModel.filter.value = LibraryFilter.of(name)
        refreshSections()
        updateReorderState()
        // The chips are bound for the filter that was chosen before.
        adapter?.notifyItemChanged(0)
        recyclerView.scrollToPosition(0)
    }

    private fun refreshSections() {
        val filter = filter
        val spotify = Preferences.showSpotifyLibraryInPlaylists && spotifyConnected && filter != LibraryFilter.Local
        val likedVisible = spotify && likedTotal != null &&
            (filter == LibraryFilter.All || filter == LibraryFilter.Playlists)
        likedRowAdapter?.update(
            visible = likedVisible,
            subtitle = likedTotal?.let { getString(R.string.liked_songs_subtitle, it) }.orEmpty()
        )

        val fromSpotify = if (spotify) {
            when (filter) {
                LibraryFilter.Playlists -> saved.filterIsInstance<SpotifyHomeItem.Playlist>()
                LibraryFilter.Albums -> saved.filterIsInstance<SpotifyHomeItem.Album>()
                LibraryFilter.Artists -> saved.filterIsInstance<SpotifyHomeItem.Artist>()
                else -> saved
            }
        } else {
            emptyList()
        }
        spotifyHeaderAdapter?.setVisible(likedVisible || fromSpotify.isNotEmpty())
        spotifyRows?.rows = fromSpotify.map(::row)

        val shownPlaylists = if (showsPlaylists) playlists else emptyList()
        yourHeaderAdapter?.setVisible(shownPlaylists.isNotEmpty())
        // Mid-drag a new list would snap the dragged one back.
        if (playlistAdapter?.isDragging != true) playlistAdapter?.dataSet = shownPlaylists

        val shownAlbums = if (filter == LibraryFilter.All || filter == LibraryFilter.Albums) albums else emptyList()
        albumsHeaderAdapter?.setVisible(shownAlbums.isNotEmpty())
        albumRows?.rows = shownAlbums.map(::row)

        val shownArtists = if (filter == LibraryFilter.All || filter == LibraryFilter.Artists) artists else emptyList()
        artistsHeaderAdapter?.setVisible(shownArtists.isNotEmpty())
        artistRows?.rows = shownArtists.map(::row)
    }

    private fun row(item: SpotifyHomeItem): LibraryRow {
        val look = item.look(requireContext())
        val kind = when (item) {
            is SpotifyHomeItem.Playlist -> getString(R.string.playlist_label)
            is SpotifyHomeItem.Album -> getString(R.string.album)
            else -> getString(R.string.artist)
        }
        return LibraryRow(
            title = look.title,
            text = if (look.text == kind) kind else "$kind \u2022 ${look.text}",
            image = look.imageUrl,
            placeholder = when (item) {
                is SpotifyHomeItem.Playlist -> DEFAULT_PLAYLIST_IMAGE
                is SpotifyHomeItem.Album -> DEFAULT_ALBUM_IMAGE
                else -> DEFAULT_ARTIST_IMAGE
            },
            round = look.round
        ) { openSpotifyItem(item) }
    }

    private fun row(album: Album) = LibraryRow(
        title = album.name,
        text = album.displayArtistName(),
        image = album,
        placeholder = DEFAULT_ALBUM_IMAGE
    ) { findNavController().navigate(R.id.nav_album_detail, albumDetailArgs(album.id)) }

    private fun row(artist: Artist) = LibraryRow(
        title = artist.displayName(),
        text = getString(R.string.artist),
        image = artist,
        placeholder = DEFAULT_ARTIST_IMAGE,
        round = true
    ) { findNavController().navigate(R.id.nav_artist_detail, artistDetailArgs(artist)) }

    private fun openLikedSongs() {
        findNavController().navigate(
            R.id.nav_spotify_playlist,
            spotifyPlaylistArgs(SpotifyPlaylistFragment.LIKED_SONGS_ID)
        )
    }

    override fun onResume() {
        super.onResume()
        libraryViewModel.forceReload(ReloadType.Playlists)
        libraryViewModel.forceReload(ReloadType.Albums)
        libraryViewModel.forceReload(ReloadType.Artists)
    }

    /**
     * Playlist drag reorder exists only in Custom order and only in the
     * list view; grid cards have no drag handle.
     */
    private fun updateReorderState() {
        playlistAdapter?.setCanReorder(
            // Never while they are filtered out: leaving the screen saves the order that is shown.
            !isGridMode && showsPlaylists && PlaylistSortMode.AllPlaylists.selectedKey == SortKey.Custom
        )
    }

    /**
     * The fast scroller grabs gestures inside a 48dp strip along the
     * trailing edge — exactly where the drag handles sit — so the
     * playlists tab gets a gated scroller that stands down while a
     * reorder session is armed (see [onDragSessionChanged] below).
     */
    override fun createFastScroller(recyclerView: RecyclerView): FastScroller {
        return recyclerView.createGatedFastScroller().also {
            fastScrollGate = it.gate
        }.scroller
    }

    override fun createLayoutManager(): GridLayoutManager {
        return GridLayoutManager(requireContext(), gridSize).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int {
                    val concat = adapter as? ConcatAdapter ?: return spanCount
                    val adapterAndPosition = concat.getWrappedAdapterAndPosition(position)
                    return if (adapterAndPosition.first is PlaylistAdapter) 1 else spanCount
                }
            }
        }
    }

    override fun createAdapter(): RecyclerView.Adapter<*> {
        notifyLayoutResChanged(itemLayoutRes)
        val dataSet = if (showsPlaylists) playlists else emptyList()
        playlistAdapter = PlaylistAdapter(
            mainActivity,
            dataSet,
            itemLayoutRes,
            this,
            onOrderChanged = {
                // Persist at drag end so in-tab reloads never snap the
                // dragged item back to the old DB order.
                playlistAdapter?.let { adapter ->
                    if (adapter.canReorder &&
                        PlaylistSortMode.AllPlaylists.selectedKey == SortKey.Custom
                    ) {
                        libraryViewModel.savePlaylistOrder(adapter.dataSet.toList())
                    }
                }
            },
            onDragSessionChanged = { sessionActive ->
                android.util.Log.d("BoomingFlowDrag", "tab gate: touchEnabled=${!sessionActive}")
                fastScrollGate?.touchEnabled = !sessionActive
            }
        )
        yourHeaderAdapter = SectionHeaderAdapter(getString(R.string.playlists_section_your))
        likedRowAdapter = LikedSongsRowAdapter { openLikedSongs() }
        spotifyHeaderAdapter = SectionHeaderAdapter(getString(R.string.playlists_section_spotify))
        spotifyRows = LibraryRowAdapter()
        albumsHeaderAdapter = SectionHeaderAdapter(getString(R.string.library_local_albums))
        albumRows = LibraryRowAdapter()
        artistsHeaderAdapter = SectionHeaderAdapter(getString(R.string.library_local_artists))
        artistRows = LibraryRowAdapter()

        val concat = ConcatAdapter(
            chipsAdapter(
                LibraryFilter.entries.map { SpotifyHomeChip(it.name, getString(it.titleRes)) },
                { filter.name },
                ::choose
            ),
            spotifyHeaderAdapter!!,
            likedRowAdapter!!,
            spotifyRows!!,
            yourHeaderAdapter!!,
            playlistAdapter!!,
            albumsHeaderAdapter!!,
            albumRows!!,
            artistsHeaderAdapter!!,
            artistRows!!
        )
        refreshSections()
        playlistAdapter?.attachToRecyclerView(recyclerView)
        return concat
    }

    override fun playlistClick(playlist: PlaylistWithSongs) {
        findNavController().navigate(R.id.nav_playlist_detail, playlistDetailArgs(playlist.playlistEntity.playListId))
    }

    override fun playlistMenuItemClick(playlist: PlaylistWithSongs, menuItem: MenuItem): Boolean {
        return playlist.onPlaylistMenu(this, menuItem)
    }

    override fun playlistsMenuItemClick(playlists: List<PlaylistWithSongs>, menuItem: MenuItem) {
        playlists.onPlaylistsMenu(this, menuItem)
    }

    override fun onMediaContentChanged() {
        // A mid-drag reload invalidates every holder (positions ->
        // NO_POSITION), aborts the drag and snaps the item back; the
        // save at drag end keeps the DB current instead.
        if (playlistAdapter?.isDragging == true) return
        libraryViewModel.forceReload(ReloadType.Playlists)
    }

    override fun onFavoriteContentChanged() {
        if (playlistAdapter?.isDragging == true) return
        libraryViewModel.forceReload(ReloadType.Playlists)
    }

    override fun onPause() {
        super.onPause()
        playlistAdapter?.actionMode?.finish()
        playlistAdapter?.let { adapter ->
            // Persist the (possibly dragged) manual order — never under
            // an active Name/SongCount sort, where dataSet is the sorted
            // view rather than the manual order.
            if (adapter.canReorder &&
                PlaylistSortMode.AllPlaylists.selectedKey == SortKey.Custom
            ) {
                libraryViewModel.savePlaylistOrder(adapter.dataSet.toList())
            }
        }
    }

    override fun onCreateMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateMenu(menu, inflater)
        menu.removeItem(R.id.action_view_type)
        menu.add(0, R.id.action_new_playlist, 0, R.string.new_playlist_title)
        menu.add(0, R.id.action_import_playlist, 0, R.string.action_import_playlist)
        PlaylistSortMode.AllPlaylists.createMenu(menu)
    }

    override fun onMenuItemSelected(item: MenuItem): Boolean {
        if (PlaylistSortMode.AllPlaylists.sortItemSelected(item)) {
            updateReorderState()
            libraryViewModel.forceReload(ReloadType.Playlists)
            return true
        }
        return when (item.itemId) {
            R.id.action_new_playlist -> {
                CreatePlaylistDialog()
                    .show(childFragmentManager, "NEW_PLAYLIST")
                true
            }
            R.id.action_import_playlist -> {
                ImportPlaylistDialog().show(childFragmentManager, "IMPORT_PLAYLIST")
                true
            }
            else -> super.onMenuItemSelected(item)
        }
    }

    override fun getSavedViewType(): GridViewType {
        return GridViewType.Normal
    }

    override fun saveViewType(viewType: GridViewType) {}

    override fun getSavedGridSize(): Int {
        return sharedPreferences.getInt(GRID_SIZE, defaultGridSize)
    }

    override fun saveGridSize(newGridSize: Int) {
        sharedPreferences.edit { putInt(GRID_SIZE, newGridSize) }
    }

    @SuppressLint("NotifyDataSetChanged")
    override fun onGridSizeChanged(isLand: Boolean, gridColumns: Int) {
        layoutManager?.spanCount = gridColumns
        adapter?.notifyDataSetChanged()
        updateReorderState()
    }

    companion object {
        private const val GRID_SIZE = "playlists_grid_size"
    }
}
