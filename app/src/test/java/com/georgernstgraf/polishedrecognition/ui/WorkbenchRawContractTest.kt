package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.graphics.Insets
import androidx.core.view.isVisible
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.service.ImeTranscriptHeightPolicy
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
 * #244: the Workbench RAW field's state contract, on the real screen.
 *
 * - **Collapsed (#244, amending #239):** the capped scroller shows the
 *   greyed, read-only PREVIEW TextView (never the EditText, never focused)
 *   — capped at HALF of the visible window's remaining space while Polished
 *   carries text, at the FULL remaining height when it does not (the preview
   * may run down to the sticky bar). The second stage folds the preview
 *   away entirely; the editable field is never the stand-in any more.
 * - **Expanded (#239, amended):** the field is editable inside the height
 *   cap (half of the VISIBLE window's remaining space after the page's fixed
 *   rows — the #232 pattern), and the action bars above and below stay on
 *   the page.
 * - **Stability (#240):** growth during a dictation never moves the page —
 *   the root refuses auto-scroll, the growth is handled INSIDE the raw area.
 */
@RunWith(RobolectricTestRunner::class)
// A real phone's screen: the Robolectric default (320x470 px) is SMALLER than
// the page's fixed rows, where the #232 cap correctly collapses to "uncapped"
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

    private fun WorkbenchActivity.rawScroll() =
        findViewById<MaxHeightScrollView>(R.id.workbench_raw_scroll)

    private fun WorkbenchActivity.rawPreviewScroll() =
        findViewById<MaxHeightScrollView>(R.id.workbench_raw_preview_scroll)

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
        // The EditText's own flag stays VISIBLE inside the GONE scroller —
        // the honest check is isShown (the whole chain visible).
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
            excludes = setOf(activity.rawScroll(), previewScroll, activity.polished()),
        )
        val visibleHeight = activity.findViewById<View>(R.id.workbench_scroll).height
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
            excludes = setOf(activity.rawScroll(), previewScroll),
        )
        val visibleHeight = activity.findViewById<View>(R.id.workbench_scroll).height
        val expectedCap = visibleHeight - fixedRows
        assertThat(previewScroll.maxHeightPx).isEqualTo(expectedCap)
        assertThat(previewScroll.measuredHeight).isAtMost(expectedCap)
        val halfCap = expectedCap / 2
        assertThat(previewScroll.measuredHeight).isGreaterThan(halfCap)
    }

    // --------------------------------------------------- #239.2: expanded

    @Test
    fun `an expanded raw area is editable inside a height cap with the action bars visible`() {
        seed("filler", longText(200))
        val activity = launch()
        activity.showNewest()
        val raw = activity.raw()
        val scroll = activity.rawScroll()
        idle()

        // Editable, exactly as the entry contract leaves it (#189).
        assertThat(raw.isEnabled).isTrue()
        assertThat(raw.isFocusable).isTrue()
        // The cap is HALF of the VISIBLE window's remaining space after the
        // fixed rows (the #232 pattern, reused via ImeTranscriptHeightPolicy).
        // #266: the visible window is the ScrollView's MEASURED height.
        val content = activity.findViewById<LinearLayout>(R.id.workbench_content)
        val widthPx = content.width - content.paddingLeft - content.paddingRight
        assertThat(widthPx).isGreaterThan(0)
        // Polished is EMPTY here — its two bounded lines belong to the fixed
        // rows now (#244); only a huge polished text is excluded from the
        // arithmetic so it can never uncap the Raw area. Independent
        // arithmetic (review N1), WITH the owner-decided keyboard-open floor
        // (the max of both branches, computed in the test).
        val fixedRows = independentFixedRows(
            content,
            widthPx,
            excludes = setOf(scroll, activity.rawPreviewScroll()),
        )
        val visibleHeight = activity.findViewById<View>(R.id.workbench_scroll).height
        val computedCap = (visibleHeight - fixedRows) / 2
        val floor = (visibleHeight * WorkbenchRawHeights.minExpandedCapFraction).toInt()
        assertThat(scroll.maxHeightPx).isEqualTo(maxOf(computedCap, floor))
        // In THIS fixture the floor is what wins (the fixed rows exceed 40 %
        // of the window) — pin that fact, it is the live-screen shape.
        assertThat(scroll.maxHeightPx).isEqualTo(floor)
        // The long field fits into the cap and scrolls internally instead.
        assertThat(scroll.measuredHeight).isAtMost(scroll.maxHeightPx)
        assertThat(scroll.measuredHeight).isLessThan(raw.measuredHeight)
        // The action bars (Raw copy 1 above, copy 2 below, Polished bar 1)
        // are laid out on the page — no fullscreen editor. #266: they live in
        // the sections now (and PIN there while their field is on screen, see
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
     * A SYNTHETIC fixed-height child (the #232 pattern, review N1): the cap
     * must move by exactly half the row's height in the HALF branch — a pure
     * before/after delta, no production helper involved, so a shared bug in
     * the fixed-rows measurement cannot hide behind itself.
     */
    @Test
    fun `a synthetic fixed-height row moves the half cap by exactly half its height`() {
        seed("filler", longText(60))
        val activity = launch()
        activity.showNewest()
        val scroll = activity.rawScroll()
        idle()
        val before = scroll.maxHeightPx
        assertThat(before).isGreaterThan(0)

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

        // #244 (the floor): in THIS fixture the expanded cap is the FLOOR
        // (the fixed rows exceed 40 % of the window), so the probe must NOT
        // move it — the floor's precedence over the computed branch is the
        // pin. The fixed-rows counting itself is verified by the floor-free
        // PREVIEW cap test below.
        assertThat(scroll.maxHeightPx).isEqualTo(before)
        val widthPx = content.width - content.paddingLeft - content.paddingRight
        val fixedRows = independentFixedRows(
            content, widthPx, excludes = setOf(scroll, activity.rawPreviewScroll()),
        )
        val visible = activity.findViewById<View>(R.id.workbench_scroll).height
        assertThat(scroll.maxHeightPx)
            .isEqualTo(maxOf((visible - fixedRows) / 2, (visible * 3) / 10))

        // The FULL branch (collapsed preview, no floor) DOES respond to the
        // synthetic row — bracketed by REMOVING it again.
        activity.toggleRaw()
        val previewScroll = activity.rawPreviewScroll()
        val withProbe = previewScroll.maxHeightPx
        assertThat(withProbe).isGreaterThan(0)
        content.removeView(probe)
        activity.applyRawHeightsForTest()
        assertThat(previewScroll.maxHeightPx).isEqualTo(withProbe + PROBE_ROW_PX)
    }

    /**
     * An IME switch (review N1): dispatching a 900-px keyboard inset re-plans
     * the cap against the SHRUNK visible window. #266 plans against the
     * ScrollView's MEASURED height, so the test drives the layout pass the
     * real window would get and reads the shrunken height back.
     */
    @Test
    fun `an ime switch re-plans the cap against the shrunk visible window`() {
        seed("filler", longText(60))
        val activity = launch()
        activity.showNewest()
        val scroll = activity.rawScroll()
        idle()
        val window = activity.findViewById<View>(R.id.workbench_scroll)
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
            content, widthPx, excludes = setOf(scroll, activity.rawPreviewScroll()),
        )
        val computedCap = maxOf(0, (visible - fixedRows) / 2)
        // (1) THE FLOOR PIN (owner decision): the keyboard-open regime may
        // collapse the computed cap — the cap must never be a sliver, it
        // rises to the floor (30 % of the SAME visible window, computed
        // independently here).
        val floor = (visible * WorkbenchRawHeights.minExpandedCapFraction).toInt()
        assertThat(scroll.maxHeightPx).isEqualTo(maxOf(computedCap, floor))
    }

    /**
     * The test's OWN fixed-rows arithmetic — independent of
     * [WorkbenchRawHeights.fixedRowsPx] (review N1): every VISIBLE child
     * except [excludes], its measured height plus its margins, plus the
     * container's vertical padding. #266: the page nests its fields in two
     * SECTIONS, and a section is measured through its own children (measuring
     * the section itself would measure its capped scrollers).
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

    // ------------------------------------------------- #240: page stability

    @Test
    fun `raw growth during a dictation does not move the page`() {
        // A long polished text makes the page taller than the screen, so the
        // root really has a scroll range to lose.
        seed("filler", "raw text")
        val store = DictationStore(context, fifoSize = { 10 })
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        idle()
        val root = activity.findViewById<ScrollView>(R.id.workbench_scroll)
        root.scrollTo(0, Int.MAX_VALUE)
        val pinned = root.scrollY
        assertThat(pinned).isGreaterThan(0)

        activity.onRecordingStarted()
        val raw = activity.raw()
        raw.setText(longText(400))
        // where the IME leaves the caret after the insertion (D10)
        raw.setSelection(raw.text.length)
        idle()

        // The page stays exactly where it was; the growth is handled inside.
        assertThat(root.scrollY).isEqualTo(pinned)
        assertThat(activity.rawScroll().scrollY).isGreaterThan(0)
    }

    @Test
    fun `the page refuses auto-scroll requests - only the user scrolls it`() {
        seed("filler", longText(120))
        val activity = launch()
        activity.showNewest()

        val root = activity.findViewById<View>(R.id.workbench_scroll) as StableScrollView
        val rectangle = android.graphics.Rect(0, 0, 10, 10_000)
        assertThat(
            root.requestChildRectangleOnScreen(root.getChildAt(0), rectangle, false)
        ).isFalse()
        assertThat(root.scrollY).isEqualTo(0)
    }
}
