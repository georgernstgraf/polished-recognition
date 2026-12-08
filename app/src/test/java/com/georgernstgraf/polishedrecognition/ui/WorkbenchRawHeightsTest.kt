package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #244 (bugfix 1a): the pure half of the Raw cap arithmetic.
 *
 * The screen half ([WorkbenchRawContractTest]) pins the live contract; this
 * pins the arithmetic the Activity plans with — the cap basis is the VISIBLE
 * window height (the display minus the content's bottom clearance), never the
 * raw `displayMetrics.heightPixels` that pushed the action zones under the
 * keyboard.
 */
class WorkbenchRawHeightsTest {

    @Test
    fun `the visible height subtracts the content bottom clearance`() {
        assertThat(WorkbenchRawHeights.visibleHeightPx(2400, 900)).isEqualTo(1500)
    }

    @Test
    fun `the visible height never goes negative`() {
        // A keyboard taller than the display (reported insets can exceed it
        // in edge cases) must not produce a negative basis.
        assertThat(WorkbenchRawHeights.visibleHeightPx(2400, 2600)).isEqualTo(0)
    }

    /**
     * #244: the collapsed preview's cap — HALF of the remaining height while
     * Polished carries text, the FULL remaining height when it does not.
     */
    @Test
    fun `the preview cap takes half the remaining space while polished is present`() {
        assertThat(
            WorkbenchRawHeights.previewCapPx(
                contentHeightPx = 1500,
                fixedRowsPx = 600,
                polishedPresent = true,
            )
        ).isEqualTo(450)
    }

    @Test
    fun `the preview cap takes the full remaining space when polished is empty`() {
        assertThat(
            WorkbenchRawHeights.previewCapPx(
                contentHeightPx = 1500,
                fixedRowsPx = 600,
                polishedPresent = false,
            )
        ).isEqualTo(900)
    }

    @Test
    fun `the preview cap never goes negative`() {
        assertThat(
            WorkbenchRawHeights.previewCapPx(
                contentHeightPx = 300,
                fixedRowsPx = 600,
                polishedPresent = false,
            )
        ).isEqualTo(0)
    }
}
