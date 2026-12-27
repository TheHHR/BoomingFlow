package com.mardous.booming.ui.screen.discover

import android.os.Bundle
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mardous.booming.R
import com.mardous.booming.databinding.FragmentDiscoverBinding
import com.mardous.booming.databinding.ItemSpotifyConnectBinding
import com.mardous.booming.extensions.launchAndRepeatWithViewLifecycle
import com.mardous.booming.extensions.collectPlayerAccent
import com.mardous.booming.extensions.resources.applyPlayerAccent
import com.mardous.booming.extensions.navigation.spotifyPlaylistArgs
import com.mardous.booming.online.data.spotify.SpotifyAlbum
import com.mardous.booming.online.data.spotify.SpotifyArtist
import com.mardous.booming.online.data.spotify.SpotifyHomeItem
import com.mardous.booming.online.data.spotify.SpotifyPlaylist
import com.mardous.booming.online.data.spotify.SpotifyPrefs
import com.mardous.booming.online.data.spotify.thumbnailUrl
import com.mardous.booming.online.viewmodel.SpotifyAuthState
import com.mardous.booming.online.viewmodel.StreamingAuthViewModel
import com.mardous.booming.ui.IScrollHelper
import com.mardous.booming.ui.adapters.HorizontalListAdapter
import com.mardous.booming.ui.component.base.AbsMainActivityFragment
import com.mardous.booming.ui.screen.library.playlists.PlaylistsSectionsViewModel
import com.mardous.booming.ui.screen.settings.streaming.StreamingLoginDialogFragment
import com.mardous.booming.ui.screen.settings.streaming.StreamingLoginMode
import com.mardous.booming.ui.screen.settings.streaming.StreamingService
import com.mardous.booming.util.Preferences
import kotlinx.coroutines.launch
import org.koin.androidx.viewmodel.ext.android.activityViewModel
import org.koin.androidx.viewmodel.ext.android.viewModel

class DiscoverFragment : AbsMainActivityFragment(R.layout.fragment_discover), IScrollHelper {

    private var _binding: FragmentDiscoverBinding? = null
    private val binding get() = _binding!!

    private val discoverViewModel: DiscoverViewModel by activityViewModel()
    private val authViewModel: StreamingAuthViewModel by activityViewModel()

    /**
     * Own fragment-scoped sections instance (not shared with the Playlists
     * tab, whose per-visit reload behavior must not change): it reads and
     * revalidates the same playlist_cache/sections.json, so the Discover
     * library shelf restores instantly and works offline.
     */
    private val sectionsViewModel: PlaylistsSectionsViewModel by viewModel()

    private var spotifyPlaylists: List<SpotifyPlaylist> = emptyList()
    private var likedTotal: Int? = null
    private var spotifyConnected = false

    /** What the list was made of last. */
    private var shown: List<Any?>? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentDiscoverBinding.bind(view)

        binding.appBarLayout.title = getString(R.string.discover_label)
        binding.appBarLayout.setExpanded(true, true)
        binding.appBarLayout.toolbar.setNavigationOnClickListener {
            findNavController().navigate(R.id.nav_search)
        }
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        checkForMargins(binding.recyclerView)
        libraryViewModel.getMiniPlayerMargin().observe(viewLifecycleOwner) {
            binding.recyclerView.updatePadding(bottom = it.getWithSpace())
        }

        binding.retryButton.setOnClickListener { discoverViewModel.load(force = true) }
        collectPlayerAccent { accent ->
            binding.retryButton.applyPlayerAccent(accent)
            binding.progress.applyPlayerAccent(accent)
        }

        viewLifecycleOwner.launchAndRepeatWithViewLifecycle {
            launch {
                discoverViewModel.uiState.collect { state -> render(state) }
            }
                launch {
                    var previousState: SpotifyAuthState? = null
                    authViewModel.authState.collect { state ->
                        when (state) {
                            SpotifyAuthState.CONNECTED -> {
                                if (previousState != SpotifyAuthState.CONNECTED) {
                                    discoverViewModel.load(force = true)
                                }
                            }
                        SpotifyAuthState.NOT_CONNECTED -> discoverViewModel.onNotConnected()
                        else -> Unit
                    }
                        // Same stored-session-counts-as-connected rule as the
                        // Playlists tab: the cached library shelf must not
                        // wait for the live verifySession() roundtrip.
                        val hasStoredSession = SpotifyPrefs.isConnected(requireContext())
                        spotifyConnected = state == SpotifyAuthState.CONNECTED ||
                            (hasStoredSession && state != SpotifyAuthState.NOT_CONNECTED)
                        // Only pull the library sections when they are
                        // actually displayed here (Playlists tab local-only).
                        if (spotifyConnected && !Preferences.showSpotifyLibraryInPlaylists) {
                            sectionsViewModel.load()
                        }
                        render(discoverViewModel.uiState.value)
                        previousState = state
                    }
            }
            launch {
                discoverViewModel.facet.collect { render(discoverViewModel.uiState.value) }
            }
            launch {
                sectionsViewModel.likedTotal.collect { total ->
                    likedTotal = total
                    render(discoverViewModel.uiState.value)
                }
            }
            launch {
                sectionsViewModel.spotifyPlaylists.collect { list ->
                    spotifyPlaylists = list
                    render(discoverViewModel.uiState.value)
                }
            }
        }
    }

    private fun render(state: DiscoverUiState) {
        val libraryShelf = libraryShelfAdapter()
        // The Spotify library lives on Discover ("Show Spotify library in Playlists tab" off):
        // its shelf renders from the cache while the home feed loads, and feed errors never
        // blank the library out.
        val showList = state is DiscoverUiState.Success || libraryShelf != null
        binding.recyclerView.isVisible = showList
        val nothing = state == DiscoverUiState.Empty ||
            (state is DiscoverUiState.Success && state.feed.sections.isEmpty())
        binding.stateContainer.isVisible = !showList || nothing
        binding.progress.isVisible = !showList && state == DiscoverUiState.Loading
        binding.errorContainer.isVisible = nothing || (!showList && state is DiscoverUiState.Error)
        binding.errorText.setText(if (nothing) R.string.discover_empty_home else R.string.discover_error)
        binding.appBarLayout.title = (state as? DiscoverUiState.Success)?.feed?.greeting
            ?: getString(R.string.discover_label)

        // Several flows end here, most of them without news. A new adapter would lose the place.
        val content = listOf(state, likedTotal, spotifyPlaylists, spotifyConnected, discoverViewModel.facet.value)
        if (!showList || (content == shown && binding.recyclerView.adapter != null)) return
        shown = content
        val place = binding.recyclerView.layoutManager?.onSaveInstanceState()
        val adapters = buildList {
            if (state is DiscoverUiState.Success) addAll(headAdapters(state))
            libraryShelf?.let(::add)
            if (state is DiscoverUiState.Success) addAll(feedShelfAdapters(state))
        }
        binding.recyclerView.adapter = ConcatAdapter(adapters)
        binding.recyclerView.layoutManager?.onRestoreInstanceState(place)
    }

    /** What stands above the shelves. */
    private fun headAdapters(state: DiscoverUiState.Success): List<RecyclerView.Adapter<*>> = buildList {
        if (!state.personal) {
            add(SingleItemAdapter(ItemSpotifyConnectBinding::inflate) { row ->
                row.connectButton.setOnClickListener {
                    StreamingLoginDialogFragment.create(StreamingService.Spotify, StreamingLoginMode.WebView)
                        .show(childFragmentManager, "spotify_connect")
                }
            })
            return@buildList
        }
        if (state.feed.chips.isNotEmpty()) {
            add(chipsAdapter(state.feed.chips, discoverViewModel.facet.value, discoverViewModel::chooseFacet))
        }
        state.feed.sections.firstOrNull()?.let { section ->
            add(shortcutsAdapter(section.items.take(SHORTCUTS)) { open(it, section.items) })
        }
    }

    private fun open(item: SpotifyHomeItem, among: List<SpotifyHomeItem>) {
        when (item) {
            is SpotifyHomeItem.Playlist -> findNavController().navigate(
                R.id.nav_spotify_playlist,
                spotifyPlaylistArgs(item.id)
            )
            is SpotifyHomeItem.Album -> findNavController().navigate(
                R.id.nav_spotify_album,
                SpotifyAlbumFragment.args(
                    SpotifyAlbum(
                        id = item.id,
                        name = item.name,
                        artistName = item.artists.joinToString { it.name },
                        imageUrl = item.imageUrl
                    )
                )
            )
            is SpotifyHomeItem.Artist -> findNavController().navigate(
                R.id.nav_spotify_artist,
                SpotifyArtistFragment.args(SpotifyArtist(item.id, item.name, item.imageUrl))
            )
            is SpotifyHomeItem.Track -> {
                val tracks = among.filterIsInstance<SpotifyHomeItem.Track>()
                playSpotifyTracks(tracks.map { it.track }, tracks.indexOf(item))
            }
        }
    }

    /**
     * "Your Spotify library" shelf (Liked Songs + your playlists), shown
     * only while the Playlists tab is local-only so the library stays
     * reachable from Discover. Null when the switch is on, no session, or
     * nothing cached/loaded yet.
     */
    private fun libraryShelfAdapter(): HorizontalListAdapter? {
        if (Preferences.showSpotifyLibraryInPlaylists) return null
        if (!spotifyConnected) return null
        if (likedTotal == null && spotifyPlaylists.isEmpty()) return null

        val cards = mutableListOf<SpotifyHomeItem.Playlist>()
        likedTotal?.let { total ->
            cards += SpotifyHomeItem.Playlist(
                uri = "spotify:playlist:liked",
                id = "liked",
                name = getString(R.string.liked_songs_label),
                description = null,
                imageUrl = null,
                ownerName = getString(R.string.liked_songs_subtitle, total)
            )
        }
        cards += spotifyPlaylists.map { playlist ->
            SpotifyHomeItem.Playlist(
                uri = playlist.uri ?: "spotify:playlist:${playlist.id}",
                id = playlist.id,
                name = playlist.name,
                description = playlist.description,
                imageUrl = playlist.thumbnailUrl(),
                ownerName = playlist.owner?.displayName
            )
        }

        val inner = SpotifyCardAdapter { open(it, cards) }
        inner.dataSet = cards
        return HorizontalListAdapter(getString(R.string.spotify_library_shelf_title), inner)
            .also { it.setVisible(true) }
    }

    private fun feedShelfAdapters(state: DiscoverUiState.Success): List<RecyclerView.Adapter<*>> =
        // The first section of an account stands above as shortcuts.
        state.feed.sections.drop(if (state.personal) 1 else 0).map { section ->
            val inner = SpotifyCardAdapter { open(it, section.items) }
            inner.dataSet = section.items
            HorizontalListAdapter(section.title.orEmpty(), inner).also { it.setVisible(true) }
        }

    override fun onCreateMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.menu_discover, menu)
    }

    override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
        if (menuItem.itemId == R.id.action_refresh) {
            discoverViewModel.load(force = true)
            return true
        }
        return false
    }

    override fun scrollToTop() {
        binding.recyclerView.scrollToPosition(0)
        binding.appBarLayout.setExpanded(true, true)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private companion object {
        const val SHORTCUTS = 6
    }
}
