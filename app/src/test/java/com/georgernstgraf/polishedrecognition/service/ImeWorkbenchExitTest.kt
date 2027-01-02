package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
import android.os.Looper
import android.os.SystemClock
import android.view.inputmethod.EditorInfo
import android.widget.ImageButton
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.testing.CaptureThreadGuard
import com.georgernstgraf.polishedrecognition.ui.WorkbenchActivity
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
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
 * #284: Back out of the Workbench may hand the keyboard back, but it must not
 * start a dictation.
 *
 * The owner's flow on the 7T: Markor → dictate → Workbench button → Send in
 * the IME → system Back. The editor regains focus, the system re-shows the
 * IME, and the fresh bind used to decide `FRESH_START` — a recording the owner
 * never asked for, while he only wanted to paste. The rule is one one-shot
 * gate: [WorkbenchActivity.onBackPressed] arms an app-scoped mark, the next
 * bind consumes it ([AutoStartPolicy.workbenchExitFresh]) and suppresses the
 * IDLE auto-start. The band stays the empty look (new-take button live, Send
 * off), so the new-take button is still the deliberate way into a take.
 *
 * These tests drive the REAL activity for the arming (no test-side
 * hand-arming of the owner path) and pin the counter-probes that keep the gate
 * from over-reaching: the very next bind starts again, an expired window
 * starts, and a PAUSED take keeps its #192/#281 rules.
 */
@RunWith(RobolectricTestRunner::class)
class ImeWorkbenchExitTest {

    /** Starts are counted, not executed — a live Robolectric capture fills at CPU speed. */
    private class RecordingIme : PolishedVoiceInputIME() {
        var startCalls = 0

        // The readable world: held delivery is pinned by `ImeHeldDeliveryTest`.
        override fun fieldReadable(): Boolean = true

        override fun startIfPermitted() {
            startCalls++
        }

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
        // Hermetic (the `ImeWorkbenchHandoverTest` pattern): a rotation mark, a
        // field, a snapshot or a Workbench exit from another class in the same
        // sandbox would silently change every decision here.
        app.imeConfigChangeMs = 0L
        app.imeLastField = null
        app.workbenchExitMs = 0L
        app.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
        service = Robolectric.buildService(RecordingIme::class.java).create().get()
    }

    @After
    fun tearDown() {
        if (controller.state != VoiceSessionController.State.IDLE) controller.cancel()
        service.onDestroy()
        app.workbenchExitMs = 0L
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
        // #198/#269: the guard is installed fork-wide; a throwable it captured fails THIS test.
        CaptureThreadGuard.restoreAndFail()
    }

    private fun sessionFile(name: String) = File(app.cacheDir, name)

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun field(pkg: String = "com.example.chat", fieldId: Int = 1) = EditorInfo().apply {
        packageName = pkg
        this.fieldId = fieldId
    }

    /** A paused take without a live capture (the `ImePauseEntryTest` pattern). */
    private fun pauseViaSnapshot(pkg: String?, durationMs: Long = 4200) {
        sessionFile("session.pcm").writeBytes(ByteArray(320))
        sessionFile("session.meta").writeText(
            "{\"durationMs\":$durationMs,\"sessionId\":\"s1\",\"pausePackage\":\"$pkg\"}"
        )
        assertThat(controller.restore()).isTrue()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
    }

    /** The owner path: the REAL Workbench, launched and left with Back. */
    @Suppress("DEPRECATION") // the classic back path is the live one in this app (#284)
    private fun backOutOfWorkbench() {
        val workbench = Robolectric.buildActivity(WorkbenchActivity::class.java)
        workbench.get().ioDispatcher = Dispatchers.Unconfined
        workbench.setup()
        idle()
        workbench.get().onBackPressed()
        idle()
        assertThat(app.workbenchExitMs).isGreaterThan(0L)
    }

    /**
     * The whole owner path in one test: launch the Workbench, press Back, then
     * bind the IME into the destination. The band must be the empty look — not
     * recording — and the mark must be spent, so a second bind starts again.
     */
    @Test
    fun `back out of the workbench binds an idle band and the next bind starts again`() {
        backOutOfWorkbench()

        val rootView = service.onCreateInputView()
        service.onStartInputView(field("com.example.chat"), false)

        assertThat(service.lastEntryAction).isEqualTo(AutoStartPolicy.EntryAction.NONE)
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.IDLE)
        val resume = rootView.findViewById<ImageButton>(R.id.ime_pause_resume_button)
        val send = rootView.findViewById<ImageButton>(R.id.ime_send_button)
        assertThat(resume.isEnabled).isTrue()
        assertThat(send.isEnabled).isFalse()
        // One-shot: this bind was the only one entitled to see the mark.
        assertThat(app.workbenchExitMs).isEqualTo(0L)

        // Gegenprobe: the very next bind is the ordinary return — the decision
        // says FRESH_START and the auto-start really runs, not just decides.
        service.onStartInputView(field("com.example.chat", fieldId = 2), false)
        assertThat(service.lastEntryAction).isEqualTo(AutoStartPolicy.EntryAction.FRESH_START)
        service.onInputViewDrawn()
        assertThat(service.startCalls).isEqualTo(1)
    }

    /** A slow rebind lands outside the window: the gate is open and the mark is cleaned up. */
    @Test
    fun `an expired exit window does not suppress anything`() {
        app.workbenchExitMs = SystemClock.uptimeMillis() - 2_001L

        service.onCreateInputView()
        service.onStartInputView(field(), false)

        assertThat(service.lastEntryAction).isEqualTo(AutoStartPolicy.EntryAction.FRESH_START)
        assertThat(app.workbenchExitMs).isEqualTo(0L)
    }

    /**
     * Back without Send is a normal app switch (owner decision): the gate must
     * not touch the PAUSED branch — same app continues (#192), a foreign app
     * still fresh-starts through the salvage path.
     */
    @Test
    fun `a paused take keeps its app-switch rules under the gate`() {
        service.onCreateInputView()
        service.onStartInputView(field("com.example.chat"), false)
        pauseViaSnapshot("com.example.chat")
        app.workbenchExitMs = SystemClock.uptimeMillis()

        service.onStartInputView(field("com.example.chat"), false)

        assertThat(service.lastEntryAction).isEqualTo(AutoStartPolicy.EntryAction.RESUME)
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
        assertThat(app.workbenchExitMs).isEqualTo(0L)
    }

    @Test
    fun `a paused take fresh-starts in a foreign app even right after the exit`() {
        service.onCreateInputView()
        service.onStartInputView(field("com.example.chat"), false)
        pauseViaSnapshot("com.example.chat")
        app.workbenchExitMs = SystemClock.uptimeMillis()

        service.onStartInputView(field("com.example.other", fieldId = 9), false)

        assertThat(service.lastEntryAction).isEqualTo(AutoStartPolicy.EntryAction.FRESH_START)
    }
}
