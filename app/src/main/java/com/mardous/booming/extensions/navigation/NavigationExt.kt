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

package com.mardous.booming.extensions.navigation

import com.mardous.booming.ui.screen.library.artists.ArtistDetailFragment
import com.mardous.booming.ui.screen.library.albums.AlbumDetailFragment
import com.mardous.booming.online.data.spotify.SpotifyArtist
import com.mardous.booming.online.data.spotify.SpotifyAlbum
import androidx.core.os.bundleOf
import com.mardous.booming.coil.sendCover
import com.mardous.booming.ui.screen.discover.SpotifyPlaylistFragment
import android.view.View
import androidx.annotation.IdRes
import androidx.fragment.app.Fragment
import androidx.navigation.NavController
import androidx.navigation.NavGraph
import androidx.navigation.contains
import androidx.navigation.findNavController
import androidx.navigation.fragment.FragmentNavigator
import androidx.navigation.fragment.FragmentNavigatorExtras
import com.mardous.booming.core.model.CategoryInfo
import com.mardous.booming.data.SearchFilter
import com.mardous.booming.data.model.*
import com.mardous.booming.ui.screen.discover.SpotifyPlaylistFragmentArgs
import com.mardous.booming.ui.screen.info.PlayInfoFragmentArgs
import com.mardous.booming.ui.screen.info.SongDetailFragmentArgs
import com.mardous.booming.ui.screen.library.albums.AlbumDetailFragmentArgs
import com.mardous.booming.ui.screen.library.artists.ArtistDetailFragmentArgs
import com.mardous.booming.ui.screen.library.folders.FolderDetailFragmentArgs
import com.mardous.booming.ui.screen.library.genres.GenreDetailFragmentArgs
import com.mardous.booming.ui.screen.library.playlists.PlaylistDetailFragmentArgs
import com.mardous.booming.ui.screen.library.search.SearchFragmentArgs
import com.mardous.booming.ui.screen.other.DetailListFragmentArgs
import com.mardous.booming.util.Preferences

fun playInfoArgs(album: Album) =
    PlayInfoFragmentArgs.Builder(false, album.id, null)
        .build()
        .toBundle()

fun playInfoArgs(artist: Artist) =
    if (artist.isAlbumArtist) {
        PlayInfoFragmentArgs.Builder(true, -1, artist.name)
            .build()
            .toBundle()
    } else {
        PlayInfoFragmentArgs.Builder(true, artist.id, null)
            .build()
            .toBundle()
    }

fun detailArgs(type: ContentType) =
    DetailListFragmentArgs.Builder(type)
        .build()
        .toBundle()

fun songDetailArgs(song: Song) =
    SongDetailFragmentArgs.Builder(song)
        .build()
        .toBundle()

fun genreDetailArgs(genre: Genre) =
    GenreDetailFragmentArgs.Builder(genre)
        .build()
        .toBundle()

fun folderDetailArgs(folder: Folder) =
    FolderDetailFragmentArgs.Builder(folder.filePath)
        .build()
        .toBundle()

fun playlistDetailArgs(playlistId: Long) =
    PlaylistDetailFragmentArgs.Builder(playlistId)
        .build()
        .toBundle()

/** [imageUrl] is shown until the playlist itself is here. */
fun spotifyPlaylistArgs(playlistId: String, imageUrl: String? = null) =
    SpotifyPlaylistFragmentArgs.Builder(playlistId)
        .build()
        .toBundle()
        .apply { putString(SpotifyPlaylistFragment.ARG_IMAGE_URL, imageUrl) }

fun albumDetailArgs(albumId: Long) =
    AlbumDetailFragmentArgs.Builder(albumId)
        .build()
        .toBundle()

fun artistDetailArgs(artist: Artist) =
    if (artist.isAlbumArtist) artistDetailArgs(-1, artist.name)
    else artistDetailArgs(artist.id, null)

fun artistDetailArgs(album: Album) =
    if (Preferences.onlyAlbumArtists && !album.albumArtistName.isNullOrEmpty())
        artistDetailArgs(-1, album.albumArtistName)
    else artistDetailArgs(album.artistId, null)

fun artistDetailArgs(song: Song) =
    if (Preferences.onlyAlbumArtists && !song.albumArtistName.isNullOrEmpty())
        artistDetailArgs(-1, song.albumArtistName)
    else artistDetailArgs(song.artistId, null)

fun artistDetailArgs(artistId: Long, artistName: String? = null) =
    ArtistDetailFragmentArgs.Builder(artistId, artistName)
        .build()
        .toBundle()

fun spotifyArtistArgs(artist: SpotifyArtist) = bundleOf(
    ArtistDetailFragment.ARG_SPOTIFY_ID to artist.id,
    ArtistDetailFragment.ARG_NAME to artist.name,
    ArtistDetailFragment.ARG_IMAGE_URL to artist.imageUrl
)

/** [localId] is that of the album on the phone, if it is there as well. */
fun spotifyAlbumArgs(album: SpotifyAlbum, localId: Long? = null) = bundleOf(
    AlbumDetailFragment.ARG_LOCAL_ID to (localId ?: -1L),
    AlbumDetailFragment.ARG_SPOTIFY_ID to album.id,
    AlbumDetailFragment.ARG_NAME to album.name,
    AlbumDetailFragment.ARG_ARTIST_NAME to album.artistName,
    AlbumDetailFragment.ARG_YEAR to album.year?.toString(),
    AlbumDetailFragment.ARG_IMAGE_URL to album.imageUrl
)

fun searchArgs(filter: SearchFilter? = null, query: String? = null) =
    SearchFragmentArgs.Builder(query, filter)
        .build()
        .toBundle()

fun Fragment.findActivityNavController(@IdRes id: Int): NavController {
    return requireActivity().findNavController(id)
}

fun NavGraph.isValidCategory(id: Int): Boolean {
    return CategoryInfo.Category.entries.any { it.id == id } && this.contains(id)
}

/** The name of the cover of a page that opens from a cover, for [asCoverExtras]. */
const val COVER_TRANSITION = "cover"

/** Lets this cover grow into the one of the next page. It needs a transition name to be found by on the way back. */
fun View?.asCoverExtras(): FragmentNavigator.Extras? =
    this?.takeIf { it.transitionName != null }?.let {
        it.sendCover()
        FragmentNavigatorExtras(it to COVER_TRANSITION)
    }

fun <T : View> Array<Pair<T, String>>?.asFragmentExtras(): FragmentNavigator.Extras {
    if (isNullOrEmpty()) {
        return FragmentNavigator.Extras.Builder().build()
    }
    first().first.sendCover()
    return FragmentNavigatorExtras(*this)
}