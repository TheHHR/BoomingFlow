package com.mardous.booming

import com.mardous.booming.online.data.spotify.SpotifyClient
import com.mardous.booming.online.data.spotify.SpotifyHomeItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentlyPlayedTest {

    /** As Spotify answered in January 2027, shortened. */
    private val found = Json.parseToJsonElement(
        """[
        {"__typename":"AlbumResponseWrapper","_uri":"spotify:album:a","data":{"__typename":"Album","artists":{"items":[{"profile":{"name":"The Weeknd"},"uri":"spotify:artist:w"}]},"coverArt":{"sources":[{"height":300,"url":"https://i/a","width":300}]},"name":"After Hours","uri":"spotify:album:a"}},
        {"__typename":"PlaylistResponseWrapper","_uri":"spotify:playlist:gone","data":{"__typename":"NotFound"}},
        {"__typename":"PodcastOrAudiobookResponseWrapper","_uri":"spotify:show:s","data":{"__typename":"Podcast","name":"Talk","uri":"spotify:show:s"}},
        {"__typename":"ArtistResponseWrapper","_uri":"spotify:artist:w","data":{"__typename":"Artist","profile":{"name":"The Weeknd"},"uri":"spotify:artist:w","visuals":{"avatarImage":{"sources":[{"url":"https://i/w"}]}}}}
        ]"""
    ).jsonArray.map { it.jsonObject }

    @Test
    fun `what was played last comes in that order`() {
        val items = SpotifyClient.recentItems(
            listOf("spotify:artist:w", "spotify:user:me:collection", "spotify:show:s", "spotify:playlist:gone", "spotify:album:a"), found
        )
        assertEquals(listOf("spotify:artist:w", "spotify:user:me:collection", "spotify:album:a"), items.map { it.uri })
        assertEquals(SpotifyHomeItem.LIKED_SONGS_ID, items[1].id)
        assertEquals("After Hours", (items[2] as SpotifyHomeItem.Album).name)
        assertEquals("https://i/w", (items[0] as SpotifyHomeItem.Artist).imageUrl)
    }

    @Test
    fun `nothing played is nothing to show`() {
        assertEquals(emptyList<SpotifyHomeItem>(), SpotifyClient.recentItems(emptyList(), emptyList()))
    }
}
