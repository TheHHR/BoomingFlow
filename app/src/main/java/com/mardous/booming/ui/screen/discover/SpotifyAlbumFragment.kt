package com.mardous.booming.ui.screen.discover

import com.mardous.booming.coil.coverPlaceholder
import coil3.Image
import coil3.load
import com.mardous.booming.coil.placeholderDrawableRes
import com.mardous.booming.coil.DEFAULT_ALBUM_IMAGE
import com.mardous.booming.extensions.navigation.COVER_TRANSITION
import com.mardous.booming.extensions.coverTransition
import com.mardous.booming.extensions.materialSharedAxis
import android.os.Bundle
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.mardous.booming.R
import com.mardous.booming.data.model.Song
import com.mardous.booming.databinding.FragmentPlaylistDetailBinding
import com.mardous.booming.extensions.collectPlayerAccent
import com.mardous.booming.extensions.launchAndRepeatWithViewLifecycle
import com.mardous.booming.extensions.resources.applyHeaderAccent
import com.mardous.booming.extensions.resources.applyHeaderAccentFromArt
import com.mardous.booming.extensions.resources.applyPlayerAccent
import coil3.toBitmap
import com.mardous.booming.extensions.setSupportActionBar
import com.mardous.booming.extensions.showToast
import com.mardous.booming.online.data.spotify.SpotifyAlbum
import com.mardous.booming.online.data.spotify.SpotifyTrack
import com.mardous.booming.online.download.DownloadRegistry
import com.mardous.booming.online.download.SongDownloader
import com.mardous.booming.online.spotify.resolveBatchForPlayback
import com.mardous.booming.online.spotify.resolveForPlayback
import com.mardous.booming.ui.component.base.AbsMainActivityFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

/**
 * Unified Spotify album page: the album's LOCAL library songs (matched
 * by name) above the Spotify track list. Either section hides when it
 * has nothing to show.
 */
class SpotifyAlbumFragment : AbsMainActivityFragment(R.layout.fragment_playlist_detail) {

    private var _binding: FragmentPlaylistDetailBinding? = null
    private val binding get() = _binding!!

    private val viewModel: SpotifyAlbumViewModel by viewModel()
    private val songDownloader: SongDownloader by inject()

    private val album: SpotifyAlbum?
        get() = arguments?.let {
            val id = it.getString(ARG_ALBUM_ID).orEmpty()
            if (id.isBlank()) null else SpotifyAlbum(
                id = id,
                name = it.getString(ARG_NAME).orEmpty(),
                artistName = it.getString(ARG_ARTIST_NAME).orEmpty(),
                year = it.getString(ARG_YEAR)?.toIntOrNull(),
                imageUrl = it.getString(ARG_IMAGE_URL)
            )
        }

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

        val album = album
        val name = album?.name.orEmpty()
        setSupportActionBar(binding.toolbar, name)
        binding.collapsingAppBarLayout.title = name
        binding.header.image.transitionName = COVER_TRANSITION
        binding.header.image.load(album?.imageUrl ?: DEFAULT_ALBUM_IMAGE) {
            placeholderDrawableRes(requireContext(), DEFAULT_ALBUM_IMAGE)
            coverPlaceholder(sentCover)
            listener(onSuccess = { _, result ->
                _binding?.header?.applyHeaderAccentFromArt(result.image.toBitmap()) { coverAccent = it }
            })
        }
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        binding.header.title.text = name
        binding.header.subtitle.text = album?.let {
            buildString {
                append(it.artistName)
                it.year?.let { year -> append(" • $year") }
                append(" • Spotify")
            }
        } ?: getString(R.string.spotify_album_subtitle)

        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        checkForMargins(binding.recyclerView)
        libraryViewModel.getMiniPlayerMargin().observe(viewLifecycleOwner) {
            binding.recyclerView.updatePadding(bottom = it.getWithSpace())
        }

        trackAdapter = SpotifyTrackAdapter(
            requireActivity(),
            onTrackClick = { index -> playTrackAt(index) },
            onPlayNext = { index -> playNextAt(index) },
            onAddToQueue = { index -> enqueueAt(index) },
            onDownload = { index -> downloadAt(index) },
            onMultipleItemsAction = { menuItem, songs ->
                handleOnlineSongsMenu(menuItem, songs)
            }
        )
        binding.recyclerView.adapter = trackAdapter

        binding.header.playAction.setOnClickListener { playAll(shuffle = false) }
        binding.header.shuffleAction.setOnClickListener { playAll(shuffle = true) }
        collectPlayerAccent { accent ->
            // That of the cover goes before it, as soon as it is known.
            if (coverAccent == null) binding.header.applyHeaderAccent(accent, isOfCover = false)
            binding.progressIndicator.applyPlayerAccent(accent)
            // Badge tints are applied at bind time - rebind so they follow.
            trackAdapter.notifyDataSetChanged()
        }

        album?.let { viewModel.load(it.id) }

        viewLifecycleOwner.launchAndRepeatWithViewLifecycle {
            launch {
                viewModel.tracks.collect { tracks ->
                    trackAdapter.dataSet = tracks
                    trackAdapter.downloadedTrackIds = songDownloader.downloadedSpotifyTrackIds()
                }
            }
            launch {
                viewModel.loading.collect { loading ->
                    binding.progressIndicator.isVisible = loading
                    binding.recyclerView.isVisible = !loading && trackAdapter.itemCount > 0
                    binding.empty.isVisible = !loading && trackAdapter.itemCount == 0
                }
            }
            launch {
                songDownloader.events.collect {
                    trackAdapter.downloadedTrackIds = songDownloader.downloadedSpotifyTrackIds()
                }
            }
            launch {
                DownloadRegistry.downloadedSpotifyIds.collect { ids ->
                    trackAdapter.downloadedTrackIds = ids
                }
            }
        }
    }

    private fun handleOnlineSongsMenu(menuItem: android.view.MenuItem, songs: List<Song>) {
        val tracks = songs.mapNotNull { song ->
            viewModel.tracks.value.firstOrNull { it.id == song.data.removePrefix("yt:") }
        }
        when (menuItem.itemId) {
            R.id.action_play_next,
            R.id.action_add_to_playing_queue -> {
                viewLifecycleOwner.lifecycleScope.launch {
                    val items = withContext(Dispatchers.IO) { tracks.mapNotNull { it.resolveForPlayback() } }
                    if (items.isNotEmpty()) {
                        if (menuItem.itemId == R.id.action_play_next) {
                            playerViewModel.playOnlineQueueNext(items)
                            showToast(R.string.queue_added_next)
                        } else {
                            playerViewModel.addOnlineQueue(items)
                            showToast(R.string.queue_added)
                        }
                    }
                }
            }

            R.id.action_add_to_playlist -> {
                com.mardous.booming.ui.dialogs.playlists.AddToPlaylistDialog.create(songs)
                    .show(childFragmentManager, "ADD_TO_PLAYLIST")
            }

            else -> showToast(R.string.remote_action_unavailable)
        }
    }

    private val albumName: String? get() = arguments?.getString(ARG_NAME)

    private fun playTrackAt(index: Int) {
        val tracks = viewModel.tracks.value
        val track = tracks.getOrNull(index) ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val item = withContext(Dispatchers.IO) { track.resolveForPlayback() }
            if (item == null) {
                showToast(getString(R.string.no_youtube_match_found, track.name))
                return@launch
            }
            playerViewModel.playSpotifyList(item, tracks.take(index), tracks.drop(index + 1), albumName)
        }
    }

    private fun playNextAt(index: Int) {
        val track = viewModel.tracks.value.getOrNull(index) ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val item = withContext(Dispatchers.IO) { track.resolveForPlayback() }
            if (item == null) {
                showToast(getString(R.string.no_youtube_match_found, track.name))
            } else {
                playerViewModel.playOnlineQueueNext(listOf(item))
                showToast(R.string.queue_added_next)
            }
        }
    }

    private fun enqueueAt(index: Int) {
        val track = viewModel.tracks.value.getOrNull(index) ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val item = withContext(Dispatchers.IO) { track.resolveForPlayback() }
            if (item == null) {
                showToast(getString(R.string.no_youtube_match_found, track.name))
            } else {
                playerViewModel.addOnlineQueue(listOf(item))
                showToast(R.string.queue_added)
            }
        }
    }

    private fun downloadAt(index: Int) {
        val track = viewModel.tracks.value.getOrNull(index) ?: return
        songDownloader.enqueue(listOf(track))
        showToast(getString(R.string.download_queued_toast, 1))
    }

    private fun playAll(shuffle: Boolean) {
        val tracks = viewModel.tracks.value
        if (tracks.isEmpty()) return
        val ordered = if (shuffle) tracks.shuffled() else tracks
        viewLifecycleOwner.lifecycleScope.launch {
            val first = withContext(Dispatchers.IO) { ordered.first().resolveForPlayback() }
            if (first == null) {
                showToast(getString(R.string.no_youtube_match_found, ordered.first().name))
                return@launch
            }
            playerViewModel.playSpotifyList(first, emptyList(), ordered.drop(1), albumName)
        }
    }

    override fun onCreateMenu(menu: Menu, inflater: MenuInflater) = Unit

    override fun onMenuItemSelected(menuItem: MenuItem): Boolean = false

    override fun onDestroyView() {
        super.onDestroyView()
        coverAccent = null
        _binding = null
    }

    companion object {
        const val ARG_ALBUM_ID = "albumId"
        const val ARG_NAME = "albumName"
        const val ARG_ARTIST_NAME = "albumArtistName"
        const val ARG_YEAR = "albumYear"
        const val ARG_IMAGE_URL = "albumImageUrl"

        fun args(album: SpotifyAlbum) = Bundle().apply {
            putString(ARG_ALBUM_ID, album.id)
            putString(ARG_NAME, album.name)
            putString(ARG_ARTIST_NAME, album.artistName)
            putString(ARG_YEAR, album.year?.toString())
            putString(ARG_IMAGE_URL, album.imageUrl)
        }
    }
}
