package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Spinner
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.SettingsStore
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.io.File

/**
 * #242 (epic #249, rule 3): the wrap-width spinner in the red pill shows and
 * writes the SAME `SettingsStore.wrapWidth` the Settings page's "Line wrap"
 * field writes — it is no second truth.
 *
 * What this pins, per task 6 of the issue:
 *  - the spinner shows 80, 120, 200, "off" — AND a stored 90 as its own entry;
 *  - a choice in the pill writes the store and mirrors into the other copy;
 *  - the display follows the setting on the next visible frame (task 4);
 *  - an open Settings draft blocks the pick instead of being overridden
 *    (task 3's conservative branch, see `WorkbenchActivity.chooseWrapWidth`);
 *  - the spinner is a fixed 48-dp child of the ONE Raw pill (#295).
 */
@RunWith(RobolectricTestRunner::class)
class WorkbenchWrapSpinnerTest {

    private val context get() = RuntimeEnvironment.getApplication() as PolishedRecognitionApp

    private fun store() = SettingsStore(context)

    @Before
    fun setUp() {
        context.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        File(context.filesDir, FragmentJournal.DIR_NAME).deleteRecursively()
        context.recoveryCoordinator.recordReplayFailures = false
        context.backgroundRecoveryStarted = true
        SettingsDraft.clear()
    }

    private fun controller(): ActivityController<WorkbenchActivity> {
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        return controller.setup()
    }

    private fun launch(): WorkbenchActivity = controller().get()

    private fun WorkbenchActivity.spinner(copy: Int = R.id.raw_bar_top): Spinner =
        findViewById<View>(copy).findViewById(R.id.raw_bar_wrap)

    private fun WorkbenchActivity.labels(copy: Int = R.id.raw_bar_top): List<String> {
        val adapter = spinner(copy).adapter
        return (0 until adapter.count).map { adapter.getItem(it) as String }
    }

    private fun WorkbenchActivity.shown(copy: Int = R.id.raw_bar_top): String? =
        spinner(copy).selectedItem as? String

    /**
     * The platform's own pick path: a dropdown row sets the selection and the
     * item-selected notification follows. Robolectric does not lay out on
     * `requestLayout`, so the test delivers the notification the layout pass
     * would deliver — the production listener is idempotent (a value it already
     * displays is no pick), so a platform-delivered notification plus this one
     * still write exactly once.
     */
    private fun WorkbenchActivity.pick(label: String, copy: Int = R.id.raw_bar_top) {
        val spinner = spinner(copy)
        val index = labels(copy).indexOf(label)
        assertThat(index).isAtLeast(0)
        spinner.setSelection(index, false)
        spinner.onItemSelectedListener?.onItemSelected(
            spinner,
            spinner.selectedView,
            index,
            index.toLong(),
        )
    }

    // ------------------------------------------------------------- the display

    @Test
    fun `the spinner shows the stored width and offers the four presets`() {
        val activity = launch()

        // The store's default is 80 (#81) — the pill must show exactly that.
        assertThat(activity.labels()).containsExactly("80", "120", "200", "off").inOrder()
        assertThat(activity.shown()).isEqualTo("80")
    }

    @Test
    fun `zero in the store shows as off`() {
        store().wrapWidth = 0

        val activity = launch()

        assertThat(activity.shown()).isEqualTo("off")
    }

    @Test
    fun `a stored 120 shows as 120`() {
        store().wrapWidth = 120

        assertThat(launch().shown()).isEqualTo("120")
    }

    @Test
    fun `a stored 90 stands as its own entry — never dressed up as a preset`() {
        store().wrapWidth = 90

        val activity = launch()

        assertThat(activity.labels()).containsExactly("80", "120", "200", "off", "90").inOrder()
        assertThat(activity.shown()).isEqualTo("90")
    }

    // --------------------------------------------------------------- the write

    @Test
    fun `a pick writes the one store and the spinner follows`() {
        val activity = launch()
        assertThat(store().wrapWidth).isEqualTo(SettingsStore.DEFAULT_WRAP_WIDTH)

        activity.pick("off")

        assertThat(store().wrapWidth).isEqualTo(0)
        assertThat(activity.shown()).isEqualTo("off")

        // And a number again.
        activity.pick("120")

        assertThat(store().wrapWidth).isEqualTo(120)
        assertThat(activity.shown()).isEqualTo("120")
    }

    @Test
    fun `picking the value that is already shown writes nothing new`() {
        store().wrapWidth = 120
        val activity = launch()

        activity.pick("120")

        assertThat(store().wrapWidth).isEqualTo(120)
    }

    // -------------------------------------------------- the setting is the truth

    @Test
    fun `a change in the settings shows on the next visible frame`() {
        val controller = controller()
        val activity = controller.get()

        // The Settings detour, in the plain case: the page wrote the store while
        // the Workbench was away (task 4).
        controller.pause()
        store().wrapWidth = 200
        controller.resume()

        assertThat(activity.shown()).isEqualTo("200")
    }

    // ------------------------------------------------- the open draft (task 3)

    @Test
    fun `an open settings draft blocks the pick instead of being overridden`() {
        // Settings holds a pending, unsaved global wrap width — reachable by
        // leaving Settings via Home from the Output Control sub-screen.
        SettingsDraft.wrapWidth = "90"
        val activity = launch()

        activity.pick("off")

        // Nothing was written, the draft is untouched, the pill keeps the truth.
        assertThat(store().wrapWidth).isEqualTo(SettingsStore.DEFAULT_WRAP_WIDTH)
        assertThat(SettingsDraft.wrapWidth).isEqualTo("90")
        assertThat(activity.shown()).isEqualTo("80")
    }

    // ------------------------------------------------ row 1, counted by #265

    @Test
    @Config(qualifiers = "w270dp-h480dp")
    fun `the spinner sits in the pill as a fixed 48dp slot`() {
        val activity = launch()

        // #295: the Raw bar is ONE FlexRow pill `raw_bar_one_pill`; the
        // spinner is one of its flat 48-dp children.
        val pill = activity.findViewById<View>(R.id.raw_bar_top)
            .findViewById<View>(R.id.raw_bar_one_pill)
        assertThat(pill).isInstanceOf(FlexRow::class.java)
        assertThat(pill.findViewById<View>(R.id.raw_bar_wrap)).isNotNull()
        val wrap = pill.findViewById<View>(R.id.raw_bar_wrap)
        assertThat((wrap.layoutParams as ViewGroup.LayoutParams).width)
            .isEqualTo((48 * activity.resources.displayMetrics.density).toInt())
        // #302 Q1: the spinner sits after ✦, before the merged copy.
        val pillRow = pill as ViewGroup
        assertThat((0 until pillRow.childCount).map { pillRow.getChildAt(it).id })
            .containsExactly(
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
        // #270: the share slot is visible from the start — as the DUMMY.
        val direct = pill.findViewById<View>(R.id.bar_share_direct)
        assertThat(direct.visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp")
    fun `the wide phone keeps the flat pill structure without weights`() {
        val activity = launch()

        val pill = activity.findViewById<View>(R.id.raw_bar_top)
            .findViewById<View>(R.id.raw_bar_one_pill) as FlexRow
        assertThat(pill.flexWrap).isTrue()
        val language = pill.findViewById<View>(R.id.raw_bar_language)
        assertThat((language.layoutParams as ViewGroup.LayoutParams).width)
            .isEqualTo(ViewGroup.LayoutParams.WRAP_CONTENT)
        val lp = language.layoutParams
        assertThat(lp is LinearLayout.LayoutParams && lp.weight > 0f).isFalse()
    }
}
