package com.georgernstgraf.polishedrecognition.service

import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController

/**
 * #213 correction, amended by #232 and scoped by #304: the owner's red
 * applies to the pause indicator's inner disc only — the rest of the IME bar
 * stays neutral in every state, and the blink is an ALPHA wave
 * ([PulseAlphaPolicy]), never a colour wave. This colour is a pure state
 * switch (red while RECORDING, the foreground/base colour in every other
 * state) and the alpha does the pulsing. This is the owner's design decision
 * of 2026-12-01 — a colour wave between two reds was tried in #232 and
 * rejected as unreadable.
 */
object PulseColorPolicy {

    /**
     * The inner disc's colour for the current state: red while RECORDING, the
     * neutral foreground colour in every other state (IDLE, PAUSED,
     * PROCESSING).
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
