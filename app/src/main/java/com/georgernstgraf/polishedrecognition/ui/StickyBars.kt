package com.georgernstgraf.polishedrecognition.ui

/**
 * #266 (epic #249, rule 9 — "Kleben: innerhalb des eigenen Feldes, Cursor
 * sichtbar, sonst verrutscht nichts"): the arithmetic of the sticky field bar,
 * the CSS `position: sticky` shape.
 *
 * #302 Q2: only the TOP bar remains (the bottom bar is gone). It sticks over
 * the WHOLE page — its range runs from `raw_bar_top` to the bottom edge of
 * `workbench_content` — and holds ONE bar ([heldBars] = 1).
 *
 * Pure and table-testable on purpose: Robolectric reports the same height for
 * every text (`pitfalls/testing.md`), so a rule asserted against RENDERED
 * geometry would pin a lie. The numbers below are the whole contract; the
 * Activity feeds them from the REAL layout and applies the result as
 * `translationY`.
 */
object StickyBars {

    /**
     * The top bar's translation: it follows the scroll until its own range's
     * top reaches the window's top ([scrollY] − [sectionTop], never negative —
     * above that the bar is simply where the layout put it), and it stops once
     * it would leave the range (`sectionHeight − barHeight`).
     *
     * [heldBars] is how many bars the range holds (#302: ONE; required since
     * #291): a range with a single bar has no "between the bars" to travel
     * through.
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
     * A range that is not taller than the bars it holds has no room to travel
     * between: pinning would only shove the bars over each other, so nothing
     * moves at all.
     */
    private fun tooShortForSticking(
        sectionHeight: Int,
        barHeight: Int,
        heldBars: Int,
    ): Boolean = barHeight <= 0 || sectionHeight <= heldBars * barHeight
}
