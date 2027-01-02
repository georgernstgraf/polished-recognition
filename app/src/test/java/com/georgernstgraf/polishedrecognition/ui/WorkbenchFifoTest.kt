package com.georgernstgraf.polishedrecognition.ui

import com.georgernstgraf.polishedrecognition.dictation.Dictation
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #375: the ring cap over stored dictations — the pure planner. Owner
 * override of Q2 (device check 2027-01-02): unhealed leftovers never enter the
 * cap, so the planner takes dictations only; one comparator
 * (`WorkbenchPages`), cap `coerceAtLeast(1)`.
 */
class WorkbenchFifoTest {

    private fun dictation(id: String, at: Long) = Dictation(
        id = id,
        raw = "text $id",
        createdAtMs = at,
        updatedAtMs = at
    )

    @Test
    fun `nothing is evicted while the dictations fit the cap`() {
        val eviction = WorkbenchFifo.plan(
            listOf(dictation("d1", 100)),
            cap = 2
        )

        assertThat(eviction.isEmpty).isTrue()
    }

    @Test
    fun `the least recently touched dictation is evicted first`() {
        val eviction = WorkbenchFifo.plan(
            listOf(dictation("d-old", 100), dictation("d-mid", 200), dictation("d-new", 400)),
            cap = 2
        )

        assertThat(eviction.dictationIds).containsExactly("d-old")
    }

    @Test
    fun `the excess count removes exactly the oldest N dictations`() {
        val eviction = WorkbenchFifo.plan(
            listOf(
                dictation("d1", 100),
                dictation("d2", 200),
                dictation("d3", 300),
                dictation("d4", 400)
            ),
            cap = 2
        )

        assertThat(eviction.dictationIds).containsExactly("d1", "d2").inOrder()
    }

    @Test
    fun `ties on the touch stamp break by id`() {
        val eviction = WorkbenchFifo.plan(
            listOf(dictation("b", 100), dictation("a", 100)),
            cap = 1
        )

        assertThat(eviction.dictationIds).containsExactly("a")
    }

    @Test
    fun `the cap is at least one`() {
        val eviction = WorkbenchFifo.plan(
            listOf(dictation("old", 100), dictation("new", 200)),
            cap = 0
        )

        // cap 0 behaves as 1: only the oldest goes, the newest survives
        assertThat(eviction.dictationIds).containsExactly("old")
    }
}
