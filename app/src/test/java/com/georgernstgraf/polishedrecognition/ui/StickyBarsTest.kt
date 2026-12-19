package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #266/#302 — the sticky bar's arithmetic, with NUMBERS
 * (`pitfalls/testing.md`).
 *
 * #302 Q2: only the TOP bar remains and sticks over the WHOLE page range
 * (`raw_bar_top` to the bottom edge of `workbench_content`), `heldBars = 1`.
 * The bottom-bar arithmetic is deleted with the bar.
 */
class StickyBarsTest {

    private val sectionTop = 1000
    private val sectionHeight = 3000
    private val bar = 120

    private fun top(scrollY: Int, top: Int = sectionTop, height: Int = sectionHeight) =
        StickyBars.topTranslation(
            scrollY = scrollY,
            sectionTop = top,
            sectionHeight = height,
            barHeight = bar,
            heldBars = 1,
        )

    @Test
    fun `the top bar rests where the page put it above its range`() {
        assertThat(top(scrollY = 0)).isEqualTo(0)
        assertThat(top(scrollY = 600)).isEqualTo(0)
        assertThat(top(scrollY = sectionTop)).isEqualTo(0)
    }

    @Test
    fun `the top bar follows the scroll once inside its range`() {
        assertThat(top(scrollY = sectionTop + 1)).isEqualTo(1)
        assertThat(top(scrollY = 1500)).isEqualTo(500)
        assertThat(top(scrollY = 2000)).isEqualTo(1000)
        assertThat(top(scrollY = sectionTop + sectionHeight - bar - 1))
            .isEqualTo(sectionHeight - bar - 1)
    }

    @Test
    fun `the top bar stops at the last bar height of its range`() {
        assertThat(top(scrollY = sectionTop + sectionHeight - bar))
            .isEqualTo(sectionHeight - bar)
        assertThat(top(scrollY = sectionTop + sectionHeight)).isEqualTo(sectionHeight - bar)
        assertThat(top(scrollY = 9000)).isEqualTo(sectionHeight - bar)
    }

    @Test
    fun `a range not taller than its ONE bar never sticks`() {
        for (scrollY in listOf(0, 500, 1000, 1500, 5000)) {
            assertThat(top(scrollY, height = bar)).isEqualTo(0)
        }
        assertThat(top(5000, height = bar - 1)).isEqualTo(0)
    }

    @Test
    fun `a range of TWO bar heights never sticks in the two-bar arithmetic`() {
        for (scrollY in listOf(0, 500, 1000, 1500, 5000)) {
            assertThat(
                StickyBars.topTranslation(
                    scrollY = scrollY,
                    sectionTop = 0,
                    sectionHeight = 2 * bar,
                    barHeight = bar,
                    heldBars = 2,
                )
            ).isEqualTo(0)
        }
        assertThat(
            StickyBars.topTranslation(
                scrollY = 500,
                sectionTop = 0,
                sectionHeight = 2 * bar + 1,
                barHeight = bar,
                heldBars = 2,
            )
        ).isEqualTo(500.coerceAtMost(bar + 1))
    }

    @Test
    fun `a range that holds ONE bar sticks once it is taller than that bar`() {
        val single = bar + 1
        assertThat(
            StickyBars.topTranslation(
                scrollY = 5000,
                sectionTop = 0,
                sectionHeight = bar,
                barHeight = bar,
                heldBars = 1,
            )
        ).isEqualTo(0)
        assertThat(
            StickyBars.topTranslation(
                scrollY = 5000,
                sectionTop = 0,
                sectionHeight = single,
                barHeight = bar,
                heldBars = 1,
            )
        ).isEqualTo(1)
    }

    @Test
    fun `a bar that has not been laid out yet moves nothing`() {
        assertThat(top(5000, height = sectionHeight)).isEqualTo(sectionHeight - bar)
        assertThat(
            StickyBars.topTranslation(
                scrollY = 5000,
                sectionTop = sectionTop,
                sectionHeight = sectionHeight,
                barHeight = 0,
                heldBars = 1,
            )
        ).isEqualTo(0)
    }
}
