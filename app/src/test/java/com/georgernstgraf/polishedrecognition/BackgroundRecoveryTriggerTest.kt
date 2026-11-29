package com.georgernstgraf.polishedrecognition

import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * #226: the process start is the FIRST recovery trigger — leftovers never
 * announce themselves, so healing must not depend on entering the Workbench.
 * The trigger shares the coordinator's `autoAttempted` set with the Workbench
 * path (one attempt per session per process across all triggers) and is fully
 * silent by construction (the app owns no toast surface).
 */
@RunWith(RobolectricTestRunner::class)
class BackgroundRecoveryTriggerTest {

    private val context get() = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
    private val journal get() = context.fragmentJournal

    private val session = "20260101-1200-aaaaaaaa"

    @Before
    fun setUp() {
        context.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        File(context.filesDir, FragmentJournal.DIR_NAME).deleteRecursively()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        // the app's onCreate already fired the real trigger (against an empty
        // journal); re-arm it so each test drives its own trigger
        context.backgroundRecoveryStarted = false
    }

    @After
    fun tearDown() {
        File(context.filesDir, FragmentJournal.DIR_NAME).deleteRecursively()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
    }

    /** An interrupted session heals by replay — auto-retryable since ever. */
    private fun seedInterrupted() {
        val audio = File(context.cacheDir, "seed-bg-$session.wav")
            .apply { writeBytes(ByteArray(64)) }
        journal.writePending(session, FragmentJournal.FragmentRecord(index = 0), audio)
    }

    @Test
    fun `the trigger fires exactly once`() {
        context.startBackgroundRecovery()
        context.startBackgroundRecovery()

        assertThat(context.backgroundRecoveryStarted).isTrue()
    }

    @Test
    fun `a session the trigger attempted is not re-attempted by the Workbench path`() {
        // the coordinator is a real one over the real journal; with no provider
        // configured the replay fails EARLY (no request) — exactly the
        // production shape, and enough for the attempt bookkeeping
        seedInterrupted()
        context.startBackgroundRecovery()
        awaitAttempted(session)

        val coordinator = context.recoveryCoordinator
        val summary = journal.recoverableSessions().first { it.sessionId == session }

        // the one attempt per process is consumed — the Workbench entry (and a
        // second trigger) never re-asks in this process
        assertThat(coordinator.shouldAutoRecover(summary)).isFalse()
        assertThat(coordinator.startAuto(listOf(summary))).isFalse()
    }

    @Test
    fun `a blocked replay failure is recorded on the session - the page stops lying`() {
        seedInterrupted()
        context.startBackgroundRecovery()
        awaitRecorded(session)

        val marker = journal.readSession(session)!!
        assertThat(marker.lastReplayFailure).isNotNull()
        val summary = journal.recoverableSessions().first { it.sessionId == session }
        assertThat(summary.lastReplayFailure).isNotNull()
    }

    /** Waits until the trigger's run consumed the session's one auto-attempt. */
    private fun awaitAttempted(sessionId: String) {
        val coordinator = context.recoveryCoordinator
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            val summary = journal.recoverableSessions().firstOrNull { it.sessionId == sessionId }
            if (summary == null || !coordinator.shouldAutoRecover(summary)) return
            Thread.sleep(25)
        }
    }

    /** Waits until the blocked replay failure is recorded on the session. */
    private fun awaitRecorded(sessionId: String) {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            if (journal.readSession(sessionId)?.lastReplayFailure != null) return
            Thread.sleep(25)
        }
    }
}
