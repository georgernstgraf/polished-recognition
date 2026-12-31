package com.georgernstgraf.polishedrecognition.pipeline

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #371: the pure seam-marker policy — owner-confirmed glyph set and
 * assignment, precedence `⁀` over `⟿`, 0-based index of the following
 * fragment. No Android environment needed.
 */
class SeamMarkerPolicyTest {

    @Test
    fun `glyph code points are the owner-confirmed set`() {
        assertThat(SeamMarkerPolicy.BARE).isEqualTo("\u2301")
        assertThat(SeamMarkerPolicy.STITCHED).isEqualTo("\u27FF")
        assertThat(SeamMarkerPolicy.FORCED).isEqualTo("\u2040")
    }

    @Test
    fun `a good pause without stitching is the bare seam glyph`() {
        assertThat(SeamMarkerPolicy.marker(2, stitched = false, seamForced = false))
            .isEqualTo("⌁2")
    }

    @Test
    fun `a shallow or quiet pause is the stitched seam glyph`() {
        assertThat(SeamMarkerPolicy.marker(12, stitched = true, seamForced = false))
            .isEqualTo("⟿12")
    }

    @Test
    fun `a forced cut wins over stitched and carries its own glyph`() {
        assertThat(SeamMarkerPolicy.marker(3, stitched = true, seamForced = true))
            .isEqualTo("⁀3")
        // Defensive: forced wins even if stitched is false.
        assertThat(SeamMarkerPolicy.marker(3, stitched = false, seamForced = true))
            .isEqualTo("⁀3")
    }
}
