package com.mardous.booming.data.local

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import android.util.Log
import com.kyant.taglib.TagLib
import com.mardous.booming.data.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tells albums from folders. Where a file names no album, Android puts the name of its folder, and only
 * the file itself can say which of the two it is. Each is read once, in the background, and what was
 * found is kept until the file changes.
 */
object AlbumTags : KoinComponent {

    private class Entry(val modified: Long, val isMissing: Boolean)
    private class Question(val modified: Long, val uri: Uri)

    /** Called when songs turned out to have no album, which until then had one. */
    @Volatile
    var onChanged: () -> Unit = {}

    private val questions = ConcurrentHashMap<Long, Question>()
    private val isReading = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val file by lazy { AtomicFile(File(get<Context>().filesDir, "album_tags")) }

    private val known: ConcurrentHashMap<Long, Entry> by lazy {
        val entries = ConcurrentHashMap<Long, Entry>()
        runCatching {
            if (file.baseFile.exists()) DataInputStream(file.openRead().buffered()).use { input ->
                repeat(input.readInt()) { entries[input.readLong()] = Entry(input.readLong(), input.readBoolean()) }
            }
        }.onFailure { Log.w(TAG, "What is known of the albums cannot be read", it) }
        entries
    }

    /** Whether the album that is given for a file may be that of its folder. */
    internal fun isNamedAfterFolder(path: String, album: String): Boolean =
        album == path.substringBeforeLast('/', "").substringAfterLast('/')

    /** Whether this song has no album. One that was not read yet has the one that it says, for now. */
    fun isMissing(song: Song): Boolean {
        if (song.albumName.isBlank() || song.albumName == UNKNOWN) return true
        if (song.id <= 0 || !isNamedAfterFolder(song.data, song.albumName)) return false
        known[song.id]?.takeIf { it.modified == song.rawDateModified }?.let { return it.isMissing }
        questions[song.id] = Question(song.rawDateModified, song.uri)
        read()
        return false
    }

    private fun read() {
        if (!isReading.compareAndSet(false, true)) return
        scope.launch {
            try {
                // A whole library asks at once: what it is for goes first.
                delay(1_000)
                var hasNews = false
                while (questions.isNotEmpty()) {
                    val asked = questions.toMap()
                    coroutineScope {
                        asked.entries.chunked(maxOf(1, asked.size / READERS + 1)).map { part ->
                            async {
                                for ((id, question) in part) {
                                    val isMissing = hasNoAlbum(question.uri)
                                    if (isMissing) hasNews = true
                                    known[id] = Entry(question.modified, isMissing)
                                    questions.remove(id, question)
                                }
                            }
                        }.awaitAll()
                    }
                }
                save()
                if (hasNews) onChanged()
            } finally {
                isReading.set(false)
                // One that came in just now would otherwise wait for the next.
                if (questions.isNotEmpty()) read()
            }
        }
    }

    /** A file that cannot be read keeps the album it has. */
    private fun hasNoAlbum(uri: Uri): Boolean = try {
        get<Context>().contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
            TagLib.getMetadata(descriptor.dup().detachFd(), readPictures = false)?.propertyMap
                ?.let { tags -> tags["ALBUM"].orEmpty().all { it.isBlank() } }
        } ?: false
    } catch (e: Exception) {
        Log.w(TAG, "No tags can be read from $uri", e)
        false
    }

    private fun save() {
        val output = runCatching { file.startWrite() }.getOrElse { return }
        try {
            val data = DataOutputStream(output.buffered())
            val entries = known.toMap()
            data.writeInt(entries.size)
            entries.forEach { (id, entry) ->
                data.writeLong(id)
                data.writeLong(entry.modified)
                data.writeBoolean(entry.isMissing)
            }
            data.flush()
            file.finishWrite(output)
        } catch (e: Exception) {
            Log.w(TAG, "What is known of the albums cannot be kept", e)
            file.failWrite(output)
        }
    }

    private const val TAG = "AlbumTags"
    private const val UNKNOWN = "<unknown>"
    private const val READERS = 3
}

/** This song without the album that is none. By itself, as what has no album does not belong together. */
fun Song.withoutFolderAsAlbum(): Song = if (AlbumTags.isMissing(this)) copy(albumId = -(id + 10), albumName = "") else this
