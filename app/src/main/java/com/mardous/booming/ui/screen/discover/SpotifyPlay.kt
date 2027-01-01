package com.mardous.booming.ui.screen.discover

import com.mardous.booming.core.Connectivity
import org.koin.android.ext.android.get
import com.mardous.booming.ui.dialogs.playlists.AddToPlaylistDialog
import com.mardous.booming.ui.component.menu.onSongsMenu
import com.mardous.booming.ui.component.menu.onSongMenu
import com.mardous.booming.online.spotify.resolveBatchForPlayback
import com.mardous.booming.online.spotify.localSongId
import com.mardous.booming.online.spotify.localSong
import com.mardous.booming.online.spotify.asTrack
import com.mardous.booming.online.playback.isOnline
import com.mardous.booming.online.download.SongDownloader
import com.mardous.booming.extensions.navigation.spotifyArtistArgs
import com.mardous.booming.extensions.navigation.spotifyAlbumArgs
import com.mardous.booming.data.model.Song
import com.mardous.booming.core.model.shuffle.OpenShuffleMode
import android.view.MenuItem
import com.mardous.booming.extensions.navigation.asCoverExtras
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.mardous.booming.R
import com.mardous.booming.extensions.navigation.spotifyPlaylistArgs
import com.mardous.booming.extensions.showToast
import com.mardous.booming.online.data.spotify.SpotifyAlbum
import com.mardous.booming.online.data.spotify.SpotifyArtist
import com.mardous.booming.online.data.spotify.SpotifyHomeItem
import com.mardous.booming.online.data.spotify.SpotifyTrack
import com.mardous.booming.online.spotify.resolveForPlayback
import com.mardous.booming.ui.component.base.AbsMainActivityFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Plays all of [tracks]; without a network, those of them that are on the phone. */
fun AbsMainActivityFragment.playAllTracks(tracks: List<SpotifyTrack>, queueName: String?) =
    playSpotifyTracks(tracks, 0, queueName, orLocal = tracks.filter { it.localSongId != null })

/**
 * Plays the song at [index], with the others of [tracks] around it in the queue. If it cannot be had,
 * [orLocal] is played.
 */
fun AbsMainActivityFragment.playSpotifyTracks(
    tracks: List<SpotifyTrack>,
    index: Int,
    queueName: String?,
    orLocal: List<SpotifyTrack> = emptyList()
) {
    val track = tracks.getOrNull(index) ?: return
    viewLifecycleOwner.lifecycleScope.launch {
        if (tracks.all { it.localSongId != null }) {
            // All of it is on the phone, so it is a queue like any other.
            val songs = tracks.mapNotNull { it.localSong() }
            val position = songs.indexOfFirst { it.id == track.localSongId }.coerceAtLeast(0)
            if (songs.isNotEmpty()) playerViewModel.openQueue(songs, position, shuffleMode = OpenShuffleMode.Off, queueName = queueName)
            return@launch
        }
        val item = withContext(Dispatchers.IO) { track.resolveForPlayback() }
        if (item == null && orLocal.isNotEmpty()) {
            playSpotifyTracks(orLocal, 0, queueName)
        } else if (item == null) {
            showNotFound(track)
        } else {
            playerViewModel.playSpotifyList(item, tracks.take(index), tracks.drop(index + 1), queueName)
        }
    }
}

/** Puts a song behind the current one, or at the end of the queue. */
fun AbsMainActivityFragment.queueSpotifyTrack(track: SpotifyTrack, next: Boolean) {
    viewLifecycleOwner.lifecycleScope.launch {
        val item = withContext(Dispatchers.IO) { track.resolveForPlayback() }
        if (item == null) {
            showNotFound(track)
        } else if (next) {
            playerViewModel.playOnlineQueueNext(listOf(item))
            showToast(R.string.queue_added_next)
        } else {
            playerViewModel.addOnlineQueue(listOf(item))
            showToast(R.string.queue_added)
        }
    }
}

/** Opens the page of a playlist, an album or an artist. */
fun Fragment.openSpotifyItem(item: SpotifyHomeItem, cover: View? = null) {
    val extras = cover.asCoverExtras()
    when (item) {
        is SpotifyHomeItem.Playlist -> findNavController().navigate(
            R.id.nav_spotify_playlist,
            spotifyPlaylistArgs(item.id, item.imageUrl),
            null,
            extras
        )
        is SpotifyHomeItem.Album -> findNavController().navigate(
            R.id.nav_spotify_album,
            spotifyAlbumArgs(
                SpotifyAlbum(
                    id = item.id,
                    name = item.name,
                    artistName = item.artists.joinToString { it.name },
                    imageUrl = item.imageUrl
                )
            ),
            null,
            extras
        )
        is SpotifyHomeItem.Artist -> findNavController().navigate(
            R.id.nav_spotify_artist,
            spotifyArtistArgs(SpotifyArtist(item.id, item.name, item.imageUrl)),
            null,
            extras
        )
        is SpotifyHomeItem.Track -> Unit
    }
}

/**
 * Rows for [tracks], of which some may be songs of the phone; these have the menu of such songs. What is
 * shown may be only the first of them. [onClick] is given the place of one.
 */
fun AbsMainActivityFragment.trackAdapter(
    tracks: () -> List<SpotifyTrack>,
    onClick: (Int) -> Unit
) = SpotifyTrackAdapter(
    requireActivity(),
    onTrackClick = onClick,
    onPlayNext = { index -> tracks().getOrNull(index)?.let { queueSpotifyTrack(it, next = true) } },
    onAddToQueue = { index -> tracks().getOrNull(index)?.let { queueSpotifyTrack(it, next = false) } },
    onDownload = { index ->
        tracks().getOrNull(index)?.let {
            get<SongDownloader>().enqueue(listOf(it))
            showToast(getString(R.string.download_queued_toast, 1))
        }
    },
    onLocalMenuItem = { song, menuItem -> song.onSongMenu(this, menuItem) },
    onMultipleItemsAction = { menuItem, songs -> onTracksMenu(menuItem, songs, tracks()) }
)

/** What was chosen for the [selection] of [tracks]. */
private fun AbsMainActivityFragment.onTracksMenu(menuItem: MenuItem, selection: List<Song>, tracks: List<SpotifyTrack>) {
    val (online, local) = selection.partition { it.isOnline }
    // To playlists and the queue go all of them; the rest is for what is on the phone.
    when (menuItem.itemId) {
        R.id.action_add_to_playlist ->
            AddToPlaylistDialog.create(selection).show(childFragmentManager, "ADD_TO_PLAYLIST")

        R.id.action_play_next, R.id.action_add_to_playing_queue -> {
            if (online.isEmpty()) {
                local.onSongsMenu(this, menuItem)
                return
            }
            val ids = selection.mapTo(HashSet()) { if (it.isOnline) it.data.removePrefix("yt:") else it.asTrack().id }
            viewLifecycleOwner.lifecycleScope.launch {
                val items = tracks.filter { it.id in ids }.resolveBatchForPlayback(ids.size)
                if (items.isEmpty()) return@launch
                if (menuItem.itemId == R.id.action_play_next) {
                    playerViewModel.playOnlineQueueNext(items)
                    showToast(R.string.queue_added_next)
                } else {
                    playerViewModel.addOnlineQueue(items)
                    showToast(R.string.queue_added)
                }
            }
        }

        else -> if (local.isEmpty()) showToast(R.string.remote_action_unavailable) else local.onSongsMenu(this, menuItem)
    }
}

/** Says why [track] does not play. */
fun Fragment.showNotFound(track: SpotifyTrack) = showToast(
    getString(if (Connectivity.isOnline) R.string.no_youtube_match_found else R.string.not_on_phone_offline, track.name)
)
