package com.mardous.booming

import com.mardous.booming.online.data.spotify.SpotifyTrack
import com.mardous.booming.playback.SavedQueue
import com.mardous.booming.playback.SavedQueues
import com.mardous.booming.playback.SavedSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedQueuesTest {

    private fun queue(name: String, vararg ids: Int) = SavedQueue(name, ids.map { SavedSong(it.toString()) })
    private val SavedQueues.names get() = queues.map { it.name }

    @Test
    fun `the queue played last is in front and keeps the place of the others`() {
        val state = SavedQueues()
            .activate("A").put(queue("A", 1, 2)).place("A", 1, 5_000)
            .activate("B").put(queue("B", 3))
        assertEquals(listOf("B", "A"), state.names)

        val back = state.activate("A")
        assertEquals(listOf("A", "B"), back.names)
        assertEquals(1, back.queues.first().index)
        assertEquals(5_000L, back.queues.first().positionMs)
    }

    @Test
    fun `playing a list again replaces its queue`() {
        val state = SavedQueues().put(queue("A", 1)).put(queue("B", 2)).put(queue("A", 1, 3))
        assertEquals(listOf("B", "A"), state.names)
        assertEquals(2, state.queues.last().songs.size)
    }

    @Test
    fun `saving what plays keeps the songs that are still to come`() {
        val rest = listOf(SpotifyTrack(id = "x", name = "Later"))
        val state = SavedQueues().put(queue("A", 1).copy(after = rest)).activate("A")
            .saveActive(listOf(SavedSong("1"), SavedSong("2")), 1, 9)
        assertEquals(rest, state.queues.single().after)
        assertEquals(2, state.queues.single().songs.size)
    }

    @Test
    fun `a renamed queue keeps its new name when its list is played again`() {
        val state = SavedQueues().put(queue("A", 1)).rename("A", " Mine ").put(queue("A", 1, 2))
        assertEquals("Mine", state.queues.single().shownName)
        assertEquals("A", state.queues.single().name)
        assertEquals("A", state.rename("A", "").queues.single().shownName)
    }

    @Test
    fun `an emptied player has no queue to come back to`() {
        val state = SavedQueues().put(queue("A", 1)).activate("A").saveActive(emptyList(), 0, 0)
        assertNull(state.active)
        assertEquals(listOf("A"), state.names)
    }

    @Test
    fun `the oldest goes first and a removed one is not active`() {
        val full = (0..SavedQueues.MAX_QUEUES).fold(SavedQueues()) { state, i -> state.put(queue("$i", i)) }
        assertEquals(SavedQueues.MAX_QUEUES, full.queues.size)
        assertEquals(false, "0" in full.names)
        assertNull(full.activate("5").remove("5").active)
    }
}
