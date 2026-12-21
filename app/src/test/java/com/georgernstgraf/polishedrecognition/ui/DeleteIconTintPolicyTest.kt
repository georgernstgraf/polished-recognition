package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.xml.sax.Attributes
import org.xml.sax.Locator
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import javax.xml.parsers.SAXParserFactory

/**
 * #295 B1, generalised by #314: every MONOCHROME vector (all path colours are
 * the canonical `#FF000000` placeholder / `@android:color/transparent`) carries
 * a theme tint at every usage site — `android:tint="?android:attr/…"` in the
 * layout, or a documented, pinned code tint (a foreign app's remembered logo
 * keeps its own colours, so the direct share slot drops the tint for it).
 *
 * Self-themed vectors (`ic_eye` / `ic_eye_off` paint `?android:attr/…`
 * directly in the path) are excluded: they carry their role inside the file.
 *
 * Wave-1 boundary B1: the IME layouts still wear the temporary
 * `@color/recording_icon_tint`; wave 2 moves them to
 * `?android:attr/textColorPrimary` and removes this allow-list.
 *
 * Pinned code tints (the rule fails if any of these lines disappears):
 *  - `LanguageDropdownAdapter`: delete_button (item_language_dropdown.xml),
 *    `delete.imageTintList = label.textColors`
 *  - `FieldToggle`: chevron (workbench_field_toggle.xml),
 *    `chevron.imageTintList = tintSource.imageTintList`
 *  - `SharePair`: glyph (workbench_bar_raw.xml `bar_share_pick`),
 *    `pick.imageTintList = tintSource.imageTintList`
 */
class DeleteIconTintPolicyTest {

    private data class Element(
        val file: String,
        val line: Int,
        val name: String,
        val attributes: Map<String, String>,
        val pathColours: MutableList<String> = mutableListOf(),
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
                    private var locator: Locator? = null
                    override fun setDocumentLocator(locator: Locator) {
                        this.locator = locator
                    }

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
                        elements += Element(
                            file.name,
                            locator?.lineNumber ?: -1,
                            qName,
                            attributes,
                        )
                    }
                },
            )
        }
        return elements
    }

    private fun monochromeVectors(): Map<String, Element> {
        val drawableDir = File(moduleDir(), "src/main/res/drawable")
        val out = linkedMapOf<String, Element>()
        drawableDir.listFiles { f -> f.isFile && f.extension == "xml" }.orEmpty().forEach { file ->
            val elements = parse(file)
            val root = elements.firstOrNull() ?: return@forEach
            if (root.name != "vector") return@forEach
            if (root.attributes["android:tint"] != null) return@forEach
            val colours = elements.filter { it.name == "path" }
                .flatMap { path ->
                    listOfNotNull(
                        path.attributes["android:fillColor"],
                        path.attributes["android:strokeColor"],
                    )
                }
            if (colours.isEmpty()) return@forEach
            if (colours.any { it !in MONO_COLOURS }) return@forEach
            out[file.name.removeSuffix(".xml")] = root
        }
        return out
    }

    @Test
    fun `every monochrome vector is tinted at each xml usage site or has a pinned code tint`() {
        val adapter = source("ui/LanguageDropdownAdapter.kt")
        val toggle = source("ui/FieldToggle.kt")
        val share = source("ui/SharePair.kt")
        assertWithMessage("LanguageDropdownAdapter must still tint the delete glyph in code")
            .that(adapter).contains("delete.imageTintList = label.textColors")
        assertWithMessage("FieldToggle must still adopt the bar tint in code")
            .that(toggle).contains("chevron.imageTintList = tintSource.imageTintList")
        assertWithMessage("SharePair must still adopt the bar tint for the glyph in code")
            .that(share).contains("pick.imageTintList = tintSource.imageTintList")

        val vectors = monochromeVectors()
        assertWithMessage("no monochrome vectors found — the scan is vacuous")
            .that(vectors).isNotEmpty()

        val layouts = listOf("layout", "layout-land").flatMap { kind ->
            File(moduleDir(), "src/main/res/$kind")
                .listFiles { f -> f.isFile && f.extension == "xml" }.orEmpty().toList()
        }
        val usages = layouts.flatMap { parse(it) }
            .filter { element ->
                element.attributes["android:src"]?.startsWith("@drawable/") == true
            }

        val violations = mutableListOf<String>()
        var checked = 0
        for (usage in usages) {
            val name = usage.attributes["android:src"]!!.removePrefix("@drawable/")
            if (name !in vectors) continue
            checked++
            val tint = usage.attributes["android:tint"]
            when {
                tint == null || tint.isBlank() -> {
                    val codeTinted = codeTintException(usage, name)
                    if (!codeTinted) {
                        violations += "${usage.file}:${usage.line} ${usage.attributes["android:id"]} " +
                            "$name has no android:tint and no pinned code tint"
                    }
                }
                tint.startsWith("?android:attr/") -> Unit
                tint == TEMP_IME_TINT && usage.file in TEMP_IME_LAYOUTS -> Unit
                else -> violations += "${usage.file}:${usage.line} ${usage.attributes["android:id"]} " +
                    "$name wears android:tint=\"$tint\" — only ?android:attr/… is a theme tint" +
                    " (wave-1 temporary @color/recording_icon_tint in the IME layouts only)"
            }
        }
        assertWithMessage("no monochrome vector usage found — the scan is vacuous")
            .that(checked).isGreaterThan(10)
        assertWithMessage(
            "monochrome vectors must carry a theme tint at every usage site (#314):\n" +
                violations.joinToString("\n")
        ).that(violations).isEmpty()
    }

    private fun codeTintException(usage: Element, drawable: String): Boolean = when {
        usage.file == "item_language_dropdown.xml" &&
            usage.attributes["android:id"] == "@+id/delete_button" &&
            drawable == "ic_delete_outline" -> true
        usage.file == "workbench_field_toggle.xml" &&
            usage.attributes["android:id"] == "@+id/field_toggle_chevron" &&
            drawable == "ic_chevron_down" -> true
        usage.file == "workbench_bar_raw.xml" &&
            usage.attributes["android:id"] == "@+id/bar_share_pick" &&
            drawable == "ic_share" -> true
        else -> false
    }

    private fun source(relative: String): String =
        File(moduleDir(), "src/main/java/com/georgernstgraf/polishedrecognition/$relative").readText()

    @Test
    fun `the manage-languages dialog tints its edit and delete buttons with the theme text role`() {
        val file = File(moduleDir(), "src/main/res/layout/item_manage_language.xml")
        val elements = parse(file)
        val edit = elements.firstOrNull {
            it.attributes["android:id"] == "@+id/edit_button"
        } ?: throw AssertionError("item_manage_language.xml declares no edit_button")
        assertWithMessage(
            "line ${edit.line}: edit_button must tint ic_edit with the theme text role " +
                "(the white pencil on the light row, #314)"
        ).that(edit.attributes["android:tint"]).isEqualTo("?android:attr/textColorPrimary")
        val delete = elements.firstOrNull {
            it.attributes["android:id"] == "@+id/delete_button"
        } ?: throw AssertionError("item_manage_language.xml declares no delete_button")
        assertWithMessage(
            "line ${delete.line}: delete_button must tint ic_delete_outline with the theme " +
                "text role (the row label wears it too)"
        ).that(delete.attributes["android:tint"]).isEqualTo("?android:attr/textColorPrimary")
    }

    private companion object {
        val MONO_COLOURS = setOf("#FF000000", "@android:color/transparent")

        /** Wave-1 boundary B1: removed in wave 2 with the IME layout rewrite. */
        const val TEMP_IME_TINT = "@color/recording_icon_tint"
        val TEMP_IME_LAYOUTS = setOf("ime_voice_input.xml")
    }
}
