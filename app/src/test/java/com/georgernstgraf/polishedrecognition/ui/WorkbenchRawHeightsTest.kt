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

    // --------------------- #244 (owner decision): the expanded-cap floor

    /**
     * (1) The keyboard-open regime: the computed cap collapses (a large IME
     * inset plus the fixed chrome eat the window) — the FLOOR wins, the cap
     * is never a sliver.
     */
    @Test
    fun `a collapsed computed cap rises to the floor`() {
        // 1000 px visible, 900 px fixed: the computed half = 50, the floor =
        // 300. The sliver becomes the floor.
        assertThat(
            WorkbenchRawHeights.expandedCapPx(visibleHeightPx = 1000, fixedRowsPx = 900)
        ).isEqualTo(300)
    }

    /**
     * (2) The voice-bar regime (the owner's primary flow): the computed cap
     * stays above the floor — the floor does not bite, nothing changes there.
     */
    @Test
    fun `a healthy computed cap is untouched by the floor`() {
        // 1000 px visible, 200 px fixed: the computed half = 400, the floor =
        // 300. The #232 rule keeps the cap.
        assertThat(
            WorkbenchRawHeights.expandedCapPx(visibleHeightPx = 1000, fixedRowsPx = 200)
        ).isEqualTo(400)
    }

    /**
     * (3) The floor scales with the visible window — no hardcoded pixel
     * value: doubling the window doubles the floor.
     */
    @Test
    fun `the floor scales with the visible window`() {
        assertThat(WorkbenchRawHeights.expandedCapFloorPx(1000)).isEqualTo(300)
        assertThat(WorkbenchRawHeights.expandedCapFloorPx(2000)).isEqualTo(600)
        assertThat(WorkbenchRawHeights.expandedCapFloorPx(0)).isEqualTo(0)
    }
}
