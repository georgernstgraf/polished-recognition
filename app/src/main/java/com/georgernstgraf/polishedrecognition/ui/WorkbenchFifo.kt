package com.georgernstgraf.polishedrecognition.ui

import com.georgernstgraf.polishedrecognition.dictation.Dictation

/**
 * #375: the ring cap over stored dictations — the pure planner;
 * [com.georgernstgraf.polishedrecognition.dictation.WorkbenchFifoEnforcer]
 * applies it.
 *
 * ## What counts (owner override of Q2, device check 2027-01-02)
 *
 * **Only stored dictations count toward `workbenchFifoSize`.** Unhealed
 * leftovers never enter the ring cap and are never evicted by it — the owner
 * rejected the plan's Q2 ("unhealed leftovers count, oldest evicted") after
 * five unhealed leftovers from his offline tests consumed the cap and the FIFO
 * deleted one. Leftovers leave by healing, Restore or the journal's own
 * 256 MiB `prune` (their only automatic bound; no current code dismisses a
 * leftover — the dismissal reasons are historical tombstone vocabulary only).
 *
 * ## Order
 *
 * The same "last touched" rule the ring uses ([WorkbenchPages]): a dictation
 * orders by `updatedAtMs`, ties by id. The least recently touched dictation is
 * evicted first.
 *
 * Damaged pages (#339) are not dictations and never enter this planner. The
 * cap is `coerceAtLeast(1)`, matching `DictationStore.pruneToSize`.
 */
object WorkbenchFifo {

    /** What the cap asks to remove: the stored dictation ids. */
    data class Eviction(val dictationIds: List<String>) {
        val isEmpty: Boolean get() = dictationIds.isEmpty()
    }

    /**
     * Plans the eviction for [dictations] against [cap]; [cap] is the
     * configured ring depth. Leftovers are not a parameter — they never count
     * (owner override of Q2).
     */
    fun plan(
        dictations: List<Dictation>,
        cap: Int
    ): Eviction {
        val effectiveCap = cap.coerceAtLeast(1)
        val excess = dictations.size - effectiveCap
        if (excess <= 0) return Eviction(emptyList())
        // The one ring comparator — stored pages only.
        val pages = WorkbenchPages.merge(dictations, emptyList())
            .filterIsInstance<WorkbenchPage.Stored>()
            .take(excess)
        return Eviction(dictationIds = pages.map { it.dictation.id })
    }
}
