package com.georgernstgraf.polishedrecognition.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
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
 * The assertions are written in WINDOW coordinates (`section.top +
 * bar.top + translationY − scrollY`), i.e. the property, never the formula.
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

    private fun WorkbenchActivity.scroll() = findViewById<ScrollView>(R.id.workbench_scroll)

    private fun WorkbenchActivity.rawSection() = findViewById<View>(R.id.workbench_raw_section)

    private fun WorkbenchActivity.polishedSection() =
        findViewById<View>(R.id.workbench_polished_section)

    private fun WorkbenchActivity.rawTopBar() = findViewById<View>(R.id.raw_bar_top)

    private fun WorkbenchActivity.rawBottomBar() = findViewById<View>(R.id.raw_bar_bottom)

    private fun WorkbenchActivity.polishedTopBar() = findViewById<View>(R.id.polished_bar_top)

    private fun WorkbenchActivity.polishedBottomBar() =
        findViewById<View>(R.id.polished_bar_bottom)

    /** A bar's top edge in the ScrollView's visible window. */
    private fun windowTop(scroll: ScrollView, section: View, bar: View): Int =
        section.top + bar.top + bar.translationY.toInt() - scroll.scrollY

    /** A bar's bottom edge in the ScrollView's visible window. */
    private fun windowBottom(scroll: ScrollView, section: View, bar: View): Int =
        section.top + bar.top + bar.height + bar.translationY.toInt() - scroll.scrollY

    private fun longText(lines: Int): String =
        List(lines) { "Zeile $it des diktierten Textes" }.joinToString("\n")

    // ------------------------------------------------------------ the field

    @Test
    fun `inside a tall field both of its bars pin to the window's edges`() {
        val store = seed(longText(60))
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        idle()

        val scroll = activity.scroll()
        // The Polished field is uncapped (a read-only TextView), so its
        // section is the one that can be taller than the window — only there
        // do BOTH of its bars stick at the same time.
        val section = activity.polishedSection()
        val top = activity.polishedTopBar()
        val bottom = activity.polishedBottomBar()
        assertThat(top.isVisible).isTrue()
        assertThat(bottom.isVisible).isTrue()
        assertThat(section.height).isGreaterThan(scroll.height)

        val target = section.top + top.height + 40
        scroll.scrollTo(0, target)
        assertThat(scroll.scrollY).isEqualTo(target)
        assertThat(section.top + section.height - scroll.scrollY).isGreaterThan(scroll.height)

        assertThat(windowTop(scroll, section, top)).isEqualTo(0)
        assertThat(windowBottom(scroll, section, bottom)).isEqualTo(scroll.height)
    }

    @Test
    fun `past a field its bars travel away with it`() {
        val store = seed(longText(60))
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        idle()

        val scroll = activity.scroll()
        val section = activity.rawSection()
        val top = activity.rawTopBar()
        val bottom = activity.rawBottomBar()

        val sectionEnd = section.top + section.height
        scroll.scrollTo(0, sectionEnd)
        assertThat(scroll.scrollY).isEqualTo(sectionEnd)

        // Both bars rest INSIDE their section (top: the last bar height of the
        // section, bottom: its natural place) — i.e. above the window's top
        // edge they have scrolled away with their field.
        assertThat(top.translationY).isEqualTo((section.height - top.height).toFloat())
        assertThat(windowTop(scroll, section, top) + top.height).isAtMost(0)
        assertThat(bottom.translationY).isEqualTo(0f)
        assertThat(windowBottom(scroll, section, bottom)).isAtMost(0)
    }

    @Test
    fun `a field whose end lies below the window hangs its bottom bar on the bottom edge`() {
        val store = seed("kurzer Raw-Text")
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        idle()

        val scroll = activity.scroll()
        scroll.scrollTo(0, 0)
        assertThat(scroll.scrollY).isEqualTo(0)

        // The Raw field is SHORT (#267: an open field is as tall as its text),
        // so its section ends INSIDE the window: at rest its bottom bar stays
        // exactly where the page put it (the `min(…, 0)` of the rule — a short
        // field is never pushed downwards).
        val rawSection = activity.rawSection()
        val rawBottom = activity.rawBottomBar()
        assertThat(rawSection.top + rawSection.height).isLessThan(scroll.height)
        assertThat(rawBottom.translationY).isEqualTo(0f)

        // The tall Polished section runs below the window from the first frame
        // on: its bottom bar hangs on the window's bottom edge — the reason
        // the pinned bar is lifted above its field (#266).
        val section = activity.polishedSection()
        val bottom = activity.polishedBottomBar()
        assertThat(section.top + section.height).isGreaterThan(scroll.height)
        assertThat(windowBottom(scroll, section, bottom)).isEqualTo(scroll.height)
    }

    // ------------------------------------------------------------ short page

    @Test
    fun `on a short page the bottom bar sits at the page's bottom`() {
        seed("kurzer Text")
        val activity = launch()
        activity.showNewest()
        idle()

        // Everything collapsed: the page becomes shorter than the window.
        activity.rawTopBar().findViewById<View>(R.id.raw_bar_toggle).performClick()
        activity.polishedTopBar().findViewById<View>(R.id.polished_bar_toggle).performClick()
        activity.relayout()

        val scroll = activity.scroll()
        val content = activity.findViewById<LinearLayout>(R.id.workbench_content)
        val section = activity.polishedSection()
        val bar = activity.polishedBottomBar()

        // fillViewport gives the short page exactly the window's height …
        assertThat(content.height).isEqualTo(scroll.height)
        // … and the spacer carried the bottom bar down to the page's bottom
        // inset (the content's 16dp padding — where the bar sat beside the
        // root's edge before #266). Never pushed downwards: the translation
        // stays 0 on a short page.
        assertThat(bar.translationY).isEqualTo(0f)
        assertThat(windowBottom(scroll, section, bar))
            .isEqualTo(scroll.height - content.paddingBottom)
    }

    // ------------------------------------------------------------ the band

    /**
     * #270, finding 9 — the BLACK SCREEN on ◀, diagnosed live on the opo:
     * scrolled deep (scrollY 5891, page content 8093), the screen went
     * fully black — the pinned bars included. The band values were CLEAN
     * (270..1146 between the bars); the clip was drawn in the WRONG
     * coordinate space. A view's own scroll offsets are applied by its
     * PARENT when it draws it, so `StableScrollView.draw()` receives the
     * canvas already translated by −scrollY: in CONTENT coordinates. A clip
     * expressed in this view's coordinates (the band) therefore only worked
     * at scrollY = 0 — deep down it clipped the viewport away entirely.
     *
     * The pin: the clipRect recorded during a real draw pass equals the
     * band SHIFTED BY THE SCROLL — the content-space contract.
     */
    @Test
    fun `the band clip is drawn in content coordinates - the scroll shifts it`() {
        val store = seed(longText(60))
        store.updatePolished(store.loadAll().last().id, longText(120))
        val activity = launch()
        activity.showNewest()
        idle()

        val scroll = activity.scroll() as StableScrollView
        val section = activity.polishedSection()
        // Deep inside the tall field — the state that was black before.
        scroll.scrollTo(0, section.top + section.height / 2)
        assertThat(scroll.scrollY).isEqualTo(section.top + section.height / 2)
        idle()

        // The scroll listener re-applied the band; it is a NARROWED one
        // (otherwise the clip below would never engage).
        assertThat(scroll.bandBottom).isGreaterThan(scroll.bandTop)
        assertThat(scroll.bandTop).isGreaterThan(0)
        assertThat(scroll.bandBottom).isLessThan(scroll.height)

        val clips = mutableListOf<RectF>()
        val bitmap = Bitmap.createBitmap(scroll.width, scroll.height, Bitmap.Config.ARGB_8888)
        val canvas = object : Canvas(bitmap) {
            override fun clipRect(left: Int, top: Int, right: Int, bottom: Int): Boolean {
                clips += RectF(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
                return super.clipRect(left, top, right, bottom)
            }
        }
        scroll.draw(canvas)

        assertThat(clips).contains(
            RectF(
                0f,
                (scroll.bandTop + scroll.scrollY).toFloat(),
                scroll.width.toFloat(),
                (scroll.bandBottom + scroll.scrollY).toFloat(),
            )
        )
    }
}
