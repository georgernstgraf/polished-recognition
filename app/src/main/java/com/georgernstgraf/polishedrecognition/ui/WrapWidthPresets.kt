package com.georgernstgraf.polishedrecognition.ui

import java.util.Locale

/**
 * #242 (epic #249, rule 3) — the global wrap width's four choices in ONE
 * place. Two surfaces show them and both read this object:
 *
 *  - the Settings page's preset buttons in [OutputControlActivity] (they write
 *    the value into the draft's text field, exactly as before), and
 *  - the red pill's compact spinner in [RawBar] (it reads and writes the SAME
 *    `SettingsStore.wrapWidth` — no second truth, no second scale).
 *
 * The store treats `<= 0` as "no wrapping at all" and any value `>= 20` as a
 * valid width (#81/#100) — so a stored 90 is legitimate and the pill must show
 * it as its own entry. [entries] is what makes that promise: the four presets,
 * plus the stored value itself when it is none of them. The display never
 * dresses an odd value up as a preset.
 *
 * Labels are literals for the same reason `LanguageOptions` carries its own
 * ("English", "LLM, keep language"): both objects are pure and testable
 * without a Context, and the strings are not translated (the app ships
 * English-only UI). The Settings FIELD keeps digits — its text is parsed as an
 * Int (#194), so [fieldText] is the number itself, `0` included, and it is
 * formatted with `String.format(Locale.ROOT, "%d", …)` like every other
 * numeric prefill (CONVENTIONS, "Build-output warnings").
 */
object WrapWidthPresets {

    /** The stored value that disables wrapping (`<= 0` in the store, #81). */
    const val OFF = 0

    /** The pill's short label for [OFF] — "0 (off)" is the Settings field's own text. */
    const val OFF_LABEL = "off"

    /** The four choices, in the order both surfaces show them. */
    val widths: List<Int> = listOf(80, 120, 200, OFF)

    /** What the Settings text field receives: digits only, `0` for off. */
    fun fieldText(width: Int): String = String.format(Locale.ROOT, "%d", width)

    /** What the pill's spinner shows: the number itself, or [OFF_LABEL]. */
    fun label(width: Int): String = if (width <= OFF) OFF_LABEL else width.toString()

    /** The stored value as the spinner may display it: `<= 0` reads as [OFF]. */
    fun normalised(stored: Int): Int = if (stored <= OFF) OFF else stored

    /**
     * The spinner's entries for a stored [stored]: the four presets — plus the
     * stored value ITSELF when it is none of them (a stored 90 stands as its
     * own entry after "off"; the display does not lie).
     */
    fun entries(stored: Int): List<Int> {
        val shown = normalised(stored)
        return if (shown in widths) widths else widths + shown
    }
}
