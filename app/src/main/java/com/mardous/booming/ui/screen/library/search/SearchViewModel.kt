package com.mardous.booming.ui.screen.library.search

import com.mardous.booming.core.Connectivity
import androidx.lifecycle.AndroidViewModel
import android.app.Application
import androidx.lifecycle.viewModelScope
import com.mardous.booming.R
import com.mardous.booming.core.model.action.SongClickBehavior
import com.mardous.booming.data.SearchFilter
import com.mardous.booming.data.local.search.SearchMatcher
import com.mardous.booming.data.model.Song
import com.mardous.booming.data.model.search.SearchQuery
import com.mardous.booming.data.repository.Repository
import com.mardous.booming.extensions.media.indexOfSong
import com.mardous.booming.online.data.spotify.SpotifyClient
import com.mardous.booming.online.data.spotify.SpotifySearchResults
import com.mardous.booming.online.data.spotify.SpotifyTrack
import com.mardous.booming.online.spotify.SpotifyPlaylistCache
import com.mardous.booming.util.Preferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SearchViewModel(
    application: Application,
    private val repository: Repository
) : AndroidViewModel(application) {

    /** Cache key of a remote playlist to search within (scoped mode). */
    var scopePlaylistKey: String? = null
        private set

    val isScoped: Boolean get() = scopePlaylistKey != null

    fun setScope(playlistKey: String?, playlistName: String?) {
        scopePlaylistKey = playlistKey
        scopePlaylistName = playlistName
    }

    var scopePlaylistName: String? = null
        private set

    private val searchQuery = MutableStateFlow(SearchQuery())

    private val _searchFilter = MutableStateFlow<SearchFilter?>(null)
    val searchFilter = _searchFilter.asStateFlow()

    private val found = MutableStateFlow<SearchFound?>(null)

    /** What there is to see before anything is searched. */
    private val recent = MutableStateFlow(Preferences.recentSearches)
    private val browse = MutableStateFlow<List<Any>>(emptyList())

    val state = combine(searchQuery, found, recent, browse) { query, found, recent, browse ->
        val text = query.searched.orEmpty().trim()
        when {
            text.isEmpty() && (isScoped || searchFilter.value != null) -> SearchState()
            text.isEmpty() -> SearchState(buildList {
                if (recent.isNotEmpty()) {
                    add(SearchSection(R.string.search_recent, clearsRecent = true))
                    addAll(recent.map(::RecentSearch))
                }
                addAll(browse)
            })
            found == null -> SearchState(isLoading = true)
            else -> SearchState(
                rows = found.rows,
                isLoading = !found.isComplete && found.rows.isEmpty(),
                isEmpty = found.isComplete && found.rows.isEmpty(),
                key = "${found.mode}|${found.query}"
            )
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SearchState())

    /** Of Spotify, all that was found and not only what is shown. */
    val spotifyTracks: List<SpotifyTrack>
        get() = found.value?.let { it.local[SearchQuery.FilterMode.Songs].orEmpty() + it.spotify?.tracks.orEmpty() }
            .orEmpty().filterIsInstance<SpotifyTrack>()

    private val _queueFlow = MutableSharedFlow<Triple<List<Song>, Int, SongClickBehavior>>()
    val queueFlow = _queueFlow.asSharedFlow()

    private var spotifyOffset = 0
    private var loadingMoreSpotify = false
    private var loadMoreJob: Job? = null

    init {
        // Reads the library and its names, so that the first letter finds something as fast as the next.
        viewModelScope.launch(Dispatchers.Default) {
            SearchQuery.FilterMode.entries.forEach { repository.search(SearchQuery(it, "a"), null) }
        }
        @OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        combine(searchQuery, searchFilter, Connectivity.online) { query, filter, isOnline -> Triple(query, filter, isOnline) }
            .debounce(60)
            .distinctUntilChanged()
            // mapLatest: a newer query cancels the older search instead of queueing behind it.
            .mapLatest { (query, filter, _) ->
                // A page still loading for the previous query must not append to this one.
                loadMoreJob?.cancel()
                loadingMoreSpotify = false
                spotifyOffset = 0
                val text = query.searched.orEmpty().trim()
                if (text.isEmpty()) found.value = null else search(text, query, filter)
            }
            .flowOn(Dispatchers.IO)
            .launchIn(viewModelScope)
        viewModelScope.launch(Dispatchers.IO) {
            browse.value = runCatching {
                buildList {
                    val artists = repository.topArtists().take(4)
                    if (artists.isNotEmpty()) {
                        add(SearchSection(R.string.top_artists))
                        addAll(artists)
                    }
                    val genres = repository.allGenres().sortedByDescending { it.songCount }.take(8)
                    if (genres.isNotEmpty()) {
                        add(SearchSection(R.string.search_browse_genres))
                        addAll(genres)
                    }
                }
            }.getOrDefault(emptyList())
        }
    }

    private suspend fun search(text: String, query: SearchQuery, filter: SearchFilter?) = coroutineScope {
        val mode = query.filterMode
        val scope = scopePlaylistKey
        if (scope != null) {
            // Only the cached songs of a remote playlist: no library or web search involved.
            val tracks = SearchMatcher.filterRanked(SpotifyPlaylistCache.loadTracks(getApplication(), scope), text) {
                SearchMatcher.SearchableText(it.name, it.artists.joinToString(" ") { a -> a.name }, it.album?.name)
            }
            val songs = SearchQuery.FilterMode.Songs
            found.value = SearchFound(text, songs, mapOf(songs to tracks), isComplete = true)
            return@coroutineScope
        }
        // What is on the phone is there at once; Spotify is only asked when the typing stops.
        val online = async {
            if (filter != null || !Connectivity.isOnline) return@async null
            delay(300)
            spotify(text, mode)
        }
        val modes = mode?.let(::listOf) ?: SearchQuery.FilterMode.entries
        val local = modes.map { async { it to repository.search(query.copy(filterMode = it), filter) } }.awaitAll().toMap()

        if (mode != null) {
            val shown = SearchFound(text, mode, local, isComplete = filter != null)
            found.value = shown
            if (filter == null) found.value = shown.copy(spotify = online.await(), isComplete = true)
            return@coroutineScope
        }
        val shown = SearchFound(text, null, local, top = SearchFound.sureOf(text, local))
        found.value = shown
        found.value = shown.copy(spotify = online.await(), isComplete = true)
    }

    /** One kind that cannot be had does not take the others with it. */
    private suspend fun spotify(text: String, mode: SearchQuery.FilterMode?): SpotifySearchResults = coroutineScope {
        fun <T> ask(kind: SearchQuery.FilterMode, search: suspend () -> List<T>) = async {
            if (mode != null && mode != kind) return@async emptyList()
            try {
                search()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }
        val tracks = ask(SearchQuery.FilterMode.Songs) { SpotifyClient.searchTracks(text, limit = SPOTIFY_PAGE) }
        val playlists = ask(SearchQuery.FilterMode.Playlists) { SpotifyClient.searchPlaylists(text, limit = SPOTIFY_PAGE) }
        val artists = ask(SearchQuery.FilterMode.Artists) { SpotifyClient.searchArtists(text, limit = SPOTIFY_PAGE) }
        val albums = ask(SearchQuery.FilterMode.Albums) { SpotifyClient.searchAlbums(text, limit = SPOTIFY_PAGE) }
        SpotifySearchResults(
            tracks = tracks.await(),
            playlists = playlists.await(),
            artists = artists.await(),
            albums = albums.await(),
            canLoadMore = when (mode) {
                // Everything at once shows a few of each.
                null, SearchQuery.FilterMode.Genres -> false
                // The API caps album pages at ~10 regardless of the limit,
                // so any returned albums mean more are available.
                SearchQuery.FilterMode.Albums -> albums.await().isNotEmpty()
                SearchQuery.FilterMode.Playlists -> playlists.await().size >= SPOTIFY_PAGE
                SearchQuery.FilterMode.Artists -> artists.await().size >= SPOTIFY_PAGE
                SearchQuery.FilterMode.Songs -> tracks.await().size >= SPOTIFY_PAGE
            }
        )
    }

    /** Keeps what is searched now: something was done with it. */
    fun rememberSearch() {
        val text = searchQuery.value.searched.orEmpty().trim()
        if (text.isEmpty() || isScoped || searchFilter.value != null) return
        saveRecent(listOf(text) + recent.value.filterNot { it.equals(text, ignoreCase = true) })
    }

    fun forgetSearch(query: String) = saveRecent(recent.value - query)

    fun forgetSearches() = saveRecent(emptyList())

    private fun saveRecent(searches: List<String>) {
        recent.value = searches.take(MAX_RECENT)
        Preferences.recentSearches = recent.value
    }

    fun loadMoreSpotify() {
        if (isScoped) return
        if (loadingMoreSpotify) return
        val current = found.value?.spotify ?: return
        if (!current.canLoadMore) return
        val query = searchQuery.value
        val mode = query.filterMode
        val text = query.searched ?: return
        if (text.isBlank()) return
        loadingMoreSpotify = true
        loadMoreJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val pageSize = SPOTIFY_PAGE
                val offset = spotifyOffset + pageSize
                when (mode) {
                    SearchQuery.FilterMode.Playlists -> {
                        val more = SpotifyClient.searchPlaylists(text, limit = pageSize, offset = offset)
                        spotifyOffset = offset
                        updateOrFinish(current, more, pageSize) { c, items, canMore ->
                            c.copy(playlists = c.playlists + items, canLoadMore = canMore)
                        }
                    }
                    SearchQuery.FilterMode.Artists -> {
                        val more = SpotifyClient.searchArtists(text, limit = pageSize, offset = offset)
                        spotifyOffset = offset
                        updateOrFinish(current, more, pageSize) { c, items, canMore ->
                            c.copy(artists = c.artists + items, canLoadMore = canMore)
                        }
                    }
                    SearchQuery.FilterMode.Albums -> {
                        val more = SpotifyClient.searchAlbums(text, limit = pageSize, offset = offset)
                        spotifyOffset = offset
                        publishIfCurrent(current, if (more.isNotEmpty()) {
                            current.copy(albums = current.albums + more, canLoadMore = true)
                        } else {
                            current.copy(canLoadMore = false)
                        })
                    }
                    else -> {
                        val more = SpotifyClient.searchTracks(text, limit = pageSize, offset = offset)
                        spotifyOffset = offset
                        updateOrFinish(current, more, pageSize) { c, items, canMore ->
                            c.copy(tracks = c.tracks + items, canLoadMore = canMore)
                        }
                    }
                }
            } catch (_: Exception) {
                // Keep current results; scrolling again retries.
            } finally {
                loadingMoreSpotify = false
            }
        }
    }

    private fun <T> updateOrFinish(
        current: SpotifySearchResults,
        more: List<T>,
        pageSize: Int,
        merge: (SpotifySearchResults, List<T>, Boolean) -> SpotifySearchResults
    ) {
        publishIfCurrent(current, if (more.isNotEmpty()) {
            merge(current, more, more.size >= pageSize)
        } else {
            current.copy(canLoadMore = false)
        })
    }

    /** Writes a load-more page only if no new search replaced [current] meanwhile. */
    private fun publishIfCurrent(current: SpotifySearchResults, updated: SpotifySearchResults) {
        found.update { if (it?.spotify === current) it.copy(spotify = updated) else it }
    }

    fun updateFilter(filter: SearchFilter?) {
        _searchFilter.value = filter
    }

    fun updateQuery(
        mode: SearchQuery.FilterMode? = searchQuery.value.filterMode,
        query: String? = searchQuery.value.searched
    ) {
        searchQuery.value = searchQuery.value.copy(filterMode = mode, searched = query)
    }

    val searchedText: String get() = searchQuery.value.searched.orEmpty().trim()

    val mode: SearchQuery.FilterMode? get() = searchQuery.value.filterMode

    fun songClick(song: Song, results: List<Any>) = viewModelScope.launch(Dispatchers.IO) {
        val songs = if (Preferences.playAllSongsWhenSearching) {
            repository.allSongs()
        } else {
            // Among everything only a few are shown.
            (found.value?.local?.get(SearchQuery.FilterMode.Songs) ?: results).filterIsInstance<Song>()
        }
        val startPos = if (songs.size == 1) {
            if (songs.singleOrNull { it.id == song.id } != null) 0 else -1
        } else {
            songs.indexOfSong(song.id).coerceAtLeast(0)
        }
        if (startPos != -1) {
            _queueFlow.emit(Triple(songs, startPos, Preferences.songClickAction))
        }
    }

    fun refresh() {
        searchQuery.value = searchQuery.value.copy(timestamp = System.currentTimeMillis())
    }

    companion object {
        private const val SPOTIFY_PAGE = 20
        private const val MAX_RECENT = 10
    }
}