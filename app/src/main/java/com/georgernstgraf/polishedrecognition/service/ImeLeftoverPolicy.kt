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
 * #281 (owner decision 2026-12-12) — the FLAT SEVEN-SECOND RULE replaces the
 * #233 combination: EVERY started take below [SHORT_TAKE_FLOOR_MS] of recorded
 * audio is discarded SILENTLY when the user leaves it for another app — no
 * toast in BOTH keep configurations, no journal write, no Workbench append,
 * and the take's `touched` record is irrelevant (a "Ja." parked by the pause
 * button is worth no more than an app-gesture abandonment; the owner saw the
 * discard toast on a ~4 s take he left by gesture, and the 3-s/untouched
 * criterion was too narrow). Takes of seven seconds or more keep the
 * #217/#219 contract byte for byte (keep OFF → the discard toast, keep ON →
 * the release into the recovery). The data loss below the floor is deliberate
 * and accepted by the owner; the hint under the checkbox names the limit
 * (`R.string.cross_app_keep_hint`, F8). The check runs BEFORE the keep
 * short-circuit — the silent branch must stay silent when `cross_app_keep` is
 * OFF as well.
 *
 * `VoiceSessionController.touched` stays as the take record (`markTouched()`,
 * the `session.meta` field) — since #281 it is INERT for this decision.
 */
object ImeLeftoverPolicy {

    /** #281: the flat silent-discard floor, in milliseconds of recorded audio. */
    const val SHORT_TAKE_FLOOR_MS = 7000L

    enum class Action {
        /** Append the raw transcripts to the Workbench, then the #113 cancel (journal deleted). */
        SAVE_TEXT_AND_CANCEL,

        /** Release the take to the recovery (journal survives; no text appended now). */
        RELEASE_TO_RECOVERY,

        /** Nothing buffered — the plain #113 cancel is lossless. */
        CANCEL_ONLY,

        /**
         * #281: a take below [SHORT_TAKE_FLOOR_MS] of audio — silent cancel,
         * no toast, no journal write, no Workbench append, in BOTH keep
         * configurations. The IME calls `cancel(silent = true)` so even the
         * #113 salvage (clipboard + toast) stays off.
         */
        CANCEL_BELOW_FLOOR
    }

    fun decide(
        hasTranscripts: Boolean,
        untranscribedAudio: Boolean,
        hasBufferedAudio: Boolean,
        keepInWorkbench: Boolean = true,
        /** #281: the recorded audio the take holds ([recordedDurationMs]). */
        pausedDurationMs: Long = 0L
    ): Action {
        // #281: the flat floor — a sub-seven-second take is never worth
        // securing: silently, in BOTH keep configurations (BEFORE the keep
        // short-circuit: the #219 discard toast must not fire for it either)
        // and no matter whether a bar button saw the take.
        if (pausedDurationMs < SHORT_TAKE_FLOOR_MS) return Action.CANCEL_BELOW_FLOOR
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
