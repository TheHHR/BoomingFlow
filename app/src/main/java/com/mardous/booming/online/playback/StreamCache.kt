@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.mardous.booming.online.playback

import android.content.Context
import androidx.media3.common.C
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/** What was streamed, so that a song played again needs no connection. The oldest goes when it is full. */
object StreamCache {

    private const val MAX_BYTES = 512L * 1024 * 1024

    private var cache: SimpleCache? = null

    /** There may only be one of it for the folder. */
    @Synchronized
    fun get(context: Context): Cache = cache ?: SimpleCache(
        File(context.applicationContext.cacheDir, "streams"),
        LeastRecentlyUsedCacheEvictor(MAX_BYTES),
        StandaloneDatabaseProvider(context.applicationContext)
    ).also { cache = it }

    /**
     * Names the very file behind [url]. One video has many: parts of two of them, put together, would
     * not play. Null when the link does not say which one it is.
     */
    fun keyOf(videoId: String, quality: String, url: String): String? {
        fun param(name: String) = Regex("[?&]$name=([^&]+)").find(url)?.groupValues?.get(1)
        val format = param("itag") ?: return null
        val size = param("clen") ?: return null
        return prefix(videoId, quality) + "$format:${param("lmt").orEmpty()}:$size"
    }

    private fun prefix(videoId: String, quality: String) = "$videoId:$quality:"

    /** The key of [videoId], if all of it is here. */
    fun completeKey(context: Context, videoId: String, quality: String): String? {
        val cache = get(context)
        return cache.keys.firstOrNull { key ->
            val size = if (key.startsWith(prefix(videoId, quality))) {
                ContentMetadata.getContentLength(cache.getContentMetadata(key))
            } else {
                C.LENGTH_UNSET.toLong()
            }
            size > 0 && cache.isCached(key, 0, size)
        }
    }

    /** Forgets [videoId]: what is here of it does not play. */
    fun remove(context: Context, videoId: String) {
        val cache = get(context)
        cache.keys.filter { it.startsWith("$videoId:") }.forEach(cache::removeResource)
    }
}
