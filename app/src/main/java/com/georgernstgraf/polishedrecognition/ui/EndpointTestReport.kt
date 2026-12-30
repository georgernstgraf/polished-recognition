package com.georgernstgraf.polishedrecognition.ui

import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestOrchestrator
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestOutcome
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestResult
import com.georgernstgraf.polishedrecognition.pipeline.SttFailure

/**
 * #357: pure text policy for the endpoint test result below the "Test STT"
 * button (pattern: [AutoSizingReport], no Android types). The success path
 * line is built from the recorded cells and the accepted format; a failure
 * record never has a path line and never says `remembered`.
 */
object EndpointTestReport {

    /**
     * The working-path line, or `null` for a failure record. The word
     * `remembered` is appended only when the path contains a refusal (AFK
     * decision 3) — a clean `verbose_json OK` stays bare.
     */
    fun path(result: SttEndpointTestResult): String? {
        if (result.failure != null) return null
        val cells = result.cells
        val base = when {
            result.acceptedFormat == "verbose_json" -> "verbose_json OK"
            result.acceptedFormat == "json" &&
                cells[SttEndpointTestOrchestrator.CELL_PARAM_PROMPT] == SttEndpointTestOutcome.REFUSED ->
                "verbose_json refused, json with prompt refused, json without prompt OK"
            result.acceptedFormat == "json" -> "verbose_json refused, json OK"
            else -> return null
        }
        val withEncoding =
            if (cells[SttEndpointTestOrchestrator.CELL_FORMAT_OGG] == SttEndpointTestOutcome.REFUSED) {
                "$base, OGG refused, WAV OK"
            } else {
                base
            }
        return if (withEncoding.contains("refused")) "$withEncoding, remembered" else withEncoding
    }

    /** The classified failure of the record, or `null` on success/an unknown name. */
    fun failureName(result: SttEndpointTestResult): SttFailure? {
        val name = result.failure ?: return null
        return runCatching { SttFailure.valueOf(name) }.getOrNull()
    }

    /** `"<latencyMs> ms"`, or `null` when the record carries no latency. */
    fun latency(result: SttEndpointTestResult): String? =
        result.latencyMs?.let { "$it ms" }

    /** The sorted response fields joined with `, `, or `null` when none came back. */
    fun fields(result: SttEndpointTestResult): String? =
        result.responseFields.takeIf { it.isNotEmpty() }?.joinToString(", ")

    /** The probe transcript, or `null` when the record carries none. */
    fun transcript(result: SttEndpointTestResult): String? = result.transcript
}
