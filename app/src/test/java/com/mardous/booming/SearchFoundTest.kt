package com.mardous.booming

import com.mardous.booming.data.model.search.SearchQuery.FilterMode
import com.mardous.booming.online.data.spotify.SpotifyArtist
import com.mardous.booming.online.data.spotify.SpotifySearchResults
import com.mardous.booming.online.data.spotify.SpotifySimpleArtist
import com.mardous.booming.online.data.spotify.SpotifyTrack
import com.mardous.booming.ui.screen.library.search.SearchFound
import com.mardous.booming.ui.screen.library.search.SearchSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchFoundTest {

    private fun track(id: String, name: String, artist: String) =
        SpotifyTrack(id = id, name = name, artists = listOf(SpotifySimpleArtist(name = artist)))

    private val weeknd = SpotifyArtist("w", "The Weeknd", null)
    private val songs = (1..8).map { track("$it", "Song $it", "The Weeknd") }

    @Test
    fun `an artist goes before the songs of that artist`() {
        val spotify = SpotifySearchResults(tracks = songs, artists = listOf(weeknd))
        assertEquals(weeknd, SearchFound.bestOf("the weeknd", emptyMap(), spotify))
        val rows = SearchFound("the weeknd", null, emptyMap(), spotify, isComplete = true).rows
        assertEquals(weeknd, rows[1])
        // It is not there a second time, and of the songs there are more than are shown.
        assertEquals(1, rows.count { it == weeknd })
        assertEquals(5, rows.count { it is SpotifyTrack })
        assertEquals(FilterMode.Songs, rows.filterIsInstance<SearchSection>().first { it.titleRes == R.string.songs_label }.showAll)
    }

    @Test
    fun `a popular song goes before an artist of its name`() {
        val song = track("1", "Blinding Lights", "The Weeknd")
        val spotify = SpotifySearchResults(
            tracks = listOf(song, track("2", "Blinding Lights", "Loi")),
            artists = listOf(SpotifyArtist("b", "Blinding Lights", null))
        )
        assertEquals(song, SearchFound.bestOf("blinding lights", emptyMap(), spotify))
    }

    @Test
    fun `while Spotify is silent only a sure match is on top`() {
        val local = mapOf(FilterMode.Songs to listOf(track("1", "Blinding Lights", "The Weeknd")))
        assertNull(SearchFound.sureOf("the weeknd", local))
        assertEquals(local.values.single().single(), SearchFound.sureOf("blinding", local))
    }

    @Test
    fun `what comes late from Spotify moves nothing of the phone`() {
        val local = mapOf(FilterMode.Songs to (1..7).map { track("l$it", "Here $it", "The Weeknd") })
        val early = SearchFound("the weeknd", null, local)
        val late = early.copy(spotify = SpotifySearchResults(tracks = songs, artists = listOf(weeknd)), isComplete = true)
        assertEquals(early.rows, late.rows.take(early.rows.size))
        assertEquals(songs.take(5), late.rows.drop(early.rows.size).take(5))
    }

    @Test
    fun `the top result stays when more comes in`() {
        val found = SearchFound("song", null, emptyMap(), SpotifySearchResults(tracks = songs), top = songs[3])
        assertEquals(songs[3], found.copy(spotify = SpotifySearchResults(tracks = songs, artists = listOf(SpotifyArtist("s", "Song", null)))).rows[1])
    }

    @Test
    fun `what is on the phone is not shown again from Spotify`() {
        val here = track("local", "Talagh", "Googoosh")
        val there = track("remote", "talagh", "Googoosh, Hassan")
        assertEquals(emptyList<Any>(), SearchFound.notHere(listOf(here), listOf(there)))
    }

    @Test
    fun `nothing is found`() {
        assertNull(SearchFound.bestOf("x", emptyMap(), null))
        assertEquals(emptyList<Any>(), SearchFound("x", null, emptyMap()).rows)
    }
}
