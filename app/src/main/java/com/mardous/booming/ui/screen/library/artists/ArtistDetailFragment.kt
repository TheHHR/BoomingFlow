/*
 * Copyright (c) 2024 Christians Martínez Alvarado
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

package com.mardous.booming.ui.screen.library.artists

import android.os.Bundle
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.Image
import coil3.load
import coil3.request.ImageRequest
import coil3.toBitmap
import com.mardous.booming.R
import com.mardous.booming.coil.DEFAULT_ARTIST_IMAGE
import com.mardous.booming.coil.coverPlaceholder
import com.mardous.booming.coil.placeholderDrawableRes
import com.mardous.booming.core.model.shuffle.OpenShuffleMode
import com.mardous.booming.core.model.theme.AccentSchemes
import com.mardous.booming.core.sort.SongSortMode
import com.mardous.booming.data.mapper.searchFilter
import com.mardous.booming.data.model.Artist
import com.mardous.booming.databinding.FragmentSpotifyArtistBinding
import com.mardous.booming.databinding.ItemDetailHeaderBinding
import com.mardous.booming.databinding.ItemSpotifyMoreBinding
import com.mardous.booming.extensions.collectPlayerAccent
import com.mardous.booming.extensions.coverTransition
import com.mardous.booming.extensions.isNightMode
import com.mardous.booming.extensions.launchAndRepeatWithViewLifecycle
import com.mardous.booming.extensions.materialSharedAxis
import com.mardous.booming.extensions.media.artistInfo
import com.mardous.booming.extensions.media.displayArtistName
import com.mardous.booming.extensions.navigation.COVER_TRANSITION
import com.mardous.booming.extensions.navigation.asCoverExtras
import com.mardous.booming.extensions.navigation.playInfoArgs
import com.mardous.booming.extensions.navigation.searchArgs
import com.mardous.booming.extensions.navigation.spotifyAlbumArgs
import com.mardous.booming.extensions.navigation.spotifyArtistArgs
import com.mardous.booming.extensions.resources.applyHeaderAccent
import com.mardous.booming.extensions.resources.applyHeaderAccentFromArt
import com.mardous.booming.extensions.resources.applyPlayerAccent
import com.mardous.booming.extensions.resources.showAsCircle
import com.mardous.booming.extensions.setSupportActionBar
import com.mardous.booming.online.data.spotify.SpotifyAlbum
import com.mardous.booming.online.data.spotify.SpotifyArtist
import com.mardous.booming.online.data.spotify.SpotifyHomeItem
import com.mardous.booming.online.data.spotify.SpotifySimpleArtist
import com.mardous.booming.online.data.spotify.SpotifyTrack
import com.mardous.booming.online.download.DownloadRegistry
import com.mardous.booming.online.spotify.PageAlbum
import com.mardous.booming.ui.adapters.SectionHeaderAdapter
import com.mardous.booming.ui.adapters.WikiAdapter
import com.mardous.booming.ui.component.FoldItemAnimator
import com.mardous.booming.ui.component.base.AbsMainActivityFragment
import com.mardous.booming.ui.component.menu.onArtistMenu
import com.mardous.booming.ui.component.menu.onSongMenu
import com.mardous.booming.ui.screen.discover.Shelf
import com.mardous.booming.ui.screen.discover.SingleItemAdapter
import com.mardous.booming.ui.screen.discover.SpotifyTrackAdapter
import com.mardous.booming.ui.screen.discover.playSpotifyTracks
import com.mardous.booming.ui.screen.discover.repaint
import com.mardous.booming.ui.screen.discover.trackAdapter
import com.mardous.booming.util.Preferences
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.core.parameter.parametersOf
import java.text.NumberFormat

/**
 * An artist, wherever they are opened from: the popular songs, those on the phone, everything released,
 * who is alike, and who they are. What is on the phone is there at once, and without a network it is all.
 */
class ArtistDetailFragment : AbsMainActivityFragment(R.layout.fragment_spotify_artist) {

    private var _binding: FragmentSpotifyArtistBinding? = null
    private val binding get() = _binding!!

    private val viewModel: ArtistDetailViewModel by viewModel {
        val args = requireArguments()
        parametersOf(
            args.getLong(ARG_LOCAL_ID, -1),
            args.getString(ARG_LOCAL_NAME) ?: args.getString(ARG_NAME),
            args.getString(ARG_SPOTIFY_ID)
        )
    }

    private val page: ArtistPage? get() = viewModel.page.value
    private val name: String get() = (page?.name ?: arguments?.getString(ARG_NAME)).orEmpty().displayArtistName()

    private val showAllOf = HashSet<Int>()
    private var accent = 0
    private var coverAccent: Int? = null
    private var sentCover: Image? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sentCover = coverTransition()
    }

    /** Songs of which only a few are shown at first. */
    private inner class Songs(private val titleRes: Int, allRes: Int, onSortClick: ((View) -> Unit)? = null) {
        private var tracks: List<SpotifyTrack> = emptyList()

        val title = SectionHeaderAdapter(getString(titleRes), onSortClick).apply { setVisible(false) }
        val rows: SpotifyTrackAdapter = trackAdapter({ tracks }) { play(tracks, it) }
        val more = SingleItemAdapter(ItemSpotifyMoreBinding::inflate) { row ->
            row.button.setText(if (titleRes in showAllOf) R.string.spotify_popular_show_less else allRes)
            if (accent != 0) {
                row.button.setTextColor(AccentSchemes.viewScheme(accent, requireContext().isNightMode).primary)
            }
            row.button.setOnClickListener {
                if (!showAllOf.add(titleRes)) showAllOf.remove(titleRes)
                showRows()
            }
        }.apply { isVisible = false }
        val adapters = listOf(title, rows, more)

        fun show(tracks: List<SpotifyTrack>) {
            this.tracks = tracks
            title.setVisible(tracks.isNotEmpty())
            more.isVisible = tracks.size > FEW
            showRows()
        }

        private fun showRows() {
            rows.dataSet = if (titleRes in showAllOf) tracks else tracks.take(FEW)
            more.notifyItemRangeChanged(0, more.itemCount, Unit)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        materialSharedAxis(view)
        _binding = FragmentSpotifyArtistBinding.bind(view)
        // The name stands in the page: the bar takes it over once that is out of sight.
        setSupportActionBar(binding.toolbar, "")
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }

        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerView.itemAnimator = FoldItemAnimator()
        binding.recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val first = (recyclerView.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition()
                binding.toolbar.title = if (first > 0) name else ""
            }
        })
        checkForMargins(binding.recyclerView)
        libraryViewModel.getMiniPlayerMargin().observe(viewLifecycleOwner) {
            binding.recyclerView.updatePadding(bottom = it.getWithSpace())
        }
        binding.retryButton.setOnClickListener { viewModel.loadSpotify() }

        val header = SingleItemAdapter(ItemDetailHeaderBinding::inflate, ::bindHeader)
        val popular = Songs(R.string.spotify_popular_title, R.string.spotify_popular_show_all)
        val local = Songs(R.string.local_songs_title, R.string.show_all_songs, ::showSongSorting)
        val albums = Shelf(getString(R.string.albums_label), ::open)
        val singles = Shelf(getString(R.string.spotify_singles_title), ::open)
        val compilations = Shelf(getString(R.string.spotify_compilations_title), ::open)
        val related = Shelf(getString(R.string.spotify_related_title), ::open)
        val appearsOn = Shelf(getString(R.string.spotify_appears_on_title), ::open)
        val about = WikiAdapter()
        val content = ConcatAdapter(
            ConcatAdapter.Config.Builder()
                .setStableIdMode(ConcatAdapter.Config.StableIdMode.ISOLATED_STABLE_IDS)
                .build(),
            listOf(header) + popular.adapters + local.adapters +
                listOf(albums, singles, compilations, related, appearsOn).map { it.adapter } + about
        )
        binding.recyclerView.adapter = content

        // Buttons and badges are tinted at bind time.
        collectPlayerAccent { color ->
            binding.retryButton.applyPlayerAccent(color)
            binding.progress.applyPlayerAccent(color)
            if (color == accent) return@collectPlayerAccent
            accent = color
            content.repaint(content.itemCount)
        }
        viewLifecycleOwner.launchAndRepeatWithViewLifecycle {
            launch {
                viewModel.page.collectLatest { page ->
                    if (page == null) return@collectLatest
                    val isGone = page.isEmpty && !page.isLoading
                    if (isGone && arguments?.getString(ARG_SPOTIFY_ID) == null) {
                        // Of the phone, and its last song was deleted.
                        findNavController().navigateUp()
                        return@collectLatest
                    }
                    binding.errorContainer.isVisible = isGone
                    binding.progress.isVisible = page.isEmpty && page.isLoading
                    // Who it is about is known before the page is here.
                    binding.recyclerView.isVisible = !isGone
                    requireActivity().invalidateMenu()

                    header.notifyItemChanged(0, Unit)
                    popular.rows.localSongs = page.songsById
                    popular.show(page.popular)
                    local.rows.localSongs = page.songsById
                    local.show(page.localTracks)
                    albums.show(page.releases.albums) { it.spotify?.year ?: it.local?.year?.takeIf { year -> year > 0 } }
                    singles.show(page.releases.singles) { it.spotify?.year }
                    compilations.show(page.releases.compilations) { it.spotify?.year }
                    appearsOn.show(page.releases.appearsOn) { it.spotify?.artistName ?: it.local?.albumArtistName }
                    related.show(page.spotify?.related.orEmpty().map {
                        SpotifyHomeItem.Artist("spotify:artist:${it.id}", it.id, it.name, it.imageUrl)
                    })
                    about.update(
                        getString(R.string.about_x_title, name),
                        listOfNotNull(mergeNote(), page.spotify?.biography ?: page.biography)
                            .joinToString("\n\n").ifEmpty { null }
                    )
                }
            }
            launch {
                DownloadRegistry.downloadedSpotifyIds.collect { popular.rows.downloadedTrackIds = it }
            }
        }
    }

    /** Says which other spellings were merged into this artist, or it may look like the wrong page. */
    private fun mergeNote(): String? = Preferences.artistAliases
        .filter { (alias, artist) -> artist.equals(page?.name, ignoreCase = true) && !alias.equals(artist, ignoreCase = true) }
        .keys.takeIf { it.isNotEmpty() }
        ?.let { getString(R.string.merged_aliases_body, it.joinToString(", ")) }

    private fun Shelf.show(albums: List<PageAlbum>, text: (PageAlbum) -> Any?) = show(
        items = albums.map { album ->
            SpotifyHomeItem.Album(
                // The one of the phone stays the same card when Spotify turns out to have it as well.
                uri = album.local?.let { "local:album:${it.id}" } ?: "spotify:album:${album.spotify?.id}",
                id = album.spotify?.id.orEmpty(),
                name = album.name,
                artists = listOfNotNull(text(album)).map { SpotifySimpleArtist(name = it.toString()) },
                imageUrl = album.spotify?.imageUrl
            )
        },
        local = albums.mapNotNull { album -> album.local?.let { "local:album:${it.id}" to it } }.toMap()
    )

    private fun bindHeader(header: ItemDetailHeaderBinding) {
        val page = page
        val args = requireArguments()
        // That of the card it was opened from, if it came from the phone; else the one they all have.
        header.image.transitionName = when {
            !args.containsKey(ARG_LOCAL_ID) -> COVER_TRANSITION
            else -> args.getString(ARG_LOCAL_NAME)?.takeIf { it.isNotEmpty() } ?: args.getLong(ARG_LOCAL_ID).toString()
        }
        header.image.showAsCircle()
        val image: Any? = args.getString(ARG_IMAGE_URL) ?: page?.local ?: page?.spotify?.imageUrl
        // Of the phone it is one picture, whatever songs there are.
        val key = if (image is Artist) image.name else image
        if (image == null || header.image.tag != key) {
            header.image.tag = key
            header.image.load(image) { headerImage(header, hasImage = image != null) }
        }
        header.title.text = name

        val listeners = page?.spotify?.monthlyListeners ?: 0
        val onSpotify = if (listeners > 0) listOfNotNull(
            getString(R.string.spotify_verified_artist).takeIf { page?.spotify?.verified == true },
            resources.getQuantityString(
                R.plurals.spotify_monthly_listeners,
                listeners.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                NumberFormat.getIntegerInstance().format(listeners)
            )
        ).joinToString(" \u2022 ") else null
        header.subtitle.text = listOfNotNull(page?.local?.artistInfo(requireContext()), onSpotify).joinToString("\n")
        header.subtitle.isInvisible = header.subtitle.text.isEmpty()

        // What is on the phone plays without a network, and is what was chosen to be there.
        val songs = page?.songs.orEmpty()
        val tracks = page?.popular.orEmpty()
        header.actions.isInvisible = songs.isEmpty() && tracks.isEmpty()
        header.playAction.setOnClickListener {
            if (songs.isNotEmpty()) playerViewModel.openQueue(songs, shuffleMode = OpenShuffleMode.Off, queueName = name)
            else playSpotifyTracks(tracks, 0, name)
        }
        header.shuffleAction.setOnClickListener {
            if (songs.isNotEmpty()) playerViewModel.openAndShuffleQueue(songs, name)
            else playSpotifyTracks(tracks.shuffled(), 0, name)
        }
        header.applyHeaderAccent(coverAccent ?: accent, isOfCover = coverAccent != null)
    }

    private fun ImageRequest.Builder.headerImage(header: ItemDetailHeaderBinding, hasImage: Boolean) {
        placeholderDrawableRes(header.root.context, DEFAULT_ARTIST_IMAGE)
        coverPlaceholder(sentCover)
        if (hasImage) listener(onSuccess = { _, result ->
            header.applyHeaderAccentFromArt(result.image.toBitmap()) { coverAccent = it }
        })
    }

    private fun play(tracks: List<SpotifyTrack>, index: Int) {
        val page = page ?: return
        if (tracks === page.localTracks) {
            playerViewModel.openSongs(index, page.songs, Preferences.songClickAction, name)
        } else {
            playSpotifyTracks(tracks, index, name)
        }
    }

    private fun showSongSorting(anchor: View) {
        PopupMenu(anchor.context, anchor).apply {
            SongSortMode.ArtistSongs.createMenu(menu, hasSubMenu = false)
            setOnMenuItemClickListener { item ->
                SongSortMode.ArtistSongs.sortItemSelected(item).also { if (it) viewModel.reloadLocal() }
            }
        }.show()
    }

    private fun open(item: SpotifyHomeItem, cover: View) {
        when (item) {
            is SpotifyHomeItem.Album -> {
                val releases = page?.releases ?: return
                val album = (releases.albums + releases.singles + releases.compilations + releases.appearsOn)
                    .firstOrNull { item.uri == "local:album:${it.local?.id}" || (it.local == null && it.spotify?.id == item.id) }
                    ?: return
                findNavController().navigate(
                    R.id.nav_spotify_album,
                    spotifyAlbumArgs(
                        album.spotify ?: SpotifyAlbum(name = album.name, artistName = name),
                        localId = album.local?.id
                    ),
                    null,
                    cover.asCoverExtras()
                )
            }
            is SpotifyHomeItem.Artist -> findNavController().navigate(
                R.id.nav_spotify_artist,
                spotifyArtistArgs(SpotifyArtist(item.id, item.name, item.imageUrl)),
                null,
                cover.asCoverExtras()
            )
            else -> Unit
        }
    }

    override fun onCreateMenu(menu: Menu, inflater: MenuInflater) {
        // All of it is about what is on the phone.
        if (page?.local != null) inflater.inflate(R.menu.menu_artist_detail, menu)
    }

    override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
        val artist = page?.local ?: return false
        return when (menuItem.itemId) {
            android.R.id.home -> {
                findNavController().navigateUp()
                true
            }

            R.id.action_search -> {
                findNavController().navigate(R.id.nav_search, searchArgs(artist.searchFilter(requireContext())))
                true
            }

            R.id.action_play_info -> {
                findNavController().navigate(R.id.nav_play_info, playInfoArgs(artist))
                true
            }

            else -> artist.onArtistMenu(this, menuItem)
        }
    }

    override fun onMediaContentChanged() {
        super.onMediaContentChanged()
        viewModel.reloadLocal()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        coverAccent = null
        _binding = null
    }

    companion object {
        /** The songs shown at first. */
        private const val FEW = 5

        /** From a list of the phone: these names are those of the navigation graph. */
        private const val ARG_LOCAL_ID = "artist_id"
        private const val ARG_LOCAL_NAME = "artist_name"

        const val ARG_SPOTIFY_ID = "artistId"
        const val ARG_NAME = "artistName"
        const val ARG_IMAGE_URL = "artistImageUrl"
    }
}
