package com.mardous.booming

import com.mardous.booming.data.model.Album
import com.mardous.booming.data.model.Song
import com.mardous.booming.online.data.spotify.SpotifyAlbum
import com.mardous.booming.online.data.spotify.SpotifyArtistPage
import com.mardous.booming.online.data.spotify.SpotifySimpleAlbum
import com.mardous.booming.online.data.spotify.SpotifySimpleArtist
import com.mardous.booming.online.data.spotify.SpotifyTrack
import com.mardous.booming.online.spotify.LocalMatch
import com.mardous.booming.online.spotify.ResolvedTracks
import com.mardous.booming.online.spotify.localSongId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMatchTest {

    private fun song(id: Long, title: String, album: String = "Album", seconds: Int = 200, by: String? = "Artist") =
        Song(
            id = id, data = "$id.mp3", title = title, trackNumber = 1, year = 2000, size = 1, duration = seconds * 1000L,
            dateAdded = 0, rawDateModified = 0, albumId = 1, albumName = album, artistId = 1, artistName = "Artist",
            albumArtistName = by, genreName = null
        )

    private fun track(id: String, name: String, album: String = "Album", seconds: Int = 200) =
        SpotifyTrack(id = id, name = name, album = SpotifySimpleAlbum(name = album), durationMs = seconds * 1000)

    private fun album(id: Long, vararg songs: Song) = Album(id, "Artist", songs.first().albumArtistName, 2000, 0, songs.toList())

    private fun release(id: String, name: String) = SpotifyAlbum(id = id, name = name, artistName = "Artist")

    @Test
    fun `a song of the phone is found in the list and keeps its place`() {
        val tracks = listOf(track("a", "One"), track("b", "Two - Remastered 2011"), track("c", "Three"))
        val merged = LocalMatch.merge(tracks, listOf(song(7, "two")))
        assertEquals(listOf(null, 7L, null), merged.map { it.localSongId })
        assertEquals("Two - Remastered 2011", merged[1].name)
    }

    @Test
    fun `another recording of the same name is another song`() {
        val tracks = listOf(track("a", "One", seconds = 200), track("b", "One (Live)", seconds = 205))
        assertTrue(LocalMatch.merge(tracks, listOf(song(1, "One", seconds = 290))).all { it.localSongId == null })
        assertEquals(listOf(1L, null), LocalMatch.merge(tracks, listOf(song(1, "One"))).map { it.localSongId })
    }

    @Test
    fun `a version of a song is not the song`() {
        for (version in listOf("One (Acoustic Version)", "One - Live Version", "One (Remix Edition)")) {
            assertNull(version, LocalMatch.merge(listOf(track("a", version)), listOf(song(1, "One"))).single().localSongId)
            assertNull(version, LocalMatch.merge(listOf(track("a", "One")), listOf(song(1, version))).single().localSongId)
        }
    }

    @Test
    fun `in a playlist each artist has songs of their own`() {
        val library = mapOf("Artist" to listOf(song(1, "Intro"), song(2, "Duet")), "Other" to listOf(song(3, "Intro"), song(2, "Duet")))
        fun by(track: SpotifyTrack, vararg artists: String) = track.copy(artists = artists.map { SpotifySimpleArtist(name = it) })
        val (tracks, songs) = LocalMatch.mergeLibrary(
            listOf(by(track("a", "Intro"), "Other"), by(track("b", "Intro"), "Nobody"), by(track("c", "Duet"), "Artist", "Other"))
        ) { library[it].orEmpty() }
        assertEquals(listOf(3L, null, 2L), tracks.map { it.localSongId })
        assertEquals(setOf(3L, 2L), songs.values.map { it.id }.toSet())
    }

    @Test
    fun `songs without an album are none`() {
        val none = album(-11, song(1, "a", album = ""))
        assertEquals(emptyList<String>(), LocalMatch.releases("Artist", listOf(none), null).albums.map { it.name })
    }

    @Test
    fun `one file is not two tracks`() {
        val tracks = listOf(track("a", "One"), track("b", "One"))
        assertEquals(1, LocalMatch.merge(tracks, listOf(song(1, "One"))).count { it.localSongId != null })
    }

    @Test
    fun `names that are only signs or years are still names`() {
        assertEquals(3L, LocalMatch.merge(listOf(track("a", "1999")), listOf(song(3, "1999"))).single().localSongId)
        assertNull(LocalMatch.merge(listOf(track("a", "???")), listOf(song(3, "!!!"))).single().localSongId)
    }

    @Test
    fun `albums on the phone go first in the one list of albums`() {
        val page = SpotifyArtistPage(
            id = "x", name = "Artist",
            albums = listOf(release("1", "New"), release("2", "Old (Deluxe Edition)"), release("3", "Old")),
            singles = listOf(release("4", "Single"))
        )
        val releases = LocalMatch.releases(
            "Artist", listOf(album(10, song(1, "a", "Old")), album(11, song(2, "b", "Single")), album(12, song(3, "c", "Tape"))), page
        )
        // The very same name is the one that is there, and not the deluxe edition of it.
        assertEquals(listOf("Old", "Tape", "New", "Old (Deluxe Edition)"), releases.albums.map { it.name })
        assertEquals(listOf(10L, 12L, null, null), releases.albums.map { it.local?.id })
        assertEquals(11L, releases.singles.single().local?.id)
    }

    @Test
    fun `without a network there are the albums of the phone`() {
        val releases = LocalMatch.releases(
            "Artist", listOf(album(10, song(1, "a", "Old")), album(11, song(2, "b", "Hits of 2001", by = "Various Artists"))), null
        )
        assertEquals(listOf("Old"), releases.albums.map { it.name })
        assertEquals(listOf("Hits of 2001"), releases.appearsOn.map { it.name })
    }

    @Test
    fun `an album has every song once`() {
        val ofAlbum = listOf(song(1, "One"), song(9, "Hidden track"))
        val elsewhere = listOf(song(1, "One"), song(5, "Two", album = "Best of"))
        val tracks = LocalMatch.albumTracks(listOf(track("a", "One"), track("b", "Two"), track("c", "Three")), elsewhere, ofAlbum)
        assertEquals(listOf("One", "Two", "Three", "Hidden track"), tracks.map { it.name })
        assertEquals(listOf(1L, 5L, null, 9L), tracks.map { it.localSongId })
        assertEquals(listOf(1L, 9L), LocalMatch.albumTracks(emptyList(), elsewhere, ofAlbum).map { it.localSongId })
    }

    @Test
    fun anArtistIsOnlyOneOfTheSameName() {
        assertTrue(LocalMatch.isSameName("Beyoncé", "beyonce"))
        assertTrue(LocalMatch.isSameName("Guns N' Roses", "Guns N Roses"))
        // Alike, and somebody else: their face must not be shown.
        assertFalse(LocalMatch.isSameName("Kolo Vey", "Kolo Veyra"))
        assertFalse(LocalMatch.isSameName("!!!", "..."))
    }

    @Test
    fun aVideoIsRememberedWithTheNextBestOnes() {
        val video = ResolvedTracks.Video("abc", 180_000, "https://i/a|b.jpg", listOf("def", "ghi"))
        assertEquals(video, ResolvedTracks.Video.decode(video.encode()))
        val alone = ResolvedTracks.Video("abc", 0, null, emptyList())
        assertEquals(alone, ResolvedTracks.Video.decode(alone.encode()))
        assertNull(ResolvedTracks.Video.decode("abc|180000"))
    }
}
