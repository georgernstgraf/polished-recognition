package com.georgernstgraf.polishedrecognition.ui

/**
 * #267 (epic #249, rules 8 and 9): where the PAGE must scroll so the caret
 * line stays visible BETWEEN the sticking bars.
 *
 * Since the open Raw field is as tall as its text and lives directly in the
 * section, there is no inner scroller left to move (#239/#244 are gone) and
 * the page's own agreed contract is to refuse every bring-into-view request
 * ([StableScrollView]). Without this rule the caret would simply disappear
 * under the keyboard or behind a pinned bar while a dictation grows.
 *
 * Pure and table-testable on purpose — the same reason [StickyBars] is: the
 * Activity feeds the numbers from the REAL layout (the caret line in PAGE
 * coordinates, the ScrollView's `scrollY` and measured height, and the
 * heights of the bars that are CURRENTLY pinned to the window's edges) and
 * applies the result with one `scrollTo`.
 *
 * The free band is what the caret may use:
 *
 *     [ scrollY + topOccupied , scrollY + windowHeight − bottomOccupied ]
 *
 * `windowHeight` is the ScrollView's MEASURED height, i.e. it already ends
 * above the system keyboard (the Activity pads itself around the IME).
 */
object WorkbenchCaretPolicy {

    /**
     * The `scrollY` that brings the caret line [caretTop]..[caretBottom] into
     * the free band, or `null` when it already lies inside it.
     *
     * "Nearest": the smallest movement that satisfies the band — normally
     * exactly one of the two edges is violated. A caret line taller than the
     * whole free band (a pathological case: two bars eating the window) is
     * moved by the SMALLER of the two corrections rather than undefined.
     *
     * The result is never negative — that is the ScrollView's own upper bound
     * of the scroll range and `scrollTo` clamps to it anyway; the lower bound
     * (the content's height) stays the ScrollView's business, because only it
     * knows the measured content.
     */
    fun targetScrollY(
        caretTop: Int,
        caretBottom: Int,
        scrollY: Int,
        windowHeight: Int,
        topOccupied: Int,
        bottomOccupied: Int,
    ): Int? {
        if (windowHeight <= 0) return null
        val freeTop = scrollY + topOccupied.coerceAtLeast(0)
        val freeBottom = scrollY + windowHeight - bottomOccupied.coerceAtLeast(0)
        // No room at all between the bars: nothing would satisfy the rule,
        // so the page is left where it is instead of being pushed around.
        if (freeBottom <= freeTop) return null
        val up = caretTop - freeTop
        val down = caretBottom - freeBottom
        val delta = when {
            up < 0 && down > 0 -> if (-up <= down) up else down
            up < 0 -> up
            down > 0 -> down
            else -> return null // already inside the band: the page stays still
        }
        return (scrollY + delta).coerceAtLeast(0)
    }

    /**
     * The height a bar really covers along the window's TOP edge, from its
     * VIEWPORT top ([barViewportTop] = section top − scrollY + translationY)
     * and its height. `0` while the bar has not reached the edge — a bar in
     * the middle of the page does not hide the window's first pixels.
     */
    fun topEdgeOccupiedPx(barViewportTop: Int, barHeight: Int): Int {
        if (barHeight <= 0 || barViewportTop > 0) return 0
        return (barViewportTop + barHeight).coerceIn(0, barHeight)
    }

    /**
     * The height a bar really covers along the window's BOTTOM edge, from its
     * viewport top and its height. `0` while the bar's end lies above that
     * edge — a bar resting inside the page hides nothing of the window's
     * last pixels.
     */
    fun bottomEdgeOccupiedPx(barViewportTop: Int, barHeight: Int, windowHeight: Int): Int {
        if (barHeight <= 0) return 0
        val barBottom = barViewportTop + barHeight
        if (barBottom < windowHeight) return 0
        return (windowHeight - barViewportTop).coerceIn(0, barHeight)
    }
}
