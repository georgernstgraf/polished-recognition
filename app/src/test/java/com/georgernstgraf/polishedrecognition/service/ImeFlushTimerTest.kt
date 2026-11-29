package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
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
 * #228 (owner): a trash press in PAUSED kept the old duration on the timer —
 * only the resume showed 0:00. Root cause: flush() keeps the state
 * (RECORDING keeps capturing, PAUSED stays paused), so the emitted
 * StateChanged carries an unchanged #118 UiSignature and is suppressed —
 * `updateRecTimer()` never ran. In RECORDING the 1-s tick masks the defect
 * within a second; in PAUSED no tick runs and the display freezes.
 *
 * The fix follows the #218 principle: a deliberate user action beats the
 * render throttle — the flush handler invalidates the signature and repaints,
 * so both states read 0:00 immediately. Flush starts nothing and changes
 * nothing (#86 untouched): the state after a flush is asserted below.
 *
 * The PAUSED state is produced through the controller's own process-death
 * snapshot ([VoiceSessionController.restore]) — the same seam
 * `ImePauseEntryTest` uses, because a live take is poisonous under
 * Robolectric (the shadow AudioRecord returns full buffers with no I/O wait).
 */
@RunWith(RobolectricTestRunner::class)
class ImeFlushTimerTest {

    /** The start path is counted, not executed (`ImePauseEntryTest` pattern). */
    private class RecordingIme : PolishedVoiceInputIME() {
        var startCalls = 0

        override fun startIfPermitted() {
            startCalls++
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
        app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        shadowOf(app as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        // Hermetic: a snapshot from another test class in the same sandbox
        // would silently change every entry decision.
        app.imeConfigChangeMs = 0L
        app.imeLastField = null
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
        // #198: the app's global crash handler turns one uncaught background
        // throwable into `exit value 2` and no trace — capture instead.
        CaptureThreadGuard.install()
        service = Robolectric.buildService(RecordingIme::class.java).create().get()
    }

    @After
    fun tearDown() {
        if (controller.state != VoiceSessionController.State.IDLE) controller.cancel()
        service.onDestroy()
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
        // #198: restore the app's handler; fails the test if it saw a throwable.
        CaptureThreadGuard.restoreAndFail()
    }

    private fun sessionFile(name: String) = File(app.cacheDir, name)

    private fun field(fieldId: Int = 1, pkg: String = "com.example.chat") = EditorInfo().apply {
        packageName = pkg
        this.fieldId = fieldId
    }

    /** Puts the controller into PAUSED with a buffered duration, no live capture. */
    private fun pauseViaSnapshot(durationMs: Long = 4200) {
        sessionFile("session.pcm").writeBytes(ByteArray(320))
        sessionFile("session.meta").writeText(
            "{\"durationMs\":$durationMs,\"sessionId\":\"s1\"," +
                "\"pausePackage\":\"com.example.chat\"}"
        )

        assertThat(controller.restore()).isTrue()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
    }

    /**
     * The reported defect: a trash press in PAUSED must zero the timer on the
     * spot, without needing a resume to repaint it.
     */
    @Test
    fun `flushing a paused take shows 0 00 immediately`() {
        val view = service.onCreateInputView()
        service.onStartInputView(field(), false)
        pauseViaSnapshot()
        val timer = view.findViewById<TextView>(R.id.ime_rec_timer)

        // Precondition: the paused take shows its buffered duration.
        assertThat(timer.text.toString()).isEqualTo("0:04")

        view.findViewById<ImageButton>(R.id.ime_flush_button).performClick()

        assertThat(timer.text.toString()).isEqualTo("0:00")
        // #86 semantics unchanged: the trash starts nothing and switches
        // nothing — the state stays paused.
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
    }

    /**
     * The RECORDING half of the defect: flush is a real text change, not a
     * wait for the 1-s tick (`recTick` runs only in RECORDING, so the tick
     * masks the stale text there within a second — PAUSED has no such mask).
     */
    @Test
    fun `flushing a recording take shows 0 00 without the tick wait`() {
        val view = service.onCreateInputView()
        service.onStartInputView(field(), false)
        pauseViaSnapshot()
        service.onStartInputView(field(), false)
        val timer = view.findViewById<TextView>(R.id.ime_rec_timer)

        // Resume the paused take — the buffered duration survives into
        // RECORDING, so the timer is nonzero without any clock advance.
        view.findViewById<ImageButton>(R.id.ime_pause_resume_button).performClick()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        assertThat(timer.text.toString()).isEqualTo("0:04")

        view.findViewById<ImageButton>(R.id.ime_flush_button).performClick()

        assertThat(timer.text.toString()).isEqualTo("0:00")
        // #86 semantics unchanged: the recording continues with a fresh buffer.
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        controller.cancel()
    }
}
