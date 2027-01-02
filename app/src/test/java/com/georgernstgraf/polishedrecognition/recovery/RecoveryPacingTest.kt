package com.georgernstgraf.polishedrecognition.recovery

import com.georgernstgraf.polishedrecognition.pipeline.JournalReplay
import com.georgernstgraf.polishedrecognition.pipeline.SttFailure
import com.georgernstgraf.polishedrecognition.pipeline.SttRequestRunner
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #375: the healer's pacing — at most one FAILED real network request per
 * 60 s, process-wide — and the classifier that decides which failure was a
 * real request. Pure JVM (no Robolectric): both are plain rules.
 */
class RecoveryPacingTest {

    private var now = 1_000_000L
    private val pacing = RecoveryPacing(now = { now })

    @Test
    fun `a fresh pacing allows a real request at once`() {
        assertThat(pacing.mayAttemptRealRequest()).isTrue()
    }

    @Test
    fun `the first failed real request starts the 60 s window`() {
        assertThat(RecoveryPacing.FAILED_REQUEST_SPACING_MS).isEqualTo(60_000L)
        assertThat(pacing.mayAttemptRealRequest()).isTrue()

        pacing.recordFailedRealRequest()

        assertThat(pacing.mayAttemptRealRequest()).isFalse()
        now += 59_999L
        assertThat(pacing.mayAttemptRealRequest()).isFalse()
        now += 1L
        assertThat(pacing.mayAttemptRealRequest()).isTrue()
    }

    @Test
    fun `a second failed real request restarts the window`() {
        pacing.recordFailedRealRequest()
        now += 60_000L
        assertThat(pacing.mayAttemptRealRequest()).isTrue()

        pacing.recordFailedRealRequest()
        now += 30_000L

        assertThat(pacing.mayAttemptRealRequest()).isFalse()
    }

    @Test
    fun `a spacing below the default is honoured`() {
        val short = RecoveryPacing(now = { now }, spacingMs = 5_000L)
        short.recordFailedRealRequest()
        now += 4_999L
        assertThat(short.mayAttemptRealRequest()).isFalse()
        now += 1L
        assertThat(short.mayAttemptRealRequest()).isTrue()
    }

    // ------------------------------------------------- the request classifier

    private fun requestFailure(failure: SttFailure): Throwable =
        IllegalStateException(
            "fragment 0: HTTP",
            SttRequestRunner.SttRequestException("fragment 0: HTTP", 500, failure)
        )

    @Test
    fun `the provider-classified failures are real requests`() {
        for (failure in listOf(
            SttFailure.TRANSIENT,
            SttFailure.AUTH,
            SttFailure.BUDGET,
            SttFailure.PROTOCOL,
            SttFailure.TERMINAL,
        )) {
            assertThat(RecoveryRequestPolicy.madeRealRequest(requestFailure(failure)))
                .isTrue()
        }
    }

    @Test
    fun `the offline and local-network gates are no requests`() {
        assertThat(RecoveryRequestPolicy.madeRealRequest(requestFailure(SttFailure.OFFLINE)))
            .isFalse()
        assertThat(RecoveryRequestPolicy.madeRealRequest(requestFailure(SttFailure.LOCAL_NETWORK)))
            .isFalse()
    }

    @Test
    fun `a blocked replay and a cause-less failure are no requests`() {
        assertThat(
            RecoveryRequestPolicy.madeRealRequest(
                JournalReplay.ReplayBlocked("STT provider not configured")
            )
        ).isFalse()
        assertThat(
            RecoveryRequestPolicy.madeRealRequest(
                JournalReplay.ReplayBlocked("fragment 0: journal audio is missing")
            )
        ).isFalse()
        assertThat(RecoveryRequestPolicy.madeRealRequest(IllegalStateException("plain wrapper")))
            .isFalse()
        assertThat(RecoveryRequestPolicy.madeRealRequest(null)).isFalse()
    }

    @Test
    fun `a bare SttRequestException counts like the wrapped one`() {
        val bare = SttRequestRunner.SttRequestException("HTTP 500", 500, SttFailure.TRANSIENT)
        assertThat(RecoveryRequestPolicy.madeRealRequest(bare)).isTrue()
        val offline = SttRequestRunner.SttRequestException("offline", null, SttFailure.OFFLINE)
        assertThat(RecoveryRequestPolicy.madeRealRequest(offline)).isFalse()
    }
}
