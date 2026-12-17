package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.xml.sax.Attributes
import org.xml.sax.Locator
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import javax.xml.parsers.SAXParserFactory

/**
 * #295 (Code-Review B1): `ic_delete_outline` carries no tint of its own
 * (`strokeColor #FF000000` only) — every usage site must tint it, otherwise
 * the outline paints raw black on the dark night dialog. Shared consumers:
 *  - IME flush button (`ime_voice_input.xml`, `@color/recording_icon_tint`),
 *  - the two Workbench bars (`?android:attr/textColorPrimary`),
 *  - the "Manage custom languages" dialog (`item_manage_language.xml`,
 *    `?android:attr/textColorPrimary`),
 *  - the language dropdown row (`item_language_dropdown.xml`; tinted in
 *    code by `LanguageDropdownAdapter`: `delete.imageTintList = label.textColors`).
 *
 * Static XML check: every element using the drawable as `android:src` needs
 * an `android:tint` — or it must be the explicit code-tinted dropdown row,
 * and that code tint is pinned to still exist.
 */
class DeleteIconTintPolicyTest {

    private data class Element(
        val file: String,
        val line: Int,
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

    @Test
    fun `every ic_delete_outline usage is tinted at its usage site`() {
        val layoutDir = File(moduleDir(), "src/main/res/layout")
        val adapter = File(
            moduleDir(),
            "src/main/java/com/georgernstgraf/polishedrecognition/ui/LanguageDropdownAdapter.kt",
        ).readText()
        assertWithMessage(
            "LanguageDropdownAdapter must still tint the dropdown's delete button in code"
        ).that(adapter).contains("delete.imageTintList = label.textColors")

        val usages = layoutDir.listFiles { f -> f.isFile && f.extension == "xml" }
            .orEmpty()
            .flatMap { parse(it) }
            .filter { it.attributes["android:src"] == "@drawable/ic_delete_outline" }
        assertWithMessage("no ic_delete_outline usage found — the scan is vacuous")
            .that(usages).isNotEmpty()

        val violations = mutableListOf<String>()
        for (usage in usages) {
            val tint = usage.attributes["android:tint"]
            if (!tint.isNullOrBlank()) continue
            val codeTinted = usage.file == "item_language_dropdown.xml" &&
                usage.attributes["android:id"] == "@+id/delete_button"
            if (!codeTinted) {
                violations += "${usage.file}:${usage.line} ${usage.attributes["android:id"]}: " +
                    "ic_delete_outline has no android:tint and no known code tint"
            }
        }
        assertWithMessage(
            "ic_delete_outline carries no tint of its own (#295 B1) — every usage must " +
                "tint it at the usage site:\n" + violations.joinToString("\n")
        ).that(violations).isEmpty()
    }

    @Test
    fun `the manage-languages dialog tints its delete button with the theme text role`() {
        val file = File(moduleDir(), "src/main/res/layout/item_manage_language.xml")
        val delete = parse(file).firstOrNull {
            it.attributes["android:id"] == "@+id/delete_button"
        } ?: throw AssertionError("item_manage_language.xml declares no delete_button")
        assertWithMessage(
            "line ${delete.line}: delete_button must tint ic_delete_outline with the theme " +
                "text role (the row label wears it too)"
        ).that(delete.attributes["android:tint"])
            .isEqualTo("?android:attr/textColorPrimary")
    }
}
