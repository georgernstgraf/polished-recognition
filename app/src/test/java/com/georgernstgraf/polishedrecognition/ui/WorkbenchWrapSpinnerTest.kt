package com.georgernstgraf.polishedrecognition.ui

import android.view.View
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
 *  - the spinner sits in ROW 1 and the #265 wrap rule counts it (task 5).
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
        // BOTH copies (#250): the pill is included twice, the spinner is mirrored.
        assertThat(activity.labels(R.id.raw_bar_bottom)).containsExactly("80", "120", "200", "off").inOrder()
        assertThat(activity.shown(R.id.raw_bar_bottom)).isEqualTo("80")
    }

    @Test
    fun `zero in the store shows as off`() {
        store().wrapWidth = 0

        val activity = launch()

        assertThat(activity.shown()).isEqualTo("off")
        assertThat(activity.shown(R.id.raw_bar_bottom)).isEqualTo("off")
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
    fun `a pick writes the one store and both copies follow`() {
        val activity = launch()
        assertThat(store().wrapWidth).isEqualTo(SettingsStore.DEFAULT_WRAP_WIDTH)

        activity.pick("off")

        assertThat(store().wrapWidth).isEqualTo(0)
        assertThat(activity.shown()).isEqualTo("off")
        assertThat(activity.shown(R.id.raw_bar_bottom)).isEqualTo("off")

        // And a number again, from the second copy — the two are one control.
        activity.pick("120", copy = R.id.raw_bar_bottom)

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
        assertThat(activity.shown(R.id.raw_bar_bottom)).isEqualTo("200")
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
    fun `the spinner sits in row 1 and the wrap rule counts it`() {
        val activity = launch()

        // Row 1 holds the access button, the language and the spinner.
        val head = activity.findViewById<View>(R.id.raw_bar_top).findViewById<View>(R.id.raw_bar_head)
        assertThat(head.findViewById<View>(R.id.raw_bar_wrap)).isNotNull()

        // At 270 dp the pill's inside is ~226 dp: the FIVE 48-dp fixed columns
        // (#270: the share dummy keeps the fifth slot alive) already need
        // 240 dp, and the language floor pushes the total past it — the pill
        // wraps here regardless of the spinner; the spinner's 44-dp slot is
        // part of that same arithmetic (#242). The vertical orientation here
        // is the narrow phone's state.
        val pill = activity.findViewById<View>(R.id.raw_bar_top)
        val insidePx = pill.width - pill.paddingLeft - pill.paddingRight
        assertThat(insidePx).isLessThan(244) // five 48-dp columns alone outgrow it
        assertThat((pill as LinearLayout).orientation).isEqualTo(LinearLayout.VERTICAL)
        // #270: the share slot is visible from the start — as the DUMMY.
        val direct = activity.findViewById<View>(R.id.raw_bar_top)
            .findViewById<View>(R.id.bar_share_direct)
        assertThat(direct.visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp")
    fun `the wide phone still keeps row 1 in ONE row with the spinner`() {
        val activity = launch()

        assertThat((activity.findViewById<View>(R.id.raw_bar_top) as LinearLayout).orientation)
            .isEqualTo(LinearLayout.HORIZONTAL)
        // The language keeps the rest of row 1 beside the spinner.
        val language = activity.findViewById<View>(R.id.raw_bar_top)
            .findViewById<View>(R.id.raw_bar_language)
        assertThat((language.layoutParams as LinearLayout.LayoutParams).weight).isEqualTo(1f)
    }
}
