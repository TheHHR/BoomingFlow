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

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mardous.booming.data.model.Artist
import com.mardous.booming.data.model.Song
import com.mardous.booming.data.model.network.NetworkFeature
import com.mardous.booming.data.repository.Repository
import com.mardous.booming.extensions.media.isArtistNameUnknown
import com.mardous.booming.extensions.media.isVariousArtists
import com.mardous.booming.extensions.media.splitCanonicalArtistNames
import com.mardous.booming.online.data.spotify.SpotifyArtistPage
import com.mardous.booming.online.data.spotify.SpotifyClient
import com.mardous.booming.online.data.spotify.SpotifyTrack
import com.mardous.booming.online.spotify.ArtistReleases
import com.mardous.booming.online.spotify.LocalMatch
import com.mardous.booming.online.spotify.asTrack
import com.mardous.booming.ui.screen.discover.PageCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

/** What is known of an artist: first what is on the phone, and then what Spotify adds to it. */
class ArtistPage(
    val name: String,
    val local: Artist? = null,
    val spotify: SpotifyArtistPage? = null,
    /** Whether Spotify may still answer. */
    val isLoading: Boolean = true,
    val biography: String? = null
) {
    val songs: List<Song> = local?.sortedSongs.orEmpty()
    /** The songs of the phone as tracks, which are found again in [songsById]. */
    val localTracks: List<SpotifyTrack> = songs.map { it.asTrack() }
    val popular: List<SpotifyTrack> = LocalMatch.merge(spotify?.topTracks.orEmpty(), songs)
    val songsById: Map<String, Song> = localTracks.map { it.id }.zip(songs).toMap()
    val releases: ArtistReleases = LocalMatch.releases(name, local?.albums.orEmpty(), spotify)

    val isEmpty: Boolean get() = local == null && spotify == null

    fun with(
        name: String = this.name,
        local: Artist? = this.local,
        spotify: SpotifyArtistPage? = this.spotify,
        isLoading: Boolean = this.isLoading,
        biography: String? = this.biography
    ) = ArtistPage(name, local, spotify, isLoading, biography)
}

/** An artist by [artistId] or [artistName] as the phone knows them, by [spotifyId], or by both. */
class ArtistDetailViewModel(
    private val repository: Repository,
    private val artistId: Long,
    private val artistName: String?,
    private val spotifyId: String?
) : ViewModel() {

    private val _page = MutableStateFlow<ArtistPage?>(null)
    val page = _page.asStateFlow()

    private var spotifyJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.Default) {
            val local = localArtist()
            // The name of Spotify stays as it is; that of a tag may be of more than one artist.
            val name = artistName?.takeIf { it.isNotEmpty() && (local == null || spotifyId != null) }
            _page.value = ArtistPage(name ?: local?.name.orEmpty(), local)
            loadSpotify()
        }
    }

    /** Something on the phone is another than it was. */
    fun reloadLocal() = viewModelScope.launch(Dispatchers.Default) {
        val local = localArtist()
        _page.update { it?.with(local = local) }
    }

    fun loadSpotify() {
        spotifyJob?.cancel()
        spotifyJob = viewModelScope.launch(Dispatchers.Default) {
            val name = _page.value?.name.orEmpty()
            _page.update { it?.with(isLoading = true) }
            val id = spotifyId?.takeIf { it.isNotBlank() } ?: findOnSpotify(name)
            val page = id?.let { pages[it] ?: SpotifyClient.artistPage(it).onFailure(::rethrowCancellation).getOrNull() }
            if (page != null) pages[page.id] = page
            _page.update { it?.with(spotify = page, isLoading = false) }
            if (page?.biography == null && name.isNotEmpty()) {
                val biography = biography(name)
                if (biography != null) _page.update { it?.with(biography = biography) }
            }
        }
    }

    /**
     * Whatever is known of the artist leads to the one name that the list of artists has, and so to the same
     * page: of "A feat. B", which is what a song or an album may say, that is "A".
     */
    private fun localArtist(): Artist? {
        val byId = if (artistName.isNullOrEmpty() && artistId != -1L) repository.artistById(artistId) else null
        val name = artistName?.takeIf { it.isNotEmpty() } ?: byId?.takeIf { it.songCount > 0 }?.name ?: return null
        return (listOf(name) + name.splitCanonicalArtistNames()).firstNotNullOfOrNull { candidate ->
            repository.albumArtistByName(candidate).takeIf { it.songCount > 0 }
        } ?: byId
    }

    /** Only an artist of that very name: a page with the songs of somebody else is worse than none. */
    private suspend fun findOnSpotify(name: String): String? {
        val artist = name.splitCanonicalArtistNames().firstOrNull() ?: return null
        if (artist.isArtistNameUnknown() || artist.isVariousArtists()) return null
        ids[artist]?.let { return it }
        return SpotifyClient.searchArtists(artist, limit = 5).firstOrNull { LocalMatch.isSameName(it.name, artist) }?.id
            ?.also { ids[artist] = it }
    }

    private suspend fun biography(name: String): String? {
        if (!NetworkFeature.Lastfm.Biographies.isAvailable) return null
        suspend fun ask(lang: String?) = runCatching { repository.artistInfo(name, lang, null) }
            .onFailure(::rethrowCancellation).getOrNull()?.artist?.bio?.content?.takeIf { it.isNotBlank() }
        return ask(Locale.getDefault().language) ?: ask(null)
    }

    private fun rethrowCancellation(error: Throwable) {
        if (error is CancellationException) throw error
    }

    private companion object {
        val pages = PageCache<SpotifyArtistPage>()
        val ids = PageCache<String>()
    }
}
