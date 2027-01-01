package com.mardous.booming.coil.fetcher

import android.content.ContentResolver
import android.content.SharedPreferences
import android.webkit.MimeTypeMap
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.mardous.booming.coil.CustomArtistImageManager
import com.mardous.booming.coil.model.ArtistImage
import com.mardous.booming.data.model.network.NetworkFeature
import com.mardous.booming.online.data.spotify.SpotifyClient
import com.mardous.booming.online.data.spotify.SpotifyPrefs
import com.mardous.booming.online.spotify.LocalMatch
import okio.Path.Companion.toOkioPath
import okio.buffer
import okio.source

class ArtistImageFetcher(
    private val loader: ImageLoader,
    private val options: Options,
    private val customImageManager: CustomArtistImageManager,
    private val image: ArtistImage
) : Fetcher {

    private val contentResolver: ContentResolver
        get() = options.context.contentResolver

    /**
     * Searches Spotify for the artist and returns the image URL of the best
     * name match, or null. Results are memoized per session so scrolling
     * the artists page doesn't re-search for every rebind.
     */
    private suspend fun fetchSpotifyImageUrl(artistName: String): String? {
        val context = options.context
        // Aliases resolve to the canonical name up front: merged
        // spellings share one session entry, one persisted URL and one
        // search query, so the wrongly-spelled entry inherits the
        // canonical entry's cover art.
        val canonicalName = artistName.trim().let {
            com.mardous.booming.util.Preferences.canonicalArtistName(it)
        }
        val cacheKey = canonicalName.lowercase()
        SpotifyPrefs.getArtistImageUrl(context, cacheKey)?.let { return it }
        if (!NetworkFeature.Images.mayDownload) return null
        return pictures.get(cacheKey) {
            // Only one of that very name: the face of somebody else is worse than the cover of an album.
            SpotifyClient.searchArtists(canonicalName, limit = 5)
                .firstOrNull { !it.imageUrl.isNullOrBlank() && LocalMatch.isSameName(it.name, canonicalName) }
                ?.imageUrl
                ?.also { SpotifyPrefs.setArtistImageUrl(context, cacheKey, it) }
        }
    }

    override suspend fun fetch(): FetchResult? {
        if (customImageManager.hasCustomImage(image)) {
            val imageFile = customImageManager.getCustomImageFile(image)
            if (imageFile?.isFile == true) {
                return SourceFetchResult(
                    source = ImageSource(imageFile.toOkioPath(), options.fileSystem),
                    mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(imageFile.extension),
                    dataSource = DataSource.DISK
                )
            }
        }

        if (!image.isNameUnknown && NetworkFeature.Images.Artists.isEnabled) {
            // Spotify: higher-quality real artist photos, works even without
            // a connected account via the anonymous token.
            val spotifyImageUrl = fetchSpotifyImageUrl(image.name)
            if (spotifyImageUrl != null) loader.fetchOnline(spotifyImageUrl, options)?.let { return it }
        }

        // That of an album on the phone. Artists that were split from others have no id, but albums.
        val stream = checkNotNull(contentResolver.openInputStream(image.coverUri)) {
            "couldn't open stream from ${image.coverUri}"
        }
        return SourceFetchResult(
            source = ImageSource(
                source = stream.source().buffer(),
                fileSystem = options.fileSystem,
                metadata = null
            ),
            mimeType = contentResolver.getType(image.coverUri),
            dataSource = DataSource.DISK
        )
    }

    class Factory(
        private val preferences: SharedPreferences,
        private val customImageManager: CustomArtistImageManager
    ) : Fetcher.Factory<ArtistImage> {
        override fun create(
            data: ArtistImage,
            options: Options,
            imageLoader: ImageLoader
        ): Fetcher {
            return ArtistImageFetcher(
                loader = imageLoader,
                options = options,
                customImageManager = customImageManager,
                image = data
            )
        }
    }

    companion object {
        private val pictures = FoundPictures()
    }
}
