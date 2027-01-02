package com.georgernstgraf.polishedrecognition.dictation

import android.util.Log
import com.georgernstgraf.polishedrecognition.ui.WorkbenchFifo

/**
 * #375: the app's ONE enforcer of the Workbench ring cap over the stored
 * dictations.
 *
 * ## Dictations only (owner override of Q2, device check 2027-01-02)
 *
 * The cap counts stored dictations and nothing else. Unhealed leftovers never
 * enter the cap and are never evicted by it; the journal's own 256 MiB `prune`
 * is their only automatic bound. The owner rejected the plan's Q2 after five
 * unhealed leftovers from his offline tests consumed the cap and the FIFO
 * evicted the oldest one (audio deleted, tombstone kept).
 *
 * The enforcer never caches: every [enforce] re-reads the store
 * (`DictationStore.loadAll()`) — `DictationStore` has several instances with
 * one lock each (pitfall), so an assumption about another instance's cache
 * would be wrong. The journal is not read at all any more (fix round 1).
 *
 * ## Eviction
 *
 * A stored dictation goes via `DictationStore.deleteById`; one log line per
 * eviction; a dropped dictation is never silent.
 */
class WorkbenchFifoEnforcer(
    private val store: DictationStore,
    /** The configured ring depth (read live from the Settings store). */
    private val cap: () -> Int,
    private val now: () -> Long = System::currentTimeMillis
) {

    /**
     * Enforces the cap. [reserve] leaves room for a write that is about to
     * happen (`enforce(1)` BEFORE an append, `enforce(0)` after it): the plan
     * runs against `cap - reserve`, so the pre-append pass evicts the oldest
     * dictation when the new entry would overflow the cap.
     */
    @Synchronized
    fun enforce(reserve: Int = 0) {
        val dictations = store.loadAll()
        val eviction = WorkbenchFifo.plan(dictations, cap() - reserve)
        if (eviction.isEmpty) return
        for (id in eviction.dictationIds) {
            if (store.deleteById(id)) {
                Log.i(TAG, "fifo evict dictation $id at=${now()} cap=${cap()}")
            }
        }
    }

    private companion object {
        const val TAG = "WorkbenchFifo"
    }
}
