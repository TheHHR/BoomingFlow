@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.mardous.booming.online.playback

import com.mardous.booming.core.Connectivity
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.datasource.HttpDataSource
import androidx.media3.common.C
import com.mardous.booming.data.model.Song
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import com.mardous.booming.online.data.innertube.NewPipeStreamExtractor
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.mardous.booming.online.data.innertube.OnlineSong
import com.mardous.booming.online.data.innertube.YouTubeMusic
import com.mardous.booming.online.data.network.FastFallbackDns
import com.mardous.booming.online.download.DownloadRegistry
import com.mardous.booming.online.util.StreamClientUtils
import com.mardous.booming.data.model.UnindexedSong
import com.mardous.booming.playback.RESOLVED_FROM_FILE
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

const val ONLINE_MEDIA_ID_PREFIX = "yt:"

/** Whether this song is streamed, or was before it was downloaded. */
val Song.isOnline: Boolean get() = data.startsWith(ONLINE_MEDIA_ID_PREFIX)

/** Where the audio of a song [isOnline] is: its own uri is the cover, unless it was downloaded. */
val Song.onlineAudioUri: Uri
    get() = if (uri.scheme == "content") uri else onlineContentUri(data.removePrefix(ONLINE_MEDIA_ID_PREFIX))

fun onlineMediaId(videoId: String) = "$ONLINE_MEDIA_ID_PREFIX$videoId"

fun onlineContentUri(videoId: String): Uri = Uri.parse("innertube://$videoId")

fun isOnlineContentUri(uri: Uri?): Boolean = uri?.scheme == "innertube"

/** For audio from YouTube, streamed or downloaded: asks in the way its servers answer fully. */
internal val streamClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .dns(FastFallbackDns)
        .connectionPool(ConnectionPool(20, 5, TimeUnit.MINUTES))
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request()
            val isMedia = request.url.host.contains("googlevideo.com")
            val profiled = StreamClientUtils.applyRequestProfile(request.newBuilder(), request)
                // Asked for a whole file, the server sends it no faster than it plays, or refuses.
                .apply { if (isMedia && request.header("Range") == null) header("Range", "bytes=0-") }
                .build()
            chain.proceed(profiled)
        }
        .build()
}

/**
 * YouTube refuses a link (403) that is no good, or everything for a minute when it is asked too much.
 * To repeat the request helps with neither: the service looks up a new link.
 */
class StreamErrorPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val status = (loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        return if (status in 400..499) C.TIME_UNSET else super.getRetryDelayMsFor(loadErrorInfo)
    }
}

fun createStreamingDataSourceFactory(context: Context): DataSource.Factory {
    val httpFactory = OkHttpDataSource.Factory(streamClient)
        .setUserAgent(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        )

    // Around the network alone: the songs on the phone are not copied.
    val cacheFactory = CacheDataSource.Factory()
        .setCache(StreamCache.get(context))
        .setUpstreamDataSourceFactory(httpFactory)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    val baseFactory = DefaultDataSource.Factory(context, cacheFactory)

    return ResolvingDataSource.Factory(baseFactory) { dataSpec ->
        val uri = dataSpec.uri
        if (uri.scheme != "innertube") {
            dataSpec
        } else {
            val videoId = uri.host
                ?: throw IOException("innertube URI is missing a video id: $uri")
            val localUri = DownloadRegistry.get(context, videoId)
                ?.takeIf { localCopyReadable(context, it, videoId) }
            val quality = NewPipeStreamExtractor.getPreferencesSnapshot().first
            val cachedKey = if (localUri == null) StreamCache.completeKey(context, videoId, quality) else null
            if (localUri != null) {
                dataSpec.buildUpon().setUri(Uri.parse(localUri)).build()
            } else if (cachedKey != null) {
                // All of it is here, so the address is never asked.
                dataSpec.buildUpon().setUri("https://cached.invalid/$videoId").setKey(cachedKey).build()
            } else {
                if (!Connectivity.isOnline) throw FileNotFoundException("No connection for $videoId")
                // Bounded: the resolver chain (NewPipe + several InnerTube clients) could otherwise
                // keep the player buffering for minutes with no error.
                val url = runBlocking {
                    withTimeoutOrNull(STREAM_RESOLVE_TIMEOUT_MS) {
                        YouTubeMusic.getStreamUrl(videoId = videoId)
                    } ?: Result.failure(IOException("Timed out resolving a stream for $videoId"))
                }.getOrElse { cause ->
                    // The one IOException the player does not repeat by itself: every client was asked,
                    // and to ask them all over again at once looks like an attack.
                    throw FileNotFoundException("No stream for $videoId").apply { initCause(cause) }
                }
                dataSpec.buildUpon().setUri(url).setKey(StreamCache.keyOf(videoId, quality, url)).build()
            }
        }
    }
}

private const val STREAM_RESOLVE_TIMEOUT_MS = 30_000L

/** Whether what is at [uri] plays without a network. Looks at files. */
fun playsOffline(context: Context, uri: Uri?): Boolean {
    val videoId = uri?.takeIf(::isOnlineContentUri)?.host ?: return true
    return DownloadRegistry.get(context, videoId)?.let { localCopyReadable(context, it, videoId) } == true ||
        StreamCache.completeKey(context, videoId, NewPipeStreamExtractor.getPreferencesSnapshot().first) != null
}

/**
 * A downloaded copy deleted outside the app (file manager) must not win over
 * streaming: drop its registry entry and stream instead. Other failures
 * (revoked permission, unmounted storage) stream without forgetting the file.
 */
private fun localCopyReadable(context: Context, uri: String, videoId: String): Boolean = try {
    context.contentResolver.openFileDescriptor(Uri.parse(uri), "r")?.use { } != null
} catch (_: FileNotFoundException) {
    DownloadRegistry.remove(context, videoId)
    false
} catch (_: Exception) {
    false
}

data class OnlineQueueItem(
    val mediaItem: MediaItem,
    /** One of the phone, if the list it is in has some. */
    val song: Song,
)

fun buildOnlineQueueItem(online: OnlineSong): OnlineQueueItem {
    return buildOnlineQueueItem(
        videoId = online.videoId,
        title = online.title,
        artist = online.artist,
        album = online.albumName,
        durationMs = online.durationMs,
        thumbnailUrl = online.thumbnailUrl
    )
}

fun buildOnlineQueueItem(
    videoId: String,
    title: String,
    artist: String,
    album: String? = null,
    durationMs: Long,
    thumbnailUrl: String?,
    localUri: Uri? = null,
): OnlineQueueItem {
    val mediaId = onlineMediaId(videoId)
    val artworkUri = thumbnailUrl?.let(Uri::parse)
    val playUri = localUri ?: onlineContentUri(videoId)
    val mediaItem = MediaItem.Builder()
        .setUri(playUri)
        .setMediaId(mediaId)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setTitle(title)
                .setSubtitle(artist)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setArtworkUri(artworkUri)
                .setDurationMs(durationMs.coerceAtLeast(0))
                .setExtras(
                    Bundle().apply { putBoolean(RESOLVED_FROM_FILE, true) }
                )
                .build()
        )
        .build()

    val song = UnindexedSong(
        uri = localUri ?: (artworkUri ?: onlineContentUri(videoId)),
        id = videoId.hashCode().toLong(),
        data = mediaId,
        title = title,
        size = 0,
        duration = durationMs,
        albumName = album.orEmpty(),
        artistName = artist
    )

    return OnlineQueueItem(mediaItem, song)
}
