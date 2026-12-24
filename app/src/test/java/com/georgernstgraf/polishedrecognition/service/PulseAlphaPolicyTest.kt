package com.georgernstgraf.polishedrecognition.service

import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.PI

/**
 * The blink is an OWNER DESIGN DECISION (2026-12-01, #232) whose scope since
 * #304 is the pause indicator's inner disc only: alpha changes ONLY — the
 * colour stays static while the alpha pulses. Pinned here: the alpha follows
 * the breath in RECORDING, scaled to half opacity in PROCESSING, and pins to
 * the calm 30 % in IDLE/PAUSED (#334 — a pause in the dim phase cannot freeze
 * the disc dim, #77); the sine maps the animator phase into [floor, ceil].
 */
class PulseAlphaPolicyTest {

    /** The blink trough keeps the row readable — never fully invisible. */
    private val floor = 0.3f
    private val ceil = 1f

    @Test
    fun `recording pulses with the breath alpha`() {
        assertThat(
            PulseAlphaPolicy.target(VoiceSessionController.State.RECORDING, 0.9f)
        ).isEqualTo(0.9f)
        assertThat(
            PulseAlphaPolicy.target(VoiceSessionController.State.RECORDING, floor)
        ).isEqualTo(floor)
    }

    @Test
    fun `processing pulses the foreground disc at half opacity`() {
        assertThat(
            PulseAlphaPolicy.target(VoiceSessionController.State.PROCESSING, 1f)
        ).isEqualTo(0.5f)
        assertThat(
            PulseAlphaPolicy.target(VoiceSessionController.State.PROCESSING, floor)
        ).isWithin(1e-6f).of(0.15f)
    }

    @Test
    fun `calm states pin thirty percent - a pause cannot freeze the dim`() {
        assertThat(
            PulseAlphaPolicy.target(VoiceSessionController.State.PAUSED, floor)
        ).isEqualTo(PulseAlphaPolicy.CALM)
        assertThat(
            PulseAlphaPolicy.target(VoiceSessionController.State.PAUSED, 0.42f)
        ).isEqualTo(PulseAlphaPolicy.CALM)
        assertThat(
            PulseAlphaPolicy.target(VoiceSessionController.State.IDLE, floor)
        ).isEqualTo(PulseAlphaPolicy.CALM)
        assertThat(PulseAlphaPolicy.CALM).isEqualTo(0.3f)
        assertThat(PulseAlphaPolicy.FULL).isEqualTo(1f)
    }

    @Test
    fun `the sine maps the phase into the floor and ceiling bounds`() {
        assertThat(PulseAlphaPolicy.blinkAlpha(0f, floor, ceil))
            .isWithin(1e-6f).of(0.65f)
        assertThat(PulseAlphaPolicy.blinkAlpha((PI / 2).toFloat(), floor, ceil))
            .isEqualTo(ceil)
        assertThat(PulseAlphaPolicy.blinkAlpha((3 * PI / 2).toFloat(), floor, ceil))
            .isWithin(1e-6f).of(floor)
    }

    @Test
    fun `the sine eases symmetrically through the mid phase`() {
        val a = PulseAlphaPolicy.blinkAlpha(
            (PI / 6).toFloat(), floor, ceil
        )
        val b = PulseAlphaPolicy.blinkAlpha(
            (PI - PI / 6).toFloat(), floor, ceil
        )
        assertThat(a).isWithin(1e-6f).of(b)
        assertThat(a).isGreaterThan(floor)
        assertThat(a).isLessThan(ceil)
    }
}
