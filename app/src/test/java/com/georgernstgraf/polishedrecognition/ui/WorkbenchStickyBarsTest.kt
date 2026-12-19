package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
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
 * #266/#302 — the LIVE half of the sticky bar (the arithmetic itself is
 * pinned with numbers in [StickyBarsTest]).
 *
 * #302 Q2: the ONE top bar sticks over the WHOLE page (range `raw_bar_top`
 * to the bottom edge of `workbench_content`); the bottom Polished bar and the
 * bottom spacer are gone.
 *
 * Robolectric performs no layout traversal on its own after a `requestLayout`
 * (`pitfalls/testing.md`), so a structural change is followed by [relayout].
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

    private fun WorkbenchActivity.toggleRaw() =
        findViewById<View>(R.id.raw_bar_top).findViewById<View>(R.id.raw_bar_toggle).performClick()

    private fun WorkbenchActivity.togglePolished() =
        findViewById<View>(R.id.workbench_polished_preview).performClick()

    private fun WorkbenchActivity.scroll() = findViewById<ScrollView>(R.id.workbench_scroll)

    private fun WorkbenchActivity.rawTopBar() = findViewById<View>(R.id.raw_bar_top)

    private fun WorkbenchActivity.content() =
        findViewById<LinearLayout>(R.id.workbench_content)

    private fun WorkbenchActivity.pageTop(view: View): Int {
        var top = 0
        var current: View? = view
        while (current != null && current.id != R.id.workbench_scroll) {
            top += current.top
            current = current.parent as? View
        }
        return top
    }

    private fun WorkbenchActivity.windowTop(scroll: ScrollView, bar: View): Int =
        pageTop(bar) + bar.translationY.toInt() - scroll.scrollY

    private fun longText(lines: Int): String =
        List(lines) { "Zeile $it des diktierten Textes" }.joinToString("\n")

    @Test
    fun `the top bar pins to the window's top over the whole page`() {
        val store = seed(longText(120))
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        activity.toggleRaw()
        activity.relayout()
        idle()

        val scroll = activity.scroll()
        val top = activity.rawTopBar()
        val contentBottom = activity.pageTop(activity.content()) + activity.content().height
        assertThat(contentBottom - activity.pageTop(top)).isGreaterThan(scroll.height)

        val target = activity.pageTop(top) + top.height + 40
        scroll.scrollTo(0, target)
        assertThat(scroll.scrollY).isEqualTo(target)
        assertThat(activity.windowTop(scroll, top)).isEqualTo(0)

        // Deep in the page it still stays pinned — the range is the whole page.
        val deeper = (scroll.scrollY + 300).coerceAtMost(
            activity.content().height - scroll.height
        )
        scroll.scrollTo(0, deeper)
        assertThat(activity.windowTop(scroll, top)).isEqualTo(0)
    }

    @Test
    fun `on a short page the top bar rests where the layout put it`() {
        seed("kurzer Text")
        val activity = launch()
        activity.showNewest()
        idle()
        activity.relayout()

        val scroll = activity.scroll()
        val content = activity.content()
        val bar = activity.rawTopBar()

        assertThat(content.height).isEqualTo(scroll.height)
        assertThat(bar.translationY).isEqualTo(0f)
        assertThat(activity.windowTop(scroll, bar)).isEqualTo(activity.pageTop(bar))
    }

    @Test
    fun `the bottom bar and the spacer are gone from the page`() {
        seed(longText(30))
        val activity = launch()
        activity.showNewest()
        activity.relayout()
        idle()

        assertThat(activity.resources.getIdentifier("polished_bar_bottom", "id", activity.packageName)).isEqualTo(0)
        assertThat(activity.resources.getIdentifier("workbench_bottom_spacer", "id", activity.packageName)).isEqualTo(0)
    }
}
