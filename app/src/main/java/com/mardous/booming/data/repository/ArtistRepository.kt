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

package com.mardous.booming.data.repository

import android.os.Build
import android.provider.MediaStore
import android.provider.MediaStore.Audio.AudioColumns
import android.util.Log
import androidx.annotation.RequiresApi
import com.mardous.booming.BuildConfig
import com.mardous.booming.core.sort.AlbumSortMode
import com.mardous.booming.core.sort.ArtistSortMode
import com.mardous.booming.data.local.MediaQueryDispatcher
import com.mardous.booming.data.model.Album
import com.mardous.booming.data.model.Artist
import com.mardous.booming.data.model.Song
import com.mardous.booming.extensions.media.artistNamesState
import com.mardous.booming.extensions.media.resolveArtistAlias
import com.mardous.booming.extensions.media.splitArtistName
import com.mardous.booming.extensions.media.splitCanonicalArtistNames
import com.mardous.booming.extensions.utilities.collapseSpaces
import com.mardous.booming.util.Preferences
import com.mardous.booming.util.Remembered

interface ArtistRepository {
    fun artists(): List<Artist>
    fun artist(artistId: Long): Artist
    fun albumArtists(): List<Artist>
    fun albumArtist(artistName: String): Artist

    /** The songs of each artist by name, as the library is now: for asking about many. */
    fun songsByArtist(): (String) -> List<Song>

    /** Does what takes long before an artist is opened. */
    fun prepare()
}

class RealArtistRepository(
    private val songRepository: RealSongRepository,
    private val albumRepository: RealAlbumRepository
) : ArtistRepository {

    private val allArtists = Remembered<List<Artist>>()
    private val allAlbumArtists = Remembered<List<Artist>>()
    private val songsByName = Remembered<Map<String, List<Song>>>()

    /** All that decides who the artists are, and what is theirs. */
    private fun splitState(): Any = listOf(
        songRepository.libraryState(),
        artistNamesState(),
        Preferences.ignoredArtists,
        AlbumSortMode.ArtistAlbums.selectedKey,
        AlbumSortMode.ArtistAlbums.selectedDescending
    )

    /**
     * The songs of every name, in lower case. Album-artist tags may contain separators ("Eminem & King"),
     * so a split name ("Eminem") can never be found with an exact SQL match. Made once from all songs with
     * the same song-level assignment the artists list uses, list and detail always agree, and a page
     * opens without going through the library.
     *
     * A song counts when EITHER its album-artist tag OR its own artist tag names the canonical entry
     * (both alias-resolved): merged spellings usually live in the artist tag, and the name-based
     * navigation (Go To menu) must land on the same song set the artists list shows.
     */
    private fun indexSongs(): Map<String, List<Song>> {
        val songs = songRepository.library(DEFAULT_SORT_ORDER)
        val fallbackByAlbum = albumFallbackNames(songs)
        val index = HashMap<String, MutableList<Song>>()
        for (song in songs) {
            val rawAlbumArtist = song.albumArtistName?.collapseSpaces()?.takeIf { it.isNotEmpty() }
                ?: fallbackByAlbum[song.albumId]
            val names = rawAlbumArtist?.splitCanonicalArtistNames().orEmpty() +
                song.artistName.collapseSpaces().splitCanonicalArtistNames()
            names.mapTo(HashSet()) { it.lowercase() }.forEach { index.getOrPut(it) { mutableListOf() }.add(song) }
        }
        return index
    }

    override fun songsByArtist(): (String) -> List<Song> {
        val index = songsByName.get(splitState(), ::indexSongs)
        return { name -> index[name.resolveArtistAlias().lowercase()].orEmpty() }
    }

    override fun prepare() {
        songsByName.get(splitState(), ::indexSongs)
    }

    override fun artists(): List<Artist> {
        val songs = songRepository.library(DEFAULT_SORT_ORDER)
        val minimumSongCount = Preferences.minimumSongCountForArtist
        val artists = allArtists.get(splitState()) { splitIntoArtists(songs) }.filter {
            it.songCount >= minimumSongCount
        }
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "artists (plain mode): ${artists.size} entries from ${songs.size} songs")
        }
        return sortArtists(artists)
    }

    override fun artist(artistId: Long): Artist {
        if (artistId == Artist.VARIOUS_ARTISTS_ID) {
            // Get Various Artists
            val songs = songRepository.library(DEFAULT_SORT_ORDER)
            val albums = with(AlbumSortMode.ArtistAlbums) {
                albumRepository.splitIntoAlbums(songs)
                    .filter { Artist.VARIOUS_ARTISTS_DISPLAY_NAME.equals(it.albumArtistName, ignoreCase = true) }
                    .sorted()
            }
            return Artist(Artist.VARIOUS_ARTISTS_ID, albums)
        }

        if (artistId < 0) {
            // Synthetic split artist from the plain artists view: the one that is in its list.
            return allArtists.get(splitState()) { splitIntoArtists(songRepository.library(DEFAULT_SORT_ORDER)) }
                .firstOrNull { it.id == artistId } ?: Artist.empty
        }

        val songs = songRepository.library(DEFAULT_SORT_ORDER).filter { it.artistId == artistId }
        // A player's "open artist" lands here with the MediaStore id,
        // which knows nothing about merges. When any of these songs
        // carries an alias spelling, rebuild through the canonical
        // entry so the page matches the artists list exactly. Skipped
        // entirely when no aliases exist: zero cost for everyone else.
        if (Preferences.artistAliases.isNotEmpty()) {
            val aliased = songs.any { song ->
                song.artistName.splitArtistName().any { part ->
                    !part.equals(part.resolveArtistAlias(), ignoreCase = true)
                }
            }
            if (aliased) {
                val dominant = songs
                    .flatMap { it.artistName.splitCanonicalArtistNames() }
                    .groupingBy { it.lowercase() }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
                    ?.let { lower -> songs.flatMap { it.artistName.splitCanonicalArtistNames() }.firstOrNull { it.lowercase() == lower } }
                    ?: return Artist(
                        id = artistId,
                        albums = albumRepository.splitIntoAlbums(
                            songs = songs,
                            sortMode = AlbumSortMode.ArtistAlbums
                        )
                    )
                return albumArtist(dominant)
            }
        }
        return Artist(
            id = artistId,
            albums = albumRepository.splitIntoAlbums(
                songs = songs,
                sortMode = AlbumSortMode.ArtistAlbums
            )
        )
    }

    override fun albumArtists(): List<Artist> {
        val songs = songRepository.library(DEFAULT_SORT_ORDER)
        val minimumSongCount = Preferences.minimumSongCountForArtist
        val albumArtists = allAlbumArtists.get(splitState()) { splitIntoAlbumArtists(songs) }.filter {
            it.songCount >= minimumSongCount
        }
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "albumArtists: ${albumArtists.size} entries from ${songs.size} songs")
        }
        return sortArtists(albumArtists)
    }

    override fun albumArtist(artistName: String): Artist {
        // Aliases resolve to the canonical entry up front, so opening a
        // merged artist by any of its spellings rebuilds from the same
        // merged song set every time: no cached entry can go stale.
        val canonicalName = artistName.resolveArtistAlias()
        if (Artist.VARIOUS_ARTISTS_DISPLAY_NAME.equals(canonicalName, ignoreCase = true)) {
            // Get Various Artists
            val songs = songRepository.library(DEFAULT_SORT_ORDER)
            val albums = with(AlbumSortMode.ArtistAlbums) {
                albumRepository.splitIntoAlbums(songs)
                    .filter { Artist.VARIOUS_ARTISTS_DISPLAY_NAME.equals(it.albumArtistName, ignoreCase = true) }
                    .sorted()
            }
            return Artist(Artist.VARIOUS_ARTISTS_ID, albums, isAlbumArtist = true)
        }

        val artistSongs = songsByName.get(splitState(), ::indexSongs)[canonicalName.lowercase()].orEmpty()
        val albums = with(AlbumSortMode.ArtistAlbums) {
            albumRepository.splitIntoAlbums(artistSongs).sorted()
        }
        return Artist(
            artistName = canonicalName,
            albums = albums
        )
    }

    /**
     * Per-song assignment: each song belongs to every artist named in its
     * own artist tag; ignored names are dropped; the artist's albums are
     * rebuilt from its assigned songs, so song counts and album lists only
     * contain songs that actually belong to the artist.
     */
    private fun splitIntoArtists(songs: List<Song>): List<Artist> {
        val songsByArtistName = LinkedHashMap<String, MutableList<Song>>()
        val displayNames = HashMap<String, String>()
        for (song in songs) {
            val rawName = song.artistName.collapseSpaces()
            if (rawName.isEmpty()) continue
            for (part in rawName.splitCanonicalArtistNames()) {
                if (Preferences.isIgnoredArtist(part)) continue
                val key = part.lowercase()
                songsByArtistName.getOrPut(key) { mutableListOf() }.add(song)
                displayNames.putIfAbsent(key, part)
            }
        }
        return songsByArtistName.map { (key, artistSongs) ->
            val artistName = displayNames.getValue(key)
            val artistAlbums = with(AlbumSortMode.ArtistAlbums) {
                albumRepository.splitIntoAlbums(artistSongs).sorted()
            }
            Artist(
                id = syntheticArtistId(key),
                albums = artistAlbums,
                nameOverride = artistName
            )
        }
    }

    /**
     * Per-song assignment for the album-artists view: each song goes to
     * every artist named in its own album-artist tag, falling back to the
     * album's derived tag, and then to the artist of the song, when it has
     * none (so untagged songs don't vanish from the artists view).
     */
    fun splitIntoAlbumArtists(songs: List<Song>): List<Artist> {
        val fallbackByAlbum = albumFallbackNames(songs)
        val songsByArtistName = LinkedHashMap<String, MutableList<Song>>()
        val displayNames = HashMap<String, String>()
        for (song in songs) {
            val rawName = song.albumArtistName?.collapseSpaces()?.takeIf { it.isNotEmpty() }
                ?: fallbackByAlbum[song.albumId]
                ?: song.artistName.collapseSpaces().takeIf { it.isNotEmpty() }
                ?: continue
            for (part in rawName.splitCanonicalArtistNames()) {
                if (Preferences.isIgnoredArtist(part)) continue
                val key = part.lowercase()
                songsByArtistName.getOrPut(key) { mutableListOf() }.add(song)
                displayNames.putIfAbsent(key, part)
            }
        }
        return songsByArtistName.map { (key, artistSongs) ->
            val artistName = displayNames.getValue(key)
            val artistAlbums = with(AlbumSortMode.ArtistAlbums) {
                albumRepository.splitIntoAlbums(artistSongs).sorted()
            }
            if (Artist.VARIOUS_ARTISTS_DISPLAY_NAME.equals(artistName, ignoreCase = true)) {
                Artist(Artist.VARIOUS_ARTISTS_ID, artistAlbums, isAlbumArtist = true)
            } else {
                Artist(artistName = artistName, albums = artistAlbums)
            }
        }
    }

    /**
     * Album-based entry point for callers that only have albums (home
     * sections); flattens to songs and applies the song-level split.
     */
    @JvmName("splitIntoAlbumArtistsFromAlbums")
    fun splitIntoAlbumArtists(albums: List<Album>): List<Artist> =
        splitIntoAlbumArtists(albums.flatMap { it.songs })

    private fun albumFallbackNames(songs: List<Song>): Map<Long, String> {
        val fallback = HashMap<Long, String>()
        for (album in albumRepository.splitIntoAlbums(songs, sorted = false)) {
            val derived = album.albumArtistName?.collapseSpaces()
            if (!derived.isNullOrEmpty()) fallback[album.id] = derived
        }
        return fallback
    }

    /**
     * Stable negative id for a split artist entry, derived from the
     * normalized name (String.hashCode is guaranteed stable). Avoids the
     * -1 (empty) and -2 (Various Artists) sentinels.
     */
    private fun syntheticArtistId(lowerCasedName: String): Long {
        val hash = lowerCasedName.hashCode().toLong() and 0x7FFFFFFFL
        return -(hash + 3L)
    }

    private fun sortArtists(artists: List<Artist>): List<Artist> {
        return with(ArtistSortMode.AllArtists) { artists.sorted() }
    }

    companion object {
        private const val TAG = "ArtistRepository"
        const val DEFAULT_SORT_ORDER =
            MediaStore.Audio.Artists.ARTIST + ", " + MediaStore.Audio.Albums.ALBUM + ", " + MediaStore.Audio.Media.DEFAULT_SORT_ORDER
    }
}