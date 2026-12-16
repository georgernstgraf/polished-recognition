package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.isVisible
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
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
 * #266 — the LIVE half of the sticky bars (the arithmetic itself is pinned
 * with numbers in [StickyBarsTest]).
 *
 * The owner's checklist is the contract here:
 *  - long field, scroll inside it → BOTH of its bars stay pinned to the
 *    window's top and bottom edge;
 *  - scroll past the field → they travel away with it;
 *  - short page → the bottom Polished bar sits at the page's bottom edge.
 *
 * The assertions are written in WINDOW coordinates (`pageTop(bar) +
 * translationY − scrollY`), i.e. the property, never the formula. #288: the
 * section containers are gone, so the page position comes from the bar's own
 * `top` chain.
 *
 * Robolectric performs no layout traversal on its own after a `requestLayout`
 * (`pitfalls/testing.md`), so a structural change is followed by [relayout] —
 * the same pass a real window runs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp")
class WorkbenchStickyBarsTest {

    private val context get() = RuntimeEnvironment.getApplication() as PolishedRecognitionApp

    @Before
    fun setUp() {
        context.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        File(context.filesDir, FragmentJournal.DIR_NAME).deleteRecursively()
        context.recoveryCoordinator.recordReplayFailures = false
        context.backgroundRecoveryStarted = true
    }

    private fun seed(text: String): DictationStore {
        val store = DictationStore(context, fifoSize = { 10 })
        store.append(text)
        return store
    }

    private fun launch(): WorkbenchActivity {
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        return controller.setup().get().also { idle() }
    }

    private fun idle() =
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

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

    private fun WorkbenchActivity.showNewest() {
        findViewById<View>(R.id.workbench_next).performClick()
    }

    /** #270 finding 13: the entry rests collapsed — the tests open the field. */
    private fun WorkbenchActivity.toggleRaw() =
        findViewById<View>(R.id.raw_bar_top).findViewById<View>(R.id.raw_bar_toggle).performClick()

    /**
     * #288 (owner decision Q1): the Polished field has no access button — it
     * opens on a tap on its preview and closes on a tap on its own text.
     */
    private fun WorkbenchActivity.togglePolished() =
        findViewById<View>(R.id.workbench_polished_preview).performClick()

    private fun WorkbenchActivity.scroll() = findViewById<ScrollView>(R.id.workbench_scroll)

    private fun WorkbenchActivity.rawTopBar() = findViewById<View>(R.id.raw_bar_top)

    private fun WorkbenchActivity.fieldDivider() =
        findViewById<View>(R.id.workbench_field_divider)

    private fun WorkbenchActivity.polishedBottomBar() =
        findViewById<View>(R.id.polished_bar_bottom)

    /**
     * #288 (Q8 = M1): the two section containers are gone, so a bar's page
     * position is its own `top` chain — the same number the sticky ranges are
     * derived from (`WorkbenchActivity.pageTopOf`).
     */
    private fun WorkbenchActivity.pageTop(view: View): Int {
        var top = 0
        var current: View? = view
        while (current != null && current.id != R.id.workbench_scroll) {
            top += current.top
            current = current.parent as? View
        }
        return top
    }

    /** A bar's top edge in the ScrollView's visible window. */
    private fun WorkbenchActivity.windowTop(scroll: ScrollView, bar: View): Int =
        pageTop(bar) + bar.translationY.toInt() - scroll.scrollY

    /** A bar's bottom edge in the ScrollView's visible window. */
    private fun WorkbenchActivity.windowBottom(scroll: ScrollView, bar: View): Int =
        pageTop(bar) + bar.height + bar.translationY.toInt() - scroll.scrollY

    private fun longText(lines: Int): String =
        List(lines) { "Zeile $it des diktierten Textes" }.joinToString("\n")

    // ------------------------------------------------------------ the field

    @Test
    fun `inside a tall field its bars pin to the window's edges`() {
        val store = seed(longText(120))
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        // #270 finding 13: the entry rests collapsed — the tall field the
        // bars pin on is opened by an owner action first.
        activity.toggleRaw()
        activity.relayout()
        idle()

        val scroll = activity.scroll()
        // #291: each field holds ONE bar. Raw's range runs from its top bar
        // to the divider's TOP edge; its top bar sticks to the window's top.
        val top = activity.rawTopBar()
        val divider = activity.fieldDivider()
        val rawRangeTop = activity.pageTop(top)
        val rawRangeHeight = activity.pageTop(divider) - rawRangeTop
        assertThat(rawRangeHeight).isGreaterThan(scroll.height)

        val target = rawRangeTop + top.height + 40
        scroll.scrollTo(0, target)
        assertThat(scroll.scrollY).isEqualTo(target)
        assertThat(rawRangeTop + rawRangeHeight - scroll.scrollY).isGreaterThan(scroll.height)

        assertThat(activity.windowTop(scroll, top)).isEqualTo(0)
        assertThat(divider.isVisible).isTrue()
    }

    @Test
    fun `past a field its bar travels away with it`() {
        val store = seed(longText(60))
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        // #270 finding 13: the entry rests collapsed — the field the bars
        // travel with is opened by an owner action first.
        activity.toggleRaw()
        activity.togglePolished()
        activity.relayout()
        idle()

        val scroll = activity.scroll()
        val top = activity.rawTopBar()
        val divider = activity.fieldDivider()
        val rangeTop = activity.pageTop(top)
        val rangeHeight = activity.pageTop(divider) - rangeTop

        val rangeEnd = rangeTop + rangeHeight
        scroll.scrollTo(0, rangeEnd)
        assertThat(scroll.scrollY).isEqualTo(rangeEnd)

        // The Raw bar rests INSIDE its range (top: the last bar height of the
        // range) — i.e. above the window's top edge it has scrolled away with
        // its field.
        assertThat(top.translationY).isEqualTo((rangeHeight - top.height).toFloat())
        assertThat(activity.windowTop(scroll, top) + top.height).isAtMost(0)
    }

    @Test
    fun `a field whose end lies below the window hangs its bottom bar on the bottom edge`() {
        val store = seed("kurzer Raw-Text")
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        // #270 finding 13: the entry rests collapsed — the tall Polished
        // field is opened by an owner action first.
        activity.togglePolished()
        activity.relayout()
        idle()

        val scroll = activity.scroll()
        scroll.scrollTo(0, 0)
        assertThat(scroll.scrollY).isEqualTo(0)

        // The Raw field is SHORT (#267: an open field is as tall as its text),
        // so its range ends INSIDE the window: its top bar stays exactly where
        // the page put it (a short field is never pushed).
        val top = activity.rawTopBar()
        val divider = activity.fieldDivider()
        assertThat(activity.pageTop(divider)).isLessThan(scroll.height)
        assertThat(top.translationY).isEqualTo(0f)

        // The tall Polished range runs below the window from the first frame
        // on: its bottom bar hangs on the window's bottom edge — the reason
        // the pinned bar is lifted above its field (#266).
        val bottom = activity.polishedBottomBar()
        assertThat(activity.pageTop(bottom) + bottom.height).isGreaterThan(scroll.height)
        assertThat(activity.windowBottom(scroll, bottom)).isEqualTo(scroll.height)
    }

    @Test
    fun `the polished bottom bar never rises onto the divider`() {
        val store = seed(longText(60))
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        activity.toggleRaw()
        activity.togglePolished()
        activity.relayout()
        idle()

        val scroll = activity.scroll()
        val divider = activity.fieldDivider()
        val bottom = activity.polishedBottomBar()
        val dividerBottom = activity.pageTop(divider) + divider.height
        val polishedRangeHeight =
            activity.pageTop(bottom) + bottom.height - dividerBottom

        // #291 Q4: the Polished range opens at the divider's BOTTOM edge.
        // Scrolled far above it, the bottom bar's lower bound is its range's
        // top — the divider's bottom edge — never on the divider itself.
        scroll.scrollTo(0, 0)
        assertThat(bottom.translationY).isEqualTo(-(polishedRangeHeight - bottom.height).toFloat())
        assertThat(activity.pageTop(bottom) + bottom.translationY.toInt())
            .isEqualTo(dividerBottom)
    }

    // ------------------------------------------------------------ short page

    @Test
    fun `on a short page the bottom bar sits at the page's bottom`() {
        seed("kurzer Text")
        val activity = launch()
        activity.showNewest()
        idle()

        // Everything collapsed: the page becomes shorter than the window.
        // (#288: that IS the entry state — nothing to click.)
        activity.relayout()

        val scroll = activity.scroll()
        val content = activity.findViewById<LinearLayout>(R.id.workbench_content)
        val bar = activity.polishedBottomBar()

        // fillViewport gives the short page exactly the window's height …
        assertThat(content.height).isEqualTo(scroll.height)
        // … and the spacer carried the bottom bar down to the page's bottom
        // inset (the content's 16dp padding — where the bar sat beside the
        // root's edge before #266). Never pushed downwards: the translation
        // stays 0 on a short page.
        assertThat(bar.translationY).isEqualTo(0f)
        assertThat(activity.windowBottom(scroll, bar))
            .isEqualTo(scroll.height - content.paddingBottom)
    }
}
