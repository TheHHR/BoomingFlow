package com.mardous.booming.ui.screen.discover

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

/** Plays the song at [index], with the others of [tracks] around it in the queue. */
fun AbsMainActivityFragment.playSpotifyTracks(tracks: List<SpotifyTrack>, index: Int, queueName: String?) {
    val track = tracks.getOrNull(index) ?: return
    viewLifecycleOwner.lifecycleScope.launch {
        val item = withContext(Dispatchers.IO) { track.resolveForPlayback() }
        if (item == null) {
            showToast(getString(R.string.no_youtube_match_found, track.name))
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
            showToast(getString(R.string.no_youtube_match_found, track.name))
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
            SpotifyAlbumFragment.args(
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
            SpotifyArtistFragment.args(SpotifyArtist(item.id, item.name, item.imageUrl)),
            null,
            extras
        )
        is SpotifyHomeItem.Track -> Unit
    }
}
