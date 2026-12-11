package com.georgernstgraf.polishedrecognition.recovery

/**
 * #185: turns a journal session's recorded failure into the one reason the
 * recovery UI shows — a pure mapping over the #183 classes, so the screen
 * never invents a rule of its own.
 *
 * The classes come from `SttFailure.name` (the journal stores the enum name):
 * `TRANSIENT`, `AUTH`, `PROTOCOL`, `TERMINAL` — plus `BUDGET` since #75. A
 * session without a recorded class was interrupted (kill, reboot, flat
 * battery) — not a provider answer.
 */
object RecoveryReason {

    enum class Kind {
        /** Finished and delivered, but the journal dir survived (a failed delete). */
        COMPLETED,

        /** 401/403 — the token is dead, waiting cannot heal it. */
        AUTH,

        /** A 2xx without a usable transcript — needs a manual decision. */
        PROTOCOL,

        /** Timeout, 408/429/5xx, connection loss — retrying can work. */
        NETWORK,

        /** Any other 4xx or an unexpected exception. */
        TERMINAL,

        /**
         * #75: the provider's own spend/quota refusal. Retrying changes nothing
         * — the user tops up or switches provider, then re-runs by hand.
         */
        BUDGET,

        /** No failure was ever recorded: the app died mid-dictation. */
        INTERRUPTED,

        /**
         * #186: recorded without a usable network — no request was made. Not
         * an error: the audio is kept and the session transcribes as soon as
         * the network is back (reconnect in the Workbench, next entry, or the
         * manual Retry STT).
         */
        OFFLINE,

        /**
         * #246: recorded as a LAN target without Android 17's
         * `ACCESS_LOCAL_NETWORK` grant — no request was made. Not an error
         * either: the audio is kept and the session transcribes once the
         * permission is granted (granting it heals the state, like a
         * reconnect does for [OFFLINE]).
         */
        LOCAL_NETWORK
    }

    fun of(completed: Boolean, failureClass: String?): Kind = when {
        completed -> Kind.COMPLETED
        failureClass == "AUTH" -> Kind.AUTH
        failureClass == "PROTOCOL" -> Kind.PROTOCOL
        failureClass == "TRANSIENT" -> Kind.NETWORK
        failureClass == "TERMINAL" -> Kind.TERMINAL
        failureClass == "BUDGET" -> Kind.BUDGET
        failureClass == "OFFLINE" -> Kind.OFFLINE
        failureClass == "LOCAL_NETWORK" -> Kind.LOCAL_NETWORK
        else -> Kind.INTERRUPTED
    }

    /**
     * #225: what the Workbench retries on its own when it is entered. The
     * principle is "a fixed cause heals its own residue" (owner, 2026-11-29):
     * a failure whose shape was our own shipped code — the #224 Groq 400s —
     * is obsolete after the fix, so the session is replayed through the
     * CURRENT code and settings instead of waiting for a manual Retry STT
     * that leaves a standing banner behind. Only the real walls stay manual:
     * `AUTH` (a rejected token — asking again is wrong) and `BUDGET` (#75 —
     * asking again cannot fill the balance). `COMPLETED` is not a failure.
     *
     * This is NOT a one-to-one retry. The per-request rule
     * (`SttRequestRunner.attemptsFor`) is untouched: a 4xx costs exactly one
     * request. The bound lives at the session level —
     * `RecoveryCoordinator.autoAttempted` gives every session ONE auto
     * attempt per process, so a genuinely still-broken request costs one
     * replay per session per process and then re-records its class.
     *
     * #186: an OFFLINE session is the strongest case of "heals by waiting" —
     * it never reached the provider at all — so it is auto-retryable like a
     * network failure; the runner's gate keeps an attempt that happens while
     * still offline at zero requests. #246: the same holds for
     * `LOCAL_NETWORK` — a granted permission heals the state, and until then
     * the LAN gate keeps every attempt at zero requests.
     */
    fun autoRetryable(kind: Kind): Boolean =
        kind != Kind.AUTH && kind != Kind.BUDGET && kind != Kind.COMPLETED
}
