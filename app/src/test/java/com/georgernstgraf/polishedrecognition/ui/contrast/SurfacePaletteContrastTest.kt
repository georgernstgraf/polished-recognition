package com.georgernstgraf.polishedrecognition.ui.contrast

import android.app.Application
import android.view.View
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.ui.WorkbenchActivity
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * #238, #270-revised, #295: the WARM palette's surface pairs, checked against
 * the colours they are painted on.
 *
 * [TextPaletteContrastTest] pins the #161 text palette against the app THEME
 * background — the window every screen floats on. The warm design adds the
 * Workbench page ground:
 *
 *  - `surface` — the Workbench page ground (warm paper / warm charcoal). Since
 *    #257 the Workbench's whole content sits directly on it, and since #295
 *    the two sticky bars carry `surface` as their OPAQUE masking ground (the
 *    green `pill_accent`/`pill_content` roles are deleted; no border, no
 *    radius). Opaqueness is the contract: the sticky bars (#266) must mask
 *    the content scrolling beneath them.
 *  - `surface_card` — the raised card tone (the section cards are gone since
 *    #257; it stays in the palette as the raised-ground role).
 *  - `text_disabled` on `surface` keeps the 3:1 floor — the disabled dimming
 *    of a bar button now happens on the transparent page-colour bar.
 *
 * Ratios are documented in `values/colors.xml` / `values-night/colors.xml`;
 * this test pins the floors, never a threshold-lowering "fix".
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
    fun `warm light palette clears WCAG on surface and card`() {
        assertPalette()
    }

    @Test
    @Config(qualifiers = "night")
    fun `warm night palette clears WCAG on surface and card`() {
        assertPalette()
    }

    private fun assertPalette() {
        val context: Application = RuntimeEnvironment.getApplication()
        val surface = colour(context, R.color.surface)

        listOf(
            "surface" to surface,
            "surface_card" to colour(context, R.color.surface_card),
        ).forEach { (name, ground) ->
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

        assertWithMessage(
            "surface must be opaque — the sticky bars use it as their opaque " +
                "masking ground (#295 Q1 / #266)"
        ).that(Contrast.alpha(surface)).isEqualTo(0xFF)

        assertWithMessage("card_outline must be opaque — the hairline role")
            .that(Contrast.alpha(colour(context, R.color.card_outline))).isEqualTo(0xFF)
    }

    /**
     * #302 Q4/N5: the Workbench root has no own background and the ONE bar
     * masks in the theme default — opaque, equal to `?android:attr/colorBackground`
     * AND to `windowBackground`, and the root's effective ground is the same
     * pixel. Checked on the inflated screen in both modes.
     */
    @Test
    @Config(qualifiers = "notnight")
    fun `the workbench mask is the opaque theme background in light mode`() {
        assertWorkbenchMask()
    }

    @Test
    @Config(qualifiers = "night")
    fun `the workbench mask is the opaque theme background in night mode`() {
        assertWorkbenchMask()
    }

    private fun assertWorkbenchMask() {
        val activity = Robolectric.buildActivity(WorkbenchActivity::class.java).setup().get()
        val root = activity.findViewById<View>(R.id.workbench_root)
        val bar = activity.findViewById<View>(R.id.raw_bar_top)
        val context = activity
        val colorBackground = ViewColors.themeBackgroundColor(context)
        val windowBackground = ViewColors.themeWindowBackgroundColor(context)

        assertWithMessage("colorBackground must equal windowBackground on the app theme")
            .that(colorBackground).isEqualTo(windowBackground)
        val mask = ViewColors.effectiveBackground(bar)
        assertWithMessage("the bar mask must be opaque")
            .that(Contrast.alpha(mask)).isEqualTo(0xFF)
        assertWithMessage("the bar mask must be the theme colorBackground (#302 Q4)")
            .that(mask).isEqualTo(colorBackground)
        assertWithMessage("the bar mask must match windowBackground (#302 Q4)")
            .that(mask).isEqualTo(windowBackground)
        assertWithMessage("the Workbench root carries no own background (#302 Q4)")
            .that(root.background).isNull()
        assertWithMessage("the root's ground equals the bar mask")
            .that(ViewColors.effectiveBackground(root)).isEqualTo(mask)
        // The hairline views are the recording_divider role.
        for (id in listOf(R.id.raw_bar_top_line, R.id.raw_bar_bottom_line)) {
            assertThat(Contrast.alpha(ViewColors.effectiveBackground(activity.findViewById<View>(id))))
                .isGreaterThan(0)
        }
    }

    /**
     * The palette is only real where it is WIRED: the Workbench must wear the
     * roles, not literals (XmlColorPolicyTest rule 1) and not theme defaults.
     * Read as text, like [XmlColorPolicyTest] does.
     *
     * #302: the Workbench root carries no background, the ONE bar masks in
     * `?android:attr/colorBackground`; @color/surface stays declared as a
     * palette role only (the warm palette pairs are still checked above).
     */
    @Test
    fun `the workbench wears the palette roles`() {
        val res = moduleResDir()
        val files = listOf(
            "layout/activity_workbench.xml" to "the page",
            "layout/workbench_bar_raw.xml" to "the bar module (#302)",
            "layout/workbench_wrap_spinner_item.xml" to "the wrap spinner label (#242)",
        ).map { (path, role) ->
            File(res, path).also {
                assertWithMessage("${it.path} is missing — the wiring pin lost $role")
                    .that(it.isFile).isTrue()
            }
        }
        val text = files.joinToString("\n") { it.readText() }

        assertWithMessage("the page carries no own @color/surface background any more (#302 Q4)")
            .that(File(res, "layout/activity_workbench.xml").readText())
            .doesNotContain("@color/surface")
        assertWithMessage("the bar masks in the theme background (#302 Q4)")
            .that(File(res, "layout/workbench_bar_raw.xml").readText())
            .contains("android:background=\"?android:attr/colorBackground\"")
        assertWithMessage("the theme text role is still wired")
            .that(text).contains("?android:attr/textColorPrimary")

        assertWithMessage("the workbench still wires the deleted accent_pill (#295)")
            .that(text).doesNotContain("@drawable/accent_pill")
        val pill = File(res, "drawable/accent_pill.xml")
        assertWithMessage("accent_pill.xml is deleted — the green pill is retired (#295)")
            .that(pill.isFile).isFalse()
        for (palette in listOf("values/colors.xml", "values-night/colors.xml")) {
            val paletteText = File(res, palette).readText()
            assertWithMessage("$palette still declares the deleted pill_accent role (#295)")
                .that(paletteText).doesNotContain("name=\"pill_accent\"")
            assertWithMessage("$palette still declares the deleted pill_content role (#295)")
                .that(paletteText).doesNotContain("name=\"pill_content\"")
            // #302 Q4: the warm roles stay declared, just no longer the Workbench ground.
            assertWithMessage("$palette keeps the surface role (#302 Q4)")
                .that(paletteText).contains("name=\"surface\"")
        }
        val placeholder = File(res, "drawable/ic_share_target_placeholder.xml").readText()
        assertWithMessage("the share placeholder must wear the theme text role (#295)")
            .that(placeholder).contains("@color/text_primary_enabled")

        assertWithMessage("activity_workbench.xml must carry the divider role (#291)")
            .that(File(res, "layout/activity_workbench.xml").readText())
            .contains("@color/recording_divider")
        assertWithMessage("the bar must carry the hairline role (#302 Q3)")
            .that(File(res, "layout/workbench_bar_raw.xml").readText())
            .contains("@color/recording_divider")

        assertWithMessage("the workbench still wires the deleted chip (#270-revised)")
            .that(text).doesNotContain("@drawable/app_icon_chip")
        val chip = File(res, "drawable/app_icon_chip.xml")
        assertWithMessage("app_icon_chip.xml is deleted — the chip oval is retired (#270)")
            .that(chip.isFile).isFalse()

        // #302 Q12: the language dropdown carries its label as contentDescription,
        // no hint, no dead textColorHint; the text colour is the theme role.
        val rawBar = File(res, "layout/workbench_bar_raw.xml").readText()
        assertWithMessage("the language text colour is the theme role (#295)")
            .that(rawBar).contains("android:textColor=\"?android:attr/textColorPrimary\"")
        assertWithMessage("the language label is a contentDescription (#302 Q12)")
            .that(rawBar).contains("android:contentDescription=\"@string/workbench_language\"")
        assertWithMessage("the language hint is gone (#302 Q12)")
            .that(rawBar).doesNotContain("android:hint=")
        assertWithMessage("dead textColorHint is gone (#302 N11)")
            .that(rawBar).doesNotContain("android:textColorHint=")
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
