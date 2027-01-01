package com.mardous.booming.coil.fetcher

import android.util.LruCache
import android.os.SystemClock
import coil3.ImageLoader
import coil3.fetch.FetchResult
import coil3.request.CachePolicy
import coil3.request.Options
import com.mardous.booming.data.model.network.NetworkFeature
import kotlinx.coroutines.CancellationException

/** The picture at [url], or null. While none may be downloaded, it is there if it was loaded before. */
internal suspend fun ImageLoader.fetchOnline(url: String, options: Options): FetchResult? = try {
    val allowed = if (NetworkFeature.Images.mayDownload) options
    else options.copy(networkCachePolicy = CachePolicy.DISABLED)
    components.newFetcher(components.map(url, allowed), allowed, this)?.first?.fetch()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

/**
 * The addresses of pictures, as they were found in this session. What was not found is not asked for with
 * every row that comes on screen, but after a while again: there may only have been no connection.
 */
internal class FoundPictures {

    private class Entry(val url: String?, val at: Long)

    private val entries = LruCache<String, Entry>(500)

    /** Gives back [search] for [key], unless the answer is known. */
    suspend fun get(key: String, search: suspend () -> String?): String? {
        val known = entries.get(key)
        if (known != null && (known.url != null || SystemClock.elapsedRealtime() - known.at < RETRY_MS)) return known.url
        return search().also { entries.put(key, Entry(it, SystemClock.elapsedRealtime())) }
    }

    private companion object {
        const val RETRY_MS = 5 * 60_000L
    }
}
