package com.mardous.booming.coil.fetcher

import com.mardous.booming.online.spotify.LocalMatch
import com.mardous.booming.extensions.media.splitArtistName
import android.content.SharedPreferences
import android.util.Log
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.kyant.taglib.TagLib
import com.mardous.booming.coil.model.AudioCover
import com.mardous.booming.coil.util.AudioCoverUtils
import com.mardous.booming.data.model.network.NetworkFeature
import com.mardous.booming.extensions.media.asAlbumCoverUri
import com.mardous.booming.extensions.media.isArtistNameUnknown
import com.mardous.booming.online.data.spotify.SpotifyClient
import com.mardous.booming.online.data.spotify.SpotifyPrefs
import com.mardous.booming.online.data.spotify.thumbnailUrl
import okio.IOException
import okio.buffer
import okio.source

class AudioCoverFetcher(
    private val loader: ImageLoader,
    private val options: Options,
    private val cover: AudioCover
) : Fetcher {

    private val contentResolver get() = options.context.contentResolver

    override suspend fun fetch(): FetchResult? {
        val scheme = cover.uri.scheme?.lowercase()
        if (scheme == "http" || scheme == "https") {
            val data = loader.components.map(cover.uri.toString(), options)
            val output = loader.components.newFetcher(data, options, loader)
            if (output != null) {
                val (fetcher) = output
                return fetcher.fetch()
            }
        }
        val stream = try {
            if (cover.isIgnoreMediaStore) {
                AudioCoverUtils.fallback(cover.path, cover.isUseFolderArt)
                    ?: contentResolver.openFileDescriptor(cover.uri, "r")?.use { fd ->
                        TagLib.getFrontCover(fd.dup().detachFd())?.data?.inputStream()
                    }
            } else {
                val albumArt = if (cover.albumId > 0) {
                    runCatching {
                        contentResolver.openInputStream(cover.albumId.asAlbumCoverUri())
                    }.getOrNull()
                } else {
                    null
                }
                albumArt
                    ?: AudioCoverUtils.fallback(cover.path, cover.isUseFolderArt)
                    ?: contentResolver.openFileDescriptor(cover.uri, "r")?.use { fd ->
                        TagLib.getFrontCover(fd.dup().detachFd())?.data?.inputStream()
                    }
            }
        } catch (e: IOException) {
            Log.e("AudioCoverFetcher", "Unable to decode cover image for ${cover.path}", e)
            null
        }

        if (stream == null &&
            !cover.artistName.isArtistNameUnknown() &&
            NetworkFeature.Images.Albums.isEnabled) {
            val imageUrl = fetchSpotifyCoverUrl()
            if (imageUrl != null) return loader.fetchOnline(imageUrl, options)
        }

        if (stream == null) return null
        return SourceFetchResult(
            source = ImageSource(
                source = stream.source().buffer(),
                fileSystem = options.fileSystem,
                metadata = null
            ),
            mimeType = null,
            dataSource = DataSource.DISK
        )
    }

    /**
     * The cover that Spotify has for this, if it has this very album or song: that of another one is worse
     * than none. Found ones are remembered, and the picture itself is kept by the image loader, so that
     * both are there without a network.
     */
    private suspend fun fetchSpotifyCoverUrl(): String? {
        val artist = cover.artistName.trim()
        val artists = (listOf(artist) + artist.splitArtistName()).distinct()
        fun isArtist(names: List<String>) = names.any { name -> artists.any { LocalMatch.isSameName(it, name) } }

        val album = cover.albumName.trim()
        val ofAlbum = if (album.isEmpty()) null else findCover("$artist|$album") {
            SpotifyClient.searchAlbums("$album $artist", limit = 5)
                .firstOrNull { LocalMatch.isSameAlbum(it.name, album) && isArtist(it.artistName.split(", ")) }?.imageUrl
        }
        val title = cover.title.trim()
        return ofAlbum ?: findCover("$artist||$title") {
            SpotifyClient.searchTracks("$title $artist", limit = 5)
                .firstOrNull { LocalMatch.isSameSong(it.name, title) && isArtist(it.artists.map { by -> by.name }) }
                ?.thumbnailUrl()
        }
    }

    private suspend fun findCover(name: String, search: suspend () -> String?): String? {
        val key = name.lowercase()
        SpotifyPrefs.getAlbumCoverUrl(options.context, key)?.let { return it }
        if (!NetworkFeature.Images.mayDownload) return null
        return covers.get(key) { search()?.also { SpotifyPrefs.setAlbumCoverUrl(options.context, key, it) } }
    }

    class Factory(
        private val preferences: SharedPreferences
    ) : Fetcher.Factory<AudioCover> {
        override fun create(
            data: AudioCover,
            options: Options,
            imageLoader: ImageLoader
        ): Fetcher {
            return AudioCoverFetcher(
                loader = imageLoader,
                options = options,
                cover = data
            )
        }
    }

    private companion object {
        val covers = FoundPictures()
    }
}
