package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
import android.content.Intent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageButton
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.testing.CaptureThreadGuard
import com.georgernstgraf.polishedrecognition.ui.WorkbenchActivity
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast
import java.io.File
import com.georgernstgraf.polishedrecognition.ui.Toasts

/**
 * #282: the top-row button (the old settings gear slot) opens the Workbench.
 *
 * Three things are pinned on the IME side:
 *
 * 1. the tap starts `WorkbenchActivity` and NEVER switches the keyboard
 *    (the gear's `switchInputMethod`/Settings detour is gone);
 * 2. a live take is PAUSED with its own cause and carried in the intent as
 *    `EXTRA_CONTINUE_TAKE` — that is the whole intent; the following bind
 *    resumes the take (`AutoStartPolicy`), there is no self-resume extra
 *    since #287;
 * 3. at IDLE the intent carries no take extra at all — the Workbench opens
 *    at rest (B1, IME side), and PROCESSING leaves the button disabled (Q8).
 *
 * #287 (owner decision): bound to the Workbench's OWN Raw field
 * (`workbench_raw` of our own package) the tap does NOTHING — no pause, no
 * segment cut, no `newEntry`, no resume, no intent. Every other field of our
 * own app (the Settings text fields) keeps the hand-over, and so does an
 * id-less field (`fieldId == 0`): an unattributable tap is never swallowed.
 *
 * Since #286 the long-press shows only the #88 hint toast, exactly like the
 * bottom-row buttons: no `HelpActivity` start, no pause, no state change
 * (Help lives in Settings → About). The hand-over path must never reach
 * `ImeLeftoverPolicy`: a short foreign take stays PAUSED with its audio, no
 * salvage, no journal write, no toast (#281 interaction).
 */
@RunWith(RobolectricTestRunner::class)
class ImeWorkbenchHandoverTest {

    /**
     * Counts starts instead of executing them (the `ImeCompletedHandoverTest`
     * pattern — a live Robolectric capture fills at CPU speed), records the
     * keyboard switches, and CAPTURES `startActivity` so the intent the button
     * builds is inspectable without launching a real activity.
     */
    private class RecordingIme : PolishedVoiceInputIME() {
        var startCalls = 0
        val switchedTo = mutableListOf<String?>()
        val started = mutableListOf<Intent>()
        val kickedRecovery = mutableListOf<String>()

        override fun fieldReadable(): Boolean = true

        override fun startIfPermitted() {
            startCalls++
        }

        override fun switchInputMethod(id: String?) {
            switchedTo += id
        }

        override fun kickRecovery(sessionId: String) {
            kickedRecovery += sessionId
        }

        override fun startActivity(intent: Intent) {
            started += intent
        }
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
        // Hermetic: a rotation mark, a field or a snapshot from another test
        // class in the same sandbox would silently change every decision.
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
        // #198/#269: the guard is installed fork-wide; a throwable it captured fails THIS test.
        CaptureThreadGuard.restoreAndFail()
    }

    private fun sessionFile(name: String) = File(app.cacheDir, name)

    private fun traceFile(): File {
        val dir = File(app.getExternalFilesDir(null) ?: app.filesDir, "logs")
        return File(dir, "ime-lifecycle.log")
    }

    private fun field(pkg: String = "com.example.chat", fieldId: Int = 1) = EditorInfo().apply {
        packageName = pkg
        this.fieldId = fieldId
    }

    /** A paused take without a live capture (the `ImePauseEntryTest` pattern). */
    private fun pauseViaSnapshot(pkg: String?, durationMs: Long = 4200, touched: Boolean? = null) {
        sessionFile("session.pcm").writeBytes(ByteArray(320))
        sessionFile("session.meta").writeText(
            buildString {
                append("{\"durationMs\":$durationMs,\"sessionId\":\"s1\"")
                pkg?.let { append(",\"pausePackage\":\"$it\"") }
                touched?.let { append(",\"touched\":$touched") }
                append("}")
            }
        )
        assertThat(controller.restore()).isTrue()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
    }

    private fun inputView(pkg: String = "com.example.chat", fieldId: Int = 1) {
        rootView = service.onCreateInputView()
        service.onStartInputView(field(pkg, fieldId), false)
    }

    /** A real RECORDING take of THIS keyboard (short-lived: the click pauses it). */
    private fun liveRecording(pkg: String = "com.example.chat", fieldId: Int = 1) {
        inputView(pkg, fieldId)
        controller.transcriptEnabled = true
        pauseViaSnapshot(pkg)
        rootView.findViewById<ImageButton>(R.id.ime_pause_resume_button).performClick()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
    }

    private val button: ImageButton
        get() = rootView.findViewById(R.id.ime_workbench_button)

    private fun tap(): Intent {
        button.performClick()
        return service.started.last()
    }

    /** #282: the button replaced the gear — the settings slot is gone. */
    @Test
    fun `the tap at IDLE opens the Workbench without a take extra`() {
        inputView()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.IDLE)

        val intent = tap()

        assertThat(intent.component?.className).isEqualTo(WorkbenchActivity::class.java.name)
        // B1 (IME side): no take, no extra — the Workbench opens at rest.
        assertThat(intent.hasExtra(WorkbenchActivity.EXTRA_CONTINUE_TAKE)).isFalse()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.IDLE)
        // The gear's keyboard switch is gone with it.
        assertThat(service.switchedTo).isEmpty()
    }

    /** A take in a FOREIGN app: pause, carry it, let the next bind resume. */
    @Test
    fun `the tap during a take pauses it with the handover cause and carries it`() {
        traceFile().delete()
        liveRecording()

        val intent = tap()

        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
        // The target is still the FOREIGN app — the Workbench retargets it.
        assertThat(controller.pausedPackage()).isEqualTo("com.example.chat")
        assertThat(intent.getBooleanExtra(WorkbenchActivity.EXTRA_CONTINUE_TAKE, false)).isTrue()
        assertThat(service.switchedTo).isEmpty()
        assertThat(traceFile().readLines().filter { it.contains("cause=workbench-handover") })
            .hasSize(1)
    }

    /**
     * #287: already bound to the Workbench's own Raw field — the tap does
     * nothing at all. No pause (so no `cause=` line and the pause target stays
     * untouched), no segment cut, no entry, no resume, no intent.
     */
    @Test
    fun `the tap in the Workbench's own Raw field does nothing`() {
        liveRecording(pkg = app.packageName, fieldId = R.id.workbench_raw)
        traceFile().delete()

        button.performClick()

        assertThat(service.started).isEmpty()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        // A pause would have recorded the caller package; nothing did.
        assertThat(controller.pausedPackage()).isNull()
        assertThat(service.startCalls).isEqualTo(0)
        val trace = traceFile().takeIf { it.exists() }?.readLines() ?: emptyList()
        assertThat(trace.filter { it.contains("cause=") }).isEmpty()
        // Exactly one line proves the short-circuit branch on the device.
        assertThat(trace.filter { it.contains("workbench-tap own-field") }).hasSize(1)
    }

    /** #287: at IDLE the own Raw field short-circuits too — no activity start. */
    @Test
    fun `the tap in the Workbench's own Raw field at IDLE does nothing`() {
        inputView(app.packageName, R.id.workbench_raw)
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.IDLE)

        button.performClick()

        assertThat(service.started).isEmpty()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.IDLE)
        assertThat(service.startCalls).isEqualTo(0)
    }

    /** #287: a paused take in the own Raw field stays exactly where it is. */
    @Test
    fun `the tap in the Workbench's own Raw field with a paused take does nothing`() {
        pauseViaSnapshot(app.packageName)
        inputView(app.packageName, R.id.workbench_raw)
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)

        button.performClick()

        assertThat(service.started).isEmpty()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
        assertThat(controller.pausedPackage()).isEqualTo(app.packageName)
        assertThat(service.startCalls).isEqualTo(0)
    }

    /**
     * #287 contrast: the OWN app but a DIFFERENT field (a Settings text field)
     * keeps the hand-over — the Workbench is not in front there, so the take
     * really has somewhere to go.
     */
    @Test
    fun `the tap in another own-app field still hands the take over`() {
        traceFile().delete()
        liveRecording(pkg = app.packageName, fieldId = R.id.stt_token)

        val intent = tap()

        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
        assertThat(controller.pausedPackage()).isEqualTo(app.packageName)
        assertThat(intent.getBooleanExtra(WorkbenchActivity.EXTRA_CONTINUE_TAKE, false)).isTrue()
        assertThat(traceFile().readLines().filter { it.contains("cause=workbench-handover") })
            .hasSize(1)
    }

    /**
     * #287 conservatism: an id-less field (`fieldId == 0`) is not attributable
     * to the Workbench's Raw field, so the hand-over runs — a tap we cannot
     * place is never swallowed.
     */
    @Test
    fun `an id-less own field still hands the take over`() {
        traceFile().delete()
        liveRecording(pkg = app.packageName, fieldId = 0)

        val intent = tap()

        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
        assertThat(intent.getBooleanExtra(WorkbenchActivity.EXTRA_CONTINUE_TAKE, false)).isTrue()
        assertThat(traceFile().readLines().filter { it.contains("cause=workbench-handover") })
            .hasSize(1)
    }

    /** #286: the long-press shows the #88 hint — it starts nothing. */
    @Test
    fun `the long-press shows the hint toast and starts nothing`() {
        ShadowToast.reset()
        Toasts.cancelAll()
        inputView()

        assertThat(button.performLongClick()).isTrue()

        assertThat(ShadowToast.getTextOfLatestToast())
            .isEqualTo(app.getString(R.string.ime_workbench_hint))
        // No HelpActivity, no Workbench: the long-press consumed the gesture.
        assertThat(service.started).isEmpty()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.IDLE)
    }

    /**
     * #286: held during a take the hint is the ONLY effect — the take keeps
     * recording (no `pauseTake("gear-help")` any more, no HelpActivity).
     */
    @Test
    fun `the long-press during a take neither pauses nor starts anything`() {
        liveRecording()
        traceFile().delete()

        assertThat(button.performLongClick()).isTrue()

        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        assertThat(service.started).isEmpty()
        // No pause cause at all — `pauseTake("gear-help")` is gone (#286).
        // The file may not exist: nothing wrote to the trace after the delete.
        val trace = traceFile().takeIf { it.exists() }?.readLines() ?: emptyList()
        assertThat(trace.none { it.contains("cause=") }).isTrue()
    }

    /** Q8: the gear's PROCESSING disablement moves to the new button unchanged. */
    @Test
    fun `the button is disabled while PROCESSING`() {
        liveRecording()
        controller.stopAndTranscribe("com.example.chat")
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PROCESSING)

        assertThat(button.isEnabled).isFalse()
    }

    /**
     * #281 interaction: the hand-over must never reach `ImeLeftoverPolicy`. A
     * 3.4 s take in a foreign app would be salvaged by the old 3 s floor path
     * (`ImeLeftoverPolicy`); here it stays PAUSED, intact, with no recovery
     * kick, no journal session and no toast — the intent simply carries it.
     */
    @Test
    fun `a short foreign take is handed over instead of salvaged`() {
        traceFile().delete()
        inputView()
        pauseViaSnapshot("com.example.chat", durationMs = 3400, touched = false)

        ShadowToast.reset()
        Toasts.cancelAll()
        val intent = tap()

        assertThat(intent.getBooleanExtra(WorkbenchActivity.EXTRA_CONTINUE_TAKE, false)).isTrue()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
        assertThat(controller.pausedPackage()).isEqualTo("com.example.chat")
        assertThat(service.kickedRecovery).isEmpty()
        assertThat(Toasts.pendingTexts()).isEmpty()
        // The take is intact (restore() consumed the snapshot pair into the
        // spool): its audio is still there, nothing was salvaged away.
        assertThat(controller.recordedDurationMs()).isEqualTo(3400)
        assertThat(traceFile().readLines().none { it.contains("released-to-recovery") }).isTrue()
        assertThat(File(app.filesDir, FragmentJournal.DIR_NAME).listFiles()?.toList() ?: emptyList<File>())
            .isEmpty()
    }
}
