package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #303/#308 — the pure width rule of the opened language dropdown: the widest
 * measured option row plus the popup background padding, floored at the
 * field's minimum width and capped at the screen width.
 */
class LanguageDropdownWidthPolicyTest {

    @Test
    fun `the width follows the widest option, not the selected one`() {
        val width = LanguageDropdownWidthPolicy.maxOptionWidthPx(
            textWidthsPx = listOf(80, 120, 310, 140),
            horizontalPaddingPx = 48,
            minWidthPx = 112,
            maxScreenWidthPx = 1000,
        )
        assertThat(width).isEqualTo(310 + 48)
    }

    @Test
    fun `a short list never goes below the field's minimum width`() {
        val width = LanguageDropdownWidthPolicy.maxOptionWidthPx(
            textWidthsPx = listOf(30, 40),
            horizontalPaddingPx = 48,
            minWidthPx = 112,
            maxScreenWidthPx = 1000,
        )
        assertThat(width).isEqualTo(112)
    }

    @Test
    fun `a long option is capped at the screen width`() {
        val width = LanguageDropdownWidthPolicy.maxOptionWidthPx(
            textWidthsPx = listOf(1200),
            horizontalPaddingPx = 48,
            minWidthPx = 112,
            maxScreenWidthPx = 920,
        )
        assertThat(width).isEqualTo(920)
    }

    @Test
    fun `an empty option list still yields the field's floor`() {
        val width = LanguageDropdownWidthPolicy.maxOptionWidthPx(
            textWidthsPx = emptyList(),
            horizontalPaddingPx = 48,
            minWidthPx = 112,
            maxScreenWidthPx = 920,
        )
        assertThat(width).isEqualTo(112)
    }

    @Test
    fun `the longest non-monospace entry wins with the measured row and background padding`() {
        // #308: the row measurement already carries the label's own padding
        // and the safety margin; the policy adds only the popup background
        // padding. "LLM, keep language" is the longest built-in option.
        val width = LanguageDropdownWidthPolicy.maxOptionWidthPx(
            textWidthsPx = listOf(150, 380, 170),
            horizontalPaddingPx = 12,
            minWidthPx = 168,
            maxScreenWidthPx = 1032,
        )
        assertThat(width).isEqualTo(380 + 12)
    }

    @Test
    fun `a non-positive screen cap does not clamp away the floor`() {
        val width = LanguageDropdownWidthPolicy.maxOptionWidthPx(
            textWidthsPx = listOf(200),
            horizontalPaddingPx = 48,
            minWidthPx = 112,
            maxScreenWidthPx = 0,
        )
        assertThat(width).isEqualTo(248)
    }
}
