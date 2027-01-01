package com.mardous.booming.ui.screen.discover

import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.drop
import com.mardous.booming.core.Connectivity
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

    private val _refreshing = MutableStateFlow(false)
    val refreshing = _refreshing.asStateFlow()

    private var loaded = false
    private var loading: Job? = null

    /** The page could not be loaded, and is to be when there is a network again. */
    private var isOutdated = false

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    init {
        if (SpotifyPrefs.isConnected(context)) restoreCache()
        load()
        viewModelScope.launch {
            Connectivity.online.drop(1).filter { it }.collect { if (isOutdated) load(force = true) }
        }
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
            if (shown?.personal != personal) _uiState.value = DiscoverUiState.Loading
            // Asked before the session is restored, Spotify would answer with the public page.
            if (personal) SpotifyClient.getEffectiveToken()
            if (personal && !SpotifyClient.isAuthenticated()) {
                isOutdated = true
                if (_uiState.value !is DiscoverUiState.Success) _uiState.value = DiscoverUiState.Error(null)
                return@launch
            }

            SpotifyClient.home()
                .onSuccess { feed ->
                    isOutdated = false
                    if (feed.sections.isEmpty()) {
                        _uiState.value = DiscoverUiState.Empty
                    } else {
                        _uiState.value = DiscoverUiState.Success(feed, personal)
                        if (personal) saveCache(feed)
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    Log.w("DiscoverViewModel", "The page cannot be loaded", error)
                    isOutdated = true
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
        if ((_uiState.value as? DiscoverUiState.Success)?.personal != false) load(force = true)
    }
}
