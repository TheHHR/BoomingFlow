package com.mardous.booming.ui.component.views

import android.view.animation.Interpolator
import kotlin.math.exp

/**
 * How a cover slides into place: a spring that starts at the speed the cover already has (that of the
 * finger, or of the slide it takes over from), and comes to rest without going too far.
 */
class CoverSlide : Interpolator {

    private var distance = 0
    private var startSpeed = 0f
    private var time = SLIDE_S
    private var lastInput = 0f

    /** In pixels per second. */
    val speed: Float
        get() = if (time >= SLIDE_S) 0f else {
            distance * exp(-STIFFNESS * time) * (startSpeed + STIFFNESS * (STIFFNESS - startSpeed) * time)
        }

    fun start(distance: Int, speed: Float) {
        this.distance = distance
        startSpeed = if (distance == 0) 0f else (speed / distance).coerceIn(-STIFFNESS, STIFFNESS)
        time = 0f
        lastInput = 0f
    }

    override fun getInterpolation(input: Float): Float {
        // A frame that comes late holds the cover up for a moment, instead of making it jump.
        time += ((input - lastInput) * DURATION_MS / 1000f).coerceAtMost(MAX_STEP_S)
        lastInput = input
        return if (time >= SLIDE_S) 1f else covered(time) / covered(SLIDE_S)
    }

    private fun covered(t: Float) = 1f - (1f + (STIFFNESS - startSpeed) * t) * exp(-STIFFNESS * t)

    companion object {
        private const val STIFFNESS = 16f
        private const val SLIDE_S = 0.5f
        private const val MAX_STEP_S = 0.02f

        /** Longer than the slide itself, for the time that late frames take. */
        const val DURATION_MS = 650
    }
}
