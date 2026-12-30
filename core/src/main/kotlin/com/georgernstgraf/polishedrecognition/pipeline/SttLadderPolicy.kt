package com.georgernstgraf.polishedrecognition.pipeline

/**
 * #350: the ONE pure decision logic of the STT fallback ladder — no IO, no
 * Android imports, total over every [SttFailure].
 *
 * The #215 follow-up format rung fired only when a 400's error text mentioned
 * `response_format`/`verbose_json`, and the #346 prompt rung was a separate
 * boolean. Since #350 any HTTP 400 classified [SttFailure.TERMINAL] steps the
 * request shape down, independent of the provider's wording: the format rung
 * first (`verbose_json` → `json`, keeping the prompt), then the prompt rung
 * (`prompt = true` → `false`, once the shape is on `json`). Every other
 * failure keeps its #183/#75 path unchanged — AUTH (401/403), BUDGET (400
 * with a quota body classifies as BUDGET), OFFLINE, LOCAL_NETWORK, TRANSIENT
 * (429/500) and PROTOCOL never enter the ladder, nor does a non-400 TERMINAL
 * (413, 410, …).
 *
 * The returned shape is the NEXT attempt's shape; `null` means the ladder is
 * at its bottom rung or this failure is not a ladder trigger.
 */
object SttLadderPolicy {

    /**
     * #355: the ONE starting-shape decision for both dimensions, per dimension
     * in the fixed order learned shape → shipped default → richest shape
     * ([SttRequestShape()]: `verbose_json` with the prompt enabled).
     *
     * An unknown learned dimension (`null` in [KnownSttShape]) falls through
     * to the matching [SttDefaultShape] dimension, then to the richest shape.
     */
    fun startingShape(known: KnownSttShape, shipped: SttDefaultShape?): SttRequestShape {
        val responseFormat = known.responseFormat
            ?: shipped?.responseFormat
            ?: SttRequestShape.VERBOSE_JSON
        val prompt = when {
            known.promptRefused == true -> false
            known.promptRefused == false -> true
            shipped?.promptRefused == true -> false
            else -> true
        }
        return SttRequestShape(responseFormat = responseFormat, prompt = prompt)
    }

    /**
     * #354: the ONE refusal predicate of the ladder — an HTTP 400 classified
     * [SttFailure.TERMINAL]. [next] and the endpoint test orchestrator both
     * ask this function, so there is no second copy of the rule.
     */
    fun isRefusal(httpCode: Int?, failure: SttFailure): Boolean =
        failure == SttFailure.TERMINAL && httpCode == 400

    /**
     * The next shape down the ladder, or `null` when [shape] must not step.
     *
     * Only [isRefusal] (`failure == [SttFailure.TERMINAL] && httpCode == 400`)
     * steps at all. Format rung first: `verbose_json` becomes `json` with the
     * prompt kept (keeps the #346 both-signal precedence). Prompt rung: once
     * the shape already carries `json`, a prompt is dropped. At `json` without
     * a prompt the ladder ends.
     */
    fun next(shape: SttRequestShape, httpCode: Int?, failure: SttFailure): SttRequestShape? {
        if (!isRefusal(httpCode, failure)) return null
        if (shape.responseFormat == SttRequestShape.VERBOSE_JSON) {
            return shape.copy(responseFormat = SttRequestShape.JSON)
        }
        if (shape.prompt) return shape.copy(prompt = false)
        return null
    }

    /**
     * The knowledge-store key for one endpoint+model pair. Trailing slashes are
     * stripped so `…/v1` and `…/v1/` name the same capability; the NUL separator
     * cannot collide with either a URL or a model id.
     */
    fun cacheKey(baseUrl: String, model: String): String =
        "${baseUrl.trimEnd('/')}\u0000$model"
}
