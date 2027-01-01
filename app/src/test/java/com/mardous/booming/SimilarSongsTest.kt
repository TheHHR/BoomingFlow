package com.mardous.booming

import com.google.gson.JsonParser
import com.mardous.booming.online.data.innertube.InnerTubeParser
import com.mardous.booming.online.playback.StreamCache
import com.mardous.booming.online.playback.songOfVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SimilarSongsTest {

    @Test
    fun `the name of a video is taken apart`() {
        assertEquals("The Weeknd" to "Blinding Lights", songOfVideo("The Weeknd - Blinding Lights (Official Audio)", "The Weeknd"))
        assertEquals("Luis Fonsi" to "Despacito ft. Daddy Yankee", songOfVideo("Luis Fonsi - Despacito ft. Daddy Yankee", "Luis Fonsi"))
        // What is no label of the video stays.
        assertEquals("Sia" to "Cheap Thrills (Performance Edit)", songOfVideo("Sia - Cheap Thrills (Performance Edit)", "Sia"))
        assertEquals("Googoosh" to "Talagh", songOfVideo("Talagh", "Googoosh - Topic"))
    }

    @Test
    fun `a mix is read without its live streams`() {
        fun video(id: String, length: String?) = """{"playlistPanelVideoRenderer":{"videoId":"$id",
            "title":{"simpleText":"A - $id"},"longBylineText":{"runs":[{"text":"A"}]}
            ${length?.let { ""","lengthText":{"simpleText":"$it"}""" }.orEmpty()}}}"""
        val json = """{"contents":{"twoColumnWatchNextResults":{"playlist":{"playlist":{"contents":[
            ${video("one", "3:24")},${video("live", null)},{"messageRenderer":{}}]}}}}}"""
        val songs = InnerTubeParser.parseMix(JsonParser.parseString(json).asJsonObject)
        assertEquals(listOf("one"), songs.map { it.title })
        assertEquals(204_000L, songs.single().durationMs)
        assertEquals(emptyList<Any>(), InnerTubeParser.parseMix(JsonParser.parseString("{}").asJsonObject))
    }

    @Test
    fun `each file of a video is kept apart`() {
        val url = "https://x.googlevideo.com/videoplayback?expire=1&itag=251&clen=3000&lmt=17&sig=a"
        assertEquals("id:High:251:17:3000", StreamCache.keyOf("id", "High", url))
        assertEquals("id:High:251:17:3000", StreamCache.keyOf("id", "High", url.replace("expire=1", "expire=2")))
        assertEquals("id:High:140:17:3000", StreamCache.keyOf("id", "High", url.replace("251", "140")))
        assertNull(StreamCache.keyOf("id", "High", "https://x.googlevideo.com/videoplayback?itag=251"))
    }
}
