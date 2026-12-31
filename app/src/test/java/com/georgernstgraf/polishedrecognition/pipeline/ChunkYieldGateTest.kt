package com.georgernstgraf.polishedrecognition.pipeline

import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #370: the yield gate waits while a dictation or a recovery run is active. */
@RunWith(RobolectricTestRunner::class)
class ChunkYieldGateTest {

    @Test
    fun `an idle controller and no recovery run pass without waiting`() = runBlocking {
        val controller = mockk<VoiceSessionController>()
        every { controller.state } returns VoiceSessionController.State.IDLE
        var sleeps = 0
        val gate = ChunkYieldGate(
            controller = { controller },
            recoveryRunning = { false },
            sleep = { sleeps++ }
        )

        gate.await()

        assertThat(sleeps).isEqualTo(0)
    }

    @Test
    fun `a non-idle controller blocks until it becomes idle`() = runBlocking {
        val controller = mockk<VoiceSessionController>()
        var state = VoiceSessionController.State.RECORDING
        every { controller.state } answers { state }
        var sleeps = 0
        val gate = ChunkYieldGate(
            controller = { controller },
            recoveryRunning = { false },
            sleep = {
                sleeps++
                state = VoiceSessionController.State.IDLE
            }
        )

        gate.await()

        assertThat(sleeps).isEqualTo(1)
    }

    @Test
    fun `a running recovery blocks until it finishes`() = runBlocking {
        val controller = mockk<VoiceSessionController>()
        every { controller.state } returns VoiceSessionController.State.IDLE
        var recovery = true
        var sleeps = 0
        val gate = ChunkYieldGate(
            controller = { controller },
            recoveryRunning = { recovery },
            sleep = {
                sleeps++
                recovery = false
            }
        )

        gate.await()

        assertThat(sleeps).isEqualTo(1)
    }

    @Test
    fun `both conditions must clear before the next chunk`() = runBlocking {
        val controller = mockk<VoiceSessionController>()
        var state = VoiceSessionController.State.PROCESSING
        var recovery = true
        every { controller.state } answers { state }
        var sleeps = 0
        val gate = ChunkYieldGate(
            controller = { controller },
            recoveryRunning = { recovery },
            sleep = {
                sleeps++
                when (sleeps) {
                    1 -> state = VoiceSessionController.State.IDLE
                    2 -> recovery = false
                }
            }
        )

        gate.await()

        assertThat(sleeps).isEqualTo(2)
    }
}
