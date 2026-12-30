package com.georgernstgraf.polishedrecognition.ui

import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.pipeline.SttDefaults
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestResult
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * #358: thin read-only mapping of what the app knows about the ACTIVE STT
 * endpoint and model for the Debugging panel (pattern: [AutoSizingReport], no
 * Android types): the learned request shape (#350/#355), the shipped default
 * when the defaults lookup yields one (#355) and the last endpoint test
 * result (#357). One store read each, computes nothing it does not show,
 * writes nothing.
 */
object SttParametersReport {

    /** The last-test label: local date and time to the minute (AFK decision 6). */
    private const val TIME_PATTERN = "yyyy-MM-dd HH:mm"

    data class Report(
        val configured: Boolean,
        val endpoint: String,
        val model: String,
        /** Learned response format, or `null` when never learned. */
        val learnedFormat: String?,
        /** Learned prompt refusal, or `null` when never learned. */
        val learnedPromptRefused: Boolean?,
        /** True when the defaults lookup yielded a shape for this pair. */
        val hasDefault: Boolean,
        val defaultFormat: String?,
        val defaultPromptRefused: Boolean?,
        val testResult: SttEndpointTestResult?
    )

    fun build(
        settings: SettingsStore,
        sttDefaults: SttDefaults = SttDefaults.shipped
    ): Report {
        val provider = settings.sttProvider
            ?: return Report(
                configured = false,
                endpoint = "",
                model = "",
                learnedFormat = null,
                learnedPromptRefused = null,
                hasDefault = false,
                defaultFormat = null,
                defaultPromptRefused = null,
                testResult = null
            )
        val endpoint = SettingsStore.normalizeBaseUrl(provider.baseUrl)
        val model = provider.model
        val known = settings.known(endpoint, model)
        val default = sttDefaults.defaultFor(endpoint, model)
        return Report(
            configured = true,
            endpoint = endpoint,
            model = model,
            learnedFormat = known.responseFormat,
            learnedPromptRefused = known.promptRefused,
            hasDefault = default != null,
            defaultFormat = default?.responseFormat,
            defaultPromptRefused = default?.promptRefused,
            testResult = settings.endpointTestResult(endpoint, model)
        )
    }

    /**
     * #358: the shipped default as the panel shows it — the known dimensions
     * joined with `, ` (for example `verbose_json, prompt accepted`); a
     * default that knows only one dimension shows only that one, `null` when
     * it knows neither.
     */
    fun defaultDisplay(format: String?, promptRefused: Boolean?): String? {
        val parts = listOfNotNull(
            format,
            promptRefused?.let { if (it) "prompt refused" else "prompt accepted" }
        )
        return parts.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    /**
     * #358: the local date and time of a test to the minute (`yyyy-MM-dd
     * HH:mm`), pure and injectable for tests.
     */
    fun timeLabel(testedAtMs: Long, zone: ZoneId, locale: Locale = Locale.ROOT): String =
        DateTimeFormatter.ofPattern(TIME_PATTERN, locale)
            .withZone(zone)
            .format(Instant.ofEpochMilli(testedAtMs))
}
