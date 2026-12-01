package com.georgernstgraf.polishedrecognition.service

import kotlin.math.sin

/**
 * #232: the breath level of the action-row blink. The blink itself is a
 * COLOUR wave now (two opaque reds mixed by [PulseColorPolicy.blink]) — the
 * alpha stays at full everywhere, so a partial-alpha red can never composite
 * into pink. This object only maps the animator's linear phase to the level
 * the colour mixes with.
 */
object PulseLevelPolicy {

    const val FULL = 1f

    /**
     * Volume-independent sine blink (#87): maps a linear animator phase in
     * radians to `[floor, ceil]`. The sine eases in/out at the extrema
     * naturally, so the animator needs no interpolator keyframes.
     */
    fun blinkAlpha(phaseRadians: Float, floor: Float, ceil: Float): Float =
        ((floor + ceil) / 2f) + ((ceil - floor) / 2f) * sin(phaseRadians)
}
