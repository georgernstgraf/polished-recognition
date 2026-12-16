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

    private fun WorkbenchActivity.polishedBottomBar() =
        findViewById<View>(R.id.polished_bar_bottom)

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

    // ------------------------------------------------- #244: collapsed preview

    /**
     * #270 (finding 11): the collapsed preview's cap is the SHARED rule —
     * seven wrapped layout lines ([WorkbenchPreviewPolicy]) applied to the
     * scroller, computed INDEPENDENTLY here from the preview's own line
     * height and padding (the formula, never a rendered text geometry —
     * review N1's independence idea, re-aimed at the new contract).
     */
    @Test
    fun `a collapsed raw area shows the greyed preview capped at seven layout lines`() {
        val store = seed("filler", longText(30))
        store.updatePolished(store.loadAll().last().id, "polished text")
        val activity = launch()
        activity.showNewest()
        val raw = activity.raw()
        val previewScroll = activity.rawPreviewScroll()

        // #270 finding 13: the entry already rests collapsed — the preview IS
        // the entry state.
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
        // The cap: 7 × the preview's line height + its vertical padding —
        // the test's own formula, never the production helper (review N1).
        val preview = activity.rawPreview()
        val expectedCap = 7 * preview.lineHeight + preview.paddingTop + preview.paddingBottom
        assertThat(previewScroll.maxHeightPx).isEqualTo(expectedCap)
        assertThat(previewScroll.measuredHeight).isEqualTo(expectedCap)
        // The first rows are shown, the rest is reached by scrolling inside.
        assertThat(previewScroll.scrollY).isEqualTo(0)
        assertThat(previewScroll.measuredHeight).isLessThan(preview.measuredHeight)
    }

    /**
     * #279 — the #270 preview contract, amended: the TOP (Raw) preview keeps
     * the seven-line cap; the BOTTOM (Polished) preview ends at the bottom pill
     * while both fields are collapsed, and takes MORE than seven lines on a
     * tall window (that dead strip above the pill is half of the owner's
     * symptom).
     *
     * The expectation is recomputed here INDEPENDENTLY from the real geometry
     * — the test's own `pageTop` chain (page coordinates, never the
     * section-relative `top`), the scroller's window, the pill's height and
     * the page's bottom inset — never from the production policy.
     */
    @Test
    fun `the raw preview keeps the seven-line cap and the bottom preview ends at the pill`() {
        val store = seed("filler", longText(30))
        val activity = launch()
        activity.showNewest()
        idle()
        activity.relayout()

        val scroll = activity.scroll()
        val content = activity.content()
        val rawScroll = activity.rawPreviewScroll()
        val polishedScroll = activity.polishedPreviewScroll()
        val preview = activity.polishedPreview()
        val bottomBar = activity.polishedBottomBar()

        fun TextView.previewCap(): Int =
            7 * lineHeight + paddingTop + paddingBottom

        fun bottomCap(): Int {
            val floor = 2 * preview.lineHeight + preview.paddingTop + preview.paddingBottom
            val free = scroll.height - pageTop(polishedScroll) - bottomBar.height -
                content.paddingBottom
            return maxOf(free, floor)
        }

        // The top field: unchanged #270 promise.
        assertThat(rawScroll.maxHeightPx).isEqualTo(activity.rawPreview().previewCap())
        // The bottom field: the free space down to the pill, not seven lines.
        assertThat(polishedScroll.maxHeightPx).isEqualTo(bottomCap())
        assertThat(polishedScroll.maxHeightPx).isGreaterThan(preview.previewCap())

        // A polished text on the page moves the Raw cap NOT AT ALL (the #270
        // promise for the top field survives), and the bottom cap stays the
        // free space.
        store.updatePolished(store.loadAll().last().id, longText(50))
        activity.syncPositionsForTest()
        activity.relayout()
        assertThat(rawScroll.maxHeightPx).isEqualTo(activity.rawPreview().previewCap())
        assertThat(polishedScroll.maxHeightPx).isEqualTo(bottomCap())
    }

    /**
     * #279: both texts long, both fields collapsed — the page FITS the window
     * (nothing is cut off behind the pinned pill, no dead strip either) and the
     * bottom pill rests at the page's bottom inset. On the fitting page the
     * sticky rule pins nothing (`bottomTranslation` is 0 — `pinned.coerceAtMost(0)`
     * never pushes down), so the pill is simply where the layout put it.
     */
    @Test
    fun `both previews long and collapsed - the page fits and the pill stays in the window`() {
        val store = seed("filler", longText(60))
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        idle()
        // #270 finding 13: the entry rests collapsed — that IS the state under
        // test; one explicit pass applies the geometry-dependent cap.
        activity.relayout()

        val scroll = activity.scroll()
        val content = activity.content()
        val bar = activity.polishedBottomBar()
        val previewScroll = activity.polishedPreviewScroll()

        // The preview really hit its ceiling — otherwise the assertions below
        // would hold vacuously.
        assertThat(previewScroll.measuredHeight).isEqualTo(previewScroll.maxHeightPx)

        assertThat(content.height).isAtMost(scroll.height)
        assertThat(scroll.canScrollVertically(1)).isFalse()
        assertThat(bar.translationY).isEqualTo(0f)
        // The pill's bottom edge is the window minus the 16dp content inset
        // (the page's own bottom padding) — fully inside the window. #288: the
        // page position comes from the bar itself (the section is gone).
        assertThat(pageTop(bar) + bar.height + bar.translationY.toInt())
            .isEqualTo(scroll.height - content.paddingBottom)
    }

    /**
     * #279: the floor. A landscape window (header + four bars eat the height)
     * leaves less than two lines — the preview keeps the two-line floor instead
     * of collapsing to a null strip, and the page scrolls again exactly as it
     * did before the fix.
     */
    @Test
    @Config(qualifiers = "w892dp-h420dp")
    fun `on a window too small for the free space the two-line floor holds`() {
        val store = seed("filler", longText(60))
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        idle()
        activity.relayout()

        val preview = activity.polishedPreview()
        val scroller = activity.polishedPreviewScroll()
        val floor = 2 * preview.lineHeight + preview.paddingTop + preview.paddingBottom
        assertThat(scroller.maxHeightPx).isEqualTo(floor)
        // NEVER 0 — the scroller reads 0 as UNCAPPED.
        assertThat(scroller.maxHeightPx).isGreaterThan(0)
        // The page no longer fits, which is the documented fallback: it
        // scrolls and the pill pins to the window's bottom edge.
        assertThat(activity.content().height).isGreaterThan(activity.scroll().height)
    }

    /**
     * #279: the rule is gated on "BOTH fields collapsed". Opening the Raw field
     * puts the bottom preview back on the seven-line cap — the state is
     * byte-identical to before the fix (#267: the page then scrolls anyway).
     */
    @Test
    fun `an open raw field switches the bottom preview back to the seven-line cap`() {
        val store = seed("filler", longText(60))
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        idle()
        activity.relayout()

        val preview = activity.polishedPreview()
        val scroller = activity.polishedPreviewScroll()
        val sevenLines = 7 * preview.lineHeight + preview.paddingTop + preview.paddingBottom
        assertThat(scroller.maxHeightPx).isGreaterThan(sevenLines)

        activity.toggleRaw()
        activity.relayout()
        assertThat(scroller.maxHeightPx).isEqualTo(sevenLines)
    }

    /**
     * #279: the cap follows the window and is a FIXED POINT — a second layout
     * pass writes nothing (the formula reads the preview's top edge, never its
     * own height), so nothing zitters.
     */
    @Test
    fun `a second layout pass reproduces the same cap`() {
        val store = seed("filler", longText(60))
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        idle()
        activity.relayout()

        val scroller = activity.polishedPreviewScroll()
        val first = scroller.maxHeightPx
        activity.relayout()
        assertThat(scroller.maxHeightPx).isEqualTo(first)
        assertThat(activity.content().height).isAtMost(activity.scroll().height)
    }

    /**
     * #270 (finding 11), #279: the TOP preview's cap is window-independent — a
     * keyboard that shrinks the visible window changes NOTHING about it (the
     * #244 re-plan-against-the-shrunk-window behaviour is buried). Since #279
     * that promise covers the TOP field only: the bottom preview follows the
     * window while both fields are collapsed. The test drives the layout pass
     * the real window would get (Robolectric performs no traversal on its own
     * after a dispatch).
     */
    @Test
    fun `an ime switch does not move the raw preview cap`() {
        seed("filler", longText(60))
        val activity = launch()
        activity.showNewest()
        val previewScroll = activity.rawPreviewScroll()
        idle()
        val capBefore = previewScroll.maxHeightPx
        assertThat(capBefore).isGreaterThan(0)

        val ime = WindowInsets.Builder()
            .setInsets(WindowInsets.Type.ime(), android.graphics.Insets.of(0, 0, 0, IME_PX))
            .build()
        val root = activity.findViewById<View>(R.id.workbench_root)
        root.dispatchApplyWindowInsets(ime)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(root.left, root.top, root.right, root.bottom)
        idle()

        assertThat(previewScroll.maxHeightPx).isEqualTo(capBefore)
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
        assertThat(activity.findViewById<View>(R.id.polished_bar_bottom).isVisible).isTrue()
        for (barId in listOf(R.id.raw_bar_top, R.id.polished_bar_bottom)) {
            assertThat(activity.findViewById<View>(barId).height).isGreaterThan(0)
        }
        assertThat(activity.findViewById<View>(R.id.workbench_field_divider).height)
            .isGreaterThan(0)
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
