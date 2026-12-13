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
 * #265 (epic #249, rule 10): `ui/RawBar` CARRIES OUT the arrangement its rule
 * chose. The rule itself is tested with numbers ([WorkbenchBarPolicyTest]) —
 * Robolectric cannot measure text at all: `Paint.measureText` returns the same
 * 18.0 for "en" and for a 40-character sentence (measured 2026-12-10), so a
 * text-driven wrap case is not writable in the harness (`pitfalls/testing.md`).
 *
 * What IS deterministic is the width arithmetic: FIVE 48-dp columns (#270:
 * the share dummy keeps the fifth slot alive on a fresh install) plus the
 * 56-dp language floor need 296 dp inside the pill. The displays below sit
 * clearly on either side, and remembering a share app swaps the dummy for a
 * logo without moving the count — the same two states the A03 meets on the
 * owner's desk.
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

    private fun WorkbenchActivity.pill(): LinearLayout =
        findViewById<View>(R.id.raw_bar_top) as LinearLayout

    private fun WorkbenchActivity.inBar(childId: Int): View =
        findViewById<View>(R.id.raw_bar_top).findViewById(childId)

    private fun View.weight(): Float =
        (layoutParams as LinearLayout.LayoutParams).weight

    private fun View.width(): Int = (layoutParams as LinearLayout.LayoutParams).width

    @Test
    @Config(qualifiers = "w412dp-h892dp")
    fun `a wide phone keeps the pill in one row with the language taking the rest`() {
        val activity = launch()

        // Five columns (#270: the dummy is the fifth) leave the language far
        // more than its floor: ONE row.
        assertThat(activity.pill().orientation).isEqualTo(LinearLayout.HORIZONTAL)
        assertThat(activity.inBar(R.id.raw_bar_language).width()).isEqualTo(0)
        assertThat(activity.inBar(R.id.raw_bar_language).weight()).isEqualTo(1f)
        // The action row hugs its natural 48-dp buttons, which are squares again.
        assertThat(activity.inBar(R.id.raw_bar_actions).width())
            .isEqualTo(ViewGroup.LayoutParams.WRAP_CONTENT)
        assertThat(activity.inBar(R.id.raw_bar_polish).weight()).isEqualTo(0f)
        assertThat(activity.inBar(R.id.raw_bar_polish).width())
            .isEqualTo(activity.resources.displayMetrics.density.toInt() * 48)
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp")
    fun `a narrow phone wraps the pill after the language choice`() {
        val activity = launch()
        // The A03 case: FIVE 48-dp columns (240 dp, the #270 dummy is the
        // fifth) beside a language floor of 56 dp — 296 dp against the ~276 dp
        // inside a 320-dp pill. The logo test below proves the dummy counts
        // exactly like the real logo.

        assertThat(activity.pill().orientation).isEqualTo(LinearLayout.VERTICAL)
        // Row 1 still hands the rest of its width to the language …
        assertThat(activity.inBar(R.id.raw_bar_language).weight()).isEqualTo(1f)
        // … and row 2 is a full line of equal columns.
        assertThat(activity.inBar(R.id.raw_bar_actions).width())
            .isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
        for (childId in listOf(R.id.raw_bar_polish, R.id.raw_bar_copy)) {
            assertThat(activity.inBar(childId).width()).isEqualTo(0)
            assertThat(activity.inBar(childId).weight()).isEqualTo(1f)
        }
        // #264/#265/#270: the pair ALWAYS spans both slots — dummy or logo.
        assertThat(activity.inBar(R.id.raw_bar_share).weight()).isEqualTo(2f)
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp")
    fun `a remembered share logo keeps the wide pill in one row and widens the pair`() {
        val activity = launch()
        // 240 dp of columns + 56 dp floor = 296 dp against ~368 dp: still one
        // row — the logo counts exactly like the dummy it replaces (#270).
        activity.showShareLogo()

        assertThat(activity.pill().orientation).isEqualTo(LinearLayout.HORIZONTAL)
        // In the one-row pill the pair is natural width (two 48-dp squares)…
        assertThat(activity.inBar(R.id.raw_bar_share).width())
            .isEqualTo(ViewGroup.LayoutParams.WRAP_CONTENT)
        assertThat(activity.inBar(R.id.bar_share_pick).width())
            .isEqualTo(activity.resources.displayMetrics.density.toInt() * 48)
        // … and the stroke between glyph and logo comes from the pair's own row.
        assertThat(activity.inBar(R.id.raw_bar_share))
            .isInstanceOf(DividedRow::class.java)
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp")
    fun `the polished bar spreads its buttons as columns`() {
        val activity = launch()

        // #288: ONE Polished bar, and no access button — four slots, one of
        // them double, so five equal columns.
        val bar = activity.findViewById<View>(R.id.polished_bar_bottom)
        for (childId in listOf(
            R.id.polished_bar_trash,
            R.id.polished_bar_promote,
            R.id.polished_bar_copy,
        )) {
            val column = bar.findViewById<View>(childId)
            assertThat(column.width()).isEqualTo(0)
            assertThat(column.weight()).isEqualTo(1f)
        }
        // #270: the pair ALWAYS spans two columns — the dummy keeps the
        // second slot alive before the first pick (#264).
        assertThat(bar.findViewById<View>(R.id.polished_bar_share).weight()).isEqualTo(2f)

        // The logo swaps in without moving the count (#270).
        activity.showShareLogo()
        assertThat(bar.findViewById<View>(R.id.polished_bar_share).weight()).isEqualTo(2f)
    }

    /**
     * #288: the SEAM bar carries NINE slots (the Raw head and actions plus ✕/⇧),
     * so it must wrap into two rows even on a window where the Raw bar itself
     * still fits on one line — the two extra fixed columns are what the wrap
     * rule counts. 400 dp is exactly that window: the Raw pill needs
     * 48·5 + 44 + 56 = 340 px inside 356, the seam bar 48·7 + 44 + 56 = 436.
     */
    @Test
    @Config(qualifiers = "w400dp-h892dp")
    fun `the seam bar wraps where the raw bar still fits one row`() {
        val activity = launch()

        val top = activity.findViewById<View>(R.id.raw_bar_top) as LinearLayout
        val seam = activity.findViewById<View>(R.id.raw_bar_middle) as LinearLayout

        assertThat(top.orientation).isEqualTo(LinearLayout.HORIZONTAL)
        assertThat(seam.orientation).isEqualTo(LinearLayout.VERTICAL)
        // Two rows: the action line spans the pill and its six targets are
        // equal columns — the action module takes four of them.
        val actionsRow = seam.findViewById<View>(R.id.middle_bar_actions)
        assertThat(actionsRow.width()).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
        assertThat(seam.findViewById<View>(R.id.raw_bar_actions).weight()).isEqualTo(4f)
        for (childId in listOf(R.id.middle_bar_trash, R.id.middle_bar_promote)) {
            assertThat(seam.findViewById<View>(childId).width()).isEqualTo(0)
            assertThat(seam.findViewById<View>(childId).weight()).isEqualTo(1f)
        }
    }
}
