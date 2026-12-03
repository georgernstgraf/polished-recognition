package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.service.ImeTranscriptHeightPolicy
import com.georgernstgraf.polishedrecognition.service.MaxHeightScrollView
import androidx.core.view.isVisible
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
import kotlin.math.ceil

/**
 * #239/#240: the Workbench RAW field's state contract, on the real screen.
 *
 * - **Collapsed (#239.1):** the capped scroller keeps about
 *   [WorkbenchRawHeights.COLLAPSED_LINES] rows visible — scrollable, but the
 *   field is NOT editable and never takes focus.
 * - **Expanded (#239.2):** the field is editable inside the height cap (half
 *   of the screen space remaining after the page's fixed rows, the #232
 *   pattern), and the action zones (A above Raw, the bar above Polished)
 *   stay on the page.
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

    private fun seed(vararg texts: String) {
        val store = DictationStore(context, fifoSize = { 10 })
        texts.forEach { store.append(it) }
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

    private fun WorkbenchActivity.polished() =
        findViewById<android.widget.TextView>(R.id.workbench_polished)

    /** ◀/▶ enter the ring at the newest dictation (one stored entry is enough). */
    private fun WorkbenchActivity.showNewest() {
        click(R.id.workbench_next)
    }

    private fun longText(lines: Int): String =
        List(lines) { "Zeile $it des diktierten Textes" }.joinToString("\n")

    // --------------------------------------------------- #239.1: collapsed

    @Test
    fun `a collapsed raw area keeps about five rows visible and is not editable`() {
        seed("filler", longText(30))
        val activity = launch()
        activity.showNewest()
        val raw = activity.raw()
        val scroll = activity.rawScroll()

        activity.click(R.id.workbench_raw_toggle)
        idle()

        // The collapsed state is the capped area itself — visible, scrollable.
        assertThat(scroll.isVisible).isTrue()
        assertThat(raw.isVisible).isTrue()
        // ... but NOT editable and out of reach for focus and the IME.
        assertThat(raw.isEnabled).isFalse()
        assertThat(raw.isFocusable).isFalse()
        assertThat(raw.isFocusableInTouchMode).isFalse()
        assertThat(raw.isCursorVisible).isFalse()
        // The cap is exactly the ~5-row contract, measured on demand.
        val expectedCap = WorkbenchRawHeights.collapsedCapPx(
            ceil(raw.paint.fontSpacing.toDouble()).toInt(),
            raw.paddingTop + raw.paddingBottom,
        )
        assertThat(scroll.maxHeightPx).isEqualTo(expectedCap)
        assertThat(scroll.measuredHeight).isAtMost(expectedCap)
        // The first rows are shown, the rest is reached by scrolling inside.
        assertThat(scroll.scrollY).isEqualTo(0)
        assertThat(scroll.measuredHeight).isLessThan(raw.measuredHeight)
    }

    // --------------------------------------------------- #239.2: expanded

    @Test
    fun `an expanded raw area is editable inside a height cap with the action zones visible`() {
        seed("filler", longText(200))
        val activity = launch()
        activity.showNewest()
        val raw = activity.raw()
        val scroll = activity.rawScroll()
        idle()

        // Editable, exactly as the entry contract leaves it (#189).
        assertThat(raw.isEnabled).isTrue()
        assertThat(raw.isFocusable).isTrue()
        // The cap is HALF of the screen space remaining after the fixed rows
        // (the #232 pattern, reused via ImeTranscriptHeightPolicy).
        val content = scroll.parent as LinearLayout
        val widthPx = content.width - content.paddingLeft - content.paddingRight
        assertThat(widthPx).isGreaterThan(0)
        val fixedRows = WorkbenchRawHeights.fixedRowsPx(
            content,
            widthPx,
            exclude = listOf(scroll, activity.polished())
        )
        assertThat(scroll.maxHeightPx).isEqualTo(
            ImeTranscriptHeightPolicy.maxHeight(
                activity.resources.displayMetrics.heightPixels,
                fixedRows
            )
        )
        // The long field fits into the cap and scrolls internally instead.
        assertThat(scroll.measuredHeight).isAtMost(scroll.maxHeightPx)
        assertThat(scroll.measuredHeight).isLessThan(raw.measuredHeight)
        // The action zones (A above Raw, the bar above Polished) stay on the
        // page — no fullscreen editor.
        assertThat(activity.findViewById<View>(R.id.workbench_polish_a).isVisible).isTrue()
        val polishedToggle = activity.findViewById<View>(R.id.workbench_polished_toggle)
        assertThat(polishedToggle.isVisible).isTrue()
        assertThat(polishedToggle.bottom)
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
        val root = activity.findViewById<ScrollView>(R.id.workbench_root)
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

        val root = activity.findViewById<View>(R.id.workbench_root) as StableScrollView
        val rectangle = android.graphics.Rect(0, 0, 10, 10_000)
        assertThat(
            root.requestChildRectangleOnScreen(root.getChildAt(0), rectangle, false)
        ).isFalse()
        assertThat(root.scrollY).isEqualTo(0)
    }
}
