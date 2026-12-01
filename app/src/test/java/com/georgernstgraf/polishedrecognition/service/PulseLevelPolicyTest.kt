package com.georgernstgraf.polishedrecognition.service

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.PI

/**
 * #232: the breath LEVEL mapper for the action-row blink. The blink is a
 * colour wave (two opaque reds mixed by [PulseColorPolicy.blink]) — the
 * alpha stays at full everywhere, so this object only maps the animator's
 * linear phase to the colour-mix level.
 */
class PulseLevelPolicyTest {

    /** The blink trough keeps some of the bright colour — never full dark. */
    private val floor = 0.3f
    private val ceil = 1f

    @Test
    fun `the level stays inside the floor and ceiling bounds`() {
        assertThat(PulseLevelPolicy.FULL).isEqualTo(1f)
        assertThat(PulseLevelPolicy.blinkAlpha(0f, floor, ceil))
            .isWithin(1e-6f).of(0.65f)
        assertThat(PulseLevelPolicy.blinkAlpha((PI / 2).toFloat(), floor, ceil))
            .isEqualTo(ceil)
        assertThat(PulseLevelPolicy.blinkAlpha((3 * PI / 2).toFloat(), floor, ceil))
            .isWithin(1e-6f).of(floor)
    }

    @Test
    fun `the sine eases symmetrically through the mid phase`() {
        val a = PulseLevelPolicy.blinkAlpha(
            (PI / 6).toFloat(), floor, ceil
        )
        val b = PulseLevelPolicy.blinkAlpha(
            (PI - PI / 6).toFloat(), floor, ceil
        )
        assertThat(a).isWithin(1e-6f).of(b)
        assertThat(a).isGreaterThan(floor)
        assertThat(a).isLessThan(ceil)
    }
}
