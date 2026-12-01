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
 * #232: the blink scope. ONLY the action row blinks — and it blinks as a
 * colour wave between two OPAQUE reds (nothing ever goes transparent, so the
 * red cannot composite into pink). The config row (gear, timer, language,
 * checkbox) and the transcript stay CALM: full opacity, static red while
 * RECORDING, the neutral base in every other state — a pause in the trough
 * leaves no red anywhere (#213).
 *
 * The states are REAL controller states, exactly like [ImeTranscriptTest]
 * (the paused take through the process-death snapshot, the live take through
 * its resume tap); the breath level is driven through the test seam
 * ([PolishedVoiceInputIME.breathLevel]) and painted via `applyAlpha()`.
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

    private val bright: Int
        get() = service.resources.getColor(R.color.recording_pulse_red_bright)

    private val dark: Int
        get() = service.resources.getColor(R.color.recording_pulse_red_dark)

    private val base: Int
        get() = service.resources.getColor(R.color.recording_text_primary)

    // ------------------------------------------------------------ blink wave

    @Test
    fun `the blink wave is a colour mix - nothing ever goes transparent`() {
        liveRecording()

        // Trough of the wave: the action row shows the DARK red, at FULL
        // opacity — no alpha wash, no pink.
        service.breathLevel = 0f
        service.applyAlpha()
        assertThat(
            rootView.findViewById<View>(R.id.ime_row_buttons).alpha
        ).isEqualTo(1f)
        assertThat(
            rootView.findViewById<ImageButton>(R.id.ime_send_button).imageTintList!!.defaultColor
        ).isEqualTo(dark)

        // Peak of the wave: the BRIGHT red, still full opacity.
        service.breathLevel = 1f
        service.applyAlpha()
        assertThat(
            rootView.findViewById<ImageButton>(R.id.ime_send_button).imageTintList!!.defaultColor
        ).isEqualTo(bright)
    }

    @Test
    fun `the config row and the transcript stay calm while the action row blinks`() {
        liveRecording()

        // A trough breath frame paints the blink row dark...
        service.breathLevel = 0f
        service.applyAlpha()
        assertThat(rootView.findViewById<View>(R.id.ime_row_top).alpha).isEqualTo(1f)
        assertThat(
            rootView.findViewById<ImageButton>(R.id.ime_settings_button).imageTintList!!.defaultColor
        ).isEqualTo(bright)
        assertThat(
            rootView.findViewById<TextView>(R.id.ime_rec_timer).currentTextColor
        ).isEqualTo(bright)
        // #232 owner finding: the transcript is NEVER red — the calm
        // reading colour is the neutral base in every state.
        assertThat(
            rootView.findViewById<TextView>(R.id.dictation_transcript).currentTextColor
        ).isEqualTo(base)
        assertThat(
            rootView.findViewById<ImageButton>(R.id.ime_send_button).imageTintList!!.defaultColor
        ).isEqualTo(dark)

        // ...and the calm rows never follow the wave.
        service.breathLevel = 1f
        service.applyAlpha()
        assertThat(
            rootView.findViewById<ImageButton>(R.id.ime_settings_button).imageTintList!!.defaultColor
        ).isEqualTo(bright)
        assertThat(
            rootView.findViewById<TextView>(R.id.ime_rec_timer).currentTextColor
        ).isEqualTo(bright)
        assertThat(
            rootView.findViewById<TextView>(R.id.dictation_transcript).currentTextColor
        ).isEqualTo(base)
    }

    // -------------------------------------------------------- pause pins all

    @Test
    fun `a pause pins the neutral base everywhere - no red can freeze`() {
        liveRecording()
        service.breathLevel = 0f // parked mid-trough: the worst case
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
