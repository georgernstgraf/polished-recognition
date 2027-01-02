package com.georgernstgraf.polishedrecognition.ui

import com.georgernstgraf.polishedrecognition.dictation.Dictation
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #375: the ring cap over stored dictations AND unhealed leftovers — the pure
 * planner (Q2: completed leftovers never count; one comparator; cap
 * `coerceAtLeast(1)`).
 */
class WorkbenchFifoTest {

    private fun dictation(id: String, at: Long) = Dictation(
        id = id,
        raw = "text $id",
        createdAtMs = at,
        updatedAtMs = at
    )

    private fun leftover(
        id: String,
        startedAt: Long?,
        completed: Boolean = false
    ) = FragmentJournal.SessionSummary(
        sessionId = id,
        startedAtMs = startedAt,
        completed = completed,
        fragmentCount = 1,
        doneCount = if (completed) 1 else 0,
        pendingCount = if (completed) 0 else 1,
        needsManualCount = 0,
        durationMs = 7_000L,
        totalBytes = 64L,
        failureClass = null,
        failureHttpCode = null
    )

    @Test
    fun `nothing is evicted while the pages fit the cap`() {
        val eviction = WorkbenchFifo.plan(
            listOf(dictation("d1", 100)),
            listOf(leftover("s1", 200)),
            cap = 2
        )

        assertThat(eviction.isEmpty).isTrue()
    }

    @Test
    fun `stored dictations and unhealed leftovers are ordered by one comparator`() {
        val eviction = WorkbenchFifo.plan(
            listOf(dictation("d-old", 100), dictation("d-new", 400)),
            listOf(leftover("s-old", 200), leftover("s-new", 300)),
            cap = 2
        )

        // the two least recently touched go first — plain age, no kind
        assertThat(eviction.dictationIds).containsExactly("d-old")
        assertThat(eviction.sessionIds).containsExactly("s-old")
    }

    @Test
    fun `a completed leftover never counts and is never evicted`() {
        val eviction = WorkbenchFifo.plan(
            listOf(dictation("d1", 100)),
            listOf(leftover("done", 50, completed = true)),
            cap = 1
        )

        assertThat(eviction.isEmpty).isTrue()
    }

    @Test
    fun `an undated leftover sorts last and ties break by id`() {
        val eviction = WorkbenchFifo.plan(
            emptyList(),
            listOf(
                leftover("undated", null),
                leftover("b", 100),
                leftover("a", 100),
            ),
            cap = 1
        )

        // 3 pages - cap 1 = 2 evicted: the dated ones first (tie by id), the undated survives
        assertThat(eviction.sessionIds).containsExactly("a", "b").inOrder()
        assertThat(eviction.sessionIds).doesNotContain("undated")
    }

    @Test
    fun `the cap is at least one`() {
        val eviction = WorkbenchFifo.plan(
            listOf(dictation("old", 100), dictation("new", 200)),
            emptyList(),
            cap = 0
        )

        // cap 0 behaves as 1: only the oldest goes, the newest survives
        assertThat(eviction.dictationIds).containsExactly("old")
    }

    @Test
    fun `the oldest page goes first whatever its kind - the leftover-old before the stored-new`() {
        val eviction = WorkbenchFifo.plan(
            listOf(dictation("stored-new", 500)),
            listOf(leftover("leftover-old", 100)),
            cap = 1
        )

        assertThat(eviction.sessionIds).containsExactly("leftover-old")
        assertThat(eviction.dictationIds).isEmpty()
    }
}
