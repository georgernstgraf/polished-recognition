package com.georgernstgraf.polishedrecognition.service

import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #213 correction, amended by #232, scoped by #304 and split by #334: the
 * owner's red belongs ONLY to the pause indicator's inner disc (the rest of
 * the IME bar stays neutral), and the blink is an ALPHA wave, never a colour
 * wave (owner design decision, 2026-12-01). The colour is a pure state
 * switch, pinned here: RECORDING → red, IDLE/PAUSED → the calm base
 * (`colorForeground`, the #333 line role), PROCESSING → the IME foreground
 * base (`textColorPrimary`); when the pulsing ends, the disc is NOT red any
 * more.
 */
class PulseColorPolicyTest {

    private val calm = 0xFF212121.toInt() // an arbitrary colorForeground
    private val foreground = 0xFF424242.toInt() // an arbitrary textColorPrimary
    private val red = 0xFFD50000.toInt() // recording_pulse_red, light variant

    @Test
    fun `recording shows the red inner disc`() {
        assertThat(
            PulseColorPolicy.target(
                VoiceSessionController.State.RECORDING, calm, foreground, red
            )
        ).isEqualTo(red)
    }

    @Test
    fun `calm states and processing pin their own bases - no red can freeze`() {
        for (state in VoiceSessionController.State.entries) {
            val expected = when (state) {
                VoiceSessionController.State.RECORDING -> red
                VoiceSessionController.State.PROCESSING -> foreground
                VoiceSessionController.State.IDLE,
                VoiceSessionController.State.PAUSED -> calm
            }
            assertThat(PulseColorPolicy.target(state, calm, foreground, red))
                .isEqualTo(expected)
        }
    }

    @Test
    fun `the calm base is passed through in pause - not a hard-coded base`() {
        assertThat(
            PulseColorPolicy.target(
                VoiceSessionController.State.PAUSED,
                0xFF123456.toInt(),
                foreground,
                red
            )
        ).isEqualTo(0xFF123456.toInt())
    }

    @Test
    fun `idle and pause share the calm base while processing keeps the foreground`() {
        assertThat(
            PulseColorPolicy.target(
                VoiceSessionController.State.IDLE, calm, foreground, red
            )
        ).isEqualTo(calm)
        assertThat(
            PulseColorPolicy.target(
                VoiceSessionController.State.PAUSED, calm, foreground, red
            )
        ).isEqualTo(calm)
        assertThat(
            PulseColorPolicy.target(
                VoiceSessionController.State.PROCESSING, calm, foreground, red
            )
        ).isEqualTo(foreground)
    }
}
