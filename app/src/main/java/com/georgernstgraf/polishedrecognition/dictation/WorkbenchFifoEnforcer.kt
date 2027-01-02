package com.georgernstgraf.polishedrecognition.dictation

import android.util.Log
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.ui.WorkbenchFifo

/**
 * #375: the app's ONE enforcer of the Workbench ring cap over the stored
 * dictations **and the unhealed leftovers**.
 *
 * The enforcer never caches: every [enforce] re-reads the store
 * (`DictationStore.loadAll()`) and the journal
 * (`FragmentJournal.recoverableSessions()`) — `DictationStore` has several
 * instances with one lock each (pitfall), so an assumption about another
 * instance's cache would be wrong.
 *
 * ## What it leaves alone
 *
 * - **completed leftovers** — out of the cap (Q2), filtered here because
 *   `recoverableSessions()` lists them too;
 * - **damaged pages** (#339) — never counted, never evicted;
 * - [excluded] — the live dictation's journal session and every session id of
 *   a recovery run in flight (`RecoveryCoordinator.activeRunSessionIds()`).
 *   The enforcer runs INSIDE a run (around its store step), and deleting the
 *   audio of the session being replayed (or one still queued behind it) would
 *   strand its writes — the dismiss rule of `RecoveryActions` (#375 annex).
 *
 * ## Eviction
 *
 * A stored dictation goes via `DictationStore.deleteById`; a leftover via
 * `FragmentJournal.markDismissed(sid, FragmentJournal.REASON_FIFO_EVICTED)` —
 * the tombstone is written FIRST and kept, the audio is deleted after it.
 * One log line per eviction; a dropped recovery path is never silent.
 */
class WorkbenchFifoEnforcer(
    private val store: DictationStore,
    private val journal: FragmentJournal,
    /** The configured ring depth (read live from the Settings store). */
    private val cap: () -> Int,
    /** Session ids the enforcer must not evict (live dictation + running run). */
    private val excluded: () -> Set<String>,
    private val now: () -> Long = System::currentTimeMillis
) {

    /**
     * Enforces the cap. [reserve] leaves room for a write that is about to
     * happen (`enforce(1)` BEFORE an append, `enforce(0)` after it): the plan
     * runs against `cap - reserve`, so the pre-append pass evicts the oldest
     * page when the new entry would overflow the cap.
     */
    @Synchronized
    fun enforce(reserve: Int = 0) {
        val keep = excluded()
        val dictations = store.loadAll()
        val unhealed = journal.recoverableSessions()
            .filter { !it.completed && it.sessionId !in keep }
        val eviction = WorkbenchFifo.plan(dictations, unhealed, cap() - reserve)
        if (eviction.isEmpty) return
        for (id in eviction.dictationIds) {
            if (store.deleteById(id)) {
                Log.i(TAG, "fifo evict dictation $id at=${now()} cap=${cap()}")
            }
        }
        for (sessionId in eviction.sessionIds) {
            // Tombstone FIRST (markDismissed writes the record before it deletes
            // the audio) — the reason says the cap did it, not the user.
            if (journal.markDismissed(sessionId, FragmentJournal.REASON_FIFO_EVICTED)) {
                Log.i(TAG, "fifo evict leftover $sessionId at=${now()} cap=${cap()}")
            }
        }
    }

    private companion object {
        const val TAG = "WorkbenchFifo"
    }
}
