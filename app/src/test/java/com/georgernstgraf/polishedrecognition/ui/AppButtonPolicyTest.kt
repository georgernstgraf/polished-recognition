package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import javax.xml.parsers.SAXParserFactory

/**
 * #314 follow-up (button polish): the static geometry/spacing policy for the
 * AppButton style and the Settings layouts. Static SAX only — no Robolectric
 * TextMetrics (pitfalls/testing.md: Robolectric does not measure text widths
 * or heights).
 *
 * Pinned:
 *  1. Every `<Button>` in `layout/` and `layout-land/` wears
 *     `style="@style/AppButton"`. The only documented exception is the five
 *     Workbench action-row buttons (`workbench_retry_stt`,
 *     `workbench_restore_text`, `workbench_restore_temp`, `workbench_share_audio`,
 *     `workbench_dismiss_leftover` in `activity_workbench.xml`; the fifth is
 *     the #339 Restore of an interrupted save): they sit in the
 *     `buttonBarStyle` row with `?android:attr/buttonBarButtonStyle`
 *     (#191, equal-weight action bar, GONE by default; pinned by
 *     `WorkbenchLayoutPolicyTest`).
 *  2. `values/themes.xml` AppButton — branch A: `minWidth`/`minHeight` 0dp
 *     (overriding Widget.Material.Button's 88dp/48dp), 12dp padding on all
 *     four sides, `includeFontPadding=false`, background `@drawable/app_button_bg`;
 *     the drawable stays `<ripple>`-rooted with NO `<inset>`.
 *  3. Spacing: Advanced `config_export` marginBottom=8dp, `config_import`
 *     marginBottom=4dp with `config_hint` marginTop=4dp (8dp below the
 *     button, #322); the five Settings category descriptions carry
 *     marginTop=4dp (N2, owner-accepted 2026-12-21; 4dp stays); the Output
 *     Control preset row gives 8dp `layout_marginStart` to
 *     `wrap_120`/`wrap_200`/`wrap_off` and none to `wrap_80` (no marginEnd
 *     on the first three); `wrap_width_hint` marginBottom=8dp and
 *     `app_wrap_hint` marginTop=4dp (with the 4dp Forget wrapper
 *     marginBottom → 8dp total, #322).
 *  4. Vacuum guards: at least the 23 AppButton buttons, the five allow-listed
 *     leftover buttons and the four preset ids must actually be found.
 */
class AppButtonPolicyTest {

    private data class Element(
        val file: String,
        val name: String,
        val attributes: Map<String, String>,
    )

    private fun moduleDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/layout").isDirectory) return dir
            dir = dir.parentFile
        }
        throw AssertionError(
            "cannot locate the app module (src/main/res/layout) from " +
                File(System.getProperty("user.dir") ?: ".").absolutePath
        )
    }

    private fun resDir(): File = File(moduleDir(), "src/main/res")

    private fun parse(file: File): List<Element> {
        val elements = mutableListOf<Element>()
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = false
        factory.isValidating = false
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        file.inputStream().use { input ->
            factory.newSAXParser().parse(
                input,
                object : DefaultHandler() {
                    override fun startElement(
                        uri: String?,
                        localName: String?,
                        qName: String,
                        atts: Attributes,
                    ) {
                        val attributes = LinkedHashMap<String, String>(atts.length)
                        for (i in 0 until atts.length) {
                            attributes[atts.getQName(i)] = atts.getValue(i)
                        }
                        elements += Element(file.name, qName, attributes)
                    }
                },
            )
        }
        return elements
    }

    private fun idOf(element: Element): String? =
        element.attributes["android:id"]
            ?.removePrefix("@+id/")
            ?.removePrefix("@id/")

    private fun layoutFiles(): List<File> =
        listOf(File(resDir(), "layout"), File(resDir(), "layout-land"))
            .filter { it.isDirectory }
            .flatMap { dir -> dir.listFiles { f -> f.isFile && f.extension == "xml" }?.toList().orEmpty() }
            .sortedBy { it.path }

    private fun elementIn(fileName: String, id: String): Element? =
        parse(File(resDir(), "layout/$fileName"))
            .firstOrNull { idOf(it) == id }

    private fun styleItems(themes: File, styleName: String): Map<String, String> {
        val text = themes.readText()
        val block = Regex(
            "<style\\s+name=\"${Regex.escape(styleName)}\"[^>]*>(.*?)</style>",
            RegexOption.DOT_MATCHES_ALL,
        ).find(text)?.groupValues?.get(1)
            ?: throw AssertionError("values/themes.xml declares no style $styleName")
        return Regex("<item\\s+name=\"([^\"]+)\">([^<]+)</item>")
            .findAll(block)
            .associate { it.groupValues[1] to it.groupValues[2] }
    }

    // ------------------------------------------------------------------ 1

    @Test
    fun `every Button wears AppButton except the four Workbench leftover action buttons`() {
        val allowedWithoutAppButton = setOf(
            "workbench_retry_stt",
            "workbench_restore_text",
            "workbench_restore_temp",
            "workbench_share_audio",
            "workbench_dismiss_leftover",
        )
        var buttons = 0
        var appButtons = 0
        val violations = mutableListOf<String>()
        val allowedSeen = mutableSetOf<String>()

        for (file in layoutFiles()) {
            for (element in parse(file)) {
                if (element.name != "Button") continue
                buttons++
                val id = idOf(element)
                val style = element.attributes["style"]
                if (style == "@style/AppButton") {
                    appButtons++
                } else if (id != null && id in allowedWithoutAppButton) {
                    allowedSeen += id
                } else {
                    violations += "${file.name} Button ${id ?: "(no id)"} wears " +
                        "style=$style instead of @style/AppButton"
                }
            }
        }

        assertWithMessage(
            "every text Button must wear @style/AppButton:\n" + violations.joinToString("\n")
        ).that(violations).isEmpty()
        assertWithMessage("the button scan collapsed — only $buttons Buttons found")
            .that(buttons).isAtLeast(26)
        assertWithMessage("expected at least the 23 AppButton buttons (17 + 5 category + 1 debugging explorer), found $appButtons")
            .that(appButtons).isAtLeast(23)
        assertWithMessage("the five allow-listed Workbench action-row buttons must exist")
            .that(allowedSeen).containsExactlyElementsIn(allowedWithoutAppButton)
    }

    @Test
    fun `the five Settings category buttons wear AppButton`() {
        for (id in listOf(
            "category_providers", "category_prompts", "category_output",
            "category_advanced", "category_debugging",
        )) {
            val element = elementIn("activity_settings.xml", id)
                ?: throw AssertionError("activity_settings.xml is missing $id")
            assertWithMessage("Settings category button $id must wear @style/AppButton")
                .that(element.attributes["style"]).isEqualTo("@style/AppButton")
        }
    }

    // ------------------------------------------------------------------ 2

    @Test
    fun `AppButton pins branch A geometry and the background keeps its ripple root`() {
        val items = styleItems(File(resDir(), "values/themes.xml"), "AppButton")
        assertWithMessage("AppButton items: $items").that(items).containsExactly(
            "android:background", "@drawable/app_button_bg",
            "android:minWidth", "0dp",
            "android:minHeight", "0dp",
            "android:paddingStart", "12dp",
            "android:paddingEnd", "12dp",
            "android:paddingTop", "12dp",
            "android:paddingBottom", "12dp",
            "android:includeFontPadding", "false",
        )

        val background = parse(File(resDir(), "drawable/app_button_bg.xml"))
        assertWithMessage("app_button_bg.xml must keep its <ripple> root (no <inset>)")
            .that(background.first().name).isEqualTo("ripple")
        assertWithMessage("app_button_bg.xml must contain no <inset> element")
            .that(background.none { it.name == "inset" }).isTrue()
        val corner = background.firstOrNull { it.name == "corners" }
            ?: throw AssertionError("app_button_bg.xml is missing <corners>")
        assertWithMessage("AppButton keeps its 6dp corners")
            .that(corner.attributes["android:radius"]).isEqualTo("6dp")
        val stroke = background.firstOrNull { it.name == "stroke" }
            ?: throw AssertionError("app_button_bg.xml is missing <stroke>")
        assertWithMessage("the button border wears the ONE line role (#333)")
            .that(stroke.attributes["android:color"]).isEqualTo("@color/line")

        val chip = parse(File(resDir(), "drawable/help_chip.xml"))
        val chipCorner = chip.firstOrNull { it.name == "corners" }
            ?: throw AssertionError("help_chip.xml is missing <corners>")
        assertWithMessage("the help chip stays a pill (#333)")
            .that(chipCorner.attributes["android:radius"]).isEqualTo("999dp")
        val chipStroke = chip.firstOrNull { it.name == "stroke" }
            ?: throw AssertionError("help_chip.xml is missing <stroke>")
        assertWithMessage("the help pill border wears the ONE line role (#333)")
            .that(chipStroke.attributes["android:color"]).isEqualTo("@color/line")
    }

    // ------------------------------------------------------------------ 3

    @Test
    fun `Advanced config spacing is 8dp between the buttons and 8dp before the hint`() {
        val export = elementIn("activity_advanced.xml", "config_export")
            ?: throw AssertionError("activity_advanced.xml is missing config_export")
        val import = elementIn("activity_advanced.xml", "config_import")
            ?: throw AssertionError("activity_advanced.xml is missing config_import")
        assertWithMessage("config_export layout_marginBottom")
            .that(export.attributes["android:layout_marginBottom"]).isEqualTo("8dp")
        assertWithMessage("config_import layout_marginBottom")
            .that(import.attributes["android:layout_marginBottom"]).isEqualTo("4dp")

        val hint = parse(File(resDir(), "layout/activity_advanced.xml")).firstOrNull {
            it.name == "TextView" && it.attributes["android:text"] == "@string/config_hint"
        } ?: throw AssertionError("activity_advanced.xml is missing the config_hint TextView")
        assertWithMessage("config_hint layout_marginStart stays 4dp")
            .that(hint.attributes["android:layout_marginStart"]).isEqualTo("4dp")
        assertWithMessage("config_hint layout_marginTop is 4dp (8dp total below the Import button, #322)")
            .that(hint.attributes["android:layout_marginTop"]).isEqualTo("4dp")
        assertWithMessage("config_hint layout_marginBottom stays 16dp")
            .that(hint.attributes["android:layout_marginBottom"]).isEqualTo("16dp")
    }

    @Test
    fun `Output Control hints carry the 8dp spacing (#322)`() {
        val output = parse(File(resDir(), "layout/activity_output_control.xml"))
        val wrapHint = output.firstOrNull {
            it.name == "TextView" && it.attributes["android:text"] == "@string/wrap_width_hint"
        } ?: throw AssertionError("activity_output_control.xml is missing the wrap_width_hint TextView")
        assertWithMessage("wrap_width_hint layout_marginStart stays 4dp")
            .that(wrapHint.attributes["android:layout_marginStart"]).isEqualTo("4dp")
        assertWithMessage("wrap_width_hint layout_marginBottom is 8dp (#322)")
            .that(wrapHint.attributes["android:layout_marginBottom"]).isEqualTo("8dp")

        val hint = output.firstOrNull {
            it.name == "TextView" && it.attributes["android:text"] == "@string/app_wrap_hint"
        } ?: throw AssertionError("activity_output_control.xml is missing the app_wrap_hint TextView")
        assertWithMessage("app_wrap_hint layout_marginStart stays 4dp")
            .that(hint.attributes["android:layout_marginStart"]).isEqualTo("4dp")
        assertWithMessage("app_wrap_hint layout_marginTop is 4dp (8dp total below the Forget wrapper's 4dp, #322)")
            .that(hint.attributes["android:layout_marginTop"]).isEqualTo("4dp")
        assertWithMessage("app_wrap_hint layout_marginBottom stays 12dp")
            .that(hint.attributes["android:layout_marginBottom"]).isEqualTo("12dp")
    }

    @Test
    fun `Settings category descriptions carry marginTop 4dp (provisional, N2)`() {
        // PROVISIONAL (N2): the owner decides 4 vs 8dp on the device check; if 8dp
        // wins, change the five TextViews and this pin together.
        val settings = parse(File(resDir(), "layout/activity_settings.xml"))
        for (desc in listOf(
            "settings_category_providers_desc",
            "settings_category_prompts_desc",
            "settings_category_output_desc",
            "settings_category_advanced_desc",
            "settings_category_debugging_desc",
        )) {
            val view = settings.firstOrNull {
                it.name == "TextView" && it.attributes["android:text"] == "@string/$desc"
            } ?: throw AssertionError("activity_settings.xml is missing the $desc TextView")
            assertWithMessage("$desc layout_marginTop (provisional 4dp, N2)")
                .that(view.attributes["android:layout_marginTop"]).isEqualTo("4dp")
            assertWithMessage("$desc layout_marginStart stays 4dp")
                .that(view.attributes["android:layout_marginStart"]).isEqualTo("4dp")
        }
    }

    // ------------------------------------------------------------------ 4

    @Test
    fun `Output Control preset row gives the following buttons an 8dp marginStart`() {
        val ids = listOf("wrap_80", "wrap_120", "wrap_200", "wrap_off")
        val found = mutableMapOf<String, Element>()
        for (id in ids) {
            val element = elementIn("activity_output_control.xml", id)
                ?: throw AssertionError("activity_output_control.xml is missing $id")
            found[id] = element
        }
        assertWithMessage("all four preset ids must be present")
            .that(found.keys).containsExactlyElementsIn(ids)
        assertWithMessage("wrap_80 stays without a margin")
            .that(found.getValue("wrap_80").attributes.keys)
            .containsNoneOf("android:layout_marginStart", "android:layout_marginEnd")
        for (id in listOf("wrap_120", "wrap_200", "wrap_off")) {
            assertWithMessage("$id layout_marginStart")
                .that(found.getValue(id).attributes["android:layout_marginStart"]).isEqualTo("8dp")
            assertWithMessage("$id must not carry a marginEnd (the marginStart form is pinned)")
                .that(found.getValue(id).attributes["android:layout_marginEnd"]).isNull()
        }
        assertWithMessage("wrap_120 must not carry a marginEnd (the marginStart form is pinned)")
            .that(found.getValue("wrap_120").attributes["android:layout_marginEnd"]).isNull()
        assertWithMessage("wrap_200 must not carry a marginEnd (the marginStart form is pinned)")
            .that(found.getValue("wrap_200").attributes["android:layout_marginEnd"]).isNull()
    }
}
