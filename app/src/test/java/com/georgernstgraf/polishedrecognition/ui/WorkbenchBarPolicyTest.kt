package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

/**
 * #265 — the pill's wrap rule, with NUMBERS (`pitfalls/testing.md`: Robolectric
 * reports the same text size for "English" and a whole sentence, so a rule
 * asserted against RENDERED widths would pin a lie).
 *
 * The measured shapes of the issue are the fixtures: a phone's usable pill
 * width of ≈349 dp (OnePlus) and ≈316 dp (A03), 48-dp buttons, the 56-dp
 * language floor, and the two language names — "English" (≈60 dp) and
 * "LLM, keep language" (≈150 dp). The arithmetic runs at density 3, where
 * 1 dp = 3 px, so every number below is a real device pixel count.
 */
class WorkbenchBarPolicyTest {

    /** The six slots of one row: access · ✦ · copy · share glyph · share logo. */
    private fun fixed(buttons: Int) = buttons * 48 * 3

    @Test
    fun `a short language name fits beside the buttons in one row`() {
        // OnePlus: 349 dp usable, five 48-dp columns, "English" at the floor.
        assertWithMessage("'English' beside five buttons must stay in ONE row")
            .that(WorkbenchBarPolicy.twoRows(availablePx = 349 * 3, fixedPx = fixed(5), languageMinPx = 60 * 3))
            .isFalse()
        // A03: 316 dp usable — still one row with the short name.
        assertWithMessage("'English' beside five buttons must stay in ONE row on the A03")
            .that(WorkbenchBarPolicy.twoRows(availablePx = 316 * 3, fixedPx = fixed(5), languageMinPx = 60 * 3))
            .isFalse()
    }

    @Test
    fun `a long language name wraps the pill`() {
        // "LLM, keep language" ≈ 150 dp: 240 + 150 = 390 dp > 316 dp (A03) …
        assertWithMessage("'LLM, keep language' must wrap on the A03")
            .that(WorkbenchBarPolicy.twoRows(availablePx = 316 * 3, fixedPx = fixed(5), languageMinPx = 150 * 3))
            .isTrue()
        // … and no longer fits the OnePlus' 349 dp either (the issue's own sum).
        assertWithMessage("'LLM, keep language' must wrap on the OnePlus too")
            .that(WorkbenchBarPolicy.twoRows(availablePx = 349 * 3, fixedPx = fixed(5), languageMinPx = 150 * 3))
            .isTrue()
    }

    @Test
    fun `an exact fit stays in one row and one pixel more wraps`() {
        val available = fixed(5) + 56 * 3
        assertWithMessage("an exact fit is not an overflow — it stays in one row")
            .that(WorkbenchBarPolicy.twoRows(available, fixed(5), 56 * 3))
            .isFalse()
        assertWithMessage("one pixel beyond the fit wraps the pill")
            .that(WorkbenchBarPolicy.twoRows(available, fixed(5), 56 * 3 + 1))
            .isTrue()
    }

    @Test
    fun `the language floor is 56 dp and it is the promise, not the measurement`() {
        assertWithMessage("the floor must be 56 dp (owner decision in #265)")
            .that(WorkbenchBarPolicy.LANGUAGE_FLOOR_DP).isEqualTo(56)
        assertWithMessage("56 dp at density 3 is 168 px")
            .that(WorkbenchBarPolicy.languageFloorPx(3f)).isEqualTo(168)
        assertWithMessage("a name narrower than the floor is planned with the floor")
            .that(WorkbenchBarPolicy.languageWidthPx(neededPx = 30, density = 3f)).isEqualTo(168)
        assertWithMessage("a wider name is planned with its own width")
            .that(WorkbenchBarPolicy.languageWidthPx(neededPx = 450, density = 3f)).isEqualTo(450)
    }

    /**
     * The #242 spinner is one more fixed column — the rule needs no change for
     * it, it only gets a bigger [fixedPx]. Pinned so the next ticket can rely
     * on that.
     */
    @Test
    fun `the rule takes one more fixed column without changing`() {
        assertWithMessage("with the #242 spinner's column the A03 wraps even with 'English'")
            .that(WorkbenchBarPolicy.twoRows(availablePx = 316 * 3, fixedPx = fixed(6), languageMinPx = 60 * 3))
            .isTrue()
    }
}
