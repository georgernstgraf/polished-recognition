package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.Spinner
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
import kotlin.math.roundToInt

/**
 * #304: the blink scope, reduced from #232. The IME bar stays NEUTRAL in
 * every state — config row, action icons, timer, stage text and transcript
 * never turn red and never pulse. ONLY the inner disc of the pause/resume
 * button (`PauseIndicatorDrawable`) carries the state colour: red in
 * RECORDING with the #232 alpha breath (0.3↔1.0 sine), the foreground colour
 * at full opacity in PAUSED, and the foreground colour pulsing at half
 * opacity in PROCESSING. The ring stays static in the full foreground colour
 * (fully opaque since #308); no red can freeze anywhere (#213/#77).
 *
 * The custom drawable ignores the ImageButton's XML tint (B1) — the tint
 * stays on the button for the IDLE vector glyph (`ic_resume`) and must
 * neither recolour the ring nor the disc.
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

    private val foreground: Int
        get() = service.resources.getColor(R.color.recording_icon_tint)

    private fun argb(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha shl 24)

    private fun pauseButton(): ImageButton =
        rootView.findViewById(R.id.ime_pause_resume_button)

    private fun indicator(): PauseIndicatorDrawable =
        pauseButton().drawable as PauseIndicatorDrawable

    private fun assertBarIsNeutral() {
        assertThat(rootView.findViewById<View>(R.id.ime_row_top).alpha).isEqualTo(1f)
        assertThat(rootView.findViewById<View>(R.id.ime_row_buttons).alpha).isEqualTo(1f)
        for (id in listOf(
            R.id.ime_workbench_button,
            R.id.ime_send_button,
            R.id.ime_switch_button,
            R.id.ime_delete_word_button,
            R.id.ime_flush_button
        )) {
            assertThat(rootView.findViewById<ImageButton>(id).imageTintList!!.defaultColor)
                .isEqualTo(foreground)
        }
        assertThat(rootView.findViewById<TextView>(R.id.ime_rec_timer).currentTextColor)
            .isEqualTo(base)
        assertThat(rootView.findViewById<TextView>(R.id.dictation_transcript).currentTextColor)
            .isEqualTo(base)
        // F5: the rest of the config row is neutral too — the LLM checkbox
        // (text + button tint) and the language spinner's selected entry
        // were red before #304.
        val llm = rootView.findViewById<CheckBox>(R.id.ime_llm)
        assertThat(llm.currentTextColor).isEqualTo(base)
        assertThat(llm.buttonTintList!!.defaultColor).isEqualTo(base)
        // The spinner's selected view is null in Robolectric until the
        // Spinner is laid out; its colour is pinned in the dedicated laid-out
        // test below (applyAlpha guards it with `as? TextView`).
    }

    // ---------------------------------------------------- recording pulse

    @Test
    fun `the blink is an alpha pulse on the inner disc only - the colour stays static`() {
        liveRecording()
        val indicator = indicator()
        assertThat(indicator.ringColourValue).isEqualTo(foreground)
        assertThat(indicator.ringArgb).isEqualTo(argb(foreground, 0xFF))
        assertThat(indicator.innerColourValue).isEqualTo(pulse)
        // The button's XML tint stays the foreground tint (B1) — it must not
        // become red and the custom drawable ignores it.
        assertThat(pauseButton().imageTintList!!.defaultColor).isEqualTo(foreground)

        // Trough of the pulse: ONLY the inner disc is dimmed, never the ring
        // or the bar.
        service.breathAlpha = 0.3f
        service.applyAlpha()
        assertThat(indicator.innerAlphaFactor).isEqualTo(0.3f)
        assertThat(indicator.innerArgb)
            .isEqualTo(argb(pulse, (0.3f * 255f).roundToInt()))
        assertThat(indicator.ringArgb).isEqualTo(argb(foreground, 0xFF))
        assertThat(rootView.findViewById<View>(R.id.ime_row_buttons).alpha).isEqualTo(1f)
        assertThat(rootView.findViewById<View>(R.id.ime_row_top).alpha).isEqualTo(1f)
        assertBarIsNeutral()

        // Peak: full opacity, the same static red, the same static ring.
        service.breathAlpha = 1f
        service.applyAlpha()
        assertThat(indicator.innerAlphaFactor).isEqualTo(1f)
        assertThat(indicator.innerColourValue).isEqualTo(pulse)
        assertThat(indicator.ringArgb).isEqualTo(argb(foreground, 0xFF))
        assertThat(rootView.findViewById<View>(R.id.ime_row_buttons).alpha).isEqualTo(1f)
        assertThat(rootView.findViewById<View>(R.id.ime_row_top).alpha).isEqualTo(1f)
        assertBarIsNeutral()
    }

    // ------------------------------------------------------ pause pins all

    @Test
    fun `a pause pins the calm foreground disc - no red anywhere`() {
        liveRecording()
        service.breathAlpha = 0.3f // parked mid-trough: the worst case
        controller.pause("com.example.chat")
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)

        val indicator = indicator()
        assertThat(indicator.ringColourValue).isEqualTo(foreground)
        assertThat(indicator.ringArgb).isEqualTo(argb(foreground, 0xFF))
        assertThat(indicator.innerColourValue).isEqualTo(foreground)
        assertThat(indicator.innerAlphaFactor).isEqualTo(1f)
        assertThat(indicator.innerArgb).isEqualTo(argb(foreground, 255))
        assertThat(pauseButton().imageTintList!!.defaultColor).isEqualTo(foreground)
        assertBarIsNeutral()
    }

    @Test
    fun `a restored paused take binds with the configured foreground indicator`() {
        // CR-B1: a process-death restore bound directly into PAUSED — no
        // RECORDING before it. Only applyUiState's trailing applyAlpha()
        // configures the drawable here (setFlashing(false) early-returns);
        // without it the indicator would keep its 0xFFFFFFFF defaults.
        pauseViaSnapshot()
        inputView()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)

        val indicator = indicator()
        assertThat(indicator.ringColourValue).isEqualTo(foreground)
        assertThat(indicator.ringArgb).isEqualTo(argb(foreground, 0xFF))
        assertThat(indicator.innerColourValue).isEqualTo(foreground)
        assertThat(indicator.innerAlphaFactor).isEqualTo(1f)
        assertThat(indicator.innerArgb).isEqualTo(argb(foreground, 255))
        assertThat(pauseButton().imageTintList!!.defaultColor).isEqualTo(foreground)
        assertThat(pauseButton().contentDescription)
            .isEqualTo(service.getString(R.string.ime_resume_desc))
        assertBarIsNeutral()
    }

    @Test
    fun `the language spinner selected entry stays neutral once laid out`() {
        liveRecording()
        val metrics = service.resources.displayMetrics
        rootView.measure(
            View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        rootView.layout(0, 0, rootView.measuredWidth, rootView.measuredHeight)
        // applyAlpha is the render hook; run it after layout created the view.
        service.applyAlpha()
        val spinner = rootView.findViewById<Spinner>(R.id.ime_language_spinner)
        val selected = spinner.selectedView
        assertThat(selected).isInstanceOf(TextView::class.java)
        assertThat((selected as TextView).currentTextColor).isEqualTo(base)
    }

    // ---------------------------------------------------------------- tint

    @Test
    fun `the custom drawable ignores the button tint in recording and pause`() {
        liveRecording()
        // The button carries the XML foreground tint; the drawable still
        // paints the red inner disc (RECORDING) and then the foreground disc
        // (PAUSED) — the ImageView tint never recolours its paints.
        assertThat(pauseButton().imageTintList!!.defaultColor).isEqualTo(foreground)
        assertThat(indicator().innerColourValue).isEqualTo(pulse)

        controller.pause("com.example.chat")
        assertThat(pauseButton().imageTintList!!.defaultColor).isEqualTo(foreground)
        assertThat(indicator().innerColourValue).isEqualTo(foreground)
        assertThat(indicator().ringColourValue).isEqualTo(foreground)
    }

    @Test
    fun `idle keeps the vector glyph with the foreground tint`() {
        inputView() // IDLE
        val button = pauseButton()
        assertThat(button.imageTintList!!.defaultColor).isEqualTo(foreground)
        assertThat(button.drawable).isNotInstanceOf(PauseIndicatorDrawable::class.java)
        assertThat(button.contentDescription)
            .isEqualTo(service.getString(R.string.ime_new_take_desc))
    }

    @Test
    fun `processing pulses the foreground disc at half opacity`() {
        liveRecording()
        controller.stopAndTranscribe("com.example.chat") // PROCESSING
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PROCESSING)
        val button = pauseButton()
        assertThat(button.isEnabled).isFalse()
        assertThat(button.imageTintList!!.defaultColor).isEqualTo(foreground)
        assertThat(button.drawable).isInstanceOf(PauseIndicatorDrawable::class.java)
        assertThat(button.contentDescription)
            .isEqualTo(service.getString(R.string.ime_pause_desc))

        val indicator = indicator()
        assertThat(indicator.ringColourValue).isEqualTo(foreground)
        assertThat(indicator.ringArgb).isEqualTo(argb(foreground, 0xFF))
        assertThat(indicator.innerColourValue).isEqualTo(foreground)

        // Trough: breath 0.3 * PROCESSING_CEIL 0.5 = 0.15 (38/255).
        service.breathAlpha = 0.3f
        service.applyAlpha()
        assertThat(indicator.innerAlphaFactor).isWithin(1e-6f).of(0.15f)
        assertThat(indicator.innerArgb).isEqualTo(argb(foreground, 38))
        assertThat(indicator.ringArgb).isEqualTo(argb(foreground, 0xFF))

        // Peak: half-opaque foreground — never full opacity, never red.
        service.breathAlpha = 1f
        service.applyAlpha()
        assertThat(indicator.innerAlphaFactor).isWithin(1e-6f).of(0.5f)
        assertThat(indicator.innerArgb).isEqualTo(argb(foreground, 128))
        assertThat(indicator.ringArgb).isEqualTo(argb(foreground, 0xFF))
        assertBarIsNeutral()
    }
}
