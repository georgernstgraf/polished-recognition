package com.georgernstgraf.polishedrecognition.ui

import androidx.core.graphics.Insets
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** #169: the edge-to-edge padding rule — max per side, never a sum. */
class WorkbenchInsetsTest {

    private val base = WorkbenchInsets.Paddings(16, 16, 16, 16)

    @Test
    fun `system bars are added to the base padding`() {
        val result = WorkbenchInsets.paddings(
            base,
            systemBars = Insets.of(0, 63, 0, 48),
            displayCutout = Insets.NONE,
            ime = Insets.NONE,
        )

        assertThat(result).isEqualTo(WorkbenchInsets.Paddings(16, 79, 16, 64))
    }

    @Test
    fun `the ime inset clears the keyboard when it is taller than the navigation bar`() {
        val result = WorkbenchInsets.paddings(
            base,
            systemBars = Insets.of(0, 0, 0, 48),
            displayCutout = Insets.NONE,
            ime = Insets.of(0, 0, 0, 900),
        )

        assertThat(result.bottom).isEqualTo(916)
    }

    @Test
    fun `bar and cutout on the same edge are merged with max, not summed`() {
        val result = WorkbenchInsets.paddings(
            base,
            systemBars = Insets.of(0, 0, 0, 0),
            displayCutout = Insets.of(88, 0, 0, 0),
            ime = Insets.NONE,
        )

        assertThat(result.left).isEqualTo(16 + 88)
    }

    @Test
    fun `repeated dispatch from the base never grows the padding`() {
        val first = WorkbenchInsets.paddings(
            base,
            systemBars = Insets.of(0, 63, 0, 48),
            displayCutout = Insets.NONE,
            ime = Insets.of(0, 0, 0, 900),
        )
        val second = WorkbenchInsets.paddings(
            base,
            systemBars = Insets.of(0, 63, 0, 48),
            displayCutout = Insets.NONE,
            ime = Insets.of(0, 0, 0, 900),
        )

        assertThat(second).isEqualTo(first)
    }

    /**
     * #244: the sticky action bar joins the CONTENT's bottom clearance —
     * the system inset at the bottom (max, never a sum) plus the bar's
     * height, so the Raw cap plans against the space the scrolled content
     * really owns.
     */
    @Test
    fun `the content bottom clearance carries the system inset plus the sticky bar`() {
        val barsOnly = WorkbenchInsets.contentBottomPx(
            systemBars = Insets.of(0, 0, 0, 48),
            displayCutout = Insets.NONE,
            ime = Insets.NONE,
            stickyBarPx = 0,
        )
        assertThat(barsOnly).isEqualTo(48)

        val withKeyboard = WorkbenchInsets.contentBottomPx(
            systemBars = Insets.of(0, 0, 0, 48),
            displayCutout = Insets.NONE,
            ime = Insets.of(0, 0, 0, 900),
            stickyBarPx = 120,
        )
        assertThat(withKeyboard).isEqualTo(900 + 120)
    }
}
