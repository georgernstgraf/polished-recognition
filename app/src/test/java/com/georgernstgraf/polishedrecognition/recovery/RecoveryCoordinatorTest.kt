package com.georgernstgraf.polishedrecognition.recovery

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.georgernstgraf.polishedrecognition.dictation.Dictation
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.pipeline.JournalReplay
import com.georgernstgraf.polishedrecognition.pipeline.SttFailure
import com.georgernstgraf.polishedrecognition.pipeline.SttRequestRunner
import com.georgernstgraf.polishedrecognition.pipeline.SttRequestShape
import com.georgernstgraf.polishedrecognition.pipeline.TranscriptionPipeline
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * #185/#375: the recovery run — what gets stored, what is deleted (and never the
 * other way round), which sessions the healer retries automatically, the
 * oldest-first order, the real-request pacing and the rotation that keeps a
 * deterministically failing zombie from starving younger healable pages.
 */
@RunWith(RobolectricTestRunner::class)
class RecoveryCoordinatorTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var journal: FragmentJournal
    private lateinit var replay: JournalReplay
    private lateinit var pipeline: TranscriptionPipeline
    private lateinit var controller: VoiceSessionController
    private lateinit var dictations: DictationStore
    private lateinit var coordinator: RecoveryCoordinator
    private lateinit var pacing: RecoveryPacing

    private val outcomes = mutableListOf<RecoveryCoordinator.Outcome>()
    private var clock = 1_700_000_000_000L
    private var pacingClock = 10_000_000_000L
    private var activeSession: String? = null
    private var tokenFixed = false

    /** Every replay the coordinator asked for, in call order. */
    private val replayed = mutableListOf<String>()

    private val session = "20260101-1200-aaaaaaaa"
    private val other = "20260102-0900-bbbbbbbb"
    private val third = "20260103-0900-cccccccc"

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        journal = FragmentJournal(tmp.newFolder("journal"), now = { clock++ })
        replay = mockk()
        pipeline = mockk()
        controller = mockk(relaxed = true)
        every { controller.state } returns VoiceSessionController.State.IDLE
        every { controller.activeSessionId() } answers { activeSession }
        dictations = DictationStore(context, fifoSize = { 10 })
        pacing = RecoveryPacing(now = { pacingClock })
        coordinator = RecoveryCoordinator(
            journal = journal,
            replay = replay,
            pipeline = pipeline,
            dictationStore = dictations,
            controller = { controller },
            scope = CoroutineScope(Dispatchers.Unconfined),
            ioDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined,
            pacing = pacing
        )
        coordinator.onFinished = { outcomes += it }
    }

    private fun seed(id: String, failureClass: String? = null) {
        val file = tmp.newFile("$id.wav").apply { writeBytes(ByteArray(64)) }
        journal.writePending(
            id,
            FragmentJournal.FragmentRecord(index = 0, durationMs = 7_000L),
            file
        )
        failureClass?.let {
            journal.markFailed(id, 0, "HTTP 500", failureClass = it, httpCode = 500)
        }
    }

    private fun summaryOf(id: String) = journal.recoverableSessions().first { it.sessionId == id }

    private fun allDictations(): List<Dictation> = dictations.loadAll()

    /** A replay failure that really asked the provider. */
    private fun realFailure(
        message: String = "fragment 0: HTTP 500",
        failure: SttFailure = SttFailure.TERMINAL
    ): Result<JournalReplay.ReplayResult> = Result.failure(
        IllegalStateException(
            message,
            SttRequestRunner.SttRequestException(message, 500, failure)
        )
    )

    /** A replay failure that never reached the network (offline gate, missing audio). */
    private fun gatedFailure(failure: SttFailure = SttFailure.OFFLINE): Result<JournalReplay.ReplayResult> =
        Result.failure(
            IllegalStateException(
                "fragment 0: $failure",
                SttRequestRunner.SttRequestException("fragment 0: $failure", null, failure)
            )
        )

    private fun replayAnswers(answer: (String) -> Result<JournalReplay.ReplayResult>) {
        coEvery { replay.replay(any(), any()) } answers {
            val id = firstArg<String>()
            replayed += id
            answer(id)
        }
    }

    private fun healable(id: String, text: String = "Hallo Welt.") {
        coEvery { replay.replay(id, any()) } coAnswers {
            replayed += id
            Result.success(JournalReplay.ReplayResult("hallo welt", 2, 1))
        }
        coEvery { pipeline.finishTranscription(any(), any()) } returns Result.success(text)
    }

    @Test
    fun `every unfinished session is retried automatically - AUTH and BUDGET included (#375)`() {
        seed(session, failureClass = "TRANSIENT")
        seed(other, failureClass = "AUTH")
        seed(third, failureClass = "BUDGET")

        assertThat(coordinator.shouldAutoRecover(summaryOf(session))).isTrue()
        assertThat(coordinator.shouldAutoRecover(summaryOf(other))).isTrue()
        assertThat(coordinator.shouldAutoRecover(summaryOf(third))).isTrue()
    }

    @Test
    fun `a completed session is never auto-recovered`() {
        seed(session, failureClass = "TRANSIENT")
        seed(other, failureClass = "TRANSIENT")
        journal.markCompleted(other)

        assertThat(coordinator.shouldAutoRecover(summaryOf(session))).isTrue()
        assertThat(coordinator.shouldAutoRecover(summaryOf(other))).isFalse()
    }

    @Test
    fun `the session the IME still owns is never recovered`() {
        seed(session, failureClass = "TRANSIENT")
        activeSession = session

        assertThat(coordinator.shouldAutoRecover(summaryOf(session))).isFalse()
    }

    @Test
    fun `a successful run stores the polished text and deletes the journal session`() {
        seed(session, failureClass = "TRANSIENT")
        healable(session, "Hallo Welt.")

        assertThat(coordinator.startAuto(listOf(summaryOf(session)))).isTrue()

        assertThat(allDictations().map { it.raw }).containsExactly("Hallo Welt.")
        assertThat(journal.sessionDir(session).exists()).isFalse()
        assertThat(outcomes.single().recovered).isEqualTo(1)
        assertThat(coordinator.isRunning()).isFalse()
    }

    @Test
    fun `a failed polish still stores the raw transcript`() {
        seed(session, failureClass = "TRANSIENT")
        coEvery { replay.replay(session, any()) } returns
            Result.success(JournalReplay.ReplayResult("hallo welt", 2, 1))
        coEvery { pipeline.finishTranscription(any(), any()) } returns
            Result.failure(IllegalStateException("LLM post-processing failed: HTTP 500"))

        coordinator.startAuto(listOf(summaryOf(session)))

        assertThat(allDictations().map { it.raw }).containsExactly("hallo welt")
        assertThat(journal.sessionDir(session).exists()).isFalse()
    }

    @Test
    fun `a failed re-run keeps the journal and reports the reason`() {
        seed(session, failureClass = "TRANSIENT")
        coEvery { replay.replay(session, any()) } returns realFailure()

        coordinator.startAuto(listOf(summaryOf(session)))

        assertThat(allDictations()).isEmpty()
        assertThat(journal.sessionDir(session).exists()).isTrue()
        assertThat(outcomes.single().failures.single().message).contains("HTTP 500")
    }

    @Test
    fun `a second run is refused while one is active`() {
        seed(session, failureClass = "TRANSIENT")
        val gate = CompletableDeferred<Unit>()
        coEvery { replay.replay(session, any()) } coAnswers {
            gate.await()
            Result.success(JournalReplay.ReplayResult("text", 1, 1))
        }
        coEvery { pipeline.finishTranscription(any(), any()) } returns Result.success("Text")

        assertThat(coordinator.startAuto(listOf(summaryOf(session)))).isTrue()
        assertThat(coordinator.isRunning()).isTrue()
        assertThat(coordinator.startAuto(listOf(summaryOf(session)))).isFalse()

        gate.complete(Unit)
        assertThat(coordinator.isRunning()).isFalse()
        assertThat(allDictations()).hasSize(1)
    }

    @Test
    fun `an automatic attempt is made only once per process`() {
        seed(session, failureClass = "TRANSIENT")
        coEvery { replay.replay(session, any()) } returns realFailure()
        coEvery { pipeline.finishTranscription(any(), any()) } returns Result.success("x")

        assertThat(coordinator.startAuto(listOf(summaryOf(session)))).isTrue()
        // #375: the session is NOT excluded any more — it stays a candidate
        assertThat(coordinator.shouldAutoRecover(summaryOf(session))).isTrue()
        // but the failed real request paces the process: inside the window no run starts
        assertThat(coordinator.startAuto(listOf(summaryOf(session)))).isFalse()
    }

    @Test
    fun `the oldest session is replayed first (#375)`() {
        seed(session, failureClass = "TRANSIENT")
        seed(other, failureClass = "TRANSIENT")
        seed(third, failureClass = "TRANSIENT")
        replayAnswers { Result.success(JournalReplay.ReplayResult("text", 1, 1)) }
        coEvery { pipeline.finishTranscription(any(), any()) } returns Result.success("Text")

        assertThat(coordinator.startAuto(journal.recoverableSessions())).isTrue()

        assertThat(replayed).containsExactly(session, other, third).inOrder()
    }

    @Test
    fun `a successful heal continues immediately with the next session (#375)`() {
        seed(session)
        seed(other)
        replayAnswers { Result.success(JournalReplay.ReplayResult("text", 1, 1)) }
        coEvery { pipeline.finishTranscription(any(), any()) } returns Result.success("Text")

        assertThat(coordinator.startAuto(journal.recoverableSessions())).isTrue()

        assertThat(allDictations()).hasSize(2)
        assertThat(outcomes.single().recovered).isEqualTo(2)
    }

    @Test
    fun `a failed real request sets the 60 s pacing clock and stops the run`() {
        seed(session)
        seed(other)
        replayAnswers { realFailure() }

        assertThat(coordinator.startAuto(journal.recoverableSessions())).isTrue()

        // the first session failed with a real request — the second is not tried
        assertThat(replayed).containsExactly(session)
        assertThat(pacing.mayAttemptRealRequest()).isFalse()
        // a second start inside the window is refused as a whole
        assertThat(coordinator.startAuto(journal.recoverableSessions())).isFalse()
        assertThat(replayed).containsExactly(session)
        // exactly at 60 s the next run may start
        pacingClock += RecoveryPacing.FAILED_REQUEST_SPACING_MS
        assertThat(pacing.mayAttemptRealRequest()).isTrue()
        assertThat(coordinator.startAuto(journal.recoverableSessions())).isTrue()
    }

    @Test
    fun `the oldest zombie does not starve a younger healable session (#375 liveness)`() {
        seed(session, failureClass = "TERMINAL")
        seed(other, failureClass = "OFFLINE")
        coEvery { replay.replay(session, any()) } coAnswers {
            replayed += session
            realFailure()
        }
        healable(other, "Junger Text")

        // run 1: the zombie (oldest) is tried first, fails with a real request,
        // paces the process and stops — the younger session is NOT reached yet.
        assertThat(coordinator.startAuto(journal.recoverableSessions())).isTrue()
        assertThat(replayed).containsExactly(session)
        assertThat(coordinator.isRunning()).isFalse()

        // the zombie is still a candidate — it was never excluded and its journal stays
        assertThat(journal.sessionDir(session).exists()).isTrue()
        assertThat(coordinator.shouldAutoRecover(summaryOf(session))).isTrue()

        // after the pacing window the de-prioritised zombie moves behind the
        // never-failed session: the younger one heals
        pacingClock += RecoveryPacing.FAILED_REQUEST_SPACING_MS
        assertThat(coordinator.startAuto(journal.recoverableSessions())).isTrue()

        assertThat(allDictations().map { it.raw }).containsExactly("Junger Text")
        assertThat(journal.sessionDir(other).exists()).isFalse()
        // the run did reach the younger session first and only then the zombie again
        assertThat(replayed.take(2)).containsExactly(session, other).inOrder()
        assertThat(journal.sessionDir(session).exists()).isTrue()
        assertThat(coordinator.shouldAutoRecover(summaryOf(session))).isTrue()
    }

    @Test
    fun `two real-failed sessions rotate - the second paced run heals the other one (#375)`() {
        val zombie = session   // older, fails deterministically (TERMINAL)
        val auth = other       // younger, failed AUTH before the token was fixed
        seed(zombie, failureClass = "TERMINAL")
        seed(auth, failureClass = "AUTH")
        coEvery { replay.replay(zombie, any()) } coAnswers {
            replayed += zombie
            realFailure()
        }
        coEvery { replay.replay(auth, any()) } coAnswers {
            replayed += auth
            if (tokenFixed) Result.success(JournalReplay.ReplayResult("geheilt", 1, 1))
            else realFailure("fragment 0: HTTP 401", SttFailure.AUTH)
        }
        coEvery { pipeline.finishTranscription(any(), any()) } returns Result.success("Geheilt")

        // run 1: the zombie fails with a real request
        coordinator.startAuto(journal.recoverableSessions())
        assertThat(replayed).containsExactly(zombie)

        // run 2 (after the window): the never-failed AUTH session goes first and
        // fails too (still the wrong token) — now both are in the rotation
        pacingClock += RecoveryPacing.FAILED_REQUEST_SPACING_MS
        coordinator.startAuto(journal.recoverableSessions())
        assertThat(replayed).containsExactly(zombie, auth).inOrder()

        // the user fixes the token
        tokenFixed = true

        // run 3 (after the window): least recently failed first → the zombie
        pacingClock += RecoveryPacing.FAILED_REQUEST_SPACING_MS
        coordinator.startAuto(journal.recoverableSessions())
        assertThat(replayed).containsExactly(zombie, auth, zombie).inOrder()
        assertThat(allDictations()).isEmpty()

        // run 4 (after the window): the zombie moved to the tail after its
        // failure, so the AUTH session is tried first and heals
        pacingClock += RecoveryPacing.FAILED_REQUEST_SPACING_MS
        coordinator.startAuto(journal.recoverableSessions())
        assertThat(allDictations().map { it.raw }).containsExactly("Geheilt")
        assertThat(journal.sessionDir(auth).exists()).isFalse()
        assertThat(journal.sessionDir(zombie).exists()).isTrue()
        assertThat(replayed.take(5)).containsExactly(zombie, auth, zombie, auth, zombie).inOrder()
    }

    @Test
    fun `zero-request failures never pace and are retried on the very next wake (#375)`() {
        seed(session, failureClass = "OFFLINE")
        replayAnswers { gatedFailure(SttFailure.OFFLINE) }

        // run 1: a zero-request attempt — no clock, no rotation entry
        assertThat(coordinator.startAuto(journal.recoverableSessions())).isTrue()
        assertThat(pacing.mayAttemptRealRequest()).isTrue()
        assertThat(journal.recoverableSessions().single().lastReplayAttemptAtMs).isNotNull()

        // the very next wake starts at once (no 60 s wait)
        assertThat(coordinator.startAuto(journal.recoverableSessions())).isTrue()
        assertThat(replayed).containsExactly(session, session).inOrder()
    }

    @Test
    fun `a blocked replay never paces and is re-attempted immediately (#375)`() {
        seed(session)
        replayAnswers { Result.failure(JournalReplay.ReplayBlocked("STT provider not configured")) }

        assertThat(coordinator.startAuto(journal.recoverableSessions())).isTrue()
        assertThat(pacing.mayAttemptRealRequest()).isTrue()
        assertThat(journal.readSession(session)!!.lastReplayAttemptAtMs).isNotNull()
        assertThat(journal.sessionDir(session).exists()).isTrue()

        assertThat(coordinator.startAuto(journal.recoverableSessions())).isTrue()
        assertThat(replayed).containsExactly(session, session).inOrder()
    }

    @Test
    fun `a zero-request failure neither sets the clock nor stops the run (#375)`() {
        seed(session, failureClass = "OFFLINE")
        seed(other, failureClass = "LOCAL_NETWORK")
        seed(third, failureClass = "TRANSIENT")
        coEvery { replay.replay(session, any()) } coAnswers {
            replayed += session
            gatedFailure(SttFailure.OFFLINE)
        }
        coEvery { replay.replay(other, any()) } coAnswers {
            replayed += other
            gatedFailure(SttFailure.LOCAL_NETWORK)
        }
        healable(third, "Dritter Text")

        assertThat(coordinator.startAuto(journal.recoverableSessions())).isTrue()

        // the two zero-request failures did not stop the loop: the third heals
        assertThat(replayed).containsExactly(session, other, third).inOrder()
        assertThat(allDictations().map { it.raw }).containsExactly("Dritter Text")
        assertThat(pacing.mayAttemptRealRequest()).isTrue()
    }

    @Test
    fun `markReplayAttempt is written before every replay - a blocked one included (#375)`() {
        seed(session, failureClass = "AUTH")
        replayAnswers { Result.failure(JournalReplay.ReplayBlocked("no fragments to replay")) }

        coordinator.startAuto(listOf(summaryOf(session)))

        val marker = journal.readSession(session)!!
        assertThat(marker.lastReplayAttemptAtMs).isNotNull()
        assertThat(journal.recoverableSessions().single().lastReplayAttemptAtMs).isNotNull()
    }

    @Test
    fun `the run's ids are published while the run is active and cleared after (#375)`() {
        seed(session)
        seed(other)
        val gate = CompletableDeferred<Unit>()
        coEvery { replay.replay(session, any()) } coAnswers {
            replayed += session
            gate.await()
            Result.success(JournalReplay.ReplayResult("text", 1, 1))
        }
        healable(other, "Zweiter Text")

        coordinator.startAuto(listOf(summaryOf(session), summaryOf(other)))

        assertThat(coordinator.activeRunSessionIds()).containsExactly(session, other)
        gate.complete(Unit)
        assertThat(coordinator.activeRunSessionIds()).isEmpty()
        assertThat(allDictations()).hasSize(2)
    }

    @Test
    fun `the run's candidates survive the FIFO enforcer called from its own store step (#375)`() {
        seed(session)
        seed(other)
        val dismissedDuringRun = mutableListOf<String>()
        lateinit var runCoordinator: RecoveryCoordinator
        val fifo = com.georgernstgraf.polishedrecognition.dictation.WorkbenchFifoEnforcer(
            store = dictations,
            cap = { 1 }
        )
        runCoordinator = RecoveryCoordinator(
            journal = journal,
            replay = replay,
            pipeline = pipeline,
            dictationStore = dictations,
            controller = { controller },
            scope = CoroutineScope(Dispatchers.Unconfined),
            ioDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined,
            pacing = RecoveryPacing(now = { pacingClock }),
            storeDictation = { text ->
                fifo.enforce(1)
                for (id in listOf(session, other)) {
                    journal.readSession(id)?.dismissedAtMs?.let { dismissedDuringRun += id }
                }
                val created = dictations.append(text, prune = false)
                fifo.enforce(0)
                for (id in listOf(session, other)) {
                    journal.readSession(id)?.dismissedAtMs?.let { dismissedDuringRun += id }
                }
                created
            }
        )
        replayAnswers { Result.success(JournalReplay.ReplayResult("text", 1, 1)) }
        coEvery { pipeline.finishTranscription(any(), any()) } returns Result.success("Text")

        assertThat(runCoordinator.startAuto(journal.recoverableSessions())).isTrue()

        // the enforcer is dictations-only (fix round 1: leftovers never enter
        // the cap), so it never dismisses a journal session during the run
        assertThat(dismissedDuringRun).isEmpty()
        // the two healed dictations are ordinary dictations: cap 1 keeps the newest
        assertThat(dictations.loadAll()).hasSize(1)
        assertThat(journal.recoverableSessions()).isEmpty()
        // both were HEALED (their dirs deleted), not tombstoned
        assertThat(journal.sessionDir(session).exists()).isFalse()
        assertThat(journal.sessionDir(other).exists()).isFalse()
    }

    /** A coordinator whose one store seam reports a failed write (`null`). */
    private fun coordinatorWithNullStore(): RecoveryCoordinator =
        RecoveryCoordinator(
            journal = journal,
            replay = replay,
            pipeline = pipeline,
            dictationStore = dictations,
            controller = { controller },
            scope = CoroutineScope(Dispatchers.Unconfined),
            ioDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined,
            pacing = pacing,
            storeDictation = { null }
        ).also { it.onFinished = { outcome -> outcomes += outcome } }

    @Test
    fun `a failed dictation store keeps the journal - a spliced-only replay does not pace (#375)`() {
        seed(session)
        seed(other)
        val nullStore = coordinatorWithNullStore()
        replayAnswers { Result.success(JournalReplay.ReplayResult("text", 2, 0)) }
        coEvery { pipeline.finishTranscription(any(), any()) } returns Result.success("Text")

        assertThat(nullStore.startAuto(journal.recoverableSessions())).isTrue()

        // zero-request heal: neither session paced, both attempted, both journals kept
        assertThat(replayed).containsExactly(session, other).inOrder()
        assertThat(allDictations()).isEmpty()
        assertThat(journal.sessionDir(session).exists()).isTrue()
        assertThat(journal.sessionDir(other).exists()).isTrue()
        assertThat(journal.recoverableSessions().map { it.sessionId }).containsExactly(session, other)
        assertThat(outcomes.single().failures.map { it.message })
            .containsExactly("could not store the transcript", "could not store the transcript")
        assertThat(pacing.mayAttemptRealRequest()).isTrue()
    }

    @Test
    fun `a failed dictation store keeps the journal - an uploaded replay paces (#375)`() {
        seed(session)
        seed(other)
        val nullStore = coordinatorWithNullStore()
        replayAnswers { Result.success(JournalReplay.ReplayResult("text", 2, 1)) }
        coEvery { pipeline.finishTranscription(any(), any()) } returns Result.success("Text")

        assertThat(nullStore.startAuto(journal.recoverableSessions())).isTrue()

        // the replay really uploaded fragments: a real-request failure paces and stops the run
        assertThat(replayed).containsExactly(session)
        assertThat(allDictations()).isEmpty()
        assertThat(journal.sessionDir(session).exists()).isTrue()
        assertThat(journal.recoverableSessions().first { it.sessionId == session }.completed).isFalse()
        assertThat(outcomes.single().failures.single().message).isEqualTo("could not store the transcript")
        assertThat(pacing.mayAttemptRealRequest()).isFalse()
    }

    @Test
    fun `the healer's order puts undated sessions last and ties by session id (#375)`() {
        fun s(id: String, at: Long?) = FragmentJournal.SessionSummary(
            sessionId = id,
            startedAtMs = at,
            completed = false,
            fragmentCount = 1,
            doneCount = 0,
            pendingCount = 1,
            needsManualCount = 0,
            durationMs = 0L,
            totalBytes = 0L,
            failureClass = null,
            failureHttpCode = null
        )
        replayAnswers { Result.success(JournalReplay.ReplayResult("text", 1, 1)) }
        coEvery { pipeline.finishTranscription(any(), any()) } returns Result.success("Text")

        coordinator.startAuto(listOf(s("u", null), s("b", 100L), s("a", 100L), s("old", 50L)))

        assertThat(replayed).containsExactly("old", "a", "b", "u").inOrder()
    }

    @Test
    fun `runStartedAtMs is published while the run is active and cleared after (#375)`() {
        seed(session)
        val gate = CompletableDeferred<Unit>()
        coEvery { replay.replay(session, any()) } coAnswers {
            replayed += session
            gate.await()
            Result.success(JournalReplay.ReplayResult("text", 1, 1))
        }
        val clocked = RecoveryCoordinator(
            journal = journal,
            replay = replay,
            pipeline = pipeline,
            dictationStore = dictations,
            controller = { controller },
            scope = CoroutineScope(Dispatchers.Unconfined),
            ioDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined,
            pacing = pacing,
            now = { 12_345L }
        )

        assertThat(clocked.startAuto(listOf(summaryOf(session)))).isTrue()
        assertThat(clocked.runStartedAtMs).isEqualTo(12_345L)
        assertThat(clocked.isRunning()).isTrue()

        gate.complete(Unit)
        assertThat(clocked.isRunning()).isFalse()
        assertThat(clocked.runStartedAtMs).isNull()
    }

    /**
     * #375 fix round 1 (owner device check 2027-01-02): the gate deadline
     * un-wedges the healer. A controller pinned in PROCESSING used to hang the
     * run forever (auto-heal dead until process death); now the deadline turns
     * the attempt into a BLOCKED failure — zero requests, pacing untouched,
     * `running` false and the session still recoverable.
     */
    @Test
    fun `a controller pinned in PROCESSING becomes a blocked failure at the gate deadline, not a hang (#375)`() {
        seed(session)
        every { controller.state } returns VoiceSessionController.State.PROCESSING
        val sttRunner = mockk<SttRequestRunner>()
        every { sttRunner.startingShape(any(), any()) } returns SttRequestShape()
        val gateClock = longArrayOf(0L)
        val realReplay = JournalReplay(
            journal = journal,
            runner = sttRunner,
            configProvider = {
                SttProviderConfig(
                    displayName = "LAN",
                    baseUrl = "http://10.8.0.16:11437/v1/",
                    apiToken = "token",
                    model = "large-v3"
                )
            },
            beforeFragment = {
                LivePathGate(
                    state = { controller.state },
                    now = { gateClock[0] },
                    sleep = { gateClock[0] += it }
                ).await()
            }
        )
        val wedgeCoordinator = RecoveryCoordinator(
            journal = journal,
            replay = realReplay,
            pipeline = pipeline,
            dictationStore = dictations,
            controller = { controller },
            scope = CoroutineScope(Dispatchers.Unconfined),
            ioDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined,
            pacing = pacing
        )
        val wedgeOutcomes = mutableListOf<RecoveryCoordinator.Outcome>()
        wedgeCoordinator.onFinished = { wedgeOutcomes += it }

        assertThat(wedgeCoordinator.startAuto(journal.recoverableSessions())).isTrue()

        // no hang: the run ended through the gate deadline
        assertThat(gateClock[0]).isEqualTo(LivePathGate.DEFAULT_DEADLINE_MS)
        assertThat(wedgeCoordinator.isRunning()).isFalse()
        assertThat(wedgeCoordinator.runStartedAtMs).isNull()
        assertThat(wedgeOutcomes.single().failures.single().message)
            .contains("live path busy after 30 s")
        // blocked = zero requests: the session keeps its journal dir and stays a candidate
        assertThat(journal.sessionDir(session).exists()).isTrue()
        assertThat(journal.recoverableSessions().map { it.sessionId }).containsExactly(session)
        assertThat(wedgeCoordinator.shouldAutoRecover(summaryOf(session))).isTrue()
        // the pacing clock was never touched — the very next wake may try again
        assertThat(pacing.mayAttemptRealRequest()).isTrue()
        // #375 fix round 2: the busy gate is NOT the session's problem record
        assertThat(journal.readSession(session)!!.lastReplayFailure).isNull()
        io.mockk.coVerify(exactly = 0) {
            sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    /**
     * #375 fix round 2 (code review): a busy-gate run must leave the sticky
     * session-level `lastReplayFailure` untouched — the healer never tried
     * the session (the live path was busy), so the status block keeps the
     * real reason (AUTH/OFFLINE). A LATER real outcome still lands: an OFFLINE
     * fragment failure sets its class (the label becomes "offline"), and a
     * non-busy blocked cause (missing journal audio, #226) is still recorded
     * in `lastReplayFailure`.
     */
    @Test
    fun `a busy gate leaves the session's real reason alone while other blocked causes still record (#375)`() {
        seed(session, failureClass = "AUTH")
        every { controller.state } returns VoiceSessionController.State.PROCESSING
        val sttRunner = mockk<SttRequestRunner>()
        every { sttRunner.startingShape(any(), any()) } returns SttRequestShape()
        val gateClock = longArrayOf(0L)
        val gatedReplay = JournalReplay(
            journal = journal,
            runner = sttRunner,
            configProvider = {
                SttProviderConfig(
                    displayName = "LAN",
                    baseUrl = "http://10.8.0.16:11437/v1/",
                    apiToken = "token",
                    model = "large-v3"
                )
            },
            beforeFragment = {
                LivePathGate(
                    state = { controller.state },
                    now = { gateClock[0] },
                    sleep = { gateClock[0] += it }
                ).await()
            }
        )
        val gatedCoordinator = RecoveryCoordinator(
            journal = journal,
            replay = gatedReplay,
            pipeline = pipeline,
            dictationStore = dictations,
            controller = { controller },
            scope = CoroutineScope(Dispatchers.Unconfined),
            ioDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined,
            pacing = pacing
        )

        // run 1: live path busy → blocked at the gate deadline, no problem record written
        assertThat(gatedCoordinator.startAuto(journal.recoverableSessions())).isTrue()
        assertThat(journal.readSession(session)!!.lastReplayFailure).isNull()
        // the real reason (AUTH) is what the status block still resolves
        assertThat(RecoveryReason.of(false, summaryOf(session).failureClass))
            .isEqualTo(RecoveryReason.Kind.AUTH)

        // run 2: controller idle, the provider answers OFFLINE — the fragment class
        // becomes the fresh reason, still with no sticky replay-failure override
        every { controller.state } returns VoiceSessionController.State.IDLE
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            Result.failure(
                SttRequestRunner.SttRequestException(
                    "fragment 0: OFFLINE",
                    httpCode = null,
                    failure = SttFailure.OFFLINE
                )
            )
        assertThat(gatedCoordinator.startAuto(journal.recoverableSessions())).isTrue()
        assertThat(journal.readSession(session)!!.lastReplayFailure).isNull()
        assertThat(RecoveryReason.of(false, summaryOf(session).failureClass))
            .isEqualTo(RecoveryReason.Kind.OFFLINE)
        assertThat(pacing.mayAttemptRealRequest()).isTrue()

        // run 3: a non-busy blocked cause (journal audio gone) IS recorded, as #226 requires
        File(journal.sessionDir(session), "upload_000000.wav").delete()
        assertThat(gatedCoordinator.startAuto(journal.recoverableSessions())).isTrue()
        assertThat(journal.readSession(session)!!.lastReplayFailure)
            .contains("journal audio is missing")
    }
}
