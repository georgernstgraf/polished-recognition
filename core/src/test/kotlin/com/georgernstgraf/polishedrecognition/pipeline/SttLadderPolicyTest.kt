package com.georgernstgraf.polishedrecognition.pipeline

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #350: the decision table of [SttLadderPolicy.next] — pure, wording-
 * independent, format rung before prompt rung, and every non-400/non-
 * TERMINAL failure stays out of the ladder.
 */
class SttLadderPolicyTest {

    private fun next(
        responseFormat: String = SttRequestShape.VERBOSE_JSON,
        prompt: Boolean = true,
        httpCode: Int?,
        failure: SttFailure
    ): SttRequestShape? = SttLadderPolicy.next(
        SttRequestShape(responseFormat = responseFormat, prompt = prompt),
        httpCode,
        failure
    )

    @Test
    fun `verbose_json on a 400 terminal steps to response_format json (with prompt)`() {
        assertThat(next("verbose_json", true, 400, SttFailure.TERMINAL)).isEqualTo(SttRequestShape(SttRequestShape.JSON, true))
    }

    @Test
    fun `verbose_json with prompt on a 401 auth does not step`() {
        assertThat(next("verbose_json", true, 401, SttFailure.AUTH)).isNull()
    }

    @Test
    fun `verbose_json with prompt on a 413 terminal does not step`() {
        assertThat(next("verbose_json", true, 413, SttFailure.TERMINAL)).isNull()
    }

    @Test
    fun `verbose_json with prompt on a 429 transient does not step`() {
        assertThat(next("verbose_json", true, 429, SttFailure.TRANSIENT)).isNull()
    }

    @Test
    fun `verbose_json with prompt on a 500 transient does not step`() {
        assertThat(next("verbose_json", true, 500, SttFailure.TRANSIENT)).isNull()
    }

    @Test
    fun `verbose_json with prompt on an unusable 2xx protocol does not step`() {
        assertThat(next("verbose_json", true, 200, SttFailure.PROTOCOL)).isNull()
    }

    @Test
    fun `verbose_json with prompt on a 400 budget does not step`() {
        assertThat(next("verbose_json", true, 400, SttFailure.BUDGET)).isNull()
    }

    @Test
    fun `verbose_json with prompt on an offline failure does not step`() {
        assertThat(next("verbose_json", true, null, SttFailure.OFFLINE)).isNull()
    }

    @Test
    fun `verbose_json with prompt on a local-network failure does not step`() {
        assertThat(next("verbose_json", true, null, SttFailure.LOCAL_NETWORK)).isNull()
    }

    @Test
    fun `verbose_json on a 400 terminal steps to response_format json (without prompt)`() {
        assertThat(next("verbose_json", false, 400, SttFailure.TERMINAL)).isEqualTo(SttRequestShape(SttRequestShape.JSON, false))
    }

    @Test
    fun `verbose_json without prompt on a 401 auth does not step`() {
        assertThat(next("verbose_json", false, 401, SttFailure.AUTH)).isNull()
    }

    @Test
    fun `verbose_json without prompt on a 413 terminal does not step`() {
        assertThat(next("verbose_json", false, 413, SttFailure.TERMINAL)).isNull()
    }

    @Test
    fun `verbose_json without prompt on a 429 transient does not step`() {
        assertThat(next("verbose_json", false, 429, SttFailure.TRANSIENT)).isNull()
    }

    @Test
    fun `verbose_json without prompt on a 500 transient does not step`() {
        assertThat(next("verbose_json", false, 500, SttFailure.TRANSIENT)).isNull()
    }

    @Test
    fun `verbose_json without prompt on an unusable 2xx protocol does not step`() {
        assertThat(next("verbose_json", false, 200, SttFailure.PROTOCOL)).isNull()
    }

    @Test
    fun `verbose_json without prompt on a 400 budget does not step`() {
        assertThat(next("verbose_json", false, 400, SttFailure.BUDGET)).isNull()
    }

    @Test
    fun `verbose_json without prompt on an offline failure does not step`() {
        assertThat(next("verbose_json", false, null, SttFailure.OFFLINE)).isNull()
    }

    @Test
    fun `verbose_json without prompt on a local-network failure does not step`() {
        assertThat(next("verbose_json", false, null, SttFailure.LOCAL_NETWORK)).isNull()
    }

    @Test
    fun `json on a 400 terminal steps to no prompt`() {
        assertThat(next("json", true, 400, SttFailure.TERMINAL)).isEqualTo(SttRequestShape(SttRequestShape.JSON, false))
    }

    @Test
    fun `json with prompt on a 401 auth does not step`() {
        assertThat(next("json", true, 401, SttFailure.AUTH)).isNull()
    }

    @Test
    fun `json with prompt on a 413 terminal does not step`() {
        assertThat(next("json", true, 413, SttFailure.TERMINAL)).isNull()
    }

    @Test
    fun `json with prompt on a 429 transient does not step`() {
        assertThat(next("json", true, 429, SttFailure.TRANSIENT)).isNull()
    }

    @Test
    fun `json with prompt on a 500 transient does not step`() {
        assertThat(next("json", true, 500, SttFailure.TRANSIENT)).isNull()
    }

    @Test
    fun `json with prompt on an unusable 2xx protocol does not step`() {
        assertThat(next("json", true, 200, SttFailure.PROTOCOL)).isNull()
    }

    @Test
    fun `json with prompt on a 400 budget does not step`() {
        assertThat(next("json", true, 400, SttFailure.BUDGET)).isNull()
    }

    @Test
    fun `json with prompt on an offline failure does not step`() {
        assertThat(next("json", true, null, SttFailure.OFFLINE)).isNull()
    }

    @Test
    fun `json with prompt on a local-network failure does not step`() {
        assertThat(next("json", true, null, SttFailure.LOCAL_NETWORK)).isNull()
    }

    @Test
    fun `json without prompt on a 400 terminal does not step`() {
        assertThat(next("json", false, 400, SttFailure.TERMINAL)).isNull()
    }

    @Test
    fun `json without prompt on a 401 auth does not step`() {
        assertThat(next("json", false, 401, SttFailure.AUTH)).isNull()
    }

    @Test
    fun `json without prompt on a 413 terminal does not step`() {
        assertThat(next("json", false, 413, SttFailure.TERMINAL)).isNull()
    }

    @Test
    fun `json without prompt on a 429 transient does not step`() {
        assertThat(next("json", false, 429, SttFailure.TRANSIENT)).isNull()
    }

    @Test
    fun `json without prompt on a 500 transient does not step`() {
        assertThat(next("json", false, 500, SttFailure.TRANSIENT)).isNull()
    }

    @Test
    fun `json without prompt on an unusable 2xx protocol does not step`() {
        assertThat(next("json", false, 200, SttFailure.PROTOCOL)).isNull()
    }

    @Test
    fun `json without prompt on a 400 budget does not step`() {
        assertThat(next("json", false, 400, SttFailure.BUDGET)).isNull()
    }

    @Test
    fun `json without prompt on an offline failure does not step`() {
        assertThat(next("json", false, null, SttFailure.OFFLINE)).isNull()
    }

    @Test
    fun `json without prompt on a local-network failure does not step`() {
        assertThat(next("json", false, null, SttFailure.LOCAL_NETWORK)).isNull()
    }

    @Test
    fun `verbose_json with prompt on a terminal failure without an http code does not step`() {
        assertThat(next("verbose_json", true, null, SttFailure.TERMINAL)).isNull()
    }

    @Test
    fun `verbose_json without prompt on a terminal failure without an http code does not step`() {
        assertThat(next("verbose_json", false, null, SttFailure.TERMINAL)).isNull()
    }

    @Test
    fun `json with prompt on a terminal failure without an http code does not step`() {
        assertThat(next("json", true, null, SttFailure.TERMINAL)).isNull()
    }

    @Test
    fun `json without prompt on a terminal failure without an http code does not step`() {
        assertThat(next("json", false, null, SttFailure.TERMINAL)).isNull()
    }

    @Test
    fun `cacheKey strips trailing slashes and separates baseUrl from model`() {
        val a = SttLadderPolicy.cacheKey("https://openrouter.ai/api/v1/", "m1")
        assertThat(SttLadderPolicy.cacheKey("https://openrouter.ai/api/v1", "m1")).isEqualTo(a)
        assertThat(SttLadderPolicy.cacheKey("https://openrouter.ai/api/v1/", "m2")).isNotEqualTo(a)
        assertThat(SttLadderPolicy.cacheKey("https://other.example/v1/", "m1")).isNotEqualTo(a)
    }

    // ---- #355: starting shape — learned → shipped default → richest ----------

    @Test
    fun `a learned format overrides the shipped default`() {
        assertThat(
            SttLadderPolicy.startingShape(
                KnownSttShape(responseFormat = SttRequestShape.JSON),
                SttDefaultShape(responseFormat = SttRequestShape.VERBOSE_JSON, promptRefused = false)
            )
        ).isEqualTo(SttRequestShape(SttRequestShape.JSON, true))
    }

    @Test
    fun `the shipped default overrides the richest shape`() {
        assertThat(
            SttLadderPolicy.startingShape(
                KnownSttShape(),
                SttDefaultShape(responseFormat = SttRequestShape.JSON, promptRefused = true)
            )
        ).isEqualTo(SttRequestShape(SttRequestShape.JSON, false))
    }

    @Test
    fun `nothing known and no default leads to the richest shape`() {
        assertThat(SttLadderPolicy.startingShape(KnownSttShape(), null))
            .isEqualTo(SttRequestShape())
        assertThat(SttLadderPolicy.startingShape(KnownSttShape(), SttDefaultShape()))
            .isEqualTo(SttRequestShape())
    }

    @Test
    fun `a learned prompt refusal beats a shipped prompt acceptance`() {
        assertThat(
            SttLadderPolicy.startingShape(
                KnownSttShape(promptRefused = true),
                SttDefaultShape(responseFormat = SttRequestShape.VERBOSE_JSON, promptRefused = false)
            )
        ).isEqualTo(SttRequestShape(SttRequestShape.VERBOSE_JSON, false))
    }

    @Test
    fun `a learned prompt acceptance beats a shipped prompt refusal`() {
        assertThat(
            SttLadderPolicy.startingShape(
                KnownSttShape(promptRefused = false),
                SttDefaultShape(responseFormat = SttRequestShape.VERBOSE_JSON, promptRefused = true)
            )
        ).isEqualTo(SttRequestShape(SttRequestShape.VERBOSE_JSON, true))
    }

    @Test
    fun `a shipped prompt refusal applies when nothing was learned`() {
        assertThat(
            SttLadderPolicy.startingShape(
                KnownSttShape(),
                SttDefaultShape(responseFormat = null, promptRefused = true)
            )
        ).isEqualTo(SttRequestShape(SttRequestShape.VERBOSE_JSON, false))
    }

    // ---- #354: the one refusal predicate --------------------------------------

    @Test
    fun `isRefusal is true only for an HTTP 400 classified TERMINAL`() {
        assertThat(SttLadderPolicy.isRefusal(400, SttFailure.TERMINAL)).isTrue()
        assertThat(SttLadderPolicy.isRefusal(400, SttFailure.BUDGET)).isFalse()
        assertThat(SttLadderPolicy.isRefusal(400, SttFailure.TRANSIENT)).isFalse()
        assertThat(SttLadderPolicy.isRefusal(400, SttFailure.AUTH)).isFalse()
        assertThat(SttLadderPolicy.isRefusal(400, SttFailure.PROTOCOL)).isFalse()
        assertThat(SttLadderPolicy.isRefusal(400, SttFailure.OFFLINE)).isFalse()
        assertThat(SttLadderPolicy.isRefusal(400, SttFailure.LOCAL_NETWORK)).isFalse()
        assertThat(SttLadderPolicy.isRefusal(401, SttFailure.TERMINAL)).isFalse()
        assertThat(SttLadderPolicy.isRefusal(413, SttFailure.TERMINAL)).isFalse()
        assertThat(SttLadderPolicy.isRefusal(null, SttFailure.TERMINAL)).isFalse()
        assertThat(SttLadderPolicy.isRefusal(null, SttFailure.OFFLINE)).isFalse()
    }

    @Test
    fun `partially known dimensions merge with the shipped default per dimension`() {
        assertThat(
            SttLadderPolicy.startingShape(
                KnownSttShape(responseFormat = null, promptRefused = true),
                SttDefaultShape(responseFormat = SttRequestShape.JSON, promptRefused = false)
            )
        ).isEqualTo(SttRequestShape(SttRequestShape.JSON, false))

        assertThat(
            SttLadderPolicy.startingShape(
                KnownSttShape(responseFormat = SttRequestShape.JSON, promptRefused = null),
                SttDefaultShape(responseFormat = SttRequestShape.VERBOSE_JSON, promptRefused = true)
            )
        ).isEqualTo(SttRequestShape(SttRequestShape.JSON, false))
    }
}
