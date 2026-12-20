package com.georgernstgraf.polishedrecognition.config

import com.georgernstgraf.polishedrecognition.network.LocalNetworkGate

/**
 * #215: pure policy for the STT model listing ("Validate & Fetch Models").
 *
 * Only OpenRouter provides the transcription catalogue through
 * `GET /models?output_modalities=transcription` (40 models on 2026-12-20,
 * incl. `assemblyai/universal-3-6-pro`); its default `/models` returns the
 * full chat catalogue (~450 models). Every other provider stays on the
 * parameter-less listing — unknown query parameters may be rejected by
 * schema-strict providers (`docs/ai/pitfalls/stt-providers.md`, Groq 400,
 * #224), so the query is GATED to the exact host `openrouter.ai`.
 *
 * The client-side STT filter is widened beyond `whisper`/`asr`; a successful
 * transcription-modality query is taken UNFILTERED (the server already
 * filtered), and the generic path keeps the old fallback-to-all-ids when the
 * filter matches nothing.
 */
object SttModelListPolicy {

    /** The one host whose `/models` endpoint filters by output modality. */
    const val TRANSCRIPTION_HOST = "openrouter.ai"

    private val STT_TOKENS = listOf(
        "whisper",
        "asr",
        "transcribe",
        "transcription",
        "stt",
        "scribe",
        "deepgram",
        "assemblyai"
    )

    /** Host-gated (case-insensitive exact host, never a suffix/substring match). */
    fun wantsTranscriptionModality(baseUrl: String): Boolean =
        LocalNetworkGate.hostOf(baseUrl) == TRANSCRIPTION_HOST

    /** Widened STT-model filter (case-insensitive substring match). */
    fun isSttModel(id: String): Boolean =
        STT_TOKENS.any { id.contains(it, ignoreCase = true) }

    /**
     * A successful transcription-modality query returns the server-filtered
     * list verbatim; every other provider gets the widened client filter and
     * falls back to all ids when the filter matches nothing (old behavior).
     */
    fun selectModels(ids: List<String>, transcriptionQuerySucceeded: Boolean): List<String> {
        if (transcriptionQuerySucceeded) return ids
        val filtered = ids.filter(::isSttModel)
        return if (filtered.isNotEmpty()) filtered else ids
    }

    /** Result of the gated listing; [transcriptionQuerySucceeded] drives [selectModels]. */
    data class FetchAttempt<T>(
        val response: T,
        val transcriptionQuerySucceeded: Boolean
    )

    /**
     * Request choice + one-shot fallback, seam for tests (no network needed):
     *  - non-OpenRouter host: ONE request with `null` (no query parameter);
     *  - OpenRouter: request `"transcription"`; on success done;
     *  - OpenRouter non-2xx: ONE fallback with `null`, then whatever that
     *    returns (the caller turns a failure into the error).
     *
     * [fetch] receives the `output_modalities` value (`null` = omit) and
     * [isSuccess] decides whether a response counts as 2xx with a body.
     */
    fun <T> fetchSttModelList(
        baseUrl: String,
        fetch: (String?) -> T,
        isSuccess: (T) -> Boolean
    ): FetchAttempt<T> {
        if (!wantsTranscriptionModality(baseUrl)) {
            return FetchAttempt(fetch(null), transcriptionQuerySucceeded = false)
        }
        val primary = fetch("transcription")
        if (isSuccess(primary)) return FetchAttempt(primary, transcriptionQuerySucceeded = true)
        return FetchAttempt(fetch(null), transcriptionQuerySucceeded = false)
    }

    /** What the model text field should become after a successful fetch. */
    sealed interface ModelFieldUpdate {
        /** A non-empty typed name is preserved (F1: custom model names survive a re-fetch). */
        data object Keep : ModelFieldUpdate

        /** The field was empty and the preset default is in the fetched list. */
        data class SetText(val text: String) : ModelFieldUpdate

        /** The field was empty and no preset default applies (clear is a no-op on empty). */
        data object Clear : ModelFieldUpdate
    }

    /**
     * #215 (F1): a typed, non-empty model name is NEVER overwritten or
     * cleared by a fetch. The preset default is applied only to an EMPTY
     * field and only when it is part of the fetched list; an empty field
     * stays empty otherwise (a clear of an empty field is a no-op).
     */
    fun modelFieldAfterFetch(
        currentText: String,
        defaultModel: String?,
        models: List<String>
    ): ModelFieldUpdate {
        if (currentText.isNotBlank()) return ModelFieldUpdate.Keep
        if (defaultModel != null && defaultModel in models) {
            return ModelFieldUpdate.SetText(defaultModel)
        }
        return ModelFieldUpdate.Clear
    }
}
