package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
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
 * #302: the ONE top bar (`ui/RawBar`) carries out the design sketch — a
 * vertical LinearLayout with two 2-dp hairlines and one `ui/FlexRow` pill
 * `raw_bar_one_pill` whose flat 48-dp children are, in sketch order: toggle,
 * language, promote, polish, wrap, copy, share pick, share direct.
 * #303 adds the portrait-only row-break hairline `raw_bar_row_line` between
 * polish and wrap: portrait shows it (two lines), landscape keeps it GONE.
 * The wrap/space-between arithmetic itself is pinned with numbers in
 * [FlexRowPolicyTest] (Robolectric cannot measure text, `pitfalls/testing.md`).
 */
@RunWith(RobolectricTestRunner::class)
class WorkbenchBarArrangementTest {

    private val context get() = RuntimeEnvironment.getApplication() as PolishedRecognitionApp

    @Before
    fun setUp() {
        context.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        File(context.filesDir, FragmentJournal.DIR_NAME).deleteRecursively()
        context.recoveryCoordinator.recordReplayFailures = false
        context.backgroundRecoveryStarted = true
    }

    private fun launch(): WorkbenchActivity {
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        return controller.setup().get()
    }

    /** #264/#270: a remembered share app — the dummy swaps for a real logo. */
    private fun WorkbenchActivity.showShareLogo() {
        com.georgernstgraf.polishedrecognition.config.SettingsStore(context).lastShareTarget =
            "com.example.logo"
        appIconLoader = { android.graphics.drawable.ColorDrawable(0xFF00CC00.toInt()) }
        renderShareTarget()
    }

    private fun WorkbenchActivity.rawPill(): FlexRow =
        findViewById<View>(R.id.raw_bar_top)
            .findViewById<View>(R.id.raw_bar_one_pill) as FlexRow

    private fun WorkbenchActivity.inRaw(childId: Int): View =
        findViewById<View>(R.id.raw_bar_top).findViewById(childId)

    private fun View.fixedSquareDp(): Int =
        (layoutParams as ViewGroup.LayoutParams).width

    private fun Int.dp(activity: WorkbenchActivity): Int =
        (this * activity.resources.displayMetrics.density).toInt()

    /**
     * #303: measure the pill at the phone's content width (412 dp window less
     * the page's 16-dp insets each side, 380 dp) and lay it out, so the
     * FlexRow's real placements become readable through `child.top`.
     */
    private fun measurePill(activity: WorkbenchActivity, pill: FlexRow) {
        val width = 380.dp(activity)
        pill.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        pill.layout(0, 0, pill.measuredWidth, pill.measuredHeight)
    }

    private fun View.hasNonZeroWeight(): Boolean {
        val lp = layoutParams
        return lp is LinearLayout.LayoutParams && lp.weight > 0f
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp")
    fun `the top bar is one flex pill with flat 48dp children in sketch order`() {
        val activity = launch()
        val pill = activity.rawPill()

        assertThat(pill.flexWrap).isTrue()
        val order = (0 until pill.childCount).map { pill.getChildAt(it).id }
        assertThat(order).containsExactly(
            R.id.raw_bar_toggle,
            R.id.raw_bar_language,
            R.id.raw_bar_promote,
            R.id.raw_bar_polish,
            R.id.raw_bar_row_line,
            R.id.raw_bar_wrap,
            R.id.raw_bar_copy,
            R.id.bar_share_pick,
            R.id.bar_share_direct,
        ).inOrder()
        for (id in listOf(
            R.id.raw_bar_toggle,
            R.id.raw_bar_promote,
            R.id.raw_bar_polish,
            R.id.raw_bar_wrap,
            R.id.raw_bar_copy,
            R.id.bar_share_pick,
            R.id.bar_share_direct,
        )) {
            val child = activity.inRaw(id)
            assertThat(child.fixedSquareDp()).isEqualTo(48.dp(activity))
            assertThat(child.hasNonZeroWeight()).isFalse()
        }
        // The language is the one variable-width child (wrap_content, no weight),
        // 56-dp floor, and its label is a contentDescription (no hint).
        val language = activity.inRaw(R.id.raw_bar_language)
        assertThat((language.layoutParams as ViewGroup.LayoutParams).width)
            .isEqualTo(ViewGroup.LayoutParams.WRAP_CONTENT)
        assertThat((language as android.widget.TextView).minWidth)
            .isAtLeast(56.dp(activity))
        assertThat(language.hint).isNull()
        assertThat(language.contentDescription.toString()).isEqualTo("Target language")
        // The share pair is visible from the start (the #270 dummy).
        assertThat(activity.inRaw(R.id.bar_share_direct).visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp")
    fun `a remembered share logo keeps the flat raw pair and shows the logo`() {
        val activity = launch()
        activity.showShareLogo()

        val direct = activity.inRaw(R.id.bar_share_direct)
        assertThat(direct.visibility).isEqualTo(View.VISIBLE)
        assertThat((direct as android.widget.ImageView).imageTintList).isNull()
        assertThat(activity.inRaw(R.id.bar_share_pick).fixedSquareDp())
            .isEqualTo(48.dp(activity))
        assertThat(activity.rawPill().flexWrap).isTrue()
    }

    /**
     * #303: in portrait the row-break hairline is visible inside the pill,
     * and the FlexRow wraps the eight controls into EXACTLY two lines (the
     * full-width line sits alone between polish and wrap): row 1 = toggle ·
     * language · promote · polish, row 2 = wrap · copy · share pick · share
     * direct. Landscape keeps the hairline GONE (one wrapping line as before).
     */
    @Test
    @Config(qualifiers = "w412dp-h892dp-port")
    fun `portrait shows the row line and splits the pill into two rows`() {
        val activity = launch()
        val pill = activity.rawPill()
        val line = activity.inRaw(R.id.raw_bar_row_line)
        assertThat(line.visibility).isEqualTo(View.VISIBLE)
        assertThat((line.layoutParams as ViewGroup.LayoutParams).width)
            .isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
        assertThat(line.layoutParams.height).isEqualTo(1.dp(activity))

        val children = (0 until pill.childCount).map { pill.getChildAt(it) }
        // The line shares row 1's y-offset with nobody: the four controls
        // before it sit on one row, the four after it on the next.
        measurePill(activity, pill)
        val tops = children.map { it.top }
        val row1 = tops.subList(0, 4)
        assertThat(row1.distinct()).hasSize(1)
        assertThat(tops[4]).isGreaterThan(row1.first())
        val row2 = tops.subList(5, 9)
        assertThat(row2.distinct()).hasSize(1)
        // The line itself sits alone in its own row between the two control
        // lines: row 2 starts below it.
        assertThat(row2.first()).isGreaterThan(tops[4])
    }

    @Test
    @Config(qualifiers = "w892dp-h412dp-land")
    fun `landscape keeps the row line gone`() {
        val activity = launch()

        assertThat(activity.inRaw(R.id.raw_bar_row_line).visibility).isEqualTo(View.GONE)
        assertThat(activity.rawPill().flexWrap).isTrue()
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp")
    fun `the bar root carries fine lines above and below and the page-colour mask`() {
        val activity = launch()
        val bar = activity.findViewById<View>(R.id.raw_bar_top)

        assertThat(bar).isInstanceOf(LinearLayout::class.java)
        assertThat((bar as LinearLayout).orientation).isEqualTo(LinearLayout.VERTICAL)
        val topLine = activity.inRaw(R.id.raw_bar_top_line)
        val bottomLine = activity.inRaw(R.id.raw_bar_bottom_line)
        assertThat(topLine.layoutParams.height).isEqualTo(2.dp(activity))
        assertThat(bottomLine.layoutParams.height).isEqualTo(2.dp(activity))
        // The lines are the first and last children of the bar.
        val order = (0 until bar.childCount).map { bar.getChildAt(it).id }
        assertThat(order).containsExactly(
            R.id.raw_bar_top_line,
            R.id.raw_bar_one_pill,
            R.id.raw_bar_bottom_line,
        ).inOrder()
    }
}
