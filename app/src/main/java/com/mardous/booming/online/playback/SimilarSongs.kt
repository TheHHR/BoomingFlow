package com.mardous.booming.online.playback

import com.mardous.booming.data.model.Song
import com.mardous.booming.online.data.innertube.InnerTubeClient
import com.mardous.booming.online.data.innertube.InnerTubeParser
import com.mardous.booming.online.data.innertube.OnlineSong
import com.mardous.booming.online.data.innertube.YouTubeMusic
import com.mardous.booming.online.data.sourcepool.TrackMatching
import com.mardous.booming.online.data.spotify.SpotifyClient
import com.mardous.booming.online.data.spotify.thumbnailUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

private val youTubeId = Regex("[A-Za-z0-9_-]{11}")

/** Songs that go well after [song], the best first. Without a connection it throws. */
suspend fun similarSongs(song: Song): List<OnlineSong> = withContext(Dispatchers.IO) {
    // A song of the phone, and one of Spotify that was downloaded, has no id of YouTube.
    val videoId = song.data.removePrefix(ONLINE_MEDIA_ID_PREFIX).takeIf { song.isOnline && youTubeId.matches(it) }
        ?: YouTubeMusic.findSong(song.title, listOf(song.artistName), song.duration)?.videoId
        ?: return@withContext emptyList()
    // YouTube Music answers with the song alone in countries it does not serve. The regular YouTube does not.
    val songs = YouTubeMusic.startRadio(videoId).getOrNull().orEmpty().takeIf { it.size > 1 }
        ?: InnerTubeParser.parseMix(InnerTubeClient.nextYoutubeWeb(videoId, playlistId = "RD$videoId"))
    songs.filter { it.videoId != videoId && it.durationMs in MIN_SONG_MS..MAX_SONG_MS }
}

/** With the covers and names of Spotify, where it knows the song: the picture of a video is no cover. */
suspend fun List<OnlineSong>.withCovers(): List<OnlineSong> = coroutineScope {
    map { song ->
        async(Dispatchers.IO) {
            if (!song.isVideo) return@async song
            val track = SpotifyClient.searchTracks("${song.artist} ${song.title}", limit = 1).firstOrNull()
                ?.takeIf { found ->
                    // A video is often longer than the song, so the length says nothing.
                    TrackMatching.scoreVideo(
                        found.name, found.artists.map { it.name }, null, "${song.artist} - ${song.title}", song.artist, song.durationMs
                    ) > 0
                }
            if (track == null) song else song.copy(
                title = track.name,
                artist = track.artists.joinToString { it.name },
                albumName = track.album?.name,
                thumbnailUrl = track.thumbnailUrl() ?: song.thumbnailUrl
            )
        }
    }.awaitAll()
}

/** Anything longer is a concert or a compilation. */
private const val MAX_SONG_MS = 12 * 60_000L
private const val MIN_SONG_MS = 45_000L

private val extras = Regex(
    """\s*[(\[][^)\]]*\b(official|video|audio|lyrics?|letra|visuali[sz]er|hd|4k|clip|mv)\b[^)\]]*[)\]]""",
    RegexOption.IGNORE_CASE
)

/** "Artist - Title (Official Video)" by [channel], as artist and title. */
fun songOfVideo(title: String, channel: String): Pair<String, String> {
    val clean = title.replace(extras, "").trim()
    val parts = clean.split(" - ", " \u2013 ", limit = 2)
    return if (parts.size == 2 && parts.all { it.isNotBlank() }) parts[0].trim() to parts[1].trim()
    else channel.removeSuffix(" - Topic") to clean.ifEmpty { title }
}
