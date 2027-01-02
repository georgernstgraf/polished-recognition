package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageButton
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.testing.CaptureThreadGuard
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import com.georgernstgraf.polishedrecognition.ui.Toasts

/**
 * #192 (owner): "fresh idle should advance to a parked at 00:00."
 * #201/#204 (owner): the bar must look like a plain PAUSE at 0:00 — the timer
 * is its only text, no sentence explains the new-take button.
 *
 * There is exactly ONE bar with nothing buffered: the EMPTY look — nothing to
 * send, a live new-take button that starts a take, and the timer at `0:00`.
 * #277 removed the #177 post-send park (the keyboard closes after a send
 * instead), so this bar is simply "no take", with no flag and no auto-start
 * suppression behind it.
 *
 * Why one bar and not two: a control may only be live when pressing it has an
 * effect. Before #192, fresh idle had a live-looking plane (disabled) and a
 * pause glyph that did nothing, while the parked bar had the resume glyph —
 * two looks for the same "nothing buffered" state, one of which read as a
 * deep pause. #334 converged the look: IDLE draws the same calm indicator as
 * PAUSED.
 */
@RunWith(RobolectricTestRunner::class)
class ImeNoTakeBarTest {

    /** The start path is counted, not executed (a live take is poisonous under Robolectric). */
    private class RecordingIme : PolishedVoiceInputIME() {
        var startCalls = 0

        // The readable world: the held-delivery path is pinned by
        // `ImeHeldDeliveryTest` (which starts unreadable).
        override fun fieldReadable(): Boolean = true

        override fun startIfPermitted() {
            startCalls++
        }

        // #277: a readable send closes the keyboard; the platform IMM path is
        // meaningless under Robolectric, so the call is swallowed here.
        override fun requestHideSelf(flags: Int) {
        }

        override fun insertResultText(text: String) {
        }
    }

    private lateinit var app: PolishedRecognitionApp
    private lateinit var service: RecordingIme

    private val controller: VoiceSessionController
        get() = app.voiceSessionController

    @Before
    fun setUp() {
        Toasts.cancelAll()
        app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        shadowOf(app as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        app.imeConfigChangeMs = 0L
        app.imeLastField = null
        service = Robolectric.buildService(RecordingIme::class.java).create().get()
    }

    @After
    fun tearDown() {
        if (controller.state != VoiceSessionController.State.IDLE) controller.cancel()
        service.onDestroy()
        // #198/#269: the guard is installed fork-wide; a throwable it captured fails THIS test.
        CaptureThreadGuard.restoreAndFail()
    }

    private fun field(fieldId: Int = 1) = EditorInfo().apply {
        packageName = "com.example.chat"
        this.fieldId = fieldId
    }

    /**
     * A fresh keyboard: nothing was dictated, nothing was sent — and the bar
     * IS the empty look: nothing buffered, the new-take button live, `0:00`.
     */
    @Test
    fun `a fresh idle bar looks like a plain pause at 0 00`() {
        val view = service.onCreateInputView()

        val resume = view.findViewById<ImageButton>(R.id.ime_pause_resume_button)
        val send = view.findViewById<ImageButton>(R.id.ime_send_button)
        val flush = view.findViewById<ImageButton>(R.id.ime_flush_button)
        val timer = view.findViewById<TextView>(R.id.ime_rec_timer)
        val stage = view.findViewById<TextView>(R.id.ime_stage_text)

        assertThat(controller.state).isEqualTo(VoiceSessionController.State.IDLE)
        // Nothing to send: the plane is disabled, not merely inert-looking.
        assertThat(send.isEnabled).isFalse()
        assertThat(flush.isEnabled).isFalse()
        // The new-take button is live and says what it does (a content description, not a line).
        assertThat(resume.isEnabled).isTrue()
        assertThat(resume.contentDescription)
            .isEqualTo(service.getString(R.string.ime_new_take_desc))
        // The buffered time reads 0:00 instead of being hidden.
        assertThat(timer.visibility).isEqualTo(View.VISIBLE)
        assertThat(timer.text.toString()).isEqualTo("0:00")
        // #201/#204: no explaining sentence — a paused take shows no stage
        // line either, and this bar must not look different from one.
        assertThat(stage.visibility).isEqualTo(View.GONE)
    }

    /**
     * A tap on the new-take button in fresh idle really starts a take — the whole point of
     * rendering it live (a live control without an effect is what the owner's
     * rule forbids).
     */
    @Test
    fun `a tap on the fresh idle resume starts a take`() {
        val view = service.onCreateInputView()
        service.onStartInputView(field(), false)

        view.findViewById<ImageButton>(R.id.ime_pause_resume_button).performClick()

        assertThat(service.startCalls).isEqualTo(1)
    }

    /**
     * After a send the bar is the same empty bar — one look, no park, no
     * suppression; the next bind records (F6 in #277).
     */
    @Test
    fun `after a send the same bar comes back unchanged`() {
        val view = service.onCreateInputView()
        service.onStartInputView(field(), false)
        val resume = view.findViewById<ImageButton>(R.id.ime_pause_resume_button)
        val send = view.findViewById<ImageButton>(R.id.ime_send_button)
        val flush = view.findViewById<ImageButton>(R.id.ime_flush_button)
        val timer = view.findViewById<TextView>(R.id.ime_rec_timer)
        val stage = view.findViewById<TextView>(R.id.ime_stage_text)

        assertThat(stage.visibility).isEqualTo(View.GONE)

        service.handleCompletedSuccess(
            "Hallo Welt",
            VoiceSessionController.Event.Completed(result = Result.success("Hallo Welt"))
        )

        assertThat(send.isEnabled).isFalse()
        assertThat(flush.isEnabled).isFalse()
        assertThat(resume.isEnabled).isTrue()
        assertThat(resume.contentDescription)
            .isEqualTo(service.getString(R.string.ime_new_take_desc))
        assertThat(timer.visibility).isEqualTo(View.VISIBLE)
        assertThat(timer.text.toString()).isEqualTo("0:00")
        assertThat(stage.visibility).isEqualTo(View.GONE)
    }
}
