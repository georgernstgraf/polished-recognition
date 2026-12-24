package com.georgernstgraf.polishedrecognition.service

import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController.State
import com.georgernstgraf.polishedrecognition.service.AutoStartPolicy.EntryAction
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #192: the entry decision reads like a matrix — state × "is this the app the
 * paused take belongs to" × permission. The rule the issue rests on: a pause
 * may only resume itself where it belongs. The regression: a take paused by
 * the keyboard switch 3.6 minutes earlier was resumed in the SAME app and its
 * audio merged into the next send (measured `INSERTION length=1125`) — and
 * before #192 it did so in EVERY app.
 *
 * There is deliberately no reason and no time dimension: every pause continues
 * in its own app, however long ago ("always continue, no exceptions"), and
 * nothing else continues anywhere.
 *
 * #284 adds exactly one time input, and it does not decide about a pause: the
 * Workbench-exit mark suppresses the IDLE auto-start for a short window after
 * a Back out of the Workbench (the owner left to paste or type, and the
 * new-take button starts a take deliberately). One-shot, consumed by the next
 * bind.
 */
class AutoStartPolicyTest {

    private fun action(
        state: State,
        sameTarget: Boolean = true,
        permission: Boolean = true,
        suppress: Boolean = false,
        fieldAcceptsDictation: Boolean = true
    ) = AutoStartPolicy.entryAction(
        state, sameTarget, permission,
        suppressFreshStart = suppress,
        fieldAcceptsDictation = fieldAcceptsDictation
    )

    @Test
    fun `IDLE with permission fresh-starts`() {
        assertThat(action(State.IDLE, sameTarget = true)).isEqualTo(EntryAction.FRESH_START)
        assertThat(action(State.IDLE, sameTarget = false)).isEqualTo(EntryAction.FRESH_START)
    }

    @Test
    fun `without mic permission nothing happens automatically`() {
        State.entries.forEach { state ->
            listOf(false, true).forEach { sameTarget ->
                assertThat(action(state, sameTarget, permission = false))
                    .isEqualTo(EntryAction.NONE)
            }
        }
    }

    @Test
    fun `live sessions are never touched automatically`() {
        listOf(State.RECORDING, State.PROCESSING).forEach { state ->
            listOf(false, true).forEach { sameTarget ->
                assertThat(action(state, sameTarget)).isEqualTo(EntryAction.NONE)
            }
        }
    }

    @Test
    fun `PAUSED in its own app resumes - however long ago it was paused`() {
        assertThat(action(State.PAUSED, sameTarget = true)).isEqualTo(EntryAction.RESUME)
    }

    @Test
    fun `PAUSED in another app fresh-starts through the salvage path`() {
        assertThat(action(State.PAUSED, sameTarget = false)).isEqualTo(EntryAction.FRESH_START)
    }

    @Test
    fun `the full matrix - one row per outcome, no state left unhandled`() {
        data class Row(val state: State, val sameTarget: Boolean, val expected: EntryAction)

        val rows = listOf(
            Row(State.IDLE, true, EntryAction.FRESH_START),
            Row(State.IDLE, false, EntryAction.FRESH_START),
            Row(State.RECORDING, true, EntryAction.NONE),
            Row(State.RECORDING, false, EntryAction.NONE),
            Row(State.PROCESSING, true, EntryAction.NONE),
            Row(State.PROCESSING, false, EntryAction.NONE),
            Row(State.PAUSED, true, EntryAction.RESUME),
            Row(State.PAUSED, false, EntryAction.FRESH_START)
        )

        rows.forEach { row ->
            assertThat("${row.state}/sameTarget=${row.sameTarget}" to action(row.state, row.sameTarget))
                .isEqualTo("${row.state}/sameTarget=${row.sameTarget}" to row.expected)
        }
    }

    // --- #284: the Workbench-exit gate -------------------------------------

    /**
     * The owner's flow: Back out of the Workbench, land in Markor, the IME
     * binds — and the band must be empty, not recording. Only the IDLE branch
     * changes; everything else is the matrix above, byte for byte.
     */
    @Test
    fun `a Workbench exit suppresses the IDLE auto-start in either app`() {
        assertThat(action(State.IDLE, sameTarget = true, suppress = true))
            .isEqualTo(EntryAction.NONE)
        assertThat(action(State.IDLE, sameTarget = false, suppress = true))
            .isEqualTo(EntryAction.NONE)
    }

    /** A paused take keeps today's app-switch rules — Back without Send is no special case. */
    @Test
    fun `a Workbench exit leaves the PAUSED branch untouched`() {
        assertThat(action(State.PAUSED, sameTarget = true, suppress = true))
            .isEqualTo(EntryAction.RESUME)
        assertThat(action(State.PAUSED, sameTarget = false, suppress = true))
            .isEqualTo(EntryAction.FRESH_START)
    }

    @Test
    fun `a Workbench exit touches neither live sessions nor a missing permission`() {
        listOf(State.RECORDING, State.PROCESSING).forEach { state ->
            listOf(false, true).forEach { sameTarget ->
                assertThat(action(state, sameTarget, suppress = true)).isEqualTo(EntryAction.NONE)
            }
        }
        State.entries.forEach { state ->
            assertThat(action(state, sameTarget = true, permission = false, suppress = true))
                .isEqualTo(EntryAction.NONE)
        }
    }

    // --- #290: the digit-only field ----------------------------------------

    /**
     * On a digit-only field nothing starts and nothing resumes: IDLE does not
     * auto-start, and a PAUSED take stays parked — in its own app or a foreign
     * one — instead of being cancelled through the leftover path.
     */
    @Test
    fun `a digit-only field starts nothing - IDLE stays idle`() {
        assertThat(action(State.IDLE, sameTarget = true, fieldAcceptsDictation = false))
            .isEqualTo(EntryAction.NONE)
        assertThat(action(State.IDLE, sameTarget = false, fieldAcceptsDictation = false))
            .isEqualTo(EntryAction.NONE)
    }

    @Test
    fun `a digit-only field resumes a paused take of the same app not at all`() {
        assertThat(action(State.PAUSED, sameTarget = true, fieldAcceptsDictation = false))
            .isEqualTo(EntryAction.NONE)
    }

    @Test
    fun `a digit-only field does not salvage or replace a paused take of another app`() {
        assertThat(action(State.PAUSED, sameTarget = false, fieldAcceptsDictation = false))
            .isEqualTo(EntryAction.NONE)
        listOf(State.RECORDING, State.PROCESSING).forEach { state ->
            assertThat(action(state, fieldAcceptsDictation = false)).isEqualTo(EntryAction.NONE)
        }
    }

    @Test
    fun `the default fieldAcceptsDictation true leaves every rule as before`() {
        assertThat(action(State.IDLE)).isEqualTo(EntryAction.FRESH_START)
        assertThat(action(State.PAUSED, sameTarget = true)).isEqualTo(EntryAction.RESUME)
        assertThat(action(State.PAUSED, sameTarget = false)).isEqualTo(EntryAction.FRESH_START)
        assertThat(action(State.RECORDING)).isEqualTo(EntryAction.NONE)
        assertThat(action(State.PROCESSING)).isEqualTo(EntryAction.NONE)
    }

    /**
     * The window mirrors [RotationGate.isFresh]: `0` = not armed, the bound is
     * inclusive, and one millisecond past it the gate is open again.
     */
    @Test
    fun `the exit window is two seconds, inclusive, with zero as the unarmed sentinel`() {
        val now = 1_000_000L
        assertThat(AutoStartPolicy.workbenchExitFresh(0L, now)).isFalse()
        assertThat(AutoStartPolicy.workbenchExitFresh(now, now)).isTrue()
        assertThat(AutoStartPolicy.workbenchExitFresh(now - 1_999L, now)).isTrue()
        assertThat(AutoStartPolicy.workbenchExitFresh(now - 2_000L, now)).isTrue()
        assertThat(AutoStartPolicy.workbenchExitFresh(now - 2_001L, now)).isFalse()
    }
}
