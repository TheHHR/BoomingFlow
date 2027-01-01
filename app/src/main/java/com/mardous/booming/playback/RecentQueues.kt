package com.mardous.booming.playback

import com.mardous.booming.online.spotify.localSong
import com.mardous.booming.online.data.spotify.SpotifySimpleAlbum
import com.mardous.booming.online.data.spotify.SpotifySimpleArtist
import com.mardous.booming.online.data.spotify.SpotifyTrack
import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import android.util.Log
import com.mardous.booming.data.model.Song
import com.mardous.booming.data.model.UnindexedSong
import com.mardous.booming.data.repository.Repository
import com.mardous.booming.online.playback.isOnline
import com.mardous.booming.online.spotify.toSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileNotFoundException

/** Extra of the first item of a list: the name of the queue the list becomes. */
const val QUEUE_NAME = "queue_name"

/** The queue of all songs. It is always there, so it is not kept with the recent ones. */
const val ALL_SONGS_QUEUE = ""

/** A song of a saved queue. A song of the phone is only its [id]; a streamed one carries what is shown of it. */
@Serializable
data class SavedSong(
    val id: String,
    val uri: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val duration: Long = 0
)

/**
 * A list that was played, and the song and position it was left at.
 *
 * Songs of Spotify are looked up on YouTube as the queue gets to them; the ones that were not yet
 * are [before] and [after] the [songs].
 */
@Serializable
data class SavedQueue(
    val name: String,
    val songs: List<SavedSong>,
    val index: Int = 0,
    val positionMs: Long = 0,
    val before: List<SpotifyTrack> = emptyList(),
    val after: List<SpotifyTrack> = emptyList(),
    /** What the listener calls it. The [name] stays, as it is how the player knows its queue. */
    val title: String? = null
) {
    val shownName: String get() = title ?: name
    val isComplete: Boolean get() = before.isEmpty() && after.isEmpty()
}

/** [active] is the name of the queue in the player; null when what plays has no name. */
@Serializable
data class SavedQueues(
    val active: String? = null,
    val queues: List<SavedQueue> = emptyList()
) {
    /** [name] now plays: a queue that is known moves to the front. */
    fun activate(name: String?) = copy(active = name, queues = queues.sortedByDescending { it.name == name })

    /** Writes [queue] over the one of the same name, or puts it in front. */
    fun put(queue: SavedQueue): SavedQueues {
        val known = queues.any { it.name == queue.name }
        val title = queue.title ?: queues.firstOrNull { it.name == queue.name }?.title
        return copy(
            queues = if (known) queues.map { if (it.name == queue.name) queue.copy(title = title) else it }
            else (listOf(queue) + queues).take(MAX_QUEUES)
        )
    }

    fun place(name: String, index: Int, positionMs: Long) = copy(
        queues = queues.map { if (it.name == name) it.copy(index = index, positionMs = positionMs) else it }
    )

    fun rest(name: String, before: List<SpotifyTrack>, after: List<SpotifyTrack>) = copy(
        queues = queues.map { if (it.name == name) it.copy(before = before, after = after) else it }
    )

    /** What is in the player now, which leaves alone what is still to come. Nothing is no queue. */
    fun saveActive(songs: List<SavedSong>, index: Int, positionMs: Long): SavedQueues = when {
        songs.isEmpty() -> copy(active = null)
        active.isNullOrEmpty() -> this
        else -> put(
            (queues.firstOrNull { it.name == active } ?: SavedQueue(active, songs))
                .copy(songs = songs, index = index, positionMs = positionMs)
        )
    }

    fun rename(name: String, title: String) = copy(
        queues = queues.map { if (it.name == name) it.copy(title = title.trim().takeIf { new -> new.isNotEmpty() && new != name }) else it }
    )

    fun remove(name: String) = copy(
        active = active.takeIf { it != name },
        queues = queues.filterNot { it.name == name }
    )

    companion object {
        const val MAX_QUEUES = 20
    }
}

/**
 * The lists that were played, the newest first. Each keeps the place it was left at, so that
 * going back to one continues there.
 *
 * shortcut: a queue is known by its name alone, so two albums of one name share a queue;
 * key it by its source as well if that is ever in the way.
 */
class RecentQueues(context: Context, private val repository: Repository) {

    private val file = AtomicFile(File(context.filesDir, "recent_queues.json"))
    private val json = Json { ignoreUnknownKeys = true }

    // One write at a time, and none before the file was read.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val _state = MutableStateFlow(SavedQueues())
    val state: StateFlow<SavedQueues> = _state.asStateFlow()

    private val loading = scope.launch {
        try {
            _state.value = json.decodeFromString(file.readFully().decodeToString())
        } catch (_: FileNotFoundException) {
            // Nothing was played yet.
        } catch (e: Exception) {
            Log.e(TAG, "The saved queues cannot be read", e)
        }
    }

    private fun change(block: (SavedQueues) -> SavedQueues) {
        scope.launch {
            val changed = block(_state.value)
            if (changed == _state.value) return@launch
            _state.value = changed
            var stream: java.io.FileOutputStream? = null
            try {
                stream = file.startWrite()
                stream.write(json.encodeToString(changed).encodeToByteArray())
                file.finishWrite(stream)
            } catch (e: Exception) {
                Log.e(TAG, "The queues cannot be saved", e)
                file.failWrite(stream)
            }
        }
    }

    fun activate(name: String?) = change { it.activate(name) }

    /** Saves [songs] as the queue that plays now. A queue without a name is not kept. */
    fun saveActive(songs: List<Song>, index: Int, positionMs: Long) =
        change { state -> state.saveActive(songs.map { it.saved() }, index, positionMs) }

    /** A list of Spotify of which only [first] was looked up. */
    fun start(name: String, first: Song, before: List<SpotifyTrack>, after: List<SpotifyTrack>) =
        change { it.put(SavedQueue(name, listOf(first.saved()), before = before.slim(), after = after.slim())) }

    fun saveRest(name: String, before: List<SpotifyTrack>, after: List<SpotifyTrack>) =
        change { it.rest(name, before.slim(), after.slim()) }

    /** Only what it takes to look a song up and to show it: this is written with every change. */
    private fun List<SpotifyTrack>.slim() = map { track ->
        SpotifyTrack(
            id = track.id,
            name = track.name,
            artists = track.artists.map { SpotifySimpleArtist(name = it.name) },
            album = track.album?.let { SpotifySimpleAlbum(id = it.id, name = it.name, images = it.images.take(1)) },
            durationMs = track.durationMs
        )
    }

    fun savePlace(index: Int, positionMs: Long) = change { state ->
        state.active?.let { state.place(it, index, positionMs) } ?: state
    }

    fun remove(name: String) = change { it.remove(name) }

    fun rename(name: String, title: String) = change { it.rename(name, title) }

    /** Forgets all of them. What plays goes on, as a queue without a name. */
    fun clear() = change { SavedQueues() }

    /** The songs of [queue] that still exist, and where in them it was left. */
    suspend fun songsOf(queue: SavedQueue): Pair<List<Song>, Int> = withContext(Dispatchers.IO) {
        queue.songs.forEach { song -> song.online()?.let { repository.registerOnlineSong(song.id, it) } }
        val items = queue.songs.map { buildPlayableMediaItem(it.id) }
        val (songs, missing) = repository.songsByMediaItems(items, ignoreBlacklist = true)
        val missingIds = missing.mapTo(HashSet()) { it.mediaId }
        val gone = queue.songs.take(queue.index).count { it.id in missingIds }
        songs to (queue.index - gone).coerceIn(0, maxOf(songs.lastIndex, 0))
    }

    /** All of [queue], with those that were not looked up yet. */
    suspend fun allSongsOf(queue: SavedQueue): List<Song> =
        queue.before.map { it.localSong() ?: it.toSong() } + songsOf(queue).first +
            queue.after.map { it.localSong() ?: it.toSong() }

    /** The queue that was playing when the app was closed. */
    suspend fun lastActive(): SavedQueue? {
        loading.join()
        return _state.value.let { state -> state.queues.firstOrNull { it.name == state.active } }
    }

    private fun Song.saved() =
        if (isOnline) SavedSong(data, uri.toString(), title, artistName, albumName, duration)
        else SavedSong(id.toString())

    private fun SavedSong.online() = uri?.let {
        UnindexedSong(
            uri = Uri.parse(it),
            id = id.removePrefix("yt:").hashCode().toLong(),
            data = id,
            title = title,
            size = 0,
            duration = duration,
            albumName = album,
            artistName = artist
        )
    }

    companion object {
        private const val TAG = "RecentQueues"
    }
}
