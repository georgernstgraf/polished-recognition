package com.georgernstgraf.polishedrecognition.service

import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #213 correction, amended by #232 and scoped by #304: the owner's red
 * belongs ONLY to the pause indicator's inner disc (the rest of the IME bar
 * stays neutral — foreground colour everywhere), and the blink is an ALPHA
 * wave, never a colour wave (owner design decision, 2026-12-01). The colour
 * is a pure state switch, pinned here: RECORDING → red, every other state
 * (including PAUSED, PROCESSING, IDLE) → the neutral foreground —
 * when the pulsing ends, the disc is NOT red any more.
 */
class PulseColorPolicyTest {

    private val foreground = 0xFF212121.toInt() // neutral foreground, light theme
    private val red = 0xFFD50000.toInt() // recording_pulse_red, light variant

    @Test
    fun `recording shows the red inner disc`() {
        assertThat(
            PulseColorPolicy.target(VoiceSessionController.State.RECORDING, foreground, red)
        ).isEqualTo(red)
    }

    @Test
    fun `every other state pins the neutral foreground - no red can freeze`() {
        for (state in VoiceSessionController.State.entries) {
            if (state == VoiceSessionController.State.RECORDING) continue
            assertThat(PulseColorPolicy.target(state, foreground, red)).isEqualTo(foreground)
        }
    }

    @Test
    fun `the foreground colour is passed through in pause - not a hard-coded base`() {
        assertThat(
            PulseColorPolicy.target(
                VoiceSessionController.State.PAUSED, 0xFF123456.toInt(), red
            )
        ).isEqualTo(0xFF123456.toInt())
    }
}
