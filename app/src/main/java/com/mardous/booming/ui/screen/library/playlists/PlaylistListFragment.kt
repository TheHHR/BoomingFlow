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
import com.mardous.booming.core.model.GridViewType
import com.mardous.booming.core.model.sort.SortKey
import com.mardous.booming.core.sort.PlaylistSortMode
import com.mardous.booming.data.local.room.PlaylistWithSongs
import com.mardous.booming.data.model.Album
import com.mardous.booming.data.model.Artist
import com.mardous.booming.extensions.collectPlayerAccent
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
import com.mardous.booming.ui.IBackConsumer
import com.mardous.booming.ui.IPlaylistCallback
import com.mardous.booming.ui.adapters.PlaylistAdapter
import com.mardous.booming.ui.component.base.AbsRecyclerViewCustomGridSizeFragment
import com.mardous.booming.ui.component.menu.onPlaylistMenu
import com.mardous.booming.ui.component.menu.onPlaylistsMenu
import com.mardous.booming.ui.dialogs.playlists.CreatePlaylistDialog
import com.mardous.booming.ui.dialogs.playlists.ImportPlaylistDialog
import com.mardous.booming.ui.screen.discover.SpotifyPlaylistFragment
import com.mardous.booming.ui.screen.discover.chipsAdapter
import com.mardous.booming.ui.screen.discover.look
import com.mardous.booming.ui.screen.discover.openSpotifyItem
import com.mardous.booming.ui.screen.discover.repaint
import com.mardous.booming.ui.screen.library.ReloadType
import com.mardous.booming.ui.screen.library.folders.FolderBrowser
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
    IPlaylistCallback, IBackConsumer {

    override val titleRes: Int = R.string.library_header
    override val isShuffleVisible: Boolean = false
    override val emptyMessageRes: Int
        get() = when (sectionsViewModel.filter.value) {
            LibraryFilter.Albums -> R.string.no_albums_label
            LibraryFilter.Artists -> R.string.no_artists_label
            LibraryFilter.Folders -> R.string.empty_label
            else -> R.string.no_device_playlists
        }

    // The filters are always there.
    override val isListEmpty: Boolean
        get() = (adapter?.itemCount ?: 0) <= 1

    private val sectionsViewModel: PlaylistsSectionsViewModel by viewModel()
    private val authViewModel: StreamingAuthViewModel by activityViewModel()

    private var playlistAdapter: PlaylistAdapter? = null
    private var headers: Map<LibrarySection, LibrarySectionAdapter> = emptyMap()
    private var likedRowAdapter: LikedSongsRowAdapter? = null
    private var spotifyRows: LibraryRowAdapter<SpotifyHomeItem>? = null
    private var albumRows: LibraryRowAdapter<Album>? = null
    private var artistRows: LibraryRowAdapter<Artist>? = null
    private val folders = FolderBrowser(this)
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
        libraryViewModel.getFileSystem().observe(viewLifecycleOwner) { refreshFolders() }
        updateReorderState()
        // The chips.
        collectPlayerAccent { adapter?.repaint(1) }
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

    /** Whether the playlists of the phone belong to the filter. */
    private val wantsPlaylists: Boolean
        get() = filter == LibraryFilter.All || filter == LibraryFilter.Playlists

    /** Whether they can be seen as well. */
    private val showsPlaylists: Boolean
        get() = wantsPlaylists && isOpen(LibrarySection.Playlists)

    private fun isOpen(section: LibrarySection) = section !in Preferences.collapsedLibrarySections

    private fun fold(section: LibrarySection) {
        if (playlistAdapter?.isDragging == true) return
        playlistAdapter?.actionMode?.finish()
        val collapsed = Preferences.collapsedLibrarySections
        Preferences.collapsedLibrarySections = if (section in collapsed) collapsed - section else collapsed + section
        refreshSections()
        updateReorderState()
    }

    /** Shows the title of [section] if it has something, and gives back what of [all] is seen under it. */
    private fun <T> under(section: LibrarySection, all: List<T>, hasMore: Boolean = false): List<T> {
        headers[section]?.isVisible = all.isNotEmpty() || hasMore
        return if (isOpen(section)) all else emptyList()
    }

    private fun choose(name: String) {
        // Mid-drag the list must stay as it is.
        if (playlistAdapter?.isDragging == true) return
        playlistAdapter?.actionMode?.finish()
        folders.adapter?.actionMode?.finish()
        sectionsViewModel.filter.value = LibraryFilter.of(name)
        refreshSections()
        refreshFolders()
        if (filter == LibraryFilter.Folders) folders.reload()
        // Folders have their own sorting and actions.
        requireActivity().invalidateMenu()
        updateReorderState()
        // The chips are bound for the filter that was chosen before.
        adapter?.repaint(1)
        recyclerView.scrollToPosition(0)
    }

    private fun refreshSections() {
        val filter = filter
        val spotify = Preferences.showSpotifyLibraryInPlaylists && spotifyConnected && filter != LibraryFilter.Folders
        val likedVisible = spotify && likedTotal != null &&
            (filter == LibraryFilter.All || filter == LibraryFilter.Playlists)
        likedRowAdapter?.update(
            visible = likedVisible && isOpen(LibrarySection.Spotify),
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
        spotifyRows?.items = under(LibrarySection.Spotify, fromSpotify, hasMore = likedVisible)

        val shownPlaylists = under(LibrarySection.Playlists, if (wantsPlaylists) playlists else emptyList())
        // Mid-drag a new list would snap the dragged one back.
        if (playlistAdapter?.isDragging != true) playlistAdapter?.dataSet = shownPlaylists

        val shownAlbums = if (filter == LibraryFilter.All || filter == LibraryFilter.Albums) albums else emptyList()
        albumRows?.items = under(LibrarySection.Albums, shownAlbums)

        val shownArtists = if (filter == LibraryFilter.All || filter == LibraryFilter.Artists) artists else emptyList()
        artistRows?.items = under(LibrarySection.Artists, shownArtists)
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
            placeholder = look.placeholder,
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

    private fun refreshFolders() {
        val fileSystem = libraryViewModel.getFileSystem().value
        if (filter == LibraryFilter.Folders && fileSystem != null) {
            folders.show(fileSystem, toolbar.menu)
        } else {
            folders.clear()
        }
    }

    override fun handleBackPress(): Boolean = filter == LibraryFilter.Folders && folders.goUp()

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
        if (filter == LibraryFilter.Folders) folders.reload()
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
        headers = LibrarySection.entries.associateWith { section ->
            LibrarySectionAdapter(section, { !isOpen(section) }) { fold(section) }
        }
        likedRowAdapter = LikedSongsRowAdapter { openLikedSongs() }
        spotifyRows = LibraryRowAdapter(::row)
        albumRows = LibraryRowAdapter(::row)
        artistRows = LibraryRowAdapter(::row)

        val concat = ConcatAdapter(
            chipsAdapter(
                LibraryFilter.entries.map { SpotifyHomeChip(it.name, getString(it.titleRes)) },
                { filter.name },
                ::choose
            ),
            headers.getValue(LibrarySection.Spotify),
            likedRowAdapter!!,
            spotifyRows!!,
            headers.getValue(LibrarySection.Playlists),
            playlistAdapter!!,
            headers.getValue(LibrarySection.Albums),
            albumRows!!,
            headers.getValue(LibrarySection.Artists),
            artistRows!!,
            folders.createAdapter()
        )
        refreshSections()
        refreshFolders()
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
        if (filter == LibraryFilter.Folders) folders.reload()
    }

    override fun onFavoriteContentChanged() {
        if (playlistAdapter?.isDragging == true) return
        libraryViewModel.forceReload(ReloadType.Playlists)
    }

    override fun onPause() {
        super.onPause()
        playlistAdapter?.actionMode?.finish()
        folders.adapter?.actionMode?.finish()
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
        if (filter == LibraryFilter.Folders) {
            folders.createMenu(menu, inflater)
            menu.removeItem(R.id.action_grid_size)
            return
        }
        menu.removeItem(R.id.action_view_type)
        menu.add(0, R.id.action_new_playlist, 0, R.string.new_playlist_title)
        menu.add(0, R.id.action_import_playlist, 0, R.string.action_import_playlist)
        PlaylistSortMode.AllPlaylists.createMenu(menu)
    }

    override fun onPrepareMenu(menu: Menu) {
        super.onPrepareMenu(menu)
        if (filter == LibraryFilter.Folders) folders.prepareMenu(menu)
    }

    override fun onMenuItemSelected(item: MenuItem): Boolean {
        if (filter == LibraryFilter.Folders) {
            return folders.onMenuItemSelected(item) || super.onMenuItemSelected(item)
        }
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
