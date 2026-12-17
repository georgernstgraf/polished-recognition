package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * #295 Q3/Q4/Q5/Q6: the Raw bar's trash deletes the WHOLE dictation
 * (Raw + Polished + stored entry) — touch and hold only; a tap deletes
 * nothing and shows the hint toast. Disabled on the empty compose slot, a
 * leftover page and while a polish runs; the compose slot clears in memory
 * only; a running take/controller stays untouched.
 */
@RunWith(RobolectricTestRunner::class)
class WorkbenchTrashTest {

    private val context get() = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
    private val journal get() = context.fragmentJournal
    private val leftoverSession = "20260101-1200-bbbbbbbb"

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

    private fun seedLeftover() {
        val audio = File(context.cacheDir, "seed-$leftoverSession.wav")
            .apply { writeBytes(ByteArray(64)) }
        journal.writePending(
            leftoverSession,
            FragmentJournal.FragmentRecord(index = 0, durationMs = 7_000L, preRollMs = 1_000L),
            audio
        )
        journal.markFailed(leftoverSession, 0, "HTTP 401", failureClass = "AUTH", httpCode = 401)
    }

    private fun WorkbenchActivity.showNewest() = findViewById<View>(R.id.workbench_next).performClick()

    private fun WorkbenchActivity.trash(): ImageButton =
        findViewById<View>(R.id.raw_bar_top).findViewById(R.id.raw_bar_trash)

    private fun WorkbenchActivity.raw() = findViewById<EditText>(R.id.workbench_raw)
    private fun WorkbenchActivity.polished() = findViewById<TextView>(R.id.workbench_polished)
    private fun WorkbenchActivity.position() =
        findViewById<TextView>(R.id.workbench_position).text.toString()

    @Test
    fun `the trash button carries the gesture wording as description and tooltip`() {
        val activity = launch()
        val button = activity.trash()
        assertThat(button.contentDescription.toString())
            .isEqualTo("Delete the whole dictation — touch and hold")
        assertThat(button.tooltipText.toString())
            .isEqualTo("Delete the whole dictation — touch and hold")
    }

    @Test
    fun `a tap on the trash deletes nothing and shows the hint toast`() {
        val store = seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        idle()

        activity.trash().performClick()
        idle()

        assertThat(store.loadAll().map { it.raw }).containsExactly("filler", "raw text")
        assertThat(activity.position()).isEqualTo("2 / 2")
        assertThat(activity.toastStripText().toString())
            .isEqualTo("Touch and hold this button to delete the whole dictation.")
        // The tap never opens a confirmation dialog either.
        assertThat(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()).isNull()
    }

    @Test
    fun `a long-press deletes the whole stored dictation and falls back to the compose slot`() {
        val store = seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        idle()

        assertThat(activity.trash().performLongClick()).isTrue()
        idle()

        // The stored entry is gone from disk; the other dictation survives.
        assertThat(store.loadAll().map { it.raw }).containsExactly("filler")
        // The deleted page falls back to a fresh compose slot with empty fields.
        assertThat(activity.position()).isEqualTo("new")
        assertThat(activity.raw().text.toString()).isEmpty()
        assertThat(activity.polished().text.toString()).isEmpty()
        assertThat(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()).isNull()
    }

    @Test
    fun `a long-press in the compose slot clears only the in-memory slot`() {
        val store = seed("stored")
        val activity = launch()
        activity.raw().setText("compose draft")
        activity.polished().text = "compose polished"
        idle()
        // The compose slot is the shown page and carries raw text → enabled.
        assertThat(activity.trash().isEnabled).isTrue()

        assertThat(activity.trash().performLongClick()).isTrue()
        idle()

        assertThat(activity.position()).isEqualTo("new")
        assertThat(activity.raw().text.toString()).isEmpty()
        assertThat(activity.polished().text.toString()).isEmpty()
        // No store call: the stored entry is untouched and no compose entry was created.
        assertThat(store.loadAll().map { it.raw }).containsExactly("stored")
    }

    @Test
    fun `the trash is disabled on the empty compose slot and on a leftover page`() {
        val empty = launch()
        assertThat(empty.trash().isEnabled).isFalse()

        seedLeftover()
        val leftover = launch()
        leftover.showNewest()
        idle()
        assertThat(leftover.position()).isEqualTo("1 / 1")
        assertThat(leftover.trash().isEnabled).isFalse()
    }

    @Test
    fun `the trash is enabled on a stored raw dictation and disabled while polishing`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        idle()
        assertThat(activity.trash().isEnabled).isTrue()

        // A polish in flight disables the delete (Q6).
        val gate = CompletableDeferred<Result<String>>()
        activity.polishRunner = { _, _ -> gate.await() }
        activity.summaryRunner = { Result.success("headline") }
        activity.findViewById<View>(R.id.raw_bar_top)
            .findViewById<View>(R.id.raw_bar_polish).performClick()
        idle()
        assertThat(activity.trash().isEnabled).isFalse()

        gate.complete(Result.success("polished"))
        idle()
        assertThat(activity.trash().isEnabled).isTrue()
    }

    @Test
    fun `a long-press leaves a running take and the controller untouched`() {
        val store = seed("raw text")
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
            assertThat(activity.trash().performLongClick()).isTrue()
            idle()

            assertThat(store.loadAll()).isEmpty()
            assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        } finally {
            controller.cancel()
        }
    }
}
