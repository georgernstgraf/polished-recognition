package com.georgernstgraf.polishedrecognition.ui

import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestOrchestrator
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestOutcome
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestResult
import com.georgernstgraf.polishedrecognition.pipeline.SttFailure
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #357: the pure result text policy of the endpoint test — path wording per
 * rung, the `remembered` rule, failure records (never a path, never
 * `remembered`), the latency/fields/transcript helpers and the guarded
 * failure-name lookup.
 */
class EndpointTestReportTest {

    private fun rung1Cells() = mapOf(
        SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON to SttEndpointTestOutcome.NOT_TESTED,
        SttEndpointTestOrchestrator.CELL_PARAM_PROMPT to SttEndpointTestOutcome.ACCEPTED,
        SttEndpointTestOrchestrator.CELL_FORMAT_OGG to SttEndpointTestOutcome.ACCEPTED
    )

    private fun success(
        cells: Map<String, SttEndpointTestOutcome> = rung1Cells(),
        acceptedFormat: String? = "verbose_json",
        encoding: String? = "ogg",
        responseFields: List<String> = listOf("language", "text"),
        transcript: String? = "hello world",
        latencyMs: Long? = 120L
    ) = SttEndpointTestResult(
        cells = cells,
        acceptedFormat = acceptedFormat,
        encoding = encoding,
        responseFields = responseFields,
        transcript = transcript,
        latencyMs = latencyMs,
        testedAtMs = 1L
    )

    private fun failure(name: String? = "AUTH") = SttEndpointTestResult(
        cells = mapOf(
            SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON to SttEndpointTestOutcome.REFUSED,
            SttEndpointTestOrchestrator.CELL_PARAM_PROMPT to SttEndpointTestOutcome.REFUSED,
            SttEndpointTestOrchestrator.CELL_FORMAT_OGG to SttEndpointTestOutcome.REFUSED
        ),
        testedAtMs = 1L,
        failure = name,
        errorMessage = "HTTP 401: unauthorized"
    )

    @Test
    fun `a clean first-rung success reads verbose_json OK without remembered`() {
        assertThat(EndpointTestReport.path(success())).isEqualTo("verbose_json OK")
    }

    @Test
    fun `a json fallback on rung two carries remembered`() {
        val result = success(
            cells = mapOf(
                SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON to SttEndpointTestOutcome.ACCEPTED,
                SttEndpointTestOrchestrator.CELL_PARAM_PROMPT to SttEndpointTestOutcome.ACCEPTED,
                SttEndpointTestOrchestrator.CELL_FORMAT_OGG to SttEndpointTestOutcome.ACCEPTED
            ),
            acceptedFormat = "json"
        )
        assertThat(EndpointTestReport.path(result))
            .isEqualTo("verbose_json refused, json OK, remembered")
    }

    @Test
    fun `a refused prompt on rung three names both json steps`() {
        val result = success(
            cells = mapOf(
                SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON to SttEndpointTestOutcome.ACCEPTED,
                SttEndpointTestOrchestrator.CELL_PARAM_PROMPT to SttEndpointTestOutcome.REFUSED,
                SttEndpointTestOrchestrator.CELL_FORMAT_OGG to SttEndpointTestOutcome.ACCEPTED
            ),
            acceptedFormat = "json"
        )
        assertThat(EndpointTestReport.path(result)).isEqualTo(
            "verbose_json refused, json with prompt refused, json without prompt OK, remembered"
        )
    }

    @Test
    fun `an OGG refusal with a WAV success appends the encoding clause`() {
        val result = success(
            cells = rung1Cells() + (
                SttEndpointTestOrchestrator.CELL_FORMAT_OGG to SttEndpointTestOutcome.REFUSED
                ),
            encoding = "wav"
        )
        assertThat(EndpointTestReport.path(result))
            .isEqualTo("verbose_json OK, OGG refused, WAV OK, remembered")
    }

    @Test
    fun `a failure record has no path and never carries remembered`() {
        val result = failure()
        assertThat(EndpointTestReport.path(result)).isNull()
        assertThat(EndpointTestReport.failureName(result)).isEqualTo(SttFailure.AUTH)
    }

    @Test
    fun `latency fields and transcript lines render when present`() {
        val result = success()
        assertThat(EndpointTestReport.latency(result)).isEqualTo("120 ms")
        assertThat(EndpointTestReport.fields(result)).isEqualTo("language, text")
        assertThat(EndpointTestReport.transcript(result)).isEqualTo("hello world")
    }

    @Test
    fun `absent values stay null on a failure record`() {
        val result = failure()
        assertThat(EndpointTestReport.latency(result)).isNull()
        assertThat(EndpointTestReport.fields(result)).isNull()
        assertThat(EndpointTestReport.transcript(result)).isNull()
        assertThat(EndpointTestReport.transcript(success(transcript = null))).isNull()
        assertThat(EndpointTestReport.fields(success(responseFields = emptyList()))).isNull()
    }

    @Test
    fun `an unknown failure name reads as null and never throws`() {
        assertThat(EndpointTestReport.failureName(failure(name = "NO_SUCH_CLASS"))).isNull()
        assertThat(EndpointTestReport.failureName(success())).isNull()
    }
}
