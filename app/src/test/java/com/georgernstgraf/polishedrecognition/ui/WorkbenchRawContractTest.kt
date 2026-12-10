package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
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
 * #244/#267: the Workbench RAW field's state contract, on the real screen.
 *
 * - **Collapsed (#244):** the capped scroller shows the greyed, read-only
 *   PREVIEW TextView (never the EditText, never focused) — capped at HALF of
 *   the visible window's remaining space while Polished carries text, at the
 *   FULL remaining height when it does not. The editable field is never the
 *   stand-in any more.
 * - **Expanded (#267, epic #249 rule 8):** the field lies DIRECTLY in the
 *   section and is as tall as its text — no cap, no inner scroller. The PAGE
 *   carries the growth.
 * - **Caret (#267, rule 9):** the page keeps the caret line between the
 *   sticking bars; a caret that already lies between them moves nothing. The
 *   page still REFUSES every bring-into-view request ([StableScrollView]) —
 *   the caret policy is the one deliberate scroller, not a request.
 */
@RunWith(RobolectricTestRunner::class)
// A real phone's screen: the Robolectric default (320x470 px) is SMALLER than
// the page's fixed rows, where the preview cap correctly collapses to zero
// (ImeTranscriptHeightPolicyTest pins that edge) — the contract below needs a
// device-sized display to be observable.
@Config(qualifiers = "w412dp-h892dp")
class WorkbenchRawContractTest {

    private val context get() = RuntimeEnvironment.getApplication() as PolishedRecognitionApp

    /** The synthetic probe row's height in px (review N1). */
    private val PROBE_ROW_PX = 100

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

    private fun WorkbenchActivity.rawPreview() =
        findViewById<android.widget.TextView>(R.id.workbench_raw_preview)

    private fun WorkbenchActivity.polished() =
        findViewById<android.widget.TextView>(R.id.workbench_polished)

    /** ◀/▶ enter the ring at the newest dictation (one stored entry is enough). */
    private fun WorkbenchActivity.showNewest() {
        click(R.id.workbench_next)
    }

    private fun longText(lines: Int): String =
        List(lines) { "Zeile $it des diktierten Textes" }.joinToString("\n")

    /**
     * #267: the y of [view] in PAGE coordinates — the space `scrollTo` moves.
     * The sections are direct children of `workbench_content`, the ScrollView's
     * only child at y = 0.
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

    // ------------------------------------------------- #244: collapsed preview

    @Test
    fun `a collapsed raw area shows the greyed preview capped at half the visible height`() {
        val store = seed("filler", longText(30))
        store.updatePolished(store.loadAll().last().id, "polished text")
        val activity = launch()
        activity.showNewest()
        val raw = activity.raw()
        val previewScroll = activity.rawPreviewScroll()

        activity.toggleRaw()
        idle()

        // The collapsed state is the PREVIEW area — visible, scrollable, and
        // the EditText itself is gone and out of reach for focus and the IME.
        assertThat(previewScroll.isVisible).isTrue()
        assertThat(activity.rawPreview().isVisible).isTrue()
        assertThat(raw.isShown).isFalse()
        assertThat(raw.isEnabled).isFalse()
        assertThat(raw.isFocusable).isFalse()
        assertThat(raw.isFocusableInTouchMode).isFalse()
        assertThat(raw.isCursorVisible).isFalse()
        // The cap is the HALF-remaining contract with Polished present,
        // planned against the visible window height — computed INDEPENDENTLY
        // here (the test's own child sum and arithmetic, never the
        // production helpers; review N1). #266: the visible window is the
        // ScrollView's MEASURED height.
        val content = activity.findViewById<LinearLayout>(R.id.workbench_content)
        val widthPx = content.width - content.paddingLeft - content.paddingRight
        val fixedRows = independentFixedRows(
            content,
            widthPx,
            excludes = setOf(raw, previewScroll, activity.polished()),
        )
        val visibleHeight = activity.scroll().height
        val expectedCap = (visibleHeight - fixedRows) / 2
        assertThat(previewScroll.maxHeightPx).isEqualTo(expectedCap)
        assertThat(previewScroll.measuredHeight).isAtMost(expectedCap)
        // The first rows are shown, the rest is reached by scrolling inside.
        assertThat(previewScroll.scrollY).isEqualTo(0)
        assertThat(previewScroll.measuredHeight).isLessThan(activity.rawPreview().measuredHeight)
    }

    @Test
    fun `a collapsed raw area with no polished text runs down to the sticky bar`() {
        seed("filler", longText(120))
        val activity = launch()
        activity.showNewest()
        val previewScroll = activity.rawPreviewScroll()

        activity.toggleRaw()
        idle()

        // Polished is empty: the preview may use the FULL remaining height
        // (the owner: "die Vorschau darf bis nach unten laufen") — more than
        // the half it gets while a polished text exists. Independent
        // arithmetic again (review N1), against the MEASURED scroll window.
        val content = activity.findViewById<LinearLayout>(R.id.workbench_content)
        val widthPx = content.width - content.paddingLeft - content.paddingRight
        val fixedRows = independentFixedRows(
            content,
            widthPx,
            excludes = setOf(activity.raw(), previewScroll),
        )
        val visibleHeight = activity.scroll().height
        val expectedCap = visibleHeight - fixedRows
        assertThat(previewScroll.maxHeightPx).isEqualTo(expectedCap)
        assertThat(previewScroll.measuredHeight).isAtMost(expectedCap)
        val halfCap = expectedCap / 2
        assertThat(previewScroll.measuredHeight).isGreaterThan(halfCap)
    }

    // ------------------------------------------------ #267: the open field

    @Test
    fun `an expanded raw area is uncapped - it is as tall as its text`() {
        seed("filler", longText(200))
        val activity = launch()
        activity.showNewest()
        val raw = activity.raw()
        idle()

        // Editable, exactly as the entry contract leaves it (#189).
        assertThat(raw.isEnabled).isTrue()
        assertThat(raw.isFocusable).isTrue()
        assertThat(raw.isShown).isTrue()
        // #267: the field lies DIRECTLY in the Raw section — the #239 inner
        // scroller is gone, so no cap can be applied to it any more.
        assertThat(raw.parent)
            .isSameInstanceAs(activity.findViewById<View>(R.id.workbench_raw_section))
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
        // The action bars (Raw copy 1 above, copy 2 below, Polished bar 1)
        // are laid out on the page — no fullscreen editor. #266: they live in
        // the sections and PIN there while their field is on screen (see
        // WorkbenchStickyBarsTest), so a positive measured height is the
        // contract, not a document position under the root.
        assertThat(
            activity.findViewById<View>(R.id.raw_bar_top)
                .findViewById<View>(R.id.raw_bar_polish).isVisible
        ).isTrue()
        assertThat(activity.findViewById<View>(R.id.raw_bar_bottom).isVisible).isTrue()
        assertThat(activity.findViewById<View>(R.id.polished_bar_top).isVisible).isTrue()
        for (barId in listOf(R.id.raw_bar_top, R.id.raw_bar_bottom, R.id.polished_bar_top)) {
            assertThat(activity.findViewById<View>(barId).height).isGreaterThan(0)
        }
    }

    // ------------------------------- #244 (review N1): independent arithmetic

    /**
     * A SYNTHETIC fixed-height child (the #232 pattern, review N1): the
     * COLLAPSED preview's cap must move by exactly the row's height in the
     * FULL branch — a pure before/after delta, no production helper involved,
     * so a shared bug in the fixed-rows measurement cannot hide behind
     * itself. (#267 removed the expanded cap this probe used to pin; the
     * preview keeps its cap and so keeps this pin.)
     */
    @Test
    fun `a synthetic fixed-height row moves the full preview cap by exactly its height`() {
        seed("filler", longText(60))
        val activity = launch()
        activity.showNewest()
        activity.toggleRaw()
        val previewScroll = activity.rawPreviewScroll()
        idle()
        val before = previewScroll.maxHeightPx
        assertThat(before).isGreaterThan(PROBE_ROW_PX)

        // A synthetic child with a FIXED onMeasure height (the #232 pattern):
        // a plain View ignores its layoutParams.height under an UNSPECIFIED
        // spec (pitfalls/testing.md), so the height is measured, not declared.
        val probe = object : View(activity) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                setMeasuredDimension(
                    getDefaultSize(getSuggestedMinimumWidth(), widthSpec),
                    PROBE_ROW_PX,
                )
            }
        }
        probe.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, PROBE_ROW_PX
        )
        val content = activity.findViewById<LinearLayout>(R.id.workbench_content)
        content.addView(probe, 1)
        activity.applyRawHeightsForTest()

        // Polished is empty here, so the preview may take the FULL remaining
        // height — the probe takes its height out of it, one to one.
        assertThat(previewScroll.maxHeightPx).isEqualTo(before - PROBE_ROW_PX)
        val widthPx = content.width - content.paddingLeft - content.paddingRight
        val fixedRows = independentFixedRows(
            content, widthPx, excludes = setOf(activity.raw(), previewScroll),
        )
        val visible = activity.scroll().height
        assertThat(previewScroll.maxHeightPx).isEqualTo(visible - fixedRows)

        // Removing it again restores the cap exactly.
        content.removeView(probe)
        activity.applyRawHeightsForTest()
        assertThat(previewScroll.maxHeightPx).isEqualTo(before)
    }

    /**
     * An IME switch (review N1): dispatching a 200-px keyboard inset re-plans
     * the preview cap against the SHRUNK visible window. #266 plans against
     * the ScrollView's MEASURED height, so the test drives the layout pass the
     * real window would get and reads the shrunken height back.
     */
    @Test
    fun `an ime switch re-plans the preview cap against the shrunk visible window`() {
        seed("filler", longText(60))
        val activity = launch()
        activity.showNewest()
        activity.toggleRaw()
        val previewScroll = activity.rawPreviewScroll()
        idle()
        val window = activity.scroll()
        val windowBefore = window.height
        assertThat(windowBefore).isGreaterThan(IME_PX)

        val ime = WindowInsets.Builder()
            .setInsets(WindowInsets.Type.ime(), android.graphics.Insets.of(0, 0, 0, IME_PX))
            .build()
        val root = activity.findViewById<View>(R.id.workbench_root)
        root.dispatchApplyWindowInsets(ime)
        // The real window lays itself out after the padding change; here the
        // same pass is driven by hand (Robolectric performs no traversal on
        // its own after a dispatch).
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(root.left, root.top, root.right, root.bottom)
        idle()

        // The window really shrank by the keyboard, and the cap follows it.
        val visible = window.height
        assertThat(visible).isEqualTo(windowBefore - IME_PX)
        val content = activity.findViewById<LinearLayout>(R.id.workbench_content)
        val widthPx = content.width - content.paddingLeft - content.paddingRight
        val fixedRows = independentFixedRows(
            content, widthPx, excludes = setOf(activity.raw(), previewScroll),
        )
        assertThat(previewScroll.maxHeightPx).isEqualTo(visible - fixedRows)
    }

    /**
     * The test's OWN fixed-rows arithmetic — independent of
     * [WorkbenchRawHeights.fixedRowsPx] (review N1): every VISIBLE child
     * except [excludes], its measured height plus its margins, plus the
     * container's vertical padding. #266: the page nests its fields in two
     * SECTIONS, and a section is measured through its own children (measuring
     * the section itself would measure its capped preview).
     */
    private fun independentFixedRows(
        content: LinearLayout,
        widthPx: Int,
        excludes: Set<View>,
    ): Int {
        val widthSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        var total = content.paddingTop + content.paddingBottom
        for (i in 0 until content.childCount) {
            val child = content.getChildAt(i)
            if (child in excludes || !child.isVisible) continue
            val margins = child.layoutParams as? ViewGroup.MarginLayoutParams
            if (child.id == R.id.workbench_raw_section || child.id == R.id.workbench_polished_section) {
                // #266: a SECTION is a container — its own children are the
                // rows (and the container's margin still comes out of the page).
                total += (margins?.topMargin ?: 0) + (margins?.bottomMargin ?: 0) +
                    independentFixedRows(child as LinearLayout, widthPx, excludes)
                continue
            }
            child.measure(widthSpec, heightSpec)
            total += child.measuredHeight +
                (margins?.topMargin ?: 0) + (margins?.bottomMargin ?: 0)
        }
        return total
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
