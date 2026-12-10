package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #267 (epic #249, rules 8-9): the caret rule of the uncapped Raw field,
 * table-tested — the page may only be moved so the caret LINE lies between
 * the sticking bars, and never at all while it already does.
 *
 * Window fixtures: 1000 px high window, a 100 px top bar and a 100 px bottom
 * bar pinned to the edges (free band = 100..900), page at `scrollY = 0` unless
 * a case says otherwise. "Already inside" is the load-bearing half: it is
 * what keeps the page still while a dictation grows by a line it can show.
 */
class WorkbenchCaretPolicyTest {

    private fun target(
        caretTop: Int,
        caretBottom: Int,
        scrollY: Int = 0,
        windowHeight: Int = 1000,
        topOccupied: Int = 100,
        bottomOccupied: Int = 100,
    ) = WorkbenchCaretPolicy.targetScrollY(
        caretTop = caretTop,
        caretBottom = caretBottom,
        scrollY = scrollY,
        windowHeight = windowHeight,
        topOccupied = topOccupied,
        bottomOccupied = bottomOccupied,
    )

    @Test
    fun `a caret line inside the free band moves nothing`() {
        assertThat(target(caretTop = 400, caretBottom = 440)).isNull()
    }

    @Test
    fun `a caret line exactly on both band edges moves nothing`() {
        assertThat(target(caretTop = 100, caretBottom = 900)).isNull()
    }

    @Test
    fun `a caret line hidden behind the top bar scrolls up to its lower edge`() {
        // The caret sits at 40..80, the top bar covers 0..100: the page moves
        // up by 60, so the caret line starts right below the bar.
        assertThat(target(caretTop = 40, caretBottom = 80)).isEqualTo(0)
        assertThat(target(caretTop = 140, caretBottom = 180, scrollY = 100)).isEqualTo(40)
    }

    @Test
    fun `a caret line below the free band scrolls down to its upper edge`() {
        // Bottom bar covers 900..1000: the caret line 860..940 needs 40 px.
        assertThat(target(caretTop = 860, caretBottom = 940)).isEqualTo(40)
    }

    @Test
    fun `the band travels with the scroll position`() {
        // Page at 500: free band = 600..1400 in page coordinates.
        assertThat(target(caretTop = 700, caretBottom = 740, scrollY = 500)).isNull()
        assertThat(target(caretTop = 550, caretBottom = 590, scrollY = 500)).isEqualTo(450)
        assertThat(target(caretTop = 1360, caretBottom = 1440, scrollY = 500)).isEqualTo(540)
    }

    @Test
    fun `no occupied bar means the whole window is free`() {
        assertThat(
            target(caretTop = 10, caretBottom = 50, topOccupied = 0, bottomOccupied = 0)
        ).isNull()
        assertThat(
            target(caretTop = 960, caretBottom = 990, topOccupied = 0, bottomOccupied = 0)
        ).isNull()
        // Without a top bar the caret may sit where the bar would cover it —
        // the same line that NEEDS 60 px of scroll while the bar pins.
        assertThat(target(caretTop = 40, caretBottom = 80, topOccupied = 0)).isNull()
    }

    @Test
    fun `the result is never negative - the scroll range starts at zero`() {
        assertThat(target(caretTop = 20, caretBottom = 60, scrollY = 0)).isEqualTo(0)
    }

    @Test
    fun `a caret line taller than the band moves by the smaller correction`() {
        // Band 100..900; the line is 20..1000: up = 80, down = 100 → up.
        assertThat(target(caretTop = 20, caretBottom = 1000)).isEqualTo(0)
        // The other way round: up = 200, down = 40 → down.
        assertThat(target(caretTop = -100, caretBottom = 940)).isEqualTo(40)
    }

    @Test
    fun `no window and no room leave the page alone`() {
        assertThat(target(caretTop = 500, caretBottom = 540, windowHeight = 0)).isNull()
        // Bars taller than the window: nothing could satisfy the rule.
        assertThat(
            target(caretTop = 500, caretBottom = 540, topOccupied = 600, bottomOccupied = 600)
        ).isNull()
    }

    // ---------------------------------------------- the pinned bars' heights

    @Test
    fun `a bar at the window's top edge occupies its own height`() {
        assertThat(WorkbenchCaretPolicy.topEdgeOccupiedPx(barViewportTop = 0, barHeight = 120))
            .isEqualTo(120)
        // Pinned but partly scrolled out (a translation mid-way): only the
        // visible part counts.
        assertThat(WorkbenchCaretPolicy.topEdgeOccupiedPx(barViewportTop = -30, barHeight = 120))
            .isEqualTo(90)
    }

    @Test
    fun `a bar below the window's top edge occupies nothing there`() {
        assertThat(WorkbenchCaretPolicy.topEdgeOccupiedPx(barViewportTop = 40, barHeight = 120))
            .isEqualTo(0)
        assertThat(WorkbenchCaretPolicy.topEdgeOccupiedPx(barViewportTop = 0, barHeight = 0))
            .isEqualTo(0)
    }

    @Test
    fun `a bar at the window's bottom edge occupies its own height`() {
        assertThat(
            WorkbenchCaretPolicy.bottomEdgeOccupiedPx(
                barViewportTop = 880,
                barHeight = 120,
                windowHeight = 1000,
            )
        ).isEqualTo(120)
        // Halfway off the bottom edge: only the visible part counts.
        assertThat(
            WorkbenchCaretPolicy.bottomEdgeOccupiedPx(
                barViewportTop = 940,
                barHeight = 120,
                windowHeight = 1000,
            )
        ).isEqualTo(60)
    }

    @Test
    fun `a bar above the window's bottom edge occupies nothing there`() {
        assertThat(
            WorkbenchCaretPolicy.bottomEdgeOccupiedPx(
                barViewportTop = 500,
                barHeight = 120,
                windowHeight = 1000,
            )
        ).isEqualTo(0)
        assertThat(
            WorkbenchCaretPolicy.bottomEdgeOccupiedPx(
                barViewportTop = 880,
                barHeight = 0,
                windowHeight = 1000,
            )
        ).isEqualTo(0)
    }
}
