package com.georgernstgraf.polishedrecognition.config

import com.georgernstgraf.polishedrecognition.config.SttModelListPolicy.FetchResult
import com.georgernstgraf.polishedrecognition.config.SttModelListPolicy.ModelFieldUpdate
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #215: pure tests for the OpenRouter transcription-modality policy, the
 * widened STT filter, the one-shot fallback and the fetch-preservation rule.
 * No network, no Android.
 */
class SttModelListPolicyTest {

    // ---- host gating (exact host openrouter.ai, case-insensitive) -------------

    @Test
    fun `openrouter host wants the transcription modality`() {
        assertThat(SttModelListPolicy.wantsTranscriptionModality("https://openrouter.ai/api/v1")).isTrue()
        assertThat(SttModelListPolicy.wantsTranscriptionModality("https://openrouter.ai/api/v1/")).isTrue()
        assertThat(SttModelListPolicy.wantsTranscriptionModality("https://OpenRouter.AI/api/v1/")).isTrue()
    }

    @Test
    fun `other hosts and openrouter subdomains do not get the query`() {
        assertThat(SttModelListPolicy.wantsTranscriptionModality("https://api.openrouter.ai/api/v1")).isFalse()
        assertThat(SttModelListPolicy.wantsTranscriptionModality("https://openrouter.ai.evil.example/api/v1")).isFalse()
        assertThat(SttModelListPolicy.wantsTranscriptionModality("https://example.com/openrouter.ai")).isFalse()
        assertThat(SttModelListPolicy.wantsTranscriptionModality("https://api.groq.com/openai/v1")).isFalse()
        assertThat(SttModelListPolicy.wantsTranscriptionModality("")).isFalse()
        assertThat(SttModelListPolicy.wantsTranscriptionModality("not a url")).isFalse()
    }

    // ---- widened STT filter ---------------------------------------------------

    @Test
    fun `isSttModel matches the widened transcription family`() {
        listOf(
            "assemblyai/universal-3-6-pro",
            "deepgram/nova-3",
            "elevenlabs/scribe-1",
            "nvidia/parakeet-transcribe",
            "whisper-large-v3",
            "grok-stt-2.0",
            "openai/Transcription-1"
        ).forEach { id ->
            assertThat(SttModelListPolicy.isSttModel(id)).isTrue()
        }
        assertThat(SttModelListPolicy.isSttModel("openai/gpt-4o")).isFalse()
        assertThat(SttModelListPolicy.isSttModel("anthropic/claude-sonnet")).isFalse()
    }

    // ---- selectModels ---------------------------------------------------------

    @Test
    fun `successful transcription query keeps all ids except the batch suffix`() {
        val ids = listOf(
            "assemblyai/universal-3-6-pro",
            "mistralai/voxtral-mini-transcribe-2:batch",
            "fish-audio/transcribe-2-pro:free",
            "openai/gpt-4o"
        )
        assertThat(SttModelListPolicy.selectModels(ids, transcriptionQuerySucceeded = true))
            .containsExactly(
                "assemblyai/universal-3-6-pro",
                "fish-audio/transcribe-2-pro:free",
                "openai/gpt-4o"
            ).inOrder()
    }

    @Test
    fun `generic path filters and falls back to all ids when nothing matches`() {
        val mixed = listOf("whisper-large-v3", "deepgram/nova-3", "gpt-4o")
        assertThat(SttModelListPolicy.selectModels(mixed, transcriptionQuerySucceeded = false))
            .containsExactly("whisper-large-v3", "deepgram/nova-3").inOrder()

        val chatOnly = listOf("gpt-4o", "claude-sonnet")
        assertThat(SttModelListPolicy.selectModels(chatOnly, transcriptionQuerySucceeded = false))
            .containsExactlyElementsIn(chatOnly).inOrder()
    }

    @Test
    fun `generic path drops batch suffix ids before filtering and in the fallback`() {
        val mixed = listOf("whisper-large-v3", "x:batch", "deepgram/nova-3", "gpt-4o")
        assertThat(SttModelListPolicy.selectModels(mixed, transcriptionQuerySucceeded = false))
            .containsExactly("whisper-large-v3", "deepgram/nova-3").inOrder()

        val chatAndBatch = listOf("gpt-4o", "x:batch", "claude-sonnet")
        assertThat(SttModelListPolicy.selectModels(chatAndBatch, transcriptionQuerySucceeded = false))
            .containsExactly("gpt-4o", "claude-sonnet").inOrder()
    }

    @Test
    fun `isSyncUsable drops only the exact case-sensitive batch suffix`() {
        assertThat(SttModelListPolicy.isSyncUsable("mistralai/voxtral:batch")).isFalse()
        assertThat(SttModelListPolicy.isSyncUsable("x:batch-v2")).isTrue()
        assertThat(SttModelListPolicy.isSyncUsable("x:batch:free")).isTrue()
        assertThat(SttModelListPolicy.isSyncUsable("x:BATCH")).isTrue()
        assertThat(SttModelListPolicy.isSyncUsable("fish-audio/transcribe-2-pro:free")).isTrue()
    }

    // ---- request gating + one-shot fallback (no network) ----------------------

    @Test
    fun `openrouter success makes exactly one request with the modality`() {
        val calls = mutableListOf<String?>()
        val attempt = SttModelListPolicy.fetchSttModelList(
            baseUrl = "https://openrouter.ai/api/v1",
            fetch = { modality ->
                calls += modality
                "ok"
            },
            isSuccess = { it == "ok" }
        )
        assertThat(calls).containsExactly("transcription")
        assertThat(attempt.response).isEqualTo("ok")
        assertThat(attempt.transcriptionQuerySucceeded).isTrue()
    }

    @Test
    fun `openrouter non-2xx falls back exactly once without the parameter`() {
        val calls = mutableListOf<String?>()
        val attempt = SttModelListPolicy.fetchSttModelList(
            baseUrl = "https://openrouter.ai/api/v1/",
            fetch = { modality ->
                calls += modality
                if (modality == "transcription") "fail" else "ok"
            },
            isSuccess = { it == "ok" }
        )
        assertThat(calls).containsExactly("transcription", null).inOrder()
        assertThat(attempt.response).isEqualTo("ok")
        assertThat(attempt.transcriptionQuerySucceeded).isFalse()
    }

    @Test
    fun `openrouter double failure returns the fallback response`() {
        val calls = mutableListOf<String?>()
        val attempt = SttModelListPolicy.fetchSttModelList(
            baseUrl = "https://openrouter.ai/api/v1",
            fetch = { modality ->
                calls += modality
                "fail-$modality"
            },
            isSuccess = { false }
        )
        assertThat(calls).containsExactly("transcription", null).inOrder()
        assertThat(attempt.response).isEqualTo("fail-null")
        assertThat(attempt.transcriptionQuerySucceeded).isFalse()
    }

    @Test
    fun `other hosts make one request without the parameter`() {
        val calls = mutableListOf<String?>()
        val attempt = SttModelListPolicy.fetchSttModelList(
            baseUrl = "https://api.groq.com/openai/v1",
            fetch = { modality ->
                calls += modality
                "ok"
            },
            isSuccess = { true }
        )
        assertThat(calls).containsExactly(null as String?)
        assertThat(attempt.transcriptionQuerySucceeded).isFalse()
    }

    // ---- #338: endpoints without a /models route ------------------------------

    @Test
    fun `404 and 405 on a listing are unavailable, every other failure stays a failure`() {
        assertThat(SttModelListPolicy.isListingUnavailable(404)).isTrue()
        assertThat(SttModelListPolicy.isListingUnavailable(405)).isTrue()
        assertThat(SttModelListPolicy.isListingUnavailable(400)).isFalse()
        assertThat(SttModelListPolicy.isListingUnavailable(401)).isFalse()
        assertThat(SttModelListPolicy.isListingUnavailable(403)).isFalse()
        assertThat(SttModelListPolicy.isListingUnavailable(500)).isFalse()
        assertThat(SttModelListPolicy.isListingUnavailable(null)).isFalse()

        assertThat(SttModelListPolicy.classifyFailure<String>(404, ""))
            .isEqualTo(FetchResult.ListingUnavailable(404))
        assertThat(SttModelListPolicy.classifyFailure<String>(405, "nope"))
            .isEqualTo(FetchResult.ListingUnavailable(405))
        assertThat(SttModelListPolicy.classifyFailure<String>(401, "unauthorized"))
            .isEqualTo(FetchResult.Failure("HTTP 401: unauthorized"))
        assertThat(SttModelListPolicy.classifyFailure<String>(403, "forbidden"))
            .isEqualTo(FetchResult.Failure("HTTP 403: forbidden"))
        assertThat(SttModelListPolicy.classifyFailure<String>(500, ""))
            .isEqualTo(FetchResult.Failure("HTTP 500"))
    }

    @Test
    fun `openrouter fallback runs before the final 404 is classified as listing unavailable`() {
        data class FakeResponse(val code: Int)
        val calls = mutableListOf<String?>()
        val attempt = SttModelListPolicy.fetchSttModelList(
            baseUrl = "https://openrouter.ai/api/v1",
            fetch = { modality ->
                calls += modality
                FakeResponse(404)
            },
            isSuccess = { it.code == 200 }
        )
        // Exactly one fallback, then only the FINAL response is classified:
        // a 404 after the fallback means this host has no /models route at all.
        assertThat(calls).containsExactly("transcription", null).inOrder()
        assertThat(SttModelListPolicy.classifyFailure<String>(attempt.response.code, ""))
            .isEqualTo(FetchResult.ListingUnavailable(404))
    }

    // ---- fetch preservation (F1) ----------------------------------------------

    @Test
    fun `typed model name is preserved across a fetch`() {
        assertThat(
            SttModelListPolicy.modelFieldAfterFetch(
                currentText = "my/custom-model",
                defaultModel = "whisper-large-v3",
                models = listOf("whisper-large-v3")
            )
        ).isEqualTo(ModelFieldUpdate.Keep)
        assertThat(
            SttModelListPolicy.modelFieldAfterFetch(
                currentText = "whisper-large-v3",
                defaultModel = "other",
                models = listOf("whisper-large-v3")
            )
        ).isEqualTo(ModelFieldUpdate.Keep)
    }

    @Test
    fun `empty field takes an in-list preset default or stays empty`() {
        assertThat(
            SttModelListPolicy.modelFieldAfterFetch(
                currentText = "",
                defaultModel = "whisper-large-v3",
                models = listOf("whisper-large-v3", "deepgram/nova-3")
            )
        ).isEqualTo(ModelFieldUpdate.SetText("whisper-large-v3"))
        assertThat(
            SttModelListPolicy.modelFieldAfterFetch(
                currentText = "   ",
                defaultModel = "not-in-list",
                models = listOf("whisper-large-v3")
            )
        ).isEqualTo(ModelFieldUpdate.Clear)
        assertThat(
            SttModelListPolicy.modelFieldAfterFetch(
                currentText = "",
                defaultModel = null,
                models = listOf("whisper-large-v3")
            )
        ).isEqualTo(ModelFieldUpdate.Clear)
    }
}
