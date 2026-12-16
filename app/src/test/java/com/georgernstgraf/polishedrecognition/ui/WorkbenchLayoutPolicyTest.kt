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
 *   TextView inside its own capped scroller) with the mandatory "None Yet"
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
     * #250/#291: the Raw bar is ONE definition, included ONCE from [layout]
     * since #291 — the assertions that scan the whole page must still read
     * the module file, or they would miss its views.
     *
     * #288: the definition is a SHELL of two row modules — the head
     * (`raw_bar_head`) and the action row (`raw_bar_actions`). A scan that
     * reads only the shell sees two `<include>`s and nothing else.
     */
    private val rawBarLayout: File = File(moduleDir(), "src/main/res/layout/workbench_bar_raw.xml")
    private val rawHeadLayout: File =
        File(moduleDir(), "src/main/res/layout/workbench_bar_raw_head.xml")
    private val rawActionsLayout: File =
        File(moduleDir(), "src/main/res/layout/workbench_bar_raw_actions.xml")

    /**
     * #251: the Polished bar is its own definition too — a file every
     * whole-page scan must read, or the Polished buttons drop out of the
     * rules silently (the #250 round-1 blocker, repeated).
     */
    private val polishedBarLayout: File =
        File(moduleDir(), "src/main/res/layout/workbench_bar_polished.xml")

    /**
     * #253: the access button of every field bar is its own module too —
     * a FOURTH file (the two bars include it), so the scans read it as well or
     * the chevron and the field icon drop out of the global rules silently.
     */
    private val toggleLayout: File =
        File(moduleDir(), "src/main/res/layout/workbench_field_toggle.xml")

    /**
     * #264: the share pair is its own module too — a FIFTH file (both bars
     * include it), read by every scan for the same reason: its two buttons are
     * the ones the whole share wave turns on.
     */
    private val shareLayout: File =
        File(moduleDir(), "src/main/res/layout/workbench_bar_share.xml")

    /** Every layout file of the Workbench screen (page + all bar modules). */
    private fun allWorkbenchLayouts(): List<Element> =
        parse(layout) + parse(rawBarLayout) + parse(rawHeadLayout) +
            parse(rawActionsLayout) + parse(polishedBarLayout) + parse(toggleLayout) +
            parse(shareLayout)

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

        // #266/#288: the bottom Polished bar is the LAST child of the SCROLLED
        // CONTENT — an <include> of the ONE Polished-bar definition, without
        // height weight and without own side margins (the content's 16dp
        // padding is the page inset, exactly where the bar sat beside the
        // root's edge before). The section container that used to hold it is
        // gone (Q8 = M1).
        val contentChildren = childrenOf("workbench_content")
        assertWithMessage(
            "the bottom bar must be the LAST child of the scrolled content (#266/#288):\n" +
                "$contentChildren"
        ).that(contentChildren.last()).isEqualTo("polished_bar_bottom")

        val sticky = elementById("polished_bar_bottom")
        assertWithMessage("the bottom bar must be the shared Polished-bar definition")
            .that(sticky.name).isEqualTo("include")
        assertWithMessage("the bottom bar must include workbench_bar_polished.xml")
            .that(sticky.attributes["layout"]).isEqualTo("@layout/workbench_bar_polished")
        assertWithMessage("the bottom bar must not declare a height weight")
            .that(sticky.attributes["android:layout_height"]).isEqualTo("wrap_content")
        // The content's 16dp padding is the page inset, exactly where the bar
        // sat beside the root's edge before — own margins would double it.
        for (side in listOf("android:layout_marginStart", "android:layout_marginEnd", "android:layout_marginBottom")) {
            assertWithMessage("the bottom bar must not declare $side (#266)")
                .that(sticky.attributes).doesNotContainKey(side)
        }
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
            "workbench_leftover_actions",
            "workbench_empty_hint",
            "raw_bar_top",
            "workbench_raw_preview_scroll",
            "workbench_raw",
            "workbench_field_divider",
            "workbench_polished_preview_scroll",
            "workbench_polished",
            "workbench_bottom_spacer",
            "polished_bar_bottom",
        ).inOrder()

        // The spacer is the row that pushes the bottom bar down on a short
        // page; a longer page resolves the weight to 0. It is a direct child
        // of the content now, so the old InefficientWeight/NestedWeights
        // suppressions are gone with the section's own weight.
        val spacer = elementById("workbench_bottom_spacer")
        assertWithMessage("the spacer must be the 0dp+weight row (#266)")
            .that(spacer.attributes["android:layout_height"]).isEqualTo("0dp")
        assertWithMessage("the spacer must take the leftover")
            .that(spacer.attributes["android:layout_weight"]).isEqualTo("1")
        assertWithMessage(
            "the spacer needs no weight suppression any more — it is the only weighted " +
                "child of its row (#288)"
        ).that(spacer.attributes).doesNotContainKey("tools:ignore")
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
        for (id in listOf("workbench_stamp", "workbench_leftover_actions", "workbench_empty_hint")) {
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
            "workbench_leftover_actions",
            "workbench_empty_hint",
            "raw_bar_top",
            "workbench_raw_preview_scroll",
            "workbench_raw",
            "workbench_field_divider",
            "workbench_polished_preview_scroll",
            "workbench_polished",
            "workbench_bottom_spacer",
            "polished_bar_bottom",
        ).inOrder()
    }

    /**
     * #244/#291: ONE Raw bar and ONE Polished bar carry their children, and
     * the divider sits between the two fields. #288: the Raw definition is a
     * shell of two row modules.
     */
    @Test
    fun `both copies of a field bar carry identical children`() {
        // #250/#291: the Raw bar is ONE file (workbench_bar_raw.xml), included
        // ONCE — the <include> carries the layout reference and the id, the
        // file itself carries the children (the include has none).
        val includes = parse(layout).filter {
            it.name == "include" && it.attributes["layout"] == "@layout/workbench_bar_raw"
        }
        assertWithMessage(
            "the Raw bar must be included ONCE (raw_bar_top):\n" +
                includes.map { it.attributes["android:id"] }
        ).that(includes.map { it.attributes["android:id"] }).containsExactly(
            "@+id/raw_bar_top",
        ).inOrder()

        // #291: the bold divider is the ONE divider VIEW on the page — 4 dp
        // high, 8 dp margin above and below, `recording_divider`; it sits
        // between the raw field and the Polished preview.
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
        assertWithMessage("the divider wears the recording_divider role (#291 Q1)")
            .that(divider.attributes["android:background"]).isEqualTo("@color/recording_divider")

        // The shared definition's root carries no id on purpose (the
        // copy-specific attributes live at the includes) — hence childrenOfRoot.
        // #265/#288: the shell is TWO row modules; the rows themselves are
        // their own files.
        val rawBar = childrenOfRoot(rawBarLayout)
        assertWithMessage(
            "the Raw bar definition must read head module · action module:\n$rawBar"
        ).that(rawBar).containsExactly(
            "<include>",
            "<include>",
        ).inOrder()
        assertWithMessage("the Raw bar's two rows must be the shared modules")
            .that(
                parse(rawBarLayout).filter { it.parent == 0 }
                    .map { it.attributes["layout"] }
            ).containsExactly(
                "@layout/workbench_bar_raw_head",
                "@layout/workbench_bar_raw_actions",
            ).inOrder()

        val rawHead = childrenOfRoot(rawHeadLayout)
        assertWithMessage(
            "row 1 must read access button · language · wrap spinner (#242):\n$rawHead"
        ).that(rawHead).containsExactly(
            "raw_bar_toggle",
            "raw_bar_language",
            "raw_bar_wrap",
        ).inOrder()

        val rawActions = childrenOfRoot(rawActionsLayout)
        assertWithMessage(
            "row 2 must read polish · copy · share pair:\n$rawActions"
        ).that(rawActions).containsExactly(
            "raw_bar_polish",
            "raw_bar_copy",
            "raw_bar_share",
        ).inOrder()

        // #251: the Polished bar is ONE definition — included ONCE since #288.
        val polishedIncludes = parse(layout).filter {
            it.name == "include" && it.attributes["layout"] == "@layout/workbench_bar_polished"
        }
        assertWithMessage(
            "the Polished bar must be included exactly once (#288):\n" +
                polishedIncludes.map { it.attributes["android:id"] }
        ).that(polishedIncludes.map { it.attributes["android:id"] }).containsExactly(
            "@+id/polished_bar_bottom",
        ).inOrder()

        // The shared definition's root carries no id on purpose (the
        // copy-specific attributes live at the includes) — hence childrenOfRoot.
        // #259/#288: no polish button (polish again is the Raw ✦) and no access
        // button (a tap on the text toggles the field).
        val polishedBar = childrenOfRoot(polishedBarLayout)
        assertWithMessage(
            "the Polished bar definition must read trash · promote · copy · share:\n$polishedBar"
        ).that(polishedBar).containsExactly(
            "polished_bar_trash",
            "polished_bar_promote",
            "polished_bar_copy",
            "polished_bar_share",
        ).inOrder()

        // #264: the share entry of every bar is the SAME module — the pair
        // (glyph + app logo) exists once, not as two hand-copies.
        for (barFile in listOf(rawActionsLayout, polishedBarLayout)) {
            val shareIncludes = parse(barFile).filter {
                it.name == "include" &&
                    it.attributes["layout"] == "@layout/workbench_bar_share"
            }
            assertWithMessage(
                "${barFile.name} must include the ONE share pair module (#264):\n" +
                    shareIncludes.map { it.attributes["android:id"] }
            ).that(shareIncludes).hasSize(1)
        }
    }

    /**
     * #244/#254: the collapsed Raw area — a greyed READ-ONLY preview TextView
     * (never the EditText, never focusable) and the mandatory "None Yet"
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
        assertWithMessage("the placeholder carries the None Yet string")
            .that(placeholder.attributes["android:text"]).isEqualTo("@string/workbench_none_yet")
        assertWithMessage("the placeholder reads in the tertiary tone (#244, verbindlich)")
            .that(placeholder.attributes["android:textColor"])
            .isEqualTo("?android:attr/textColorTertiary")
        assertWithMessage("line ${placeholder.line}: the placeholder starts collapsed")
            .that(placeholder.attributes["android:visibility"]).isEqualTo("gone")

        val polishedPlaceholder = elementById("workbench_none_yet_polished")
        assertWithMessage("the Polished placeholder carries the None Yet string")
            .that(polishedPlaceholder.attributes["android:text"]).isEqualTo("@string/workbench_none_yet")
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
        val text = layout.readText() + rawBarLayout.readText() + polishedBarLayout.readText()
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
     * #261, REVISED by the owner 2026-12-10 (#270): the ✦ stands at 180° —
     * the big star on the RIGHT, the two small ones stacked on the LEFT (the
     * owner's picture, after trying the #261 quarter turn "the ship rises").
     * Display only: the asset stays `ic_polish` (the turn is the attribute's,
     * never a second drawable), and the button is square (48dp,
     * `centerInside`), so the rotation shifts nothing. The three sibling
     * buttons keep their upright icons — the turn belongs to the one button.
     */
    @Test
    fun `the polish sparkle stands at 180 degrees`() {
        val rawButtons = parse(rawActionsLayout).filter { it.name == "ImageButton" }
        val polish = rawButtons.firstOrNull {
            it.attributes["android:id"] == "@+id/raw_bar_polish"
        } ?: throw AssertionError("workbench_bar_raw_actions.xml declares no raw_bar_polish")

        assertWithMessage(
            "line ${polish.line}: raw_bar_polish must carry android:rotation=\"180\" (#270)"
        ).that(polish.attributes["android:rotation"]).isEqualTo("180")
        // The asset stays byte-identical — the turn is not a pre-rotated drawable.
        assertWithMessage("line ${polish.line}: the polish icon must stay @drawable/ic_polish")
            .that(polish.attributes["android:src"]).isEqualTo("@drawable/ic_polish")

        val turnedSiblings = rawButtons
            .filter { it !== polish && !it.attributes["android:rotation"].isNullOrBlank() }
            .map { "line ${it.line} ${it.attributes["android:id"]}: " +
                "android:rotation=${it.attributes["android:rotation"]}" }
        assertWithMessage(
            "only the polish sparkle turns; the other Raw-bar icons stay upright (#261/#270):\n" +
                turnedSiblings.joinToString("\n")
        ).that(turnedSiblings).isEmpty()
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
     * #191/#244: the leftover actions still sit directly under the when-line
     * and above the field zones.
     */
    @Test
    fun `the leftover actions sit directly under the when-line`() {
        val order = orderOf(
            "workbench_stamp",
            "workbench_leftover_actions",
            "raw_bar_top",
        )
        fun at(id: String) = order.getValue(id)

        val violations = mutableListOf<String>()
        if (at("workbench_leftover_actions") < at("workbench_stamp")) {
            violations += "workbench_leftover_actions must follow workbench_stamp (#191)"
        }
        if (at("workbench_leftover_actions") > at("raw_bar_top")) {
            violations += "workbench_leftover_actions must precede the field zones (#191)"
        }

        assertWithMessage("the #191 order on an incomplete page is out of order:\n" +
            violations.joinToString("\n")).that(violations).isEmpty()
    }

    /**
     * #191: the row must never scroll on its own and must never have a fixed
     * width — the long labels wrap inside equal-weight buttons instead.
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
                "@+id/workbench_retry_stt",
                "@+id/workbench_restore_text",
                "@+id/workbench_share_audio",
                "@+id/workbench_dismiss_leftover",
            )
        }
        assertWithMessage("the leftover row declares no Button at all — the scan is vacuous")
            .that(buttons).hasSize(4)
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
     * #244/#250/#251/#264/#270: the share PAIR sits on every field bar — the
     * glyph that opens the picker (always, in the bar's tint) and the slot
     * beside it that sends straight to the remembered app (the #270 dummy
     * until the first choice, then the logo, untinted, sitting DIRECTLY on
     * the pill green — #270-revised deleted the chip). ONE module, included
     * by both bars.
     */
    @Test
    fun `every field bar carries the share pair`() {
        // The includes are the three slots on the page (one per bar).
        val shareIds = listOf(
            "@+id/raw_bar_share",
            "@+id/polished_bar_share",
        )
        val includes =
            (parse(rawActionsLayout) + parse(polishedBarLayout)).filter {
                it.attributes["android:id"] in shareIds
            }
        assertWithMessage(
            "the share includes declare fewer than their two slots — the scan is vacuous"
        ).that(includes.map { it.attributes["android:id"] }).hasSize(2)
        val violations = mutableListOf<String>()
        for (include in includes) {
            if (include.name != "include" ||
                include.attributes["layout"] != "@layout/workbench_bar_share"
            ) {
                violations += "line ${include.line} ${include.attributes["android:id"]}: " +
                    "not the shared workbench_bar_share module"
            }
        }

        // The module: exactly the two buttons of the pair, in that order.
        val pair = childrenOfRoot(shareLayout)
        assertWithMessage(
            "the share module must read share glyph · remembered app:\n$pair"
        ).that(pair).containsExactly(
            "bar_share_pick",
            "bar_share_direct",
        ).inOrder()

        val pick = parse(shareLayout).first {
            it.attributes["android:id"] == "@+id/bar_share_pick"
        }
        if (pick.attributes["android:src"] != "@drawable/ic_share") {
            violations += "line ${pick.line} bar_share_pick: not the share glyph"
        }
        // #264: the glyph takes its colour from the BAR, never from this file.
        if (pick.attributes.containsKey("android:tint")) {
            violations += "line ${pick.line} bar_share_pick: declares a tint — the colour " +
                "belongs to the bar (SharePair adopts it from an action button)"
        }

        val direct = parse(shareLayout).first {
            it.attributes["android:id"] == "@+id/bar_share_direct"
        }
        // #270, owner decision: the slot NEVER hides — before the first pick
        // it wears the DUMMY silhouette ("bei ersten Mal brauchen wir da ein
        // dummy"), so the "share to the last app" place is visible on all
        // four bars from the start. SharePair swaps in the real logo.
        if (direct.attributes["android:src"] != "@drawable/ic_share_target_placeholder") {
            violations += "line ${direct.line} bar_share_direct: not the #270 dummy " +
                "(@drawable/ic_share_target_placeholder) — the slot must be visible " +
                "on all four bars from the start"
        }
        if (direct.attributes.containsKey("android:visibility")) {
            violations += "line ${direct.line} bar_share_direct: declares visibility=" +
                "${direct.attributes["android:visibility"]} — the slot never hides (#270)"
        }
        // #270-revised (owner finding): the chip disc read as an OVAL — it
        // filled the column width on the wrapped bars — and flew out. The
        // slot sits directly on the pill green: no background attribute, and
        // the chip drawable is deleted (a surviving pin means the oval is
        // back).
        if (direct.attributes.containsKey("android:background")) {
            violations += "line ${direct.line} bar_share_direct: declares background=" +
                "${direct.attributes["android:background"]} — the direct slot sits " +
                "directly on the pill green, no chip (#270-revised)"
        }

        val chip = File(moduleDir(), "src/main/res/drawable/app_icon_chip.xml")
        if (chip.isFile) {
            violations += "${chip.path} still exists — the chip oval is retired (#270-revised)"
        }

        assertWithMessage("the share pair is not wired to the share glyph:\n" +
            violations.joinToString("\n")).that(violations).isEmpty()
    }

    /**
     * #251, #270-revised: both copies of the Polished bar wear the ONE accent
     * pill the Raw bars wear — the owner's "alle 4 Leisten gleich" (2026-12-
     * 10): the pale green of the app icon, hairline edge, 24dp shape. The
     * pill is the definition root's background, never overridden at an
     * include (an `<include>` can only carry id and layout_*), and
     * `neutral_pill` is deleted.
     */
    @Test
    fun `the polished bar wears the one accent pill in both copies`() {
        val root = parse(polishedBarLayout).first()
        assertWithMessage("the Polished bar's root must be a horizontal DividedRow (#251/#265)")
            .that(root.name).isEqualTo(DIVIDED_ROW)
        assertWithMessage("the bar must grow with its row")
            .that(root.attributes["android:layout_height"]).isEqualTo("wrap_content")
        assertWithMessage("the bar must span the page")
            .that(root.attributes["android:layout_width"]).isEqualTo("match_parent")
        assertWithMessage("both copies wear the ONE accent pill (#270)")
            .that(root.attributes["android:background"]).isEqualTo("@drawable/accent_pill")
        assertWithMessage("the definition's root carries no id — the copies are named at the includes")
            .that(root.attributes).doesNotContainKey("android:id")

        val pill = File(moduleDir(), "src/main/res/drawable/accent_pill.xml")
        assertWithMessage("${pill.path} is missing — the accent pill lost its definition")
            .that(pill.isFile).isTrue()
        val pillText = pill.readText()
        assertWithMessage("accent_pill.xml must fill with the pale green pill_accent (#270)")
            .that(pillText).contains("@color/pill_accent")
        assertWithMessage("accent_pill.xml must keep the hairline edge")
            .that(pillText).contains("@color/card_outline")
        assertWithMessage("accent_pill.xml must stay the 24dp pill shape")
            .that(pillText).contains("android:radius=\"24dp\"")
    }

    /**
     * #253: the access button is ONE module (`workbench_field_toggle.xml`),
     * included as the FIRST child of the Raw bar's head row — epic #249 rule 5,
     * "Chevron zuerst, dann Feld-Icon" (the `[> SPR]` / `[> DIA]` legend of the
     * owner's sketch): a 48-dp clickable target, the 16-dp chevron and the
     * 26-dp field icon 2 dp apart, and NO colour of its own — the tint is
     * adopted per bar in `ui/FieldToggle` (every bar pins the same
     * `pill_content` since #270, but the adoption rule is what keeps this
     * file colour-free).
     *
     * #288 (owner decision Q1): only the RAW field still has this button —
     * the Polished field toggles on a tap on its own text, so
     * `polished_bar_toggle` and `ic_field_polished` are gone.
     */
    @Test
    fun `the access button heads the raw bar as one 48dp target`() {
        val includes = parse(rawHeadLayout).filter {
            it.name == "include" &&
                it.attributes["layout"] == "@layout/workbench_field_toggle"
        }
        assertWithMessage("the Raw head must include the access button exactly once")
            .that(includes.map { it.attributes["android:id"] })
            .containsExactly("@+id/raw_bar_toggle")
        assertWithMessage("the access button must HEAD row 1 (#265)")
            .that(childrenOfRoot(rawHeadLayout).first()).isEqualTo("raw_bar_toggle")

        // #288 (Q6): the Polished bar carries no access button at all.
        val polishedToggles = parse(polishedBarLayout).filter {
            it.name == "include" &&
                it.attributes["layout"] == "@layout/workbench_field_toggle"
        }
        assertWithMessage(
            "the Polished bar must carry NO access button (#288 Q1):\n" +
                polishedToggles.map { it.attributes["android:id"] }
        ).that(polishedToggles).isEmpty()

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
        assertWithMessage("chevron first, then the field icon (epic #249 rule 5)")
            .that(children.map { it.attributes["android:id"] }).containsExactly(
                "@+id/field_toggle_chevron",
                "@+id/field_toggle_icon",
            ).inOrder()

        val chevron = elements.first { it.attributes["android:id"] == "@+id/field_toggle_chevron" }
        assertWithMessage("the chevron keeps the 16dp of task 1")
            .that(chevron.attributes["android:layout_width"]).isEqualTo("16dp")
        assertWithMessage("the chevron starts as ic_chevron_down (points down, rotated by the rule)")
            .that(chevron.attributes["android:src"]).isEqualTo("@drawable/ic_chevron_down")
        assertWithMessage("the chevron must not be announced on its own")
            .that(chevron.attributes["android:importantForAccessibility"]).isEqualTo("no")

        val icon = elements.first { it.attributes["android:id"] == "@+id/field_toggle_icon" }
        assertWithMessage("the field icon keeps the 26dp of task 1")
            .that(icon.attributes["android:layout_width"]).isEqualTo("26dp")
        assertWithMessage("the field icon must not be announced on its own")
            .that(icon.attributes["android:importantForAccessibility"]).isEqualTo("no")
        assertWithMessage("the icon scales into its box")
            .that(icon.attributes["android:scaleType"]).isEqualTo("centerInside")
        assertWithMessage("chevron and icon sit 2dp apart")
            .that(icon.attributes["android:layout_marginStart"]).isEqualTo("2dp")

        val tints = elements.filter { it.attributes.containsKey("android:tint") }
        assertWithMessage(
            "the toggle layout must declare no tint — the colour belongs to the bar " +
                "(accent_on_red / textColorSecondary, adopted in FieldToggle):\n$tints"
        ).that(tints).isEmpty()
    }

    // ------------------------------------- #265: distribution and the wrap

    /**
     * #265 (epic #249, rule 10): the pill is TWO rows of its own, and the wrap
     * is nothing but the outer row's orientation — `ui/RawBar` turns it by
     * `WorkbenchBarPolicy.twoRows`, there is no flow layout and no second bar
     * definition. The layout ships the TWO-row arrangement as its default (the
     * one that must never break on a small phone); the code relaxes it to one
     * row when the measured width allows.
     */
    @Test
    fun `the pill wraps after the language choice by switching its outer row`() {
        val root = parse(rawBarLayout).first()
        assertWithMessage("the pill's root must be the DividedRow that switches orientation")
            .that(root.name).isEqualTo(DIVIDED_ROW)
        assertWithMessage(
            "the pill must ship the TWO-row default — the narrow phone is the case " +
                "that must never break (#265)"
        ).that(root.attributes["android:orientation"]).isEqualTo("vertical")
        assertWithMessage("the pill keeps its 8dp/4dp inner padding")
            .that(root.attributes["android:paddingStart"]).isEqualTo("8dp")
        assertWithMessage("the pill keeps its 8dp/4dp inner padding")
            .that(root.attributes["android:paddingEnd"]).isEqualTo("4dp")
        assertWithMessage("the pill keeps the accent background (#270: the pale green)")
            .that(root.attributes["android:background"]).isEqualTo("@drawable/accent_pill")

        // Row 1 — access button + language, horizontal in BOTH arrangements.
        // #288: the row is its own module.
        val head = parse(rawHeadLayout).first { it.attributes["android:id"] == "@+id/raw_bar_head" }
        assertWithMessage("row 1 must be a DividedRow")
            .that(head.name).isEqualTo(DIVIDED_ROW)
        assertWithMessage("row 1 must be horizontal — it never stacks")
            .that(head.attributes["android:orientation"]).isEqualTo("horizontal")
        assertWithMessage("row 1 spans the pill")
            .that(head.attributes["android:layout_width"]).isEqualTo("match_parent")

        // Row 2 — the action buttons as equal columns (its own module, #288).
        val actions =
            parse(rawActionsLayout).first { it.attributes["android:id"] == "@+id/raw_bar_actions" }
        assertWithMessage("row 2 must be a DividedRow")
            .that(actions.name).isEqualTo(DIVIDED_ROW)
        assertWithMessage("row 2 must be horizontal")
            .that(actions.attributes["android:orientation"]).isEqualTo("horizontal")
        assertWithMessage("row 2 spans the pill")
            .that(actions.attributes["android:layout_width"]).isEqualTo("match_parent")

        val elements = parse(rawActionsLayout)
        val actionColumnIds = listOf(
            "@+id/raw_bar_polish",
            "@+id/raw_bar_copy",
            "@+id/raw_bar_share",
        )
        val violations = mutableListOf<String>()
        for (id in actionColumnIds) {
            val column = elements.firstOrNull { it.attributes["android:id"] == id }
                ?: throw AssertionError("workbench_bar_raw_actions.xml declares no $id")
            if (column.attributes["android:layout_width"] != "0dp") {
                violations += "line ${column.line} $id: layout_width=" +
                    "${column.attributes["android:layout_width"]} — an equal column is 0dp"
            }
            if ((column.attributes["android:layout_weight"]?.toFloatOrNull() ?: 0f) <= 0f) {
                violations += "line ${column.line} $id: layout_weight=" +
                    "${column.attributes["android:layout_weight"]} — an equal column carries a weight"
            }
        }
        assertWithMessage(
            "the wrapped pill's action buttons must be equal columns (#265):\n" +
                violations.joinToString("\n")
        ).that(violations).isEmpty()

        // The language takes the rest of row 1 in the one-row arrangement.
        val language = parse(rawHeadLayout)
            .first { it.attributes["android:id"] == "@+id/raw_bar_language" }
        assertWithMessage("the language choice must take the remaining width (weight 1)")
            .that(language.attributes["android:layout_width"]).isEqualTo("0dp")
        assertWithMessage("the language choice must take the remaining width (weight 1)")
            .that(language.attributes["android:layout_weight"]).isEqualTo("1")
        assertWithMessage(
            "a name that still does not fit is ellipsised, not clipped (#265)"
        ).that(language.attributes["android:ellipsize"]).isEqualTo("end")

        // The share pair spans two columns — #270: ALWAYS, the dummy keeps
        // the second slot alive (wireframe D).
        val share = elements.first { it.attributes["android:id"] == "@+id/raw_bar_share" }
        assertWithMessage("the share pair spans two columns (#264/#265/#270)")
            .that(share.attributes["android:layout_weight"]).isEqualTo("2")
    }

    /**
     * #242 (epic #249, rule 3): the wrap spinner is a COMPACT slot of row 1 —
     * a fixed 44-dp column (the owner's ~49-dp budget beside the language on the
     * OnePlus), the pill's own text role and no platform spinner background, so
     * the pale green pill shows through and the contrast audits measure
     * `pill_content` on the pill composite (#270). `ui/RawBar` reads this SAME
     * layout width for the wrap rule's `fixedPx` — the test pins the number the
     * arithmetic depends on.
     */
    @Test
    fun `the wrap spinner is a compact row-1 slot of the pill`() {
        val spinner = parse(rawHeadLayout)
            .firstOrNull { it.attributes["android:id"] == "@+id/raw_bar_wrap" }
            ?: throw AssertionError("workbench_bar_raw_head.xml declares no raw_bar_wrap")
        assertWithMessage("the spinner is a Spinner")
            .that(spinner.name).isEqualTo("Spinner")
        assertWithMessage("the spinner is a fixed 44-dp slot (ui/RawBar counts this width)")
            .that(spinner.attributes["android:layout_width"]).isEqualTo("44dp")
        assertWithMessage("the spinner is one 48-dp row high, like every bar control")
            .that(spinner.attributes["android:layout_height"]).isEqualTo("48dp")
        assertWithMessage("no platform spinner background — the pill's green shows through")
            .that(spinner.attributes["android:background"]).isEqualTo("@null")
        assertWithMessage("the spinner is a dropdown (epic #249's pill, not a dialog)")
            .that(spinner.attributes["android:spinnerMode"]).isEqualTo("dropdown")
        assertWithMessage("the spinner belongs to row 1 (#249 rule 3)")
            .that(childrenOfRoot(rawHeadLayout)).contains("raw_bar_wrap")

        val item = parse(File(moduleDir(), "src/main/res/layout/workbench_wrap_spinner_item.xml"))
        val label = item.first()
        assertWithMessage("the closed label wears the pill's text role (contrast: pill_content)")
            .that(label.attributes["android:textColor"]).isEqualTo("@color/pill_content")
        assertWithMessage("the label is centred in its 44-dp slot")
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
     * #265: the Polished bar never wraps — it distributes its buttons as equal
     * columns over the FULL width, and the access button is the first column
     * (epic #249, rule 10 / wireframes C and E).
     */
    @Test
    fun `the polished bar spreads its buttons as equal columns`() {
        val elements = parse(polishedBarLayout)
        val root = elements.first()
        assertWithMessage("the Polished bar's root must be a DividedRow")
            .that(root.name).isEqualTo(DIVIDED_ROW)
        assertWithMessage("the Polished bar never stacks")
            .that(root.attributes["android:orientation"]).isEqualTo("horizontal")

        val columns = listOf(
            "@+id/polished_bar_trash",
            "@+id/polished_bar_promote",
            "@+id/polished_bar_copy",
            "@+id/polished_bar_share",
        )
        val violations = mutableListOf<String>()
        for (id in columns) {
            val column = elements.firstOrNull { it.attributes["android:id"] == id }
                ?: throw AssertionError("workbench_bar_polished.xml declares no $id")
            if (column.attributes["android:layout_width"] != "0dp") {
                violations += "line ${column.line} $id: layout_width=" +
                    "${column.attributes["android:layout_width"]} — an equal column is 0dp"
            }
            if ((column.attributes["android:layout_weight"]?.toFloatOrNull() ?: 0f) <= 0f) {
                violations += "line ${column.line} $id: layout_weight=" +
                    "${column.attributes["android:layout_weight"]} — an equal column carries a weight"
            }
        }
        assertWithMessage(
            "every Polished button must be an equal column over the full width (#265):\n" +
                violations.joinToString("\n")
        ).that(violations).isEmpty()

        // The pair takes one column per VISIBLE button: two with a remembered
        // logo (six equal columns, wireframe C), one without (five, wireframe E).
        val share = elements.first { it.attributes["android:id"] == "@+id/polished_bar_share" }
        assertWithMessage("the share pair spans two columns while its logo exists (#264/#265)")
            .that(share.attributes["android:layout_weight"]).isEqualTo("2")
        assertWithMessage("the bin is the FIRST column since the access button is gone (#288)")
            .that(childrenOfRoot(polishedBarLayout).first()).isEqualTo("polished_bar_trash")
    }

    /**
     * #265: the strokes are DRAWN, not views (epic #249, rule 10: "keine
     * Trenner-Views, wenn die Zeile selbst zeichnen kann") — every row of both
     * bars is a `ui/DividedRow`, and that class owns the one mechanism and the
     * EXISTING colour role of the keyboard bar.
     */
    @Test
    fun `every bar row draws its own dividers in the keyboard bar's colour`() {
        val rows = (parse(rawBarLayout) + parse(rawHeadLayout) + parse(rawActionsLayout) +
            parse(polishedBarLayout) + parse(shareLayout))
            .filter { it.name == DIVIDED_ROW }
        assertWithMessage(
            "every bar row of the two bars and the share pair must be a DividedRow:\n" +
                rows.map { it.attributes["android:id"] }
        ).that(rows.map { it.attributes["android:id"] }).containsExactly(
            null,
            "@+id/raw_bar_head",
            "@+id/raw_bar_actions",
            null,
            null,
        ).inOrder()

        // #291 (Q7): the ONE deliberate exception — the page's bold field
        // divider `workbench_field_divider` is a View with the
        // recording_divider role. No second divider View may appear: the
        // bar ROWS keep drawing their strokes through DividedRow (the IME
        // bar's own 1-dp views are not scanned here).
        val dividerViews = allWorkbenchLayouts().filter { element ->
            element.name == "View" &&
                element.attributes["android:background"] == "@color/recording_divider"
        }
        assertWithMessage(
            "the only divider VIEW may be workbench_field_divider — the row draws its " +
                "strokes (the IME bar's own 1-dp views are not scanned here):\n" +
                dividerViews.joinToString("\n") { "line ${it.line} ${it.name} " + it.attributes["android:id"] }
        ).that(dividerViews.map { it.attributes["android:id"] })
            .containsExactly("@+id/workbench_field_divider")

        val source = File(
            moduleDir(),
            "src/main/java/com/georgernstgraf/polishedrecognition/ui/DividedRow.kt",
        )
        assertWithMessage("ui/DividedRow.kt is missing — the rows lost their drawing")
            .that(source.isFile).isTrue()
        val text = source.readText()
        assertWithMessage("DividedRow must draw in dispatchDraw, not with child views")
            .that(text).contains("dispatchDraw")
        assertWithMessage(
            "DividedRow must reuse the keyboard bar's divider role, never a new colour"
        ).that(text).contains("R.color.recording_divider")
    }

    /**
     * #291 (icon check, automated share): the remaining controls of both bars
     * are pinned by id — the Raw bar carries the access button, language, wrap
     * spinner, ✦, Copy and the share pair; the Polished bar Trash, Promote,
     * Copy and the share pair. The seam bar's duplicates are gone.
     */
    @Test
    fun `the two bars carry exactly the remaining control ids`() {
        val rawIds = (parse(rawBarLayout) + parse(rawHeadLayout) + parse(rawActionsLayout))
            .mapNotNull { it.attributes["android:id"] }
            .filter { it != "@+id/raw_bar_share" }
        assertWithMessage("the Raw bar's controls (#291):\n$rawIds")
            .that(rawIds).containsExactly(
                "@+id/raw_bar_head",
                "@+id/raw_bar_toggle",
                "@+id/raw_bar_language",
                "@+id/raw_bar_wrap",
                "@+id/raw_bar_actions",
                "@+id/raw_bar_polish",
                "@+id/raw_bar_copy",
            ).inOrder()

        val polishedIds = parse(polishedBarLayout).mapNotNull { it.attributes["android:id"] }
        assertWithMessage("the Polished bar's controls (#291):\n$polishedIds")
            .that(polishedIds).containsExactly(
                "@+id/polished_bar_trash",
                "@+id/polished_bar_promote",
                "@+id/polished_bar_copy",
                "@+id/polished_bar_share",
            ).inOrder()

        // Exactly two bar includes remain on the page: raw_bar_top and
        // polished_bar_bottom.
        val barIncludes = parse(layout)
            .filter { it.name == "include" }
            .mapNotNull { it.attributes["android:id"] }
            .filter { it.endsWith("_bar_top") || it.endsWith("_bar_bottom") }
        assertWithMessage("the page must show exactly two bars (#291)")
            .that(barIncludes).containsExactly(
                "@+id/raw_bar_top",
                "@+id/polished_bar_bottom",
            ).inOrder()
    }

    private companion object {
        /** The row class that draws the fine strokes (#265). */
        const val DIVIDED_ROW = "com.georgernstgraf.polishedrecognition.ui.DividedRow"
    }
}
