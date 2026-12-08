package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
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

        activity.click(R.id.workbench_raw_toggle)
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
        // planned against the visible window height.
        val content = activity.rawPreviewScroll().parent as LinearLayout
        val widthPx = content.width - content.paddingLeft - content.paddingRight
        val fixedRows = WorkbenchRawHeights.fixedRowsPx(
            content,
            widthPx,
            exclude = listOf(activity.rawScroll(), previewScroll, activity.polished())
        )
        val expectedCap = WorkbenchRawHeights.previewCapPx(
            activity.visibleContentHeightPx(),
            fixedRows,
            polishedPresent = true
        )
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

        activity.click(R.id.workbench_raw_toggle)
        idle()

        // Polished is empty: the preview may use the FULL remaining height
        // (the owner: "die Vorschau darf bis nach unten laufen") — more than
        // the half it gets while a polished text exists.
        val content = previewScroll.parent as LinearLayout
        val widthPx = content.width - content.paddingLeft - content.paddingRight
        val fixedRows = WorkbenchRawHeights.fixedRowsPx(
            content,
            widthPx,
            exclude = listOf(activity.rawScroll(), previewScroll)
        )
        val expectedCap = WorkbenchRawHeights.previewCapPx(
            activity.visibleContentHeightPx(),
            fixedRows,
            polishedPresent = false
        )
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
        val content = scroll.parent as LinearLayout
        val widthPx = content.width - content.paddingLeft - content.paddingRight
        assertThat(widthPx).isGreaterThan(0)
        // Polished is EMPTY here — its two bounded lines belong to the fixed
        // rows now (#244); only a huge polished text is excluded from the
        // arithmetic so it can never uncap the Raw area.
        val fixedRows = WorkbenchRawHeights.fixedRowsPx(
            content,
            widthPx,
            exclude = listOf(scroll, activity.rawPreviewScroll())
        )
        assertThat(scroll.maxHeightPx).isEqualTo(
            ImeTranscriptHeightPolicy.maxHeight(activity.visibleContentHeightPx(), fixedRows)
        )
        // The long field fits into the cap and scrolls internally instead.
        assertThat(scroll.measuredHeight).isAtMost(scroll.maxHeightPx)
        assertThat(scroll.measuredHeight).isLessThan(raw.measuredHeight)
        // The action bars (Raw copy 1 above, copy 2 below, Polished bar 1)
        // stay on the page — no fullscreen editor.
        assertThat(activity.findViewById<View>(R.id.workbench_polish_a).isVisible).isTrue()
        assertThat(activity.findViewById<View>(R.id.workbench_actions_raw_bottom).isVisible)
            .isTrue()
        assertThat(activity.findViewById<View>(R.id.workbench_actions_polished_top).isVisible)
            .isTrue()
        assertThat(activity.findViewById<View>(R.id.workbench_actions_polished_top).bottom)
            .isAtMost(activity.findViewById<View>(R.id.workbench_root).height)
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
