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

    /** Has this endpoint+model pair been learned to refuse the prompt? */
    fun promptRefused(baseUrl: String, model: String): Boolean

    /** Records that this endpoint+model pair works with [responseFormat]. */
    fun rememberFormat(baseUrl: String, model: String, responseFormat: String)

    /** Records that this endpoint+model pair refuses the prompt. */
    fun rememberPromptRefused(baseUrl: String, model: String)
}

/**
 * Process-local default: thread-safe, survives only as long as the process.
 * Still avoids the extra 400 per fragment/chunk/replay inside a session (and
 * in `:analyzer`), while the app's `SettingsStore` implementation persists
 * across app starts.
 */
class InMemorySttLadderKnowledge : SttLadderKnowledge {

    private val entries = ConcurrentHashMap<String, LearnedSttShape>()

    override fun learned(baseUrl: String, model: String): LearnedSttShape =
        entries[SttLadderPolicy.cacheKey(baseUrl, model)] ?: LearnedSttShape()

    override fun promptRefused(baseUrl: String, model: String): Boolean =
        learned(baseUrl, model).promptRefused

    override fun rememberFormat(baseUrl: String, model: String, responseFormat: String) {
        val key = SttLadderPolicy.cacheKey(baseUrl, model)
        entries.compute(key) { _, old ->
            (old ?: LearnedSttShape()).copy(responseFormat = responseFormat)
        }
    }

    override fun rememberPromptRefused(baseUrl: String, model: String) {
        val key = SttLadderPolicy.cacheKey(baseUrl, model)
        entries.compute(key) { _, old ->
            (old ?: LearnedSttShape()).copy(promptRefused = true)
        }
    }
}
