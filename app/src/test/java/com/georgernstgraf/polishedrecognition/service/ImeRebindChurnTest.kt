package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.view.inputmethod.EditorInfo
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.testing.CaptureThreadGuard
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import com.georgernstgraf.polishedrecognition.ui.Toasts

/**
 * #118 Phase C: a rebind storm must not re-do work it does not need. One
 * rotation delivers repeated bind cycles on the SAME instance; the session
 * survives (FREEZE), but the bar used to be repainted, the foreground service
 * re-asserted, the notification rewritten and the breathing animation
 * restarted on every cycle.
 *
 * The measurement is the existing trace: every `onStartInputView` line carries
 * `churn=render:<r> fgs:<f> notify:<n> breath:<b>` and reports what the
 * interval that just ended really did (the counters reset right after the
 * line), which is the device artifact the owner can read after a rotation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 34])
class ImeRebindChurnTest {

    private lateinit var app: PolishedRecognitionApp
    private lateinit var service: PolishedVoiceInputIME

    private val controller: VoiceSessionController
        get() = app.voiceSessionController

    @Before
    fun setUp() {
        Toasts.cancelAll()
        app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        shadowOf(app as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        logFile().delete()
        service = Robolectric.buildService(PolishedVoiceInputIME::class.java).create().get()
    }

    @After
    fun tearDown() {
        // The breath test really starts a session (empty audio under
        // Robolectric); tear it down so its threads cannot outlive the test.
        if (controller.state != VoiceSessionController.State.IDLE) controller.cancel()
        service.onDestroy()
        // #198/#269: the guard is installed fork-wide; a throwable it captured fails THIS test.
        CaptureThreadGuard.restoreAndFail()
    }

    private fun logFile(): File {
        val ctx = RuntimeEnvironment.getApplication()
        return File(File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "logs"), "ime-lifecycle.log")
    }

    private fun bindLines(): List<String> =
        logFile().readLines().filter { it.contains(" onStartInputView ") }

    private fun field(fieldId: Int = 1) = EditorInfo().apply {
        packageName = "com.example.chat"
        this.fieldId = fieldId
    }

    /**
     * Two binds on the same field with nothing changed in between. The line of
     * the FIRST bind reports the fresh view's paint (it must paint once), the
     * line of the SECOND reports a repeat that did nothing at all.
     */
    @Test
    fun `a repeated identical bind reports zero churn in the lifecycle trace`() {
        service.onCreateInputView()
        service.onStartInputView(field(), false)
        service.onStartInputView(field(), false)

        val lines = bindLines()
        assertThat(lines).hasSize(2)
        assertThat(lines[0]).contains("churn=render:1 fgs:0 notify:0 breath:0")
        assertThat(lines[1]).contains("churn=render:0 fgs:0 notify:0 breath:0")
        assertThat(service.renders).isEqualTo(0)
        assertThat(service.foregroundAssertions).isEqualTo(0)
        assertThat(service.notificationPosts).isEqualTo(0)
        assertThat(service.breathStarts).isEqualTo(0)
    }

    /**
     * The notification and the foreground service are coalesced the same way —
     * and a REAL change still goes through. An FGS assert carries its own
     * notification, so it counts as `fgs`, never as `notify` as well.
     */
    @Test
    fun `an identical notification and foreground assert are skipped, a real change is not`() {
        val processing = VoiceSessionController.Event.StateChanged(
            VoiceSessionController.State.PROCESSING
        )
        service.handleEvent(processing)
        service.handleEvent(processing)

        assertThat(service.notificationPosts).isEqualTo(1)
        assertThat(service.foregroundAssertions).isEqualTo(0)

        val recording = VoiceSessionController.Event.StateChanged(
            VoiceSessionController.State.RECORDING
        )
        service.handleEvent(recording)

        assertThat(service.foregroundAssertions).isEqualTo(1)
        assertThat(service.notificationPosts).isEqualTo(1)

        service.handleEvent(recording)

        assertThat(service.foregroundAssertions).isEqualTo(1)
        assertThat(service.notificationPosts).isEqualTo(1)

        // #118 Phase C must not suppress a real change: the text differs again.
        service.handleEvent(processing)
        assertThat(service.notificationPosts).isEqualTo(2)
        service.handleEvent(processing)
        assertThat(service.notificationPosts).isEqualTo(2)
    }

    /**
     * #230 (stiller Park): a parked take holds NO foreground service — the
     * status bar goes silent, always, even while the keyboard is visible. The
     * deliberate #83 deviation is documented on the handler: without the FGS
     * the process may be reaped mid-pause — the synchronous snapshot in
     * pause(), the fragment journal and restore() are the whole contract.
     * Pinned: RECORDING holds the FGS, PAUSED drops it, a repeated PAUSED
     * event stays a no-op, the resume re-asserts the FGS fresh.
     */
    @Test
    fun `a parked take drops the foreground service - the status bar goes silent`() {
        val nm = RuntimeEnvironment.getApplication()
            .getSystemService(NotificationManager::class.java)
        val recording = VoiceSessionController.Event.StateChanged(
            VoiceSessionController.State.RECORDING
        )
        val paused = VoiceSessionController.Event.StateChanged(
            VoiceSessionController.State.PAUSED
        )

        service.handleEvent(recording)
        assertThat(service.foregroundAssertions).isEqualTo(1)
        assertThat(shadowOf(service).lastForegroundNotification).isNotNull()

        service.handleEvent(paused)
        // The FGS (and its notification with it) is GONE.
        assertThat(shadowOf(service).lastForegroundNotification).isNull()
        assertThat(shadowOf(nm).getAllNotifications()).isEmpty()

        // A repeated PAUSED event is a no-op — nothing comes back.
        service.handleEvent(paused)
        assertThat(shadowOf(service).lastForegroundNotification).isNull()

        // The resume re-asserts the FGS (#230: RECORDING → FGS an).
        service.handleEvent(recording)
        assertThat(service.foregroundAssertions).isEqualTo(2)
        assertThat(shadowOf(service).lastForegroundNotification).isNotNull()
    }

    /**
     * #280: a dismissal drops the per-instance foreground claim. A hide is the
     * moment AMS may strip the microphone types from the running FGS (#165,
     * measured at #277's `requestHideSelf`); without the drop the next take
     * would only re-post its text while the mic records WITHOUT a real FGS —
     * #165's "silent recording".
     *
     * The window the drop closes is the one between the hide and the
     * PAUSED/IDLE event: a hide during PROCESSING is followed by no state
     * event at all until the result lands, and PAUSED/IDLE reset the flag only
     * through `stopMicForeground()`. Hence the hide is placed here after the
     * PROCESSING text — the plan review (N1) warned that a dismissal while
     * IDLE would reset the flag anyway and the test would be green either way.
     */
    @Test
    fun `a dismissal drops the foreground flag so the next take re-asserts`() {
        val recording = VoiceSessionController.Event.StateChanged(
            VoiceSessionController.State.RECORDING
        )
        val processing = VoiceSessionController.Event.StateChanged(
            VoiceSessionController.State.PROCESSING
        )

        service.handleEvent(recording)
        assertThat(service.foregroundAssertions).isEqualTo(1)
        service.handleEvent(processing)
        assertThat(service.notificationPosts).isEqualTo(1)

        // The user hides the keyboard mid-processing — a real dismissal, no
        // rotation mark. No state event follows it.
        service.onWindowHidden()

        // The next take must assert the FGS again (not only re-post the text).
        service.handleEvent(recording)
        assertThat(service.foregroundAssertions).isEqualTo(2)
    }

    /**
     * #280: the contract of every take end — once the session is IDLE, neither
     * a foreground notification nor a posted one is left in the bar. Under
     * Robolectric the shadow cancels on `stopForeground` itself, so this is
     * the regression net for the contract (the device measurement is the proof
     * of the fix); it fails the moment the PROCESSING text becomes a
     * `startForeground` the IDLE branch does not release, or the release loses
     * its explicit cancel.
     */
    @Test
    fun `processing then idle leaves no notification behind`() {
        val nm = RuntimeEnvironment.getApplication()
            .getSystemService(NotificationManager::class.java)

        service.handleEvent(
            VoiceSessionController.Event.StateChanged(VoiceSessionController.State.RECORDING)
        )
        service.handleEvent(
            VoiceSessionController.Event.StateChanged(VoiceSessionController.State.PROCESSING)
        )
        assertThat(shadowOf(nm).getAllNotifications()).isNotEmpty()

        service.handleEvent(
            VoiceSessionController.Event.StateChanged(VoiceSessionController.State.IDLE)
        )
        assertThat(shadowOf(nm).getAllNotifications()).isEmpty()
        assertThat(shadowOf(service).lastForegroundNotification).isNull()
    }

    /**
     * #230: a rotation storm mid-RECORDING must not touch the FGS — the rebind
     * cycle re-asserts nothing (churn `fgs:0`) and the service stays up. The
     * FREEZE branch keeps the take alive; only PAUSED drops the FGS. The
     * RECORDING state is real here — the auto-start runs through the
     * production path (`onInputViewDrawn` → `runAutoStart` →
     * `controller.start`), exactly like the breath test below.
     */
    @Test
    fun `a rebind storm while recording keeps the foreground service up`() {
        service.onCreateInputView()
        service.onStartInputView(field(), false)
        service.onInputViewDrawn()

        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        assertThat(shadowOf(service).lastForegroundNotification).isNotNull()

        // The rotation's rebind cycles on the same instance. The FIRST rebind
        // line still carries the auto-start's own churn (the interval since
        // bind 1 spans it); the SECOND one is the quiet storm interval. The
        // counters reset right after each trace line.
        service.onStartInputView(field(), false)
        service.onStartInputView(field(), false)

        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        assertThat(shadowOf(service).lastForegroundNotification).isNotNull()
        assertThat(bindLines().last()).contains("fgs:0")
        assertThat(service.foregroundAssertions).isEqualTo(0)
    }

    /**
     * The most visible churn: `startBreathing()` cancels and recreates the
     * `ValueAnimator`, so a restart jumps the breath phase back to its start.
     * Two consecutive binds while RECORDING must not start it a second time.
     *
     * The RECORDING state is real here — the auto-start runs through the
     * production path (`onInputViewDrawn` → `runAutoStart` → `controller.start`),
     * exactly like `ImeAutoStartGateTest`.
     */
    @Test
    fun `two rebinds while recording do not restart the breathing animation`() {
        service.onCreateInputView()
        service.onStartInputView(field(), false)
        service.onInputViewDrawn()

        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        // Exactly one start: the state transition into RECORDING.
        assertThat(service.breathStarts).isEqualTo(1)

        service.onStartInputView(field(), false)
        service.onStartInputView(field(), false)

        assertThat(bindLines().last()).contains("breath:0")
        assertThat(service.breathStarts).isEqualTo(0)
        assertThat(service.renders).isEqualTo(0)
    }
}
