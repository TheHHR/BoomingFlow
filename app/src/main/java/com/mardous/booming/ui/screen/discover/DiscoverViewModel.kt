package com.mardous.booming.ui.screen.discover

import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.channels.Channel
import android.util.Log
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mardous.booming.online.data.spotify.SpotifyClient
import com.mardous.booming.online.data.spotify.SpotifyHomeFeed
import com.mardous.booming.online.data.spotify.SpotifyPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

sealed interface DiscoverUiState {
    data object Loading : DiscoverUiState
    data object Empty : DiscoverUiState
    /** [personal] is false for what Spotify shows to everyone who is not signed in. */
    data class Success(val feed: SpotifyHomeFeed, val personal: Boolean = true) : DiscoverUiState
    data class Error(val message: String?) : DiscoverUiState
}

class DiscoverViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext

    private val _uiState = MutableStateFlow<DiscoverUiState>(DiscoverUiState.Loading)
    val uiState = _uiState.asStateFlow()

    private val _facet = MutableStateFlow("")

    /** The chip that is chosen, by its id. Empty for all of the page. */
    val facet = _facet.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing = _refreshing.asStateFlow()

    /** Whether the page of another chip is on its way. */
    val isChoosing get() = _facet.value != shownFacet

    private val _facetFailed = Channel<Unit>(Channel.CONFLATED)

    /** The page of a chip could not be loaded, and the one before is chosen again. */
    val facetFailed = _facetFailed.receiveAsFlow()

    /** What was loaded for each chip, so that going back to one does not wait. */
    private val pages = HashMap<String, SpotifyHomeFeed>()
    private var shownFacet = ""

    private var loaded = false
    private var loading: Job? = null

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    init {
        if (SpotifyPrefs.isConnected(context)) restoreCache()
        load()
    }

    /**
     * Loads the home feed once per ViewModel lifetime; pass [force] for
     * explicit refreshes (menu refresh, retry, reconnect). A restored
     * cache keeps the shelves visible and is silently revalidated.
     */
    fun load(force: Boolean = false) {
        if (loaded && !force) return
        loaded = true
        loading?.cancel()
        _refreshing.value = true
        loading = viewModelScope.launch {
            val personal = SpotifyPrefs.isConnected(context)
            val shown = _uiState.value as? DiscoverUiState.Success
            // The page of an account that is gone must not stay, nor the public one after signing in.
            if (shown?.personal != personal) {
                pages.clear()
                _uiState.value = DiscoverUiState.Loading
            }
            // User token not installed yet (session restore in progress): asked now, Spotify
            // would answer with the public page. Being connected loads again.
            if (personal && !SpotifyClient.isAuthenticated()) return@launch

            val facet = _facet.value
            SpotifyClient.home(facet)
                .onSuccess { feed ->
                    // Without its chips an empty page, as that of podcasts, would have no way back.
                    if (feed.sections.isEmpty() && facet.isEmpty()) {
                        _uiState.value = DiscoverUiState.Empty
                    } else {
                        // The page of a chip may bring no chips or a shorter list: those of the whole page stay.
                        val chips = if (facet.isEmpty()) feed.chips else shown?.feed?.chips ?: feed.chips
                        val page = feed.copy(
                            chips = chips,
                            greeting = if (facet.isEmpty()) feed.greeting else shown?.feed?.greeting ?: feed.greeting
                        )
                        pages[facet] = page
                        shownFacet = facet
                        _uiState.value = DiscoverUiState.Success(page, personal)
                        if (personal && facet.isEmpty()) saveCache(feed)
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    Log.w("DiscoverViewModel", "The page '$facet' cannot be loaded", error)
                    if (facet != shownFacet) {
                        _facet.value = shownFacet
                        _facetFailed.trySend(Unit)
                    }
                    // A refresh failure must not blank out the cached shelves.
                    if (_uiState.value !is DiscoverUiState.Success) {
                        _uiState.value = DiscoverUiState.Error(error.message)
                    }
                }
        }.also { job ->
            // One that was replaced says nothing: the next is on its way.
            job.invokeOnCompletion { if (loading === job || loading == null) _refreshing.value = false }
        }
    }

    fun chooseFacet(id: String) {
        if (_facet.value == id) return
        _facet.value = id
        val page = pages[id]
        if (page != null) {
            loading?.cancel()
            shownFacet = id
            _uiState.value = DiscoverUiState.Success(page)
        } else {
            load(force = true)
        }
    }

    private fun cacheFile(): File {
        val dir = File(context.filesDir, "discover_cache").apply { mkdirs() }
        return File(dir, "home.json")
    }

    private fun saveCache(feed: SpotifyHomeFeed) {
        runCatching { cacheFile().writeText(json.encodeToString(feed)) }
    }

    private fun restoreCache(): Boolean = runCatching {
        val file = cacheFile()
        if (!file.exists()) return false
        val feed = json.decodeFromString<SpotifyHomeFeed>(file.readText())
        if (feed.sections.isEmpty()) return false
        _uiState.value = DiscoverUiState.Success(feed)
        true
    }.getOrDefault(false)

    fun onNotConnected() {
        _facet.value = ""
        shownFacet = ""
        pages.clear()
        if ((_uiState.value as? DiscoverUiState.Success)?.personal != false) load(force = true)
    }
}
