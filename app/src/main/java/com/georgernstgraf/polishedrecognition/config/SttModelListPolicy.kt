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
 * The client-side STT filter is widened beyond `whisper`/`asr`; on the
 * transcription path there is no STT-token filter (the server already
 * filtered), and the generic path keeps the old fallback-to-all-ids when the
 * filter matches nothing. Since #349 only ids ending in `:batch` are dropped
 * (the four OpenRouter `:batch` transcription ids answer 404 on every
 * synchronous request, #332).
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
     * #349: only ids ending in the exact, case-sensitive suffix `:batch` are
     * unusable synchronously — the four OpenRouter `:batch` transcription ids
     * answer HTTP 404 on every synchronous request (#332).
     */
    fun isSyncUsable(id: String): Boolean = !id.endsWith(":batch")

    /**
     * #349: no STT-token filter on the transcription path; only ids ending in
     * `:batch` are dropped there and in the generic path (the four OpenRouter
     * ids answer sync 404, #332). Every other provider gets the widened client
     * filter and falls back to all usable ids when the filter matches nothing
     * (old behavior).
     */
    fun selectModels(ids: List<String>, transcriptionQuerySucceeded: Boolean): List<String> {
        val usable = ids.filter(::isSyncUsable)
        if (transcriptionQuerySucceeded) return usable
        val filtered = usable.filter(::isSttModel)
        return if (filtered.isNotEmpty()) filtered else usable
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

    /**
     * #338: the outcome of "Validate & Fetch Models" once the final HTTP
     * response exists. [ListingUnavailable] is an endpoint without a `/models`
     * route (HTTP 404/405, e.g. a stock `whisper-server`): the token is not
     * the problem, the app only has to say the list is missing and keep the
     * typed model (#215 F1).
     */
    sealed interface FetchResult<out T> {
        data class Success<T>(val value: T) : FetchResult<T>
        data class ListingUnavailable(val code: Int) : FetchResult<Nothing>
        data class Failure(val detail: String?) : FetchResult<Nothing>
    }

    /** #338: endpoints without a `/models` route answer 404 or 405. */
    fun isListingUnavailable(code: Int?): Boolean = code == 404 || code == 405

    /**
     * #338: classifies a non-successful (or body-less) listing response —
     * 404/405 becomes [FetchResult.ListingUnavailable], every other status
     * stays the existing `HTTP <code>[: detail]` failure. Pure, so the fetch
     * paths and tests share one rule.
     */
    fun <T> classifyFailure(code: Int, detail: String): FetchResult<T> =
        if (isListingUnavailable(code)) {
            FetchResult.ListingUnavailable(code)
        } else {
            FetchResult.Failure(
                if (detail.isNotEmpty()) "HTTP $code: $detail" else "HTTP $code"
            )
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
