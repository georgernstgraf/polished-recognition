package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #253/#291 — the chevron rule of the ONE Raw access button, as a PURE
 * function (no view, no Robolectric). The drawable points DOWN; the rule is
 * the whole geometry of "the chevron points at the content":
 *
 *  - collapsed: `>` (toward the leading edge, -90°) — the field is shut and
 *    nothing sits under a downward chevron;
 *  - expanded: the ONE Raw bar above the field keeps `v` (0°).
 *
 * The view-level pin (the chevron really lands on these values) lives in
 * `WorkbenchActivityTest`; this file keeps the rule itself free of the harness.
 */
class FieldToggleTest {

    @Test
    fun `collapsed points right`() {
        assertThat(FieldToggle.rotation(expanded = false)).isEqualTo(-90f)
    }

    @Test
    fun `expanded above the content points down`() {
        assertThat(FieldToggle.rotation(expanded = true)).isEqualTo(0f)
    }
}
