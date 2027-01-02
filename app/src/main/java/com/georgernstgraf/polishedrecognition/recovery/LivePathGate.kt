package com.georgernstgraf.polishedrecognition.recovery

import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import kotlinx.coroutines.delay

/**
 * #375 fix round 1 (owner device check 2027-01-02): the recovery replay's
 * yield gate — a recovery must never compete with the latency-critical live
 * path, so it waits while the controller is RECORDING or PROCESSING. With a
 * DEADLINE: the old unbounded `while (…) delay(250)` wedged the healer for the
 * rest of the process when a controller stayed parked in PROCESSING (the
 * owner's device: auto-heal dead since 05:19, `running` never reset).
 *
 * After [deadlineMs] of waiting the gate throws [LivePathBusyAfterDeadline] —
 * `JournalReplay.replay` maps it to a `ReplayBlocked` failure (zero requests,
 * outside the pacing) so the run ends, `running` is reset and the session is
 * retried on the next wake.
 *
 * The clock and the sleep are injectable (the repo's frozen-clock pattern):
 * the test advances [now] inside [sleep], so a pinned live path reaches the
 * 30-s deadline without waiting 30 s.
 */
class LivePathGate(
    private val state: () -> VoiceSessionController.State,
    private val now: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val deadlineMs: Long = DEFAULT_DEADLINE_MS,
    private val pollMs: Long = DEFAULT_POLL_MS
) {

    suspend fun await() {
        val startedAt = now()
        while (true) {
            val current = state()
            if (current != VoiceSessionController.State.RECORDING &&
                current != VoiceSessionController.State.PROCESSING
            ) {
                return
            }
            if (now() - startedAt >= deadlineMs) throw LivePathBusyAfterDeadline(deadlineMs)
            sleep(pollMs)
        }
    }

    companion object {
        /** #375 fix round 1: the longest one gate entry waits for the live path. */
        const val DEFAULT_DEADLINE_MS = 30_000L

        /** The poll interval while the live path is busy. */
        const val DEFAULT_POLL_MS = 250L
    }
}

/**
 * #375 fix round 1: the live path stayed RECORDING/PROCESSING past the gate's
 * deadline. Thrown out of [LivePathGate.await]; `JournalReplay` maps it to a
 * blocked replay failure (never a request).
 */
class LivePathBusyAfterDeadline(deadlineMs: Long) :
    IllegalStateException("live path busy after ${deadlineMs / 1_000} s")
