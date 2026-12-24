package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.widget.EditText
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.service.MaxHeightScrollView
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
 * #258/#303: tapping a COLLAPSED preview opens the field it stands for.
 *
 * - Raw opens in edit mode: focused and editable, but since #303 WITHOUT a
 *   keyboard request — the keyboard comes when the user taps a spot in the
 *   field. The request seam (`requestKeyboard`) is observed and must stay
 *   empty.
 * - Polished is a `TextView`: opened read-only, no focus, no keyboard.
 * - the field placeholder reacts like the preview it replaces.
 * - A leftover page has no text and never takes focus
 *   (`pitfalls/workbench.md`) — its section opens, nothing else.
 *
 * No assertion touches heights or text metrics: under Robolectric's legacy
 * graphics every text measures the same (`pitfalls/testing.md`).
 */
@RunWith(RobolectricTestRunner::class)
class WorkbenchPreviewTapTest {

    private val context get() = RuntimeEnvironment.getApplication() as PolishedRecognitionApp

    private val leftoverSession = "20260101-1200-bbbbbbbb"

    @Before
    fun setUp() {
        context.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        File(context.filesDir, FragmentJournal.DIR_NAME).deleteRecursively()
        context.recoveryCoordinator.recordReplayFailures = false
        context.backgroundRecoveryStarted = true
    }

    private fun seed(vararg texts: String): DictationStore {
        val store = DictationStore(context, fifoSize = { 10 })
        texts.forEach { store.append(it) }
        return store
    }

    /** #188: a dead token (AUTH) keeps the auto path off the network. */
    private fun seedLeftover(sessionId: String = leftoverSession) {
        val audio = File(context.cacheDir, "seed-$sessionId.wav")
            .apply { writeBytes(ByteArray(64)) }
        context.fragmentJournal.writePending(
            sessionId,
            FragmentJournal.FragmentRecord(index = 0, durationMs = 7_000L, preRollMs = 1_000L),
            audio
        )
        context.fragmentJournal.markFailed(sessionId, 0, "HTTP 401", failureClass = "AUTH", httpCode = 401)
    }

    private fun launch(): WorkbenchActivity {
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        return controller.setup().get().also { idle() }
    }

    private fun idle() =
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

    private fun WorkbenchActivity.raw() = findViewById<EditText>(R.id.workbench_raw)

    private fun WorkbenchActivity.rawPreviewScroll() =
        findViewById<MaxHeightScrollView>(R.id.workbench_raw_preview_scroll)

    private fun WorkbenchActivity.visible(id: Int) =
        findViewById<View>(id).visibility == View.VISIBLE

    /** ◀/▶ enter the ring at the newest page (one stored entry is enough). */
    private fun WorkbenchActivity.showNewest() = findViewById<View>(R.id.workbench_next).performClick()

    @Test
    fun `a tap on the collapsed raw preview opens the field with focus but no keyboard`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        val requests = mutableListOf<View>()
        activity.requestKeyboard = { requests += it }
        // #270 finding 13: the entry already rests collapsed — the tap alone
        // is the door.
        assertThat(activity.raw().isEnabled).isFalse()

        activity.rawPreviewScroll().performClick()

        assertThat(activity.visible(R.id.workbench_raw)).isTrue()
        assertThat(activity.visible(R.id.workbench_raw_preview_scroll)).isFalse()
        assertThat(activity.raw().isEnabled).isTrue()
        assertThat(activity.raw().hasFocus()).isTrue()
        // #303: opening the field asks for NO keyboard — it comes when the
        // user taps a spot inside the field.
        assertThat(requests).isEmpty()
        // Collapsing is not an edit: the text is untouched.
        assertThat(activity.raw().text.toString()).isEqualTo("raw text")

        // Raw is already open — a second tap changes nothing.
        activity.rawPreviewScroll().performClick()
        assertThat(requests).isEmpty()
    }

    @Test
    fun `a tap on the open polished text collapses it`() {
        val store = seed("filler", "raw text")
        store.updatePolished(store.loadAll().last().id, "polished text")
        val activity = launch()
        activity.showNewest()
        val requests = mutableListOf<View>()
        activity.requestKeyboard = { requests += it }

        // Open through the preview, then close through the TEXT (#288 Q1).
        activity.findViewById<View>(R.id.workbench_polished_preview).performClick()
        assertThat(activity.visible(R.id.workbench_polished)).isTrue()

        activity.findViewById<View>(R.id.workbench_polished).performClick()

        assertThat(activity.visible(R.id.workbench_polished)).isFalse()
        assertThat(activity.visible(R.id.workbench_polished_preview)).isTrue()
        // The tap toggles the state and nothing else: no keyboard, no focus,
        // and Raw is left exactly as it was.
        assertThat(requests).isEmpty()
        assertThat(activity.raw().hasFocus()).isFalse()
        assertThat(activity.visible(R.id.workbench_raw)).isFalse()
    }

    /**
     * The counter-proof to the owner's decision (#288 Q1): Raw opens on a tap
     * and closes ONLY through the chevron — a tap into the open field is the
     * caret, never a collapse.
     */
    @Test
    fun `a tap on the open raw field does not collapse it`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()

        activity.rawPreviewScroll().performClick()
        assertThat(activity.visible(R.id.workbench_raw)).isTrue()

        activity.raw().performClick()

        assertThat(activity.visible(R.id.workbench_raw)).isTrue()
        assertThat(activity.raw().isEnabled).isTrue()
    }

    @Test
    fun `a tap on the raw None-Yet placeholder opens the field too`() {
        val activity = launch()
        val requests = mutableListOf<View>()
        activity.requestKeyboard = { requests += it }
        assertThat(activity.visible(R.id.workbench_none_yet_raw)).isTrue()

        activity.findViewById<View>(R.id.workbench_none_yet_raw).performClick()

        assertThat(activity.visible(R.id.workbench_raw)).isTrue()
        assertThat(activity.visible(R.id.workbench_raw_preview_scroll)).isFalse()
        assertThat(activity.raw().hasFocus()).isTrue()
        // #303: opening the field asks for NO keyboard.
        assertThat(requests).isEmpty()
    }

    @Test
    fun `a tap on the collapsed polished preview opens polished only - no focus, no keyboard`() {
        val store = seed("filler", "raw text")
        store.updatePolished(store.loadAll().last().id, "polished text")
        val activity = launch()
        activity.showNewest()
        val requests = mutableListOf<View>()
        activity.requestKeyboard = { requests += it }
        assertThat(activity.visible(R.id.workbench_polished)).isFalse()
        assertThat(activity.visible(R.id.workbench_polished_preview_scroll)).isTrue()

        activity.findViewById<View>(R.id.workbench_polished_preview).performClick()

        assertThat(activity.visible(R.id.workbench_polished)).isTrue()
        assertThat(activity.visible(R.id.workbench_polished_preview)).isFalse()
        // Polished is a TextView: no keyboard, and Raw is left exactly as it
        // was (#270 finding 13: the entry rests collapsed, unfocused).
        assertThat(requests).isEmpty()
        assertThat(activity.visible(R.id.workbench_raw)).isFalse()
        assertThat(activity.raw().hasFocus()).isFalse()
    }

    @Test
    fun `a tap on the polished None-Yet placeholder opens polished only`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        val requests = mutableListOf<View>()
        activity.requestKeyboard = { requests += it }
        assertThat(activity.visible(R.id.workbench_none_yet_polished)).isTrue()

        activity.findViewById<View>(R.id.workbench_none_yet_polished).performClick()

        assertThat(activity.visible(R.id.workbench_polished)).isTrue()
        assertThat(activity.visible(R.id.workbench_none_yet_polished)).isFalse()
        assertThat(requests).isEmpty()
        // #270 finding 13: Raw rests collapsed and unfocused — opening
        // Polished never touches it.
        assertThat(activity.raw().hasFocus()).isFalse()
    }

    @Test
    fun `a tap on the raw preview of a leftover page opens no focus and no keyboard`() {
        seedLeftover()
        val activity = launch()
        activity.showNewest()
        val requests = mutableListOf<View>()
        activity.requestKeyboard = { requests += it }
        assertThat(activity.raw().isEnabled).isFalse()

        activity.rawPreviewScroll().performClick()

        // The page carries no text: the section may open, the field stays
        // read-only and never takes focus or a keyboard (pitfalls/workbench.md).
        assertThat(activity.raw().isEnabled).isFalse()
        assertThat(activity.raw().isFocusable).isFalse()
        assertThat(activity.raw().hasFocus()).isFalse()
        assertThat(requests).isEmpty()
    }
}
