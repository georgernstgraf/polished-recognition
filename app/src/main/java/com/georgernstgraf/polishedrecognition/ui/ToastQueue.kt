package com.georgernstgraf.polishedrecognition.ui

/**
 * #374: one pending app toast — the text the user still has to acknowledge
 * with its OK button. `id` is stable for the row and the dismiss call; the
 * text is the content shown in the bubble.
 */
data class ToastMessage(val id: Long, val text: CharSequence)

/**
 * #374: the in-memory pending toast queue — the ONE shared list behind every
 * toast host (IME window and full-screen Activity windows). Pure Kotlin, no
 * Android imports, so the policy is unit-testable without Robolectric.
 *
 * Rules (owner decisions of 2027-01-02, issue #374):
 *  - main-thread only (every caller — `Toasts.show`, the OK click, the test
 *    seam — runs on the main looper),
 *  - an identical text that is STILL pending is not added a second time: the
 *    existing bubble stays where it is ([add] returns `null`),
 *  - hard cap [MAX_PENDING]: the oldest pending message is dropped on
 *    overflow; there is no "×N" counter,
 *  - in memory only — no SharedPreferences, no file; process death loses the
 *    list (deliberate, see the issue's non-goals).
 */
object ToastQueue {

    /** The hard cap of pending bubbles; the oldest is dropped on overflow. */
    const val MAX_PENDING = 8

    private val messages = mutableListOf<ToastMessage>()
    private var nextId = 1L
    private val listeners = mutableListOf<() -> Unit>()

    /**
     * Adds [text] as the newest pending message and returns its id, or `null`
     * when the identical text is already pending (deduplicated — the existing
     * bubble keeps its place).
     */
    fun add(text: CharSequence): Long? {
        val value = text.toString()
        if (messages.any { it.text.toString() == value }) return null
        if (messages.size >= MAX_PENDING) messages.removeAt(0)
        val id = nextId++
        messages += ToastMessage(id, text)
        notifyListeners()
        return id
    }

    /** Removes the message with [id]; a no-op when it is not pending. */
    fun dismiss(id: Long) {
        if (messages.removeAll { it.id == id }) notifyListeners()
    }

    /** The pending messages, oldest first. */
    fun list(): List<ToastMessage> = messages.toList()

    /** Drops every pending message (explicit "dismiss everything" / tests). */
    fun clear() {
        if (messages.isEmpty()) return
        messages.clear()
        notifyListeners()
    }

    /** Registers a change listener (idempotent). */
    fun addListener(listener: () -> Unit) {
        if (listener !in listeners) listeners += listener
    }

    /** Unregisters a listener. */
    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    private fun notifyListeners() {
        for (listener in listeners.toList()) listener()
    }
}
