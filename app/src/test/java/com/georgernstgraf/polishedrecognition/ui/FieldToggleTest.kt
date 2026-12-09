package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #253 — the chevron rule of the access button, as a PURE function (no view,
 * no Robolectric). The drawable points DOWN; the rule is the whole geometry of
 * "the chevron points at the content":
 *
 *  - collapsed: `>` in BOTH copies (toward the leading edge) — the field is shut
 *    and nothing sits under a downward chevron;
 *  - expanded: the bar ABOVE the field keeps `v` (0°), the bar BELOW turns `^`
 *    (180°).
 *
 * The view-level pin (all four chevrons really land on these values) lives in
 * `WorkbenchActivityTest`; this file keeps the rule itself free of the harness.
 */
class FieldToggleTest {

    @Test
    fun `collapsed points right in the top copy`() {
        assertThat(FieldToggle.rotation(expanded = false, belowField = false)).isEqualTo(-90f)
    }

    @Test
    fun `collapsed points right in the bottom copy too`() {
        assertThat(FieldToggle.rotation(expanded = false, belowField = true)).isEqualTo(-90f)
    }

    @Test
    fun `expanded above the content points down`() {
        assertThat(FieldToggle.rotation(expanded = true, belowField = false)).isEqualTo(0f)
    }

    @Test
    fun `expanded below the content points up`() {
        assertThat(FieldToggle.rotation(expanded = true, belowField = true)).isEqualTo(180f)
    }
}
