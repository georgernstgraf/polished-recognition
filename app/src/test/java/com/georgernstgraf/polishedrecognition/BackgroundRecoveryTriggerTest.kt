package com.georgernstgraf.polishedrecognition

import android.Manifest
import android.app.Application
import android.os.Looper
import android.view.inputmethod.EditorInfo
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.service.PolishedVoiceInputIME
import com.georgernstgraf.polishedrecognition.testing.CaptureThreadGuard
import com.georgernstgraf.polishedrecognition.ui.PermissionTrampolineActivity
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
 * #375: the event-driven healer triggers — the app foreground entry (first
 * Activity started) and the wake entry point itself.
 *
 * Every other surface's trigger is asserted in its own per-surface test
 * (`ImePauseEntryTest` → `ime-bind`, `ImeAutoStartGateTest` → `ime-record`,
 * `ImeCompletedHandoverTest` → `ime-delivered`, `WorkbenchActivityTest` →
 * `workbench-delivered` / `workbench-rescan`, `PolishedRecognitionServiceTest`
 * → `service-delivered`). The test application records every trigger and, by
 * default, calls no super — the tests here that want the REAL healer set
 * `wakeSuppressed = false`.
 */
@RunWith(RobolectricTestRunner::class)
class BackgroundRecoveryTriggerTest {

    private val context get() = RuntimeEnvironment.getApplication() as TestPolishedRecognitionApp
    private val journal get() = context.fragmentJournal

    private val session = "20260101-1200-aaaaaaaa"

    @Before
    fun setUp() {
        Toasts.cancelAll()
        context.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        File(context.filesDir, FragmentJournal.DIR_NAME).deleteRecursively()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        context.clearWakeTriggers()
        context.wakeSuppressed = true
    }

    @After
    fun tearDown() {
        File(context.filesDir, FragmentJournal.DIR_NAME).deleteRecursively()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        context.wakeSuppressed = true
        // #198/#269: the guard is installed fork-wide; a throwable it captured fails THIS test.
        CaptureThreadGuard.restoreAndFail()
    }

    /** An interrupted session heals by replay — auto-retryable since ever. */
    private fun seedInterrupted() {
        val audio = File(context.cacheDir, "seed-bg-$session.wav")
            .apply { writeBytes(ByteArray(64)) }
        journal.writePending(session, FragmentJournal.FragmentRecord(index = 0), audio)
    }

    // -------------------------------------------- the foreground wake (#375)

    private fun startActivity() =
        Robolectric.buildActivity(PermissionTrampolineActivity::class.java).create().start()

    @Test
    fun `the first started Activity fires one foreground wake (#375)`() {
        val first = startActivity()

        assertThat(context.wakeTriggers).containsExactly("foreground")

        // a second Activity in the same foreground does not wake again
        val second = startActivity()
        assertThat(context.wakeTriggers).containsExactly("foreground")

        // after both stopped, the next foreground entry fires again
        first.pause().stop()
        second.pause().stop()
        assertThat(context.wakeTriggers).containsExactly("foreground")

        val third = startActivity()
        assertThat(context.wakeTriggers).containsExactly("foreground", "foreground")
        third.pause().stop()
    }

    @Test
    fun `the default suppression records the trigger and never starts a run (#375)`() {
        seedInterrupted()

        context.wakeRecovery("test")
        Thread.sleep(200)

        assertThat(context.wakeTriggers).containsExactly("test")
        // no journal write, no coordinator run behind the test's back
        assertThat(journal.readSession(session)!!.lastReplayAttemptAtMs).isNull()
        assertThat(journal.readSession(session)!!.lastReplayFailure).isNull()
        assertThat(context.recoveryCoordinator.isRunning()).isFalse()
    }

    /**
     * #375 §6: a seeded unfinished session stays untouched through the REAL
     * IME hooks — bind (`onStartInputView`), the real start/record path
     * (`onInputViewDrawn` → `startIfPermitted` → `controller.start`) and a
     * clean completion (`handleCompletedSuccess`). The default suppression
     * records the three triggers and starts no healer run: no journal write,
     * no attempt/failure marker, and the session files stay byte-identical.
     */
    @Test
    fun `an IME bind record and completion with a seeded session writes nothing (#375)`() {
        seedInterrupted()
        val sessionDir = journal.sessionDir(session)
        val before = sessionDir.listFiles()!!.associate { it.name to it.readBytes() }
        shadowOf(context as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        context.clearWakeTriggers()

        val service = Robolectric.buildService(PolishedVoiceInputIME::class.java).create().get()
        try {
            service.onCreateInputView()
            service.onStartInputView(
                EditorInfo().apply {
                    packageName = "com.example.chat"
                    fieldId = 1
                },
                false
            )
            // the real record path: the window draws, startIfPermitted starts
            // a live take (stopped at once — a Robolectric recorder runs at CPU speed)
            service.onInputViewDrawn()
            assertThat(context.voiceSessionController.state)
                .isEqualTo(VoiceSessionController.State.RECORDING)
            context.voiceSessionController.cancel()
            service.handleCompletedSuccess(
                "Hallo Welt",
                VoiceSessionController.Event.Completed(result = Result.success("Hallo Welt"))
            )
            // give a suppressed-lost coroutine time to show up, if one existed
            Thread.sleep(200)

            assertThat(context.wakeTriggers)
                .containsAtLeast("ime-bind", "ime-record", "ime-delivered")
            assertThat(journal.readSession(session)!!.lastReplayAttemptAtMs).isNull()
            assertThat(journal.readSession(session)!!.lastReplayFailure).isNull()
            assertThat(context.recoveryCoordinator.isRunning()).isFalse()
            val after = sessionDir.listFiles()!!.associate { it.name to it.readBytes() }
            assertThat(after.keys).isEqualTo(before.keys)
            before.forEach { (name, bytes) -> assertThat(after[name]).isEqualTo(bytes) }
        } finally {
            if (context.voiceSessionController.state != VoiceSessionController.State.IDLE) {
                context.voiceSessionController.cancel()
            }
            service.onDestroy()
        }
    }

    // ----------------------------------------- the real implementation (#375)

    @Test
    fun `the real wake records the attempt and the blocked failure on the session`() {
        context.wakeSuppressed = false
        seedInterrupted()

        context.wakeRecovery("test")
        awaitRecorded(session)

        val marker = journal.readSession(session)!!
        assertThat(marker.lastReplayAttemptAtMs).isNotNull()
        assertThat(marker.lastReplayFailure).isNotNull()
        val summary = journal.recoverableSessions().first { it.sessionId == session }
        assertThat(summary.lastReplayAttemptAtMs).isNotNull()
        assertThat(summary.lastReplayFailure).isNotNull()
        assertThat(context.wakeTriggers).containsExactly("test")
    }

    /**
     * #375 fix round 1: the in-flight wake branch logs the truth (the run's
     * start instant) — the old hardcoded `candidates=0 started=false` line
     * printed a lie and cost a full mis-debugging round on the owner's device.
     * Pinned statically (the cheapest idiom for a log line): the fake line is
     * gone, the honest line and the wedge hint exist, and the recovery yield
     * gate is the deadline gate, not an unbounded while loop.
     */
    @Test
    fun `the in-flight wake log names the run start instead of a fake candidate count (#375)`() {
        val appSource = File(
            moduleDir(),
            "src/main/java/com/georgernstgraf/polishedrecognition/PolishedRecognitionApp.kt"
        ).readText()

        assertThat(appSource)
            .contains("skipped: run in flight since=\$since")
        assertThat(appSource).doesNotContain("candidates=0 started=false")
        assertThat(appSource).contains("possible wedge")
        assertThat(appSource)
            .contains("LivePathGate(state = { voiceSessionController.state }).await()")
        assertThat(appSource).doesNotContain("while (voiceSessionController.state")
    }

    private fun moduleDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/layout").isDirectory) return dir
            dir = dir.parentFile
        }
        throw AssertionError(
            "cannot locate the app module from " +
                File(System.getProperty("user.dir") ?: ".").absolutePath
        )
    }

    /**
     * Waits until the run is over: the journal fact appeared, the coordinator
     * reports no run in flight and the main looper is idled (`pitfalls/
     * testing.md` #370: the app-scoped coordinator runs on Dispatchers.Default/
     * Main under Robolectric).
     */
    private fun awaitRecorded(sessionId: String) {
        val coordinator = context.recoveryCoordinator
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            val marker = journal.readSession(sessionId)
            if (marker != null && marker.lastReplayFailure != null && !coordinator.isRunning()) {
                shadowOf(Looper.getMainLooper()).idle()
                return
            }
            Thread.sleep(25)
        }
        throw AssertionError("the healer run did not finish within 10 s")
    }
}
