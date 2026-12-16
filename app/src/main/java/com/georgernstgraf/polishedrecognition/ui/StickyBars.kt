package com.georgernstgraf.polishedrecognition.ui

/**
 * #266 (epic #249, rule 9 — "Kleben: innerhalb des eigenen Feldes, Cursor
 * sichtbar, sonst verrutscht nichts"): the arithmetic of the sticky field
 * bars, the CSS `position: sticky` shape.
 *
 * While the page scrolls THROUGH a field's section, the section's top bar
 * sticks to the window's top edge and its bottom bar to the bottom edge
 * (which is above the keyboard, the window owns that inset). Both give up at
 * the section's own boundaries — the top bar never travels further down than
 * "one bar height still inside the section", the bottom bar never further up
 * — so a bar can never leave its field, and nothing jumps: past the section
 * both bars simply scroll away with their content.
 *
 * Pure and table-testable on purpose: Robolectric reports the same height for
 * every text (`pitfalls/testing.md`), so a rule asserted against RENDERED
 * geometry would pin a lie. The numbers below are the whole contract; the
 * Activity feeds them from the REAL layout ([android.view.View.getTop],
 * `height`, the ScrollView's `scrollY` and its measured height) and applies
 * the result as `translationY`.
 *
 * Since #291 each field holds ONE bar: the Raw field its top bar
 * (`raw_bar_top`, sticking on the window's top edge over its range from the
 * bar down to the divider) and the Polished field its bottom bar
 * (`polished_bar_bottom`, sticking on the bottom edge over its range from the
 * divider's bottom edge down to the bar). [heldBars] is 1 in both ranges.
 */
object StickyBars {

    /**
     * The top bar's translation: it follows the scroll until its own section's
     * top reaches the window's top ([scrollY] − [sectionTop], never negative —
     * above that the bar is simply where the layout put it), and it stops once
     * it would leave the section (`sectionHeight − barHeight`).
     *
     * [heldBars] is how many bars the field's range holds (#291: ONE in both
     * ranges — Raw's top bar and Polished's bottom bar; the #288 field held
     * two). The room-to-travel guard needs that count: a range with a single
     * bar has no "between the bars" to travel through. Required since #291
     * (was defaulted to the #255 Sandwich pair, dead after the seam bar fell).
     */
    fun topTranslation(
        scrollY: Int,
        sectionTop: Int,
        sectionHeight: Int,
        barHeight: Int,
        heldBars: Int,
    ): Int {
        if (tooShortForSticking(sectionHeight, barHeight, heldBars)) return 0
        return (scrollY - sectionTop).coerceIn(0, sectionHeight - barHeight)
    }

    /**
     * The bottom bar's translation: it hangs on the window's bottom edge —
     * [windowHeight] is the ScrollView's MEASURED height, i.e. the window the
     * scrolled content really owns — while its section's END lies below that
     * edge. The `min(…, 0)` keeps a short page untouched (the bar rests where
     * the spacer put it, at the bottom of the page), and the lower bound
     * `−(sectionHeight − barHeight)` stops it at its section's top.
     */
    fun bottomTranslation(
        scrollY: Int,
        windowHeight: Int,
        sectionTop: Int,
        sectionHeight: Int,
        barHeight: Int,
        heldBars: Int,
    ): Int {
        if (tooShortForSticking(sectionHeight, barHeight, heldBars)) return 0
        val pinned = windowHeight + scrollY - (sectionTop + sectionHeight)
        return pinned.coerceAtMost(0).coerceAtLeast(-(sectionHeight - barHeight))
    }

    /**
     * A range that is not taller than the bars it holds has no room to travel
     * between: pinning would only shove the bars over each other, so nothing
     * moves at all. [heldBars] is 1 for both ranges since #291 (one bar each).
     */
    private fun tooShortForSticking(
        sectionHeight: Int,
        barHeight: Int,
        heldBars: Int,
    ): Boolean = barHeight <= 0 || sectionHeight <= heldBars * barHeight
}
