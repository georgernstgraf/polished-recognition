package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #270 (owner's preview contract, finding 11): the ONE test pin of the
 * shared preview cap — pure arithmetic, never Robolectric text measurement
 * (`pitfalls/testing.md`: Robolectric measures every text the same height,
 * a rule asserted against rendered text geometry pins a lie).
 */
class WorkbenchPreviewPolicyTest {

    @Test
    fun `the shared cap is seven layout lines plus the preview's vertical padding`() {
        // The ONE cap role: Raw AND Polished share this constant — a second
        // per-field knob would break the owner's "one rule" contract.
        assertThat(WorkbenchPreviewPolicy.PREVIEW_MAX_LINES).isEqualTo(7)
        assertThat(WorkbenchPreviewPolicy.capPx(41, 24)).isEqualTo(7 * 41 + 24)
        assertThat(WorkbenchPreviewPolicy.capPx(41, 0)).isEqualTo(287)
        assertThat(WorkbenchPreviewPolicy.capPx(0, 24)).isEqualTo(24)
        // Never negative.
        assertThat(WorkbenchPreviewPolicy.capPx(-3, 24)).isEqualTo(24)
        assertThat(WorkbenchPreviewPolicy.capPx(41, -8)).isEqualTo(287)
    }
}
