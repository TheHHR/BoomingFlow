package com.mardous.booming.util

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import com.mardous.booming.data.model.Song
import com.mardous.booming.extensions.hasR
import java.io.File

/** Moves the files of songs. They stay the same songs to the system, so playlists and queues keep them. */
object SongMover {

    private const val TAG = "SongMover"

    /** Where Android lets an app put audio. Anything can go into the last two, but not as audio. */
    private val AUDIO_FOLDERS = buildList {
        addAll(listOf("Music", "Podcasts", "Audiobooks", "Ringtones", "Alarms", "Notifications"))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add("Recordings")
    }
    private val FILE_FOLDERS = listOf("Download", "Documents")
    val FOLDERS: List<String> = AUDIO_FOLDERS + FILE_FOLDERS

    private fun volumeOf(file: File): File? = StorageUtil.storageVolumes.map { it.file }
        .firstOrNull { file == it || file.path.startsWith(it.path + "/") }

    /** Whether songs may be put into [folder]. */
    fun isAllowed(folder: File): Boolean {
        val volume = volumeOf(folder) ?: return false
        if (!hasR()) return folder.canWrite() || folder.parentFile?.canWrite() == true
        return FOLDERS.any { it.equals(folder.relativeTo(volume).path.substringBefore('/'), ignoreCase = true) }
    }

    fun isSameStorage(song: Song, folder: File): Boolean = volumeOf(File(song.data)).let { it != null && it == volumeOf(folder) }

    /**
     * Moves each of [songs] into the folder given for it, and returns how many were. On Android 11 and
     * later, the user must have allowed to write them.
     */
    fun move(context: Context, songs: List<Pair<Song, File>>): Int = songs.count { (song, folder) ->
        val file = File(song.data)
        if (file.parentFile == folder) return@count false
        try {
            if (hasR()) moveEntry(context, song, folder) else moveFile(context, song, file, folder)
        } catch (e: Exception) {
            Log.e(TAG, "Cannot move ${song.data} to $folder", e)
            false
        }
    }

    private fun moveEntry(context: Context, song: Song, folder: File): Boolean {
        val volume = volumeOf(folder) ?: return false
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder.relativeTo(volume).path + "/")
        }
        return try {
            // Of this address, and no other of the song, the user was asked.
            context.contentResolver.update(song.uri, values, null, null) > 0
        } catch (_: IllegalArgumentException) {
            // Not a folder for audio. As a file it may go there, and the system keeps its entry.
            renameTo(File(song.data), folder) != null
        }
    }

    private fun moveFile(context: Context, song: Song, file: File, folder: File): Boolean {
        val target = renameTo(file, folder) ?: return false
        val values = ContentValues().apply { put(MediaStore.MediaColumns.DATA, target.path) }
        context.contentResolver.update(song.uri, values, null, null)
        MediaScannerConnection.scanFile(context, arrayOf(target.path), null, null)
        return true
    }

    /** Never over a file that is there already. */
    private fun renameTo(file: File, folder: File): File? {
        if (!folder.isDirectory && !folder.mkdirs()) return null
        val target = generateSequence(0) { it + 1 }
            .map { File(folder, if (it == 0) file.name else "${file.nameWithoutExtension} ($it).${file.extension}") }
            .first { !it.exists() }
        return target.takeIf { file.renameTo(it) }
    }
}
