package com.mardous.booming.ui.screen.discover

import androidx.lifecycle.lifecycleScope
import com.mardous.booming.R
import com.mardous.booming.extensions.showToast
import com.mardous.booming.online.data.spotify.SpotifyTrack
import com.mardous.booming.online.spotify.resolveForPlayback
import com.mardous.booming.ui.component.base.AbsMainActivityFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Plays the song at [index], with the others of [tracks] around it in the queue. */
fun AbsMainActivityFragment.playSpotifyTracks(tracks: List<SpotifyTrack>, index: Int) {
    val track = tracks.getOrNull(index) ?: return
    viewLifecycleOwner.lifecycleScope.launch {
        val item = withContext(Dispatchers.IO) { track.resolveForPlayback() }
        if (item == null) {
            showToast(getString(R.string.no_youtube_match_found, track.name))
        } else {
            playerViewModel.playSpotifyList(item, tracks.take(index), tracks.drop(index + 1), 20)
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
