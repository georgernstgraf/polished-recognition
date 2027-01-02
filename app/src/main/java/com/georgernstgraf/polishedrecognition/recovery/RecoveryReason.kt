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

        /** 401/403 — the token is dead; the healer retries once the user fixed it. */
        AUTH,

        /** A 2xx without a usable transcript — needs a manual decision. */
        PROTOCOL,

        /** Timeout, 408/429/5xx, connection loss — retrying can work. */
        NETWORK,

        /** Any other 4xx or an unexpected exception. */
        TERMINAL,

        /**
         * #75: the provider's own spend/quota refusal. The user tops up or
         * switches provider and the next wake-up heals (#375).
         */
        BUDGET,

        /** No failure was ever recorded: the app died mid-dictation. */
        INTERRUPTED,

        /**
         * #186: recorded without a usable network — no request was made. Not
         * an error: the audio is kept and the session transcribes as soon as
         * the network is back (the healer's wakes, #375).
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
     * #375: the ONE rule — every unfinished session is auto-retryable;
     * `COMPLETED` is not a failure. This supersedes #225's AUTH/BUDGET wall
     * (the healer no longer has a manual Retry STT to lean on): the user
     * fixes the token or the budget in Settings and the next wake-up heals —
     * asking again after a fix is exactly the point. The cost of asking while
     * the cause still stands is bounded process-wide by
     * `RecoveryPacing` (at most one failed real request per 60 s) and per
     * process by the healer's rotation, never by excluding a session.
     *
     * #186: an OFFLINE session never reached the provider at all — the
     * runner's gate keeps an attempt that happens while still offline at zero
     * requests (and so outside the pacing). #246: the same holds for
     * `LOCAL_NETWORK` — a granted permission heals the state, and until then
     * the LAN gate keeps every attempt at zero requests.
     *
     * The per-request rule (`SttRequestRunner.attemptsFor`) is untouched: a
     * 4xx still costs exactly one request.
     */
    fun autoRetryable(kind: Kind): Boolean = kind != Kind.COMPLETED
}
