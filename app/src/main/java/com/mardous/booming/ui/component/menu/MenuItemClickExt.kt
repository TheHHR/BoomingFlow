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

package com.mardous.booming.ui.component.menu

import com.mardous.booming.ui.screen.library.ReloadType
import com.mardous.booming.ui.dialogs.artists.MergeArtistsDialog
import com.mardous.booming.extensions.media.displayName
import android.content.Intent
import android.view.MenuItem
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.mardous.booming.R
import com.mardous.booming.core.model.shuffle.OpenShuffleMode
import com.mardous.booming.data.local.EditTarget
import com.mardous.booming.data.local.room.PlaylistWithSongs
import com.mardous.booming.data.mapper.toSongs
import com.mardous.booming.data.model.Album
import com.mardous.booming.data.model.Artist
import com.mardous.booming.data.model.Song
import com.mardous.booming.extensions.getShareSongIntent
import com.mardous.booming.extensions.getShareSongsIntent
import com.mardous.booming.extensions.navigation.albumDetailArgs
import com.mardous.booming.extensions.navigation.artistDetailArgs
import com.mardous.booming.extensions.navigation.findActivityNavController
import com.mardous.booming.extensions.navigation.genreDetailArgs
import com.mardous.booming.extensions.navigation.songDetailArgs
import com.mardous.booming.extensions.showToast
import com.mardous.booming.extensions.toChooser
import com.mardous.booming.ui.component.base.AbsTagEditorActivity
import com.mardous.booming.extensions.media.gotoArtistNames
import com.mardous.booming.ui.dialogs.library.MoveSongsDialog
import com.mardous.booming.ui.dialogs.playlists.AddToPlaylistDialog
import com.mardous.booming.ui.dialogs.artists.GoToMenuDialog
import com.mardous.booming.ui.dialogs.playlists.DeletePlaylistDialog
import com.mardous.booming.ui.dialogs.playlists.EditPlaylistDialog
import com.mardous.booming.ui.dialogs.songs.DeleteSongsDialog
import com.mardous.booming.ui.screen.library.LibraryViewModel
import com.mardous.booming.ui.screen.player.PlayerViewModel
import com.mardous.booming.ui.screen.tageditor.AlbumTagEditorActivity
import com.mardous.booming.ui.screen.tageditor.ArtistTagEditorActivity
import com.mardous.booming.ui.screen.tageditor.SongTagEditorActivity
import com.mardous.booming.util.Preferences
import com.mardous.booming.util.m3u.M3UWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.viewmodel.ext.android.getActivityViewModel

fun Song.onSongMenu(
    fragment: Fragment,
    menuItem: MenuItem
): Boolean {
    if (id == -1L) {
        return false
    }
    return when (menuItem.itemId) {
        R.id.action_play_next -> {
            val playerViewModel = fragment.getActivityViewModel<PlayerViewModel>()
            playerViewModel.queueNext(this)
            fragment.showToast(R.string.added_title_to_playing_queue)
            true
        }

        R.id.action_add_to_playing_queue -> {
            val playerViewModel = fragment.getActivityViewModel<PlayerViewModel>()
            playerViewModel.enqueue(this)
            fragment.showToast(R.string.added_title_to_playing_queue)
            true
        }

        R.id.action_add_to_playlist -> {
            AddToPlaylistDialog.create(this)
                .show(fragment.childFragmentManager, "ADD_PLAYLIST")
            true
        }

        R.id.menu_go_to -> {
            showGoToMenu(fragment)
        }

        R.id.action_share -> {
            fragment.startActivity(
                fragment.requireContext()
                    .getShareSongIntent(this)
                    .toChooser(fragment.getString(R.string.action_share))
            )
            true
        }

        R.id.action_details -> {
            fragment.findActivityNavController(R.id.fragment_container)
                .navigate(R.id.nav_song_details, songDetailArgs(this))
            true
        }

        R.id.action_tag_editor -> {
            val tagEditorIntent =
                Intent(fragment.requireContext(), SongTagEditorActivity::class.java)
            tagEditorIntent.putExtra(AbsTagEditorActivity.EXTRA_TARGET, EditTarget.song(this))
            fragment.startActivity(tagEditorIntent)
            true
        }

        R.id.action_delete_from_device -> {
            DeleteSongsDialog.create(this).show(fragment.childFragmentManager, "DELETE_SONGS")
            true
        }

        else -> false
    }
}

/**
 * One-tap Go To menu for a song: artist rows (alias-resolved splits,
 * ignored artists excluded), then Album and Genre rows, then Close.
 * Opened directly when "Go to" is tapped - no submenu in between.
 */
fun Song.showGoToMenu(fragment: Fragment): Boolean {
    if (id == -1L) return false
    val names = gotoArtistNames()
    val navController = fragment.findActivityNavController(R.id.fragment_container)
    val libraryViewModel = fragment.getActivityViewModel<LibraryViewModel>()
    GoToMenuDialog(
        artistNames = names,
        showAlbumRow = albumName.isNotBlank(),
        showGenreRow = true,
        onArtistSelected = { chosen ->
            navController.navigate(R.id.nav_artist_detail, artistDetailArgs(-1, chosen))
        },
        onAlbumSelected = {
            navController.navigate(R.id.nav_album_detail, albumDetailArgs(albumId))
        },
        onGenreSelected = {
            libraryViewModel.genreBySong(this).observe(fragment.viewLifecycleOwner) { genre ->
                navController.navigate(R.id.nav_genre_detail, genreDetailArgs(genre))
            }
        }
    ).show(fragment.childFragmentManager, "GO_TO_MENU")
    return true
}

fun List<Song>.onSongsMenu(fragment: Fragment, menuItem: MenuItem, queueName: String? = null): Boolean {
    if (isEmpty()) {
        return false
    }
    return when (menuItem.itemId) {
        R.id.action_play -> {
            val playerViewModel = fragment.getActivityViewModel<PlayerViewModel>()
            playerViewModel.openQueue(this, shuffleMode = OpenShuffleMode.Off, queueName = queueName)
            true
        }

        R.id.action_shuffle_play -> {
            val playerViewModel = fragment.getActivityViewModel<PlayerViewModel>()
            playerViewModel.openAndShuffleQueue(this, queueName)
            true
        }

        R.id.action_play_next -> {
            val playerViewModel = fragment.getActivityViewModel<PlayerViewModel>()
            playerViewModel.queueNext(this)
            if (size == 1) {
                fragment.showToast(R.string.added_title_to_playing_queue)
            } else {
                fragment.showToast(fragment.getString(R.string.added_x_titles_to_playing_queue, size))
            }
            true
        }

        R.id.action_add_to_playing_queue -> {
            val playerViewModel = fragment.getActivityViewModel<PlayerViewModel>()
            playerViewModel.enqueue(this)
            if (size == 1) {
                fragment.showToast(R.string.added_title_to_playing_queue)
            } else {
                fragment.showToast(fragment.getString(R.string.added_x_titles_to_playing_queue, size))
            }
            true
        }

        R.id.action_add_to_playlist -> {
            AddToPlaylistDialog.create(this)
                .show(fragment.childFragmentManager, "ADD_PLAYLIST")
            true
        }

        R.id.action_share -> {
            fragment.startActivity(
                fragment.requireContext()
                    .getShareSongsIntent(this)
                    .toChooser(fragment.getString(R.string.action_share))
            )
            true
        }

        R.id.action_delete_from_device -> {
            DeleteSongsDialog.create(this).show(fragment.childFragmentManager, "DELETE_SONGS")
            true
        }

        R.id.action_move_to_folder -> {
            MoveSongsDialog.show(fragment, map { it to null })
            true
        }

        else -> false
    }
}

fun Album.onAlbumMenu(fragment: Fragment, menuItem: MenuItem): Boolean {
    return when (menuItem.itemId) {
        R.id.action_not_album -> listOf(this).onAlbumsMenu(fragment, menuItem)

        R.id.action_go_to_artist -> {
            fragment.findActivityNavController(R.id.fragment_container)
                .navigate(R.id.nav_artist_detail, artistDetailArgs(this))
            true
        }

        R.id.action_tag_editor -> {
            val tagEditorIntent =
                Intent(fragment.requireContext(), AlbumTagEditorActivity::class.java)
            tagEditorIntent.putExtra(AbsTagEditorActivity.EXTRA_TARGET, EditTarget.album(this))
            fragment.startActivity(tagEditorIntent)
            true
        }

        else -> sortedSongs.onSongsMenu(fragment, menuItem, name)
    }
}

fun List<Album>.onAlbumsMenu(fragment: Fragment, menuItem: MenuItem): Boolean {
    if (menuItem.itemId == R.id.action_not_album) {
        Preferences.addIgnoredAlbums(this)
        fragment.getActivityViewModel<LibraryViewModel>().forceReload(ReloadType.Albums)
        fragment.showToast(
            if (size == 1) fragment.getString(R.string.ignored_album_toast, first().name)
            else fragment.getString(R.string.ignored_albums_toast, size)
        )
        return true
    }
    fragment.lifecycleScope.launch(Dispatchers.IO) {
        val songs = flatMap { it.sortedSongs }
        withContext(Dispatchers.Main) {
            songs.onSongsMenu(fragment, menuItem)
        }
    }
    return true
}

fun Artist.onArtistMenu(fragment: Fragment, menuItem: MenuItem): Boolean {
    return when (menuItem.itemId) {
        R.id.action_not_artist -> listOf(this).onArtistsMenu(fragment, menuItem)

        R.id.action_tag_editor -> {
            val tagEditorIntent = Intent(fragment.requireContext(), ArtistTagEditorActivity::class.java)
            tagEditorIntent.putExtra(AbsTagEditorActivity.EXTRA_TARGET, EditTarget.artist(this))
            fragment.startActivity(tagEditorIntent)
            true
        }

        else -> sortedSongs.onSongsMenu(fragment, menuItem, displayName())
    }
}

fun List<Artist>.onArtistsMenu(fragment: Fragment, menuItem: MenuItem): Boolean {
    if (menuItem.itemId == R.id.action_not_artist) {
        Preferences.addIgnoredArtists(map { it.name })
        fragment.getActivityViewModel<LibraryViewModel>().forceReload(ReloadType.Artists)
        fragment.showToast(
            if (size == 1) fragment.getString(R.string.ignored_artist_toast, first().name)
            else fragment.getString(R.string.ignored_artists_toast, size)
        )
        return true
    }
    if (menuItem.itemId == R.id.action_merge_artists) {
        val names = map { it.name }.distinct()
        if (names.size < 2) return true
        MergeArtistsDialog(names) { canonical ->
            for (name in names) {
                if (!name.equals(canonical, ignoreCase = true)) Preferences.addArtistAlias(name, canonical)
            }
            fragment.getActivityViewModel<LibraryViewModel>().forceReload(ReloadType.Artists)
            fragment.showToast(fragment.getString(R.string.artists_merged_toast, canonical))
        }.show(fragment.childFragmentManager, "MERGE_ARTISTS")
        return true
    }
    fragment.lifecycleScope.launch(Dispatchers.IO) {
        val songs = flatMap { it.sortedSongs }
        withContext(Dispatchers.Main) {
            songs.onSongsMenu(fragment, menuItem)
        }
    }
    return true
}

fun PlaylistWithSongs.onPlaylistMenu(fragment: Fragment, menuItem: MenuItem): Boolean {
    if (this == PlaylistWithSongs.Empty)
        return false

    when (menuItem.itemId) {
        // R.id.action_rename_playlist removed as obsolete

        R.id.action_edit_playlist -> {
            EditPlaylistDialog.create(playlistEntity)
                .show(fragment.childFragmentManager, "EDIT_PLAYLIST")
            return true
        }

        R.id.action_delete_playlist -> {
            DeletePlaylistDialog.create(this).show(fragment.childFragmentManager, "DELETE_PLAYLIST")
            return true
        }

        R.id.action_export_playlist -> {
            fragment.lifecycleScope.launch {
                M3UWriter.export(fragment.requireContext(), this@onPlaylistMenu)
            }
            return true
        }
    }
    return songs.toSongs().onSongsMenu(fragment, menuItem, playlistEntity.playlistName)
}

fun List<PlaylistWithSongs>.onPlaylistsMenu(fragment: Fragment, menuItem: MenuItem): Boolean {
    when (menuItem.itemId) {
        R.id.action_delete_playlist -> {
            DeletePlaylistDialog.create(this)
                .show(fragment.childFragmentManager, "DELETE_PLAYLISTS")
            return true
        }

        R.id.action_export_playlist -> {
            if (this.size == 1) {
                fragment.lifecycleScope.launch {
                    M3UWriter.export(fragment.requireContext(), first())
                }
            } else {
                fragment.lifecycleScope.launch {
                    M3UWriter.export(fragment.requireContext(), this@onPlaylistsMenu)
                }
            }
            return true
        }
    }
    return flatMap { it.songs.toSongs() }.onSongsMenu(fragment, menuItem)
}

