package com.georgernstgraf.polishedrecognition.service

import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import kotlin.math.sin

/**
 * The blink policy — an OWNER DESIGN DECISION (2026-12-01, #232): the blink
 * is produced EXCLUSIVELY by alpha changes; the colour stays static and only
 * the alpha pulses. A colour wave between two reds was tried in #232 and
 * rejected — it read as "no blink at all".
 *
 * #232 scope, reduced by #304: ONLY the inner disc of the pause indicator
 * (`PauseIndicatorDrawable`) pulses; the ring is static and the whole bar
 * (config row, action icons, transcript) stays calm at full opacity.
 * RECORDING pulses red at full breath; PROCESSING pulses the foreground disc
 * at half opacity (the breath scaled by [PROCESSING_CEIL]); in the calm
 * states (IDLE, PAUSED) the inner disc is pinned to [CALM] (30 %, #334 — the
 * same opacity as the #333 line role) so a pause during the dim phase cannot
 * freeze it dim (#77).
 */
object PulseAlphaPolicy {

    const val FULL = 1f

    /** #334: IDLE/PAUSED show a calm 30 % disc (like the #333 line role). */
    const val CALM = 0.3f

    /** Owner follow-up (#304): PROCESSING pulses at half foreground opacity. */
    const val PROCESSING_CEIL = 0.5f

    fun target(
        state: VoiceSessionController.State,
        breathAlpha: Float
    ): Float = when (state) {
        VoiceSessionController.State.RECORDING -> breathAlpha
        VoiceSessionController.State.PROCESSING -> breathAlpha * PROCESSING_CEIL
        else -> CALM
    }

    /**
     * Volume-independent sine blink (#87): maps a linear animator phase in
     * radians to `[floor, ceil]`. The sine eases in/out at the extrema
     * naturally, so the animator needs no interpolator keyframes.
     */
    fun blinkAlpha(phaseRadians: Float, floor: Float, ceil: Float): Float =
        ((floor + ceil) / 2f) + ((ceil - floor) / 2f) * sin(phaseRadians)
}
