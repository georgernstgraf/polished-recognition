package com.georgernstgraf.polishedrecognition.service

import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #213 correction, amended by #232: the owner's red belongs to the FONT,
 * never to the IME background — and the blink is an ALPHA wave, never a
 * colour wave (owner design decision, 2026-12-01). The colour is a pure
 * state switch, pinned here: RECORDING → red, every other state (including
 * PAUSED, PROCESSING, IDLE) → the neutral base — the owner's explicit
 * requirement: when the pulsing ends, the font is NOT red any more.
 */
class PulseColorPolicyTest {

    private val base = 0xFF212121.toInt() // neutral text colour, light theme
    private val red = 0xFFD50000.toInt() // recording_pulse_red, light variant

    @Test
    fun `recording shows the red font`() {
        assertThat(
            PulseColorPolicy.target(VoiceSessionController.State.RECORDING, base, red)
        ).isEqualTo(red)
    }

    @Test
    fun `every other state pins the neutral base - no red can freeze`() {
        for (state in VoiceSessionController.State.entries) {
            if (state == VoiceSessionController.State.RECORDING) continue
            assertThat(PulseColorPolicy.target(state, base, red)).isEqualTo(base)
        }
    }
}
