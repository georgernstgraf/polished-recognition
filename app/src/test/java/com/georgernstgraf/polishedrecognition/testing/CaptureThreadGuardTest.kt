package com.georgernstgraf.polishedrecognition.testing

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * #198/#269: the guard itself — an uncaught background throwable must become a
 * FAILING RUN with the throwable attached, never a dead fork, and it must be
 * in place for every test without a class installing it.
 */
@RunWith(RobolectricTestRunner::class)
class CaptureThreadGuardTest {

    @Test
    fun `background throwable is captured fork-wide and the fork survives (#269)`() {
        CaptureThreadGuard.clearCaptures()

        // Deliberately NOT installing the guard here: the fork-wide install
        // puts it at the bottom of the app's crash-handler chain. If that
        // seam is missing, this thread's throwable reaches the app's
        // handler and kills the fork with exit value 2 — the #269 failure.
        Thread { throw IllegalStateException("boom-269") }.apply {
            name = "guard-fork-wide-thread"
            start()
            join()
        }

        val seen = CaptureThreadGuard.takeCaptures()
        assertThat(seen).hasSize(1)
        assertThat(seen.single().threadName).isEqualTo("guard-fork-wide-thread")
        assertThat(seen.single().throwable)
            .isInstanceOf(IllegalStateException::class.java)
        assertThat(seen.single().throwable.message).isEqualTo("boom-269")

        // nothing left to report for the next test
        assertThat(CaptureThreadGuard.takeCaptures()).isEmpty()
    }

    @Test
    fun `a claimed background throwable becomes a readable failure`() {
        CaptureThreadGuard.install()
        Thread { throw IllegalStateException("boom-198") }.apply {
            name = "guard-test-thread"
            start()
            join()
        }

        val failure = assertThrows(AssertionError::class.java) {
            CaptureThreadGuard.restoreAndFail()
        }
        assertThat(failure).hasMessageThat().contains("guard-test-thread")
        assertThat(failure).hasMessageThat().contains("boom-198")
        assertThat(failure.cause).isInstanceOf(IllegalStateException::class.java)
        assertThat((failure.cause as IllegalStateException).message).isEqualTo("boom-198")
    }

    @Test
    fun `a clean test reports nothing and keeps the guard in place`() {
        CaptureThreadGuard.restoreAndFail()

        assertThat(Thread.getDefaultUncaughtExceptionHandler())
            .isSameInstanceAs(CaptureThreadGuard.handler)
        assertThat(CaptureThreadGuard.takeCaptures()).isEmpty()
    }

    @Test
    fun `the app's real handler is reachable as a seam and the guard comes back (#269)`() {
        val real = Thread.UncaughtExceptionHandler { _, _ -> }

        CaptureThreadGuard.withHandler(real) {
            assertThat(Thread.getDefaultUncaughtExceptionHandler()).isSameInstanceAs(real)
        }

        assertThat(Thread.getDefaultUncaughtExceptionHandler())
            .isSameInstanceAs(CaptureThreadGuard.handler)
    }
}
