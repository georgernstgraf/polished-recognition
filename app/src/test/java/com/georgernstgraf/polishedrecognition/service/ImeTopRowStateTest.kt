package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.testing.CaptureThreadGuard
import com.georgernstgraf.polishedrecognition.ui.FlexRow
import com.georgernstgraf.polishedrecognition.ui.FlexRowPolicy
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import com.georgernstgraf.polishedrecognition.ui.Toasts

/**
 * #308: the IME top row is a `ui/FlexRow` (`space-between`) and its visible
 * composition is pinned per state, in portrait AND in the single landscape
 * row:
 *
 * - IDLE / RECORDING / PAUSED: Workbench button, timer (IDLE shows `0:00` and
 *   stays VISIBLE, #192), language field, LLM checkbox; stage text GONE;
 * - PROCESSING: only the Workbench button and the stage text in the top area
 *   (timer, language and LLM GONE; #308 N2: delete-word stays enabled, the
 *   other four bottom buttons are disabled); the stage text stays LEFT behind
 *   the Workbench button — the wrap-content head keeps `space-between` from
 *   pushing it to the right edge;
 * - the five bottom-row buttons stay visible in every state.
 *
 * In landscape all nine controls share the one non-wrapping FlexRow; the
 * PROCESSING row is the head (button + stage) plus the five buttons.
 */
@RunWith(RobolectricTestRunner::class)
class ImeTopRowStateTest {

    private object StubEditor : EditorPort {
        override fun textBefore(length: Int): CharSequence? = null
        override fun textAfter(length: Int): CharSequence? = null
        override fun commit(text: CharSequence) = Unit
        override fun deleteBefore(length: Int) = Unit
        override fun setComposing(text: CharSequence) = Unit
        override fun finishComposing() = Unit
        override fun selection(): EditorPort.Selection? = null
        override fun setSelection(start: Int, end: Int) = Unit
    }

    private class RecordingIme : PolishedVoiceInputIME() {
        override fun editorPort(): EditorPort = StubEditor
        override fun startIfPermitted() {}
        override fun insertResultText(text: String) {}
    }

    private lateinit var app: PolishedRecognitionApp
    private lateinit var service: RecordingIme
    private lateinit var rootView: View

    private val controller: VoiceSessionController
        get() = app.voiceSessionController

    @Before
    fun setUp() {
        Toasts.cancelAll()
        app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        shadowOf(app as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        app.imeConfigChangeMs = 0L
        app.imeLastField = null
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
        service = Robolectric.buildService(RecordingIme::class.java).create().get()
    }

    @After
    fun tearDown() {
        if (controller.state != VoiceSessionController.State.IDLE) controller.cancel()
        service.onDestroy()
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
        CaptureThreadGuard.restoreAndFail()
    }

    private fun sessionFile(name: String) = File(app.cacheDir, name)

    private fun field() = EditorInfo().apply {
        packageName = "com.example.chat"
        fieldId = 1
    }

    private fun inputView(): View {
        rootView = service.onCreateInputView()
        service.onStartInputView(field(), false)
        return rootView
    }

    private fun pauseViaSnapshot(durationMs: Long = 4200) {
        sessionFile("session.pcm").writeBytes(ByteArray(320))
        sessionFile("session.meta").writeText(
            "{\"durationMs\":$durationMs,\"sessionId\":\"s1\"," +
                "\"pausePackage\":\"com.example.chat\"}"
        )
        assertThat(controller.restore()).isTrue()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
    }

    private fun pause(): View {
        val view = inputView()
        controller.transcriptEnabled = true
        pauseViaSnapshot()
        return view
    }

    private fun resume(): View {
        val view = pause()
        view.findViewById<View>(R.id.ime_pause_resume_button).performClick()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        return view
    }

    private fun processing(): View {
        val view = resume()
        controller.stopAndTranscribe("com.example.chat")
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PROCESSING)
        return view
    }

    private fun layoutRoot(root: View) {
        val metrics = app.resources.displayMetrics
        root.measure(
            View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.AT_MOST),
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
    }

    private fun visibleRowChildren(row: ViewGroup): List<View> =
        (0 until row.childCount).map { row.getChildAt(it) }
            .filter { it.visibility == View.VISIBLE }

    private fun assertNormalTopVisibility(view: View) {
        assertThat(view.findViewById<View>(R.id.ime_workbench_button).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(view.findViewById<View>(R.id.ime_rec_timer).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(view.findViewById<View>(R.id.ime_language_spinner).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(view.findViewById<View>(R.id.ime_llm).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(view.findViewById<View>(R.id.ime_stage_text).visibility)
            .isEqualTo(View.GONE)
        for (id in listOf(
            R.id.ime_switch_button,
            R.id.ime_delete_word_button,
            R.id.ime_flush_button,
            R.id.ime_pause_resume_button,
            R.id.ime_send_button,
        )) {
            assertThat(view.findViewById<View>(id).visibility).isEqualTo(View.VISIBLE)
        }
    }

    private fun assertProcessingTopVisibility(view: View) {
        assertThat(view.findViewById<View>(R.id.ime_workbench_button).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(view.findViewById<View>(R.id.ime_stage_text).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(view.findViewById<View>(R.id.ime_rec_timer).visibility)
            .isEqualTo(View.GONE)
        assertThat(view.findViewById<View>(R.id.ime_language_spinner).visibility)
            .isEqualTo(View.GONE)
        assertThat(view.findViewById<View>(R.id.ime_llm).visibility)
            .isEqualTo(View.GONE)
        // #308 N2: the five buttons stay visible; only the word-delete button
        // stays enabled in PROCESSING (#90 — it edits the editor, not the take).
        for (id in listOf(
            R.id.ime_switch_button,
            R.id.ime_delete_word_button,
            R.id.ime_flush_button,
            R.id.ime_pause_resume_button,
            R.id.ime_send_button,
        )) {
            assertThat(view.findViewById<View>(id).visibility).isEqualTo(View.VISIBLE)
        }
        assertThat(view.findViewById<View>(R.id.ime_delete_word_button).isEnabled).isTrue()
        for (id in listOf(
            R.id.ime_switch_button,
            R.id.ime_flush_button,
            R.id.ime_pause_resume_button,
            R.id.ime_send_button,
        )) {
            assertThat(view.findViewById<View>(id).isEnabled).isFalse()
        }
    }

    // ------------------------------------------------------------ portrait

    @Test
    @Config(qualifiers = "w412dp-h892dp-port")
    fun `portrait shows button timer language and LLM in every live state`() {
        val idle = inputView()
        assertNormalTopVisibility(idle)
        val timer = idle.findViewById<android.widget.TextView>(R.id.ime_rec_timer)
        assertThat(timer.text.toString()).isEqualTo("0:00")

        val paused = pause()
        assertNormalTopVisibility(paused)
        paused.findViewById<View>(R.id.ime_pause_resume_button).performClick()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        assertNormalTopVisibility(paused)
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp-port")
    fun `portrait spaces the four live top controls evenly and left-packs the stage`() {
        val view = pause() // PAUSED: all four controls visible
        layoutRoot(view)
        val row = view.findViewById<FlexRow>(R.id.ime_row_top)
        assertThat(row.flexWrap).isTrue()
        val visible = visibleRowChildren(row)
        assertThat(visible.map { it.id }).containsExactly(
            R.id.ime_row_head,
            R.id.ime_rec_timer,
            R.id.ime_language_spinner,
            R.id.ime_llm,
        ).inOrder()

        // `space-between` per FlexRowPolicy: first at 0, last ends at the edge.
        val expected = FlexRowPolicy.positions(visible.map { it.measuredWidth }, row.width)
        for (i in visible.indices) {
            assertThat(visible[i].left).isEqualTo(expected[i])
        }
        assertThat(visible.last().right).isEqualTo(row.width)
        // The head is just the Workbench button while the stage is GONE.
        val head = view.findViewById<View>(R.id.ime_row_head)
        assertThat(head.measuredWidth).isEqualTo(
            view.findViewById<View>(R.id.ime_workbench_button).measuredWidth
        )
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp-port")
    fun `portrait PROCESSING shows only the button and the stage left behind it`() {
        val view = processing()
        assertProcessingTopVisibility(view)
        layoutRoot(view)
        val row = view.findViewById<FlexRow>(R.id.ime_row_top)
        val visible = visibleRowChildren(row)
        assertThat(visible.map { it.id }).containsExactly(R.id.ime_row_head)

        val workbench = view.findViewById<View>(R.id.ime_workbench_button)
        val stage = view.findViewById<View>(R.id.ime_stage_text)
        val density = app.resources.displayMetrics.density
        // Stage directly behind the button, NOT pushed to the right edge.
        assertThat(stage.left).isEqualTo(workbench.right + (8 * density).toInt())
        assertThat(stage.right).isLessThan(row.width)
        assertThat(workbench.left).isEqualTo(0)
    }

    // ----------------------------------------------------------- landscape

    @Test
    @Config(qualifiers = "w892dp-h412dp-land")
    fun `landscape shows all nine controls in the one row in every live state`() {
        val idle = inputView()
        assertNormalTopVisibility(idle)
        val row = idle.findViewById<FlexRow>(R.id.ime_row_top)
        assertThat(row.flexWrap).isFalse()

        val paused = pause()
        assertNormalTopVisibility(paused)
        paused.findViewById<View>(R.id.ime_pause_resume_button).performClick()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        assertNormalTopVisibility(paused)
    }

    @Test
    @Config(qualifiers = "w892dp-h412dp-land")
    fun `landscape PROCESSING keeps button stage and five buttons in the one row`() {
        val view = processing()
        assertProcessingTopVisibility(view)
        layoutRoot(view)
        val row = view.findViewById<FlexRow>(R.id.ime_row_top)
        assertThat(row.flexWrap).isFalse()
        val visible = visibleRowChildren(row)
        assertThat(visible.map { it.id }).containsExactly(
            R.id.ime_row_head,
            R.id.ime_switch_button,
            R.id.ime_delete_word_button,
            R.id.ime_flush_button,
            R.id.ime_pause_resume_button,
            R.id.ime_send_button,
        ).inOrder()

        // One line: every visible child shares the row's vertical centre.
        val centre = row.measuredHeight / 2
        for (child in visible) {
            val childCentre = child.top + child.measuredHeight / 2
            assertThat(kotlin.math.abs(childCentre - centre)).isAtMost(1)
        }
        // Stage directly behind the Workbench button inside the head.
        val workbench = view.findViewById<View>(R.id.ime_workbench_button)
        val stage = view.findViewById<View>(R.id.ime_stage_text)
        val density = app.resources.displayMetrics.density
        assertThat(stage.left).isEqualTo(workbench.right + (8 * density).toInt())
        assertThat(visible.first().left).isEqualTo(0)
        assertThat(visible.last().right).isEqualTo(row.width)
        for (i in 1 until visible.size) {
            assertThat(visible[i].left).isAtLeast(visible[i - 1].right)
        }
    }
}
