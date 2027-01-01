package com.mardous.booming.ui.screen.library.search

import com.mardous.booming.extensions.media.albumArtistName
import androidx.annotation.StringRes
import com.mardous.booming.R
import com.mardous.booming.data.local.room.PlaylistWithSongs
import com.mardous.booming.data.local.search.SearchMatcher
import com.mardous.booming.data.local.search.SearchMatcher.SearchableText
import com.mardous.booming.data.model.Album
import com.mardous.booming.data.model.Artist
import com.mardous.booming.data.model.Genre
import com.mardous.booming.data.model.Song
import com.mardous.booming.data.model.search.SearchQuery.FilterMode
import com.mardous.booming.online.data.spotify.SpotifyAlbum
import com.mardous.booming.online.data.spotify.SpotifyArtist
import com.mardous.booming.online.data.spotify.SpotifyPlaylist
import com.mardous.booming.online.data.spotify.SpotifySearchResults
import com.mardous.booming.online.data.spotify.SpotifyTrack

/** The title over a part of the results. [showAll] is set when there is more of it than is shown. */
data class SearchSection(
    @StringRes val titleRes: Int,
    val showAll: FilterMode? = null,
    val clearsRecent: Boolean = false
)

/** Something that was searched before. */
data class RecentSearch(val query: String)

data class SearchState(
    val rows: List<Any> = emptyList(),
    val isLoading: Boolean = false,
    val isEmpty: Boolean = false,
    /** Changes with what is searched, and not when more of the same comes in. */
    val key: String = ""
)

/** What was found for [query], here and on Spotify. */
data class SearchFound(
    val query: String,
    /** Null when everything is searched at once. */
    val mode: FilterMode?,
    val local: Map<FilterMode, List<Any>>,
    val spotify: SpotifySearchResults? = null,
    val isComplete: Boolean = false,
    /** Once shown, the first row stays: it may be about to be tapped when Spotify answers. */
    val top: Any? = null
) {
    val rows: List<Any> by lazy { if (mode != null) rowsOf(mode) else allRows() }

    private fun rowsOf(mode: FilterMode): List<Any> = buildList {
        addAll(local[mode].orEmpty())
        val remote = spotify.of(mode)
        if (remote.isNotEmpty()) {
            add(SearchSection(R.string.spotify_section_title))
            addAll(remote)
        }
    }

    private fun allRows(): List<Any> = buildList {
        // Nothing may move what is there already: with something from the phone, there is no top result later.
        val top = top ?: if (isComplete && local.values.all { it.isEmpty() }) bestOf(query, local, spotify) else null
        if (top != null) {
            add(SearchSection(R.string.search_top_result))
            add(top)
        }
        for (mode in SECTIONS) {
            val few = if (mode == FilterMode.Songs) 5 else 3
            val here = local[mode].orEmpty() - setOfNotNull(top)
            val others = notHere(local[mode].orEmpty(), spotify.of(mode)) - setOfNotNull(top)
            if (here.isEmpty() && others.isEmpty()) continue
            add(SearchSection(mode.titleRes, showAll = mode.takeIf { here.size > few || others.size > few }))
            addAll(here.take(few))
            addAll(others.take(few))
        }
    }

    companion object {
        private val SECTIONS = listOf(
            FilterMode.Songs, FilterMode.Artists, FilterMode.Albums, FilterMode.Playlists, FilterMode.Genres
        )

        /** What fits [query] best, whatever it is. Of two that fit as well, a song goes before an artist. */
        fun bestOf(query: String, local: Map<FilterMode, List<Any>>, spotify: SpotifySearchResults?): Any? {
            val firsts = listOf(FilterMode.Songs, FilterMode.Artists, FilterMode.Albums, FilterMode.Playlists)
                .flatMap { listOfNotNull(local[it]?.firstOrNull(), spotify.of(it).firstOrNull()) }
            return SearchMatcher.filterRanked(firsts, query, ::searchable).firstOrNull() ?: firsts.firstOrNull()
        }

        /** The best of the phone alone, if it is what was asked for and not merely by the one that was. */
        fun sureOf(query: String, local: Map<FilterMode, List<Any>>): Any? =
            bestOf(query, local, null)?.takeIf {
                SearchMatcher.normalizeForSearch(searchable(it).primary).startsWith(SearchMatcher.normalizeForSearch(query))
            }

        /**
         * What of [remote] is not on the phone as well. It stays in the order it came in, which knows what is
         * popular: many songs have the same name.
         */
        fun notHere(local: List<Any>, remote: List<Any>): List<Any> {
            val here = local.mapTo(HashSet(), ::identity)
            return remote.filter { identity(it) !in here }
        }

        private fun identity(item: Any): String = searchable(item).let {
            val artist = it.secondary?.split(',', ';', '&')?.first()
            SearchMatcher.normalizeForSearch(it.primary) + "|" + SearchMatcher.normalizeForSearch(artist.orEmpty())
        }

        private fun searchable(item: Any): SearchableText = when (item) {
            is Song -> SearchableText(item.title, item.artistName, item.albumName)
            is Album -> SearchableText(item.name, item.albumArtistName())
            is Artist -> SearchableText(item.name)
            is Genre -> SearchableText(item.name)
            is PlaylistWithSongs -> SearchableText(item.playlistEntity.playlistName)
            is SpotifyTrack -> SearchableText(item.name, item.artists.joinToString { it.name }, item.album?.name)
            is SpotifyAlbum -> SearchableText(item.name, item.artistName)
            is SpotifyArtist -> SearchableText(item.name)
            is SpotifyPlaylist -> SearchableText(item.name, item.owner?.displayName)
            else -> SearchableText(item.toString())
        }
    }
}

fun SpotifySearchResults?.of(mode: FilterMode): List<Any> = when (mode) {
    FilterMode.Songs -> this?.tracks
    FilterMode.Albums -> this?.albums
    FilterMode.Artists -> this?.artists
    FilterMode.Playlists -> this?.playlists
    FilterMode.Genres -> null
}.orEmpty()
