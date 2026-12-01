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
 */
class ImeLeftoverPolicyTest {

    @Test
    fun `fully transcribed text is saved and the lossless cancel follows`() {
        val d = ImeLeftoverPolicy.decide(
            hasTranscripts = true, untranscribedAudio = false, hasBufferedAudio = true
        )
        assertThat(d).isEqualTo(ImeLeftoverPolicy.Action.SAVE_TEXT_AND_CANCEL)
    }

    @Test
    fun `untranscribed audio in the chain releases the take to the recovery`() {
        // transcripts exist AND untranscribed audio: appending now would
        // duplicate — the recovery's later entry joins the FULL raw text.
        assertThat(
            ImeLeftoverPolicy.decide(
                hasTranscripts = true, untranscribedAudio = true, hasBufferedAudio = true
            )
        ).isEqualTo(ImeLeftoverPolicy.Action.RELEASE_TO_RECOVERY)

        // pure audio, nothing transcribed: the measured device case.
        assertThat(
            ImeLeftoverPolicy.decide(
                hasTranscripts = false, untranscribedAudio = true, hasBufferedAudio = true
            )
        ).isEqualTo(ImeLeftoverPolicy.Action.RELEASE_TO_RECOVERY)
    }

    @Test
    fun `a take without audio is cancelled losslessly`() {
        val d = ImeLeftoverPolicy.decide(
            hasTranscripts = false, untranscribedAudio = false, hasBufferedAudio = false
        )
        assertThat(d).isEqualTo(ImeLeftoverPolicy.Action.CANCEL_ONLY)
    }

    /**
     * #219: the keep-checkbox is OFF — the pre-#217 discard. EVERY case,
     * including the ones that would secure text or audio, collapses to the
     * lossless cancel; the IME says so with its discard toast.
     */
    @Test
    fun `keepInWorkbench false discards every take`() {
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
                ImeLeftoverPolicy.decide(
                    hasTranscripts = transcripts,
                    untranscribedAudio = untranscribed,
                    hasBufferedAudio = buffered,
                    keepInWorkbench = false
                )
            ).isEqualTo(ImeLeftoverPolicy.Action.CANCEL_ONLY)
        }
    }

    /**
     * #233 (owner ruling): an untouched sub-floor take is per se not worth
     * securing — the zombie (auto-start bind → instant keyboard-switch pause
     * → room noise) was rescued as a "Thank you." entry at every foreign-app
     * bind. The cancel is SILENT in BOTH keep configurations — the #219
     * discard toast must not fire for it either.
     */
    @Test
    fun `an untouched sub-floor take is cancelled silently in both keep configurations`() {
        // The measured A03 zombie: 2320 ms of room noise, buffered audio only.
        assertThat(
            ImeLeftoverPolicy.decide(
                hasTranscripts = false,
                untranscribedAudio = true,
                hasBufferedAudio = true,
                keepInWorkbench = true,
                touched = false,
                pausedDurationMs = 2320L
            )
        ).isEqualTo(ImeLeftoverPolicy.Action.CANCEL_UNTOUCHED)

        // keep OFF: STILL silent — the #219 discard toast must not fire.
        assertThat(
            ImeLeftoverPolicy.decide(
                hasTranscripts = false,
                untranscribedAudio = true,
                hasBufferedAudio = true,
                keepInWorkbench = false,
                touched = false,
                pausedDurationMs = 2320L
            )
        ).isEqualTo(ImeLeftoverPolicy.Action.CANCEL_UNTOUCHED)

        // ~0 s (the OnePlus zombie), transcripts or not: silent.
        assertThat(
            ImeLeftoverPolicy.decide(
                hasTranscripts = true, untranscribedAudio = false, hasBufferedAudio = false,
                keepInWorkbench = true, touched = false, pausedDurationMs = 0L
            )
        ).isEqualTo(ImeLeftoverPolicy.Action.CANCEL_UNTOUCHED)
    }

    /**
     * #233: the floor is the safety net for everything not button-driven —
     * a real take abandoned by an app gesture at ≥ 3 s is still secured like
     * before, and a touched take bypasses the floor entirely (the button is
     * the deliberate keep-will).
     */
    @Test
    fun `touched takes and gesture-abandoned takes at or beyond the floor keep the old matrix`() {
        // untouched but ≥ floor (3000 ms): old matrix applies.
        assertThat(
            ImeLeftoverPolicy.decide(
                hasTranscripts = false, untranscribedAudio = true, hasBufferedAudio = true,
                keepInWorkbench = true, touched = false, pausedDurationMs = 3000L
            )
        ).isEqualTo(ImeLeftoverPolicy.Action.RELEASE_TO_RECOVERY)

        // touched sub-floor take (a real "Ja." parked via ⏸): secured.
        assertThat(
            ImeLeftoverPolicy.decide(
                hasTranscripts = false, untranscribedAudio = true, hasBufferedAudio = true,
                keepInWorkbench = true, touched = true, pausedDurationMs = 1000L
            )
        ).isEqualTo(ImeLeftoverPolicy.Action.RELEASE_TO_RECOVERY)

        // touched, keep OFF: the #219 short-circuit still applies.
        assertThat(
            ImeLeftoverPolicy.decide(
                hasTranscripts = false, untranscribedAudio = true, hasBufferedAudio = true,
                keepInWorkbench = false, touched = true, pausedDurationMs = 1000L
            )
        ).isEqualTo(ImeLeftoverPolicy.Action.CANCEL_ONLY)

        // 1 ms below the floor is still cancelled (boundary pinned).
        assertThat(
            ImeLeftoverPolicy.decide(
                hasTranscripts = false, untranscribedAudio = true, hasBufferedAudio = true,
                keepInWorkbench = true, touched = false, pausedDurationMs = 2999L
            )
        ).isEqualTo(ImeLeftoverPolicy.Action.CANCEL_UNTOUCHED)
    }
}
