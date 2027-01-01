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

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mardous.booming.data.model.Album
import com.mardous.booming.data.model.Song
import com.mardous.booming.data.repository.Repository
import com.mardous.booming.extensions.media.isArtistNameUnknown
import com.mardous.booming.extensions.media.isVariousArtists
import com.mardous.booming.extensions.media.splitCanonicalArtistNames
import com.mardous.booming.online.data.spotify.SpotifyAlbum
import com.mardous.booming.online.data.spotify.SpotifyClient
import com.mardous.booming.online.data.spotify.SpotifyTrack
import com.mardous.booming.online.spotify.LocalMatch
import com.mardous.booming.online.spotify.localSongId
import com.mardous.booming.ui.screen.discover.PageCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** An album as one list: every song of it, with those on the phone among [songsById]. */
class AlbumPage(
    val name: String,
    val artistName: String,
    val year: Int?,
    /** What is on the phone of it. */
    val local: Album?,
    val tracks: List<SpotifyTrack>,
    val songsById: Map<String, Song>,
    /** Whether Spotify may still answer. */
    val isLoading: Boolean
)

/** The album [localId] of the phone, [given] by Spotify, or both. */
class AlbumDetailViewModel(
    private val repository: Repository,
    private val localId: Long,
    private val given: SpotifyAlbum?
) : ViewModel() {

    private val _page = MutableStateFlow<AlbumPage?>(null)
    val page = _page.asStateFlow()

    private var job: Job? = null

    init {
        load()
    }

    /** Also when something on the phone is another than it was: what Spotify said is remembered. */
    fun load() {
        job?.cancel()
        job = viewModelScope.launch(Dispatchers.Default) {
            val local = localId.takeIf { it > 0 }?.let { repository.albumById(it) }?.takeIf { it.songs.isNotEmpty() }
            val name = given?.name?.takeIf { it.isNotEmpty() } ?: local?.name.orEmpty()
            val artistName = given?.artistName?.takeIf { it.isNotEmpty() }
                ?: local?.albumArtistName?.takeIf { it.isNotEmpty() } ?: local?.artistName.orEmpty()
            val artist = artistName.splitCanonicalArtistNames().firstOrNull().orEmpty()
            val isKnownArtist = artist.isNotEmpty() && !artist.isArtistNameUnknown() && !artist.isVariousArtists()

            val ofArtist = if (isKnownArtist) repository.albumArtistByName(artist) else null
            val ofAlbum = (local?.songs.orEmpty() + ofArtist?.albums.orEmpty()
                .filter { LocalMatch.isSameName(it.name, name) }.flatMap { it.songs })
                .distinctBy { it.id }
                .sortedWith(compareBy({ it.trackNumber.takeIf { number -> number > 0 } ?: Int.MAX_VALUE }, { it.title }))
            val onPhone = ofAlbum.takeIf { it.isNotEmpty() }?.let { local?.copy(songs = it) ?: ofArtist?.albums?.first { album -> album.songs.contains(it.first()) }?.copy(songs = it) }

            suspend fun show(album: SpotifyAlbum?, tracks: List<SpotifyTrack>, isLoading: Boolean) {
                val all = LocalMatch.albumTracks(tracks, ofArtist?.songs.orEmpty(), ofAlbum)
                val songs = (ofAlbum + ofArtist?.songs.orEmpty()).associateBy { it.id }
                _page.emit(
                    AlbumPage(
                        name = name,
                        artistName = artistName,
                        year = album?.year ?: onPhone?.year?.takeIf { it > 0 },
                        local = onPhone,
                        tracks = all,
                        songsById = all.mapNotNull { track -> songs[track.localSongId]?.let { track.id to it } }.toMap(),
                        isLoading = isLoading
                    )
                )
            }

            val key = given?.id?.takeIf { it.isNotEmpty() } ?: "$artist|$name"
            found[key]?.let { (album, tracks) ->
                show(album, tracks, isLoading = false)
                return@launch
            }
            show(given, emptyList(), isLoading = true)
            val album = given?.takeIf { it.id.isNotEmpty() } ?: if (isKnownArtist) findOnSpotify(name, artist) else null
            // Empty is what a failure gives as well.
            val tracks = album?.let { SpotifyClient.albumTracks(it.id) }.orEmpty()
            if (album != null && tracks.isNotEmpty()) found[key] = album to tracks
            show(album ?: given, tracks, isLoading = false)
        }
    }

    /** Only the album of that name, and of that artist. */
    private suspend fun findOnSpotify(name: String, artist: String): SpotifyAlbum? {
        val albums = SpotifyClient.searchAlbums("$name $artist", limit = 10).filter { album ->
            album.artistName.split(", ").any { LocalMatch.isSameName(it, artist) }
        }
        return albums.firstOrNull { LocalMatch.isSameName(it.name, name) }
            ?: albums.firstOrNull { LocalMatch.isSameAlbum(it.name, name) }
    }

    private companion object {
        val found = PageCache<Pair<SpotifyAlbum, List<SpotifyTrack>>>()
    }
}
