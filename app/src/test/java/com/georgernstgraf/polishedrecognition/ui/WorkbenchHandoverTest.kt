package com.georgernstgraf.polishedrecognition.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import java.io.File

/**
 * #282: the Workbench side of the take hand-over.
 *
 * The IME's workbench button launches this screen with `EXTRA_CONTINUE_TAKE`.
 * The screen then MOVES the paused take: it retargets the pause to our package,
 * shows the compose slot and focuses Raw with the keyboard; the following bind
 * resumes the take through `AutoStartPolicy` and it ends as ONE entry. There is
 * no self-resume (#287 — the hand-over always starts in another field; the
 * Workbench's own Raw field never sends the intent at all).
 *
 * Pinned here (B1 — two defence lines, the extra is consumed first and the
 * CURRENT controller state decides):
 *  - IDLE (also the "take ended between tap and onResume" edge) ⇒ the screen
 *    rests: no focus, no keyboard request, no take;
 *  - the extra runs exactly once (a repeated onResume or a rotation does not
 *    fire it again);
 *  - `onNewIntent` (singleTop) takes the same path, and an existing compose
 *    draft is materialised first — the hand-over adds an entry, it never
 *    eats one (N3, the two-entry case);
 *  - #287: the hand-over leaves the take PAUSED for the bind — no second take,
 *    and it still ends as one entry.
 */
@RunWith(RobolectricTestRunner::class)
class WorkbenchHandoverTest {

    private val app get() = RuntimeEnvironment.getApplication() as PolishedRecognitionApp

    private val controller: VoiceSessionController
        get() = app.voiceSessionController

    @Before
    fun setUp() {
        app.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        File(app.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        File(app.filesDir, FragmentJournal.DIR_NAME).deleteRecursively()
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
        // Blocked replays and the background recorder stay out of these tests.
        app.recoveryCoordinator.recordReplayFailures = false
        app.backgroundRecoveryStarted = true
    }

    @After
    fun tearDown() {
        if (controller.state != VoiceSessionController.State.IDLE) controller.cancel()
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
    }

    private fun sessionFile(name: String) = File(app.cacheDir, name)

    /** A paused take with a target, through the production restore path. */
    private fun pauseViaSnapshot(pkg: String?, durationMs: Long = 4200) {
        sessionFile("session.pcm").writeBytes(ByteArray(320))
        sessionFile("session.meta").writeText(
            buildString {
                append("{\"durationMs\":$durationMs,\"sessionId\":\"s1\"")
                pkg?.let { append(",\"pausePackage\":\"$it\"") }
                append("}")
            }
        )
        assertThat(controller.restore()).isTrue()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
    }

    private fun handoverIntent() =
        Intent(app, WorkbenchActivity::class.java)
            .putExtra(WorkbenchActivity.EXTRA_CONTINUE_TAKE, true)

    private fun builder(intent: Intent? = null): ActivityController<WorkbenchActivity> {
        val controller = if (intent == null) {
            Robolectric.buildActivity(WorkbenchActivity::class.java)
        } else {
            Robolectric.buildActivity(WorkbenchActivity::class.java, intent)
        }
        controller.get().ioDispatcher = Dispatchers.Unconfined
        return controller
    }

    private fun EditText.text() = text.toString()
    private fun WorkbenchActivity.raw() = findViewById<EditText>(R.id.workbench_raw)

    private fun idle() = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

    /** PAUSED (foreign app) + extra: the take moves, Raw opens, the bind resumes later. */
    @Test
    fun `a paused take lands in the compose slot with Raw open and retargeted`() {
        pauseViaSnapshot("com.example.chat")
        val builder = builder(handoverIntent())
        val requests = mutableListOf<View>()
        builder.get().requestKeyboard = { requests += it }
        val activity = builder.create().start().resume().visible().get().also { idle() }

        // The pause target is OUR app now — the next bind resumes (AutoStartPolicy).
        assertThat(controller.pausedPackage()).isEqualTo(app.packageName)
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
        // ＋ path: compose slot, Raw open + focused, keyboard requested.
        assertThat(activity.raw().text()).isEmpty()
        assertThat(activity.raw().hasFocus()).isTrue()
        assertThat(activity.raw().isShown).isTrue()
        assertThat(requests).containsExactly(activity.raw())
        // Nothing is written yet — the take is still running (one entry at Send).
        assertThat(DictationStore(app, fifoSize = { 10 }).loadAll()).isEmpty()
    }

    /**
     * #287: the hand-over moves the take but does NOT resume it — the IME's
     * following bind is what continues it (`AutoStartPolicy`). It still ends
     * as ONE entry (the entry-role pin of the former self-resume case).
     */
    @Test
    fun `the hand-over leaves the take PAUSED for the following bind`() {
        // The compose slot starts EMPTY (the N3 premise).
        pauseViaSnapshot(app.packageName)
        val builder = builder(handoverIntent())
        val activity = builder.create().start().resume().visible().get().also { idle() }

        // No self-resume: the pause survives with OUR package as its target.
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
        assertThat(controller.pausedPackage()).isEqualTo(app.packageName)
        // ONE take: the slot was opened once, no second start was asked for.
        assertThat(activity.raw().hasFocus()).isTrue()
        // The transcript ends in exactly one entry (NEW target: compose slot).
        activity.raw().setText("hallo welt")
        activity.onTranscriptArrived("hallo welt")
        idle()
        assertThat(DictationStore(app, fifoSize = { 10 }).loadAll().map { it.raw })
            .containsExactly("hallo welt")
    }

    /** B1 (Workbench side): IDLE swallows the extra — the entry rests. */
    @Test
    fun `IDLE with the extra leaves the screen resting`() {
        val builder = builder(handoverIntent())
        val requests = mutableListOf<View>()
        builder.get().requestKeyboard = { requests += it }
        val activity = builder.create().start().resume().visible().get().also { idle() }

        assertThat(controller.state).isEqualTo(VoiceSessionController.State.IDLE)
        assertThat(requests).isEmpty()
        assertThat(activity.raw().hasFocus()).isFalse()
        assertThat(activity.findViewById<View>(R.id.workbench_raw).visibility)
            .isEqualTo(View.GONE)
        assertThat(DictationStore(app, fifoSize = { 10 }).loadAll()).isEmpty()
    }

    /** The take ends between the tap and this resume: the extra is stale. */
    @Test
    fun `a take that ended before onResume leaves the screen resting`() {
        pauseViaSnapshot("com.example.chat")
        val builder = builder(handoverIntent())
        val requests = mutableListOf<View>()
        builder.get().requestKeyboard = { requests += it }
        val activity = builder.create().get()
        // The take dies while the window is being created (its process/the
        // user ended it) — onResume must read the LIVE state, not the extra.
        controller.cancel()

        builder.start().resume().visible()
        idle()

        assertThat(controller.state).isEqualTo(VoiceSessionController.State.IDLE)
        assertThat(requests).isEmpty()
        assertThat(activity.raw().hasFocus()).isFalse()
    }

    /** The extra is one-shot: a repeated onResume does not hand over twice. */
    @Test
    fun `the extra is consumed once - a repeated resume does not fire again`() {
        pauseViaSnapshot("com.example.chat")
        val builder = builder(handoverIntent())
        val requests = mutableListOf<View>()
        builder.get().requestKeyboard = { requests += it }
        builder.create().start().resume().visible().also { idle() }
        assertThat(requests).hasSize(1)

        builder.pause().resume().visible().also { idle() }

        assertThat(requests).hasSize(1) // no second newEntry()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
    }

    /** A rotation re-delivers the intent; the hand-over must not run again. */
    @Test
    fun `a rotation after the hand-over does not run it again`() {
        pauseViaSnapshot("com.example.chat")
        val builder = builder(handoverIntent())
        builder.create().start().resume().visible().also { idle() }

        val saved = Bundle()
        builder.pause().stop()
        builder.saveInstanceState(saved)
        builder.destroy()

        val reborn = builder()
        val requests = mutableListOf<View>()
        reborn.get().requestKeyboard = { requests += it }
        reborn.create(saved).start().resume().visible()
        idle()

        assertThat(requests).isEmpty()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
    }

    /**
     * onNewIntent (singleTop): the same path on a RUNNING screen — and an
     * existing compose draft is materialised first (N3, the two-entry case),
     * the hand-over never eats it.
     */
    @Test
    fun `onNewIntent takes the same path and keeps an existing compose draft`() {
        // A resting screen with a draft typed into the compose slot.
        val builder = builder()
        val requests = mutableListOf<View>()
        builder.get().requestKeyboard = { requests += it }
        val activity = builder.create().start().resume().visible().get().also { idle() }
        activity.raw().setText("entwurf")
        requests.clear()

        pauseViaSnapshot("com.example.chat")
        val intent = handoverIntent()
        builder.newIntent(intent)
        idle()

        // The draft became its own entry; the new compose slot is empty + open.
        assertThat(DictationStore(app, fifoSize = { 10 }).loadAll().map { it.raw })
            .containsExactly("entwurf")
        assertThat(activity.raw().text()).isEmpty()
        assertThat(activity.raw().hasFocus()).isTrue()
        assertThat(requests).containsExactly(activity.raw())
        assertThat(controller.pausedPackage()).isEqualTo(app.packageName)
        assertThat(activity.intent).isSameInstanceAs(intent)
    }

    /** Without the extra the entry rests — the launcher path is untouched (#270). */
    @Test
    fun `without the extra the entry rests`() {
        val builder = builder()
        val requests = mutableListOf<View>()
        builder.get().requestKeyboard = { requests += it }
        val activity = builder.create().start().resume().visible().get().also { idle() }

        assertThat(requests).isEmpty()
        assertThat(activity.raw().hasFocus()).isFalse()
        assertThat(DictationStore(app, fifoSize = { 10 }).loadAll()).isEmpty()
    }
}
