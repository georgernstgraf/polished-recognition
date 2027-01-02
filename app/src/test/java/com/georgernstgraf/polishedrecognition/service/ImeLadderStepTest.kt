package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.pipeline.SttRequestRunner
import com.georgernstgraf.polishedrecognition.pipeline.SttRequestShape
import com.georgernstgraf.polishedrecognition.pipeline.TranscriptionPipeline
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
import com.georgernstgraf.polishedrecognition.ui.Toasts

/**
 * #353: the STT ladder step replaces the IME stage text while it runs, and
 * the previous status returns when the request ends (or the state goes IDLE).
 */
@RunWith(RobolectricTestRunner::class)
class ImeLadderStepTest {

    private class RecordingIme : PolishedVoiceInputIME() {
        override fun fieldReadable(): Boolean = true
        override fun startIfPermitted() {}
        override fun requestHideSelf(flags: Int) {}
        override fun insertResultText(text: String) {}
    }

    private lateinit var app: PolishedRecognitionApp
    private lateinit var service: RecordingIme
    private lateinit var rootView: View

    private val controller: VoiceSessionController
        get() = app.voiceSessionController

    private val formatStep = SttRequestRunner.Step(
        from = SttRequestShape(SttRequestShape.VERBOSE_JSON, true),
        to = SttRequestShape(SttRequestShape.JSON, true),
        httpCode = 400
    )
    private val promptStep = SttRequestRunner.Step(
        from = SttRequestShape(SttRequestShape.JSON, true),
        to = SttRequestShape(SttRequestShape.JSON, false),
        httpCode = 400
    )

    @Before
    fun setUp() {
        Toasts.cancelAll()
        app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        shadowOf(app as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        app.imeConfigChangeMs = 0L
        app.imeLastField = null
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
        File(app.cacheDir, "fragments").deleteRecursively()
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

    private fun processing(): View {
        val view = inputView()
        controller.transcriptEnabled = true
        pauseViaSnapshot()
        view.findViewById<View>(R.id.ime_pause_resume_button).performClick()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        controller.stopAndTranscribe("com.example.chat")
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PROCESSING)
        return view
    }

    private fun stage(view: View): TextView = view.findViewById(R.id.ime_stage_text)

    @Test
    fun `a step replaces the PROCESSING status and the end restores it (#353)`() {
        val view = processing()
        val text = stage(view)
        val status = service.getString(R.string.ime_stage_stt_seconds, 16)

        service.handleEvent(
            VoiceSessionController.Event.StageChanged(
                TranscriptionPipeline.TranscriptionStage.RequestingSttFragment(16)
            )
        )
        assertThat(text.visibility).isEqualTo(View.VISIBLE)
        assertThat(text.text.toString()).isEqualTo(status)

        service.handleEvent(VoiceSessionController.Event.LadderStep(formatStep))
        assertThat(text.visibility).isEqualTo(View.VISIBLE)
        assertThat(text.text.toString())
            .isEqualTo(service.getString(R.string.ime_stage_switching_format))

        service.handleEvent(VoiceSessionController.Event.LadderStepEnded)
        assertThat(text.visibility).isEqualTo(View.VISIBLE)
        assertThat(text.text.toString()).isEqualTo(status)
    }

    @Test
    fun `a prompt rung shows the retrying-without-prompt text (#353)`() {
        val view = processing()
        val text = stage(view)

        service.handleEvent(VoiceSessionController.Event.LadderStep(promptStep))

        assertThat(text.visibility).isEqualTo(View.VISIBLE)
        assertThat(text.text.toString())
            .isEqualTo(service.getString(R.string.ime_stage_retrying_no_prompt))
    }

    @Test
    fun `a step in RECORDING makes the stage visible and the end hides it again (#353)`() {
        val view = inputView()
        controller.transcriptEnabled = true
        pauseViaSnapshot()
        view.findViewById<View>(R.id.ime_pause_resume_button).performClick()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        val text = stage(view)
        assertThat(text.visibility).isEqualTo(View.GONE)

        service.handleEvent(VoiceSessionController.Event.LadderStep(formatStep))
        assertThat(text.visibility).isEqualTo(View.VISIBLE)
        assertThat(text.text.toString())
            .isEqualTo(service.getString(R.string.ime_stage_switching_format))

        service.handleEvent(VoiceSessionController.Event.LadderStepEnded)
        assertThat(text.visibility).isEqualTo(View.GONE)
    }

    @Test
    fun `a following stage change replaces the step text and ends the step (#353)`() {
        val view = processing()
        val text = stage(view)

        service.handleEvent(VoiceSessionController.Event.LadderStep(formatStep))
        assertThat(text.text.toString())
            .isEqualTo(service.getString(R.string.ime_stage_switching_format))

        service.handleEvent(
            VoiceSessionController.Event.StageChanged(
                TranscriptionPipeline.TranscriptionStage.RequestingSttFragment(16)
            )
        )
        val status = service.getString(R.string.ime_stage_stt_seconds, 16)
        assertThat(text.text.toString()).isEqualTo(status)

        // the late closing event does not change the new status
        service.handleEvent(VoiceSessionController.Event.LadderStepEnded)
        assertThat(text.text.toString()).isEqualTo(status)
    }

    @Test
    fun `the idle transition clears the step text without a closing event (#353)`() {
        val view = inputView()
        controller.transcriptEnabled = true
        pauseViaSnapshot()
        view.findViewById<View>(R.id.ime_pause_resume_button).performClick()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        val text = stage(view)

        service.handleEvent(VoiceSessionController.Event.LadderStep(formatStep))
        assertThat(text.visibility).isEqualTo(View.VISIBLE)
        assertThat(text.text.toString())
            .isEqualTo(service.getString(R.string.ime_stage_switching_format))

        controller.cancel()

        assertThat(controller.state).isEqualTo(VoiceSessionController.State.IDLE)
        assertThat(text.visibility).isEqualTo(View.GONE)
        assertThat(text.text.toString())
            .doesNotContain(service.getString(R.string.ime_stage_switching_format))
    }

    @Test
    fun `a late step event is ignored while the controller is idle (#353)`() {
        val view = inputView()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.IDLE)
        val text = stage(view)

        service.handleEvent(VoiceSessionController.Event.LadderStep(formatStep))

        assertThat(text.visibility).isEqualTo(View.GONE)
        assertThat(text.text.toString())
            .doesNotContain(service.getString(R.string.ime_stage_switching_format))
    }
}
