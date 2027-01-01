package com.mardous.booming.ui.screen.library.playlists

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mardous.booming.online.data.spotify.SpotifyClient
import com.mardous.booming.online.data.spotify.SpotifyHomeItem
import com.mardous.booming.online.data.spotify.SpotifyPrefs
import com.mardous.booming.util.Preferences
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class PlaylistsSectionsViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext

    private val _likedTotal = MutableStateFlow<Int?>(null)
    val likedTotal = _likedTotal.asStateFlow()

    private val _saved = MutableStateFlow<List<SpotifyHomeItem>>(emptyList())

    /** The playlists, albums and artists of the Spotify library, in its own order. */
    val saved = _saved.asStateFlow()

    /** What the Library tab shows. It starts as the listener chose in the settings. */
    val filter = MutableStateFlow(Preferences.defaultLibraryFilter)

    private var loaded = false

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    init {
        // Show the cached sections instantly (discover-style): the shelf
        // stays hidden while disconnected, and load() silently
        // revalidates and overwrites the cache on success.
        restoreCache()
    }

    @Serializable
    private data class SectionsCache(
        val likedTotal: Int? = null,
        val items: List<SpotifyHomeItem> = emptyList()
    )

    private fun cacheFile(): File {
        val dir = File(context.filesDir, "playlist_cache").apply { mkdirs() }
        return File(dir, "sections.json")
    }

    private fun saveCache() {
        runCatching {
            cacheFile().writeText(
                json.encodeToString(SectionsCache(_likedTotal.value, _saved.value))
            )
        }
    }

    private fun restoreCache(): Boolean = runCatching {
        val file = cacheFile()
        if (!file.exists()) return false
        val cache = json.decodeFromString<SectionsCache>(file.readText())
        if (cache.likedTotal == null && cache.items.isEmpty()) return false
        if (_likedTotal.value == null) _likedTotal.value = cache.likedTotal
        if (_saved.value.isEmpty()) _saved.value = cache.items
        true
    }.getOrDefault(false)

    fun load() = viewModelScope.launch {
        if (loaded || !SpotifyPrefs.isConnected(context)) return@launch
        loaded = true
        // While the session is restored, this is called again when it is.
        SpotifyClient.getEffectiveToken()
        if (!SpotifyClient.isAuthenticated()) {
            loaded = false
            return@launch
        }
        coroutineScope {
            val liked = async {
                SpotifyClient.likedSongs(limit = 50, offset = 0)
                    .onSuccess { page -> _likedTotal.value = page.total }
                    .isFailure
            }
            val library = async {
                val all = mutableListOf<SpotifyHomeItem>()
                var offset: Int? = 0
                while (offset != null) {
                    val page = SpotifyClient.myLibrary(offset = offset).getOrNull() ?: return@async true
                    all += page.items
                    // Shown as it comes, but never fewer than the cache had.
                    if (all.size >= _saved.value.size || page.next == null) _saved.value = all.toList()
                    offset = page.next?.toIntOrNull()
                }
                false
            }
            val likedFailed = liked.await()
            val libraryFailed = library.await()
            if (likedFailed || libraryFailed) {
                loaded = false
                restoreCache()
            } else {
                saveCache()
            }
        }
    }
}
