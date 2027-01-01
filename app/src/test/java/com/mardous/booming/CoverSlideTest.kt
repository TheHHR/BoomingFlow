package com.mardous.booming

import com.mardous.booming.ui.component.views.CoverSlide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverSlideTest {

    private fun CoverSlide.at(ms: Int) = getInterpolation(ms / CoverSlide.DURATION_MS.toFloat())

    @Test
    fun `it starts at the speed of the finger, in both directions`() {
        for (way in listOf(1, -1)) {
            val slide = CoverSlide().apply { start(1000 * way, 3000f * way) }
            assertEquals(3000f * way, slide.speed, 1f)
            assertEquals(3f, slide.at(1) * 1000, 0.2f)
        }
    }

    @Test
    fun `it never goes too far, however fast the finger was`() {
        val slide = CoverSlide().apply { start(1000, 50_000f) }
        var last = 0f
        for (ms in 8..CoverSlide.DURATION_MS step 8) {
            val now = slide.at(ms)
            assertTrue(now in last..1f)
            last = now
        }
        assertEquals(1f, last, 0f)
        assertEquals(0f, slide.speed, 0f)
    }

    @Test
    fun `a late frame does not make it jump`() {
        val late = CoverSlide().apply { start(1000, 0f) }
        val inTime = CoverSlide().apply { start(1000, 0f) }
        assertEquals(inTime.at(20), late.at(90), 0.0001f)
    }

    @Test
    fun `a slide with nowhere to go is harmless`() {
        val slide = CoverSlide().apply { start(0, 2000f) }
        assertEquals(0f, slide.speed, 0f)
        assertEquals(1f, (1..40).map { slide.at(it * 16) }.last(), 0f)
    }
}
