package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #185/#375: the enablement rule of a recovery row — one place, no rule in the
 * Activity or the XML. Since #375 the leftover page has no manual actions any
 * more: restore is the one action, and it exists only for a completed session.
 */
class RecoveryActionsTest {

    private fun actions(
        completed: Boolean = false,
        busy: Boolean = false
    ) = RecoveryActions.enabled(completed, busy)

    @Test
    fun `an unfinished session offers no action - it heals by itself`() {
        val a = actions()

        assertThat(a.restore).isFalse()
    }

    @Test
    fun `a completed session offers restore`() {
        assertThat(actions(completed = true).restore).isTrue()
    }

    @Test
    fun `a running recovery blocks the restore`() {
        assertThat(actions(completed = true, busy = true).restore).isFalse()
        assertThat(actions(completed = false, busy = true).restore).isFalse()
    }
}
