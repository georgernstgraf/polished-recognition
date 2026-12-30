package com.georgernstgraf.polishedrecognition.pipeline

import java.util.concurrent.ConcurrentHashMap

/**
 * #350: what is known about ONE endpoint+model pair's working request shape —
 * the `response_format` and whether the provider refuses the prompt.
 *
 * Both dimensions are learned from a confirmed success only (the rung whose
 * request returned a usable 2xx transcript); a failure path never writes.
 */
data class LearnedSttShape(
    val responseFormat: String = SttRequestShape.VERBOSE_JSON,
    val promptRefused: Boolean = false
)

/**
 * #355: what is actually LEARNED for one endpoint+model pair — per dimension
 * only. A `null` field means "unknown" (never learned), so the starting-shape
 * resolution can fall back to the shipped default and then the richest shape
 * (AFK decision 2). [SttLadderKnowledge.learned] keeps its #350 defaults-filled
 * meaning.
 */
data class KnownSttShape(
    val responseFormat: String? = null,
    val promptRefused: Boolean? = null
)

/**
 * #350: the persistence seam for learned STT ladder knowledge — "this
 * `(baseUrl, model)` needs `json` instead of `verbose_json`" and "this
 * `(baseUrl, model)` refuses the prompt".
 *
 * `:core` stays free of Android/SharedPreferences types: the pure-JVM modules
 * and tests use [InMemorySttLadderKnowledge] (the runner's default), and the
 * app passes its `SettingsStore` implementation, which persists the entries in
 * the app-local SharedPreferences file and clears an endpoint's knowledge on a
 * successful model-list refresh. The two `remember*` calls merge per dimension
 * — writing one never clears the other.
 */
interface SttLadderKnowledge {

    /** The learned shape for this endpoint+model pair (defaults when unknown). */
    fun learned(baseUrl: String, model: String): LearnedSttShape

    /**
     * #355: the learned dimensions only — a `null` field means unknown, so
     * the shipped default can fill it. Additive to [learned], which keeps its
     * #350 defaults-filled meaning.
     */
    fun known(baseUrl: String, model: String): KnownSttShape

    /** Has this endpoint+model pair been learned to refuse the prompt? */
    fun promptRefused(baseUrl: String, model: String): Boolean

    /** Records that this endpoint+model pair works with [responseFormat]. */
    fun rememberFormat(baseUrl: String, model: String, responseFormat: String)

    /** Records that this endpoint+model pair refuses the prompt. */
    fun rememberPromptRefused(baseUrl: String, model: String)

    /**
     * #354: replaces BOTH learned dimensions in one write — the endpoint
     * test's confirmed success. Deliberately has no default body: an
     * implementation merging into [rememberFormat]/[rememberPromptRefused]
     * could never clear a stored prompt refusal.
     */
    fun rememberShape(baseUrl: String, model: String, shape: LearnedSttShape)
}

/**
 * Process-local default: thread-safe, survives only as long as the process.
 * Still avoids the extra 400 per fragment/chunk/replay inside a session (and
 * in `:analyzer`), while the app's `SettingsStore` implementation persists
 * across app starts.
 */
class InMemorySttLadderKnowledge : SttLadderKnowledge {

    private val entries = ConcurrentHashMap<String, KnownSttShape>()

    override fun known(baseUrl: String, model: String): KnownSttShape =
        entries[SttLadderPolicy.cacheKey(baseUrl, model)] ?: KnownSttShape()

    override fun learned(baseUrl: String, model: String): LearnedSttShape {
        val shape = known(baseUrl, model)
        return LearnedSttShape(
            responseFormat = shape.responseFormat ?: SttRequestShape.VERBOSE_JSON,
            promptRefused = shape.promptRefused ?: false
        )
    }

    override fun promptRefused(baseUrl: String, model: String): Boolean =
        known(baseUrl, model).promptRefused ?: false

    override fun rememberFormat(baseUrl: String, model: String, responseFormat: String) {
        val key = SttLadderPolicy.cacheKey(baseUrl, model)
        entries.compute(key) { _, old ->
            (old ?: KnownSttShape()).copy(responseFormat = responseFormat)
        }
    }

    override fun rememberPromptRefused(baseUrl: String, model: String) {
        val key = SttLadderPolicy.cacheKey(baseUrl, model)
        entries.compute(key) { _, old ->
            (old ?: KnownSttShape()).copy(promptRefused = true)
        }
    }

    override fun rememberShape(baseUrl: String, model: String, shape: LearnedSttShape) {
        entries[SttLadderPolicy.cacheKey(baseUrl, model)] =
            KnownSttShape(shape.responseFormat, shape.promptRefused)
    }
}
