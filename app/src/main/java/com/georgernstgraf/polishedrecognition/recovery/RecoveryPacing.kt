package com.georgernstgraf.polishedrecognition.recovery

import com.georgernstgraf.polishedrecognition.pipeline.JournalReplay
import com.georgernstgraf.polishedrecognition.pipeline.SttFailure
import com.georgernstgraf.polishedrecognition.pipeline.SttRequestRunner

/**
 * #375: the healer's process-wide pacing — at most one **failed real network
 * request** per [FAILED_REQUEST_SPACING_MS].
 *
 * The unit is one failed replay ATTEMPT (its first failed fragment): inside
 * one attempt `SttRequestRunner` still does its own retries (up to
 * `MAX_ATTEMPTS` for TRANSIENT plus the ladder steps), which is the runner's
 * contract and stays untouched (#375 N1).
 *
 * - An attempt that made **no** request (offline gate, missing
 *   `ACCESS_LOCAL_NETWORK`, missing provider config, missing journal audio)
 *   never calls [recordFailedRealRequest] — it costs nothing and is retried on
 *   the very next wake that starts a run.
 * - A **success** never touches the clock and the run continues immediately
 *   with the next session.
 * - A second failed real request inside the window blocks the run: the
 *   remaining sessions wait for the next wake after the window.
 *
 * One instance lives in the app (`PolishedRecognitionApp.recoveryPacing`), so
 * the limit is process-wide across every trigger. Pure JVM, the clock is
 * injectable for the tests.
 */
class RecoveryPacing(
    private val now: () -> Long = System::currentTimeMillis,
    private val spacingMs: Long = FAILED_REQUEST_SPACING_MS
) {

    @Volatile
    private var lastFailedRequestAtMs: Long? = null

    /** `true` when no failed real request was recorded yet or the window passed. */
    fun mayAttemptRealRequest(): Boolean {
        val last = lastFailedRequestAtMs ?: return true
        return now() - last >= spacingMs
    }

    /** The one writer: a replay failed after really asking the provider. */
    fun recordFailedRealRequest() {
        lastFailedRequestAtMs = now()
    }

    companion object {
        /** #375: the pacing window between two failed real requests. */
        const val FAILED_REQUEST_SPACING_MS = 60_000L
    }
}

/**
 * #375: did a replay failure really reach the network? — the ONE classifier
 * behind the pacing and the healer's rotation.
 *
 * `JournalReplay` wraps a request failure as
 * `IllegalStateException("fragment N: …", SttRequestException)` and fails
 * BEFORE any request with a `JournalReplay.ReplayBlocked` (no provider config,
 * no fragments, missing journal audio). Within the runner the offline gate and
 * the local-network gate fail with [SttFailure.OFFLINE] /
 * [SttFailure.LOCAL_NETWORK] *without* sending anything. Everything else
 * (`TRANSIENT`, `AUTH`, `BUDGET`, `PROTOCOL`, `TERMINAL`) is a real request
 * the provider answered or the network dropped.
 *
 * Pure JVM: no Android types — unit-testable without Robolectric.
 */
object RecoveryRequestPolicy {

    /** `true` when [error] is the failure of a request that actually went out. */
    fun madeRealRequest(error: Throwable?): Boolean {
        var cause: Throwable? = error
        while (cause != null) {
            if (cause is JournalReplay.ReplayBlocked) return false
            if (cause is SttRequestRunner.SttRequestException) {
                return cause.failure != SttFailure.OFFLINE &&
                    cause.failure != SttFailure.LOCAL_NETWORK
            }
            cause = cause.cause
        }
        return false
    }
}
