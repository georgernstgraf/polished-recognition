package com.georgernstgraf.polishedrecognition.service

/**
 * #232: the transcript's growth cap, pure. The preview may grow to HALF of
 * the screen space that REMAINS after the fixed bar rows (config row + action
 * row + root padding) — beyond that it scrolls instead of growing. 0 keeps
 * the arithmetic total (a value larger than the display collapses the cap to
 * nothing; it never becomes negative).
 */
object ImeTranscriptHeightPolicy {

    fun maxHeight(displayHeightPx: Int, fixedRowsPx: Int): Int =
        ((displayHeightPx - fixedRowsPx) / 2).coerceAtLeast(0)
}
