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
 * #295: `ui/RawBar`/`ui/PolishedBar` carry out the design sketch — the Raw
 * bar is ONE `ui/FlexRow` pill `raw_bar_one_pill` with flat 48-dp children,
 * the Polished bar one `ui/FlexRow` (`wrap=false`) with three fixed squares
 * and the share module. The wrap/space-between arithmetic itself is pinned
 * with numbers in [FlexRowPolicyTest] (Robolectric cannot measure text, see
 * `pitfalls/testing.md`); here the structure of the inflated bars is checked.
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
    fun `the raw bar is one flex pill with flat 48dp children`() {
        val activity = launch()
        val pill = activity.rawPill()

        assertThat(pill.flexWrap).isTrue()
        // Flat children in sketch order, all fixed 48-dp squares (no weights).
        val order = (0 until pill.childCount).map { pill.getChildAt(it).id }
        assertThat(order).containsExactly(
            R.id.raw_bar_toggle,
            R.id.raw_bar_language,
            R.id.raw_bar_wrap,
            R.id.raw_bar_trash,
            R.id.raw_bar_copy,
            R.id.raw_bar_polish,
            R.id.bar_share_pick,
            R.id.bar_share_direct,
        ).inOrder()
        for (id in listOf(
            R.id.raw_bar_toggle,
            R.id.raw_bar_wrap,
            R.id.raw_bar_trash,
            R.id.raw_bar_copy,
            R.id.raw_bar_polish,
            R.id.bar_share_pick,
            R.id.bar_share_direct,
        )) {
            val child = activity.inRaw(id)
            assertThat(child.fixedSquareDp()).isEqualTo(48.dp(activity))
            assertThat(child.hasNonZeroWeight()).isFalse()
        }
        // The language is the one variable-width child (wrap_content, no weight).
        val language = activity.inRaw(R.id.raw_bar_language)
        assertThat((language.layoutParams as ViewGroup.LayoutParams).width)
            .isEqualTo(ViewGroup.LayoutParams.WRAP_CONTENT)
        assertThat((language as android.widget.TextView).minWidth)
            .isAtLeast(56.dp(activity))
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
        // The glyph still sits in its fixed 48-dp square.
        assertThat(activity.inRaw(R.id.bar_share_pick).fixedSquareDp())
            .isEqualTo(48.dp(activity))
        assertThat(activity.rawPill().flexWrap).isTrue()
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp")
    fun `the polished bar is one nowrap flex row with fixed squares and the share module`() {
        val activity = launch()

        val bar = activity.findViewById<View>(R.id.polished_bar_bottom) as FlexRow
        assertThat(bar.flexWrap).isFalse()
        val order = (0 until bar.childCount).map { bar.getChildAt(it).id }
        assertThat(order).containsExactly(
            R.id.polished_bar_trash,
            R.id.polished_bar_promote,
            R.id.polished_bar_copy,
            R.id.polished_bar_share,
        ).inOrder()
        for (id in listOf(
            R.id.polished_bar_trash,
            R.id.polished_bar_promote,
            R.id.polished_bar_copy,
        )) {
            val child = bar.findViewById<View>(id)
            assertThat(child.fixedSquareDp()).isEqualTo(48.dp(activity))
            assertThat(child.hasNonZeroWeight()).isFalse()
        }
        // The share pair stays the ONE wrap_content module (96 dp = two squares).
        val share = bar.findViewById<View>(R.id.polished_bar_share)
        assertThat((share.layoutParams as ViewGroup.LayoutParams).width)
            .isEqualTo(ViewGroup.LayoutParams.WRAP_CONTENT)
        assertThat(share.findViewById<View>(R.id.bar_share_pick).fixedSquareDp())
            .isEqualTo(48.dp(activity))
        assertThat(share.findViewById<View>(R.id.bar_share_direct).fixedSquareDp())
            .isEqualTo(48.dp(activity))

        // The logo swaps in without changing the layout.
        activity.showShareLogo()
        assertThat(bar.flexWrap).isFalse()
        assertThat(share.findViewById<View>(R.id.bar_share_direct).visibility)
            .isEqualTo(View.VISIBLE)
    }
}
