package com.mardous.booming.ui.screen.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mardous.booming.online.data.spotify.SpotifyArtistPage
import com.mardous.booming.online.data.spotify.SpotifyClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SpotifyArtistViewModel : ViewModel() {

    /** `null` while it loads, or a failure. */
    private val _page = MutableStateFlow<Result<SpotifyArtistPage>?>(null)
    val page = _page.asStateFlow()

    private var asked: String? = null

    /** Once for each artist, so that coming back shows the page where it was left. */
    fun load(artistId: String, again: Boolean = false) {
        if (artistId.isBlank() || (asked == artistId && !again)) return
        asked = artistId
        _page.value = null
        viewModelScope.launch {
            val page = SpotifyClient.artistPage(artistId)
            page.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            _page.value = page
        }
    }
}
