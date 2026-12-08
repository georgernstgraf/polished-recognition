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

    @Test
    fun `the collapsed cap stays the five-row rule`() {
        assertThat(
            WorkbenchRawHeights.collapsedCapPx(rowHeightPx = 40, fieldVerticalPaddingPx = 8)
        ).isEqualTo(5 * 40 + 8)
    }
}
