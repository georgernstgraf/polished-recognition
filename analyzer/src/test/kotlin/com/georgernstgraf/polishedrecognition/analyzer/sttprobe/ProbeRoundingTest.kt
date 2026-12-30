package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #368: engine-wide CPython-exact `roundTo` — half-even on the exact binary
 * value (`BigDecimal(double)`), not the shortest decimal string, so the drift
 * cell `durationS` and every cost/limit rounding matches Python `round()`.
 */
class ProbeRoundingTest {

    @Test
    fun `roundTo matches CPython round on binary-below-tie values`() {
        assertThat(roundTo(137.575, 2)).isEqualTo(137.57)
        assertThat(roundTo(2.675, 2)).isEqualTo(2.67)
        assertThat(roundTo(1.005, 2)).isEqualTo(1.0)
        assertThat(roundTo(1.125, 2)).isEqualTo(1.12)
        assertThat(roundTo(1.135, 2)).isEqualTo(1.14)
    }

    @Test
    fun `roundTo passes non-finite values through unchanged`() {
        assertThat(roundTo(Double.POSITIVE_INFINITY, 2)).isEqualTo(Double.POSITIVE_INFINITY)
        assertThat(roundTo(Double.NEGATIVE_INFINITY, 2)).isEqualTo(Double.NEGATIVE_INFINITY)
        assertThat(roundTo(Double.NaN, 2)).isNaN()
    }

    @Test
    fun `roundTo keeps the harness precision steps`() {
        assertThat(roundTo(0.00746683, 8)).isEqualTo(0.00746683)
        assertThat(roundTo(0.25 + 0.1, 8)).isEqualTo(0.35)
        assertThat(roundTo(137.55, 1)).isEqualTo(137.6)
        assertThat(roundTo(137.45, 1)).isEqualTo(137.4)
    }
}
