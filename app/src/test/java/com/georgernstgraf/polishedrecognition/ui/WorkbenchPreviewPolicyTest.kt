package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * The preview cap arithmetic — pure, never Robolectric text measurement
 * (`pitfalls/testing.md`: Robolectric measures every text the same height, a
 * rule asserted against rendered text geometry pins a lie).
 *
 * #270 (owner's preview contract, finding 11): the TOP field's seven-line cap.
 * #279: the BOTTOM field's ceiling — the free space down to the bottom pill,
 * floored at two lines, and never 0 (`MaxHeightScrollView` reads 0 as
 * UNCUAPPED).
 */
class WorkbenchPreviewPolicyTest {

    @Test
    fun `the top field's cap is seven layout lines plus the preview's vertical padding`() {
        // The top field's cap role: a second per-field knob would break the
        // owner's "one reading anchor" contract.
        assertThat(WorkbenchPreviewPolicy.PREVIEW_MAX_LINES).isEqualTo(7)
        assertThat(WorkbenchPreviewPolicy.capPx(41, 24)).isEqualTo(7 * 41 + 24)
        assertThat(WorkbenchPreviewPolicy.capPx(41, 0)).isEqualTo(287)
        assertThat(WorkbenchPreviewPolicy.capPx(0, 24)).isEqualTo(24)
        // Never negative.
        assertThat(WorkbenchPreviewPolicy.capPx(-3, 24)).isEqualTo(24)
        assertThat(WorkbenchPreviewPolicy.capPx(41, -8)).isEqualTo(287)
    }

    @Test
    fun `the free space is the window minus the preview top, the pill and the page inset`() {
        assertThat(
            WorkbenchPreviewPolicy.availableHeightPx(
                windowHeightPx = 1000,
                previewTopPx = 400,
                bottomBarHeightPx = 96,
                contentPaddingBottomPx = 16,
            )
        ).isEqualTo(488)
        // A preview that starts below the window has nothing left, never a
        // negative cap.
        assertThat(
            WorkbenchPreviewPolicy.availableHeightPx(
                windowHeightPx = 300,
                previewTopPx = 400,
                bottomBarHeightPx = 96,
                contentPaddingBottomPx = 16,
            )
        ).isEqualTo(0)
        // Every input is guarded like capPx (the pre-layout call path passes
        // zeros around).
        assertThat(
            WorkbenchPreviewPolicy.availableHeightPx(
                windowHeightPx = 100,
                previewTopPx = -20,
                bottomBarHeightPx = -5,
                contentPaddingBottomPx = -7,
            )
        ).isEqualTo(100)
    }

    @Test
    fun `the bottom cap grows with the free space - past seven lines too`() {
        val cap = WorkbenchPreviewPolicy.bottomPreviewCapPx(
            windowHeightPx = 1600,
            previewTopPx = 400,
            bottomBarHeightPx = 96,
            contentPaddingBottomPx = 16,
            lineHeightPx = 41,
            verticalPaddingPx = 24,
        )
        // Free space here is 1088 px, i.e. ~26 lines: the bottom preview takes
        // it (that is the dead strip above the pill, gone) — not seven lines.
        assertThat(cap).isEqualTo(1088)
        assertThat(cap).isGreaterThan(WorkbenchPreviewPolicy.capPx(41, 24))
    }

    @Test
    fun `the bottom cap shrinks with the free space but keeps the two-line floor`() {
        val lineHeight = 41
        val padding = 24
        assertThat(WorkbenchPreviewPolicy.MIN_PREVIEW_LINES).isEqualTo(2)
        // Free space 50 px < the 106 px floor.
        assertThat(
            WorkbenchPreviewPolicy.bottomPreviewCapPx(
                windowHeightPx = 600,
                previewTopPx = 520,
                bottomBarHeightPx = 30,
                contentPaddingBottomPx = 0,
                lineHeightPx = lineHeight,
                verticalPaddingPx = padding,
            )
        ).isEqualTo(2 * lineHeight + padding)
        // Exactly at the floor: the floor wins the tie, the value is stable.
        assertThat(
            WorkbenchPreviewPolicy.bottomPreviewCapPx(
                windowHeightPx = 600,
                previewTopPx = 494,
                bottomBarHeightPx = 0,
                contentPaddingBottomPx = 0,
                lineHeightPx = lineHeight,
                verticalPaddingPx = padding,
            )
        ).isEqualTo(2 * lineHeight + padding)
    }

    @Test
    fun `the bottom cap is never zero - the scroller reads zero as uncapped`() {
        assertThat(
            WorkbenchPreviewPolicy.bottomPreviewCapPx(
                windowHeightPx = 0,
                previewTopPx = 0,
                bottomBarHeightPx = 0,
                contentPaddingBottomPx = 0,
                lineHeightPx = 41,
                verticalPaddingPx = 24,
            )
        ).isEqualTo(2 * 41 + 24)
        // Even a degenerate line height keeps the padding, never 0.
        assertThat(
            WorkbenchPreviewPolicy.bottomPreviewCapPx(
                windowHeightPx = 0,
                previewTopPx = 0,
                bottomBarHeightPx = 0,
                contentPaddingBottomPx = 0,
                lineHeightPx = 0,
                verticalPaddingPx = 24,
            )
        ).isEqualTo(24)
        assertThat(WorkbenchPreviewPolicy.minPreviewPx(41, 24)).isEqualTo(106)
    }
}
