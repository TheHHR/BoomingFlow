package com.mardous.booming

import com.kyant.m3color.hct.Hct
import com.mardous.booming.core.palette.PaletteProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverAccentTest {

    private fun cover(vararg parts: Pair<Long, Int>) =
        parts.flatMap { (color, count) -> List(count) { color.toInt() } }.toIntArray()

    @Test
    fun `a dark background does not vote for its own hue`() {
        // Near black with a purple tint, a few purple lights, and an orange that is really seen.
        val accent = PaletteProcessor.accentOf(
            cover(0xFF1D1520 to 7000, 0xFF242633 to 1000, 0xFF653AB6 to 100, 0xFFD08A4A to 1900)
        )
        assertTrue(Hct.fromInt(accent).hue in 40.0..90.0)
    }

    @Test
    fun `a purple cover stays purple`() {
        val accent = PaletteProcessor.accentOf(cover(0xFF101010 to 5000, 0xFF8C3996 to 5000))
        assertTrue(Hct.fromInt(accent).hue in 310.0..345.0)
    }

    @Test
    fun `hardly any color is none`() {
        assertEquals(0, PaletteProcessor.accentOf(cover(0xFF202020 to 9900, 0xFFE04040 to 100)))
    }
}
