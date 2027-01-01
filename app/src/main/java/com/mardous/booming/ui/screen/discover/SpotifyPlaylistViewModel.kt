package com.mardous.booming.ui.screen.discover

import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import com.mardous.booming.online.spotify.LocalMatch
import com.mardous.booming.data.repository.Repository
import com.mardous.booming.data.model.Song
import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mardous.booming.online.data.spotify.SpotifyClient
import com.mardous.booming.online.data.spotify.SpotifyPlaylist
import com.mardous.booming.online.data.spotify.SpotifyTrack
import com.mardous.booming.online.spotify.SpotifyPlaylistCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The tracks of a playlist, where those that are on the phone are these songs. */
class PlaylistTracks(val tracks: List<SpotifyTrack> = emptyList(), val songsById: Map<String, Song> = emptyMap())

class SpotifyPlaylistViewModel(
    application: Application,
    private val repository: Repository
) : AndroidViewModel(application) {

    private val _playlist = MutableStateFlow<SpotifyPlaylist?>(null)
    val playlist = _playlist.asStateFlow()

    private val _isLiked = MutableStateFlow(false)
    val isLiked = _isLiked.asStateFlow()

    private val _tracks = MutableStateFlow<List<SpotifyTrack>>(emptyList())
    val tracks = _tracks.asStateFlow()

    private val library = MutableStateFlow(0)

    /** What is to be seen and played. The [tracks] are as Spotify has them. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val shown = combine(_tracks, library) { tracks, _ -> tracks }.mapLatest { tracks ->
        val (merged, songs) = LocalMatch.mergeLibrary(tracks, repository.songsByArtist())
        PlaylistTracks(merged, songs)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, PlaylistTracks())

    private val _loading = MutableStateFlow(true)
    val loading = _loading.asStateFlow()

    private var loaded = false

    /** Songs came to the phone, or are gone from it. */
    fun libraryChanged() {
        library.value++
    }

    fun load(playlistId: String?) {
        if (loaded) return
        loaded = true
        // IO: the on-disk cache (multi-MB JSON for big libraries) is read, decoded and written here.
        viewModelScope.launch(Dispatchers.IO) {
            if (playlistId == null) loadLikedSongs() else loadPlaylist(playlistId)
        }
    }

    private suspend fun loadPlaylist(playlistId: String) {
        // Show the cached playlist instantly (cover + tracks) while the
        // network refresh runs - same pattern as the liked-songs path.
        SpotifyPlaylistCache.read(getApplication(), playlistId)?.let { cache ->
            if (cache.tracks.isNotEmpty()) {
                cache.playlist?.let { _playlist.value = it }
                _tracks.value = cache.tracks
                _loading.value = false
            }
        }

        var playlist: SpotifyPlaylist? = null
        SpotifyClient.playlist(playlistId)
            .onSuccess { playlist = it; _playlist.value = it }
            .onFailure {
                if (_tracks.value.isEmpty()) {
                    val cache = SpotifyPlaylistCache.read(getApplication(), playlistId)
                    if (cache != null && cache.tracks.isNotEmpty()) {
                        cache.playlist?.let { _playlist.value = it }
                        _tracks.value = cache.tracks
                    }
                }
                _loading.value = false
                return
            }

        var offset = 0
        var hasMore = true
        var anyPageFailed = false
        val allTracks = mutableListOf<SpotifyTrack>()
        val seenIds = HashSet<String>()
        while (hasMore) {
            SpotifyClient.playlistTracks(playlistId, limit = 100, offset = offset)
                .onSuccess { page ->
                    val pageTracks = page.items.mapNotNull { item ->
                        item.track?.takeUnless { track -> track.isLocal }
                    }
                    for (track in pageTracks) {
                        if (seenIds.add(track.id)) allTracks.add(track)
                    }
                    offset += page.items.size
                    hasMore = page.items.isNotEmpty() && offset < page.total
                    // As it comes, but never fewer than the cache had: the list would shrink under the finger.
                    if (!hasMore || allTracks.size >= _tracks.value.size) _tracks.value = allTracks.toList()
                }
                .onFailure {
                    hasMore = false
                    anyPageFailed = true
                }
        }
        if (allTracks.isNotEmpty() && !anyPageFailed) {
            SpotifyPlaylistCache.save(getApplication(), playlistId, playlist, allTracks)
        } else if (allTracks.isEmpty()) {
            SpotifyPlaylistCache.read(getApplication(), playlistId)?.let { cache ->
                if (cache.tracks.isNotEmpty()) {
                    cache.playlist?.let { _playlist.value = it }
                    _tracks.value = cache.tracks
                }
            }
        }
        _loading.value = false
    }

    private suspend fun loadLikedSongs() {
        _isLiked.value = true
        val cacheKey = SpotifyPlaylistCache.LIKED_KEY

        // Show the cached list instantly while the network refresh runs.
        val cached = SpotifyPlaylistCache.read(getApplication(), cacheKey)?.tracks.orEmpty()
        if (cached.isNotEmpty()) {
            _tracks.value = cached
            _loading.value = false
        }

        var offset = 0
        var hasMore = true
        var anyPageFailed = false
        val allTracks = mutableListOf<SpotifyTrack>()
        val seenIds = HashSet<String>()
        while (hasMore) {
            SpotifyClient.likedSongs(limit = 50, offset = offset)
                .onSuccess { page ->
                    val pageTracks = page.items.mapNotNull { it.track }
                    for (track in pageTracks) {
                        if (seenIds.add(track.id)) allTracks.add(track)
                    }
                    offset += page.items.size
                    // Keep paging while the library total hasn't been reached
                    // and the API keeps returning items. A short page is NOT
                    // the end of the list — only total/empty-page is.
                    hasMore = page.items.isNotEmpty() && offset < page.total
                }
                .onFailure { error ->
                    Log.w("SpotifyPlaylistVM", "Liked songs page $offset failed", error)
                    hasMore = false
                    anyPageFailed = true
                }
        }
        if (allTracks.isNotEmpty()) {
            // Single final emission — no intermediate partial states.
            _tracks.value = allTracks
            if (!anyPageFailed) {
                SpotifyPlaylistCache.save(getApplication(), cacheKey, null, allTracks)
            }
        } else if (cached.isEmpty()) {
            SpotifyPlaylistCache.read(getApplication(), cacheKey)?.let { cache ->
                if (cache.tracks.isNotEmpty()) {
                    _tracks.value = cache.tracks
                }
            }
        }
        _loading.value = false
    }
}
