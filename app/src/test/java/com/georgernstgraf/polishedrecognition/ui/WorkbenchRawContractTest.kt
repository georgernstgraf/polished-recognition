package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.view.WindowInsets
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.isVisible
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.service.MaxHeightScrollView
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * #244/#267/#270: the Workbench RAW field's state contract, on the real
 * screen.
 *
 * - **Collapsed (#244, cap #270):** the capped scroller shows the greyed,
 *   read-only PREVIEW TextView (never the EditText, never focused) — capped
 *   at SEVEN wrapped layout lines ([WorkbenchPreviewPolicy], the same rule
 *   the Polished preview follows), scrollable inside, its scroll position
 *   held for the page visit and forgotten only on a page change. The
 *   editable field is never the stand-in any more.
 * - **Expanded (#267, epic #249 rule 8):** the field lies DIRECTLY in the
 *   section and is as tall as its text — no cap, no inner scroller. The PAGE
 *   carries the growth.
 * - **Caret (#267, rule 9):** the page keeps the caret line between the
 *   sticking bars; a caret that already lies between them moves nothing. The
 *   page still REFUSES every bring-into-view request ([StableScrollView]) —
 *   the caret policy is the one deliberate scroller, not a request.
 */
@RunWith(RobolectricTestRunner::class)
// A real phone's screen: the contract below needs a device-sized display to
// be observable (the Robolectric default is 320x470 px).
@Config(qualifiers = "w412dp-h892dp")
class WorkbenchRawContractTest {

    private val context get() = RuntimeEnvironment.getApplication() as PolishedRecognitionApp

    /** The synthetic keyboard inset for the IME-switch test (review N1). */
    private val IME_PX = 200

    @Before
    fun setUp() {
        context.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        File(context.filesDir, FragmentJournal.DIR_NAME).deleteRecursively()
        context.recoveryCoordinator.recordReplayFailures = false
        context.backgroundRecoveryStarted = true
    }

    private fun seed(vararg texts: String): DictationStore {
        val store = DictationStore(context, fifoSize = { 10 })
        texts.forEach { store.append(it) }
        return store
    }

    private fun launch(): WorkbenchActivity {
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        return controller.setup().get().also { idle() }
    }

    private fun idle() =
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

    private fun WorkbenchActivity.click(id: Int) = findViewById<View>(id).performClick()

    private fun WorkbenchActivity.raw() =
        findViewById<android.widget.EditText>(R.id.workbench_raw)

    private fun WorkbenchActivity.rawPreviewScroll() =
        findViewById<MaxHeightScrollView>(R.id.workbench_raw_preview_scroll)

    private fun WorkbenchActivity.scroll() =
        findViewById<ScrollView>(R.id.workbench_scroll)

    /**
     * #256: the caption row is gone — the access button that heads the Raw
     * bar (above the field) is the field's one switch.
     */
    private fun WorkbenchActivity.toggleRaw() =
        findViewById<View>(R.id.raw_bar_top).findViewById<View>(R.id.raw_bar_toggle).performClick()

    /**
     * #288 (owner decision Q1): the Polished field has no access button — it
     * opens on a tap on its preview and closes on a tap on its own text.
     */
    private fun WorkbenchActivity.togglePolished() =
        findViewById<View>(R.id.workbench_polished_preview).performClick()

    private fun WorkbenchActivity.rawPreview() =
        findViewById<android.widget.TextView>(R.id.workbench_raw_preview)

    private fun WorkbenchActivity.polishedPreview() =
        findViewById<android.widget.TextView>(R.id.workbench_polished_preview)

    private fun WorkbenchActivity.polishedPreviewScroll() =
        findViewById<MaxHeightScrollView>(R.id.workbench_polished_preview_scroll)

    private fun WorkbenchActivity.polished() =
        findViewById<android.widget.TextView>(R.id.workbench_polished)

    private fun WorkbenchActivity.content() =
        findViewById<View>(R.id.workbench_content)

    /** The layout pass a real window would run after a structural change. */
    private fun WorkbenchActivity.relayout() {
        val root = findViewById<View>(R.id.workbench_root)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(root.left, root.top, root.right, root.bottom)
        idle()
    }

    /** ◀/▶ enter the ring at the newest dictation (one stored entry is enough). */
    private fun WorkbenchActivity.showNewest() {
        click(R.id.workbench_next)
    }

    private fun longText(lines: Int): String =
        List(lines) { "Zeile $it des diktierten Textes" }.joinToString("\n")

    /**
     * #267: the y of [view] in PAGE coordinates — the space `scrollTo` moves.
     * `workbench_content` is the ScrollView's only child at y = 0, so the sum of
     * the `top`s up to (excluding) the scroll is that coordinate. #288: this is
     * also the position the sticky ranges are derived from.
     */
    private fun pageTop(view: View): Int {
        var top = 0
        var current: View? = view
        while (current != null && current.id != R.id.workbench_scroll) {
            top += current.top
            current = current.parent as? View
        }
        return top
    }

    /** The caret line's top and bottom in page coordinates. */
    private fun caretBand(activity: WorkbenchActivity): Pair<Int, Int> {
        val raw = activity.raw()
        val layout = raw.layout
        assertThat(layout).isNotNull()
        val end = raw.selectionEnd.coerceIn(0, raw.text.length)
        val line = layout!!.getLineForOffset(end)
        val fieldTop = pageTop(raw)
        return Pair(
            fieldTop + layout.getLineTop(line) + raw.paddingTop,
            fieldTop + layout.getLineBottom(line) + raw.paddingTop,
        )
    }

    // ------------------------------------------- #302: the preview caps

    private fun WorkbenchActivity.dividerBlockPx(): Int {
        val divider = findViewById<View>(R.id.workbench_field_divider)
        val lp = divider.layoutParams as? android.view.ViewGroup.MarginLayoutParams
        return divider.height + (lp?.topMargin ?: 0) + (lp?.bottomMargin ?: 0)
    }

    private fun TextView.sevenLineBase(): Int =
        7 * lineHeight + paddingTop + paddingBottom

    /**
     * #302 Q5: both collapsed — the two previews grow equally from the
     * seven-line floor, sharing the free space down to the window bottom.
     * The expectation is recomputed here INDEPENDENTLY from the real geometry
     * (PAGE coordinates, the divider block, the content inset).
     */
    @Test
    fun `both collapsed previews share the free space equally from the seven-line floor`() {
        val store = seed("filler", longText(120))
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        idle()
        activity.relayout()

        val scroll = activity.scroll()
        val content = activity.content()
        val rawScroll = activity.rawPreviewScroll()
        val polishedScroll = activity.polishedPreviewScroll()
        val rawPreview = activity.rawPreview()
        val polishedPreview = activity.polishedPreview()

        val baseRaw = rawPreview.sevenLineBase()
        val basePolished = polishedPreview.sevenLineBase()
        val free = scroll.height - content.paddingBottom - pageTop(rawScroll) -
            activity.dividerBlockPx()
        val extra = free - baseRaw - basePolished
        assertThat(extra).isGreaterThan(0)

        val expectedRaw = baseRaw + extra - extra / 2
        val expectedPolished = basePolished + extra / 2
        assertThat(rawScroll.maxHeightPx).isEqualTo(expectedRaw)
        assertThat(polishedScroll.maxHeightPx).isEqualTo(expectedPolished)
        assertThat(rawScroll.maxHeightPx + polishedScroll.maxHeightPx).isEqualTo(free)
        assertThat(rawScroll.maxHeightPx - polishedScroll.maxHeightPx)
            .isIn(listOf(0, expectedRaw - expectedPolished))
        assertThat(rawScroll.maxHeightPx).isAtLeast(baseRaw)
        assertThat(polishedScroll.maxHeightPx).isAtLeast(basePolished)
        // The clippers really hit the caps (both texts are longer).
        assertThat(rawScroll.measuredHeight).isEqualTo(rawScroll.maxHeightPx)
        assertThat(polishedScroll.measuredHeight).isEqualTo(polishedScroll.maxHeightPx)
    }

    /**
     * #302 Q5: a short text is authoritative — its field stops at its natural
     * height and the free remainder falls to the other field.
     */
    @Test
    fun `a short polished text leaves the rest of the space to the raw preview`() {
        val store = seed("filler", longText(120))
        store.updatePolished(store.loadAll().last().id, "kurz")
        val activity = launch()
        activity.showNewest()
        idle()
        activity.relayout()

        val rawScroll = activity.rawPreviewScroll()
        val polishedScroll = activity.polishedPreviewScroll()
        val baseRaw = activity.rawPreview().sevenLineBase()
        val basePolished = activity.polishedPreview().sevenLineBase()

        assertThat(polishedScroll.maxHeightPx).isAtLeast(basePolished)
        assertThat(rawScroll.maxHeightPx).isGreaterThan(baseRaw)
        assertThat(polishedScroll.maxHeightPx + rawScroll.maxHeightPx)
            .isAtMost(
                activity.scroll().height - activity.content().paddingBottom -
                    pageTop(rawScroll) - activity.dividerBlockPx()
            )
        // The short field's own cap never exceeds its seven-line floor + its
        // natural height (it cannot absorb more than its text).
        assertThat(polishedScroll.maxHeightPx)
            .isEqualTo(maxOf(basePolished, activity.polishedPreview().height))
    }

    /**
     * #302 Q5: a small landscape window keeps the seven-line floor for BOTH
     * previews (the old two-line floor is gone) and the page scrolls.
     */
    @Test
    @Config(qualifiers = "w892dp-h420dp")
    fun `a small window keeps seven visible lines per preview and scrolls the page`() {
        val store = seed("filler", longText(60))
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        idle()
        activity.relayout()

        val baseRaw = activity.rawPreview().sevenLineBase()
        val basePolished = activity.polishedPreview().sevenLineBase()
        assertThat(activity.rawPreviewScroll().maxHeightPx).isEqualTo(baseRaw)
        assertThat(activity.polishedPreviewScroll().maxHeightPx).isEqualTo(basePolished)
        assertThat(activity.rawPreviewScroll().maxHeightPx).isGreaterThan(0)
        assertThat(activity.polishedPreviewScroll().maxHeightPx).isGreaterThan(0)
        assertThat(activity.content().height).isGreaterThan(activity.scroll().height)
    }

    /**
     * #302 Q5: Raw expanded — the expanded field is uncapped (the page
     * scrolls) and the collapsed Polished preview takes the rest from its
     * top edge to the window bottom (minus the content inset), at least seven
     * lines.
     */
    @Test
    fun `an open raw field gives the polished preview the rest to the window bottom`() {
        val store = seed("filler", longText(60))
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        idle()
        activity.relayout()
        activity.toggleRaw()
        activity.relayout()

        val scroll = activity.scroll()
        val content = activity.content()
        val basePolished = activity.polishedPreview().sevenLineBase()
        val expected = maxOf(
            basePolished,
            scroll.height - content.paddingBottom - pageTop(activity.polishedPreviewScroll())
        )
        assertThat(activity.polishedPreviewScroll().maxHeightPx).isEqualTo(expected)
        assertThat(activity.rawPreviewScroll().maxHeightPx)
            .isEqualTo(activity.rawPreview().sevenLineBase())
        assertThat(activity.polishedPreviewScroll().maxHeightPx).isGreaterThan(0)
    }

    /**
     * #302 Q5 / N10: Polished expanded — the collapsed Raw preview takes the
     * rest above the open field, computed from the Raw preview's TOP edge and
     * the open field's HEIGHT (never its PAGE position). A second layout pass
     * reproduces the same cap — fixed point.
     */
    @Test
    fun `an open polished field gives the raw preview the rest above it - fixed point`() {
        val store = seed("filler", longText(60))
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        idle()
        activity.relayout()
        activity.togglePolished()
        activity.relayout()

        val scroll = activity.scroll()
        val content = activity.content()
        val rawScroll = activity.rawPreviewScroll()
        val polishedField = activity.polished()
        val baseRaw = activity.rawPreview().sevenLineBase()
        val expected = maxOf(
            baseRaw,
            scroll.height - content.paddingBottom - pageTop(rawScroll) -
                activity.dividerBlockPx() - polishedField.height
        )
        val first = rawScroll.maxHeightPx
        assertThat(first).isEqualTo(expected)
        assertThat(first).isAtLeast(baseRaw)

        // Feed the freshly laid-out page back in: the Raw cap moved the open
        // field down, yet the cap must stay identical.
        activity.relayout()
        assertThat(rawScroll.maxHeightPx).isEqualTo(first)
        assertThat(activity.polishedPreviewScroll().maxHeightPx)
            .isEqualTo(activity.polishedPreview().sevenLineBase())
    }

    // ------------------------------------------------ #267: the open field

    @Test
    fun `an expanded raw area is uncapped - it is as tall as its text`() {
        seed("filler", longText(200))
        val activity = launch()
        activity.showNewest()
        // #270 finding 13: the entry rests collapsed — an OWNER action opens
        // the field; that is the state under test here.
        activity.toggleRaw()
        val raw = activity.raw()
        idle()

        // Editable — the state an owner action leaves it in (#270 finding 13:
        // the entry contract no longer opens it; the toggle is the opener).
        assertThat(raw.isEnabled).isTrue()
        assertThat(raw.isFocusable).isTrue()
        assertThat(raw.isShown).isTrue()
        // #267/#288: the field lies DIRECTLY on the page (its parent is the
        // scrolled content since the section containers fell) — the #239 inner
        // scroller is gone, so no cap can be applied to it any more.
        assertThat(raw.parent)
            .isSameInstanceAs(activity.findViewById<View>(R.id.workbench_content))
        // "As tall as its text": the measured height is the whole text block
        // plus the field's own paddings — NOT a cap and NOT an inner viewport.
        val layout = raw.layout
        assertThat(layout).isNotNull()
        assertThat(raw.measuredHeight)
            .isEqualTo(layout!!.height + raw.paddingTop + raw.paddingBottom)
        // The PAGE carries that height: the scrolled content is taller than
        // the window, so the page is the one that scrolls.
        val content = activity.findViewById<View>(R.id.workbench_content)
        assertThat(content.height).isGreaterThan(activity.scroll().height)
        // The two bars (Raw top, the Polished bottom bar) and the divider are
        // laid out on the page — no fullscreen editor. #266/#291: the bars PIN
        // to the window's edges while their field's DERIVED range is on screen
        // (see WorkbenchStickyBarsTest), so a positive measured height is the
        // contract, not a document position under the root.
        assertThat(
            activity.findViewById<View>(R.id.raw_bar_top)
                .findViewById<View>(R.id.raw_bar_polish).isVisible
        ).isTrue()
        assertThat(activity.findViewById<View>(R.id.workbench_field_divider).isVisible).isTrue()
        assertThat(activity.findViewById<View>(R.id.raw_bar_top).height).isGreaterThan(0)
        assertThat(activity.findViewById<View>(R.id.workbench_field_divider).height)
            .isGreaterThan(0)
        assertThat(activity.resources.getIdentifier("polished_bar_bottom", "id", activity.packageName)).isEqualTo(0)
    }

    // ------------------------------- #244 (review N1): independent arithmetic

    // ------------------------------- #270 (finding 11): the scroll position

    /**
     * #270: the collapsed preview keeps its scroll position across the
     * layout churn of a visit — collapsing and reopening the field moves
     * nothing (the #244 `scrollTo(0, 0)` on collapse is retired).
     */
    @Test
    fun `collapsing and reopening the field keeps the preview scroll position`() {
        seed("filler", longText(60))
        val activity = launch()
        activity.showNewest()
        val previewScroll = activity.rawPreviewScroll()
        idle()

        previewScroll.scrollTo(0, 150)
        assertThat(previewScroll.scrollY).isEqualTo(150)

        activity.toggleRaw() // expand
        activity.toggleRaw() // collapse again
        idle()

        assertThat(previewScroll.scrollY).isEqualTo(150)
    }

    /**
     * #270: a PAGE change is the one moment the positions are forgotten —
     * both previews start a fresh visit at the head.
     */
    @Test
    fun `a page change forgets both previews' scroll positions`() {
        seed("filler", longText(60))
        val store = DictationStore(context, fifoSize = { 10 })
        store.updatePolished(store.loadAll().last().id, longText(60))
        val activity = launch()
        activity.showNewest()
        idle()
        val rawScroll = activity.rawPreviewScroll()
        val polishedScroll = activity.polishedPreviewScroll()
        rawScroll.scrollTo(0, 150)
        polishedScroll.scrollTo(0, 150)
        assertThat(rawScroll.scrollY).isEqualTo(150)
        assertThat(polishedScroll.scrollY).isEqualTo(150)

        // ▶ wraps to another stored page — a page change for both fields.
        activity.findViewById<View>(R.id.workbench_next).performClick()
        idle()

        assertThat(rawScroll.scrollY).isEqualTo(0)
        assertThat(polishedScroll.scrollY).isEqualTo(0)
    }

    // ------------------------------- #303: the preview scrollbars

    /**
     * #303: both collapsed → both preview scrollers show their bar; exactly
     * one field open → the collapsed preview's bar is switched off (the page
     * scroll owns the gesture); collapsing again brings both bars back.
     */
    @Test
    fun `the preview scrollbars are enabled only while both fields are collapsed`() {
        seed("filler", longText(60))
        val store = DictationStore(context, fifoSize = { 10 })
        store.updatePolished(store.loadAll().last().id, longText(60))
        val activity = launch()
        activity.showNewest()
        idle()
        val rawBar = activity.rawPreviewScroll()
        val polishedBar = activity.polishedPreviewScroll()

        assertThat(rawBar.isVerticalScrollBarEnabled).isTrue()
        assertThat(polishedBar.isVerticalScrollBarEnabled).isTrue()

        activity.toggleRaw() // Raw open, Polished collapsed
        assertThat(polishedBar.isVerticalScrollBarEnabled).isFalse()
        activity.toggleRaw() // both collapsed again
        assertThat(rawBar.isVerticalScrollBarEnabled).isTrue()
        assertThat(polishedBar.isVerticalScrollBarEnabled).isTrue()

        activity.togglePolished() // Polished open, Raw collapsed
        assertThat(rawBar.isVerticalScrollBarEnabled).isFalse()
        activity.findViewById<View>(R.id.workbench_polished).performClick() // close
        assertThat(rawBar.isVerticalScrollBarEnabled).isTrue()
        assertThat(polishedBar.isVerticalScrollBarEnabled).isTrue()
    }

    // ------------------------------------------- #267: the caret on the page

    @Test
    fun `during a dictation the page keeps the caret between the bars`() {
        // A long polished text makes the page taller than the window, so the
        // root really has a scroll range to move in.
        seed("filler", "raw text")
        val store = DictationStore(context, fifoSize = { 10 })
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        idle()
        val root = activity.scroll()
        root.scrollTo(0, 0)
        assertThat(root.scrollY).isEqualTo(0)

        activity.onRecordingStarted()
        val raw = activity.raw()
        raw.setText(longText(400))
        // where the IME leaves the caret after the insertion (D10)
        raw.setSelection(raw.text.length)
        idle()
        activity.scrollRawToCaretForTest()
        idle()

        val windowHeight = root.height
        assertThat(windowHeight).isGreaterThan(0)
        val (caretTop, caretBottom) = caretBand(activity)
        // The PAGE moved with the dictation and the caret line now lies where
        // the user can see it — inside the window the bars leave free (the
        // exact band arithmetic is pinned by WorkbenchCaretPolicyTest).
        assertThat(root.scrollY).isGreaterThan(0)
        assertThat(caretTop).isAtLeast(root.scrollY)
        assertThat(caretBottom).isAtMost(root.scrollY + windowHeight)
    }

    @Test
    fun `a caret that already lies between the bars leaves the page still`() {
        seed("filler", longText(200))
        val activity = launch()
        activity.showNewest()
        // #270 finding 13: the entry rests collapsed — the caret policy tests
        // the OPEN field, so an owner action opens it first.
        activity.toggleRaw()
        idle()
        val raw = activity.raw()
        val root = activity.scroll()

        // Position the page at the text end, then move the caret a few lines
        // UP inside what is visible: the free band already covers it, so the
        // page must not move at all.
        raw.setSelection(0)
        activity.scrollRawToCaretForTest()
        raw.setSelection(raw.text.length)
        activity.scrollRawToCaretForTest()
        idle()
        val pinned = root.scrollY
        assertThat(pinned).isGreaterThan(0)

        val layout = raw.layout!!
        val lastLine = layout.getLineForOffset(raw.text.length)
        val upperOffset = layout.getLineStart((lastLine - 2).coerceAtLeast(0))
        raw.setSelection(upperOffset)
        activity.scrollRawToCaretForTest()
        idle()

        assertThat(root.scrollY).isEqualTo(pinned)
    }

    @Test
    fun `the page refuses auto-scroll requests - only the caret policy scrolls it`() {
        seed("filler", longText(120))
        val activity = launch()
        activity.showNewest()
        idle()

        val root = activity.findViewById<View>(R.id.workbench_scroll) as StableScrollView
        val before = root.scrollY
        val rectangle = android.graphics.Rect(0, 0, 10, 10_000)
        assertThat(
            root.requestChildRectangleOnScreen(root.getChildAt(0), rectangle, false)
        ).isFalse()
        // A request moves nothing: the page's one deliberate scroller is the
        // caret policy (#267), never a bring-into-view request (#240).
        assertThat(root.scrollY).isEqualTo(before)
    }
}
