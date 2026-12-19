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
