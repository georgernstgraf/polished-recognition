package com.georgernstgraf.polishedrecognition.ui

/**
 * #295 — the pure arithmetic behind `ui/FlexRow`: the CSS rule
 * `display: flex; flex-wrap: wrap; justify-content: space-between;
 * align-items: center` for the Workbench bars.
 *
 * Pure on purpose: Robolectric cannot measure text widths (`pitfalls/testing.md`
 * — `Paint.measureText` returns 18.0 for every string), so the wrap decision
 * and the gap distribution are pinned with numbers here and the view only
 * feeds them its measured pixels.
 *
 * **Division.** [rows] packs children in order into lines: a child joins the
 * current line while `sum + width <= availablePx` (an exact fit does NOT
 * wrap, one pixel more does); a child wider than the available width stays
 * alone in its own line and is clamped to the width by [fittedWidth]. Widths
 * `<= 0` (a `GONE` child, width 0 before layout) are skipped and leave no
 * gap. [positions] then divides the free space
 * `F = availablePx - sum(widths)` into `k = n - 1` integer gaps:
 * `g = F / k`, `r = F % k`. `F < 0` (the Polished bar at a very narrow
 * window) clamps every gap to 0 and overflows to the right like CSS.
 *
 * **Palindrome.** The `r` remainder pixels are handed out pairwise from the
 * OUTSIDE IN (gap `0` and `k-1`, then `1` and `k-2`, …), so the gap vector is
 * mirror-symmetric in the entries `{g, g+1}` whenever that is arithmetically
 * possible. Because an even gap count with an odd remainder cannot be a true
 * palindrome with two values, the total rule is: the remaining single pixel
 * goes to the MIDDLE gap for odd `k`, and to the LEFT of the two middle gaps
 * (`k/2 - 1`) for even `k` — so only the middle pair differs by one.
 */
object FlexRowPolicy {

    /** One line of the wrapped row — indices into the original width list. */
    data class Row(val items: List<Int>)

    /**
     * Packs [widthsPx] (indexed by child position) into lines of at most
     * [availablePx]. Widths `<= 0` are treated as hidden and excluded from
     * every row (and therefore from the gap count).
     */
    fun rows(widthsPx: List<Int>, availablePx: Int): List<Row> {
        if (availablePx <= 0) {
            val visible = widthsPx.indices.filter { widthsPx[it] > 0 }
            return if (visible.isEmpty()) emptyList() else listOf(Row(visible))
        }
        val result = mutableListOf<Row>()
        var current = mutableListOf<Int>()
        var currentWidth = 0
        for (index in widthsPx.indices) {
            val width = widthsPx[index]
            if (width <= 0) continue
            if (current.isNotEmpty() && currentWidth + width > availablePx) {
                result += Row(current)
                current = mutableListOf()
                currentWidth = 0
            }
            current += index
            currentWidth += width
        }
        if (current.isNotEmpty()) result += Row(current)
        return result
    }

    /** A child's laid-out width never exceeds the available width. */
    fun fittedWidth(desiredPx: Int, availablePx: Int): Int =
        if (availablePx <= 0) 0 else minOf(desiredPx.coerceAtLeast(0), availablePx)

    /**
     * `justify-content: space-between`: the start offset of each child of one
     * line. First child at 0, last child ends at [availablePx] when the free
     * space is non-negative; a single child sits at 0; overflow (negative free
     * space) keeps every gap at 0 and lets the line run past the right edge.
     */
    fun positions(rowWidths: List<Int>, availablePx: Int): List<Int> {
        if (rowWidths.isEmpty()) return emptyList()
        val result = IntArray(rowWidths.size)
        if (rowWidths.size == 1) return result.toList()
        val gaps = gaps(rowWidths.size, availablePx - rowWidths.sum())
        var x = 0
        for (index in rowWidths.indices) {
            result[index] = x
            if (index < gaps.size) x += rowWidths[index] + gaps[index]
        }
        return result.toList()
    }

    /**
     * The `count - 1` gaps of a `space-between` line carrying [freePx]. See
     * the class comment for the palindrome remainder rule.
     */
    fun gaps(count: Int, freePx: Int): List<Int> {
        val k = count - 1
        if (k <= 0) return emptyList()
        if (freePx <= 0) return List(k) { 0 }
        val base = freePx / k
        var remainder = freePx % k
        val result = IntArray(k) { base }
        var left = 0
        var right = k - 1
        while (remainder >= 2 && left < right) {
            result[left]++
            result[right]++
            remainder -= 2
            left++
            right--
        }
        if (remainder == 1) {
            val middle = if (k % 2 == 1) k / 2 else k / 2 - 1
            result[middle]++
        }
        return result.toList()
    }
}
