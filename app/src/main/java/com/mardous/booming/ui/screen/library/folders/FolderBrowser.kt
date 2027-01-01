/*
 * Copyright (c) 2025 Christians Martínez Alvarado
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

package com.mardous.booming.ui.screen.library.folders

import androidx.lifecycle.lifecycleScope
import com.mardous.booming.ui.dialogs.library.MoveSongsDialog
import kotlinx.coroutines.launch
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import androidx.navigation.fragment.findNavController
import com.mardous.booming.R
import com.mardous.booming.core.model.action.isPresent
import com.mardous.booming.core.model.filesystem.FileSystemItem
import com.mardous.booming.core.model.filesystem.FileSystemQuery
import com.mardous.booming.core.sort.FileSortMode
import com.mardous.booming.data.model.Folder
import com.mardous.booming.data.model.Song
import com.mardous.booming.extensions.files.getCanonicalPathSafe
import com.mardous.booming.extensions.navigation.folderDetailArgs
import com.mardous.booming.extensions.showToast
import com.mardous.booming.ui.IFileCallback
import com.mardous.booming.ui.adapters.FileAdapter
import com.mardous.booming.ui.component.base.AbsMainActivityFragment
import com.mardous.booming.ui.component.menu.onSongMenu
import com.mardous.booming.ui.component.menu.onSongsMenu
import com.mardous.booming.ui.screen.library.ReloadType
import com.mardous.booming.util.Preferences
import java.io.File

/** The folders of the phone as a list: that of the Folders tab, and that in the Library tab. */
class FolderBrowser(private val fragment: AbsMainActivityFragment) : IFileCallback {

    var adapter: FileAdapter? = null
        private set

    private val sortMode: FileSortMode
        get() = if (isFlatView) FileSortMode.AllFolders else FileSortMode.AllFiles

    private val fileSystem: FileSystemQuery?
        get() = fragment.libraryViewModel.getFileSystem().value

    private val isFlatView: Boolean
        get() = fileSystem?.isFlatView == true

    fun createAdapter(): FileAdapter = FileAdapter(
        activity = fragment.requireActivity(),
        files = adapter?.files.orEmpty(),
        itemLayoutRes = R.layout.item_list,
        sortMode = sortMode,
        songClickBehavior = Preferences.songClickAction,
        playOptionAlwaysVisible = Preferences.playOptionAlwaysVisible,
        callback = this
    ).also { adapter = it }

    fun reload() {
        fragment.libraryViewModel.forceReload(ReloadType.Folders)
    }

    /** Goes to the folder above, if there is one. */
    fun goUp(): Boolean {
        val current = fileSystem?.takeIf { it.canGoUp } ?: return false
        fragment.libraryViewModel.navigateToPath(current.parentPath)
        return true
    }

    override fun fileClick(file: FileSystemItem) {
        when (file) {
            is Song -> {
                fragment.libraryViewModel.listSongsFromFiles(
                    song = file,
                    files = fileSystem?.getSortedChildren(FileSortMode.AllFiles)
                ).observe(fragment.viewLifecycleOwner) { (songs, position) ->
                    fragment.playerViewModel.openSongs(position, songs, Preferences.songClickAction, file.folderName())
                    if (adapter?.songClickBehavior?.isAbleToPlay == false) {
                        fragment.showToast(R.string.added_title_to_playing_queue)
                    }
                }
            }

            else -> {
                if (Preferences.hierarchyFolderView) {
                    fragment.libraryViewModel.navigateToPath(file.filePath)
                } else if (file is Folder) {
                    fragment.findNavController().navigate(R.id.nav_folder_detail, folderDetailArgs(file))
                }
            }
        }
    }

    private fun Song.folderName() = File(data).parentFile?.name

    override fun fileMenuItemClick(file: FileSystemItem, menuItem: MenuItem): Boolean {
        val recursiveActions = Preferences.recursiveFolderActions
        return when (file) {
            is Folder -> {
                when (menuItem.itemId) {
                    R.id.action_blacklist -> {
                        fragment.libraryViewModel.blacklistPath(File(file.filePath))
                    }

                    R.id.action_set_as_start_directory -> {
                        val startDirectory = File(file.filePath)
                        Preferences.startDirectory = startDirectory
                        fragment.showToast(fragment.getString(R.string.start_directory_set, startDirectory.name))
                    }

                    R.id.action_scan -> {
                        fragment.libraryViewModel.scanPaths(fragment.requireContext(), arrayOf(file.filePath))
                            .observe(fragment.viewLifecycleOwner) {
                                fragment.showToast(R.string.scan_finished)
                            }
                    }

                    R.id.action_equalizer -> {
                        fragment.findNavController().navigate(R.id.nav_equalizer)
                    }

                    else -> {
                        if (isFlatView) {
                            file.songs.onSongsMenu(fragment, menuItem, file.fileName)
                        } else {
                            val isRecursive = recursiveActions.isPresent(menuItem.itemId)
                            fragment.libraryViewModel.songs(
                                file.musicFiles,
                                includeFolders = isRecursive,
                                deepListing = isRecursive
                            ).observe(fragment.viewLifecycleOwner) {
                                it.onSongsMenu(fragment, menuItem, file.fileName)
                            }
                        }
                    }
                }
                true
            }

            is Song -> {
                when (menuItem.itemId) {
                    R.id.action_play -> {
                        fragment.libraryViewModel.listSongsFromFiles(
                            song = file,
                            files = fileSystem?.getSortedChildren(FileSortMode.AllFiles)
                        ).observe(fragment.viewLifecycleOwner) { (songs, position) ->
                            fragment.playerViewModel.openSongs(
                                position = position,
                                songs = songs,
                                behavior = Preferences.playOptionClickBehavior,
                                queueName = file.folderName()
                            )
                        }
                        true
                    }

                    else -> file.onSongMenu(fragment, menuItem)
                }
            }

            else -> false
        }
    }

    override fun filesMenuItemClick(selection: List<FileSystemItem>, menuItem: MenuItem): Boolean {
        if (menuItem.itemId == R.id.action_move_to_folder) {
            fragment.viewLifecycleOwner.lifecycleScope.launch {
                // A folder is moved as one: its songs keep the folders around them.
                MoveSongsDialog.show(fragment, selection.flatMap { file ->
                    when (file) {
                        is Song -> listOf(file to null)
                        is Folder -> fragment.libraryViewModel.songsIn(file).map { it to File(file.filePath) }
                        else -> emptyList()
                    }
                })
            }
            return true
        }
        if (isFlatView) {
            fragment.libraryViewModel.songs(selection).observe(fragment.viewLifecycleOwner) {
                it.onSongsMenu(fragment, menuItem)
            }
        } else {
            fragment.libraryViewModel.songs(
                selection,
                includeFolders = true,
                deepListing = Preferences.recursiveFolderActions.isPresent(menuItem.itemId)
            ).observe(fragment.viewLifecycleOwner) { songs ->
                songs.onSongsMenu(fragment, menuItem)
            }
        }
        return true
    }

    fun createMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.menu_folders, menu)
        menu.findItem(R.id.action_hierarchy_view)?.isChecked = Preferences.hierarchyFolderView
    }

    fun prepareMenu(menu: Menu) {
        sortMode.createMenu(menu)
    }

    /** Whether [item] was one of [createMenu]. */
    fun onMenuItemSelected(item: MenuItem): Boolean {
        if (sortMode.sortItemSelected(item)) {
            fragment.libraryViewModel.forceReload(ReloadType.Folders)
            return true
        }
        when (item.itemId) {
            R.id.action_hierarchy_view -> {
                val isChecked = !item.isChecked
                Preferences.hierarchyFolderView = isChecked
                item.isChecked = isChecked
                fragment.libraryViewModel.forceReload(ReloadType.Folders)
                return true
            }
            R.id.action_set_as_start_directory -> {
                fileSystem?.let { currentFileSystem ->
                    val currentPath = currentFileSystem.path
                    if (currentPath != null) {
                        val startDirectory = File(currentPath)
                        Preferences.startDirectory = startDirectory
                        fragment.showToast(fragment.getString(R.string.start_directory_set, currentFileSystem.name))
                    }
                }
                return true
            }
            R.id.action_go_to_start_directory -> {
                fragment.libraryViewModel.navigateToPath(Preferences.startDirectory.getCanonicalPathSafe())
                return true
            }
            else -> return false
        }
    }

    fun show(fileSystem: FileSystemQuery, menu: Menu) {
        menu.let {
            it.findItem(R.id.action_set_as_start_directory)?.isVisible =
                !fileSystem.isFlatView && !fileSystem.isStorageRoot
            it.findItem(R.id.action_go_to_start_directory)?.isVisible =
                !fileSystem.isFlatView
        }
        adapter?.submitList(fileSystem.getNavigableChildren(sortMode), sortMode)
    }

    fun clear() {
        adapter?.submitList(emptyList(), sortMode)
    }
}
