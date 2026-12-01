package com.georgernstgraf.polishedrecognition.service

import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController

/**
 * #213 correction, amended by #232: the owner's red applies to the FONT,
 * never to the IME background — and the blink is an ALPHA wave
 * ([PulseAlphaPolicy]), never a colour wave: the colour is a pure state
 * switch (red while RECORDING, the neutral base in every other state) and
 * the alpha does the pulsing. This is the owner's design decision of
 * 2026-12-01 — a colour wave between two reds was tried in #232 and
 * rejected as unreadable.
 */
object PulseColorPolicy {

    /**
     * The foreground colour for the current state: red while RECORDING, the
     * neutral base colour in every other state (IDLE, PAUSED, PROCESSING).
     */
    fun target(
        state: VoiceSessionController.State,
        base: Int,
        pulse: Int
    ): Int = when (state) {
        VoiceSessionController.State.RECORDING -> pulse
        else -> base
    }
}
