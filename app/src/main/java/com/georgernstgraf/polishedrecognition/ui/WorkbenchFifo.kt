package com.georgernstgraf.polishedrecognition.ui

import com.georgernstgraf.polishedrecognition.dictation.Dictation
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal

/**
 * #375: the ring cap over stored dictations **and unhealed leftovers** — the
 * pure planner; [com.georgernstgraf.polishedrecognition.dictation.WorkbenchFifoEnforcer]
 * applies it.
 *
 * ## What counts (owner decision Q2)
 *
 * Only UNFINISHED (unhealed) leftovers count toward `workbenchFifoSize`,
 * together with the stored dictations. A **completed** leftover never heals
 * automatically, never disappears on its own and leaves only by Restore
 * (which turns it into an ordinary, capped dictation) or by the user — so it
 * stays out of the cap. Consequence accepted: the ring can show more pages
 * than the cap when completed leftovers exist.
 *
 * ## Order
 *
 * One comparator for both kinds — the same "last touched" rule the ring uses
 * ([WorkbenchPages]): a dictation orders by `updatedAtMs`, a leftover by
 * `startedAtMs`; an undated leftover sorts last (newest), ties by id /
 * session id. The least recently touched page is evicted first.
 *
 * Damaged pages (#339) never count and are never evicted by the cap. The cap
 * is `coerceAtLeast(1)`, matching `DictationStore.pruneToSize`.
 */
object WorkbenchFifo {

    /** What the cap asks to remove: dictation ids and journal session ids. */
    data class Eviction(
        val dictationIds: List<String>,
        val sessionIds: List<String>
    ) {
        val isEmpty: Boolean get() = dictationIds.isEmpty() && sessionIds.isEmpty()
    }

    /**
     * Plans the eviction for [dictations] and [leftovers] against [cap].
     * [leftovers] are the UNHEALED ones (a completed entry is ignored
     * defensively), [cap] is the configured ring depth.
     */
    fun plan(
        dictations: List<Dictation>,
        leftovers: List<FragmentJournal.SessionSummary>,
        cap: Int
    ): Eviction {
        val effectiveCap = cap.coerceAtLeast(1)
        val unhealed = leftovers.filter { !it.completed }
        val excess = dictations.size + unhealed.size - effectiveCap
        if (excess <= 0) return Eviction(emptyList(), emptyList())
        // The one ring order — stored pages plus the unhealed leftovers.
        val pages = WorkbenchPages.merge(
            dictations,
            unhealed.map { WorkbenchPage.Leftover(it, hasAudio = true) }
        )
        val doomed = pages.take(excess)
        return Eviction(
            dictationIds = doomed.filterIsInstance<WorkbenchPage.Stored>().map { it.dictation.id },
            sessionIds = doomed.filterIsInstance<WorkbenchPage.Leftover>().map { it.summary.sessionId }
        )
    }
}
