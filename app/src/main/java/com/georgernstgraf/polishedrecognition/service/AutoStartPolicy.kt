package com.georgernstgraf.polishedrecognition.service

import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController

object AutoStartPolicy {

    /**
     * #284: how long after a Workbench Back the next bind still counts as
     * "the owner just left the Workbench". Mirrors [RotationGate.FRESH_WINDOW_MS]
     * — inclusive upper bound, sentinel `0` = not armed. Owner's call: a short
     * window (~2 s), no longer; a slow rebind defeats the gate and the
     * `workbenchExit=` trace proves it.
     */
    const val WORKBENCH_EXIT_WINDOW_MS = 2_000L

    enum class EntryAction {
        /** Continue the paused dictation: foreground + `resume()` (appends to the old audio). */
        RESUME,

        /**
         * A fresh dictation. A PAUSED leftover is first ended through the
         * normal cancel path (#113 salvage: clipboard + Toast for fragments
         * that were already transcribed), then a fresh empty take starts.
         */
        FRESH_START,

        /** No automatic action (no mic permission, or a live session that must not be touched). */
        NONE
    }

    /**
     * What the IME does automatically when it (re)binds an input view (final
     * state of the `ImeStartDecision` tail — FREEZE/PROVISIONAL_FREEZE never
     * reach this).
     *
     * ## The target app decides (#192)
     *
     * A pause used to be anonymous, so "PAUSED + same field" resumed a take the
     * owner had left via the keyboard switch minutes earlier and merged its
     * audio into the next send (measured on the OnePlus: `INSERTION
     * length=1125` at 20:23:44 carrying audio from before the 20:17 pause).
     * The owner's rule is the shortest one that fixes it:
     *
     * - **Same target app → [EntryAction.RESUME]**, always: the pause button,
     *   the X (#155), a nav-bar close, a keyboard that merely hid — and a take
     *   restored from disk after a process death or a reboot (the #67
     *   snapshot) behave identically. No explicit new-take tap, no time window, no restore
     *   special case. Why this cannot be "within N seconds": the owner's
     *   "continue even after ten seconds" (and finally "always continue, no
     *   exceptions") means elapsed time never decides anything.
     * - **Another app → [EntryAction.FRESH_START]**: an old dictation must not
     *   resurrect in a foreign app (#134, now keyed on the PACKAGE rather than
     *   the field) — it is discarded through the normal cancel path, which
     *   copies whatever was already transcribed (#113 salvage), and a fresh
     *   empty recording starts. Nothing is written for the paused take: no
     *   Workbench entry, no journal session, no persisted state.
     * - [VoiceSessionController.State.IDLE] + permission →
     *   [EntryAction.FRESH_START] (plain auto-start).
     * - RECORDING/PROCESSING → [EntryAction.NONE].
     *
     * Known consequence of "always continue, no exceptions" (owner's explicit
     * call): a take paused on an earlier day still belongs to its app, so it can
     * join a much later dictation in that same app.
     *
     * ## The Workbench exit (#284)
     *
     * Back out of the Workbench hands focus back to the destination app, the
     * system re-shows the IME, and a plain IDLE bind used to start a fresh
     * take the owner never asked for — he left to paste what he had just
     * produced. One-shot gate: `WorkbenchActivity.onBackPressed` arms an
     * app-scoped mark, the next bind consumes it and suppresses the IDLE
     * auto-start (`suppressFreshStart`). The keyboard is allowed back; only
     * the recording is not. Still no reason and no time input on the paused
     * side — the window belongs to the exit mark alone ([workbenchExitFresh]).
     *
     * @param sameTarget the app bound now is the one the paused take belongs to
     *   ([VoiceSessionController.pausedPackage] against the bound package; a
     *   snapshot without one falls back to the last served field).
     * @param suppressFreshStart #284: the previous bind was a Back out of the
     *   Workbench, inside [WORKBENCH_EXIT_WINDOW_MS]. It turns the IDLE
     *   auto-start into [EntryAction.NONE] — the keyboard may come back into
     *   the destination app, but it must not record; the owner returns to
     *   paste or type, and the new-take button starts a take deliberately. Deliberately a
     *   ONE-SHOT bind gate, not a state: the IME marks it armed, the next
     *   bind consumes it, and a stale mark can never leak into a later field.
     *   This is NOT the deleted #177 post-send park (a state that needed its
     *   own release rules). Only the IDLE branch is affected: a PAUSED take
     *   keeps today's app-switch behaviour exactly (#192/#281), and
     *   RECORDING/PROCESSING stay untouched.
     * @param fieldAcceptsDictation #290: false on a digit-only field
     *   ([FieldTypePolicy]). On such a field the keyboard starts and resumes
     *   NOTHING — the bind hands the field over to the typing keyboard instead
     *   ([PolishedVoiceInputIME.switchAwayFromDigitField]). A PAUSED take of
     *   the same app stays paused and is NOT cancelled: the leftover path
     *   hangs on `FRESH_START`, which this flag turns into [EntryAction.NONE]
     *   in every state. No time window, no second flag; see
     *   `decisions/session-lifecycle.md` (#192).
     */
    fun entryAction(
        state: VoiceSessionController.State,
        sameTarget: Boolean,
        hasMicPermission: Boolean,
        suppressFreshStart: Boolean = false,
        fieldAcceptsDictation: Boolean = true
    ): EntryAction {
        if (!hasMicPermission || !fieldAcceptsDictation) return EntryAction.NONE
        return when (state) {
            VoiceSessionController.State.IDLE ->
                if (suppressFreshStart) EntryAction.NONE else EntryAction.FRESH_START
            VoiceSessionController.State.PAUSED ->
                if (sameTarget) EntryAction.RESUME else EntryAction.FRESH_START
            else -> EntryAction.NONE
        }
    }

    /**
     * #284: is a Workbench-exit mark still fresh? Mirrors
     * [RotationGate.isFresh]: the sentinel `0` means "not armed", and the
     * window bound is inclusive ([WORKBENCH_EXIT_WINDOW_MS] ms after the Back
     * still suppresses; one ms later the gate is open again).
     */
    fun workbenchExitFresh(armedAtMs: Long, nowMs: Long): Boolean =
        armedAtMs > 0L && nowMs - armedAtMs <= WORKBENCH_EXIT_WINDOW_MS
}
