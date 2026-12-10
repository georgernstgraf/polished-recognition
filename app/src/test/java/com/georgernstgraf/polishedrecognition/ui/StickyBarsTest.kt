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
 * that starts 1000 px down the page, 120-px bars (the copies of one bar are
 * one module, so both are equally high).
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
    fun `a section not taller than its two bars never sticks`() {
        // Exactly two bars: no room to travel between them.
        for (scrollY in listOf(0, 500, 1000, 1500, 5000)) {
            assertThat(top(scrollY, height = 2 * bar)).isEqualTo(0)
            assertThat(bottom(scrollY, height = 2 * bar)).isEqualTo(0)
        }
        // Shorter than two bars: the same.
        assertThat(top(5000, height = bar + 1)).isEqualTo(0)
        assertThat(bottom(5000, height = bar + 1)).isEqualTo(0)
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
            )
        ).isEqualTo(0)
        assertThat(
            StickyBars.bottomTranslation(
                scrollY = 5000,
                windowHeight = window,
                sectionTop = sectionTop,
                sectionHeight = sectionHeight,
                barHeight = 0,
            )
        ).isEqualTo(0)
    }

    // ------------------------------------------------ #270: the visible band

    private fun topBand(scrollY: Int, top: Int = sectionTop, height: Int = sectionHeight) =
        StickyBars.topBand(
            scrollY = scrollY,
            sectionTop = top,
            sectionHeight = height,
            barHeight = bar,
        )

    private fun bottomBand(scrollY: Int, top: Int = sectionTop, height: Int = sectionHeight) =
        StickyBars.bottomBand(
            scrollY = scrollY,
            windowHeight = window,
            sectionTop = top,
            sectionHeight = height,
            barHeight = bar,
        )

    @Test
    fun `the band closes at the pinned top bar's bottom edge`() {
        // Inline (the bar has not reached the window's top): the band is open —
        // the header and stamp above must flow freely.
        assertThat(topBand(scrollY = 0)).isEqualTo(0)
        assertThat(topBand(scrollY = 999)).isEqualTo(0)
        // Pinned: the band starts exactly where the bar ends.
        assertThat(topBand(scrollY = sectionTop)).isEqualTo(bar)
        assertThat(topBand(scrollY = 1500)).isEqualTo(bar)
        assertThat(topBand(scrollY = 2000)).isEqualTo(bar)
        // At its travel limit the bar still stands at the window's top edge —
        // its section's tail (one bar height) follows below it.
        assertThat(topBand(scrollY = sectionTop + sectionHeight - bar)).isEqualTo(bar)
        // Mid-exit the bar slides off; the band follows its visible bottom edge
        // (the section's tail on screen).
        assertThat(topBand(scrollY = sectionTop + sectionHeight - bar / 2))
            .isEqualTo(bar / 2)
        // Fully gone: open again.
        assertThat(topBand(scrollY = sectionTop + sectionHeight)).isEqualTo(0)
        assertThat(topBand(scrollY = 9000)).isEqualTo(0)
    }

    @Test
    fun `the band closes at the pinned bottom bar's top edge`() {
        // Pinned at the window's bottom while the section runs below the edge.
        assertThat(bottomBand(scrollY = 0)).isEqualTo(window - bar)
        assertThat(bottomBand(scrollY = 1500)).isEqualTo(window - bar)
        // Resting exactly at the window's bottom (page end = window bottom):
        // still a mask — beneath it lies nothing.
        assertThat(bottomBand(scrollY = 2000)).isEqualTo(window - bar)
        // Resting INLINE (its section ended inside the window): the band opens —
        // the content below the resting bar is ordinary page content.
        assertThat(bottomBand(scrollY = 2500)).isEqualTo(window)
        // Resting BELOW the window (the section still runs past the edge): the
        // bar is not on screen and must not clip anything.
        assertThat(bottomBand(scrollY = 0, top = 6000)).isEqualTo(window)
        assertThat(bottomBand(scrollY = 1000, top = 6000)).isEqualTo(window)
    }

    @Test
    fun `a short section contributes no band inset - except while its bar passes an edge`() {
        // The short section never sticks, but its bars are still CONTENT that
        // passes the window edges — and while a bar straddles an edge it masks
        // exactly like a pinned one (it is opaque). The top bar straddles the
        // window's top between scrollY 1000 and 1120:
        assertThat(topBand(scrollY = 0, height = 2 * bar)).isEqualTo(0)
        assertThat(topBand(scrollY = 999, height = 2 * bar)).isEqualTo(0)
        assertThat(topBand(scrollY = 1000, height = 2 * bar)).isEqualTo(bar)
        assertThat(topBand(scrollY = 1000 + bar / 2, height = 2 * bar)).isEqualTo(bar / 2)
        assertThat(topBand(scrollY = 1000 + bar, height = 2 * bar)).isEqualTo(0)
        assertThat(topBand(scrollY = 5000, height = 2 * bar)).isEqualTo(0)
        // The bottom bar can never straddle the window's bottom (it would have
        // to sit below its own section): the band stays open.
        for (scrollY in listOf(0, 500, 1000, 1060, 1120, 1500, 5000)) {
            assertThat(bottomBand(scrollY, height = 2 * bar)).isEqualTo(window)
        }
        // Shorter than two bars: the same shape.
        assertThat(topBand(5000, height = bar + 1)).isEqualTo(0)
        assertThat(bottomBand(5000, height = bar + 1)).isEqualTo(window)
    }

    @Test
    fun `an un-laid-out bar contributes no band inset`() {
        assertThat(
            StickyBars.topBand(
                scrollY = 5000,
                sectionTop = sectionTop,
                sectionHeight = sectionHeight,
                barHeight = 0,
            )
        ).isEqualTo(0)
        assertThat(
            StickyBars.bottomBand(
                scrollY = 5000,
                windowHeight = window,
                sectionTop = sectionTop,
                sectionHeight = sectionHeight,
                barHeight = 0,
            )
        ).isEqualTo(window)
    }
}
