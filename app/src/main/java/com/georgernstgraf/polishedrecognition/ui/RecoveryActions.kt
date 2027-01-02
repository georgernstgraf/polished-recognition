package com.georgernstgraf.polishedrecognition.ui

/**
 * #185/#375: which recovery actions a row may offer — the ONE place the
 * enablement rule lives (house pattern: [WorkbenchActions], `HeldDeliveryPolicy`).
 *
 * Since #375 the leftover page has no manual actions at all: an unfinished
 * leftover shows the status block and heals by itself, and **restore** is the
 * only remaining action — it exists for a COMPLETED session (every fragment
 * already has its text, so a re-run would be a pointless upload) and is only
 * blocked while a recovery run is under way.
 *
 * The damaged page (#339) keeps its fixed Dismiss / Restore-temp rules in the
 * activity; they have no state opinion here.
 */
object RecoveryActions {

    data class Actions(
        val restore: Boolean
    )

    fun enabled(completed: Boolean, busy: Boolean): Actions = Actions(
        restore = completed && !busy
    )
}
