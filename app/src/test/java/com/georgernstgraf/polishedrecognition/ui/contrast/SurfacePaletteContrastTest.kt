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
 * #238: the WARM palette's surface pairs, checked against the colours it is painted on.
 *
 * [TextPaletteContrastTest] pins the #161 text palette against the app THEME background —
 * the window every screen floats on. The warm design adds one more ground the same text
 * must survive on, plus one accent pair of its own:
 *
 *  - `surface` — the Workbench page ground (warm paper / warm charcoal). Since #257 the
 *    Workbench's whole content (the greyed previews, the Raw field, the Polished field)
 *    sits directly on it: no content surface carries a card background any more.
 *  - `surface_card` — the ground the PILLS are filled with (the red language pill keeps
 *    `accent_red`, the neutral Polished bar wears `surface_card`; #238/#251/#257);
 *  - `accent_on_red` on `accent_red` — the language pill's text and hint. The pill is a
 *    RED SURFACE, so the platform's disabled dimming (#808080 / #8A8A8A on red ≈ 1.4:1 /
 *    1.5:1) can never be allowed near it — the layout pins the same explicit colour for
 *    both states, and the floor here is the NORMAL-text 4.5:1 (the dropdown is 16sp).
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
    fun `warm light palette clears WCAG on surface, card and accent red`() {
        assertPalette()
    }

    @Test
    @Config(qualifiers = "night")
    fun `warm night palette clears WCAG on surface, card and accent red`() {
        assertPalette()
    }

    private fun assertPalette() {
        val context: Application = RuntimeEnvironment.getApplication()
        val surface = colour(context, R.color.surface)
        val card = colour(context, R.color.surface_card)
        val accent = colour(context, R.color.accent_red)
        val onAccent = colour(context, R.color.accent_on_red)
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

        assertWithMessage("accent_red must be opaque — the pill is a surface, not a tint")
            .that(Contrast.alpha(accent)).isEqualTo(0xFF)
        assertWithMessage("accent_on_red must be opaque — translucency would fade into the red")
            .that(Contrast.alpha(onAccent)).isEqualTo(0xFF)
        val accentRatio = Contrast.contrastRatio(onAccent, accent)
        assertWithMessage(
            "accent_on_red ${Contrast.hex(onAccent)} on accent_red ${Contrast.hex(accent)} = " +
                "${Contrast.formatRatio(accentRatio)}:1 — below the 4.5:1 floor for the " +
                "language pill's normal-size text and hint (both states wear this colour)"
        ).that(accentRatio).isAtLeast(4.5)

        assertWithMessage("card_outline must be opaque — the pill's hairline is its edge")
            .that(Contrast.alpha(outline)).isEqualTo(0xFF)
    }

    /**
     * #264: the logo chip is a BACKGROUND role (like `surface_card`) — but it
     * has TWO grounds to stay visible on: the red pill and the neutral one.
     * It carries no text, so WCAG's 4.5:1 is not its floor; the floor is
     * perceptibility — a disc that measures 1.0 against its ground is a disc
     * nobody sees, i.e. the owner's "dezent" would have collapsed into
     * "absent". The 1.3:1 floor pins "visible on both pills" without letting
     * the disc shout on either.
     */
    @Test
    @Config(qualifiers = "notnight")
    fun `the logo chip is perceptible on both pills - light`() {
        assertLogoChipp()
    }

    @Test
    @Config(qualifiers = "night")
    fun `the logo chip is perceptible on both pills - night`() {
        assertLogoChipp()
    }

    private fun assertLogoChipp() {
        val context: Application = RuntimeEnvironment.getApplication()
        val chip = colour(context, R.color.logo_chip)
        assertWithMessage(
            "logo_chip must be opaque — a translucent disc composites with whatever pill " +
                "it sits on, so its measured ratio would be a lie"
        ).that(Contrast.alpha(chip)).isEqualTo(0xFF)

        val grounds = listOf(
            "accent_red" to colour(context, R.color.accent_red),
            "surface_card" to colour(context, R.color.surface_card),
        )
        for ((name, ground) in grounds) {
            val ratio = Contrast.contrastRatio(chip, ground)
            assertWithMessage(
                "logo_chip ${Contrast.hex(chip)} on $name ${Contrast.hex(ground)} = " +
                    "${Contrast.formatRatio(ratio)}:1 — below the 1.3:1 perceptibility floor: " +
                    "the chip must read as a circle on BOTH pills (#264)"
            ).that(ratio).isAtLeast(1.3)
        }
    }

    /**
     * The palette is only real where it is WIRED: the Workbench must wear the roles, not
     * literals (XmlColorPolicyTest rule 1) and not theme defaults. Read as text, like
     * [XmlColorPolicyTest] does — this pins the #238 wiring itself.
     *
     * #257: the five CONTENT surfaces carry no background any more (the bars are the frame),
     * so the section-card drawables are deleted and are NOT pinned here. What the pin
     * follows is the page ground, the TWO PILLS and the on-red text pair — and the pills live
     * in the bar modules (#250/#251), which are read WITH the page.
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
            "@drawable/accent_pill" to "the signature red language pill",
            "@drawable/neutral_pill" to "the neutral Polished pill",
            "@color/accent_on_red" to "the red pill's text pair",
            "@drawable/app_icon_chip" to "the logo chip of the share pair (#264)",
        ).forEach { (reference, role) ->
            assertWithMessage("the workbench layouts no longer wire $role ($reference)")
                .that(text).contains(reference)
        }

        // The pill fill lives in the drawable, the on-red pair on the row's views.
        val pill = File(res, "drawable/accent_pill.xml")
        assertWithMessage("${pill.path} is missing — the wiring pin lost its file")
            .that(pill.isFile).isTrue()
        assertWithMessage("accent_pill.xml no longer fills with the palette's accent_red")
            .that(pill.readText()).contains("@color/accent_red")

        // #264: the chip's fill is the new background role — a literal or a
        // themed colour here would escape the two palettes.
        val chip = File(res, "drawable/app_icon_chip.xml")
        assertWithMessage("${chip.path} is missing — the wiring pin lost its file")
            .that(chip.isFile).isTrue()
        assertWithMessage("app_icon_chip.xml no longer fills with the palette's logo_chip")
            .that(chip.readText()).contains("@color/logo_chip")

        // The pill's text must be the explicit pair — a themed selector would dim the
        // disabled dropdown into unreadable grey on the red (≈1.4:1).
        // #250: the two hand-copied pills became ONE definition, so the
        // dropdown's pair is declared ONCE — the assertion is "the dropdown
        // pins textColor AND textColorHint", not a raw occurrence count of 2.
        assertWithMessage(
            "the language dropdown must pin textColor AND textColorHint to accent_on_red"
        ).that(Regex("android:textColor(Hint)?=\"@color/accent_on_red\"").findAll(text).count())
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
