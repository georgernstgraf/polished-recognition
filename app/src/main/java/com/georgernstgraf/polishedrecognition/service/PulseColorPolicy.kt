package com.georgernstgraf.polishedrecognition.service

import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController

/**
 * #213 correction, amended by #232, scoped by #304 and split by #334: the
 * owner's red applies to the pause indicator's inner disc only — the rest of
 * the IME bar stays neutral in every state, and the blink is an ALPHA wave
 * ([PulseAlphaPolicy]), never a colour wave. This colour is a pure state
 * switch and the alpha does the pulsing. This is the owner's design decision
 * of 2026-12-01 — a colour wave between two reds was tried in #232 and
 * rejected as unreadable.
 *
 * #334: the calm states (IDLE, PAUSED) take their own base — the theme's
 * `colorForeground` (the #333 line role; its 30 % alpha comes from
 * [PulseAlphaPolicy.CALM]) — while PROCESSING keeps the IME foreground
 * (`textColorPrimary`) and RECORDING the recording red.
 */
object PulseColorPolicy {

    /**
     * The inner disc's colour for the current state: red while RECORDING, the
     * calm base (`colorForeground`) in IDLE/PAUSED, the IME foreground base
     * (`textColorPrimary`) in PROCESSING.
     */
    fun target(
        state: VoiceSessionController.State,
        calmBase: Int,
        foregroundBase: Int,
        pulse: Int
    ): Int = when (state) {
        VoiceSessionController.State.RECORDING -> pulse
        VoiceSessionController.State.PROCESSING -> foregroundBase
        else -> calmBase
    }
}
