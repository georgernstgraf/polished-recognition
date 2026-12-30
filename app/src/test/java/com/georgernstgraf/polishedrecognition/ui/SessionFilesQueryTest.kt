package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import javax.xml.parsers.SAXParserFactory

/**
 * #362: the Android 11+ package-visibility `<queries>` entry for the
 * session-folder directory link. Without the VIEW /
 * `vnd.android.document/directory` intent query `packageManager.resolveActivity`
 * finds no DocumentsUI handler on API 30+ in a fresh process (measured on the
 * 7T under a foreign app UID), so the explorer button would silently stay
 * hidden and the path text shown. The #270 SEND text/plain entry stays, and
 * the block carries no `<package>`/`<provider>` pin.
 *
 * Parsed with SAX (AppButtonPolicyTest pattern) so a commented-out `<intent>`
 * cannot satisfy the pins.
 */
class SessionFilesQueryTest {

    private data class Element(
        val name: String,
        val attributes: Map<String, String>,
        val children: MutableList<Element> = mutableListOf(),
    )

    private fun queriesRoot(): Element {
        val file = File(moduleDir(), "src/main/AndroidManifest.xml")
        var queries: Element? = null
        val stack = ArrayDeque<Element>()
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
                        val element = Element(qName, attributes)
                        if (stack.isEmpty()) {
                            if (qName == "queries") {
                                queries = element
                                stack.addLast(element)
                            }
                        } else {
                            stack.last().children += element
                            stack.addLast(element)
                        }
                    }

                    override fun endElement(uri: String?, localName: String?, qName: String) {
                        if (stack.isNotEmpty()) stack.removeLast()
                    }
                },
            )
        }
        return queries ?: throw AssertionError("AndroidManifest.xml has no <queries> block")
    }

    private fun Element.walk(): List<Element> = listOf(this) + children.flatMap { it.walk() }

    private fun intents(): List<Element> =
        queriesRoot().children.filter { it.name == "intent" }

    private fun Element.hasAction(name: String): Boolean =
        children.any { it.name == "action" && it.attributes["android:name"] == name }

    private fun Element.hasMimeType(mime: String): Boolean =
        children.any { it.name == "data" && it.attributes["android:mimeType"] == mime }

    @Test
    fun `the queries block declares the VIEW query for a directory document`() {
        val matching = intents().filter {
            it.hasAction("android.intent.action.VIEW") &&
                it.hasMimeType("vnd.android.document/directory")
        }
        assertThat(matching).hasSize(1)
    }

    @Test
    fun `the 270 SEND text plain query entry stays`() {
        val matching = intents().filter {
            it.hasAction("android.intent.action.SEND") && it.hasMimeType("text/plain")
        }
        assertThat(matching).hasSize(1)
    }

    @Test
    fun `the queries block pins no package or provider`() {
        val forbidden = queriesRoot().walk().filter {
            it.name == "package" || it.name == "provider"
        }
        assertThat(forbidden).isEmpty()
    }

    private fun moduleDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/xml").isDirectory) return dir
            dir = dir.parentFile
        }
        throw AssertionError("cannot locate the app module from " + File(".").absolutePath)
    }
}
