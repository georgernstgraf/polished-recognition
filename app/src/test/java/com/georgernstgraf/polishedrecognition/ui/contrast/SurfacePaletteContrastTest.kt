package com.georgernstgraf.polishedrecognition.ui.contrast

import android.app.Application
import com.georgernstgraf.polishedrecognition.R
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * #238, #270-revised: the WARM palette's surface pairs, checked against the colours
 * they are painted on.
 *
 * [TextPaletteContrastTest] pins the #161 text palette against the app THEME background —
 * the window every screen floats on. The warm design adds one more ground the same text
 * must survive on, plus one accent pair of its own:
 *
 *  - `surface` — the Workbench page ground (warm paper / warm charcoal). Since #257 the
 *    Workbench's whole content (the greyed previews, the Raw field, the Polished field)
 *    sits directly on it: no content surface carries a card background any more.
 *  - `surface_card` — the card tone (the section cards are gone since #257, and #270
 *    deleted `neutral_pill`; it stays in the palette as the raised-ground role);
 *  - `pill_content` on the PILL — #270 (owner decision 2026-12-10: "alle 4 Leisten
 *    in diesem grünton, aber etwas blasser"): the pill is the app icon's green
 *    PALED — as the PRE-COMPOSITED opaque tone (30 % of #1B5E20 over the page
 *    ground), NOT a real alpha fill. The bars are sticky surfaces (#266) that
 *    must MASK the content scrolling beneath them; the first attempt used a
 *    real 30 % alpha and the field text shone through the pinned bars (the
 *    owner's device finding of 2026-12-10). The pill's text/hint/icons are
 *    pinned EXPLICITLY (never a selector): the platform's disabled dimming
 *    (#808080 / #8A8A8A on the pale green ≈ 2:1) can never be allowed near it
 *    — the accent_on_red precedent of #238. The floor is the NORMAL-text
 *    4.5:1 (the dropdown is 13sp).
 *
 * Ratios are documented in `values/colors.xml` / `values-night/colors.xml`; this test
 * pins the floors, never a threshold-lowering "fix".
 */
@RunWith(RobolectricTestRunner::class)
class SurfacePaletteContrastTest {

    /** One text-role row: the colour name and the floor its worst state must clear. */
    private data class Entry(val name: String, val threshold: Double)

    private val textPalette = listOf(
        Entry("text_primary_enabled", 4.5),
        Entry("text_secondary_enabled", 4.5),
        Entry("text_tertiary_enabled", 4.5),
        Entry("text_disabled", 3.0),
    )

    @Test
    @Config(qualifiers = "notnight")
    fun `warm light palette clears WCAG on surface, card and the green pill`() {
        assertPalette()
    }

    @Test
    @Config(qualifiers = "night")
    fun `warm night palette clears WCAG on surface, card and the green pill`() {
        assertPalette()
    }

    private fun assertPalette() {
        val context: Application = RuntimeEnvironment.getApplication()
        val surface = colour(context, R.color.surface)
        val card = colour(context, R.color.surface_card)
        val pillFill = colour(context, R.color.pill_accent)
        val onPill = colour(context, R.color.pill_content)
        val outline = colour(context, R.color.card_outline)

        listOf("surface" to surface, "surface_card" to card).forEach { (name, ground) ->
            assertWithMessage("$name must be opaque — a translucent ground breaks every ratio on it")
                .that(Contrast.alpha(ground)).isEqualTo(0xFF)
            textPalette.forEach { entry ->
                val text = colourByName(context, entry.name)
                val ratio = Contrast.contrastRatio(text, ground)
                val message = "${entry.name} ${Contrast.hex(text)} on $name " +
                    "${Contrast.hex(ground)} = ${Contrast.formatRatio(ratio)}:1"
                assertWithMessage("$message — below the ${entry.threshold}:1 floor")
                    .that(ratio).isAtLeast(entry.threshold)
            }
        }

        // #270: the pill is the owner's PALE green — as the PRE-COMPOSITED
        // OPAQUE tone. Opaqueness is a contract, not taste: the sticky bars
        // (#266) mask the content scrolling beneath them, and the first
        // attempt (a real 30 % alpha) shone the field text through.
        assertWithMessage(
            "pill_accent must be opaque — the pill is a sticky MASKING surface " +
                "(#266); a translucent fill shows the scrolled content through " +
                "(the 2026-12-10 device finding)"
        ).that(Contrast.alpha(pillFill)).isEqualTo(0xFF)
        assertWithMessage("pill_content must be opaque — translucency would fade into the pill")
            .that(Contrast.alpha(onPill)).isEqualTo(0xFF)
        val pillRatio = Contrast.contrastRatio(onPill, pillFill)
        assertWithMessage(
            "pill_content ${Contrast.hex(onPill)} on pill_accent " +
                "${Contrast.hex(pillFill)} = ${Contrast.formatRatio(pillRatio)}:1 — below the " +
                "4.5:1 floor for the pill's normal-size text and hint (both states wear " +
                "this colour)"
        ).that(pillRatio).isAtLeast(4.5)

        assertWithMessage("card_outline must be opaque — the pill's hairline is its edge")
            .that(Contrast.alpha(outline)).isEqualTo(0xFF)
    }

    /**
     * The palette is only real where it is WIRED: the Workbench must wear the roles, not
     * literals (XmlColorPolicyTest rule 1) and not theme defaults. Read as text, like
     * [XmlColorPolicyTest] does — this pins the #238/#270 wiring itself.
     *
     * #257: the five CONTENT surfaces carry no background any more (the bars are the frame),
     * so the section-card drawables are deleted and are NOT pinned here. #270: ALL FOUR
     * bars wear the ONE `accent_pill` (the pale green; `neutral_pill` is deleted), and
     * the pill's text pair is `pill_content`.
     */
    @Test
    fun `the workbench wears the palette roles`() {
        val res = moduleResDir()
        val files = listOf(
            "layout/activity_workbench.xml" to "the page",
            "layout/workbench_bar_raw.xml" to "the Raw bar module (#250)",
            "layout/workbench_bar_raw_head.xml" to "the Raw head row module (#288)",
            "layout/workbench_bar_raw_actions.xml" to "the Raw action row module (#288)",
            "layout/workbench_bar_polished.xml" to "the Polished bar module (#251)",
            "layout/workbench_bar_share.xml" to "the share pair module (#264)",
        ).map { (path, role) ->
            File(res, path).also {
                assertWithMessage("${it.path} is missing — the wiring pin lost $role")
                    .that(it.isFile).isTrue()
            }
        }
        val text = files.joinToString("\n") { it.readText() }

        listOf(
            "@color/surface" to "the page ground",
            "@drawable/accent_pill" to "the accent pill",
            "@color/pill_content" to "the pill's text pair",
        ).forEach { (reference, role) ->
            assertWithMessage("the workbench layouts no longer wire $role ($reference)")
                .that(text).contains(reference)
        }

        // #270: BOTH bar modules wear the ONE pill — a reference in only one
        // file means a bar kept a private face, and the owner's "alle 4
        // Leisten gleich" broke. #291: the seam bar is gone.
        val rawBar = File(res, "layout/workbench_bar_raw.xml")
        val polishedBar = File(res, "layout/workbench_bar_polished.xml")
        for (bar in listOf(rawBar to "Raw", polishedBar to "Polished")) {
            assertWithMessage("${bar.first.path}: the ${bar.second} bar must wear the ONE " +
                "accent pill (#270)")
                .that(bar.first.readText()).contains("@drawable/accent_pill")
        }

        // #291: the bold divider between the fields wears the recording_divider
        // role (owner decision Q1) — the page layout is its one declaration.
        assertWithMessage("activity_workbench.xml must carry the divider role (#291)")
            .that(File(res, "layout/activity_workbench.xml").readText())
            .contains("@color/recording_divider")

        // The pill fill lives in the drawable.
        val pill = File(res, "drawable/accent_pill.xml")
        assertWithMessage("${pill.path} is missing — the wiring pin lost its file")
            .that(pill.isFile).isTrue()
        assertWithMessage("accent_pill.xml no longer fills with the palette's pill_accent")
            .that(pill.readText()).contains("@color/pill_accent")

        // #270-revised: the direct slot sits directly on the pill — the chip
        // is deleted. Pin its ABSENCE: a surviving reference or drawable file
        // means the oval disc the owner rejected is back.
        assertWithMessage(
            "the workbench still wires the deleted chip — the direct slot sits " +
                "directly on the pill green (#270-revised)"
        ).that(text).doesNotContain("@drawable/app_icon_chip")
        val chip = File(res, "drawable/app_icon_chip.xml")
        assertWithMessage("app_icon_chip.xml is deleted — the chip oval is retired (#270)")
            .that(chip.isFile).isFalse()

        // The pill's text must be the explicit pair — a themed selector would dim the
        // disabled dropdown into unreadable grey on the pale green.
        // #250: the two hand-copied pills became ONE definition, so the
        // dropdown's pair is declared ONCE — the assertion is "the dropdown
        // pins textColor AND textColorHint", not a raw occurrence count of 2.
        assertWithMessage(
            "the language dropdown must pin textColor AND textColorHint to pill_content"
        ).that(Regex("android:textColor(Hint)?=\"@color/pill_content\"").findAll(text).count())
            .isAtLeast(2)
    }

    /** The `app` module's `src/main/res` — unit tests run with the module as cwd (#163). */
    private fun moduleResDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val res = File(dir, "src/main/res/layout")
            if (res.isDirectory) return File(dir, "src/main/res")
            dir = dir.parentFile
        }
        throw AssertionError(
            "cannot locate src/main/res from " +
                File(System.getProperty("user.dir") ?: ".").absolutePath
        )
    }

    private fun colour(context: Application, id: Int): Int = context.getColor(id)

    private fun colourByName(context: Application, name: String): Int {
        val id = context.resources.getIdentifier(name, "color", context.packageName)
        assertWithMessage("colour resource $name is missing").that(id).isNotEqualTo(0)
        return context.getColor(id)
    }
}
