package com.georgernstgraf.polishedrecognition.service

import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.pipeline.SttFailure
import com.georgernstgraf.polishedrecognition.pipeline.SttRequestRunner
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import com.georgernstgraf.polishedrecognition.ui.Toasts

/**
 * #183: the failure class reaches the user as ACTION. "HTTP 401" alone was the
 * complaint that produced the issue — the token is dead and only the user can
 * replace it, while a transient failure needs no advice at all.
 *
 * The class → resource mapping is pure ([SttFailureText]); the composition with
 * the technical detail is the IME's, exercised on the real service.
 */
@RunWith(RobolectricTestRunner::class)
class SttFailureTextTest {

    private class Ime : PolishedVoiceInputIME()

    private lateinit var service: Ime

    @Before
    fun setUp() {
        Toasts.cancelAll()
        RuntimeEnvironment.getApplication()
        service = Robolectric.buildService(Ime::class.java).create().get()
    }

    @Test
    fun `auth, protocol and budget carry a hint, transient and terminal do not`() {
        assertThat(SttFailureText.resFor(SttFailure.AUTH)).isEqualTo(R.string.ime_stt_token_rejected)
        assertThat(SttFailureText.resFor(SttFailure.PROTOCOL)).isEqualTo(R.string.ime_stt_unusable_response)
        assertThat(SttFailureText.resFor(SttFailure.BUDGET)).isEqualTo(R.string.ime_stt_budget_exhausted)
        assertThat(SttFailureText.resFor(SttFailure.TRANSIENT)).isNull()
        assertThat(SttFailureText.resFor(SttFailure.TERMINAL)).isNull()
        assertThat(SttFailureText.resFor(null)).isNull()
    }

    @Test
    fun `an offline session says it was saved instead of failed (#186)`() {
        assertThat(SttFailureText.resFor(SttFailure.OFFLINE)).isEqualTo(R.string.ime_stt_offline)

        val text = service.failureText(
            SttRequestRunner.SttRequestException(
                "No usable network — saved for later",
                null,
                SttFailure.OFFLINE
            )
        )

        // #333 (Q6): the toast carries the short error-class label only; the
        // technical cause goes to the log (not asserted here).
        assertThat(text).isEqualTo(service.getString(R.string.ime_stt_offline))
        assertThat(text).doesNotContain("No usable network — saved for later")
    }

    @Test
    fun `a budget refusal shows the short label without the provider sentence`() {
        val text = service.failureText(
            SttRequestRunner.SttRequestException(
                "HTTP 429 — ExceededBudget: User=grafg over budget. Spend=5.0006, Budget=5.0",
                429,
                SttFailure.BUDGET
            )
        )

        assertThat(text).isEqualTo(service.getString(R.string.ime_stt_budget_exhausted))
        assertThat(text).doesNotContain("HTTP 429")
    }

    @Test
    fun `an auth failure shows the short label without the technical detail`() {
        val text = service.failureText(
            SttRequestRunner.SttRequestException("fragment 3/7: HTTP 401", 401, SttFailure.AUTH)
        )

        assertThat(text).isEqualTo(service.getString(R.string.ime_stt_token_rejected))
        assertThat(text).doesNotContain("fragment 3/7")
    }

    @Test
    fun `a transient failure falls back to the generic label not the detail`() {
        val text = service.failureText(
            SttRequestRunner.SttRequestException("HTTP 503", 503, SttFailure.TRANSIENT)
        )

        assertThat(text).isEqualTo(service.getString(R.string.ime_error))
        assertThat(text).doesNotContain("HTTP 503")
    }

    @Test
    fun `anything without a message falls back to the generic string`() {
        assertThat(service.failureText(null)).isEqualTo(service.getString(R.string.ime_error))
        assertThat(service.failureText(IllegalStateException()))
            .isEqualTo(service.getString(R.string.ime_error))
    }

    @Test
    fun `a local-network block says which permission is missing (#246)`() {
        assertThat(SttFailureText.resFor(SttFailure.LOCAL_NETWORK))
            .isEqualTo(R.string.ime_stt_local_network)

        val text = service.failureText(
            SttRequestRunner.SttRequestException(
                "Local network access not granted — saved for later",
                null,
                SttFailure.LOCAL_NETWORK
            )
        )

        assertThat(text).isEqualTo(service.getString(R.string.ime_stt_local_network))
        assertThat(text).doesNotContain("Local network access not granted — saved for later")
    }

    @Test
    fun `bottomRungHint only maps TERMINAL at the bottom rung (#353)`() {
        assertThat(SttFailureText.bottomRungHint(SttFailure.TERMINAL, true))
            .isEqualTo(R.string.ime_stt_check_settings)
        assertThat(SttFailureText.bottomRungHint(SttFailure.TERMINAL, false)).isNull()
        for (failure in SttFailure.values()) {
            if (failure == SttFailure.TERMINAL) continue
            assertThat(SttFailureText.bottomRungHint(failure, true)).isNull()
        }
        assertThat(SttFailureText.bottomRungHint(null, true)).isNull()
    }

    @Test
    fun `failureText appends the hint after a bottom-rung TERMINAL failure (#353)`() {
        val text = service.failureText(
            SttRequestRunner.SttRequestException(
                "HTTP 400",
                400,
                SttFailure.TERMINAL,
                atBottomRung = true
            )
        )

        assertThat(text).isEqualTo(
            service.getString(R.string.ime_error) + "\n" +
                service.getString(R.string.ime_stt_check_settings)
        )
    }

    @Test
    fun `failureText stays one line for a TERMINAL failure without the bottom-rung flag (#353)`() {
        val text = service.failureText(
            SttRequestRunner.SttRequestException("HTTP 400", 400, SttFailure.TERMINAL)
        )

        assertThat(text).isEqualTo(service.getString(R.string.ime_error))
        assertThat(text).doesNotContain("\n")
    }

    @Test
    fun `failureText keeps the AUTH label only even at the bottom rung (#353)`() {
        val text = service.failureText(
            SttRequestRunner.SttRequestException(
                "HTTP 401",
                401,
                SttFailure.AUTH,
                atBottomRung = true
            )
        )

        assertThat(text).isEqualTo(service.getString(R.string.ime_stt_token_rejected))
        assertThat(text).doesNotContain(service.getString(R.string.ime_stt_check_settings))
    }
}
