package com.mardous.booming.online.spotify

import com.mardous.booming.online.playback.onlineMediaId
import com.mardous.booming.core.Connectivity
import org.koin.core.context.GlobalContext
import com.mardous.booming.data.repository.Repository
import android.net.Uri
import com.mardous.booming.data.model.Song
import com.mardous.booming.data.model.UnindexedSong
import com.mardous.booming.online.data.innertube.SearchFilter
import com.mardous.booming.online.data.innertube.SearchItem
import com.mardous.booming.online.data.innertube.YouTubeMusic
import com.mardous.booming.online.data.spotify.SpotifyTrack
import com.mardous.booming.online.data.spotify.buildSearchQuery
import com.mardous.booming.online.data.spotify.thumbnailUrl
import com.mardous.booming.online.download.DownloadRegistry
import com.mardous.booming.online.playback.OnlineQueueItem
import com.mardous.booming.online.playback.buildOnlineQueueItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

private val spotifyResolutionCache = ConcurrentHashMap<String, OnlineQueueItem>()

/** YouTube video id -> Spotify track id, recorded while resolving for playback. */
private val videoIdToTrackId = ConcurrentHashMap<String, String>()

fun spotifyTrackIdFor(videoId: String): String? = videoIdToTrackId[videoId]

/** Records that [spotifyTrackId] backs [videoId] so later downloads register both keys. */
fun rememberVideoIdMapping(videoId: String, spotifyTrackId: String) {
    if (spotifyTrackId.isNotBlank()) {
        videoIdToTrackId[videoId] = spotifyTrackId
    }
}

/** As it is kept in playlists and selections: it is looked up when it plays. */
fun SpotifyTrack.toSong(): Song = UnindexedSong(
    uri = Uri.parse("https://open.spotify.com"),
    id = id.hashCode().toLong(),
    data = "yt:$id",
    title = name,
    size = 0,
    duration = durationMs.toLong(),
    albumName = album?.name.orEmpty(),
    artistName = artists.joinToString { it.name }
)

/** The song of the phone that this track is, if it still is there. */
suspend fun SpotifyTrack.localSong(): Song? = localSongId?.let { id ->
    withContext(Dispatchers.IO) {
        GlobalContext.get().get<Repository>().songById(id).takeIf { it != Song.emptySong }
    }
}

/** The song of the phone that is this one, if there is any. */
private suspend fun SpotifyTrack.songOnPhone(): Song? = withContext(Dispatchers.Default) {
    val (tracks, songs) = LocalMatch.mergeLibrary(
        listOf(this@songOnPhone), GlobalContext.get().get<Repository>().songsByArtist()
    )
    songs[tracks.single().id]
}

/** The video [videoId] does not play, so that what was found to be it has to be looked up anew. */
fun forgetResolved(videoId: String) {
    ResolvedTracks.forget(videoId)
    spotifyResolutionCache.entries.removeAll { it.value.song.data == onlineMediaId(videoId) }
}

suspend fun SpotifyTrack.resolveForPlayback(): OnlineQueueItem? {
    if (localSongId != null) return localSong()?.let { OnlineQueueItem(it.toMediaItem(), it) }
    val key = id.ifEmpty { buildSearchQuery() }

    // Offline-first: if this Spotify track has a downloaded local file,
    // build the queue item straight from it — no network involved. This
    // check must run BEFORE the resolution cache: a cached entry may be a
    // stale streaming item (https artwork + innertube uri) that would show
    // no cover and fail playback while offline.
    DownloadRegistry.spotifyTrackUri(id)?.let { uri ->
        val item = buildOnlineQueueItem(
            videoId = id,
            title = name,
            artist = artists.joinToString { it.name },
            album = album?.name,
            durationMs = durationMs.toLong(),
            thumbnailUrl = thumbnailUrl(),
            localUri = Uri.parse(uri)
        )
        spotifyResolutionCache[key] = item
        return item
    }

    // It may have come to the phone in another way.
    songOnPhone()?.let { return OnlineQueueItem(it.toMediaItem(), it) }

    val cached = spotifyResolutionCache[key]
    if (cached != null) {
        // A cached local item whose download was deleted is stale: re-resolve.
        val isLocal = cached.song.uri.scheme == "content"
        if (!isLocal) return cached
        // Local but no longer in the registry — fall through to a fresh resolve.
    }

    val match = ResolvedTracks[id]?.also { YouTubeMusic.setOtherVideos(it.id, it.others) } ?: run {
        if (!Connectivity.isOnline) return null
        YouTubeMusic.findSong(name, artists.map { it.name }, durationMs.toLong())
            ?.let { ResolvedTracks.Video(it.videoId, it.durationMs, it.thumbnailUrl, YouTubeMusic.otherVideosOf(it.videoId)) }
            ?.also { ResolvedTracks[id] = it }
    } ?: return null

    if (id.isNotBlank()) {
        rememberVideoIdMapping(match.id, id)
    }

    val item = buildOnlineQueueItem(
        videoId = match.id,
        // The names of Spotify: a video is called "Artist - Title (Official Video)".
        title = name,
        artist = artists.joinToString { it.name },
        album = album?.name,
        durationMs = match.durationMs,
        thumbnailUrl = thumbnailUrl() ?: match.thumbnailUrl
    )
    spotifyResolutionCache[key] = item
    return item
}

suspend fun List<SpotifyTrack>.resolveBatchForPlayback(limit: Int = 10): List<OnlineQueueItem> =
    withContext(Dispatchers.IO) {
        coroutineScope {
            take(limit).map { track -> async { track.resolveForPlayback() } }
                .awaitAll()
                .filterNotNull()
        }
    }
