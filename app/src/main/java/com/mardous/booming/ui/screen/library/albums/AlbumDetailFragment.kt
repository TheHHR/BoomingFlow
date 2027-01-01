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

package com.mardous.booming.ui.screen.library.albums

import com.mardous.booming.ui.screen.discover.playAllTracks
import android.os.Bundle
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import coil3.Image
import coil3.load
import coil3.toBitmap
import com.mardous.booming.R
import com.mardous.booming.coil.DEFAULT_ALBUM_IMAGE
import com.mardous.booming.coil.coverPlaceholder
import com.mardous.booming.coil.placeholderDrawableRes
import com.mardous.booming.data.mapper.searchFilter
import com.mardous.booming.databinding.FragmentPlaylistDetailBinding
import com.mardous.booming.extensions.collectPlayerAccent
import com.mardous.booming.extensions.coverTransition
import com.mardous.booming.extensions.launchAndRepeatWithViewLifecycle
import com.mardous.booming.extensions.materialSharedAxis
import com.mardous.booming.extensions.media.asReadableDuration
import com.mardous.booming.extensions.media.displayArtistName
import com.mardous.booming.extensions.navigation.COVER_TRANSITION
import com.mardous.booming.extensions.navigation.artistDetailArgs
import com.mardous.booming.extensions.navigation.playInfoArgs
import com.mardous.booming.extensions.navigation.searchArgs
import com.mardous.booming.extensions.resources.applyHeaderAccent
import com.mardous.booming.extensions.resources.applyHeaderAccentFromArt
import com.mardous.booming.extensions.resources.applyPlayerAccent
import com.mardous.booming.extensions.setSupportActionBar
import com.mardous.booming.extensions.utilities.buildInfoString
import com.mardous.booming.online.data.spotify.SpotifyAlbum
import com.mardous.booming.online.data.spotify.SpotifyTrack
import com.mardous.booming.online.download.DownloadRegistry
import com.mardous.booming.ui.component.FoldItemAnimator
import com.mardous.booming.ui.component.base.AbsMainActivityFragment
import com.mardous.booming.ui.component.menu.onAlbumMenu
import com.mardous.booming.ui.screen.discover.SpotifyTrackAdapter
import com.mardous.booming.ui.screen.discover.playSpotifyTracks
import com.mardous.booming.ui.screen.discover.repaint
import com.mardous.booming.ui.screen.discover.trackAdapter
import com.mardous.booming.util.Preferences
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.core.parameter.parametersOf

/**
 * An album, wherever it is opened from: all of its songs as Spotify lists them, with a badge on those that
 * are on the phone. These are there at once, and without a network they are all.
 */
class AlbumDetailFragment : AbsMainActivityFragment(R.layout.fragment_playlist_detail) {

    private var _binding: FragmentPlaylistDetailBinding? = null
    private val binding get() = _binding!!

    private val viewModel: AlbumDetailViewModel by viewModel { parametersOf(localId, album) }

    private val localId: Long get() = requireArguments().getLong(ARG_LOCAL_ID, -1)

    private val album: SpotifyAlbum?
        get() = requireArguments().takeIf { it.containsKey(ARG_SPOTIFY_ID) }?.let {
            SpotifyAlbum(
                id = it.getString(ARG_SPOTIFY_ID).orEmpty(),
                name = it.getString(ARG_NAME).orEmpty(),
                artistName = it.getString(ARG_ARTIST_NAME).orEmpty(),
                year = it.getString(ARG_YEAR)?.toIntOrNull(),
                imageUrl = it.getString(ARG_IMAGE_URL)
            )
        }

    private val page: AlbumPage? get() = viewModel.page.value
    private val tracks: List<SpotifyTrack> get() = page?.tracks.orEmpty()

    private lateinit var trackAdapter: SpotifyTrackAdapter

    private var sentCover: Image? = null
    private var coverAccent: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sentCover = coverTransition()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        materialSharedAxis(view)
        _binding = FragmentPlaylistDetailBinding.bind(view)
        setSupportActionBar(binding.toolbar, "")
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        binding.header.image.transitionName = if (album != null) COVER_TRANSITION else localId.toString()
        album?.let { showHeader(it.name, it.artistName, it.year) }

        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerView.itemAnimator = FoldItemAnimator()
        checkForMargins(binding.recyclerView)
        libraryViewModel.getMiniPlayerMargin().observe(viewLifecycleOwner) {
            binding.recyclerView.updatePadding(bottom = it.getWithSpace())
        }

        trackAdapter = trackAdapter({ tracks }) { playSpotifyTracks(tracks, it, page?.name) }
        binding.recyclerView.adapter = trackAdapter

        binding.header.subtitle.setOnClickListener { goToArtist() }
        binding.header.playAction.setOnClickListener { playAllTracks(tracks, page?.name) }
        binding.header.shuffleAction.setOnClickListener { playAllTracks(tracks.shuffled(), page?.name) }
        collectPlayerAccent { accent ->
            // That of the cover goes before it, as soon as it is known.
            if (coverAccent == null) binding.header.applyHeaderAccent(accent, isOfCover = false)
            binding.progressIndicator.applyPlayerAccent(accent)
            // Badge tints are applied at bind time - rebind so they follow.
            trackAdapter.repaint(trackAdapter.itemCount)
        }

        viewLifecycleOwner.launchAndRepeatWithViewLifecycle {
            launch {
                viewModel.page.collectLatest { page ->
                    if (page == null) return@collectLatest
                    if (page.tracks.isEmpty() && !page.isLoading && album?.id.isNullOrEmpty()) {
                        // Of the phone, and its last song was deleted.
                        findNavController().navigateUp()
                        return@collectLatest
                    }
                    requireActivity().invalidateMenu()
                    showHeader(page.name, page.artistName, page.year)
                    showCover(page)
                    trackAdapter.localSongs = page.songsById
                    // Songs that come in before the first one are to be seen, unless the list was scrolled.
                    val isAtTop = !binding.recyclerView.canScrollVertically(-1)
                    trackAdapter.dataSet = page.tracks
                    if (isAtTop) binding.recyclerView.scrollToPosition(0)
                    binding.header.actions.isInvisible = page.tracks.isEmpty()
                    binding.progressIndicator.isVisible = page.tracks.isEmpty() && page.isLoading
                    binding.recyclerView.isVisible = page.tracks.isNotEmpty()
                    binding.empty.isVisible = page.tracks.isEmpty() && !page.isLoading
                }
            }
            launch {
                DownloadRegistry.downloadedSpotifyIds.collect { trackAdapter.downloadedTrackIds = it }
            }
        }
    }

    private fun showHeader(name: String, artistName: String, year: Int?) {
        binding.toolbar.title = name
        binding.collapsingAppBarLayout.title = name
        binding.header.title.text = name
        val duration = tracks.takeIf { Preferences.showAlbumDuration && it.isNotEmpty() }
            ?.sumOf { it.durationMs.toLong() }?.asReadableDuration(readableFormat = true)
        binding.header.subtitle.text = buildInfoString(artistName.displayArtistName(), year?.toString(), duration)
    }

    private fun showCover(page: AlbumPage) {
        val image: Any? = page.local ?: album?.imageUrl
        // Read again when a song was changed, and not when only more of them are known.
        if (binding.header.image.tag == image && image != null) return
        binding.header.image.tag = image
        binding.header.image.load(image ?: DEFAULT_ALBUM_IMAGE) {
            placeholderDrawableRes(requireContext(), DEFAULT_ALBUM_IMAGE)
            coverPlaceholder(sentCover)
            listener(onSuccess = { _, result ->
                _binding?.header?.applyHeaderAccentFromArt(result.image.toBitmap()) { coverAccent = it }
            })
        }
    }

    private fun goToArtist() {
        val name = page?.artistName?.takeIf { it.isNotEmpty() } ?: return
        findNavController().navigate(
            R.id.nav_artist_detail, artistDetailArgs(-1, page?.local?.albumArtistName?.takeIf { it.isNotEmpty() } ?: name)
        )
    }

    override fun onCreateMenu(menu: Menu, inflater: MenuInflater) {
        // All of it is about what is on the phone.
        if (page?.local == null) return
        inflater.inflate(R.menu.menu_album_detail, menu)
        menu.findItem(R.id.action_show_album_duration)?.isChecked = Preferences.showAlbumDuration
    }

    override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
        val album = page?.local ?: return false
        return when (menuItem.itemId) {
            android.R.id.home -> {
                findNavController().navigateUp()
                true
            }

            R.id.action_search -> {
                findNavController().navigate(R.id.nav_search, searchArgs(album.searchFilter(requireContext())))
                true
            }

            R.id.action_play_info -> {
                findNavController().navigate(R.id.nav_play_info, playInfoArgs(album))
                true
            }

            R.id.action_go_to_artist -> {
                goToArtist()
                true
            }

            R.id.action_show_album_duration -> {
                Preferences.showAlbumDuration = !menuItem.isChecked
                menuItem.isChecked = Preferences.showAlbumDuration
                page?.let { showHeader(it.name, it.artistName, it.year) }
                true
            }

            else -> album.onAlbumMenu(this, menuItem)
        }
    }

    override fun onMediaContentChanged() {
        super.onMediaContentChanged()
        viewModel.load()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        coverAccent = null
        _binding = null
    }

    companion object {
        /** From a list of the phone: this name is that of the navigation graph. */
        const val ARG_LOCAL_ID = "album_id"

        const val ARG_SPOTIFY_ID = "albumId"
        const val ARG_NAME = "albumName"
        const val ARG_ARTIST_NAME = "albumArtistName"
        const val ARG_YEAR = "albumYear"
        const val ARG_IMAGE_URL = "albumImageUrl"
    }
}
