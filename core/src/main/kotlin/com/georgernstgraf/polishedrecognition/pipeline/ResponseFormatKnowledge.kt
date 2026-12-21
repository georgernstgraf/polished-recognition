package com.georgernstgraf.polishedrecognition.pipeline

import java.util.concurrent.ConcurrentHashMap

/**
 * #215 (follow-up): the persistence seam for learned `response_format`
 * capabilities — "this `(baseUrl, model)` needs `json` instead of
 * `verbose_json`".
 *
 * `:core` stays free of Android/SharedPreferences types: the pure-JVM modules
 * and tests use [InMemoryResponseFormatKnowledge] (the runner's default), and
 * the app passes its `SettingsStore` implementation, which persists the
 * entries in the app-local SharedPreferences file and clears an endpoint's
 * knowledge on a successful model-list refresh.
 */
interface ResponseFormatKnowledge {

    /** Has this endpoint+model pair been learned to reject `verbose_json`? */
    fun requiresJson(baseUrl: String, model: String): Boolean

    /** Records that this endpoint+model pair requires `json`. */
    fun rememberJson(baseUrl: String, model: String)
}

/**
 * Process-local default: thread-safe, survives only as long as the process.
 * Still avoids one extra 400 per fragment/chunk/replay inside a session (and
 * in `:analyzer`), while the app's `SettingsStore` implementation persists
 * across app starts.
 */
class InMemoryResponseFormatKnowledge : ResponseFormatKnowledge {

    private val jsonRequired: MutableSet<String> = ConcurrentHashMap.newKeySet()

    override fun requiresJson(baseUrl: String, model: String): Boolean =
        jsonRequired.contains(ResponseFormatPolicy.cacheKey(baseUrl, model))

    override fun rememberJson(baseUrl: String, model: String) {
        jsonRequired.add(ResponseFormatPolicy.cacheKey(baseUrl, model))
    }
}
