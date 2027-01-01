package com.mardous.booming.ui.screen.discover

import com.mardous.booming.coil.coverPlaceholder
import coil3.Image
import com.mardous.booming.extensions.navigation.COVER_TRANSITION
import com.mardous.booming.extensions.navigation.asCoverExtras
import com.mardous.booming.extensions.coverTransition
import com.mardous.booming.extensions.materialSharedAxis
import android.os.Bundle
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import com.mardous.booming.R
import com.mardous.booming.coil.DEFAULT_ARTIST_IMAGE
import com.mardous.booming.coil.placeholderDrawableRes
import com.mardous.booming.core.model.theme.AccentSchemes
import com.mardous.booming.data.model.Song
import com.mardous.booming.databinding.FragmentSpotifyArtistBinding
import com.mardous.booming.databinding.ItemDetailHeaderBinding
import com.mardous.booming.databinding.ItemSpotifyMoreBinding
import com.mardous.booming.extensions.collectPlayerAccent
import com.mardous.booming.extensions.isNightMode
import com.mardous.booming.extensions.launchAndRepeatWithViewLifecycle
import com.mardous.booming.extensions.resources.applyHeaderAccent
import com.mardous.booming.extensions.resources.applyHeaderAccentFromArt
import com.mardous.booming.extensions.resources.applyPlayerAccent
import com.mardous.booming.extensions.resources.showAsCircle
import coil3.toBitmap
import com.mardous.booming.extensions.setSupportActionBar
import com.mardous.booming.extensions.showToast
import com.mardous.booming.online.data.spotify.SpotifyAlbum
import com.mardous.booming.online.data.spotify.SpotifyArtist
import com.mardous.booming.online.data.spotify.SpotifyArtistPage
import com.mardous.booming.online.data.spotify.SpotifyHomeItem
import com.mardous.booming.online.data.spotify.SpotifySimpleArtist
import com.mardous.booming.online.data.spotify.SpotifyTrack
import com.mardous.booming.online.download.DownloadRegistry
import com.mardous.booming.online.download.SongDownloader
import com.mardous.booming.online.spotify.resolveForPlayback
import com.mardous.booming.ui.adapters.SectionHeaderAdapter
import com.mardous.booming.ui.adapters.WikiAdapter
import com.mardous.booming.ui.component.base.AbsMainActivityFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import java.text.NumberFormat

/** An artist on Spotify: the popular songs, everything released, who is alike, and who they are. */
class SpotifyArtistFragment : AbsMainActivityFragment(R.layout.fragment_spotify_artist) {

    private var _binding: FragmentSpotifyArtistBinding? = null
    private val binding get() = _binding!!

    private val viewModel: SpotifyArtistViewModel by viewModel()
    private val songDownloader: SongDownloader by inject()

    private val artistId: String get() = arguments?.getString(ARG_ARTIST_ID).orEmpty()

    private var trackAdapter: SpotifyTrackAdapter? = null
    private var accent = 0
    private var coverAccent: Int? = null
    private var allSongs = false

    private var sentCover: Image? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sentCover = coverTransition()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        materialSharedAxis(view)
        _binding = FragmentSpotifyArtistBinding.bind(view)
        val name = arguments?.getString(ARG_NAME).orEmpty()
        // The name stands in the page: the bar takes it over once that is out of sight.
        setSupportActionBar(binding.toolbar, "")
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }

        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val first = (recyclerView.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition()
                binding.toolbar.title = if (first > 0) {
                    viewModel.page.value?.getOrNull()?.name ?: name
                } else {
                    ""
                }
            }
        })
        checkForMargins(binding.recyclerView)
        libraryViewModel.getMiniPlayerMargin().observe(viewLifecycleOwner) {
            binding.recyclerView.updatePadding(bottom = it.getWithSpace())
        }
        binding.retryButton.setOnClickListener { viewModel.load(artistId, again = true) }
        viewModel.load(artistId)
        val content = ConcatAdapter(
            ConcatAdapter.Config.Builder()
                .setStableIdMode(ConcatAdapter.Config.StableIdMode.ISOLATED_STABLE_IDS)
                .build(),
            header()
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
                viewModel.page.collect { page ->
                    binding.errorContainer.isVisible = page?.isFailure == true
                    binding.progress.isVisible = page == null
                    // Who it is about is known before the page is here.
                    binding.recyclerView.isVisible = page?.isFailure != true
                    // Coming back to the screen must not move the list.
                    if (content.adapters.size == 1) page?.onSuccess { show(it, content) }
                }
            }
            launch {
                DownloadRegistry.downloadedSpotifyIds.collect { trackAdapter?.downloadedTrackIds = it }
            }
        }
    }

    private fun show(page: SpotifyArtistPage, content: ConcatAdapter) {
        content.repaint(1)
        val adapters = mutableListOf<RecyclerView.Adapter<*>>()
        if (page.topTracks.isNotEmpty()) {
            adapters += SectionHeaderAdapter(getString(R.string.spotify_popular_title))
            adapters += tracks(page.topTracks)
            if (page.topTracks.size > FEW) adapters += more(page.topTracks)
        }
        listOf(
            R.string.albums_label to page.albums,
            R.string.spotify_singles_title to page.singles,
            R.string.spotify_compilations_title to page.compilations
        ).forEach { (title, albums) -> addShelf(adapters, title, albums.map { it.card(it.year?.toString()) }) }
        addShelf(adapters, R.string.spotify_related_title, page.related.map {
            SpotifyHomeItem.Artist("spotify:artist:${it.id}", it.id, it.name, it.imageUrl)
        })
        addShelf(adapters, R.string.spotify_appears_on_title, page.appearsOn.map { it.card(it.artistName) })
        page.biography?.let { text ->
            adapters += WikiAdapter().apply { update(getString(R.string.about_x_title, page.name), text) }
        }
        adapters.forEach(content::addAdapter)
    }

    /** Shows what the card said until the page is here. The rest keeps its place, so that nothing jumps. */
    private fun header() =
        SingleItemAdapter(ItemDetailHeaderBinding::inflate) { header ->
            val loaded = viewModel.page.value?.getOrNull()
            val page = loaded ?: SpotifyArtistPage(artistId, arguments?.getString(ARG_NAME).orEmpty())
            val image = (arguments?.getString(ARG_IMAGE_URL) ?: page.imageUrl).orEmpty()
            header.image.transitionName = COVER_TRANSITION
            header.image.showAsCircle()
            if (header.image.tag != image) {
                header.image.tag = image
                header.image.load(image.ifEmpty { null }) {
                    placeholderDrawableRes(header.root.context, DEFAULT_ARTIST_IMAGE)
                    coverPlaceholder(sentCover)
                    if (image.isNotEmpty()) listener(onSuccess = { _, result ->
                        header.applyHeaderAccentFromArt(result.image.toBitmap()) { coverAccent = it }
                    })
                }
            }
            header.title.text = page.name
            val count = page.monthlyListeners
            header.subtitle.isVisible = count > 0
            header.subtitle.text = listOfNotNull(
                getString(R.string.spotify_verified_artist).takeIf { page.verified },
                resources.getQuantityString(
                    R.plurals.spotify_monthly_listeners,
                    count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                    NumberFormat.getIntegerInstance().format(count)
                )
            ).joinToString(" \u2022 ")
            header.actions.isVisible = page.topTracks.isNotEmpty()
            header.playAction.setOnClickListener { playSpotifyTracks(page.topTracks, 0, artistName) }
            header.shuffleAction.setOnClickListener { playSpotifyTracks(page.topTracks.shuffled(), 0, artistName) }
            if (loaded == null) {
                header.subtitle.isInvisible = true
                header.actions.isInvisible = true
            }
            header.applyHeaderAccent(coverAccent ?: accent, isOfCover = coverAccent != null)
        }

    private val artistName: String? get() = arguments?.getString(ARG_NAME)

    private fun tracks(songs: List<SpotifyTrack>) = SpotifyTrackAdapter(
        requireActivity(),
        onTrackClick = { playSpotifyTracks(songs, it, artistName) },
        onPlayNext = { queueSpotifyTrack(songs[it], next = true) },
        onAddToQueue = { queueSpotifyTrack(songs[it], next = false) },
        onDownload = {
            songDownloader.enqueue(listOf(songs[it]))
            showToast(getString(R.string.download_queued_toast, 1))
        },
        onMultipleItemsAction = ::handleOnlineSongsMenu
    ).also {
        it.dataSet = if (allSongs) songs else songs.take(FEW)
        it.downloadedTrackIds = DownloadRegistry.downloadedSpotifyIds.value
        trackAdapter = it
    }

    private fun more(songs: List<SpotifyTrack>): RecyclerView.Adapter<*> {
        lateinit var adapter: RecyclerView.Adapter<*>
        adapter = SingleItemAdapter(ItemSpotifyMoreBinding::inflate) { row ->
            row.button.setText(
                if (allSongs) R.string.spotify_popular_show_less else R.string.spotify_popular_show_all
            )
            if (accent != 0) {
                row.button.setTextColor(AccentSchemes.viewScheme(accent, requireContext().isNightMode).primary)
            }
            row.button.setOnClickListener {
                allSongs = !allSongs
                trackAdapter?.dataSet = if (allSongs) songs else songs.take(FEW)
                adapter.notifyItemChanged(0)
            }
        }
        return adapter
    }

    private fun addShelf(
        adapters: MutableList<RecyclerView.Adapter<*>>,
        title: Int,
        cards: List<SpotifyHomeItem>
    ) {
        if (cards.isEmpty()) return
        adapters += shelfAdapter(getString(title), cards, ::open)
    }

    /** An album as a card, with [text] under its name. */
    private fun SpotifyAlbum.card(text: String?) = SpotifyHomeItem.Album(
        uri = "spotify:album:$id",
        id = id,
        name = name,
        artists = listOfNotNull(text).map { SpotifySimpleArtist(name = it) },
        imageUrl = imageUrl
    )

    private fun open(item: SpotifyHomeItem, cover: View) {
        when (item) {
            is SpotifyHomeItem.Album -> {
                val page = viewModel.page.value?.getOrNull() ?: return
                val album = (page.albums + page.singles + page.compilations + page.appearsOn)
                    .first { it.id == item.id }
                findNavController().navigate(R.id.nav_spotify_album, SpotifyAlbumFragment.args(album), null, cover.asCoverExtras())
            }
            is SpotifyHomeItem.Artist -> findNavController().navigate(
                R.id.nav_spotify_artist,
                args(SpotifyArtist(item.id, item.name, item.imageUrl)),
                null,
                cover.asCoverExtras()
            )
            else -> Unit
        }
    }

    private fun tracks(): List<SpotifyTrack> = viewModel.page.value?.getOrNull()?.topTracks.orEmpty()

    private fun handleOnlineSongsMenu(menuItem: MenuItem, songs: List<Song>) {
        val tracks = songs.mapNotNull { song ->
            tracks().firstOrNull { it.id == song.data.removePrefix("yt:") }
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

    override fun onCreateMenu(menu: Menu, inflater: MenuInflater) = Unit

    override fun onMenuItemSelected(menuItem: MenuItem): Boolean = false

    override fun onDestroyView() {
        super.onDestroyView()
        trackAdapter = null
        coverAccent = null
        _binding = null
    }

    companion object {
        /** The popular songs shown at first. */
        private const val FEW = 5

        const val ARG_ARTIST_ID = "artistId"
        const val ARG_NAME = "artistName"
        const val ARG_IMAGE_URL = "artistImageUrl"

        fun args(artist: SpotifyArtist) = Bundle().apply {
            putString(ARG_ARTIST_ID, artist.id)
            putString(ARG_NAME, artist.name)
            putString(ARG_IMAGE_URL, artist.imageUrl)
        }
    }
}
