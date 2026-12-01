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
import java.io.File

/**
 * #232: the blink scope. ONLY the action row blinks — and the blink is an
 * ALPHA pulse (owner design decision, 2026-12-01: alpha changes ONLY, the
 * colour stays static), so the row fades between the same static red at
 * 30 % and 100 % opacity. The config row (gear, timer, language, checkbox)
 * and the transcript stay CALM: full opacity, static red while RECORDING,
 * the neutral base in every other state — a pause in the trough leaves no
 * red anywhere (#213).
 *
 * The states are REAL controller states, exactly like [ImeTranscriptTest]
 * (the paused take through the process-death snapshot, the live take through
 * its resume tap); the breath alpha is driven through the test seam
 * ([PolishedVoiceInputIME.breathAlpha]) and painted via `applyAlpha()`.
 */
@RunWith(RobolectricTestRunner::class)
class ImeBlinkScopeTest {

    /** An editor stub — the blink scope never touches the field. */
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
        app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        shadowOf(app as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        app.imeConfigChangeMs = 0L
        app.imeLastField = null
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
        CaptureThreadGuard.install()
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

    /** Puts the controller into a real PAUSED take with buffered audio. */
    private fun pauseViaSnapshot(durationMs: Long = 4200) {
        sessionFile("session.pcm").writeBytes(ByteArray(320))
        sessionFile("session.meta").writeText(
            "{\"durationMs\":$durationMs,\"sessionId\":\"s1\"," +
                "\"pausePackage\":\"com.example.chat\"}"
        )
        assertThat(controller.restore()).isTrue()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
    }

    private fun inputView() {
        rootView = service.onCreateInputView()
        service.onStartInputView(field(), false)
    }

    /** A real RECORDING take of THIS keyboard. */
    private fun liveRecording() {
        inputView()
        controller.transcriptEnabled = true
        pauseViaSnapshot()
        rootView.findViewById<ImageButton>(R.id.ime_pause_resume_button).performClick()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
    }

    private val pulse: Int
        get() = service.resources.getColor(R.color.recording_pulse_red)

    private val base: Int
        get() = service.resources.getColor(R.color.recording_text_primary)

    // ------------------------------------------------------------ blink row

    @Test
    fun `the blink is an alpha pulse - the colour stays static`() {
        liveRecording()

        // OWNER DESIGN DECISION (#232, 2026-12-01): the blink is produced
        // EXCLUSIVELY by alpha changes. Trough of the pulse: the action row
        // is dimmed, wearing the SAME static red it wears at the peak.
        service.breathAlpha = 0.3f
        service.applyAlpha()
        assertThat(
            rootView.findViewById<View>(R.id.ime_row_buttons).alpha
        ).isEqualTo(0.3f)
        assertThat(
            rootView.findViewById<ImageButton>(R.id.ime_send_button).imageTintList!!.defaultColor
        ).isEqualTo(pulse)

        // Peak of the pulse: full opacity, still the same red.
        service.breathAlpha = 1f
        service.applyAlpha()
        assertThat(
            rootView.findViewById<View>(R.id.ime_row_buttons).alpha
        ).isEqualTo(1f)
        assertThat(
            rootView.findViewById<ImageButton>(R.id.ime_send_button).imageTintList!!.defaultColor
        ).isEqualTo(pulse)
    }

    @Test
    fun `the config row and the transcript stay calm while the action row blinks`() {
        liveRecording()

        // A trough breath frame dims the blink row...
        service.breathAlpha = 0.3f
        service.applyAlpha()
        assertThat(rootView.findViewById<View>(R.id.ime_row_top).alpha).isEqualTo(1f)
        assertThat(
            rootView.findViewById<ImageButton>(R.id.ime_settings_button).imageTintList!!.defaultColor
        ).isEqualTo(pulse)
        assertThat(
            rootView.findViewById<TextView>(R.id.ime_rec_timer).currentTextColor
        ).isEqualTo(pulse)
        // #232 owner finding: the transcript is NEVER red — the calm
        // reading colour is the neutral base in every state.
        assertThat(
            rootView.findViewById<TextView>(R.id.dictation_transcript).currentTextColor
        ).isEqualTo(base)
        assertThat(
            rootView.findViewById<ImageButton>(R.id.ime_send_button).imageTintList!!.defaultColor
        ).isEqualTo(pulse)
        assertThat(
            rootView.findViewById<View>(R.id.ime_row_buttons).alpha
        ).isEqualTo(0.3f)

        // ...and the calm rows never follow the pulse.
        service.breathAlpha = 1f
        service.applyAlpha()
        assertThat(
            rootView.findViewById<ImageButton>(R.id.ime_settings_button).imageTintList!!.defaultColor
        ).isEqualTo(pulse)
        assertThat(
            rootView.findViewById<TextView>(R.id.ime_rec_timer).currentTextColor
        ).isEqualTo(pulse)
        assertThat(
            rootView.findViewById<TextView>(R.id.dictation_transcript).currentTextColor
        ).isEqualTo(base)
        assertThat(rootView.findViewById<View>(R.id.ime_row_top).alpha).isEqualTo(1f)
    }

    // -------------------------------------------------------- pause pins all

    @Test
    fun `a pause pins the neutral base everywhere - no red can freeze`() {
        liveRecording()
        service.breathAlpha = 0.3f // parked mid-trough: the worst case
        controller.pause("com.example.chat")
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)

        assertThat(rootView.findViewById<View>(R.id.ime_row_top).alpha).isEqualTo(1f)
        assertThat(rootView.findViewById<View>(R.id.ime_row_buttons).alpha).isEqualTo(1f)
        assertThat(
            rootView.findViewById<ImageButton>(R.id.ime_settings_button).imageTintList!!.defaultColor
        ).isEqualTo(base)
        assertThat(
            rootView.findViewById<ImageButton>(R.id.ime_send_button).imageTintList!!.defaultColor
        ).isEqualTo(base)
        assertThat(
            rootView.findViewById<TextView>(R.id.ime_rec_timer).currentTextColor
        ).isEqualTo(base)
        assertThat(
            rootView.findViewById<TextView>(R.id.dictation_transcript).currentTextColor
        ).isEqualTo(base)
    }
}
