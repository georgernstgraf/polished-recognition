package com.georgernstgraf.polishedrecognition.service

/**
 * #217: what a foreign-app entry does with a PAUSED leftover — the successor
 * of the #152 kept-guard, which stalled the auto-start (the keyboard came up
 * in the pause look and stayed there: `kept=audio-without-transcripts`,
 * measured >1 min on the device). The owner's rule now secures what the take
 * holds instead of stalling:
 *
 * - **raw text** when transcripts exist AND no untranscribed audio is left
 *   anywhere (chain fully transcribed — the text is the only value; the #113
 *   cancel path then deletes the empty journal and the #217 append puts the
 *   raw text into the Workbench next to the clipboard copy);
 * - **the audio** (via the journal → the #185 recovery) when an untranscribed
 *   fragment is still in the chain — the recovery later produces ONE entry
 *   with the FULL raw text (the stored DONE transcripts joined with the newly
 *   transcribed ones), so appending the current transcripts NOW would
 *   duplicate them. Never both paths, never a silent loss.
 *
 * A take without audio is lossless to cancel, exactly as before the guard.
 *
 * #219: [keepInWorkbench] = false (the Advanced-settings checkbox is off)
 * short-circuits EVERY case to [Action.CANCEL_ONLY] — the pre-#217 discard.
 * The IME then says so with ONE toast naming the app the take was dictated
 * into; the policy itself stays pure and UI-free.
 *
 * #233 (owner ruling + owner decision 2026-12-01): an UNTOUCHED take is per
 * se not worth securing — silently, in BOTH keep configurations, never.
 * The zombie (auto-start bind → instant keyboard-switch pause → sub-3 s of
 * open-mic room noise) was rescued as a "Thank you." garbage entry at every
 * foreign-app bind. The criterion is COMBINED on purpose: the bar buttons
 * (⏸/↺/X) are the deliberate keep-signal ([touched]), the duration floor is
 * the safety net for everything not button-driven — a real take abandoned
 * by an app gesture at ≥ floor is still secured like before, and a real
 * "Ja." parked via ⏸ stays secured through its button contact. The floor is
 * **3 s** (owner decision): the observed A03 zombie held 2320 ms of room
 * noise, so the issue's 2-s proposal would have let exactly that zombie
 * through. The check runs BEFORE the keep short-circuit — the untouched
 * cancel must stay silent when `cross_app_keep` is OFF as well.
 */
object ImeLeftoverPolicy {

    /** #233: the untouched-cancel floor, in milliseconds of recorded audio. */
    const val UNTOUCHED_FLOOR_MS = 3000L

    enum class Action {
        /** Append the raw transcripts to the Workbench, then the #113 cancel (journal deleted). */
        SAVE_TEXT_AND_CANCEL,

        /** Release the take to the recovery (journal survives; no text appended now). */
        RELEASE_TO_RECOVERY,

        /** Nothing buffered — the plain #113 cancel is lossless. */
        CANCEL_ONLY,

        /**
         * #233: an untouched sub-floor take (no bar button, less than
         * [UNTOUCHED_FLOOR_MS] of audio) — silent cancel, no toast, no
         * journal write, no Workbench append, in BOTH keep configurations.
         */
        CANCEL_UNTOUCHED
    }

    fun decide(
        hasTranscripts: Boolean,
        untranscribedAudio: Boolean,
        hasBufferedAudio: Boolean,
        keepInWorkbench: Boolean = true,
        /** #233: a deliberate bar button (⏸/↺/X) saw the take. */
        touched: Boolean = true,
        /** #233: the recorded audio the take holds ([recordedDurationMs]). */
        pausedDurationMs: Long = 0L
    ): Action {
        // #233: the untouched take is never worth securing — silently, in
        // BOTH keep configurations (BEFORE the keep short-circuit: the #219
        // discard toast must not fire for it either). Floor 3 s: catches the
        // observed 2.32 s room-noise zombie; a touched take bypasses the
        // floor entirely — the button is the keep-will.
        if (!touched && pausedDurationMs < UNTOUCHED_FLOOR_MS) return Action.CANCEL_UNTOUCHED
        // #219: the keep-checkbox is OFF — no securing at all, the pre-#217
        // discard (lossless to cancel when nothing is buffered; with audio
        // the IME's discard toast tells the user where to re-enable it).
        if (!keepInWorkbench) return Action.CANCEL_ONLY
        return when {
            hasTranscripts && !untranscribedAudio -> Action.SAVE_TEXT_AND_CANCEL
            hasTranscripts || hasBufferedAudio -> Action.RELEASE_TO_RECOVERY
            else -> Action.CANCEL_ONLY
        }
    }
}
