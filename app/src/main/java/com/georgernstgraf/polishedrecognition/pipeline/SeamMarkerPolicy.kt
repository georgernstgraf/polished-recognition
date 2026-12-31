package com.georgernstgraf.polishedrecognition.pipeline

/**
 * #371: pure formatter for the display-only seam markers of the IME dictation
 * preview. `⌁` = bare seam (good pause, no stitching), `⟿` = stitched seam
 * (pause too shallow or quiet, safety net armed), `⁀` = forced cut (no pause
 * candidate found; under the production Q-gate always stitched too —
 * precedence `⁀` over `⟿`). The index is the 0-based index of the FOLLOWING
 * fragment (`fragments[index]` in `session.json`).
 *
 * Pure Kotlin, no Android imports, deterministic; passed as a lambda into
 * `FragmentTranscriber.seamMarker`, which keeps `:core` policy-free. Never
 * part of the delivered text or any stored artefact.
 */
object SeamMarkerPolicy {
    const val BARE = "\u2301" // ⌁
    const val STITCHED = "\u27FF" // ⟿
    const val FORCED = "\u2040" // ⁀

    fun marker(index: Int, stitched: Boolean, seamForced: Boolean): String {
        val glyph = when {
            seamForced -> FORCED
            stitched -> STITCHED
            else -> BARE
        }
        return "$glyph$index"
    }
}
