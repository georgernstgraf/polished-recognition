package com.georgernstgraf.polishedrecognition.recovery

import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * #375 fix round 1 (owner device check 2027-01-02): the recovery replay's
 * yield gate — waits while the live path is RECORDING/PROCESSING, but at most
 * 30 s per gate entry; on the deadline it throws [LivePathBusyAfterDeadline]
 * instead of wedging the healer forever.
 */
class LivePathGateTest {

    /** A frozen clock advanced by the injected sleep — no real 30-s wait. */
    private class FakeClock {
        var now = 0L
        var sleeps = 0
        val sleep: suspend (Long) -> Unit = { ms ->
            sleeps++
            now += ms
        }
    }

    @Test
    fun `an idle controller passes without waiting`() = runBlocking {
        val clock = FakeClock()
        val gate = LivePathGate(
            state = { VoiceSessionController.State.IDLE },
            now = { clock.now },
            sleep = clock.sleep
        )

        gate.await()

        assertThat(clock.sleeps).isEqualTo(0)
    }

    @Test
    fun `a paused controller is not the live path and passes without waiting`() = runBlocking {
        val clock = FakeClock()
        val gate = LivePathGate(
            state = { VoiceSessionController.State.PAUSED },
            now = { clock.now },
            sleep = clock.sleep
        )

        gate.await()

        assertThat(clock.sleeps).isEqualTo(0)
    }

    @Test
    fun `a live controller yields until it is done`() = runBlocking {
        val clock = FakeClock()
        var state = VoiceSessionController.State.RECORDING
        val gate = LivePathGate(
            state = { state },
            now = { clock.now },
            sleep = { ms ->
                clock.sleeps++
                clock.now += ms
                if (clock.sleeps == 3) state = VoiceSessionController.State.IDLE
            }
        )

        gate.await()

        assertThat(clock.sleeps).isEqualTo(3)
        assertThat(clock.now).isEqualTo(3 * LivePathGate.DEFAULT_POLL_MS)
    }

    @Test
    fun `a controller pinned in PROCESSING hits the 30-s deadline with a distinct exception`() =
        runBlocking {
            val clock = FakeClock()
            val gate = LivePathGate(
                state = { VoiceSessionController.State.PROCESSING },
                now = { clock.now },
                sleep = clock.sleep
            )

            val error = runCatching { gate.await() }.exceptionOrNull()

            assertThat(error).isInstanceOf(LivePathBusyAfterDeadline::class.java)
            assertThat(error!!.message).contains("30 s")
            // waited at most 30 s in 250-ms polls, then gave up (never hangs)
            assertThat(clock.now).isAtMost(LivePathGate.DEFAULT_DEADLINE_MS)
            assertThat(clock.sleeps)
                .isEqualTo((LivePathGate.DEFAULT_DEADLINE_MS / LivePathGate.DEFAULT_POLL_MS).toInt())
        }

    @Test
    fun `a live path that clears inside the deadline never throws`() = runBlocking {
        val clock = FakeClock()
        val gate = LivePathGate(
            state = {
                if (clock.now < LivePathGate.DEFAULT_DEADLINE_MS - LivePathGate.DEFAULT_POLL_MS) {
                    VoiceSessionController.State.PROCESSING
                } else {
                    VoiceSessionController.State.IDLE
                }
            },
            now = { clock.now },
            sleep = clock.sleep
        )

        gate.await()

        // the deadline check runs only while the state is still live
        assertThat(clock.now).isEqualTo(LivePathGate.DEFAULT_DEADLINE_MS - LivePathGate.DEFAULT_POLL_MS)
    }
}
