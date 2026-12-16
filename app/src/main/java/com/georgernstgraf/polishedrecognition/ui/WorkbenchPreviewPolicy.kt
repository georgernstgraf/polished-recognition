package com.georgernstgraf.polishedrecognition.ui

/**
 * The collapsed PREVIEW of a field, pure arithmetic.
 *
 * - **The TOP field's cap (#270, owner's preview contract, finding 11,**
 *   2026-12-10**):** the collapsed Raw preview is a greyed reading surface
 *   capped at [PREVIEW_MAX_LINES] UMBROCHENE layout lines — wrap lines, not
 *   hard newlines — and scrolls INSIDE when the text exceeds the cap (the
 *   `MaxHeightScrollView` pattern, #232). A shorter text takes its natural
 *   height; an empty one shows the mandatory "None Yet" placeholder. The old
 *   split — Raw half/full remaining window (`WorkbenchRawHeights`, #244) vs.
 *   Polished three ellipsised lines (#260) — is buried; the superseded text
 *   is in `HISTORY.md`.
 * - **The BOTTOM field's ceiling (#279):** while BOTH fields are collapsed,
 *   the Polished preview is not capped at seven lines but at the free space
 *   between its own TOP edge and the bottom edge of the bottom Polished
 *   pill — [bottomPreviewCapPx], floored at [MIN_PREVIEW_LINES] lines. That
 *   is the owner's "takes as much room as there is, and the pill stays in
 *   the window": one formula for both defects of the old fixed cap (a dead
 *   strip above the pill on a tall window, a cut-off bottom preview on a
 *   short one). Every other field state keeps the seven-line cap, and Raw
 *   keeps it always ([availableHeightPx] is never consulted for it).
 * - **The scrollbar is the affordance:** while capped, the scroller's thumb
 *   stays persistently visible (`scrollbarFadingEnabled=false`) — its
 *   existence says "there is more". A text within the cap has no scroll
 *   range, so the platform draws no thumb there (no fading logic needed to
 *   hide it). Platform thumb, default style.
 * - **Arithmetic, never text measurement** (`pitfalls/testing.md`): every cap
 *   is pinned by formula, never by rendered text geometry.
 */
object WorkbenchPreviewPolicy {

    /** The TOP field's cap role: seven wrapped layout lines. */
    const val PREVIEW_MAX_LINES = 7

    /**
     * #279: the floor of the bottom preview — two wrapped layout lines, the
     * `android:minLines="2"` both fields declare. Without it a landscape-sized
     * window (two bars + divider + header eat the height) would squash the preview to
     * a null strip — "cut off" in the worst sense.
     */
    const val MIN_PREVIEW_LINES = 2

    /**
     * The bottom preview's height cap in px: [PREVIEW_MAX_LINES] line heights
     * plus the preview TextView's vertical padding — the scroller clips after
     * the seventh line's bottom edge, the rest is reached by scrolling inside.
     * Never negative.
     */
    fun capPx(lineHeightPx: Int, verticalPaddingPx: Int): Int =
        lineHeightPx.coerceAtLeast(0) * PREVIEW_MAX_LINES +
            verticalPaddingPx.coerceAtLeast(0)

    /**
     * #279: the free space between the preview's TOP edge and the bottom edge
     * of the bottom pill, in px — never negative.
     *
     * [previewTopPx] is the PAGE coordinate (the section's top plus the
     * preview's own top), NEVER the section-relative `top` of the preview:
     * with the short one the cap would be too large by everything above the
     * preview and would push the pill out of the window — exactly what the
     * owner forbade. The preview's own height is deliberately not an input
     * either: the formula depends on its top edge only, so it is a fixed
     * point and cannot oscillate between layout passes.
     *
     * [contentPaddingBottomPx] is the page's bottom inset (the content's
     * `paddingBottom`): on the fitting page the pill rests there, not on the
     * bare window edge.
     */
    fun availableHeightPx(
        windowHeightPx: Int,
        previewTopPx: Int,
        bottomBarHeightPx: Int,
        contentPaddingBottomPx: Int,
    ): Int = (
        windowHeightPx.coerceAtLeast(0) -
            previewTopPx.coerceAtLeast(0) -
            bottomBarHeightPx.coerceAtLeast(0) -
            contentPaddingBottomPx.coerceAtLeast(0)
        ).coerceAtLeast(0)

    /**
     * #279: the collapsed BOTTOM preview's cap — the free space down to the
     * bottom pill ([availableHeightPx]), never below the [MIN_PREVIEW_LINES]
     * floor ([minPreviewPx]). It may grow PAST seven lines on a tall window:
     * that is the point (the dead strip above the pill is the other half of
     * the owner's symptom).
     *
     * The result is never 0 — `MaxHeightScrollView` reads 0 as "uncapped"
     * (`maxHeightPx <= 0`), which would send the preview back to its full
     * text height and push the pill out again.
     */
    fun bottomPreviewCapPx(
        windowHeightPx: Int,
        previewTopPx: Int,
        bottomBarHeightPx: Int,
        contentPaddingBottomPx: Int,
        lineHeightPx: Int,
        verticalPaddingPx: Int,
    ): Int = maxOf(
        availableHeightPx(
            windowHeightPx = windowHeightPx,
            previewTopPx = previewTopPx,
            bottomBarHeightPx = bottomBarHeightPx,
            contentPaddingBottomPx = contentPaddingBottomPx,
        ),
        minPreviewPx(lineHeightPx, verticalPaddingPx),
    )

    /** The [MIN_PREVIEW_LINES] floor in px, same padding source as [capPx]. */
    fun minPreviewPx(lineHeightPx: Int, verticalPaddingPx: Int): Int =
        lineHeightPx.coerceAtLeast(0) * MIN_PREVIEW_LINES.coerceAtLeast(1) +
            verticalPaddingPx.coerceAtLeast(0)
}
