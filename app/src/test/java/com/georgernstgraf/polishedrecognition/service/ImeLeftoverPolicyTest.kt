package com.georgernstgraf.polishedrecognition.service

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #217: the cross-app leftover decision — secure what the take holds instead
 * of stalling the auto-start (the #152 kept-guard came up in the pause look
 * and stayed there, measured >1 min on the device). The matrix is the owner's
 * sentence: the raw TEXT when it is the only value, the AUDIO (journal →
 * recovery) while an untranscribed fragment is in the chain, and a lossless
 * cancel when nothing is buffered.
 *
 * #281 replaced the #233 combination (`!touched && < 3 s`) with the FLAT
 * seven-second rule: every take below [ImeLeftoverPolicy.SHORT_TAKE_FLOOR_MS]
 * is discarded silently in BOTH keep configurations, `touched` no longer
 * exists as an input. The matrix below the tests is therefore only reachable
 * at ≥ 7 s — every case here passes an explicit duration.
 */
class ImeLeftoverPolicyTest {

    /** The production default duration: a real take, comfortably above the floor. */
    private fun decide(
        hasTranscripts: Boolean = false,
        untranscribedAudio: Boolean = false,
        hasBufferedAudio: Boolean = false,
        keepInWorkbench: Boolean = true,
        pausedDurationMs: Long = 7200L
    ) = ImeLeftoverPolicy.decide(
        hasTranscripts = hasTranscripts,
        untranscribedAudio = untranscribedAudio,
        hasBufferedAudio = hasBufferedAudio,
        keepInWorkbench = keepInWorkbench,
        pausedDurationMs = pausedDurationMs
    )

    @Test
    fun `fully transcribed text is saved and the lossless cancel follows`() {
        val d = decide(hasTranscripts = true, untranscribedAudio = false, hasBufferedAudio = true)
        assertThat(d).isEqualTo(ImeLeftoverPolicy.Action.SAVE_TEXT_AND_CANCEL)
    }

    @Test
    fun `untranscribed audio in the chain releases the take to the recovery`() {
        // transcripts exist AND untranscribed audio: appending now would
        // duplicate — the recovery's later entry joins the FULL raw text.
        assertThat(decide(hasTranscripts = true, untranscribedAudio = true, hasBufferedAudio = true))
            .isEqualTo(ImeLeftoverPolicy.Action.RELEASE_TO_RECOVERY)

        // pure audio, nothing transcribed: the measured device case.
        assertThat(decide(hasTranscripts = false, untranscribedAudio = true, hasBufferedAudio = true))
            .isEqualTo(ImeLeftoverPolicy.Action.RELEASE_TO_RECOVERY)
    }

    @Test
    fun `a take without audio is cancelled losslessly`() {
        assertThat(decide()).isEqualTo(ImeLeftoverPolicy.Action.CANCEL_ONLY)
    }

    /**
     * #219: the keep-checkbox is OFF — the pre-#217 discard. EVERY case above
     * the floor, including the ones that would secure text or audio, collapses
     * to the lossless cancel; the IME says so with its discard toast.
     */
    @Test
    fun `keepInWorkbench false discards every take at or beyond the floor`() {
        val cases = listOf(
            // would SAVE_TEXT_AND_CANCEL (fully transcribed)
            Triple(true, false, true),
            // would RELEASE_TO_RECOVERY (transcripts + untranscribed audio)
            Triple(true, true, true),
            // would RELEASE_TO_RECOVERY (the measured device case)
            Triple(false, true, true),
            // already CANCEL_ONLY
            Triple(false, false, false)
        )
        cases.forEach { (transcripts, untranscribed, buffered) ->
            assertThat(
                decide(
                    hasTranscripts = transcripts,
                    untranscribedAudio = untranscribed,
                    hasBufferedAudio = buffered,
                    keepInWorkbench = false
                )
            ).isEqualTo(ImeLeftoverPolicy.Action.CANCEL_ONLY)
        }
    }

    /**
     * #281 (owner decision 2026-12-12): the FLAT floor — every started take
     * below seven seconds of recorded audio is discarded silently, in BOTH keep
     * configurations and no matter what it holds. `touched` is not an input any
     * more: a "Ja." parked by the pause button is worth no more than the room
     * noise of a zombie. 6999 ms is still below the limit, 7000 ms is not.
     */
    @Test
    fun `every take below seven seconds is cancelled silently in both keep configurations`() {
        // keep ON, audio + would-be transcripts: still silent.
        assertThat(
            decide(
                hasTranscripts = true, untranscribedAudio = false, hasBufferedAudio = true,
                keepInWorkbench = true, pausedDurationMs = 6999L
            )
        ).isEqualTo(ImeLeftoverPolicy.Action.CANCEL_BELOW_FLOOR)

        // keep OFF: silent as well — the #219 discard toast must not fire.
        assertThat(
            decide(
                hasTranscripts = true, untranscribedAudio = true, hasBufferedAudio = true,
                keepInWorkbench = false, pausedDurationMs = 6999L
            )
        ).isEqualTo(ImeLeftoverPolicy.Action.CANCEL_BELOW_FLOOR)

        // The measured A03 zombie: 2320 ms of room noise, audio only.
        assertThat(
            decide(
                hasTranscripts = false, untranscribedAudio = true, hasBufferedAudio = true,
                pausedDurationMs = 2320L
            )
        ).isEqualTo(ImeLeftoverPolicy.Action.CANCEL_BELOW_FLOOR)

        // ~0 s (the OnePlus zombie), transcripts or not: silent.
        assertThat(
            decide(
                hasTranscripts = true, untranscribedAudio = false, hasBufferedAudio = false,
                pausedDurationMs = 0L
            )
        ).isEqualTo(ImeLeftoverPolicy.Action.CANCEL_BELOW_FLOOR)
    }

    /**
     * #281: at and beyond seven seconds the #217/#219 matrix is byte-identical
     * to before — the boundary is pinned on both sides (7000 is NOT silent).
     */
    @Test
    fun `takes of seven seconds or more keep the old matrix`() {
        // exactly at the floor, keep ON: the measured device case.
        assertThat(
            decide(
                hasTranscripts = false, untranscribedAudio = true, hasBufferedAudio = true,
                keepInWorkbench = true, pausedDurationMs = 7000L
            )
        ).isEqualTo(ImeLeftoverPolicy.Action.RELEASE_TO_RECOVERY)

        // exactly at the floor, keep OFF: the #219 short-circuit.
        assertThat(
            decide(
                hasTranscripts = false, untranscribedAudio = true, hasBufferedAudio = true,
                keepInWorkbench = false, pausedDurationMs = 7000L
            )
        ).isEqualTo(ImeLeftoverPolicy.Action.CANCEL_ONLY)

        // above the floor: the text branch.
        assertThat(
            decide(
                hasTranscripts = true, untranscribedAudio = false, hasBufferedAudio = true,
                keepInWorkbench = true, pausedDurationMs = 7200L
            )
        ).isEqualTo(ImeLeftoverPolicy.Action.SAVE_TEXT_AND_CANCEL)
    }
}
