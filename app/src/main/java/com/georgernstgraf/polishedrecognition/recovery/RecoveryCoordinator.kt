package com.georgernstgraf.polishedrecognition.recovery

import com.georgernstgraf.polishedrecognition.dictation.Dictation
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.pipeline.TranscriptionPipeline
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.pipeline.JournalReplay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/**
 * #185: the owner of every recovery run — the automatic healer that picks the
 * unfinished journal sessions up on every wake-up (#375).
 *
 * ## One run at a time, paced, never excluded
 *
 * A recovery run is a sequence of network requests; two of them (or one
 * running next to the live dictation) would compete for the same provider.
 * [startAuto] therefore refuses to start while a run is active, and the
 * process-wide [RecoveryPacing] holds the healer to at most one FAILED real
 * network request per 60 s (zero-request attempts are free, a success
 * continues immediately).
 *
 * ## Order (the liveness rule, #375)
 *
 * Sessions are replayed **oldest first** (`startedAtMs` ascending, undated
 * last, ties by session id). A session that already failed with a REAL
 * request in this process is NOT excluded — it is de-prioritised behind the
 * ones that have not (`realRequestFailed`, insertion order = failure
 * recency, least recently failed first). Without that, an oldest session
 * whose fragment fails deterministically (TERMINAL/PROTOCOL) would consume
 * the single paced request of every run and starve younger healable pages
 * once the manual Retry STT button is gone. Zero-request failures (OFFLINE,
 * LOCAL_NETWORK, a blocked replay) never enter the set, so they are retried
 * on the very next wake that starts a run.
 *
 * ## Where the result goes
 *
 * The re-run's text takes the same road as a live dictation: the STT text is
 * polished through [TranscriptionPipeline.finishTranscription] with the
 * CURRENT settings (raw mode / LLM / line wrap), appended to the Workbench's
 * [DictationStore] (through [storeDictation], so the app can run the ring cap
 * around the write), and only then is the journal session deleted.
 * If the polish fails, the RAW text is stored — the transcript is the
 * valuable half, and the journal must never be deleted before the text is
 * safe.
 *
 * ## Yielding to a live dictation
 *
 * [JournalReplay.beforeFragment] is wired by the app to wait while the
 * controller is recording or processing, so a recovery pauses at a fragment
 * boundary and resumes when the live path is done.
 */
class RecoveryCoordinator(
    private val journal: FragmentJournal,
    private val replay: JournalReplay,
    private val pipeline: TranscriptionPipeline,
    private val dictationStore: DictationStore,
    private val controller: () -> VoiceSessionController,
    private val scope: CoroutineScope,
    /** Seams for the tests: production uses the real dispatchers. */
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
    /**
     * #375: the process-wide pacing (at most one failed real request per 60 s).
     * Defaulted to a fresh instance so the unit tests stay deterministic; the
     * app passes its one shared instance.
     */
    private val pacing: RecoveryPacing = RecoveryPacing(),
    /**
     * #375: the ONE dictation-store seam of the healer — the app runs the
     * ring cap (reserve → append → enforce) around the write. Defaults to the
     * plain store write plus the read-back verification.
     */
    private val storeDictation: (String) -> Dictation? = { text ->
        val created = dictationStore.append(text)
        created.takeIf { dictationStore.loadAll().any { it.id == created.id } }
    },
    /** #375 fix round 1: the clock behind [runStartedAtMs] (injectable for tests). */
    private val now: () -> Long = System::currentTimeMillis
) {

    /**
     * What one run did — the screen turns this into a silent rescan. #375
     * removed the manual/manual-toast path, so there is no `manual` flag any
     * more: an outcome goes nowhere visible, the only effect of healing is
     * that the leftover page disappears.
     */
    data class Outcome(
        val recovered: Int,
        val failures: List<Failure>,
        val skipped: Int
    ) {
        val attempted: Int get() = recovered + failures.size
        val stillPending: Int get() = attempted - recovered
    }

    data class Failure(val sessionId: String, val message: String)

    private sealed interface Single {
        data class Recovered(val sessionId: String) : Single
        data class Failed(
            val sessionId: String,
            val message: String,
            /** #226: the replay never reached the network (blocked path). */
            val blocked: Boolean = false,
            /**
             * #375: the replay really asked the provider and failed — the
             * pacing counts it and the loop stops the run.
             */
            val realRequest: Boolean = false,
            /**
             * #375 fix round 2: the replay was blocked by the yield gate's
             * deadline (`LivePathBusyAfterDeadline`) — the live path was busy,
             * the healer never tried THIS session. Not the session's problem
             * record: [journal]`markReplayFailure` is skipped so the status
             * block keeps showing the real reason (OFFLINE/AUTH/…).
             */
            val livePathBusy: Boolean = false
        ) : Single
        object Skipped : Single
    }

    private val running = AtomicBoolean(false)

    /**
     * #226: the test seam for the session-level replay-failure record — the
     * display tests run provider-less, where every replay is blocked, and
     * their seeded pages must keep the class reason they are asserting on.
     */
    @Volatile
    internal var recordReplayFailures = true

    /**
     * #375: the sessions that failed with a REAL request in THIS process —
     * insertion order = failure recency (`LinkedHashSet`; a re-failure moves
     * the id to the tail via [markRealRequestFailed]). Never a filter: the set
     * only de-prioritises, and a process restart forgets it.
     */
    private val realRequestFailed: MutableSet<String> =
        Collections.synchronizedSet(LinkedHashSet())

    /**
     * #375: the ids of the run in flight (published before the coroutine
     * starts, cleared in the `finally`). Since fix round 1 the FIFO enforcer
     * no longer evicts leftovers at all (owner override of Q2), so the set is
     * informational — kept as the coordinator's visible run state.
     */
    @Volatile
    private var runIds: Set<String> = emptySet()

    /**
     * #375 fix round 1 (owner device check 2027-01-02): the wall-clock start
     * instant of the run in flight, published with [runIds] and cleared in the
     * `finally`. `wakeRecovery`'s in-flight branch logs it instead of a fake
     * `candidates=0` and warns when a run has been in flight for over ten
     * minutes (the wedge signal on the owner's device).
     */
    @Volatile
    var runStartedAtMs: Long? = null

    /** Called on the main thread after a run; the visible screen rescans. */
    @Volatile
    var onFinished: ((Outcome) -> Unit)? = null

    fun isRunning(): Boolean = running.get()

    /** #375: the sessions the run in flight may still work on. */
    fun activeRunSessionIds(): Set<String> = runIds

    /**
     * `true` when the healer may try this session on its own: unfinished,
     * audio still to send and not the session the IME is currently holding.
     * A session that already failed with a real request in this process stays
     * a candidate — it is only de-prioritised in [startAuto].
     */
    fun shouldAutoRecover(summary: FragmentJournal.SessionSummary): Boolean {
        if (summary.completed) return false
        if (summary.unfinishedCount <= 0) return false
        val kind = RecoveryReason.of(false, summary.failureClass)
        if (!RecoveryReason.autoRetryable(kind)) return false
        if (summary.sessionId == controller().activeSessionId()) return false
        return true
    }

    /**
     * The ONE healer entry (every wake-up calls this). Returns `true` when a
     * run was started; `false` when there was nothing retryable, a run is
     * already active or the pacing window is still open.
     */
    fun startAuto(summaries: List<FragmentJournal.SessionSummary>): Boolean {
        if (running.get()) return false
        if (!pacing.mayAttemptRealRequest()) return false
        val candidates = summaries.filter { shouldAutoRecover(it) }
        if (candidates.isEmpty()) return false
        val failedOrder = synchronized(realRequestFailed) { realRequestFailed.toList() }
        val neverFailed = candidates
            .filter { !failedOrder.contains(it.sessionId) }
            .sortedWith(FragmentJournal.SESSION_ORDER)
        val alreadyFailed = candidates
            .filter { failedOrder.contains(it.sessionId) }
            .sortedWith(
                compareBy(
                    { failedOrder.indexOf(it.sessionId).let { index -> if (index < 0) Int.MAX_VALUE else index } },
                    { it.startedAtMs == null },
                    { it.startedAtMs ?: 0L },
                    { it.sessionId }
                )
            )
        return start(neverFailed.map { it.sessionId } + alreadyFailed.map { it.sessionId })
    }

    private fun start(ids: List<String>): Boolean {
        if (!running.compareAndSet(false, true)) return false
        // #375 N4: publish the run's ids BEFORE the coroutine starts, so a FIFO
        // enforcement triggered by the wake itself already spares them.
        runIds = ids.toSet()
        runStartedAtMs = now()
        scope.launch {
            val recovered = mutableListOf<String>()
            val failed = mutableListOf<Failure>()
            var skipped = 0
            try {
                for (id in ids) {
                    // #375: one failed real request per window — the remaining
                    // sessions wait for a later wake. Zero-request attempts
                    // never set the clock, so they never stop the loop.
                    if (!pacing.mayAttemptRealRequest()) break
                    // The IME may have started a session for this journal id in
                    // the meantime — never replay a session the live path owns.
                    if (controller().activeSessionId() == id) {
                        skipped++
                        continue
                    }
                    // #375: the attempt is a fact of its own — written before
                    // the replay, blocked attempts included, so the status
                    // block can show the last-try instant.
                    journal.markReplayAttempt(id)
                    when (val single = recoverOne(id)) {
                        is Single.Recovered -> {
                            recovered += single.sessionId
                            clearRealRequestFailed(id)
                        }
                        is Single.Failed -> {
                            failed += Failure(single.sessionId, single.message)
                            // #226: a BLOCKED replay (no provider config, missing
                            // journal audio) wrote no fragment record — the page
                            // would keep its old reason forever, so the session
                            // itself records the failure. A request failure
                            // already recorded its fresh class per fragment
                            // (markFailed) and needs no second fact.
                            // #375 fix round 2: the busy-gate deadline is NOT
                            // such a cause — the live path was busy, the healer
                            // never tried this session. Writing "live path busy
                            // after 30 s" into the sticky `lastReplayFailure`
                            // (cleared only by the session's delete) would mask
                            // the real reason (OFFLINE/AUTH) in the status block
                            // forever. The failure still counts as blocked
                            // (zero requests, outside the pacing, retried next
                            // wake); only the session's problem record is left
                            // untouched.
                            if (single.blocked && !single.livePathBusy && recordReplayFailures) {
                                journal.markReplayFailure(single.sessionId, single.message)
                            }
                            // #375: a real request failed — pace the process and
                            // stop the run; the failure moves this id to the
                            // rotation's tail (least recently failed first).
                            if (single.realRequest) {
                                markRealRequestFailed(single.sessionId)
                                pacing.recordFailedRealRequest()
                                break
                            }
                        }
                        Single.Skipped -> skipped++
                    }
                }
            } finally {
                runIds = emptySet()
                runStartedAtMs = null
                running.set(false)
            }
            withContext(mainDispatcher) {
                onFinished?.invoke(Outcome(recovered.size, failed, skipped))
            }
        }
        return true
    }

    private fun markRealRequestFailed(sessionId: String) {
        synchronized(realRequestFailed) {
            realRequestFailed.remove(sessionId)
            realRequestFailed.add(sessionId)
        }
    }

    private fun clearRealRequestFailed(sessionId: String) {
        synchronized(realRequestFailed) { realRequestFailed.remove(sessionId) }
    }

    /** #375 fix round 2: does the failure chain carry the yield gate's deadline? */
    private fun Throwable?.isLivePathBusy(): Boolean {
        var current = this
        while (current != null) {
            if (current is LivePathBusyAfterDeadline) return true
            current = current.cause
        }
        return false
    }

    private suspend fun recoverOne(sessionId: String): Single = withContext(ioDispatcher) {
        val replayed = replay.replay(sessionId)
        val result = replayed.getOrElse { error ->
            return@withContext Single.Failed(
                sessionId,
                error.message ?: error.javaClass.simpleName,
                blocked = error is JournalReplay.ReplayBlocked,
                realRequest = RecoveryRequestPolicy.madeRealRequest(error),
                livePathBusy = error.isLivePathBusy()
            )
        }
        // #375: a post-replay failure ("empty transcript", "could not store
        // the transcript") is a real-request failure when the replay actually
        // uploaded fragments (N9) — a spliced-only heal sent nothing.
        val sentRequests = result.replayedCount > 0
        val raw = result
        val polished = try {
            pipeline.finishTranscription(
                Result.success(
                    TranscriptionPipeline.SttResult(
                        text = raw.text,
                        chunkCount = raw.fragmentCount.coerceAtLeast(1),
                        chunkLengths = listOf(raw.text.length)
                    )
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
        // The raw STT text survives a failed polish — never lose the half that
        // cost the recording.
        val text = polished.getOrElse { raw.text }.trim()
        if (text.isBlank()) {
            return@withContext Single.Failed(sessionId, "empty transcript", realRequest = sentRequests)
        }
        val created = storeDictation(text)
        if (created == null) {
            return@withContext Single.Failed(
                sessionId,
                "could not store the transcript",
                realRequest = sentRequests
            )
        }
        // #185: the marker goes before the delete, exactly like the live
        // success path — if the delete fails, the row must not offer a second
        // re-run of a transcript that is already stored.
        journal.markCompleted(sessionId)
        journal.deleteSession(sessionId)
        Single.Recovered(sessionId)
    }
}
