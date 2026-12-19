package com.georgernstgraf.polishedrecognition.ui

/**
 * The collapsed PREVIEW caps of the two fields, pure arithmetic.
 *
 * #302 Q5 (superseding the #270 seven-line-only / #279 bottom-to-pill rule):
 *
 * - **Seven visible lines are the LOWER BOUND in every collapsed state** —
 *   [PREVIEW_MAX_LINES] wrapped layout lines plus the preview's vertical
 *   padding ([capPx]). Even a small window (landscape) keeps that floor; the
 *   page scrolls instead.
 * - **Both collapsed:** the two previews share the free space down to the
 *   window bottom equally and simultaneously, capped by their natural text
 *   height. A field shorter than its share leaves the rest to the other field
 *   (the text is authoritative).
 * - **Exactly one field expanded:** the expanded field is uncapped (its height
 *   is its text, the page scrolls); the collapsed field keeps at least
 *   seven lines and takes the rest down to the window bottom — never to a
 *   bottom bar (there is none since #302).
 * - **Never 0:** `MaxHeightScrollView` reads `maxHeightPx <= 0` as UNCAPPED,
 *   so every returned cap is at least 1 and normally at least the seven-line
 *   floor.
 * - **Fixed point:** the arithmetic never reads a preview's own height as a
 *   position input. Inputs are PAGE coordinates (`pageTopOf`) and fixed
 *   geometry only; the natural text heights are content sizes, and feeding a
 *   freshly laid-out page back in reproduces the same caps (the #279 lesson
 *   and plan note N10: when the Polished field is expanded and Raw is
 *   collapsed, the Raw cap uses `window − paddingBottom − rawTop − dividerBlock
 *   − heightPolishedField`, never the Polished field's PAGE position, which
 *   would contain the Raw preview's height).
 * - **Arithmetic, never text measurement** (`pitfalls/testing.md`).
 */
object WorkbenchPreviewPolicy {

    /** Every collapsed preview's visible floor: seven wrapped layout lines. */
    const val PREVIEW_MAX_LINES = 7

    /** A pair of preview caps in pixels. */
    data class Caps(val rawPx: Int, val polishedPx: Int)

    /**
     * The seven-line floor in px: [PREVIEW_MAX_LINES] line heights plus the
     * preview TextView's vertical padding. Never negative, never 0.
     */
    fun capPx(lineHeightPx: Int, verticalPaddingPx: Int): Int = (
        lineHeightPx.coerceAtLeast(0) * PREVIEW_MAX_LINES +
            verticalPaddingPx.coerceAtLeast(0)
        ).coerceAtLeast(1)

    /**
     * Both fields collapsed: distribute the free space equally, capped by each
     * field's natural text height; leftover from a short field falls to the
     * other. Each cap is at least [capPx] (seven lines).
     *
     * [rawPreviewTopPx] is the PAGE coordinate of the raw preview's top edge.
     * [betweenPx] is the fixed block between the two previews (the divider's
     * height plus its margins) — never the polished preview's page position,
     * which would contain the raw preview's own height and break the fixed
     * point.
     */
    fun bothCollapsedCaps(
        windowHeightPx: Int,
        contentPaddingBottomPx: Int,
        rawPreviewTopPx: Int,
        betweenPx: Int,
        rawLineHeightPx: Int,
        rawPaddingPx: Int,
        rawNaturalPx: Int,
        polishedLineHeightPx: Int,
        polishedPaddingPx: Int,
        polishedNaturalPx: Int,
    ): Caps {
        val baseRaw = capPx(rawLineHeightPx, rawPaddingPx)
        val basePolished = capPx(polishedLineHeightPx, polishedPaddingPx)
        val free = windowHeightPx.coerceAtLeast(0) -
            contentPaddingBottomPx.coerceAtLeast(0) -
            rawPreviewTopPx.coerceAtLeast(0) -
            betweenPx.coerceAtLeast(0)
        val extra = free - baseRaw - basePolished
        if (extra <= 0) return Caps(baseRaw, basePolished)

        val maxGrowthRaw = (maxOf(baseRaw, rawNaturalPx.coerceAtLeast(0)) - baseRaw)
        val maxGrowthPolished = (maxOf(basePolished, polishedNaturalPx.coerceAtLeast(0)) - basePolished)
        // Equal and simultaneous: the raw preview takes the odd pixel.
        var growthRaw = minOf(extra - extra / 2, maxGrowthRaw)
        var growthPolished = minOf(extra / 2, maxGrowthPolished)
        var leftover = extra - growthRaw - growthPolished
        if (leftover > 0) {
            val toRaw = minOf(leftover, maxGrowthRaw - growthRaw)
            growthRaw += toRaw
            leftover -= toRaw
            val toPolished = minOf(leftover, maxGrowthPolished - growthPolished)
            growthPolished += toPolished
        }
        return Caps(baseRaw + growthRaw, basePolished + growthPolished)
    }

    /**
     * Raw expanded, Polished collapsed: the collapsed Polished preview takes
     * the rest from its PAGE top edge down to the window bottom (minus the
     * content's bottom inset), at least seven lines.
     */
    fun polishedCollapsedWithRawExpandedCap(
        windowHeightPx: Int,
        contentPaddingBottomPx: Int,
        polishedPreviewTopPx: Int,
        polishedLineHeightPx: Int,
        polishedPaddingPx: Int,
    ): Int {
        val base = capPx(polishedLineHeightPx, polishedPaddingPx)
        val rest = windowHeightPx.coerceAtLeast(0) -
            contentPaddingBottomPx.coerceAtLeast(0) -
            polishedPreviewTopPx.coerceAtLeast(0)
        return maxOf(base, rest)
    }

    /**
     * Polished expanded, Raw collapsed (#302 N10): the Raw preview takes the
     * rest above the open Polished field, computed from the Raw preview's own
     * TOP edge plus the open field's HEIGHT and the divider block — never
     * from the Polished field's PAGE position (which contains the Raw
     * preview's height and would make the cap oscillate). At least seven lines.
     */
    fun rawCollapsedWithPolishedExpandedCap(
        windowHeightPx: Int,
        contentPaddingBottomPx: Int,
        rawPreviewTopPx: Int,
        betweenPx: Int,
        polishedFieldHeightPx: Int,
        rawLineHeightPx: Int,
        rawPaddingPx: Int,
    ): Int {
        val base = capPx(rawLineHeightPx, rawPaddingPx)
        val rest = windowHeightPx.coerceAtLeast(0) -
            contentPaddingBottomPx.coerceAtLeast(0) -
            rawPreviewTopPx.coerceAtLeast(0) -
            betweenPx.coerceAtLeast(0) -
            polishedFieldHeightPx.coerceAtLeast(0)
        return maxOf(base, rest)
    }
}
