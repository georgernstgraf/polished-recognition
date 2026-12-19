package com.georgernstgraf.polishedrecognition.ui

/**
 * #178 (Workbench operation buttons) — **which** controls are usable on the
 * shown page, decided in one pure place (`FifoNavigation`'s sibling, #173).
 *
 * The activity only reads the flags; it never re-derives an enable rule of
 * its own, so a button can never contradict the data it acts on:
 *
 * - **polish** needs raw text and a free pipeline — a running polish is not
 *   started twice, and an empty page has nothing to send.
 * - **promote** and **clearPolished** act on the polished slot: without one
 *   they would be silent no-ops, so they are disabled instead of lying.
 * - **copy** and **share** (#302 Q8): ONE shared text decision — the visible
 *   polished text when there is one, else the raw text — so both flags are
 *   `hasRaw || hasPolished`.
 * - **prev** and **next** only make sense once the ring holds two entries.
 * - **new** is always available — the compose slot is reachable from every
 *   page, including an empty ring.
 * - **language** (#244 bugfix): enabled whenever the page CAN carry text;
 *   disabled only on a leftover page.
 */
object WorkbenchActions {

    /** Enabled state of the Workbench's controls for one page. */
    data class Actions(
        val polish: Boolean,
        val promote: Boolean,
        val clearPolished: Boolean,
        val copy: Boolean,
        val prev: Boolean,
        val next: Boolean,
        val new: Boolean,
        val language: Boolean = true,
        val share: Boolean = false,
    )

    /**
     * @param hasRaw the shown page carries raw text (a stored dictation does;
     *   the empty compose slot does not)
     * @param hasPolished the page's single polished slot is filled
     * @param polishing a polish request is in flight
     * @param ringSize number of stored dictations in the FIFO
     * @param onCompose the shown page is the compose slot
     *   ([com.georgernstgraf.polishedrecognition.ui.FifoNavigation.COMPOSE_INDEX]),
     *   not a stored card
     * @param onLeftover the shown page is a leftover (#188): no text, no
     *   focus, so no language choice either (#244)
     */
    fun enabled(
        hasRaw: Boolean,
        hasPolished: Boolean,
        polishing: Boolean,
        ringSize: Int,
        onCompose: Boolean,
        onLeftover: Boolean = false
    ): Actions {
        // From the compose slot one stored card is reachable; inside the ring
        // one card is only a self-loop.
        val canNavigate = if (onCompose) ringSize >= 1 else ringSize >= 2
        val hasText = hasRaw || hasPolished
        return Actions(
            polish = hasRaw && !polishing,
            promote = hasPolished,
            clearPolished = hasPolished,
            copy = hasText,
            prev = canNavigate,
            next = canNavigate,
            new = true,
            language = !onLeftover,
            share = hasText,
        )
    }
}
