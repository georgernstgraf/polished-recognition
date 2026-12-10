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
 * Both copies of a bar are one module included twice (`workbench_bar_raw.xml`,
 * `workbench_bar_polished.xml`, #250/#251), so the top and the bottom copy of
 * ONE field are always equally high — a single [barHeight] stands for both.
 */
object StickyBars {

    /**
     * The top bar's translation: it follows the scroll until its own section's
     * top reaches the window's top ([scrollY] − [sectionTop], never negative —
     * above that the bar is simply where the layout put it), and it stops once
     * it would leave the section (`sectionHeight − barHeight`).
     */
    fun topTranslation(
        scrollY: Int,
        sectionTop: Int,
        sectionHeight: Int,
        barHeight: Int,
    ): Int {
        if (tooShortForSticking(sectionHeight, barHeight)) return 0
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
    ): Int {
        if (tooShortForSticking(sectionHeight, barHeight)) return 0
        val pinned = windowHeight + scrollY - (sectionTop + sectionHeight)
        return pinned.coerceAtMost(0).coerceAtLeast(-(sectionHeight - barHeight))
    }

    /**
     * A section that is not taller than its two bars has no room to travel
     * between: pinning would only shove the bars over each other, so nothing
     * moves at all.
     */
    private fun tooShortForSticking(sectionHeight: Int, barHeight: Int): Boolean =
        barHeight <= 0 || sectionHeight <= 2 * barHeight

    // ------------------------------------------------------- #270: the band

    /**
     * #270 (owner finding 2026-12-10: "der scrollbereich … muss genau den
     * Platz zw. den Leisten sein"): the visible band's TOP edge while THIS
     * section's top bar masks the window's top — the bar's viewport BOTTOM —
     * or 0 while it does not. A top bar masks the top edge exactly when its
     * body straddles y = 0 (pinned at the edge, or mid-travel there); an
     * INLINE bar (resting below its pin point) and a bar scrolled AWAY above
     * the window both leave the band open — the header and stamp must flow
     * freely, and the field must never be clipped by a bar it never reaches.
     */
    fun topBand(
        scrollY: Int,
        sectionTop: Int,
        sectionHeight: Int,
        barHeight: Int,
    ): Int {
        if (barHeight <= 0) return 0
        val viewportTop = sectionTop - scrollY + topTranslation(
            scrollY = scrollY,
            sectionTop = sectionTop,
            sectionHeight = sectionHeight,
            barHeight = barHeight,
        )
        val viewportBottom = viewportTop + barHeight
        return if (viewportTop <= 0 && viewportBottom >= 0) viewportBottom else 0
    }

    /**
     * #270: the visible band's BOTTOM edge while THIS section's bottom bar
     * masks the window's bottom — the bar's viewport TOP — or [windowHeight]
     * while it does not. A bottom bar masks the bottom edge exactly when its
     * body straddles the window's bottom line; resting at its natural place
     * at the page's very end counts (nothing lies beneath it), resting BELOW
     * the window (its section still runs past the edge) does not — it is not
     * on screen, and clipping at its position would hide visible text.
     */
    fun bottomBand(
        scrollY: Int,
        windowHeight: Int,
        sectionTop: Int,
        sectionHeight: Int,
        barHeight: Int,
    ): Int {
        if (barHeight <= 0) return windowHeight
        val viewportTop = sectionTop + sectionHeight - barHeight - scrollY + bottomTranslation(
            scrollY = scrollY,
            windowHeight = windowHeight,
            sectionTop = sectionTop,
            sectionHeight = sectionHeight,
            barHeight = barHeight,
        )
        val viewportBottom = viewportTop + barHeight
        return if (viewportTop <= windowHeight && viewportBottom >= windowHeight) {
            viewportTop
        } else {
            windowHeight
        }
    }
}
