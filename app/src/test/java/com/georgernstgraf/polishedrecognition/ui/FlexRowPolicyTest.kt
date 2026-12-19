package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

/**
 * #295 — the pure flex-row arithmetic with NUMBERS (`pitfalls/testing.md`:
 * Robolectric cannot measure text widths, so the wrap and the space-between
 * division are pinned here).
 *
 * Division = line packing (`rows`) AND integer free-space division
 * (`g = F / k`, `r = F % k`). Palindrome = the pairwise outside-in remainder
 * distribution with its total tie-break (left of the two middle gaps for even
 * `k` and odd remainder).
 */
class FlexRowPolicyTest {

    // ---------------------------------------------------------------- rows

    @Test
    fun `rows pack in order and break when the next child would overflow`() {
        val rows = FlexRowPolicy.rows(listOf(100, 100, 100, 100), availablePx = 250)
        assertWithMessage("three 100-wide children fit in 250, the fourth wraps")
            .that(rows).isEqualTo(
                listOf(
                    FlexRowPolicy.Row(listOf(0, 1)),
                    FlexRowPolicy.Row(listOf(2, 3)),
                )
            )
    }

    @Test
    fun `an exact fit stays on the line and one pixel more wraps`() {
        val exact = FlexRowPolicy.rows(listOf(100, 150), availablePx = 250)
        assertWithMessage("100 + 150 == 250 is not an overflow — one line")
            .that(exact).isEqualTo(listOf(FlexRowPolicy.Row(listOf(0, 1))))

        val over = FlexRowPolicy.rows(listOf(100, 151), availablePx = 250)
        assertWithMessage("100 + 151 > 250 wraps after the first child")
            .that(over).isEqualTo(
                listOf(FlexRowPolicy.Row(listOf(0)), FlexRowPolicy.Row(listOf(1)))
            )
    }

    @Test
    fun `a single child that is wider than the row stays alone on its own line and is clamped`() {
        val rows = FlexRowPolicy.rows(listOf(400, 100), availablePx = 250)
        assertWithMessage("an over-wide child never shares a line")
            .that(rows).isEqualTo(
                listOf(FlexRowPolicy.Row(listOf(0)), FlexRowPolicy.Row(listOf(1)))
            )
        assertWithMessage("the laid-out width is clamped to the available width")
            .that(FlexRowPolicy.fittedWidth(400, 250)).isEqualTo(250)
        assertWithMessage("a narrower child keeps its width")
            .that(FlexRowPolicy.fittedWidth(100, 250)).isEqualTo(100)
    }

    @Test
    fun `a GONE child (width 0) is skipped and counts for no line and no gap`() {
        val rows = FlexRowPolicy.rows(listOf(100, 0, 100, -5, 100), availablePx = 250)
        assertWithMessage("only the three visible children are packed")
            .that(rows).isEqualTo(
                listOf(
                    FlexRowPolicy.Row(listOf(0, 2)),
                    FlexRowPolicy.Row(listOf(4)),
                )
            )
    }

    @Test
    fun `a full-width child breaks the row before and after it`() {
        // #303: the portrait row-break hairline is a match_parent child
        // (`width == available`). It sits ALONE in its own row; the partial
        // row before it closes, and the next child opens a fresh row.
        val rows = FlexRowPolicy.rows(listOf(48, 48, 48, 250, 48, 48), availablePx = 250)
        assertWithMessage("the full-width child owns its row on both sides")
            .that(rows).isEqualTo(
                listOf(
                    FlexRowPolicy.Row(listOf(0, 1, 2)),
                    FlexRowPolicy.Row(listOf(3)),
                    FlexRowPolicy.Row(listOf(4, 5)),
                )
            )
        // The 250-wide line spans the full available width at x = 0.
        assertWithMessage("a full-width row sits at the left edge")
            .that(FlexRowPolicy.positions(listOf(250), 250)).isEqualTo(listOf(0))
    }

    @Test
    fun `no visible child means no row`() {
        assertThatRows(FlexRowPolicy.rows(listOf(0, 0), availablePx = 250)).isEmpty()
    }

    private fun assertThatRows(rows: List<FlexRowPolicy.Row>) =
        assertWithMessage("expected no rows for all-hidden children").that(rows)

    // ----------------------------------------------------------- positions

    @Test
    fun `space-between puts the first child at 0 and the last at the right edge`() {
        val positions = FlexRowPolicy.positions(listOf(48, 48, 48, 96), availablePx = 372)
        assertWithMessage("first child at the left edge").that(positions.first()).isEqualTo(0)
        val lastEnd = positions.last() + 96
        assertWithMessage("last child ends at the available width").that(lastEnd).isEqualTo(372)
        assertWithMessage("free space 132 over 3 gaps = 44 each")
            .that(positions).isEqualTo(listOf(0, 92, 184, 276))
    }

    @Test
    fun `a single child sits at the left edge`() {
        assertWithMessage("one child does not spread")
            .that(FlexRowPolicy.positions(listOf(48), availablePx = 300))
            .isEqualTo(listOf(0))
    }

    @Test
    fun `overflow clamps the gaps to zero and lets the line run past the right edge`() {
        val positions = FlexRowPolicy.positions(listOf(48, 48, 48, 96), availablePx = 230)
        assertWithMessage("negative free space: no gap, natural widths")
            .that(positions).isEqualTo(listOf(0, 48, 96, 144))
        assertWithMessage("the line overflows to the right")
            .that(positions.last() + 96).isEqualTo(240)
    }

    @Test
    fun `gaps of a free space of zero are zero`() {
        assertWithMessage("no free space, no gaps")
            .that(FlexRowPolicy.gaps(count = 4, freePx = 0))
            .isEqualTo(listOf(0, 0, 0))
    }

    // ------------------------------------------------- division and palindrome

    @Test
    fun `four gaps with no remainder are all equal`() {
        assertWithMessage("k=4, r=0 -> [g,g,g,g]")
            .that(FlexRowPolicy.gaps(count = 5, freePx = 40))
            .isEqualTo(listOf(10, 10, 10, 10))
    }

    @Test
    fun `four gaps with remainder 1 put the pixel in the left middle gap`() {
        // k=4 (count=5), free 41: g=10, r=1 -> tie-break index k/2 - 1 = 1
        assertWithMessage("k=4, r=1 -> [g, g+1, g, g]")
            .that(FlexRowPolicy.gaps(count = 5, freePx = 41))
            .isEqualTo(listOf(10, 11, 10, 10))
    }

    @Test
    fun `four gaps with remainder 2 put the pixels on the outer pair`() {
        // k=4, free 42 -> [11, 10, 10, 11], never [11, 11, 10, 10]
        assertWithMessage("k=4, r=2 -> [g+1, g, g, g+1]")
            .that(FlexRowPolicy.gaps(count = 5, freePx = 42))
            .isEqualTo(listOf(11, 10, 10, 11))
    }

    @Test
    fun `four gaps with remainder 3 differ only in the middle pair`() {
        // k=4, free 43: outer pair +1, leftovers 1 -> left middle (index 1)
        assertWithMessage("k=4, r=3 -> [g+1, g+1, g, g+1]")
            .that(FlexRowPolicy.gaps(count = 5, freePx = 43))
            .isEqualTo(listOf(11, 11, 10, 11))
    }

    @Test
    fun `three gaps with remainder 1 put the pixel in the middle gap`() {
        // k=3 (count=4), free 31: g=10, r=1 -> index 1
        assertWithMessage("k=3, r=1 -> [g, g+1, g]")
            .that(FlexRowPolicy.gaps(count = 4, freePx = 31))
            .isEqualTo(listOf(10, 11, 10))
    }

    @Test
    fun `three gaps with remainder 2 put the pixels on the outer pair`() {
        assertWithMessage("k=3, r=2 -> [g+1, g, g+1]")
            .that(FlexRowPolicy.gaps(count = 4, freePx = 32))
            .isEqualTo(listOf(11, 10, 11))
    }

    @Test
    fun `one gap takes the whole free space`() {
        // k=1 (count=2): g = F / 1 = F, r = 0 -> [F], including its remainder
        assertWithMessage("k=1 -> [g + r] = [free]")
            .that(FlexRowPolicy.gaps(count = 2, freePx = 47))
            .isEqualTo(listOf(47))
    }

    @Test
    fun `gap invariants hold across many sizes`() {
        for (k in 1..8) {
            for (free in 0..200) {
                val gaps = FlexRowPolicy.gaps(count = k + 1, freePx = free)
                val g = free / k
                assertWithMessage("k=$k free=$free: gap count").that(gaps).hasSize(k)
                assertWithMessage("k=$k free=$free: sum equals the free space")
                    .that(gaps.sum()).isEqualTo(free)
                assertWithMessage("k=$k free=$free: every gap is g or g+1")
                    .that(gaps.all { it == g || it == g + 1 }).isTrue()
            }
        }
    }

    @Test
    fun `position invariants hold across many rows`() {
        for (free in 0..120) {
            val widths = listOf(48, 48, 48, 96)
            val available = widths.sum() + free
            val positions = FlexRowPolicy.positions(widths, available)
            assertWithMessage("free=$free: first at 0").that(positions.first()).isEqualTo(0)
            assertWithMessage("free=$free: last ends at available")
                .that(positions.last() + widths.last()).isEqualTo(available)
            assertWithMessage("free=$free: positions strictly increasing")
                .that(positions.zipWithNext().all { (a, b) -> b > a }).isTrue()
        }
    }
}
