package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.widget.EditText
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * #302 Q7/Q11: the trash is gone (no manual delete of a whole dictation —
 * auto-eviction is the only deletion path). A LONG-PRESS in the open Polished
 * field or on its collapsed preview clears ONLY the polish; the summary
 * survives. A tap still toggles the field; an empty field / leftover is a
 * no-op.
 */
@RunWith(RobolectricTestRunner::class)
class WorkbenchTrashTest {

    private val context get() = RuntimeEnvironment.getApplication() as PolishedRecognitionApp

    @Before
    fun setUp() {
        context.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        File(context.filesDir, FragmentJournal.DIR_NAME).deleteRecursively()
        context.recoveryCoordinator.recordReplayFailures = false
        context.backgroundRecoveryStarted = true
        Toasts.cancelAll()
    }

    private fun idle() =
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

    private fun launch(): WorkbenchActivity {
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        return controller.setup().get().also { idle() }
    }

    private fun seed(vararg texts: String): DictationStore {
        val store = DictationStore(context, fifoSize = { 10 })
        texts.forEach { store.append(it) }
        return store
    }

    private fun seedPolished(
        raw: String = "raw text",
        polished: String = "polished text",
        summary: String = "the headline"
    ): DictationStore {
        val store = seed("filler", raw)
        val id = store.loadAll().last().id
        store.applyPolish(id, polished, summary, null)
        return store
    }

    private fun WorkbenchActivity.showNewest() =
        findViewById<View>(R.id.workbench_next).performClick()

    private fun WorkbenchActivity.polished() =
        findViewById<TextView>(R.id.workbench_polished)

    private fun WorkbenchActivity.raw() = findViewById<EditText>(R.id.workbench_raw)

    private fun WorkbenchActivity.position() =
        findViewById<TextView>(R.id.workbench_position).text.toString()

    private fun WorkbenchActivity.stamp() =
        findViewById<TextView>(R.id.workbench_stamp).text.toString()

    @Test
    fun `the trash is gone from the bar and no dictation delete remains`() {
        val activity = launch()
        val bar = activity.findViewById<View>(R.id.raw_bar_top)
        assertThat(activity.resources.getIdentifier("raw_bar_trash", "id", activity.packageName)).isEqualTo(0)
        assertThat(activity.resources.getIdentifier("polished_bar_bottom", "id", activity.packageName)).isEqualTo(0)
    }

    @Test
    fun `a long-press on the collapsed polished preview clears only the polish and keeps the summary`() {
        val store = seedPolished()
        val activity = launch()
        activity.showNewest()
        idle()
        assertThat(activity.stamp()).contains("the headline")

        val preview = activity.findViewById<View>(R.id.workbench_polished_preview)
        assertThat(preview.performLongClick()).isTrue()
        idle()

        val saved = store.loadAll().last()
        assertThat(saved.polished).isNull()
        assertThat(saved.summary).isEqualTo("the headline")
        assertThat(saved.raw).isEqualTo("raw text")
        assertThat(activity.polished().text.toString()).isEmpty()
        // The page stays; the summary still leads the when-line.
        assertThat(activity.position()).isEqualTo("2 / 2")
        assertThat(activity.stamp()).contains("the headline")
        assertThat(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()).isNull()
    }

    @Test
    fun `a long-press on the open polished text clears only the polish`() {
        val store = seedPolished()
        val activity = launch()
        activity.showNewest()
        idle()
        activity.findViewById<View>(R.id.workbench_polished_preview).performClick()
        assertThat(activity.polished().visibility).isEqualTo(View.VISIBLE)

        assertThat(activity.polished().performLongClick()).isTrue()
        idle()

        assertThat(store.loadAll().last().polished).isNull()
        assertThat(store.loadAll().last().summary).isEqualTo("the headline")
        assertThat(activity.polished().text.toString()).isEmpty()
    }

    @Test
    fun `a long-press on the preview scroller clears only the polish too`() {
        val store = seedPolished()
        val activity = launch()
        activity.showNewest()
        idle()

        val scroller = activity.findViewById<View>(R.id.workbench_polished_preview_scroll)
        assertThat(scroller.performLongClick()).isTrue()
        idle()

        assertThat(store.loadAll().last().polished).isNull()
        assertThat(store.loadAll().last().summary).isEqualTo("the headline")
    }

    @Test
    fun `a short tap on the open polished text still toggles without clearing`() {
        val store = seedPolished()
        val activity = launch()
        activity.showNewest()
        idle()
        activity.findViewById<View>(R.id.workbench_polished_preview).performClick()
        assertThat(activity.polished().visibility).isEqualTo(View.VISIBLE)

        activity.polished().performClick()
        idle()

        assertThat(activity.polished().visibility).isEqualTo(View.GONE)
        assertThat(store.loadAll().last().polished).isEqualTo("polished text")
        assertThat(store.loadAll().last().summary).isEqualTo("the headline")
    }

    @Test
    fun `a long-press with no polished text is a no-op`() {
        val store = seed("raw text")
        val activity = launch()
        activity.showNewest()
        idle()

        val preview = activity.findViewById<View>(R.id.workbench_polished_preview)
        assertThat(preview.isLongClickable).isFalse()
        preview.performLongClick()
        idle()
        assertThat(store.loadAll().last().polished).isNull()
        assertThat(store.loadAll().map { it.raw }).containsExactly("raw text")
    }

    @Test
    fun `a long-press in the compose slot clears only the in-memory polished text`() {
        val store = seed("stored")
        val activity = launch()
        val polishedField = activity.polished()
        polishedField.text = "compose polished"
        activity.raw().setText("compose draft")
        idle()
        assertThat(activity.position()).isEqualTo("new")

        val preview = activity.findViewById<View>(R.id.workbench_polished_preview)
        assertThat(preview.performLongClick()).isTrue()
        idle()

        assertThat(activity.polished().text.toString()).isEmpty()
        assertThat(activity.raw().text.toString()).isEqualTo("compose draft")
        assertThat(store.loadAll().map { it.raw }).containsExactly("stored")
    }

    @Test
    fun `a long-press leaves a running take and the controller untouched`() {
        val store = seedPolished()
        val controller = context.voiceSessionController
        try {
            try {
                controller.start { }
            } catch (_: Throwable) {
            }
            assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)

            val activity = launch()
            activity.showNewest()
            idle()
            val preview = activity.findViewById<View>(R.id.workbench_polished_preview)
            assertThat(preview.performLongClick()).isTrue()
            idle()

            assertThat(store.loadAll().last().polished).isNull()
            assertThat(store.loadAll().last().summary).isEqualTo("the headline")
            assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        } finally {
            controller.cancel()
        }
    }

    @Test
    fun `auto-eviction is the only deletion path and keeps the newest`() {
        val store = DictationStore(context, fifoSize = { 2 })
        store.append("first")
        store.append("second")
        store.append("third")
        assertThat(store.loadAll().map { it.raw }).containsExactly("second", "third").inOrder()
    }
}
