package com.georgernstgraf.polishedrecognition.ui

/**
 * #303/#308 — the pure arithmetic behind the opened language dropdown's
 * width: the list is as wide as its WIDEST option, never narrower than the
 * closed field's floor and never wider than the screen allows.
 *
 * Pure on purpose: Robolectric measures every text as the same 18 px
 * (`pitfalls/testing.md`), so the numbers are pinned in
 * `LanguageDropdownWidthPolicyTest` and the callers only feed the measured
 * pixels. Since #308 the per-row measurement comes from the real row layout
 * plus a safety margin ([LanguageDropdownLayout]); the policy adds only the
 * popup background padding on top.
 *
 * - [textWidthsPx] — the measured width of each option row right now (the
 *   adapter's current, filter-correct list; #308: row label width including
 *   its own padding and the safety margin).
 * - [horizontalPaddingPx] — the popup background's left/right padding
 *   (PopupWindow wraps the list in a background view whose padding narrows
 *   the rows; without it the longest item would wrap — #303 N1).
 * - [minWidthPx] — the closed field's floor (its `minWidth`); the popup is
 *   never narrower than the field it opens from.
 * - [maxScreenWidthPx] — the hard ceiling (window/screen width minus the
 *   safety margin), so a long custom language name cannot push the popup
 *   past the screen edge.
 */
object LanguageDropdownWidthPolicy {

    fun maxOptionWidthPx(
        textWidthsPx: List<Int>,
        horizontalPaddingPx: Int,
        minWidthPx: Int,
        maxScreenWidthPx: Int,
    ): Int {
        val widest = textWidthsPx.maxOrNull() ?: 0
        val desired = widest + horizontalPaddingPx.coerceAtLeast(0)
        val floored = desired.coerceAtLeast(minWidthPx.coerceAtLeast(0))
        if (maxScreenWidthPx <= 0) return floored
        return minOf(floored, maxScreenWidthPx)
    }
}
