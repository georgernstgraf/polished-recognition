package com.georgernstgraf.polishedrecognition.ui.contrast

import android.view.ContextThemeWrapper
import android.view.View
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.ui.WorkbenchActivity
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * #302 Q4 / #314: the Workbench carries no own colours — the root has no
 * background (the theme window background shows), the ONE bar masks in
 * `?android:attr/colorBackground` (opaque, equal to the theme background),
 * the hairlines are the system foreground at 30 % alpha (Q1) and the share
 * placeholder is a `#FF000000` vector tinted with the theme text role.
 *
 * Replaces the palette-half of the deleted `SurfacePaletteContrastTest`
 * (#314 dissolved the palette layer; readability is inherited from the
 * system theme — only the mechanism is gated here).
 */
@RunWith(RobolectricTestRunner::class)
class WorkbenchThemeTest {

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

        // #333: the divider/hairline views paint the ONE line role — the system
        // foreground at 30 % alpha (the alpha lives in the role, not on the view).
        val themed = ContextThemeWrapper(context, R.style.Theme_PolishedRecognition_Plain)
        val attrs = themed.obtainStyledAttributes(intArrayOf(android.R.attr.colorForeground))
        val foreground = try {
            attrs.getColorStateList(0)!!.defaultColor
        } finally {
            attrs.recycle()
        }
        val expectedLine = android.graphics.Color.argb(
            Math.round(0.3f * 255),
            android.graphics.Color.red(foreground),
            android.graphics.Color.green(foreground),
            android.graphics.Color.blue(foreground),
        )
        val lineRole = androidx.core.content.ContextCompat.getColorStateList(
            context, R.color.line,
        )!!.defaultColor
        assertWithMessage("R.color.line resolves to the theme foreground at 30 % alpha (#333)")
            .that(lineRole).isEqualTo(expectedLine)
        for (id in listOf(
            R.id.workbench_field_divider,
            R.id.raw_bar_top_line,
            R.id.raw_bar_bottom_line,
        )) {
            val line = activity.findViewById<View>(id)
            assertWithMessage("$id paints the ONE line role (#333)")
                .that(ViewColors.drawableColor(line.background, line.drawableState))
                .isEqualTo(expectedLine)
            assertWithMessage("$id carries no extra view alpha — the role owns the 30 % (#333)")
                .that(line.alpha).isWithin(1e-4f).of(1f)
        }
    }

    /**
     * The wiring is pinned as text, like [XmlColorPolicyTest] does: the
     * Workbench rests on the theme roles, no palette role survives.
     */
    @Test
    fun `the workbench wears the theme roles and no palette role`() {
        val res = moduleResDir()
        val page = File(res, "layout/activity_workbench.xml").readText()
        val rawBar = File(res, "layout/workbench_bar_raw.xml").readText()
        val spacer = File(res, "layout/workbench_wrap_spinner_item.xml").readText()
        val text = page + "\n" + rawBar + "\n" + spacer

        assertWithMessage("the page carries no own @color/surface background any more (#302 Q4)")
            .that(page).doesNotContain("@color/surface")
        assertWithMessage("the bar masks in the theme background (#302 Q4)")
            .that(rawBar).contains("android:background=\"?android:attr/colorBackground\"")
        assertWithMessage("the theme text role is still wired")
            .that(text).contains("?android:attr/textColorPrimary")

        // #333: the three Workbench dividers wear the ONE line role (@color/line =
        // the system foreground at 30 % alpha), with no extra view alpha.
        assertWithMessage("the field divider wears the line role")
            .that(page).contains("android:background=\"@color/line\"")
        assertWithMessage("the bar hairlines wear the line role")
            .that(rawBar).contains("android:background=\"@color/line\"")
        assertWithMessage("no Workbench divider references the deleted IME divider role")
            .that(text).doesNotContain("@color/recording_divider")
        val colourRefs = Regex("@color/([A-Za-z0-9_]+)").findAll(text)
            .map { it.groupValues[1] }.toSet()
        assertWithMessage("the Workbench layouts reference only the line role (#333)")
            .that(colourRefs).containsExactly("line")
        assertWithMessage("the raw language field drops the platform underline (#333)")
            .that(rawBar).contains("android:background=\"@null\"")

        // #314: the share placeholder is a mono vector; the bar's direct slot tints it.
        val placeholder = File(res, "drawable/ic_share_target_placeholder.xml").readText()
        assertWithMessage("the share placeholder is the canonical mono placeholder (#314)")
            .that(placeholder).contains("android:fillColor=\"#FF000000\"")
        assertWithMessage("the share placeholder carries no palette role any more")
            .that(placeholder).doesNotContain("@color/")
        val direct = Regex(
            "<ImageButton\\s+android:id=\"@\\+id/bar_share_direct\"[^>]*>",
            RegexOption.DOT_MATCHES_ALL,
        ).find(rawBar)?.value ?: throw AssertionError("bar_share_direct missing")
        assertWithMessage("bar_share_direct tints the placeholder with the theme text role")
            .that(direct).contains("android:tint=\"?android:attr/textColorPrimary\"")

        assertWithMessage("the workbench still wires the deleted accent_pill (#295)")
            .that(text).doesNotContain("@drawable/accent_pill")
        assertWithMessage("accent_pill.xml is deleted (#295)")
            .that(File(res, "drawable/accent_pill.xml").isFile).isFalse()
        for (palette in listOf("values/colors.xml", "values-night/colors.xml")) {
            val paletteText = File(res, palette).readText()
            assertWithMessage("$palette still declares the deleted pill_accent role (#295)")
                .that(paletteText).doesNotContain("name=\"pill_accent\"")
            assertWithMessage("$palette still declares the deleted pill_content role (#295)")
                .that(paletteText).doesNotContain("name=\"pill_content\"")
            assertWithMessage("$palette still declares the dissolved surface role (#314)")
                .that(paletteText).doesNotContain("name=\"surface\"")
        }
        assertWithMessage("the workbench still wires the deleted chip (#270-revised)")
            .that(text).doesNotContain("@drawable/app_icon_chip")
        assertWithMessage("app_icon_chip.xml is deleted (#270)")
            .that(File(res, "drawable/app_icon_chip.xml").isFile).isFalse()

        // #302 Q12: the language dropdown carries its label as contentDescription,
        // no hint, no dead textColorHint; the text colour is the theme role.
        assertWithMessage("the language text colour is the theme role (#295)")
            .that(rawBar).contains("android:textColor=\"?android:attr/textColorPrimary\"")
        assertWithMessage("the language label is a contentDescription (#302 Q12)")
            .that(rawBar).contains("android:contentDescription=\"@string/workbench_language\"")
        assertWithMessage("the language hint is gone (#302 Q12)")
            .that(rawBar).doesNotContain("android:hint=")
        assertWithMessage("dead textColorHint is gone (#302 N11)")
            .that(rawBar).doesNotContain("android:textColorHint=")
    }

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
}
