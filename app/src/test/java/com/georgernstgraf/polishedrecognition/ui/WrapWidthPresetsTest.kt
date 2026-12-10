package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import java.util.Locale
import org.junit.Test

/**
 * #242 (epic #249, rule 3): `WrapWidthPresets` is THE one place for the four
 * global wrap widths — the Settings page's preset buttons and the red pill's
 * spinner both read it, so the two surfaces cannot drift apart.
 *
 * Pure JUnit: the object carries no Android type at all (no Context, no
 * resource id), exactly like `config/LanguageOptions` — the labels are literals
 * because the app ships English-only UI.
 */
class WrapWidthPresetsTest {

    @Test
    fun `the four choices are 80, 120, 200 and off — in that order`() {
        assertThat(WrapWidthPresets.widths).containsExactly(80, 120, 200, 0).inOrder()
        assertThat(WrapWidthPresets.OFF).isEqualTo(0)
    }

    @Test
    fun `the pill labels the numbers themselves and zero as off`() {
        assertThat(WrapWidthPresets.label(80)).isEqualTo("80")
        assertThat(WrapWidthPresets.label(120)).isEqualTo("120")
        assertThat(WrapWidthPresets.label(200)).isEqualTo("200")
        assertThat(WrapWidthPresets.label(0)).isEqualTo("off")
        // The store's own "off" is `<= 0` (#81) — a negative value must not print "-5".
        assertThat(WrapWidthPresets.label(-5)).isEqualTo("off")
        // A stored odd width keeps its own label — the display does not lie.
        assertThat(WrapWidthPresets.label(90)).isEqualTo("90")
    }

    @Test
    fun `the settings field receives digits only — 0 stays the spelling of off`() {
        assertThat(WrapWidthPresets.fieldText(80)).isEqualTo("80")
        assertThat(WrapWidthPresets.fieldText(200)).isEqualTo("200")
        assertThat(WrapWidthPresets.fieldText(WrapWidthPresets.OFF)).isEqualTo("0")
    }

    /**
     * #268 review (CONVENTIONS, "Build-output warnings"): the numeric prefill is
     * `String.format(Locale.ROOT, "%d", value)`. The field is re-parsed with
     * `toInt()`, so it must stay ASCII digits — a locale-aware `%d` renders
     * Arabic-Indic digits under `ar-EG-u-nu-arab` and the round trip breaks.
     * The guard is the FORMAT CALL: this test fails the moment someone drops
     * the `Locale.ROOT`.
     */
    @Test
    fun `the field text stays ASCII digits under a foreign default locale`() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"))
            assertThat(WrapWidthPresets.fieldText(200)).isEqualTo("200")
            assertThat(WrapWidthPresets.fieldText(WrapWidthPresets.OFF)).isEqualTo("0")
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test
    fun `a preset stored value offers exactly the four presets`() {
        for (stored in WrapWidthPresets.widths) {
            assertThat(WrapWidthPresets.entries(stored))
                .containsExactly(80, 120, 200, 0).inOrder()
        }
        assertThat(WrapWidthPresets.entries(-3)).containsExactly(80, 120, 200, 0).inOrder()
    }

    @Test
    fun `a stored non-preset width stands as its own entry`() {
        assertThat(WrapWidthPresets.entries(90)).containsExactly(80, 120, 200, 0, 90).inOrder()
        // The displayed value is what the spinner selects — 90 is not dressed up as 80.
        assertThat(WrapWidthPresets.normalised(90)).isEqualTo(90)
        assertThat(WrapWidthPresets.entries(20)).containsExactly(80, 120, 200, 0, 20).inOrder()
    }

    @Test
    fun `a stored value at or below zero normalises to off`() {
        assertThat(WrapWidthPresets.normalised(0)).isEqualTo(WrapWidthPresets.OFF)
        assertThat(WrapWidthPresets.normalised(-7)).isEqualTo(WrapWidthPresets.OFF)
    }
}
