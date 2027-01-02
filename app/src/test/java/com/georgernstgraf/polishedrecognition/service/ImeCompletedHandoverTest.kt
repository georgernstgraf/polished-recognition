package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageButton
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.TestPolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.pipeline.SttFailure
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.service.AutoStartPolicy.EntryAction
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
import org.robolectric.shadows.ShadowToast
import java.io.File
import com.georgernstgraf.polishedrecognition.ui.Toasts

/**
 * #277: a successful send inserts the text once and then CLOSES the voice
 * keyboard (`requestHideSelf(0)`) — without switching the IME, so the next
 * field tap opens Polished again and records right away (owner decision F6:
 * "we record again right away — resume if a begun take is there").
 *
 * The #174 regression this pins down on the other side: the #133 hand-back
 * switched the DEFAULT IME to the typing keyboard (`switchInputMethod`).
 * Hiding never does that — only `switchInputMethod` changes the default
 * (#155), so `switchedTo` stays empty.
 *
 * #277 also removed the #177 post-send park: there is no parked bar any
 * more, and a rebind after the send records instead of staying silent.
 */
@RunWith(RobolectricTestRunner::class)
class ImeCompletedHandoverTest {

    /**
     * Records what the service would do to the keyboard and the editor. The
     * start path is counted instead of executed: under Robolectric the shadow
     * `AudioRecord` fills at CPU speed (PITFALLS — a live take must not
     * outlive its assert), and this class only needs to know whether a start
     * was requested. `ImeAutoStartGateTest` proves a counted request really
     * becomes a recording.
     */
    private class RecordingIme : PolishedVoiceInputIME() {
        val switchedTo = mutableListOf<String?>()
        var hideCalls = 0
        var startCalls = 0
        val inserted = mutableListOf<String>()

        // The readable world: the held-delivery path (unreadable sends) is
        // pinned by `ImeHeldDeliveryTest`, which starts unreadable.
        override fun fieldReadable(): Boolean = true

        override fun switchInputMethod(id: String?) {
            switchedTo += id
        }

        override fun requestHideSelf(flags: Int) {
            hideCalls++
        }

        override fun insertResultText(text: String) {
            inserted += text
        }

        override fun startIfPermitted() {
            startCalls++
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
        // #277: without the mic permission there is no auto-start at all, and
        // the auto-start tests would pass for the wrong reason. The F5 test
        // revokes it deliberately.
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

    /**
     * Puts the controller into PAUSED with a target, without a live capture —
     * copied from `ImePauseEntryTest` (a real `pause()` fills the shadow
     * recorder at CPU speed, PITFALLS): a hand-crafted process-death snapshot
     * restored through the production path (the same one a killed IME uses on
     * the device).
     */
    private fun pauseViaSnapshot(pkg: String, durationMs: Long = 4200) {
        sessionFile("session.pcm").writeBytes(ByteArray(320))
        sessionFile("session.meta").writeText(
            "{\"durationMs\":$durationMs,\"sessionId\":\"s1\",\"pausePackage\":\"$pkg\"}"
        )

        assertThat(controller.restore()).isTrue()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
        assertThat(controller.pausedPackage()).isEqualTo(pkg)
    }

    private fun completed(text: String) = VoiceSessionController.Event.Completed(
        result = Result.success(text)
    )

    /**
     * #186: a raw-mode rescue event — the device case was an offline session
     * whose every fragment failed, so the delivered text was EMPTY.
     */
    private fun rescued(
        text: String,
        failure: SttFailure? = SttFailure.OFFLINE,
        message: String? = "No usable network — saved for later"
    ) = VoiceSessionController.Event.Completed(
        result = Result.success(text),
        partial = VoiceSessionController.Event.PartialInfo(
            failedIndex = 1,
            chunkCount = 1,
            failure = failure,
            message = message
        )
    )

    private fun field(fieldId: Int = 1) = EditorInfo().apply {
        packageName = "com.example.chat"
        this.fieldId = fieldId
    }

    @Test
    fun `a successful send inserts the text without switching the IME`() {
        service.handleCompletedSuccess("Hallo Welt", completed("Hallo Welt"))

        assertThat(service.inserted).containsExactly("Hallo Welt")
        assertThat(service.switchedTo).isEmpty()
        assertThat(service.hideCalls).isEqualTo(1)
    }

    /**
     * #375: a clean successful live delivery wakes the healer; a raw-mode
     * rescue (partial != null) does not.
     */
    @Test
    fun `a clean send wakes the healer - a rescue does not (#375)`() {
        val testApp = app as TestPolishedRecognitionApp
        testApp.clearWakeTriggers()

        service.handleCompletedSuccess("Hallo Welt", completed("Hallo Welt"))
        assertThat(testApp.wakeTriggers).containsExactly("ime-delivered")

        testApp.clearWakeTriggers()
        service.handleCompletedSuccess("Teil", rescued("Teil"))
        assertThat(testApp.wakeTriggers).isEmpty()
    }

    @Test
    fun `a successful send hides the voice keyboard`() {
        service.handleCompletedSuccess("Hallo Welt", completed("Hallo Welt"))

        assertThat(service.hideCalls).isEqualTo(1)
    }

    @Test
    fun `a redelivered result takes the same path - insert once and hide`() {
        val event = VoiceSessionController.Event.Completed(
            result = Result.success("nach der Rotation"),
            redelivered = true
        )

        service.handleCompletedSuccess("nach der Rotation", event)

        assertThat(service.inserted).containsExactly("nach der Rotation")
        assertThat(service.switchedTo).isEmpty()
        assertThat(service.hideCalls).isEqualTo(1)
    }

    /**
     * #277 (F6, owner: "we record again right away"): after the send-hide the
     * re-opened keyboard records on the same field without tapping the
     * new-take button — that is the #192 owner line ("tap to edit text, it
     * should just start a new dictation") and the whole point of removing the
     * park.
     */
    @Test
    fun `the re-opened keyboard records again - no tap needed`() {
        service.onCreateInputView()
        service.onStartInputView(field(), false)

        service.handleCompletedSuccess("Hallo Welt", completed("Hallo Welt"))
        service.onStartInputView(field(), false)
        service.onInputViewDrawn()

        assertThat(service.startCalls).isEqualTo(1)
        assertThat(service.lastEntryAction).isEqualTo(EntryAction.FRESH_START)
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.IDLE)
        assertThat(shadowOf(service).lastForegroundNotification).isNull()
    }

    /**
     * #277 (F6): a take that was begun (paused) in the SAME app before the
     * keyboard closed is CONTINUED on the re-open — `RESUME`, no fresh take,
     * the audio keeps hanging on. That is the "evtl. resume wenn noch
     * begonnenes da ist" half of the owner decision.
     */
    @Test
    fun `a paused take of the same app resumes when the keyboard re-opens after a send-hide`() {
        service.onCreateInputView()
        service.onStartInputView(field(), false)
        pauseViaSnapshot("com.example.chat")

        // The keyboard closed (the send-hide, or the user's nav-bar close).
        service.onWindowHidden()

        service.onStartInputView(field(), false)

        assertThat(service.lastEntryAction).isEqualTo(EntryAction.RESUME)
        assertThat(service.startCalls).isEqualTo(0)
    }

    /**
     * #277 (F6, counter-check): a paused take of ANOTHER app is not revived —
     * the entry decision still reads FRESH_START and the #217/#233 leftover
     * chain decides what happens to the old audio (`ImePauseEntryTest` pins
     * the whole release path).
     */
    @Test
    fun `a paused take of ANOTHER app still yields a fresh take`() {
        service.onCreateInputView()
        service.onStartInputView(field(), false)
        pauseViaSnapshot("com.example.mail")

        service.onStartInputView(field(), false)

        assertThat(service.lastEntryAction).isEqualTo(EntryAction.FRESH_START)
    }

    /**
     * #277 (F5): the only lasting empty bar is the one without the mic
     * permission — nothing can auto-start there, so the bar says why, with the
     * same sentence the mic-guard abort uses.
     */
    @Test
    fun `a bind without the microphone permission explains itself`() {
        shadowOf(app as Application).denyPermissions(Manifest.permission.RECORD_AUDIO)
        service.onCreateInputView()
        ShadowToast.reset()
        Toasts.cancelAll()

        service.onStartInputView(field(), false)

        assertThat(service.lastEntryAction).isEqualTo(EntryAction.NONE)
        assertThat(Toasts.pendingTexts().lastOrNull().toString())
            .contains(app.getString(R.string.ime_mic_blocked))
    }

    /** The counter-check: with the permission the same bind starts and stays silent. */
    @Test
    fun `a bind with the microphone permission stays silent`() {
        service.onCreateInputView()
        ShadowToast.reset()
        Toasts.cancelAll()

        service.onStartInputView(field(), false)

        assertThat(service.lastEntryAction).isEqualTo(EntryAction.FRESH_START)
        assertThat(Toasts.pendingTexts()).isEmpty()
    }

    /**
     * #277/#334: the empty bar is the no-take bar — the new-take button
     * (calm `PauseIndicatorDrawable`, "New take") live, send and flush inert,
     * the timer at `0:00`, no stage line (a plain pause look). A tap on it
     * requests a fresh take and the bar stays identical: with nothing buffered
     * the plane is dead, so there is no "normal idle" form with a live send
     * any more (owner: a control is live only when pressing it has an effect).
     */
    @Test
    fun `the empty bar shows resume and a tap on it asks for a fresh take`() {
        val view = service.onCreateInputView()
        service.onStartInputView(field(), false)
        service.handleCompletedSuccess("Hallo Welt", completed("Hallo Welt"))

        val resume = view.findViewById<ImageButton>(R.id.ime_pause_resume_button)
        val send = view.findViewById<ImageButton>(R.id.ime_send_button)
        val flush = view.findViewById<ImageButton>(R.id.ime_flush_button)
        val timer = view.findViewById<TextView>(R.id.ime_rec_timer)
        val stage = view.findViewById<TextView>(R.id.ime_stage_text)
        assertThat(resume.isEnabled).isTrue()
        assertThat(resume.contentDescription)
            .isEqualTo(service.getString(R.string.ime_new_take_desc))
        assertThat(send.isEnabled).isFalse()
        assertThat(flush.isEnabled).isFalse()
        assertThat(timer.visibility).isEqualTo(View.VISIBLE)
        assertThat(timer.text.toString()).isEqualTo("0:00")
        assertThat(stage.visibility).isEqualTo(View.GONE)

        resume.performClick()

        assertThat(service.startCalls).isEqualTo(1)
        // The fresh take is not RUNNING in this test (the start is counted,
        // not executed) — so the bar is the same empty bar: still no plane,
        // still the new-take button, still no stage line.
        assertThat(send.isEnabled).isFalse()
        assertThat(resume.contentDescription)
            .isEqualTo(service.getString(R.string.ime_new_take_desc))
        assertThat(stage.visibility).isEqualTo(View.GONE)
    }

    /** #277: a field change starts a fresh take too — no park left to end. */
    @Test
    fun `a different field starts a fresh take after a send`() {
        service.onCreateInputView()
        service.onStartInputView(field(1), false)
        service.handleCompletedSuccess("Hallo Welt", completed("Hallo Welt"))

        service.onStartInputView(field(2), false)
        service.onInputViewDrawn()

        assertThat(service.startCalls).isEqualTo(1)
    }

    /**
     * #186 (device defect): a fully failed raw-mode session — airplane mode,
     * every fragment OFFLINE — was delivered as an empty "rescue success". The
     * IME inserted nothing and said nothing, while the controller had already
     * marked the journal complete and deleted it.
     *
     * An empty rescue inserts NOTHING and always tells the user why plus where
     * the recording waits — exactly one Toast, never a generic failure one.
     * #277: the keyboard stays, because that message lives in the IME
     * window's strip and would die with it.
     */
    @Test
    fun `an empty raw-mode rescue inserts nothing and tells the user where the audio is`() {
        ShadowToast.reset()
        Toasts.cancelAll()

        service.handleCompletedSuccess("", rescued(""))

        assertThat(service.inserted).isEmpty()
        assertThat(Toasts.pendingTexts()).hasSize(1)
        val toast = Toasts.pendingTexts().single().toString()
        // #333: the key line comes first, the short error-class label second;
        // the technical message is logged, never put into the system toast.
        assertThat(toast.lines().first()).isEqualTo(app.getString(R.string.ime_rescue_saved))
        assertThat(toast).contains(app.getString(R.string.ime_stt_offline))
        assertThat(toast).doesNotContain("No usable network — saved for later")
        assertThat(toast.lines().size).isAtMost(2)
        // #277: a rescue never closes the keyboard — its message is readable.
        assertThat(service.hideCalls).isEqualTo(0)
    }

    /**
     * #186: a rescue that DID recover text inserts it — and shows the same one
     * Toast, because the session is still incomplete. #277: it keeps the
     * keyboard for the same reason (the message is what the user must read).
     */
    @Test
    fun `a non-blank raw-mode rescue inserts the recovered text and the same Toast`() {
        ShadowToast.reset()
        Toasts.cancelAll()

        service.handleCompletedSuccess("erster Teil", rescued("erster Teil"))

        assertThat(service.inserted).containsExactly("erster Teil")
        assertThat(Toasts.pendingTexts()).hasSize(1)
        val toast = Toasts.pendingTexts().single().toString()
        assertThat(toast).contains(app.getString(R.string.ime_rescue_saved))
        assertThat(toast).doesNotContain("No usable network — saved for later")
        assertThat(toast.lines().size).isAtMost(2)
        assertThat(service.hideCalls).isEqualTo(0)
    }
}
