package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #266 — the sticky bars' arithmetic, with NUMBERS (`pitfalls/testing.md`:
 * Robolectric reports the same height for every text, so a rule asserted
 * against rendered geometry would pin a lie; the screen half lives in
 * [WorkbenchStickyBarsTest], this half is the whole contract).
 *
 * The fixture is one real page shape: a 2000-px window, a 3000-px section
 * that starts 1000 px down the page, 120-px bars. Since #291 each field holds
 * ONE bar, so the helpers pass `heldBars = 1`.
 */
class StickyBarsTest {

    private val window = 2000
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

    private fun bottom(
        scrollY: Int,
        top: Int = sectionTop,
        height: Int = sectionHeight,
    ) = StickyBars.bottomTranslation(
        scrollY = scrollY,
        windowHeight = window,
        sectionTop = top,
        sectionHeight = height,
        barHeight = bar,
        heldBars = 1,
    )

    // ------------------------------------------------------------- top bar

    @Test
    fun `the top bar rests where the page put it above its section`() {
        // Before the section reaches the window's top edge: untouched.
        assertThat(top(scrollY = 0)).isEqualTo(0)
        assertThat(top(scrollY = 600)).isEqualTo(0)
        // Exactly at the edge: still its natural place.
        assertThat(top(scrollY = sectionTop)).isEqualTo(0)
    }

    @Test
    fun `the top bar follows the scroll once inside its section`() {
        assertThat(top(scrollY = sectionTop + 1)).isEqualTo(1)
        assertThat(top(scrollY = 1500)).isEqualTo(500)
        assertThat(top(scrollY = 2000)).isEqualTo(1000)
        assertThat(top(scrollY = sectionTop + sectionHeight - bar - 1))
            .isEqualTo(sectionHeight - bar - 1)
    }

    @Test
    fun `the top bar stops at the last bar height of its section`() {
        assertThat(top(scrollY = sectionTop + sectionHeight - bar))
            .isEqualTo(sectionHeight - bar)
        // Past the section: it never leaves its field.
        assertThat(top(scrollY = sectionTop + sectionHeight)).isEqualTo(sectionHeight - bar)
        assertThat(top(scrollY = 9000)).isEqualTo(sectionHeight - bar)
    }

    // ---------------------------------------------------------- bottom bar

    @Test
    fun `the bottom bar hangs on the window bottom while its section runs below it`() {
        // The section's end is 2000 px below the window's bottom at scrollY 0.
        assertThat(bottom(scrollY = 0)).isEqualTo(-2000)
        assertThat(bottom(scrollY = 500)).isEqualTo(-1500)
        assertThat(bottom(scrollY = 1000)).isEqualTo(-1000)
        // Its natural place and the window's bottom coincide here.
        assertThat(bottom(scrollY = 2000)).isEqualTo(0)
    }

    @Test
    fun `the bottom bar stays where the page put it once its section ends inside the window`() {
        // The `min(…, 0)`: a short page is never pushed downwards.
        assertThat(bottom(scrollY = 2500)).isEqualTo(0)
        assertThat(bottom(scrollY = 9000)).isEqualTo(0)
    }

    @Test
    fun `the bottom bar never rises above its section's first bar`() {
        // A section far below the fold: without the lower bound the bar would
        // be pulled up to the window's bottom edge, leaving its field.
        val farTop = 3000
        assertThat(bottom(scrollY = 0, top = farTop)).isEqualTo(-(sectionHeight - bar))
        assertThat(bottom(scrollY = 1000, top = farTop)).isEqualTo(-(sectionHeight - bar))
        // From here on the pin is free again.
        assertThat(bottom(scrollY = farTop + bar - window, top = farTop))
            .isEqualTo(-(sectionHeight - bar))
        assertThat(bottom(scrollY = farTop + bar - window + 100, top = farTop))
            .isEqualTo(-(sectionHeight - bar) + 100)
    }

    // ------------------------------------------------------- the short case

    @Test
    fun `a section not taller than its ONE bar never sticks`() {
        // #291: each range holds ONE bar — a range of one bar height has
        // nowhere to travel; one pixel more does.
        for (scrollY in listOf(0, 500, 1000, 1500, 5000)) {
            assertThat(top(scrollY, height = bar)).isEqualTo(0)
            assertThat(bottom(scrollY, height = bar)).isEqualTo(0)
        }
        // Shorter than one bar: the same.
        assertThat(top(5000, height = bar - 1)).isEqualTo(0)
        assertThat(bottom(5000, height = bar - 1)).isEqualTo(0)
    }

    @Test
    fun `a range of TWO bar heights never sticks in the two-bar arithmetic`() {
        // #288 arithmetic kept as an explicit case (plan N10): with
        // `heldBars = 2` a range of two bar heights is still "too short" and
        // moves nothing; one pixel more travels.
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
            assertThat(
                StickyBars.bottomTranslation(
                    scrollY = scrollY,
                    windowHeight = window,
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
        // #288: the Polished field holds ONE bar (its bottom one) — the guard
        // must not demand room for a pair that is not there. A range of one
        // bar height has nowhere to travel; one pixel more does.
        val single = bar + 1
        // A window of zero height puts the range entirely below the fold, so
        // the bar is pulled up to its range's top — the lower bound.
        assertThat(
            StickyBars.bottomTranslation(
                scrollY = 0,
                windowHeight = 0,
                sectionTop = 0,
                sectionHeight = bar,
                barHeight = bar,
                heldBars = 1,
            )
        ).isEqualTo(0)
        assertThat(
            StickyBars.bottomTranslation(
                scrollY = 0,
                windowHeight = 0,
                sectionTop = 0,
                sectionHeight = single,
                barHeight = bar,
                heldBars = 1,
            )
        ).isEqualTo(-(single - bar))
        // #291: the top bar's ONE-bar case (the Raw range): one bar height is
        // still too short, one pixel more follows the scroll.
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
        assertThat(
            StickyBars.bottomTranslation(
                scrollY = 5000,
                windowHeight = window,
                sectionTop = sectionTop,
                sectionHeight = sectionHeight,
                barHeight = 0,
                heldBars = 1,
            )
        ).isEqualTo(0)
    }
}
