package com.georgernstgraf.polishedrecognition.ui

/**
 * #265 — the pill's arrangement rule (epic #249, rule 10): the Raw bar keeps
 * its six slots in ONE row while the language choice fits beside the fixed
 * buttons; when it does not, the pill breaks AFTER the language choice —
 * row 1 = access button + language, row 2 = the action buttons as equal
 * columns.
 *
 * Pure on purpose: Robolectric cannot measure text widths (it reports the same
 * size for "English" and a whole sentence, see `pitfalls/testing.md`), so a
 * rule tested against RENDERED widths would pin a lie. The rule is tested with
 * numbers, the arrangement itself is pinned as layout structure — and the real
 * device answers the rest (the #265 checklist).
 *
 * [fixedPx] grows by one button once the share pair has a remembered app
 * (#264: the glyph is always there, the logo appears after the first pick) and
 * will grow again with the wrap spinner of #242 — the rule needs no change for
 * either.
 */
object WorkbenchBarPolicy {

    /**
     * The floor the language name may not sink below: 56 dp. Below that the
     * dropdown is a clipped stump, and the owner's sketch keeps `(English)`
     * readable even on the smallest phone — so the language wins the wrap
     * instead of losing its name.
     */
    const val LANGUAGE_FLOOR_DP = 56

    /**
     * True when the pill needs two rows: the fixed columns plus the language
     * choice's own width exceed the space inside the pill's padding.
     * Exactly fitting still fits — only an overflow wraps.
     */
    fun twoRows(availablePx: Int, fixedPx: Int, languageMinPx: Int): Boolean =
        fixedPx + languageMinPx > availablePx

    /** [LANGUAGE_FLOOR_DP] in pixels, for the bar's own [density]. */
    fun languageFloorPx(density: Float): Int = (LANGUAGE_FLOOR_DP * density).toInt()

    /**
     * The width the language choice is planned with: what its name actually
     * needs ([neededPx]), but never less than the floor — the floor is the
     * promise, not a padding arithmetic.
     */
    fun languageWidthPx(neededPx: Int, density: Float): Int =
        maxOf(neededPx, languageFloorPx(density))
}
