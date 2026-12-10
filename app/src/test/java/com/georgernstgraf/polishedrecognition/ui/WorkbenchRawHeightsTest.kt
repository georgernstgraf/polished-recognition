package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #244 (bugfix 1a): the pure half of the Raw cap arithmetic — the COLLAPSED
 * preview's cap only since #267 removed the open field's cap.
 *
 * The screen half ([WorkbenchRawContractTest]) pins the live contract; this
 * pins the arithmetic the Activity plans with — the cap basis is the VISIBLE
 * window height, which #266 made the ScrollView's MEASURED height (the
 * display-minus-clearance estimate of #244 is retired with the sticky bar's
 * move into the page).
 */
class WorkbenchRawHeightsTest {

    @Test
    fun `the visible height is the measured scroll window`() {
        assertThat(WorkbenchRawHeights.visibleHeightPx(2400)).isEqualTo(2400)
    }

    @Test
    fun `the visible height never goes negative`() {
        assertThat(WorkbenchRawHeights.visibleHeightPx(-1)).isEqualTo(0)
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
