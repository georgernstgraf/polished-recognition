package com.georgernstgraf.polishedrecognition.ui

/**
 * #270 (owner's preview contract, finding 11, 2026-12-10): the collapsed
 * PREVIEW of BOTH fields shares ONE rule.
 *
 * - **One cap, both fields:** Raw and Polished collapse to a greyed reading
 *   surface capped at [PREVIEW_MAX_LINES] UMBROCHENE layout lines — wrap
 *   lines, not hard newlines — and scroll INSIDE when the text exceeds the
 *   cap (the `MaxHeightScrollView` pattern, #232). A shorter text takes its
 *   natural height; an empty one shows the mandatory "None Yet" placeholder.
 *   The old split — Raw half/full remaining window (`WorkbenchRawHeights`,
 *   #244) vs. Polished three ellipsised lines (#260) — is buried with this
 *   contract; the superseded text is in `HISTORY.md`.
 * - **The scrollbar is the affordance:** while capped, the scroller's thumb
 *   stays persistently visible (`scrollbarFadingEnabled=false`) — its
 *   existence says "there is more". A text within the cap has no scroll
 *   range, so the platform draws no thumb there (no fading logic needed to
 *   hide it). Platform thumb, default style.
 * - **Arithmetic, never text measurement** (`pitfalls/testing.md`): the cap
 *   is [capPx] — line height times [PREVIEW_MAX_LINES] plus the preview's
 *   vertical padding — pinned by formula, never by rendered text geometry.
 */
object WorkbenchPreviewPolicy {

    /** The ONE cap role: seven wrapped layout lines, Raw AND Polished. */
    const val PREVIEW_MAX_LINES = 7

    /**
     * The collapsed preview's height cap in px: [PREVIEW_MAX_LINES] line
     * heights plus the preview TextView's vertical padding — the scroller
     * clips after the seventh line's bottom edge, the rest is reached by
     * scrolling inside. Never negative.
     */
    fun capPx(lineHeightPx: Int, verticalPaddingPx: Int): Int =
        lineHeightPx.coerceAtLeast(0) * PREVIEW_MAX_LINES +
            verticalPaddingPx.coerceAtLeast(0)
}
