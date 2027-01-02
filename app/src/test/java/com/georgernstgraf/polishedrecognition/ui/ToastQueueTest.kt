package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test

/**
 * #374: the pure in-memory policy of the pending toast bubbles — no
 * Robolectric needed, `ToastQueue` has no Android imports.
 */
class ToastQueueTest {

    @Before
    fun setUp() {
        ToastQueue.clear()
    }

    @After
    fun tearDown() {
        ToastQueue.clear()
    }

    @Test
    fun `added messages keep their order and get distinct ids`() {
        val first = ToastQueue.add("first")
        val second = ToastQueue.add("second")

        assertThat(first).isNotNull()
        assertThat(second).isNotNull()
        assertThat(first).isNotEqualTo(second)
        assertThat(ToastQueue.list().map { it.text }).containsExactly("first", "second").inOrder()
        assertThat(ToastQueue.list().map { it.id }).containsExactly(first, second).inOrder()
    }

    @Test
    fun `two messages stack as two entries`() {
        ToastQueue.add("one")
        ToastQueue.add("two")

        assertThat(ToastQueue.list()).hasSize(2)
    }

    @Test
    fun `dismiss removes only the given id`() {
        val first = ToastQueue.add("first")!!
        val second = ToastQueue.add("second")!!

        ToastQueue.dismiss(first)

        assertThat(ToastQueue.list().map { it.text }).containsExactly("second")
        assertThat(ToastQueue.list().single().id).isEqualTo(second)
    }

    @Test
    fun `dismiss of an unknown id changes nothing`() {
        ToastQueue.add("kept")

        ToastQueue.dismiss(12_345L)

        assertThat(ToastQueue.list().map { it.text }).containsExactly("kept")
    }

    @Test
    fun `an identical still-pending text is not added twice and keeps its place`() {
        ToastQueue.add("No network")
        val between = ToastQueue.add("Other")
        val duplicate = ToastQueue.add("No network")

        assertThat(duplicate).isNull()
        assertThat(ToastQueue.list().map { it.text })
            .containsExactly("No network", "Other").inOrder()
        assertThat(ToastQueue.list().map { it.id }).contains(between)
    }

    @Test
    fun `the same text can be added again after the bubble was dismissed`() {
        val first = ToastQueue.add("No network")!!
        ToastQueue.dismiss(first)

        val second = ToastQueue.add("No network")

        assertThat(second).isNotNull()
        assertThat(second).isNotEqualTo(first)
    }

    @Test
    fun `the ninth message drops the oldest`() {
        val ids = (1..ToastQueue.MAX_PENDING).map { ToastQueue.add("message $it")!! }
        assertThat(ToastQueue.list()).hasSize(ToastQueue.MAX_PENDING)

        val ninth = ToastQueue.add("message 9")

        assertThat(ninth).isNotNull()
        assertThat(ToastQueue.list()).hasSize(ToastQueue.MAX_PENDING)
        assertThat(ToastQueue.list().map { it.text }).doesNotContain("message 1")
        assertThat(ToastQueue.list().map { it.text }).contains("message 9")
        assertThat(ToastQueue.list().first().id).isEqualTo(ids[1])
    }

    @Test
    fun `a duplicate at the cap does not evict the oldest`() {
        (1..ToastQueue.MAX_PENDING).forEach { ToastQueue.add("message $it") }

        val duplicate = ToastQueue.add("message 1")

        assertThat(duplicate).isNull()
        assertThat(ToastQueue.list().map { it.text }).contains("message 1")
        assertThat(ToastQueue.list()).hasSize(ToastQueue.MAX_PENDING)
    }

    @Test
    fun `clear empties the list and a fresh id follows`() {
        val first = ToastQueue.add("first")!!
        ToastQueue.clear()

        assertThat(ToastQueue.list()).isEmpty()
        val next = ToastQueue.add("next")!!
        assertThat(next).isGreaterThan(first)
    }

    @Test
    fun `listeners fire on add, dismiss and clear and can be removed`() {
        var calls = 0
        val listener: () -> Unit = { calls++ }
        ToastQueue.addListener(listener)

        val id = ToastQueue.add("one")!!
        assertThat(calls).isEqualTo(1)
        ToastQueue.add("one") // deduped: no change
        assertThat(calls).isEqualTo(1)
        ToastQueue.dismiss(id)
        assertThat(calls).isEqualTo(2)
        ToastQueue.add("two")
        ToastQueue.clear()
        assertThat(calls).isEqualTo(4)

        ToastQueue.removeListener(listener)
        ToastQueue.add("three")
        assertThat(calls).isEqualTo(4)
    }
}
