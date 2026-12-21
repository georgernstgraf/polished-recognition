package com.georgernstgraf.polishedrecognition.pipeline

/**
 * #215 (follow-up): pure policy for the STT `response_format` negotiation.
 *
 * The app sends `response_format=verbose_json` by default because Whisper
 * returns `text` AND `language` in one call. Some OpenAI-compatible
 * transcription models reject that value with HTTP 400 — observed on OpenRouter
 * with `meta/muse-voice-transcribe-1.0`:
 *
 * ```
 * HTTP 400
 * The selected model does not support response_format "verbose_json".
 * Use "json" instead.
 * ```
 *
 * The server is the authority (other models on the same endpoint accept
 * `verbose_json`), so there is NO model allowlist, host gate or setting: a
 * 400 whose provider sentence (or, when the body did not parse, the raw error
 * body) names `response_format` or `verbose_json` switches ONCE to `json` for
 * that `(baseUrl, model)` and remembers it ([ResponseFormatKnowledge]).
 *
 * Deliberately narrow: any other 400 — a prompt rejection, an unknown model,
 * an audio problem, an empty/HTML body — keeps its #183/#75 TERMINAL path and
 * never reaches this policy.
 */
object ResponseFormatPolicy {

    /** The default format: returns `text` plus `language`/`language_probability`. */
    const val VERBOSE_JSON = "verbose_json"

    /** The fallback format: returns `text` only (no language fields). */
    const val JSON = "json"

    /**
     * `true` only for HTTP 400 whose provider message (or, when [ProviderError]
     * carried no message, the raw error body) mentions `response_format` or
     * `verbose_json`, case-insensitively. [rawBody] is the value read ONCE from
     * the response through `ProviderError.bodyOf`.
     */
    fun isUnsupportedVerboseJson(
        httpCode: Int?,
        providerError: ProviderError?,
        rawBody: String?
    ): Boolean {
        if (httpCode != 400) return false
        val text = providerError?.message ?: rawBody ?: return false
        val lower = text.lowercase()
        return lower.contains("response_format") || lower.contains("verbose_json")
    }

    /**
     * The knowledge-store key for one endpoint+model pair. Trailing slashes are
     * stripped so `…/v1` and `…/v1/` name the same capability; the NUL separator
     * cannot collide with either a URL or a model id.
     */
    fun cacheKey(baseUrl: String, model: String): String =
        "${baseUrl.trimEnd('/')}\u0000$model"
}
