package com.mardous.booming.ui.dialogs.library

import android.app.Activity
import android.app.Dialog
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mardous.booming.R
import com.mardous.booming.data.model.Song
import com.mardous.booming.databinding.DialogRenameBinding
import com.mardous.booming.extensions.EXTRA_SONGS
import com.mardous.booming.extensions.extraNotNull
import com.mardous.booming.extensions.hasR
import com.mardous.booming.extensions.plurals
import com.mardous.booming.extensions.resources.showAccent
import com.mardous.booming.extensions.showToast
import com.mardous.booming.extensions.withArgs
import com.mardous.booming.ui.screen.library.LibraryViewModel
import com.mardous.booming.ui.screen.library.ReloadType
import com.mardous.booming.util.SongMover
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.viewmodel.ext.android.activityViewModel
import java.io.File

/** Chooses a folder for songs, and moves them there. */
class MoveSongsDialog : FolderChooserDialog() {

    private val libraryViewModel: LibraryViewModel by activityViewModel()
    private val songs: List<Song> by extraNotNull(EXTRA_SONGS)

    /** For each song, the folders it keeps around it: it was chosen along with them. */
    private val keptFolders: List<String> by extraNotNull(EXTRA_FOLDERS)

    override val positiveText = R.string.action_move_here
    override val neutralText = R.string.new_folder

    private var moves: List<Pair<Song, File>> = emptyList()

    private val askToWrite = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK) move()
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        initialPath = File(songs.first().data).parent ?: initialPath
        return super.onCreateDialog(savedInstanceState)
    }

    override fun onNeutralClick(folder: File) {
        val input = DialogRenameBinding.inflate(layoutInflater)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.new_folder)
            .setView(input.root)
            .setPositiveButton(R.string.action_move_here) { _, _ ->
                val name = input.name.text.toString().replace(Regex("[/\\\\:*?\"<>|]"), " ").trim().trimStart('.')
                // It is made when something is moved into it.
                if (name.isNotEmpty()) onFolderChosen(File(folder, name))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .showAccent()
    }

    override fun onFolderChosen(folder: File) {
        if (!SongMover.isAllowed(folder)) {
            showToast(getString(R.string.move_folder_not_allowed, SongMover.FOLDERS.joinToString()))
            return
        }
        if (songs.none { SongMover.isSameStorage(it, folder) }) {
            showToast(R.string.move_other_storage)
            return
        }
        moves = songs.zip(keptFolders) { song, kept -> song to if (kept.isEmpty()) folder else File(folder, kept) }
            .filter { (song, target) -> SongMover.isSameStorage(song, folder) && File(song.data).parentFile != target }
        if (moves.isEmpty()) {
            dismiss()
            return
        }
        if (hasR()) {
            val request = MediaStore.createWriteRequest(requireContext().contentResolver, moves.map { it.first.uri })
            askToWrite.launch(IntentSenderRequest.Builder(request.intentSender).build())
        } else {
            move()
        }
    }

    private fun move() {
        val context = requireContext().applicationContext
        lifecycleScope.launch {
            val moved = withContext(Dispatchers.IO) { SongMover.move(context, moves) }
            showToast(
                if (moved == moves.size) plurals(R.plurals.moved_songs, moved)
                else getString(R.string.moved_x_of_y_songs, moved, moves.size)
            )
            libraryViewModel.forceReload(ReloadType.Folders)
            libraryViewModel.forceReload(ReloadType.Songs)
            dismiss()
        }
    }

    companion object {
        private const val EXTRA_FOLDERS = "extra_folders"

        /** [chosen] is the folder that was selected with the song in it, or null for a song on its own. */
        fun show(fragment: Fragment, songs: List<Pair<Song, File?>>) {
            if (songs.isEmpty()) return
            val kept = songs.map { (song, chosen) ->
                chosen?.parentFile?.let { File(song.data).parentFile?.relativeToOrNull(it)?.path }.orEmpty()
            }
            MoveSongsDialog().withArgs {
                putParcelableArrayList(EXTRA_SONGS, ArrayList(songs.map { it.first }))
                putStringArrayList(EXTRA_FOLDERS, ArrayList(kept))
            }.show(fragment.childFragmentManager, "MOVE_SONGS")
        }
    }
}
