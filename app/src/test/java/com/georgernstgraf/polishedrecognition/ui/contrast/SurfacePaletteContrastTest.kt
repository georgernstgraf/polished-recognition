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
 *    in diesem grünton, aber etwas blasser"): the pill fill is the app icon's green
 *    (#1B5E20) at 30 % alpha, i.e. a TINT, not an opaque surface. Its pairs are
 *    therefore measured on the COMPOSITE over `surface` (the ground the bars actually
 *    sit on). The pill's text/hint/icons are pinned EXPLICITLY (never a selector):
 *    the platform's disabled dimming (#808080 / #8A8A8A on the pale green ≈ 2:1) can
 *    never be allowed near it — the accent_on_red precedent of #238. The floor is the
 *    NORMAL-text 4.5:1 (the dropdown is 13sp).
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

        // #270: the pill is the owner's PALE green — the alpha is the design
        // ("etwas blasser (mehr alpha)"), so the fill must stay translucent
        // and the pair must be measured on what is actually SEEN: the fill
        // composited over the page ground.
        assertWithMessage(
            "pill_accent must carry alpha — the owner's pale green IS the translucency " +
                "(#270); an opaque fill would be the loud accent #270 retired"
        ).that(Contrast.alpha(pillFill)).isLessThan(0xFF)
        assertWithMessage("pill_content must be opaque — translucency would fade into the pill")
            .that(Contrast.alpha(onPill)).isEqualTo(0xFF)
        val pill = Contrast.compositeOver(pillFill, surface)
        assertWithMessage(
            "the pill fill must keep some of the page visible — below 10 % alpha the tint " +
                "would read as an opaque block again"
        ).that(Contrast.alpha(pillFill)).isAtLeast(10)
        val pillRatio = Contrast.contrastRatio(onPill, pill)
        assertWithMessage(
            "pill_content ${Contrast.hex(onPill)} on the pill composite " +
                "${Contrast.hex(pill)} = ${Contrast.formatRatio(pillRatio)}:1 — below the " +
                "4.5:1 floor for the pill's normal-size text and hint (both states wear " +
                "this colour)"
        ).that(pillRatio).isAtLeast(4.5)

        assertWithMessage("card_outline must be opaque — the pill's hairline is its edge")
            .that(Contrast.alpha(outline)).isEqualTo(0xFF)
    }

    /**
     * #264, #270-revised: the logo chip is a BACKGROUND role (like `surface_card`) —
     * and since #270 ALL FOUR bars wear the same pale green pill, so it has ONE
     * ground: the pill composite over the page. It carries no text, so WCAG's
     * 4.5:1 is not its floor; the floor is perceptibility — a disc that measures
     * 1.0 against its ground is a disc nobody sees, i.e. the owner's "dezent"
     * would have collapsed into "absent". The 1.3:1 floor pins "visible on the
     * pill" without letting the disc shout. (The old warm sand #D8C9B2 FAILED
     * this on the green — 1.16:1 — which is why #270 lightens the chip.)
     */
    @Test
    @Config(qualifiers = "notnight")
    fun `the logo chip is perceptible on the pill - light`() {
        assertLogoChip()
    }

    @Test
    @Config(qualifiers = "night")
    fun `the logo chip is perceptible on the pill - night`() {
        assertLogoChip()
    }

    private fun assertLogoChip() {
        val context: Application = RuntimeEnvironment.getApplication()
        val chip = colour(context, R.color.logo_chip)
        assertWithMessage(
            "logo_chip must be opaque — a translucent disc composites with whatever pill " +
                "it sits on, so its measured ratio would be a lie"
        ).that(Contrast.alpha(chip)).isEqualTo(0xFF)

        val pill = Contrast.compositeOver(
            colour(context, R.color.pill_accent),
            colour(context, R.color.surface),
        )
        val ratio = Contrast.contrastRatio(chip, pill)
        assertWithMessage(
            "logo_chip ${Contrast.hex(chip)} on the pill composite ${Contrast.hex(pill)} " +
                "= ${Contrast.formatRatio(ratio)}:1 — below the 1.3:1 perceptibility " +
                "floor: the chip must read as a circle on the green pill (#264/#270)"
        ).that(ratio).isAtLeast(1.3)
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
            "@drawable/app_icon_chip" to "the logo chip of the share pair (#264)",
        ).forEach { (reference, role) ->
            assertWithMessage("the workbench layouts no longer wire $role ($reference)")
                .that(text).contains(reference)
        }

        // #270: BOTH bar modules wear the ONE pill — a reference in only one
        // file means a bar kept a private face, and the owner's "alle 4
        // Leisten gleich" broke.
        val rawBar = File(res, "layout/workbench_bar_raw.xml")
        val polishedBar = File(res, "layout/workbench_bar_polished.xml")
        for (bar in listOf(rawBar to "Raw", polishedBar to "Polished")) {
            assertWithMessage("${bar.first.path}: the ${bar.second} bar must wear the ONE " +
                "accent pill (#270)")
                .that(bar.first.readText()).contains("@drawable/accent_pill")
        }

        // The pill fill lives in the drawable.
        val pill = File(res, "drawable/accent_pill.xml")
        assertWithMessage("${pill.path} is missing — the wiring pin lost its file")
            .that(pill.isFile).isTrue()
        assertWithMessage("accent_pill.xml no longer fills with the palette's pill_accent")
            .that(pill.readText()).contains("@color/pill_accent")

        // #264/#270: the chip's fill is the background role — a literal or a
        // themed colour here would escape the two palettes.
        val chip = File(res, "drawable/app_icon_chip.xml")
        assertWithMessage("${chip.path} is missing — the wiring pin lost its file")
            .that(chip.isFile).isTrue()
        assertWithMessage("app_icon_chip.xml no longer fills with the palette's logo_chip")
            .that(chip.readText()).contains("@color/logo_chip")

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
