package com.mardous.booming.online.spotify

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

/**
 * Which video a song of Spotify was found to be. It plays at once the next time, without a search on YouTube,
 * and without a network if it was streamed to its end before.
 */
internal object ResolvedTracks : KoinComponent {

    /** [others] are the next best ones, for when [id] does not play in this country. */
    data class Video(val id: String, val durationMs: Long, val thumbnailUrl: String?, val others: List<String>) {

        fun encode() = "$id|$durationMs|${others.joinToString(",")}|${thumbnailUrl.orEmpty()}"

        companion object {
            fun decode(text: String): Video? {
                val (id, duration, others, thumbnail) = text.split('|', limit = 4).takeIf { it.size == 4 } ?: return null
                return Video(id, duration.toLongOrNull() ?: 0, thumbnail.ifEmpty { null }, others.split(',').filter { it.isNotEmpty() })
            }
        }
    }

    private const val MAX_TRACKS = 5_000

    private val tracks: SharedPreferences by lazy {
        get<Context>().getSharedPreferences("resolved_tracks", Context.MODE_PRIVATE)
    }

    operator fun get(trackId: String): Video? {
        if (trackId.isBlank()) return null
        return tracks.getString(trackId, null)?.let(Video::decode)
    }

    operator fun set(trackId: String, video: Video) {
        if (trackId.isBlank()) return
        tracks.edit {
            // Any half of them: what is missed is searched again.
            if (tracks.all.size >= MAX_TRACKS) tracks.all.keys.take(MAX_TRACKS / 2).forEach(::remove)
            putString(trackId, video.encode())
        }
    }

    /** The video does not play: another one is to be found. */
    fun forget(videoId: String) = tracks.edit {
        tracks.all.forEach { (trackId, video) -> if ((video as? String)?.startsWith("$videoId|") == true) remove(trackId) }
    }
}
