package com.georgernstgraf.polishedrecognition.recovery

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #185: the reason shown per row and the auto-retry rule — both derived from
 * the #183 failure classes, never invented by the UI. #375: every unfinished
 * session is auto-retryable; `COMPLETED` is not a failure.
 */
class RecoveryReasonTest {

    @Test
    fun `the recorded classes map to the four reasons`() {
        assertThat(RecoveryReason.of(false, "AUTH")).isEqualTo(RecoveryReason.Kind.AUTH)
        assertThat(RecoveryReason.of(false, "PROTOCOL")).isEqualTo(RecoveryReason.Kind.PROTOCOL)
        assertThat(RecoveryReason.of(false, "TRANSIENT")).isEqualTo(RecoveryReason.Kind.NETWORK)
        assertThat(RecoveryReason.of(false, "TERMINAL")).isEqualTo(RecoveryReason.Kind.TERMINAL)
    }

    @Test
    fun `a recorded budget wall gets its own reason`() {
        // #75: the provider said "over budget" — the row must say so
        assertThat(RecoveryReason.of(false, "BUDGET")).isEqualTo(RecoveryReason.Kind.BUDGET)
    }

    @Test
    fun `an interrupted session carries no class`() {
        assertThat(RecoveryReason.of(false, null)).isEqualTo(RecoveryReason.Kind.INTERRUPTED)
        assertThat(RecoveryReason.of(false, "something-new")).isEqualTo(RecoveryReason.Kind.INTERRUPTED)
    }

    @Test
    fun `a completed session wins over any leftover class`() {
        assertThat(RecoveryReason.of(true, "AUTH")).isEqualTo(RecoveryReason.Kind.COMPLETED)
    }

    @Test
    fun `every unfinished session is auto-retryable - only COMPLETED is not (#375)`() {
        // #375 supersedes #225: the user fixes the token or the budget in
        // Settings and the next wake-up heals — the healer has no manual Retry
        // STT to lean on any more. The pacing, not an exclusion, bounds the cost.
        assertThat(RecoveryReason.autoRetryable(RecoveryReason.Kind.NETWORK)).isTrue()
        assertThat(RecoveryReason.autoRetryable(RecoveryReason.Kind.INTERRUPTED)).isTrue()
        assertThat(RecoveryReason.autoRetryable(RecoveryReason.Kind.PROTOCOL)).isTrue()
        assertThat(RecoveryReason.autoRetryable(RecoveryReason.Kind.TERMINAL)).isTrue()
        assertThat(RecoveryReason.autoRetryable(RecoveryReason.Kind.AUTH)).isTrue()
        assertThat(RecoveryReason.autoRetryable(RecoveryReason.Kind.BUDGET)).isTrue()
        assertThat(RecoveryReason.autoRetryable(RecoveryReason.Kind.OFFLINE)).isTrue()
        assertThat(RecoveryReason.autoRetryable(RecoveryReason.Kind.LOCAL_NETWORK)).isTrue()

        assertThat(RecoveryReason.autoRetryable(RecoveryReason.Kind.COMPLETED)).isFalse()
    }

    @Test
    fun `a session recorded offline has its own reason and heals by waiting`() {
        // #186: it never reached the provider, so waiting is exactly what helps
        assertThat(RecoveryReason.of(false, "OFFLINE")).isEqualTo(RecoveryReason.Kind.OFFLINE)
        assertThat(RecoveryReason.autoRetryable(RecoveryReason.Kind.OFFLINE)).isTrue()
    }

    @Test
    fun `a session recorded at the local-network gate has its own reason and heals by granting`() {
        // #246: no request went out (Android 17 permission missing), so the
        // row must not claim a network error — and granting the permission is
        // a new state, so the automatic path may replay it
        assertThat(RecoveryReason.of(false, "LOCAL_NETWORK"))
            .isEqualTo(RecoveryReason.Kind.LOCAL_NETWORK)
        assertThat(RecoveryReason.autoRetryable(RecoveryReason.Kind.LOCAL_NETWORK)).isTrue()
        // still distinguishable from the offline class it resembles
        assertThat(RecoveryReason.Kind.LOCAL_NETWORK)
            .isNotEqualTo(RecoveryReason.Kind.OFFLINE)
    }
}
