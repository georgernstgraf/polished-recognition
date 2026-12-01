package com.georgernstgraf.polishedrecognition.service

import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #213 correction, amended by #232: the owner's red belongs to the FONT,
 * never to the IME background — and since #232 the blink is a colour wave
 * between two OPAQUE reds, not an alpha pulse. Pinned here:
 *
 * - [PulseColorPolicy.target] — the CONFIG row's and the transcript's static
 *   colour: red while RECORDING, the neutral base in every other state (the
 *   owner's explicit requirement: when the pulsing ends, the font is NOT red
 *   any more).
 * - [PulseColorPolicy.blink] — the ACTION row's wave: bright at the peak,
 *   dark at the trough, always opaque; the neutral base outside RECORDING.
 */
class PulseColorPolicyTest {

    private val base = 0xFF212121.toInt() // neutral text colour, light theme
    private val bright = 0xFFD50000.toInt() // recording_pulse_red_bright, light
    private val dark = 0xFF7F0808.toInt() // recording_pulse_red_dark, light

    // ---------------------------------------------------------------- target

    @Test
    fun `recording shows the red font`() {
        assertThat(
            PulseColorPolicy.target(VoiceSessionController.State.RECORDING, base, bright)
        ).isEqualTo(bright)
    }

    @Test
    fun `every other state pins the neutral base — no red can freeze`() {
        for (state in VoiceSessionController.State.entries) {
            if (state == VoiceSessionController.State.RECORDING) continue
            assertThat(PulseColorPolicy.target(state, base, bright)).isEqualTo(base)
        }
    }

    // ----------------------------------------------------------------- blink

    @Test
    fun `the blink wave reaches bright at the peak and dark at the trough`() {
        assertThat(
            PulseColorPolicy.blink(
                VoiceSessionController.State.RECORDING, 1f, base, dark, bright
            )
        ).isEqualTo(bright)
        assertThat(
            PulseColorPolicy.blink(
                VoiceSessionController.State.RECORDING, 0f, base, dark, bright
            )
        ).isEqualTo(dark)
    }

    @Test
    fun `the blink wave stays between the two reds — never a transparency mix`() {
        val mid = PulseColorPolicy.blink(
            VoiceSessionController.State.RECORDING, 0.65f, base, dark, bright
        )
        // Between dark and bright in every channel, fully opaque.
        for (shift in intArrayOf(16, 8, 0)) {
            val darkChannel = (dark shr shift) and 0xFF
            val brightChannel = (bright shr shift) and 0xFF
            val midChannel = (mid shr shift) and 0xFF
            assertThat(midChannel).isAtLeast(minOf(darkChannel, brightChannel))
            assertThat(midChannel).isAtMost(maxOf(darkChannel, brightChannel))
        }
        assertThat((mid ushr 24) and 0xFF).isEqualTo(0xFF)
    }

    @Test
    fun `outside recording the blink pins the neutral base`() {
        for (state in VoiceSessionController.State.entries) {
            if (state == VoiceSessionController.State.RECORDING) continue
            assertThat(
                PulseColorPolicy.blink(state, 0.42f, base, dark, bright)
            ).isEqualTo(base)
        }
    }

    @Test
    fun `the mix coerces an out-of-range level`() {
        assertThat(
            PulseColorPolicy.blink(
                VoiceSessionController.State.RECORDING, 2f, base, dark, bright
            )
        ).isEqualTo(bright)
        assertThat(
            PulseColorPolicy.blink(
                VoiceSessionController.State.RECORDING, -1f, base, dark, bright
            )
        ).isEqualTo(dark)
    }
}
