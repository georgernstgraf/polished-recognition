package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.xml.sax.Attributes
import org.xml.sax.Locator
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import javax.xml.parsers.SAXParserFactory

/**
 * #244 — the Workbench layout policy after the layout wave: THE tree the
 * plan, the order test and the visibility tests all describe.
 *
 * - The root is a vertical **LinearLayout** that carries ONLY the #240
 *   StableScrollView (`weight=1`) since #266.
 * - #288 (Q8 = M1): the page is ONE flat stack in `workbench_content` — the
 *   two section containers of #266 are gone and the sticky ranges are DERIVED
 *   from the bars (`WorkbenchActivity.applyStickyBars`). The weighted spacer
 *   before the bottom bar is a direct child of the content; it is what puts
 *   that bar at the bottom edge of a short page.
 * - The page shows TWO bars since #291: `raw_bar_top` and
 *   `polished_bar_bottom`, with the bold divider `workbench_field_divider`
 *   between the two fields. #256 deleted the two caption rows: the access
 *   button in the Raw bar is the field's head and its one switch.
 * - The collapsed Raw state is a real PREVIEW area (a greyed read-only
 *   TextView inside its own capped scroller) with the mandatory field
 *   placeholder for the empty state.
 *
 * Static XML guard in the [XmlColorPolicyTest] pattern: pure JUnit, no
 * Robolectric, read from disk so the assertion is about the resource that
 * ships. The older #239 rule is AMENDED, not deleted (the #189 precedent):
 * Raw keeps its capped inner scroller — now twice, one for the preview and
 * one for the editable field.
 */
class WorkbenchLayoutPolicyTest {

    private data class Element(
        val line: Int,
        val name: String,
        val attributes: Map<String, String>,
        val parent: Int,
        /** The characters directly inside this element (trimmed). */
        var text: String = "",
    )

    private val layout: File = File(moduleDir(), "src/main/res/layout/activity_workbench.xml")

    /**
     * #250/#291/#295: the Raw bar is ONE definition, included ONCE from
     * [layout] — the outer masking bar with the ONE pill `raw_bar_one_pill`
     * (`ui/FlexRow`) and its flat children. The #288 two-row modules
     * (`raw_bar_head`/`raw_bar_actions`) are deleted.
     */
    private val rawBarLayout: File = File(moduleDir(), "src/main/res/layout/workbench_bar_raw.xml")

    /**
     * #253: the access button of every field bar is its own module too —
     * a FOURTH file (the two bars include it), so the scans read it as well or
     * the chevron and the field icon drop out of the global rules silently.
     */
    private val toggleLayout: File =
        File(moduleDir(), "src/main/res/layout/workbench_field_toggle.xml")

    /**
     * #296: the share pair has no module any more — both bars declare the two
     * buttons as flat siblings in their own layouts.
     */

    /** Every layout file of the Workbench screen (page + all bar modules). */
    private fun allWorkbenchLayouts(): List<Element> =
        parse(layout) + parse(rawBarLayout) + parse(toggleLayout)

    /** #213 icon wave: the WorkbenchIconButton style lives next to AppButton. */
    private val themes: File = File(moduleDir(), "src/main/res/values/themes.xml")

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
        val collector = Collector()
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = false
        factory.isValidating = false
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        file.inputStream().use { factory.newSAXParser().parse(it, collector) }
        return collector.elements
    }

    private class Collector : DefaultHandler() {
        val elements = mutableListOf<Element>()
        private var locator: Locator? = null
        private val open = ArrayDeque<Int>()
        private val texts = HashMap<Int, StringBuilder>()

        override fun setDocumentLocator(locator: Locator) {
            this.locator = locator
        }

        override fun startElement(uri: String?, localName: String?, qName: String, atts: Attributes) {
            val attributes = LinkedHashMap<String, String>(atts.length)
            for (i in 0 until atts.length) attributes[atts.getQName(i)] = atts.getValue(i)
            elements += Element(locator?.lineNumber ?: -1, qName, attributes, open.lastOrNull() ?: -1)
            open.addLast(elements.lastIndex)
            texts[elements.lastIndex] = StringBuilder()
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val index = open.removeLast()
            elements[index].text = texts.remove(index)?.toString()?.trim().orEmpty()
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            open.lastOrNull()?.let { texts.getValue(it).append(ch, start, length) }
        }
    }

    private fun elementById(id: String): Element {
        val idAttribute = "@+id/$id"
        return parse(layout).firstOrNull { it.attributes["android:id"] == idAttribute }
            ?: throw AssertionError("activity_workbench.xml declares no element with id $id")
    }

    /** Document order of the declared ids, so "above/below the field" is checkable. */
    private fun orderOf(vararg ids: String): Map<String, Int> {
        val declared = parse(layout).mapNotNull { it.attributes["android:id"] }
        return ids.associateWith { id ->
            declared.indexOf("@+id/$id").also {
                if (it < 0) throw AssertionError("activity_workbench.xml declares no id $id")
            }
        }
    }

    /** The ids of the views directly inside the element with [id]. */
    private fun childrenOf(id: String, file: File = layout): List<String> {
        val elements = parse(file)
        val index = elements.indexOfFirst { it.attributes["android:id"] == "@+id/$id" }
            .also { if (it < 0) throw AssertionError("${file.name} declares no element with id $id") }
        return elements
            .filter { it.parent == index }
            .map { it.attributes["android:id"]?.removePrefix("@+id/") ?: "<${it.name}>" }
    }

    // ------------------------------------------------------------- THE tree

    /**
     * #244, amended by #266: the binding tree — the root carries the scroll
     * and NOTHING else; the bottom Polished bar is the last child of its
     * section. The page itself is Header → Raw section (both bars around the
     * Raw areas) → Polished section (both bars around the Polished content,
     * the 0dp spacer before the last bar).
     */
    @Test
    fun `the root carries only the scroll and every bar lives in its section`() {
        val root = parse(layout).first()
        assertWithMessage("the workbench root must be a vertical LinearLayout (#244)")
            .that(root.name).isEqualTo("LinearLayout")
        assertWithMessage("the workbench root must be vertical")
            .that(root.attributes["android:orientation"]).isEqualTo("vertical")

        val rootChildren = childrenOfRoot()
        assertWithMessage(
            "the root must carry the StableScrollView ALONE — the bottom bar moved " +
                "into its section (#266):\n$rootChildren"
        ).that(rootChildren).containsExactly(
            "workbench_scroll",
        )

        val scroll = elementById("workbench_scroll")
        assertWithMessage("line ${scroll.line}: the page must stay the #240 StableScrollView")
            .that(scroll.name).isEqualTo("com.georgernstgraf.polishedrecognition.ui.StableScrollView")
        assertWithMessage("line ${scroll.line}: the scroll must take the remaining space")
            .that(scroll.attributes["android:layout_height"]).isEqualTo("0dp")
        assertWithMessage("line ${scroll.line}: the scroll must own the vertical weight")
            .that(scroll.attributes["android:layout_weight"]).isEqualTo("1")
        assertWithMessage("line ${scroll.line}: the short page must stretch the content")
            .that(scroll.attributes["android:fillViewport"]).isEqualTo("true")

        // #302: the bottom Polished bar and the spacer are gone — the
        // scrolled content ends with the Polished field.
        val contentChildren = childrenOf("workbench_content")
        assertWithMessage(
            "the Polished field must be the LAST child of the scrolled content (#302):\n" +
                "$contentChildren"
        ).that(contentChildren.last()).isEqualTo("workbench_polished")
        assertWithMessage("the bottom Polished bar must be gone (#302)")
            .that(childrenOf("workbench_content")).doesNotContain("polished_bar_bottom")
        assertWithMessage("the bottom spacer must be gone (#302)")
            .that(childrenOf("workbench_content")).doesNotContain("workbench_bottom_spacer")
    }

    /**
     * #288 (Q8 = M1): the page is ONE flat stack — the two section containers
     * are gone, and the sticky ranges are DERIVED from the bars
     * (`WorkbenchActivity.applyStickyBars`). What the layout must still get
     * right is the ORDER (so a derived range can be computed at all) and the
     * spacer that puts the bottom bar at the bottom edge of a short page.
     */
    @Test
    fun `the page is one flat stack and the bottom spacer carries the short page`() {
        val ids = parse(layout).mapNotNull { it.attributes["android:id"] }
        for (gone in listOf("@+id/workbench_raw_section", "@+id/workbench_polished_section")) {
            assertWithMessage(
                "$gone must be gone — the containers fell with #288 (Q8 = M1)"
            ).that(ids).doesNotContain(gone)
        }

        // The 8dp gap above the Raw bar moved from the section onto the bar
        // (#266's "the gap belongs to the section" was an argument about the
        // section-relative `sectionTop`; the range now opens at the bar's own
        // page position, so the gap is simply part of it).
        assertWithMessage("the 8dp gap above the Raw bar sits on the BAR since #288")
            .that(
                parse(layout).first { it.attributes["android:id"] == "@+id/raw_bar_top" }
                    .attributes["android:layout_marginTop"]
            ).isEqualTo("8dp")

        assertWithMessage(
            "the flat stack must read bar · preview · field · divider · polished preview · " +
                "field · spacer · bar (#266/#267/#291):\n" + childrenOf("workbench_content")
        ).that(childrenOf("workbench_content")).containsExactly(
            "<LinearLayout>",
            "workbench_stamp",
            "workbench_leftover_status",
            "workbench_leftover_actions",
            "workbench_empty_hint",
            "raw_bar_top",
            "workbench_raw_preview_scroll",
            "workbench_raw",
            "workbench_field_divider",
            "workbench_polished_preview_scroll",
            "workbench_polished",
        ).inOrder()
        assertWithMessage("the bottom spacer is gone (#302)")
            .that(childrenOf("workbench_content")).doesNotContain("workbench_bottom_spacer")
        assertWithMessage("the bottom bar is gone (#302)")
            .that(childrenOf("workbench_content")).doesNotContain("polished_bar_bottom")
    }

    /** The ids of the views directly inside the ROOT element (index 0). */
    private fun childrenOfRoot(file: File = layout): List<String> {
        val elements = parse(file)
        return elements
            .filter { it.parent == 0 }
            .map { it.attributes["android:id"]?.removePrefix("@+id/") ?: "<${it.name}>" }
    }

    /**
     * #256: the field order inside the scrolled content — header → stamp →
     * leftover actions → empty hint → Raw section → Polished section. #266
     * nested each field's bars AND content into its own section, so the
     * content's direct children are exactly that list (the whole detail lives
     * in the section test and in `childrenOf`). #291: the page carries TWO
     * bars — the Raw range ends at the divider, the Polished range starts
     * below it.
     */
    @Test
    fun `the field bars frame their field in document order`() {
        val order = orderOf(
            "workbench_prev",
            "workbench_stamp",
            "workbench_leftover_status",
            "workbench_leftover_actions",
            "workbench_empty_hint",
            "raw_bar_top",
            "workbench_raw_preview_scroll",
            "workbench_raw",
            "workbench_field_divider",
            "workbench_polished_preview_scroll",
            "workbench_polished",
        )
        fun at(id: String) = order.getValue(id)

        val violations = mutableListOf<String>()
        // The header opens the page; the when-line and the leftover actions
        // stay above the field zones (#191).
        for (id in listOf(
            "workbench_stamp",
            "workbench_leftover_status",
            "workbench_leftover_actions",
            "workbench_empty_hint",
        )) {
            if (at(id) < at("workbench_prev")) {
                violations += "$id must follow the header (#191)"
            }
            if (at(id) > at("raw_bar_top")) {
                violations += "$id must precede the Raw bar (#191)"
            }
        }
        // #256/#291: Raw bar 1 above the Raw content; the preview and the
        // field between the bar and the DIVIDER — and nothing between the bar
        // and its content any more (the caption row is gone).
        for (id in listOf("workbench_raw_preview_scroll", "workbench_raw")) {
            if (at(id) < at("raw_bar_top")) {
                violations += "$id must follow the Raw bar (#244)"
            }
            if (at(id) > at("workbench_field_divider")) {
                violations += "$id must precede the divider (#291)"
            }
        }
        if (at("workbench_raw_preview_scroll") > at("workbench_raw")) {
            violations += "the preview area must precede the editable field (#267)"
        }
        // #291: the Polished field sits BELOW the divider.
        for (id in listOf(
            "workbench_polished_preview_scroll",
            "workbench_polished",
        )) {
            if (at(id) < at("workbench_field_divider")) {
                violations += "$id must follow the divider (#291)"
            }
        }

        assertWithMessage("the #244/#256 field order is out of order:\n" +
            violations.joinToString("\n")).that(violations).isEmpty()

        // #256/#266: the WHOLE stack, pinned as the content's direct children
        // — the two caption rows would show up here if they came back, and so
        // would a bar that left its section.
        val contentChildren = childrenOf("workbench_content")
        assertWithMessage(
            "the workbench stack must read header · stamp · leftover actions · empty hint · " +
                "the two bars, the divider and the two fields (#291: no sections):\n" + contentChildren
        ).that(contentChildren).containsExactly(
            "<LinearLayout>",
            "workbench_stamp",
            "workbench_leftover_status",
            "workbench_leftover_actions",
            "workbench_empty_hint",
            "raw_bar_top",
            "workbench_raw_preview_scroll",
            "workbench_raw",
            "workbench_field_divider",
            "workbench_polished_preview_scroll",
            "workbench_polished",
        ).inOrder()
    }

    /**
     * #302/#314: ONE bar remains (`raw_bar_top`), its root a vertical container
     * with a 2-dp foreground hairline (30 % alpha, Q1) above and below the ONE
     * pill. The field divider stays the bold 4-dp break between the fields.
     */
    @Test
    fun `one top bar carries its lines and the pill in order`() {
        val includes = parse(layout).filter {
            it.name == "include" && it.attributes["layout"] == "@layout/workbench_bar_raw"
        }
        assertWithMessage(
            "the Raw bar must be included ONCE (raw_bar_top):\n" +
                includes.map { it.attributes["android:id"] }
        ).that(includes.map { it.attributes["android:id"] }).containsExactly(
            "@+id/raw_bar_top",
        ).inOrder()
        assertWithMessage("workbench_bar_polished.xml must be deleted (#302)")
            .that(File(moduleDir(), "src/main/res/layout/workbench_bar_polished.xml").isFile)
            .isFalse()
        assertWithMessage("no polished bar include remains (#302)")
            .that(parse(layout).filter { it.name == "include" }.map { it.attributes["layout"] })
            .doesNotContain("@layout/workbench_bar_polished")
        assertWithMessage("ui/PolishedBar.kt must be deleted (#302)")
            .that(File(moduleDir(), "src/main/java/com/georgernstgraf/polishedrecognition/ui/PolishedBar.kt").isFile)
            .isFalse()

        val divider = elementById("workbench_field_divider")
        assertWithMessage("the divider must be a View (#291)")
            .that(divider.name).isEqualTo("View")
        assertWithMessage("the divider is 4dp high (#291 Q1)")
            .that(divider.attributes["android:layout_height"]).isEqualTo("4dp")
        assertWithMessage("the divider spans the content width (#291 Q1)")
            .that(divider.attributes["android:layout_width"]).isEqualTo("match_parent")
        assertWithMessage("the divider has 8dp margin above (#291 Q1)")
            .that(divider.attributes["android:layout_marginTop"]).isEqualTo("8dp")
        assertWithMessage("the divider has 8dp margin below (#291 Q1)")
            .that(divider.attributes["android:layout_marginBottom"]).isEqualTo("8dp")
        assertWithMessage("the divider wears the ONE line role (#291 Q1 / #333)")
            .that(divider.attributes["android:background"]).isEqualTo("@color/line")
        assertWithMessage("the divider carries no extra view alpha — the role owns the 30 % (#333)")
            .that(divider.attributes).doesNotContainKey("android:alpha")

        val rawRoot = parse(rawBarLayout).first()
        assertWithMessage("the bar's outer root is a vertical LinearLayout (#302)")
            .that(rawRoot.name).isEqualTo("LinearLayout")
        assertWithMessage("the outer bar is vertical (#302)")
            .that(rawRoot.attributes["android:orientation"]).isEqualTo("vertical")
        assertWithMessage("the outer bar masks in the theme background (#302 Q4)")
            .that(rawRoot.attributes["android:background"]).isEqualTo("?android:attr/colorBackground")
        assertWithMessage("the outer bar carries no horizontal padding — the lines span it")
            .that(rawRoot.attributes.keys.any { it.startsWith("android:padding") }).isFalse()
        val rawBar = childrenOfRoot(rawBarLayout)
        assertWithMessage("the bar must carry top line, pill, bottom line:\n$rawBar")
            .that(rawBar).containsExactly(
                "raw_bar_top_line",
                "raw_bar_one_pill",
                "raw_bar_bottom_line",
            ).inOrder()

        val lines = parse(rawBarLayout).filter {
            it.attributes["android:id"] in setOf(
                "@+id/raw_bar_top_line",
                "@+id/raw_bar_bottom_line",
            )
        }
        assertWithMessage("both bar hairlines exist").that(lines).hasSize(2)
        for (line in lines) {
            val id = line.attributes["android:id"]
            assertWithMessage("$id must be 2dp high (#302 Q3)")
                .that(line.attributes["android:layout_height"]).isEqualTo("2dp")
            assertWithMessage("$id spans the mask width (#302 Q3)")
                .that(line.attributes["android:layout_width"]).isEqualTo("match_parent")
            assertWithMessage("$id wears the ONE line role (#302 Q3 / #333)")
                .that(line.attributes["android:background"]).isEqualTo("@color/line")
            assertWithMessage("$id carries no extra view alpha — the role owns the 30 % (#333)")
                .that(line.attributes).doesNotContainKey("android:alpha")
            assertWithMessage("$id carries no margins (#302 Q3)")
                .that(line.attributes.keys.any { it.startsWith("android:layout_margin") })
                .isFalse()
        }
        assertWithMessage("the hairlines are thinner than the 4-dp field divider (#302 Q3)")
            .that(2).isLessThan(4)

        val rawPill = parse(rawBarLayout).first {
            it.attributes["android:id"] == "@+id/raw_bar_one_pill"
        }
        assertWithMessage("raw_bar_one_pill must be a ui/FlexRow (#295)")
            .that(rawPill.name).isEqualTo(FLEX_ROW)
        assertWithMessage("the Raw pill wraps its children (#295)")
            .that(rawPill.attributes["app:flexWrap"]).isEqualTo("true")
        assertWithMessage("the pill carries the 8dp/4dp padding (#302)")
            .that(rawPill.attributes["android:paddingStart"]).isEqualTo("8dp")
        assertWithMessage("the pill carries the 8dp/4dp padding (#302)")
            .that(rawPill.attributes["android:paddingEnd"]).isEqualTo("4dp")
        val rawPillChildren = childrenOf("raw_bar_one_pill", rawBarLayout)
        assertWithMessage(
            "the pill's flat children in sketch order (#302 Q1, #303 row line):\n$rawPillChildren"
        ).that(rawPillChildren).containsExactly(
            "raw_bar_toggle",
            "raw_bar_language",
            "raw_bar_promote",
            "raw_bar_polish",
            "raw_bar_row_line",
            "raw_bar_wrap",
            "raw_bar_copy",
            "bar_share_pick",
            "bar_share_direct",
        ).inOrder()

        // #303/#314: the portrait row-break hairline — 1 dp candidate,
        // colorForeground @ 30 % alpha, full pill width, no margins, GONE by default.
        val rowLine = parse(rawBarLayout)
            .firstOrNull { it.attributes["android:id"] == "@+id/raw_bar_row_line" }
            ?: throw AssertionError("workbench_bar_raw.xml declares no raw_bar_row_line")
        assertWithMessage("raw_bar_row_line must be a View")
            .that(rowLine.name).isEqualTo("View")
        assertWithMessage("raw_bar_row_line is 1dp high (#303)")
            .that(rowLine.attributes["android:layout_height"]).isEqualTo("1dp")
        assertWithMessage("raw_bar_row_line spans the pill's inner width (#303)")
            .that(rowLine.attributes["android:layout_width"]).isEqualTo("match_parent")
        assertWithMessage("raw_bar_row_line wears the ONE line role (#303 / #333)")
            .that(rowLine.attributes["android:background"]).isEqualTo("@color/line")
        assertWithMessage("raw_bar_row_line carries no extra view alpha (#333)")
            .that(rowLine.attributes).doesNotContainKey("android:alpha")
        assertWithMessage("raw_bar_row_line carries no margins (#303)")
            .that(rowLine.attributes.keys.any { it.startsWith("android:layout_margin") }).isFalse()
        assertWithMessage("raw_bar_row_line starts GONE (landscape default, #303)")
            .that(rowLine.attributes["android:visibility"]).isEqualTo("gone")

        val shareIncludes = parse(rawBarLayout).filter {
            it.name == "include" &&
                it.attributes["layout"] == "@layout/workbench_bar_share"
        }
        assertWithMessage("the bar may not include the deleted workbench_bar_share module (#296)")
            .that(shareIncludes).isEmpty()
        val shareLayout = File(moduleDir(), "src/main/res/layout/workbench_bar_share.xml")
        assertWithMessage("workbench_bar_share.xml must be deleted (#296)")
            .that(shareLayout.isFile).isFalse()
    }

    /**
     * #244/#254: the collapsed Raw area — a greyed READ-ONLY preview TextView
     * (never the EditText, never focusable) and the mandatory field
     * placeholder, mutually exclusive inside the host.
     */
    @Test
    fun `the collapsed raw state is a greyed read-only preview with its own placeholder`() {
        val previewScroll = elementById("workbench_raw_preview_scroll")
        assertWithMessage("line ${previewScroll.line}: the preview area must be the capped scroller pattern")
            .that(previewScroll.name).isEqualTo("com.georgernstgraf.polishedrecognition.service.MaxHeightScrollView")
        assertWithMessage("line ${previewScroll.line}: the preview thumb must stay visible")
            .that(previewScroll.attributes["android:fadeScrollbars"]).isEqualTo("false")
        assertWithMessage("line ${previewScroll.line}: the preview area starts collapsed")
            .that(previewScroll.attributes["android:visibility"]).isEqualTo("gone")

        val host = parse(layout).first {
            it.name == "LinearLayout" &&
                it.attributes["android:id"] == null &&
                it.parent == parse(layout).indexOfFirst { e ->
                    e.attributes["android:id"] == "@+id/workbench_raw_preview_scroll"
                }
        }
        val hostIndex = parse(layout).indexOf(host)
        val hostChildren = parse(layout)
            .filter { it.parent == hostIndex }
            .map { it.attributes["android:id"]?.removePrefix("@+id/") ?: "<${it.name}>" }
        assertWithMessage(
            "the preview host carries the preview and the placeholder in that order:\n$hostChildren"
        ).that(hostChildren).containsExactly(
            "workbench_raw_preview",
            "workbench_none_yet_raw",
        ).inOrder()

        val preview = elementById("workbench_raw_preview")
        assertWithMessage("the preview is a TextView, never the EditText")
            .that(preview.name).isEqualTo("TextView")
        assertWithMessage("the preview must not declare an inputType")
            .that(preview.attributes).doesNotContainKey("android:inputType")
        assertWithMessage("the preview must not take focus")
            .that(preview.attributes["android:focusable"]).isEqualTo("false")
        assertWithMessage("the preview is the greyed reading surface")
            .that(preview.attributes["android:textColor"]).isEqualTo("?android:attr/textColorSecondary")
        assertWithMessage("line ${preview.line}: the preview starts collapsed")
            .that(preview.attributes["android:visibility"]).isEqualTo("gone")

        val placeholder = elementById("workbench_none_yet_raw")
        assertWithMessage("the placeholder carries the Raw placeholder string (#333)")
            .that(placeholder.attributes["android:text"]).isEqualTo("@string/workbench_placeholder_raw")
        assertWithMessage("the placeholder reads in the tertiary tone (#244, verbindlich)")
            .that(placeholder.attributes["android:textColor"])
            .isEqualTo("?android:attr/textColorTertiary")
        assertWithMessage("line ${placeholder.line}: the placeholder starts collapsed")
            .that(placeholder.attributes["android:visibility"]).isEqualTo("gone")

        val polishedPlaceholder = elementById("workbench_none_yet_polished")
        assertWithMessage("the Polished placeholder carries the Polished placeholder string (#333)")
            .that(polishedPlaceholder.attributes["android:text"]).isEqualTo("@string/workbench_placeholder_polished")
        assertWithMessage("the Polished placeholder reads in the tertiary tone")
            .that(polishedPlaceholder.attributes["android:textColor"])
            .isEqualTo("?android:attr/textColorTertiary")
        assertWithMessage("line ${polishedPlaceholder.line}: the placeholder starts collapsed")
            .that(polishedPlaceholder.attributes["android:visibility"]).isEqualTo("gone")
    }

    /**
     * #257 (epic #249, wireframe B — "nicht noch ein extra Rahmen, hier einfach
     * editierbar sein"): the content lies directly on the page. NONE of the
     * content surfaces carries a background any more, and they all carry the
     * SAME 8dp start/end inset — so the text edge sits 8dp inside the bar edge
     * in every state, collapsed or expanded. #270: the collapsed Polished
     * preview sits in its own scroller now — the inset carrier is the SCROLLER
     * (the same shape the Raw preview has had since #232).
     */
    @Test
    fun `the content surfaces carry no card background and one 8dp inset`() {
        val surfaces = listOf(
            "workbench_raw_preview_scroll",
            "workbench_raw",
            "workbench_polished_preview_scroll",
            "workbench_polished",
        )
        val violations = mutableListOf<String>()

        for (id in surfaces) {
            val surface = elementById(id)
            surface.attributes["android:background"]?.let {
                // #268 review: `@null` is the REQUIRED value on the EditText —
                // an EditText inherits the platform `editTextBackground` (an
                // InsetDrawable: underline + ripple), which is the box rule 8
                // forbids. Any OTHER value is still the #257 violation.
                if (id != "workbench_raw" || it != "@null") {
                    violations += "line ${surface.line} $id: carries a background ($it) — the " +
                        "content sits on the page, the BARS are the frame (#257)"
                }
            }
            for (side in listOf("android:paddingStart", "android:paddingEnd")) {
                val inset = surface.attributes[side]
                if (inset != "8dp") {
                    violations += "line ${surface.line} $id: $side=\"$inset\" — every content " +
                        "surface carries the same 8dp start/end inset (#257)"
                }
            }
        }

        // The one content view that DOES draw a surface on its own — the editable
        // field, because the platform gives every EditText one by default.
        assertWithMessage(
            "workbench_raw must switch OFF the platform editTextBackground " +
                "(an EditText draws an underline/box otherwise — #268 review)"
        ).that(elementById("workbench_raw").attributes["android:background"]).isEqualTo("@null")

        // The inset belongs to the surface: an inner horizontal padding would
        // silently double it (16dp instead of 8dp inside the bar edge). #267:
        // the open Raw field IS its own surface now (the #239 scroller that
        // used to carry the inset is gone), so it is no longer "inner". #270:
        // the collapsed Polished preview lives inside its scroller like Raw's.
        for (id in listOf(
            "workbench_raw_preview",
            "workbench_none_yet_raw",
            "workbench_polished_preview",
            "workbench_none_yet_polished",
        )) {
            val inner = elementById(id)
            for (side in listOf("android:padding", "android:paddingStart", "android:paddingEnd")) {
                inner.attributes[side]?.let {
                    violations += "line ${inner.line} $id: $side=\"$it\" — the horizontal inset " +
                        "belongs to the content surface, not to the text view (#257)"
                }
            }
        }

        assertWithMessage(
            "the #257 content rule is broken (no card background, one 8dp inset):\n" +
                violations.joinToString("\n")
        ).that(violations).isEmpty()
    }

    // ------------------------------------------------- the standing #239 rule
    @Test
    fun `the two workbench fields are wrap_content without an inner scrollbar`() {
        val fields = listOf("workbench_raw", "workbench_polished")
        val violations = mutableListOf<String>()

        for (id in fields) {
            val element = elementById(id)
            val height = element.attributes["android:layout_height"]
            if (height != "wrap_content") {
                violations += "line ${element.line} $id: layout_height=\"$height\" — " +
                    "the field must grow with its content (wrap_content)"
            }
            if (element.attributes.containsKey("android:scrollbars")) {
                violations += "line ${element.line} $id: declares android:scrollbars — " +
                    "only the outer ScrollView may scroll"
            }
        }

        assertWithMessage(
            "a fixed-height field with an inner scrollbar is the #173 defect:\n" +
                violations.joinToString("\n")
        ).that(violations).isEmpty()
    }

    @Test
    fun `the two workbench fields keep at least two visible lines`() {
        for (id in listOf("workbench_raw", "workbench_polished")) {
            val element = elementById(id)
            val minLines = element.attributes["android:minLines"]?.toIntOrNull()
            assertWithMessage("line ${element.line} $id: minLines must be at least 2")
                .that(minLines ?: 0).isAtLeast(2)
        }
    }

    @Test
    fun `no view in the workbench layout scrolls on its own except the collapsed previews`() {
        // #267: the OPEN Raw field has no scroller of its own any more — the
        // page scrolls for it (caret policy). Exactly TWO inner scrollers are
        // left: the collapsed PREVIEWS of both fields, reading surfaces
        // (#244; the Polished one since #270's shared contract). The page
        // itself refuses every bring-into-view request (#240).
        val innerScrollers = allWorkbenchLayouts()
            .filter { it.attributes.containsKey("android:scrollbars") }
            .map { it.attributes["android:id"]?.removePrefix("@+id/") ?: "<${it.name}>" }

        assertWithMessage(
            "only the two collapsed previews scroll inside the page (#244/#267/#270); " +
                "unexpected inner scrollers:\n" + innerScrollers.joinToString("\n")
        ).that(innerScrollers)
            .containsExactly("workbench_raw_preview_scroll", "workbench_polished_preview_scroll")

        // The editable field itself declares NO scrollbars (#267): it grows.
        assertWithMessage("the open Raw field must not declare android:scrollbars (#267)")
            .that(elementById("workbench_raw").attributes).doesNotContainKey("android:scrollbars")
    }

    /** #178: Polished is produced by the pipeline, never typed into. */
    @Test
    fun `polished is a read-only text view while raw stays editable`() {
        val polished = elementById("workbench_polished")
        assertWithMessage("line ${polished.line}: Polished must be a TextView, not an EditText")
            .that(polished.name).isEqualTo("TextView")
        assertWithMessage("line ${polished.line}: Polished must not declare an inputType")
            .that(polished.attributes).doesNotContainKey("android:inputType")
        assertWithMessage("line ${polished.line}: Polished must not be focusable")
            .that(polished.attributes["android:focusable"]).isEqualTo("false")

        val raw = elementById("workbench_raw")
        assertWithMessage("line ${raw.line}: Raw must stay an EditText")
            .that(raw.name).isEqualTo("EditText")
    }

    /**
     * #189 with the #244 amendment, the #256 deletion — and #270's shared
     * preview contract (buried: the #260 three-line ellipsis). BOTH collapsed
     * previews are the SAME surface: a greyed TextView inside its own capped
     * `MaxHeightScrollView` (`fadeScrollbars=false` — the persistent thumb is
     * the "there is more" affordance), and NEITHER TextView declares a line
     * cap: the cap lives in `WorkbenchPreviewPolicy` (one constant, one test
     * pin), a per-view `maxLines` would be a second knob.
     */
    @Test
    fun `both collapsed previews are the same capped reading surface`() {
        for (id in listOf("workbench_raw_preview", "workbench_polished_preview")) {
            val preview = elementById(id)
            assertWithMessage("line ${preview.line} $id: the collapsed preview is a TextView")
                .that(preview.name).isEqualTo("TextView")
            assertWithMessage("line ${preview.line} $id: no per-view line cap — the ONE cap " +
                "is WorkbenchPreviewPolicy.PREVIEW_MAX_LINES (#270)")
                .that(preview.attributes.containsKey("android:maxLines")).isFalse()
            assertWithMessage("line ${preview.line} $id: no ellipsis — the text scrolls instead (#270)")
                .that(preview.attributes.containsKey("android:ellipsize")).isFalse()
            assertWithMessage("line ${preview.line} $id: the preview is the greyed reading surface")
                .that(preview.attributes["android:textColor"]).isEqualTo("?android:attr/textColorSecondary")
            assertWithMessage("line ${preview.line} $id: the preview only exists while collapsed")
                .that(preview.attributes["android:visibility"]).isEqualTo("gone")
        }
        // The scroller is the SAME mechanism for both fields — the #232
        // MaxHeightScrollView pattern with the persistent thumb.
        for (id in listOf("workbench_raw_preview_scroll", "workbench_polished_preview_scroll")) {
            val scroller = elementById(id)
            assertWithMessage("line ${scroller.line} $id: the preview must be the #232 " +
                "MaxHeightScrollView pattern")
                .that(scroller.name)
                .isEqualTo("com.georgernstgraf.polishedrecognition.service.MaxHeightScrollView")
            assertWithMessage("line ${scroller.line} $id: the thumb must stay visible")
                .that(scroller.attributes["android:fadeScrollbars"]).isEqualTo("false")
            assertWithMessage("line ${scroller.line} $id: the preview scrolls vertically inside")
                .that(scroller.attributes["android:scrollbars"]).isEqualTo("vertical")
            assertWithMessage("line ${scroller.line} $id: the scroller starts collapsed")
                .that(scroller.attributes["android:visibility"]).isEqualTo("gone")
        }
        assertWithMessage("polished: the preview must precede its field")
            .that(orderOf("workbench_polished_preview", "workbench_polished").values.first())
            .isLessThan(orderOf("workbench_polished_preview", "workbench_polished").values.last())
        assertWithMessage("polished: the field must span the page")
            .that(elementById("workbench_polished").attributes["android:layout_width"])
            .isEqualTo("match_parent")

        // #250/#251: all three files — the page alone no longer covers the
        // whole UI.
        val text = layout.readText() + rawBarLayout.readText()
        assertWithMessage("the Workbench title must not be a header text any more (#178)")
            .that(text.contains("@string/workbench_title")).isFalse()
    }

    /**
     * #213 icon wave: every icon button wears `WorkbenchIconButton` — the
     * borderless ripple stands in for the platform ImageButton default (which
     * painted the bordered sheet the owner read as a box), the touch target is
     * 48dp, the icon draws scaled (#270: 1.2x — the owner read the 1.5x
     * glyphs as bulky next to the 26-dp field icons), and each button answers
     * a long press with a native tooltip. The layout only references the
     * style, so the style's own definition in themes.xml is pinned too.
     */
    @Test
    fun `every icon button wears the borderless icon-button style with a tooltip`() {
        // #250/#251: the bar buttons live in their own files — scan ALL THREE,
        // or the pills' eight ImageButtons silently drop out of the rule.
        val iconButtons = allWorkbenchLayouts().filter { it.name == "ImageButton" }
        assertWithMessage("the layout declares no ImageButton at all — the scan is vacuous")
            .that(iconButtons).isNotEmpty()

        val violations = mutableListOf<String>()
        for (button in iconButtons) {
            val id = button.attributes["android:id"] ?: "<no id>"
            if (button.attributes["android:contentDescription"].isNullOrBlank()) {
                violations += "line ${button.line} $id: no contentDescription"
            }
            if (button.attributes["android:tooltipText"].isNullOrBlank()) {
                violations += "line ${button.line} $id: no tooltipText (the long-press help)"
            }
            if (button.attributes["style"] != "@style/WorkbenchIconButton") {
                violations += "line ${button.line} $id: not the WorkbenchIconButton style"
            }
        }

        val parsed = parse(themes)
        val styleIndex = parsed.indexOfFirst {
            it.name == "style" && it.attributes["name"] == "WorkbenchIconButton"
        }
        if (styleIndex < 0) {
            violations += "themes.xml declares no WorkbenchIconButton style"
        } else {
            val items = parsed
                .filter { it.name == "item" && it.parent == styleIndex }
                .associate { it.attributes["name"] to it.text }
            val expected = mapOf(
                "android:background" to "?android:attr/selectableItemBackgroundBorderless",
                "android:layout_width" to "48dp",
                "android:layout_height" to "48dp",
                "android:scaleX" to "1.2",
                "android:scaleY" to "1.2",
                "android:scaleType" to "centerInside",
            )
            for ((name, value) in expected) {
                if (items[name] != value) {
                    violations += "themes.xml WorkbenchIconButton: $name = ${items[name]} " +
                        "(expected $value)"
                }
            }
        }

        assertWithMessage(
            "icon buttons need a label, the borderless style and the long-press " +
                "tooltip (#213):\n" + violations.joinToString("\n")
        ).that(violations).isEmpty()
    }

    /**
     * #295: the new polish icon is ONE upright four-pointed star at 24 dp —
     * the #270 180° rotation of `raw_bar_polish` is removed, and every bar
     * icon button stays upright (no `android:rotation` anywhere).
     */
    @Test
    fun `the polish star stands upright`() {
        val polish = parse(rawBarLayout).firstOrNull {
            it.attributes["android:id"] == "@+id/raw_bar_polish"
        } ?: throw AssertionError("workbench_bar_raw.xml declares no raw_bar_polish")

        assertWithMessage("line ${polish.line}: raw_bar_polish must be @drawable/ic_polish (#295)")
            .that(polish.attributes["android:src"]).isEqualTo("@drawable/ic_polish")
        assertWithMessage(
            "line ${polish.line}: raw_bar_polish must carry NO rotation any more (#295)"
        ).that(polish.attributes["android:rotation"]).isNull()

        val turned = allWorkbenchLayouts()
            .filter { !it.attributes["android:rotation"].isNullOrBlank() }
            .map { "line ${it.line} ${it.attributes["android:id"]}: " +
                "android:rotation=${it.attributes["android:rotation"]}" }
        assertWithMessage("no bar icon is rotated any more (#295):\n" +
            turned.joinToString("\n")).that(turned).isEmpty()
    }

    /**
     * #213 icon wave: the header spreads its five children with equal space
     * around each one (owner: "space-around") — every slot divides the row by
     * weight, so no child bunches up at the centre.
     */
    @Test
    fun `the header spreads its five slots evenly`() {
        val headerIds = listOf(
            "workbench_prev",
            "workbench_position",
            "workbench_settings",
            "workbench_new",
            "workbench_next",
        )
        val slots = parse(layout).filter {
            it.attributes["android:id"] in headerIds.map { id -> "@+id/$id" }
        }
        assertWithMessage("the header declares fewer than its five slots — the scan is vacuous")
            .that(slots.map { it.attributes["android:id"] }).hasSize(5)

        val violations = mutableListOf<String>()
        for (slot in slots) {
            val id = slot.attributes["android:id"] ?: "<no id>"
            if (slot.attributes["android:layout_width"] != "0dp" ||
                slot.attributes["android:layout_weight"] != "1"
            ) {
                violations += "line ${slot.line} $id: layout_width=" +
                    "${slot.attributes["android:layout_width"]} weight=" +
                    "${slot.attributes["android:layout_weight"]} — every header slot " +
                    "must divide the row equally (space-around)"
            }
        }

        assertWithMessage("the #213 header is not spread evenly:\n" +
            violations.joinToString("\n")).that(violations).isEmpty()
    }

    /**
     * #191/#244/#375: the status block and the actions row still sit directly
     * under the when-line and above the field zones.
     */
    @Test
    fun `the leftover status and actions sit directly under the when-line`() {
        val order = orderOf(
            "workbench_stamp",
            "workbench_leftover_status",
            "workbench_leftover_actions",
            "raw_bar_top",
        )
        fun at(id: String) = order.getValue(id)

        val violations = mutableListOf<String>()
        for (id in listOf("workbench_leftover_status", "workbench_leftover_actions")) {
            if (at(id) < at("workbench_stamp")) {
                violations += "$id must follow workbench_stamp (#191)"
            }
            if (at(id) > at("raw_bar_top")) {
                violations += "$id must precede the field zones (#191)"
            }
        }
        if (at("workbench_leftover_status") > at("workbench_leftover_actions")) {
            violations += "the status block must precede the actions row (#375)"
        }

        assertWithMessage("the #191 order on an incomplete page is out of order:\n" +
            violations.joinToString("\n")).that(violations).isEmpty()
    }

    /**
     * #191/#375: the actions row must never scroll on its own and must never
     * have a fixed width — the long labels wrap inside equal-weight buttons.
     * Since #375 it carries Restore text (completed leftover), Restore temp and
     * Dismiss (damaged pages, #339) — the three leftover buttons are gone.
     */
    @Test
    fun `the leftover actions are a wrapping-safe horizontal row`() {
        val row = elementById("workbench_leftover_actions")
        assertWithMessage("line ${row.line}: the leftover actions must stay horizontal")
            .that(row.attributes["android:orientation"]).isEqualTo("horizontal")
        assertWithMessage("line ${row.line}: the row must grow with its buttons")
            .that(row.attributes["android:layout_height"]).isEqualTo("wrap_content")

        val buttons = parse(layout).filter {
            it.attributes["android:id"] in setOf(
                "@+id/workbench_restore_text",
                "@+id/workbench_restore_temp",
                "@+id/workbench_dismiss_damaged",
            )
        }
        assertWithMessage("the action row declares no Button at all — the scan is vacuous")
            .that(buttons).hasSize(3)
        val fixed = buttons.filter {
            it.attributes["android:layout_width"] != "0dp" ||
                it.attributes["android:layout_weight"] != "1"
        }.map { "line ${it.line} ${it.attributes["android:id"]}: " +
            "layout_width=\"${it.attributes["android:layout_width"]}\" " +
            "layout_weight=\"${it.attributes["android:layout_weight"]}\"" }
        assertWithMessage("each leftover button must divide the row by weight, not by a " +
            "fixed width (#191):\n" + fixed.joinToString("\n")).that(fixed).isEmpty()
    }

    /**
     * #375: the leftover page's three buttons are gone — no retry / share /
     * manual dismiss view or string survives.
     */
    @Test
    fun `the removed leftover buttons and strings are gone (#375)`() {
        val ids = parse(layout).mapNotNull { it.attributes["android:id"] }
        for (gone in listOf(
            "@+id/workbench_retry_stt",
            "@+id/workbench_share_audio",
            "@+id/workbench_dismiss_leftover",
        )) {
            assertWithMessage("$gone must not exist any more (#375)")
                .that(ids).doesNotContain(gone)
        }
        val strings = File(layout.parentFile!!.parentFile!!, "values/strings.xml").readText()
        for (gone in listOf(
            "workbench_retry_stt",
            "workbench_share_audio",
            "workbench_dismiss_leftover",
        )) {
            assertWithMessage("the string $gone must not exist any more (#375)")
                .that(strings).doesNotContain("\"$gone\"")
        }
    }

    /**
     * #375: the status block is a plain pair of TextViews — no colour of its
     * own and no surface (CONVENTIONS: a Workbench row never paints a surface
     * of its own). Fix round 1 (owner request): the block is TAPPABLE (heal
     * try-round) and carries the borderless platform ripple — the one
     * permitted background value (the #213 icon-button ripple; plain
     * selectableItemBackground is the #173 night-theme warning).
     */
    @Test
    fun `the leftover status block is plain text without its own colour (#375)`() {
        val block = elementById("workbench_leftover_status")
        assertWithMessage("the status block must be clickable (tap = heal try-round, #375 fix round 1)")
            .that(block.attributes["android:clickable"]).isEqualTo("true")
        assertWithMessage("the status block must be focusable for the ripple")
            .that(block.attributes["android:focusable"]).isEqualTo("true")
        assertWithMessage("the status block may carry only the borderless ripple, never a surface")
            .that(block.attributes["android:background"])
            .isEqualTo("?android:attr/selectableItemBackgroundBorderless")
        for (id in listOf("workbench_leftover_status_title", "workbench_leftover_status_body")) {
            val view = elementById(id)
            assertWithMessage("$id must not declare a background")
                .that(view.attributes.containsKey("android:background")).isFalse()
            assertWithMessage("$id must use a theme colour attribute")
                .that(view.attributes["android:textColor"]).startsWith("?android:attr/textColor")
        }
    }

    /**
     * #302: the ONE bar carries the share pair once — flat siblings in
     * `workbench_bar_raw.xml`, glyph opens the chooser, direct slot the
     * remembered app (#270 dummy until the first pick).
     */
    @Test
    fun `the bar carries the share pair once`() {
        val violations = mutableListOf<String>()
        val name = "workbench_bar_raw.xml"
        val file = rawBarLayout
        for (id in listOf("@+id/bar_share_pick", "@+id/bar_share_direct")) {
            val matches = parse(file).filter { it.attributes["android:id"] == id }
            if (matches.size != 1) {
                violations += "$name must declare $id once (found ${matches.size})"
            }
        }
        // And nowhere else in the Workbench layouts (#302: one bar only).
        val totalPick = allWorkbenchLayouts().count { it.attributes["android:id"] == "@+id/bar_share_pick" }
        val totalDirect = allWorkbenchLayouts().count { it.attributes["android:id"] == "@+id/bar_share_direct" }
        if (totalPick != 1) violations += "bar_share_pick must exist once in the Workbench layouts ($totalPick)"
        if (totalDirect != 1) violations += "bar_share_direct must exist once in the Workbench layouts ($totalDirect)"

        val elements = parse(file)
        val pick = elements.firstOrNull { it.attributes["android:id"] == "@+id/bar_share_pick" }!!
        if (pick.attributes["android:src"] != "@drawable/ic_share") {
            violations += "$name line ${pick.line} bar_share_pick: not the share glyph"
        }
        if (pick.attributes.containsKey("android:tint")) {
            violations += "$name line ${pick.line} bar_share_pick: declares a tint — SharePair adopts it"
        }
        if (pick.attributes.containsKey("android:padding")) {
            violations += "$name line ${pick.line} bar_share_pick: declares padding"
        }
        if (pick.attributes["android:layout_width"] != "48dp" ||
            pick.attributes["android:layout_height"] != "48dp"
        ) {
            violations += "$name line ${pick.line} bar_share_pick: not a fixed 48-dp square"
        }
        val direct = elements.firstOrNull { it.attributes["android:id"] == "@+id/bar_share_direct" }!!
        if (direct.attributes["android:src"] != "@drawable/ic_share_target_placeholder") {
            violations += "$name line ${direct.line} bar_share_direct: not the dummy"
        }
        if (direct.attributes.containsKey("android:visibility")) {
            violations += "$name line ${direct.line} bar_share_direct: declares visibility"
        }
        if (direct.attributes.containsKey("android:background")) {
            violations += "$name line ${direct.line} bar_share_direct: declares background"
        }
        if (direct.attributes.keys.any { it.startsWith("android:padding") }) {
            violations += "$name line ${direct.line} bar_share_direct: declares a padding attribute"
        }
        if (direct.attributes["android:layout_width"] != "48dp" ||
            direct.attributes["android:layout_height"] != "48dp"
        ) {
            violations += "$name line ${direct.line} bar_share_direct: not a fixed 48-dp square"
        }
        val chip = File(moduleDir(), "src/main/res/drawable/app_icon_chip.xml")
        if (chip.isFile) violations += "${chip.path} still exists — the chip oval is retired (#270-revised)"
        assertWithMessage("the share pair is not wired correctly:\n" + violations.joinToString("\n"))
            .that(violations).isEmpty()
    }

    /**
     * #302 Q4: the Workbench root has no own background (Settings' theme
     * default), the bar masks in `?android:attr/colorBackground`; @color/surface
     * is gone from the Workbench layouts (the palette roles stay declared).
     */
    @Test
    fun `the workbench wears the theme background and the accent pill is deleted`() {
        val root = parse(layout).first()
        assertWithMessage("the Workbench root carries no own background (#302 Q4)")
            .that(root.attributes).doesNotContainKey("android:background")
        val rawRoot = parse(rawBarLayout).first()
        assertWithMessage("the bar masks in the theme background (#302 Q4)")
            .that(rawRoot.attributes["android:background"]).isEqualTo("?android:attr/colorBackground")
        val page = layout.readText()
        assertWithMessage("activity_workbench.xml no longer references @color/surface (#302 Q4)")
            .that(page).doesNotContain("@color/surface")
        assertWithMessage("the bar no longer references @color/surface (#302 Q4)")
            .that(rawBarLayout.readText()).doesNotContain("@color/surface")
        val pill = File(moduleDir(), "src/main/res/drawable/accent_pill.xml")
        assertWithMessage("accent_pill.xml must be deleted with the green pill (#295)")
            .that(pill.isFile).isFalse()
        val accentRefs = (parse(rawBarLayout) + parse(layout))
            .filter { it.attributes.values.any { value -> value.contains("accent_pill") } }
        assertWithMessage("no Workbench layout may reference the deleted accent_pill (#295)")
            .that(accentRefs).isEmpty()
    }

    /**
     * #253/#303: the access button is ONE module
     * (`workbench_field_toggle.xml`), included as the FIRST child of the Raw
     * bar's pill: a 48-dp clickable target carrying ONLY the chevron since
     * #303 (the speech-bubble field icon is gone) — 32 dp square and
     * `fitCenter`, so the 24-dp `ic_chevron_down` vector scales up to the
     * doubled visible size (`centerInside` would leave it at 24 dp). No
     * colour of its own — the tint is adopted per bar in `ui/FieldToggle`.
     *
     * #288 (owner decision Q1): only the RAW field still has this button —
     * the Polished field toggles on a tap on its own text, so
     * `polished_bar_toggle` and `ic_field_polished` are gone.
     */
    @Test
    fun `the access button heads the raw bar as one 48dp target`() {
        val includes = parse(rawBarLayout).filter {
            it.name == "include" &&
                it.attributes["layout"] == "@layout/workbench_field_toggle"
        }
        assertWithMessage("the Raw pill must include the access button exactly once")
            .that(includes.map { it.attributes["android:id"] })
            .containsExactly("@+id/raw_bar_toggle")
        assertWithMessage("the access button must HEAD the raw pill (#265/#295)")
            .that(childrenOf("raw_bar_one_pill", rawBarLayout).first()).isEqualTo("raw_bar_toggle")

        val elements = parse(toggleLayout)
        val root = elements.first()
        assertWithMessage("the access button must be a horizontal LinearLayout")
            .that(root.name).isEqualTo("LinearLayout")
        assertWithMessage("both copies are named at the includes")
            .that(root.attributes).doesNotContainKey("android:id")
        assertWithMessage("the access button is a 48dp square")
            .that(root.attributes["android:layout_width"]).isEqualTo("48dp")
        assertWithMessage("the access button is a 48dp square")
            .that(root.attributes["android:layout_height"]).isEqualTo("48dp")
        assertWithMessage("the tap target itself must be clickable (#253 task 1)")
            .that(root.attributes["android:clickable"]).isEqualTo("true")
        assertWithMessage("the tap target must be focusable (TalkBack)")
            .that(root.attributes["android:focusable"]).isEqualTo("true")
        assertWithMessage("its children are centred in the 48dp target")
            .that(root.attributes["android:gravity"]).isEqualTo("center")
        assertWithMessage("the ripple must stay borderless (#213, the #173 warning)")
            .that(root.attributes["android:background"])
            .isEqualTo("?android:attr/selectableItemBackgroundBorderless")

        val children = elements.filter { it.parent == 0 }
        assertWithMessage("only the chevron remains in the toggle since #303")
            .that(children.map { it.attributes["android:id"] }).containsExactly(
                "@+id/field_toggle_chevron",
            ).inOrder()
        assertWithMessage("field_toggle_icon is gone (#303)")
            .that(elements.none { it.attributes["android:id"] == "@+id/field_toggle_icon" })
            .isTrue()
        assertWithMessage("ic_field_raw is gone from the toggle layout (#303)")
            .that(elements.none { it.attributes.values.any { v -> v.contains("ic_field_raw") } })
            .isTrue()

        val chevron = elements.first { it.attributes["android:id"] == "@+id/field_toggle_chevron" }
        assertWithMessage("the chevron doubles to 32dp width (#303)")
            .that(chevron.attributes["android:layout_width"]).isEqualTo("32dp")
        assertWithMessage("the chevron doubles to 32dp height (#303)")
            .that(chevron.attributes["android:layout_height"]).isEqualTo("32dp")
        assertWithMessage("the chevron starts as ic_chevron_down (points down, rotated by the rule)")
            .that(chevron.attributes["android:src"]).isEqualTo("@drawable/ic_chevron_down")
        assertWithMessage("the chevron must not be announced on its own")
            .that(chevron.attributes["android:importantForAccessibility"]).isEqualTo("no")
        assertWithMessage(
            "the chevron must scale the 24dp vector up to the 32dp box — fitCenter, not centerInside (#303)"
        ).that(chevron.attributes["android:scaleType"]).isEqualTo("fitCenter")
        assertWithMessage("the chevron carries no start margin any more (#303)")
            .that(chevron.attributes).doesNotContainKey("android:layout_marginStart")

        val tints = elements.filter { it.attributes.containsKey("android:tint") }
        assertWithMessage(
            "the toggle layout must declare no tint — the colour belongs to the bar " +
                "(accent_on_red / textColorSecondary, adopted in FieldToggle):\n$tints"
        ).that(tints).isEmpty()
    }

    // ------------------------------------- #265: distribution and the wrap

    /**
     * #295: the Raw pill is ONE `ui/FlexRow` (wrap=true) whose children are
     * flat, fixed 48-dp squares in sketch order (no weights, no two-row
     * modules, no `WorkbenchBarPolicy.twoRows`). The language field is the
     * one variable width (`wrap_content`, minWidth 56 dp, ellipsis), the
     * share pair two flat siblings.
     */
    @Test
    fun `the raw pill is one flex row with flat 48dp children in sketch order`() {
        val elements = parse(rawBarLayout)
        val violations = mutableListOf<String>()

        val fixedIds = listOf(
            "@+id/raw_bar_toggle",
            "@+id/raw_bar_promote",
            "@+id/raw_bar_polish",
            "@+id/raw_bar_wrap",
            "@+id/raw_bar_copy",
            "@+id/bar_share_pick",
            "@+id/bar_share_direct",
        )
        for (id in fixedIds) {
            val child = elements.firstOrNull { it.attributes["android:id"] == id }
                ?: throw AssertionError("workbench_bar_raw.xml declares no $id")
            if (child.attributes["android:layout_width"] != "48dp" ||
                child.attributes["android:layout_height"] != "48dp"
            ) {
                violations += "line ${child.line} $id: ${child.attributes["android:layout_width"]}×" +
                    "${child.attributes["android:layout_height"]} — a fixed Raw child is 48dp×48dp"
            }
        }
        val language = elements.first { it.attributes["android:id"] == "@+id/raw_bar_language" }
        if (language.attributes["android:layout_width"] != "wrap_content") {
            violations += "line ${language.line} raw_bar_language: layout_width=" +
                "${language.attributes["android:layout_width"]} — wrap_content (variable width)"
        }
        if (language.attributes["android:minWidth"] != "56dp") {
            violations += "line ${language.line} raw_bar_language: minWidth=" +
                "${language.attributes["android:minWidth"]} — the 56-dp language floor"
        }
        if (language.attributes["android:ellipsize"] != "end") {
            violations += "line ${language.line} raw_bar_language: a long name is ellipsised"
        }
        if (language.attributes["android:textColor"] != "?android:attr/textColorPrimary") {
            violations += "line ${language.line} raw_bar_language: textColor must " +
                "be the theme text role ?android:attr/textColorPrimary (#295)"
        }
        if (language.attributes.containsKey("android:hint")) {
            violations += "line ${language.line} raw_bar_language: android:hint is back — it " +
                "inflates the width measurement (#302 Q12)"
        }
        if (language.attributes.containsKey("android:textColorHint")) {
            violations += "line ${language.line} raw_bar_language: dead textColorHint (#302 N11)"
        }
        if (language.attributes["android:contentDescription"] != "@string/workbench_language") {
            violations += "line ${language.line} raw_bar_language: contentDescription must " +
                "carry the label (@string/workbench_language, #302 Q12)"
        }
        if (language.attributes["android:background"] != "@null") {
            violations += "line ${language.line} raw_bar_language: background must be @null " +
                "(no platform underline, #333)"
        }
        val weighted = elements.filter {
            (it.attributes["android:layout_weight"]?.toFloatOrNull() ?: 0f) > 0f
        }.map { "line ${it.line} ${it.attributes["android:id"]}" }
        if (weighted.isNotEmpty()) {
            violations += "the Raw pill carries no weights any more (#295): $weighted"
        }
        assertWithMessage("the flat Raw pill is not as specified:\n" +
            violations.joinToString("\n")).that(violations).isEmpty()

        assertWithMessage("raw_bar_trash is gone (#302 Q11)")
            .that(elements.none { it.attributes["android:id"] == "@+id/raw_bar_trash" }).isTrue()
        val promote = elements.first { it.attributes["android:id"] == "@+id/raw_bar_promote" }
        assertWithMessage("raw_bar_promote wears the new ic_promote (#302 Q9)")
            .that(promote.attributes["android:src"]).isEqualTo("@drawable/ic_promote")
        assertWithMessage("raw_bar_promote names the promote action")
            .that(promote.attributes["android:contentDescription"])
            .isEqualTo("@string/workbench_promote")
        assertWithMessage("raw_bar_promote wears the theme text role")
            .that(promote.attributes["android:tint"]).isEqualTo("?android:attr/textColorPrimary")
        assertWithMessage("the copy button is the one merged copy (#302)")
            .that(elements.first { it.attributes["android:id"] == "@+id/raw_bar_copy" }
                .attributes["android:contentDescription"]).isEqualTo("@string/workbench_copy_desc")

        // The share pair is flat here: the glyph takes its tint from the bar
        // (no tint attribute on the button), the direct slot keeps the dummy
        // and no background.
        val pick = elements.first { it.attributes["android:id"] == "@+id/bar_share_pick" }
        assertWithMessage("bar_share_pick is the share glyph (#264/#295)")
            .that(pick.attributes["android:src"]).isEqualTo("@drawable/ic_share")
        assertWithMessage("bar_share_pick declares no tint — SharePair adopts it from the bar")
            .that(pick.attributes).doesNotContainKey("android:tint")
        val direct = elements.first { it.attributes["android:id"] == "@+id/bar_share_direct" }
        assertWithMessage("bar_share_direct wears the dummy (#270/#295)")
            .that(direct.attributes["android:src"])
            .isEqualTo("@drawable/ic_share_target_placeholder")
        assertWithMessage("bar_share_direct sits directly on the bar (#270-revised)")
            .that(direct.attributes).doesNotContainKey("android:background")
    }

    /**
     * #242/#295: the wrap spinner is a fixed 48-dp slot of the ONE Raw pill
     * (the sketch's 48px slot), no platform spinner background, label in the
     * theme text role `?android:attr/textColorPrimary`.
     */
    @Test
    fun `the wrap spinner is a fixed 48dp slot of the pill`() {
        val spinner = parse(rawBarLayout)
            .firstOrNull { it.attributes["android:id"] == "@+id/raw_bar_wrap" }
            ?: throw AssertionError("workbench_bar_raw.xml declares no raw_bar_wrap")
        assertWithMessage("the spinner is a Spinner")
            .that(spinner.name).isEqualTo("Spinner")
        assertWithMessage("the spinner is a fixed 48-dp slot (#295)")
            .that(spinner.attributes["android:layout_width"]).isEqualTo("48dp")
        assertWithMessage("the spinner is one 48-dp row high, like every bar control")
            .that(spinner.attributes["android:layout_height"]).isEqualTo("48dp")
        assertWithMessage("no platform spinner background — the bar shows through")
            .that(spinner.attributes["android:background"]).isEqualTo("@null")
        assertWithMessage("the spinner is a dropdown (epic #249's pill, not a dialog)")
            .that(spinner.attributes["android:spinnerMode"]).isEqualTo("dropdown")
        assertWithMessage("the spinner belongs to the Raw pill (#295)")
            .that(childrenOf("raw_bar_one_pill", rawBarLayout)).contains("raw_bar_wrap")

        val item = parse(File(moduleDir(), "src/main/res/layout/workbench_wrap_spinner_item.xml"))
        val label = item.first()
        assertWithMessage("the closed label wears the theme text role (#295)")
            .that(label.attributes["android:textColor"]).isEqualTo("?android:attr/textColorPrimary")
        assertWithMessage("the label is centred in its slot")
            .that(label.attributes["android:gravity"]).isEqualTo("center")
        assertWithMessage("the label stays one line (#242: the pill must not grow)")
            .that(label.attributes["android:singleLine"]).isEqualTo("true")
        // #270 (owner: "den spinner in fett, bitte normal"): the weight is
        // pinned EXPLICITLY — the OEM skin's default spinner item is bold.
        assertWithMessage("the label must pin sans-serif regular (#270)")
            .that(label.attributes["android:fontFamily"]).isEqualTo("sans-serif")
        assertWithMessage("the label must pin textStyle normal (#270)")
            .that(label.attributes["android:textStyle"]).isEqualTo("normal")
    }

    /**
     * #302: the bar rows draw no vertical strokes; the only `View` dividers
     * are the bold 4-dp field divider and the two 2-dp bar hairlines.
     */
    @Test
    fun `no bar row draws dividers while the field divider and hairlines remain`() {
        val flexRows = (parse(rawBarLayout) + parse(layout))
            .filter { it.name == FLEX_ROW }
        assertWithMessage(
            "the ONE bar row must be raw_bar_one_pill:\n" +
                flexRows.map { it.attributes["android:id"] }
        ).that(flexRows.map { it.attributes["android:id"] }).containsExactly(
            "@+id/raw_bar_one_pill",
        ).inOrder()

        val dividedRows = (parse(rawBarLayout) + parse(layout))
            .filter { it.name == "com.georgernstgraf.polishedrecognition.ui.DividedRow" }
        assertWithMessage("no DividedRow may remain (#296)")
            .that(dividedRows).isEmpty()

        val dividerViews = allWorkbenchLayouts().filter { element ->
            element.name == "View" &&
                element.attributes["android:background"] == "@color/line"
        }
        assertWithMessage(
            "the divider VIEWS are the field divider and the two 2-dp hairlines (#302):\n" +
                dividerViews.joinToString("\n") { "line ${it.line} ${it.name} " + it.attributes["android:id"] }
        ).that(dividerViews.map { it.attributes["android:id"] }).containsExactly(
            "@+id/workbench_field_divider",
            "@+id/raw_bar_top_line",
            "@+id/raw_bar_row_line",
            "@+id/raw_bar_bottom_line",
        ).inOrder()

        val uiDir = File(moduleDir(), "src/main/java/com/georgernstgraf/polishedrecognition/ui")
        assertWithMessage("ui/DividedRow.kt must be deleted (#296)")
            .that(File(uiDir, "DividedRow.kt").isFile).isFalse()
        assertWithMessage("ui/RowDividerPainter.kt must be deleted (#296)")
            .that(File(uiDir, "RowDividerPainter.kt").isFile).isFalse()
        val flexSource = File(uiDir, "FlexRow.kt")
        assertWithMessage("ui/FlexRow.kt must exist")
            .that(flexSource.isFile).isTrue()
        val flexText = flexSource.readText()
        assertWithMessage("FlexRow must not reference the deleted RowDividerPainter (#296)")
            .that(flexText).doesNotContain("RowDividerPainter")
        assertWithMessage("FlexRow must not draw strokes in dispatchDraw any more (#296)")
            .that(flexText).doesNotContain("dispatchDraw")
    }

    /**
     * #302: the ONE top bar carries exactly the remaining control ids; no
     * bottom bar include exists.
     */
    @Test
    fun `the bar carries exactly the remaining control ids`() {
        val rawIds = parse(rawBarLayout).mapNotNull { it.attributes["android:id"] }
        assertWithMessage("the top bar's controls (#302):\n$rawIds")
            .that(rawIds).containsExactly(
                "@+id/raw_bar_top_line",
                "@+id/raw_bar_one_pill",
                "@+id/raw_bar_toggle",
                "@+id/raw_bar_language",
                "@+id/raw_bar_promote",
                "@+id/raw_bar_polish",
                "@+id/raw_bar_row_line",
                "@+id/raw_bar_wrap",
                "@+id/raw_bar_copy",
                "@+id/bar_share_pick",
                "@+id/bar_share_direct",
                "@+id/raw_bar_bottom_line",
            ).inOrder()

        val barIncludes = parse(layout)
            .filter { it.name == "include" }
            .mapNotNull { it.attributes["android:id"] }
            .filter { it.endsWith("_bar_top") || it.endsWith("_bar_bottom") }
        assertWithMessage("the page must show exactly one bar (#302)")
            .that(barIncludes).containsExactly("@+id/raw_bar_top").inOrder()
    }

    private companion object {
        /** The #295 flex row class of the two bars. */
        const val FLEX_ROW = "com.georgernstgraf.polishedrecognition.ui.FlexRow"
    }
}
