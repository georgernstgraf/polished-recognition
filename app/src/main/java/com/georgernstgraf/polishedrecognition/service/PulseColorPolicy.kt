package com.georgernstgraf.polishedrecognition.service

import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController

/**
 * #213 correction, amended by #232: the owner's red applies to the FONT,
 * never to the IME background. The blink is no longer an ALPHA wave — red at
 * partial alpha composites into pink over the light bar ("grausliches
 * Rosa") — but a colour wave between two OPAQUE reds
 * ([blink]: bright ↔ dark, sine-driven via [PulseLevelPolicy.blinkAlpha]).
 * Outside RECORDING the neutral base pins back; a pause mid-pulse therefore
 * leaves no red anywhere, and no transparency mix can ever wash the red out.
 */
object PulseColorPolicy {

    /**
     * The static foreground colour for the current state: red while
     * RECORDING, the neutral base colour in every other state (IDLE, PAUSED,
     * PROCESSING). This is the CONFIG row's and the transcript's colour —
     * they never blink (#232: only the action row blinks).
     */
    fun target(
        state: VoiceSessionController.State,
        base: Int,
        pulse: Int
    ): Int = when (state) {
        VoiceSessionController.State.RECORDING -> pulse
        else -> base
    }

    /**
     * #232: the ACTION row's colour — the blink. While RECORDING the breath
     * `level` (the sine-mapped value from [PulseLevelPolicy.blinkAlpha], 0 =
     * trough, 1 = peak) mixes `dark` → `bright`; both are opaque, so the row
     * keeps full contrast at every phase. Outside RECORDING the neutral base
     * pins back (a pause in the trough leaves no red).
     */
    fun blink(
        state: VoiceSessionController.State,
        level: Float,
        base: Int,
        dark: Int,
        bright: Int
    ): Int = when (state) {
        VoiceSessionController.State.RECORDING -> mix(dark, bright, level)
        else -> base
    }

    /** Straight per-channel lerp, alpha forced opaque. */
    internal fun mix(from: Int, to: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        fun channel(shift: Int): Int {
            val a = (from shr shift) and 0xFF
            val b = (to shr shift) and 0xFF
            return (a + (b - a) * f).toInt()
        }
        return (0xFF shl 24) or
            (channel(16) shl 16) or
            (channel(8) shl 8) or
            channel(0)
    }
}
