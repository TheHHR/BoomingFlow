package com.mardous.booming

import com.mardous.booming.online.data.sourcepool.TrackMatching
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackMatchingTest {

    private fun score(title: String, artist: String, seconds: Int, video: String, channel: String, videoSeconds: Int) =
        TrackMatching.scoreVideo(title, listOf(artist), seconds * 1000L, video, channel, videoSeconds * 1000L)

    @Test
    fun `the video of the artist wins over uploads of others`() {
        fun rick(video: String, channel: String, length: Int) =
            score("Never Gonna Give You Up", "Rick Astley", 213, video, channel, length)

        val official = rick("Rick Astley - Never Gonna Give You Up (Official Video) (4K Remaster)", "Rick Astley", 214)
        val upload = rick("Rick Astley - Never Gonna Give You Up", "Amazing Lyrics", 214)
        assertTrue(official > upload && upload > 0)
        assertEquals(0, rick("Rick Astley - Never Gonna Give You Up (Karaoke Version)", "Sing King", 213))
        assertEquals(0, rick("Rick Astley - Whenever You Need Somebody", "Rick Astley", 213))
        assertEquals(0, rick("Never Gonna Give You Up", "Somebody Else", 213))
    }

    @Test
    fun `joined channel names and other scripts are recognised`() {
        assertTrue(score("Blinding Lights", "The Weeknd", 200, "Blinding Lights (Official Audio)", "TheWeekndVEVO", 203) > 0)
        assertTrue(score("شب یلدا", "گروه پارسی", 200, "گروه پارسی - شب یلدا", "Music", 201) > 0)
        assertEquals(0, score("شب یلدا", "گروه پارسی", 200, "گروه پارسی - بهار", "Music", 201))
    }

    @Test
    fun `a title with more to say is worth less`() {
        val official = score("Bohemian Rhapsody", "Queen", 354, "Queen – Bohemian Rhapsody (Official Video Remastered)", "Queen Official", 360)
        val lyrics = score("Bohemian Rhapsody", "Queen", 354, "Queen - Bohemian Rhapsody (Lyrics In Spanish & English)", "Queen Fans", 355)
        assertTrue(official > lyrics)
    }

    @Test
    fun `a live recording is not the studio one`() {
        assertEquals(0, score("Yellow", "Coldplay", 266, "Coldplay - Yellow (Live in Madrid)", "Coldplay", 270))
    }
}
