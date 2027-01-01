package com.mardous.booming

import com.mardous.booming.data.local.AlbumTags
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumTagsTest {

    @Test
    fun `only an album called like its folder has to be looked at`() {
        assertTrue(AlbumTags.isNamedAfterFolder("/storage/emulated/0/Music/song.mp3", "Music"))
        assertTrue(AlbumTags.isNamedAfterFolder("/storage/emulated/0/Music/After Hours/song.mp3", "After Hours"))
        assertFalse(AlbumTags.isNamedAfterFolder("/storage/emulated/0/Music/song.mp3", "After Hours"))
        assertFalse(AlbumTags.isNamedAfterFolder("song.mp3", "Music"))
    }
}
