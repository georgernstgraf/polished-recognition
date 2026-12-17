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
     * #250/#291/#295: the Raw bar is ONE definition, included ONCE from
     * [layout] — the outer masking bar with the ONE pill `raw_bar_one_pill`
     * (`ui/FlexRow`) and its flat children. The #288 two-row modules
     * (`raw_bar_head`/`raw_bar_actions`) are deleted.
     */
    private val rawBarLayout: File = File(moduleDir(), "src/main/res/layout/workbench_bar_raw.xml")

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
        parse(layout) + parse(rawBarLayout) + parse(polishedBarLayout) + parse(toggleLayout) +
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
        // #295: the outer bar is a FrameLayout masking in `@color/surface`;
        // inside it sits ONE pill `raw_bar_one_pill` (ui/FlexRow, wrap=true).
        val rawRoot = parse(rawBarLayout).first()
        assertWithMessage("the Raw bar's outer root must be a FrameLayout (#295)")
            .that(rawRoot.name).isEqualTo("FrameLayout")
        assertWithMessage("the outer bar carries the page-colour mask (#295 Q1)")
            .that(rawRoot.attributes["android:background"]).isEqualTo("@color/surface")
        assertWithMessage("the Raw bar keeps its 8dp/4dp padding")
            .that(rawRoot.attributes["android:paddingStart"]).isEqualTo("8dp")
        assertWithMessage("the Raw bar keeps its 8dp/4dp padding")
            .that(rawRoot.attributes["android:paddingEnd"]).isEqualTo("4dp")
        val rawBar = childrenOfRoot(rawBarLayout)
        assertWithMessage("the Raw bar must carry exactly ONE pill:\n$rawBar")
            .that(rawBar).containsExactly("raw_bar_one_pill").inOrder()

        val rawPill = parse(rawBarLayout).first {
            it.attributes["android:id"] == "@+id/raw_bar_one_pill"
        }
        assertWithMessage("raw_bar_one_pill must be a ui/FlexRow (#295)")
            .that(rawPill.name).isEqualTo(FLEX_ROW)
        assertWithMessage("the Raw pill wraps its children (#295)")
            .that(rawPill.attributes["app:flexWrap"]).isEqualTo("true")
        val rawPillChildren = childrenOf("raw_bar_one_pill", rawBarLayout)
        assertWithMessage(
            "the Raw pill's flat children in sketch order:\n$rawPillChildren"
        ).that(rawPillChildren).containsExactly(
            "raw_bar_toggle",
            "raw_bar_language",
            "raw_bar_wrap",
            "raw_bar_trash",
            "raw_bar_copy",
            "raw_bar_polish",
            "bar_share_pick",
            "bar_share_direct",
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

        // #264/#295: the Polished bar still includes the ONE share pair
        // module; the Raw pill carries the two buttons flat (sketch siblings).
        val shareIncludes = parse(polishedBarLayout).filter {
            it.name == "include" &&
                it.attributes["layout"] == "@layout/workbench_bar_share"
        }
        assertWithMessage(
            "the Polished bar must include the ONE share pair module (#264):\n" +
                shareIncludes.map { it.attributes["android:id"] }
        ).that(shareIncludes).hasSize(1)
        val rawShareIncludes = parse(rawBarLayout).filter {
            it.name == "include" &&
                it.attributes["layout"] == "@layout/workbench_bar_share"
        }
        assertWithMessage("the Raw pill carries the share pair as flat siblings (#295)")
            .that(rawShareIncludes).isEmpty()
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
     * #244/#250/#251/#264/#270/#295: the share PAIR sits on every field bar —
     * the glyph that opens the picker (always, in the bar's tint) and the slot
     * beside it that sends straight to the remembered app (the #270 dummy
     * until the first choice, then the logo, untinted, sitting DIRECTLY on the
     * bar — #270-revised deleted the chip). #295: the Polished bar includes
     * the ONE module `workbench_bar_share.xml`; the Raw pill carries the two
     * buttons as flat siblings (checked in the Raw-pill test).
     */
    @Test
    fun `every field bar carries the share pair`() {
        val includes = parse(polishedBarLayout).filter {
            it.attributes["android:id"] == "@+id/polished_bar_share"
        }
        assertWithMessage(
            "the Polished bar's share include is missing — the scan is vacuous"
        ).that(includes.map { it.attributes["android:id"] }).hasSize(1)
        val violations = mutableListOf<String>()
        for (include in includes) {
            if (include.name != "include" ||
                include.attributes["layout"] != "@layout/workbench_bar_share"
            ) {
                violations += "line ${include.line} ${include.attributes["android:id"]}: " +
                    "not the shared workbench_bar_share module"
            }
        }
        // The Raw bar instead has both buttons flat — exactly once each.
        for (id in listOf("@+id/bar_share_pick", "@+id/bar_share_direct")) {
            val matches = parse(rawBarLayout).filter { it.attributes["android:id"] == id }
            if (matches.size != 1) {
                violations += "workbench_bar_raw.xml must declare $id once (found ${matches.size})"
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
     * #295: both bars lose the green pill — no border, no radius, no
     * `accent_pill`. Each bar root carries the opaque PAGE colour
     * `@color/surface` as its sticky masking ground (Q1), so scrolled text
     * cannot shine through.
     */
    @Test
    fun `both bars wear the page colour and the accent pill is deleted`() {
        val polishedRoot = parse(polishedBarLayout).first()
        assertWithMessage("the Polished bar's root must be a ui/FlexRow (#295)")
            .that(polishedRoot.name).isEqualTo(FLEX_ROW)
        assertWithMessage("the bar must grow with its row")
            .that(polishedRoot.attributes["android:layout_height"]).isEqualTo("wrap_content")
        assertWithMessage("the bar must span the page")
            .that(polishedRoot.attributes["android:layout_width"]).isEqualTo("match_parent")
        assertWithMessage("the Polished bar masks in the page colour (#295 Q1)")
            .that(polishedRoot.attributes["android:background"]).isEqualTo("@color/surface")
        assertWithMessage("the Polished bar has no accent pill any more (#295)")
            .that(polishedRoot.attributes["android:background"])
            .isNotEqualTo("@drawable/accent_pill")
        assertWithMessage("the definition's root carries no id — the copies are named at the includes")
            .that(polishedRoot.attributes).doesNotContainKey("android:id")

        val rawRoot = parse(rawBarLayout).first()
        assertWithMessage("the Raw bar masks in the page colour (#295 Q1)")
            .that(rawRoot.attributes["android:background"]).isEqualTo("@color/surface")

        val pill = File(moduleDir(), "src/main/res/drawable/accent_pill.xml")
        assertWithMessage("accent_pill.xml must be deleted with the green pill (#295)")
            .that(pill.isFile).isFalse()
        val accentRefs = (parse(rawBarLayout) + parse(polishedBarLayout))
            .filter { it.attributes.values.any { value -> value.contains("accent_pill") } }
        assertWithMessage("no bar layout may reference the deleted accent_pill (#295)")
            .that(accentRefs).isEmpty()
    }

    /**
     * #253: the access button is ONE module (`workbench_field_toggle.xml`),
     * included as the FIRST child of the Raw bar's head row — epic #249 rule 5,
     * "Chevron zuerst, dann Feld-Icon" (the `[> SPR]` / `[> DIA]` legend of the
     * owner's sketch): a 48-dp clickable target, the 16-dp chevron and the
     * 26-dp field icon 2 dp apart, and NO colour of its own — the tint is
     * adopted per bar in `ui/FieldToggle` (every bar pins the same
     * `?android:attr/textColorPrimary` since #295, but the adoption rule is what keeps this
     * file colour-free).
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
            "@+id/raw_bar_trash",
            "@+id/raw_bar_copy",
            "@+id/raw_bar_polish",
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
        if (language.attributes["android:textColor"] != "?android:attr/textColorPrimary" ||
            language.attributes["android:textColorHint"] != "?android:attr/textColorPrimary"
        ) {
            violations += "line ${language.line} raw_bar_language: textColor/textColorHint must " +
                "be the theme text role ?android:attr/textColorPrimary (#295)"
        }
        val weighted = elements.filter {
            (it.attributes["android:layout_weight"]?.toFloatOrNull() ?: 0f) > 0f
        }.map { "line ${it.line} ${it.attributes["android:id"]}" }
        if (weighted.isNotEmpty()) {
            violations += "the Raw pill carries no weights any more (#295): $weighted"
        }
        assertWithMessage("the flat Raw pill is not as specified:\n" +
            violations.joinToString("\n")).that(violations).isEmpty()

        val trash = elements.first { it.attributes["android:id"] == "@+id/raw_bar_trash" }
        assertWithMessage("raw_bar_trash carries the outline trash (#295)")
            .that(trash.attributes["android:src"]).isEqualTo("@drawable/ic_delete_outline")
        assertWithMessage("raw_bar_trash names the whole-dictation delete (#295)")
            .that(trash.attributes["android:contentDescription"])
            .isEqualTo("@string/workbench_delete_dictation")
        assertWithMessage("raw_bar_trash tooltip names the gesture too (#295)")
            .that(trash.attributes["android:tooltipText"])
            .isEqualTo("@string/workbench_delete_dictation")
        assertWithMessage("raw_bar_trash wears the theme text role (#295)")
            .that(trash.attributes["android:tint"]).isEqualTo("?android:attr/textColorPrimary")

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
     * #295 (option A): the Polished bar never wraps — one FlexRow
     * (`wrap=false`, `justify-content: space-between`), three fixed 48-dp
     * action squares and the share pair as the ONE wrap_content module.
     */
    @Test
    fun `the polished bar is a fixed square flex row with space-between`() {
        val elements = parse(polishedBarLayout)
        val root = elements.first()
        assertWithMessage("the Polished bar's root must be a ui/FlexRow (#295)")
            .that(root.name).isEqualTo(FLEX_ROW)
        assertWithMessage("the Polished bar never wraps (#295)")
            .that(root.attributes["app:flexWrap"]).isEqualTo("false")
        assertWithMessage("the Polished bar has 4dp side padding (#295)")
            .that(root.attributes["android:paddingStart"]).isEqualTo("4dp")
        assertWithMessage("the Polished bar has 4dp side padding (#295)")
            .that(root.attributes["android:paddingEnd"]).isEqualTo("4dp")

        val buttons = listOf(
            "@+id/polished_bar_trash",
            "@+id/polished_bar_promote",
            "@+id/polished_bar_copy",
        )
        val violations = mutableListOf<String>()
        for (id in buttons) {
            val button = elements.firstOrNull { it.attributes["android:id"] == id }
                ?: throw AssertionError("workbench_bar_polished.xml declares no $id")
            if (button.attributes["android:layout_width"] != "48dp" ||
                button.attributes["android:layout_height"] != "48dp"
            ) {
                violations += "line ${button.line} $id: ${button.attributes["android:layout_width"]}×" +
                    "${button.attributes["android:layout_height"]} — a fixed 48dp square (#295)"
            }
            if ((button.attributes["android:layout_weight"]?.toFloatOrNull() ?: 0f) != 0f) {
                violations += "line ${button.line} $id: carries a weight — no columns any more (#295)"
            }
        }
        assertWithMessage("the Polished buttons must be fixed squares (#295):\n" +
            violations.joinToString("\n")).that(violations).isEmpty()

        val share = elements.first { it.attributes["android:id"] == "@+id/polished_bar_share" }
        assertWithMessage("the share module keeps wrap_content (#295)")
            .that(share.attributes["android:layout_width"]).isEqualTo("wrap_content")
        assertWithMessage("the share module carries no weight (#295)")
            .that(share.attributes).doesNotContainKey("android:layout_weight")
        assertWithMessage("the bin is the FIRST child since the access button is gone (#288)")
            .that(childrenOfRoot(polishedBarLayout).first()).isEqualTo("polished_bar_trash")
    }

    /**
     * #265/#295: the strokes are DRAWN, not views (epic #249, rule 10) — the
     * bar rows are `ui/FlexRow`s, the share module's row a `ui/DividedRow`;
     * both use the ONE shared `ui/RowDividerPainter` in the EXISTING colour
     * role of the keyboard bar.
     */
    @Test
    fun `every bar row draws its own dividers in the keyboard bar's colour`() {
        val flexRows = (parse(rawBarLayout) + parse(polishedBarLayout))
            .filter { it.name == FLEX_ROW }
        assertWithMessage(
            "the two bar rows must be FlexRows: raw_bar_one_pill and the Polished root:\n" +
                flexRows.map { it.attributes["android:id"] }
        ).that(flexRows.map { it.attributes["android:id"] }).containsExactly(
            "@+id/raw_bar_one_pill",
            null,
        ).inOrder()

        val dividedRows = (parse(rawBarLayout) + parse(polishedBarLayout) + parse(shareLayout))
            .filter { it.name == DIVIDED_ROW }
        assertWithMessage(
            "the share module's row stays the one DividedRow (#264/#295):\n" +
                dividedRows.map { it.attributes["android:id"] }
        ).that(dividedRows.map { it.attributes["android:id"] }).containsExactly(null)

        // #291 (Q7): the ONE deliberate exception — the page's bold field
        // divider `workbench_field_divider` is a View with the
        // recording_divider role. No second divider View may appear: the
        // bar ROWS keep drawing their strokes (the IME bar's own 1-dp views
        // are not scanned here).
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
        val flexSource = File(
            moduleDir(),
            "src/main/java/com/georgernstgraf/polishedrecognition/ui/FlexRow.kt",
        )
        val painterSource = File(
            moduleDir(),
            "src/main/java/com/georgernstgraf/polishedrecognition/ui/RowDividerPainter.kt",
        )
        assertWithMessage("ui/DividedRow.kt is missing — the rows lost their drawing")
            .that(source.isFile).isTrue()
        assertWithMessage("ui/FlexRow.kt is missing — the bar rows lost their drawing")
            .that(flexSource.isFile).isTrue()
        assertWithMessage("ui/RowDividerPainter.kt is missing — the shared stroke painter")
            .that(painterSource.isFile).isTrue()
        assertWithMessage("FlexRow must draw in dispatchDraw, not with child views")
            .that(flexSource.readText()).contains("dispatchDraw")
        assertWithMessage("DividedRow must draw in dispatchDraw, not with child views")
            .that(source.readText()).contains("dispatchDraw")
        assertWithMessage(
            "RowDividerPainter must reuse the keyboard bar's divider role, never a new colour"
        ).that(painterSource.readText()).contains("R.color.recording_divider")
        assertWithMessage("DividedRow must share the one painter (#295)")
            .that(source.readText()).contains("RowDividerPainter")
        assertWithMessage("FlexRow must share the one painter (#295)")
            .that(flexSource.readText()).contains("RowDividerPainter")
    }

    /**
     * #291/#295: the controls of both bars are pinned by id — the Raw pill
     * carries the access button, language, wrap spinner, delete-whole-
     * dictation, Copy, Polish and the flat share pair; the Polished bar Trash,
     * Promote, Copy and the share module.
     */
    @Test
    fun `the two bars carry exactly the remaining control ids`() {
        val rawIds = parse(rawBarLayout).mapNotNull { it.attributes["android:id"] }
        assertWithMessage("the Raw pill's controls (#291/#295):\n$rawIds")
            .that(rawIds).containsExactly(
                "@+id/raw_bar_one_pill",
                "@+id/raw_bar_toggle",
                "@+id/raw_bar_language",
                "@+id/raw_bar_wrap",
                "@+id/raw_bar_trash",
                "@+id/raw_bar_copy",
                "@+id/raw_bar_polish",
                "@+id/bar_share_pick",
                "@+id/bar_share_direct",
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

        /** The #295 flex row class of the two bars. */
        const val FLEX_ROW = "com.georgernstgraf.polishedrecognition.ui.FlexRow"
    }
}
