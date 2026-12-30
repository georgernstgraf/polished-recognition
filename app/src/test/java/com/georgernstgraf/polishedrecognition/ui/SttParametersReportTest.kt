package com.georgernstgraf.polishedrecognition.ui

import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.georgernstgraf.polishedrecognition.pipeline.LearnedSttShape
import com.georgernstgraf.polishedrecognition.pipeline.SttDefaultShape
import com.georgernstgraf.polishedrecognition.pipeline.SttDefaults
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestOrchestrator
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestOutcome
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestResult
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * #358: the thin read-only report behind the Debugging learned-STT-parameters
 * panel — nothing learned, a learned shape, a partial shape, the shipped
 * default present and absent (including one-dimension defaults), the
 * normalized endpoint, the stored result of the active pair only, the failure
 * record, the time label and the read-only pin.
 */
@RunWith(RobolectricTestRunner::class)
class SttParametersReportTest {

    private lateinit var store: SettingsStore

    private fun prefs() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("polished_recognition_settings", 0)

    @Before
    fun setUp() {
        store = (RuntimeEnvironment.getApplication() as PolishedRecognitionApp).settingsStore
        prefs().edit().clear().commit()
    }

    @After
    fun tearDown() {
        prefs().edit().clear().commit()
    }

    private fun seedProvider(baseUrl: String = "https://a/v1/", model: String = "m") {
        store.sttProvider = SttProviderConfig(
            displayName = "A", baseUrl = baseUrl, apiToken = "t", model = model
        )
    }

    private val testedAtMs = Instant.parse("2026-12-30T09:05:00Z").toEpochMilli()

    private fun successResult(testedAtMs: Long = this.testedAtMs) = SttEndpointTestResult(
        cells = mapOf(
            SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON to SttEndpointTestOutcome.NOT_TESTED,
            SttEndpointTestOrchestrator.CELL_PARAM_PROMPT to SttEndpointTestOutcome.ACCEPTED,
            SttEndpointTestOrchestrator.CELL_FORMAT_OGG to SttEndpointTestOutcome.ACCEPTED
        ),
        acceptedFormat = "verbose_json",
        encoding = "ogg",
        responseFields = listOf("language", "text"),
        transcript = "hello world",
        latencyMs = 120L,
        testedAtMs = testedAtMs
    )

    private fun failureResult(name: String? = "AUTH") = SttEndpointTestResult(
        cells = mapOf(
            SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON to SttEndpointTestOutcome.REFUSED,
            SttEndpointTestOrchestrator.CELL_PARAM_PROMPT to SttEndpointTestOutcome.REFUSED,
            SttEndpointTestOrchestrator.CELL_FORMAT_OGG to SttEndpointTestOutcome.REFUSED
        ),
        testedAtMs = testedAtMs,
        failure = name,
        errorMessage = "HTTP 401: unauthorized"
    )

    @Test
    fun `no provider reports an unconfigured report`() {
        val report = SttParametersReport.build(store, SttDefaults(emptyMap()))
        assertThat(report.configured).isFalse()
        assertThat(report.endpoint).isEmpty()
        assertThat(report.model).isEmpty()
        assertThat(report.learnedFormat).isNull()
        assertThat(report.learnedPromptRefused).isNull()
        assertThat(report.hasDefault).isFalse()
        assertThat(report.defaultFormat).isNull()
        assertThat(report.defaultPromptRefused).isNull()
        assertThat(report.testResult).isNull()
    }

    @Test
    fun `nothing learned has null dimensions and no default or result`() {
        seedProvider()
        val report = SttParametersReport.build(store, SttDefaults(emptyMap()))
        assertThat(report.configured).isTrue()
        assertThat(report.endpoint).isEqualTo("https://a/v1/")
        assertThat(report.model).isEqualTo("m")
        assertThat(report.learnedFormat).isNull()
        assertThat(report.learnedPromptRefused).isNull()
        assertThat(report.hasDefault).isFalse()
        assertThat(report.testResult).isNull()
    }

    @Test
    fun `a learned shape reports the format and the prompt refusal`() {
        seedProvider()
        store.rememberShape("https://a/v1/", "m", LearnedSttShape("json", true))
        val report = SttParametersReport.build(store, SttDefaults(emptyMap()))
        assertThat(report.learnedFormat).isEqualTo("json")
        assertThat(report.learnedPromptRefused).isTrue()
    }

    @Test
    fun `partial learning reports only the learned dimension`() {
        seedProvider(model = "format-only")
        store.rememberFormat("https://a/v1/", "format-only", "json")
        val formatOnly = SttParametersReport.build(store, SttDefaults(emptyMap()))
        assertThat(formatOnly.learnedFormat).isEqualTo("json")
        assertThat(formatOnly.learnedPromptRefused).isNull()

        seedProvider(model = "prompt-only")
        store.rememberPromptRefused("https://a/v1/", "prompt-only")
        val promptOnly = SttParametersReport.build(store, SttDefaults(emptyMap()))
        assertThat(promptOnly.learnedFormat).isNull()
        assertThat(promptOnly.learnedPromptRefused).isTrue()
    }

    @Test
    fun `a synthetic default is reported for the normalized pair`() {
        seedProvider(baseUrl = "https://A.Example/v1", model = "m")
        val defaults = SttDefaults(
            mapOf(
                "https://a.example/v1/" to mapOf(
                    "m" to SttDefaultShape(responseFormat = "json", promptRefused = true)
                )
            )
        )
        val report = SttParametersReport.build(store, defaults)
        assertThat(report.endpoint).isEqualTo("https://a.example/v1/")
        assertThat(report.hasDefault).isTrue()
        assertThat(report.defaultFormat).isEqualTo("json")
        assertThat(report.defaultPromptRefused).isTrue()
        assertThat(SttParametersReport.defaultDisplay("json", true))
            .isEqualTo("json, prompt refused")
    }

    @Test
    fun `a one-dimension default shows only that dimension`() {
        seedProvider()
        val formatOnly = SttDefaults(
            mapOf("https://a/v1/" to mapOf("m" to SttDefaultShape(responseFormat = "verbose_json")))
        )
        val formatReport = SttParametersReport.build(store, formatOnly)
        assertThat(formatReport.hasDefault).isTrue()
        assertThat(formatReport.defaultFormat).isEqualTo("verbose_json")
        assertThat(formatReport.defaultPromptRefused).isNull()
        assertThat(
            SttParametersReport.defaultDisplay(
                formatReport.defaultFormat,
                formatReport.defaultPromptRefused
            )
        ).isEqualTo("verbose_json")

        val promptOnly = SttDefaults(
            mapOf("https://a/v1/" to mapOf("m" to SttDefaultShape(promptRefused = false)))
        )
        val promptReport = SttParametersReport.build(store, promptOnly)
        assertThat(promptReport.hasDefault).isTrue()
        assertThat(promptReport.defaultFormat).isNull()
        assertThat(promptReport.defaultPromptRefused).isFalse()
        assertThat(
            SttParametersReport.defaultDisplay(
                promptReport.defaultFormat,
                promptReport.defaultPromptRefused
            )
        ).isEqualTo("prompt accepted")
        assertThat(SttParametersReport.defaultDisplay(null, null)).isNull()
    }

    @Test
    fun `defaults absent when the lookup yields nothing`() {
        seedProvider()
        assertThat(SttParametersReport.build(store, SttDefaults(emptyMap())).hasDefault).isFalse()
        assertThat(SttParametersReport.build(store, SttDefaults.fromJson(null)).hasDefault).isFalse()
        seedProvider(baseUrl = "https://unknown.example/v1/", model = "m")
        val shippedUnknown = SttParametersReport.build(store)
        assertThat(shippedUnknown.hasDefault).isFalse()
        assertThat(shippedUnknown.defaultFormat).isNull()
        assertThat(shippedUnknown.defaultPromptRefused).isNull()
    }

    @Test
    fun `the shipped defaults yield the known groq default`() {
        seedProvider(baseUrl = "https://api.groq.com/openai/v1/", model = "whisper-large-v3")
        val report = SttParametersReport.build(store)
        assertThat(report.hasDefault).isTrue()
        assertThat(report.defaultFormat).isEqualTo("verbose_json")
        assertThat(report.defaultPromptRefused).isFalse()
        assertThat(
            SttParametersReport.defaultDisplay(report.defaultFormat, report.defaultPromptRefused)
        ).isEqualTo("verbose_json, prompt accepted")
    }

    @Test
    fun `a trailing-slash difference hits the same knowledge default and result`() {
        seedProvider(baseUrl = "https://a/v1", model = "m")
        store.rememberShape("https://a/v1/", "m", LearnedSttShape("json", false))
        store.rememberEndpointTestResult("https://a/v1/", "m", successResult())
        val defaults = SttDefaults(
            mapOf("https://a/v1/" to mapOf("m" to SttDefaultShape("verbose_json", false)))
        )
        val report = SttParametersReport.build(store, defaults)
        assertThat(report.endpoint).isEqualTo("https://a/v1/")
        assertThat(report.learnedFormat).isEqualTo("json")
        assertThat(report.learnedPromptRefused).isFalse()
        assertThat(report.hasDefault).isTrue()
        assertThat(report.testResult).isEqualTo(successResult())
    }

    @Test
    fun `the last test result is returned with its local time label`() {
        seedProvider()
        val result = successResult()
        store.rememberEndpointTestResult("https://a/v1/", "m", result)
        val report = SttParametersReport.build(store, SttDefaults(emptyMap()))
        assertThat(report.testResult).isEqualTo(result)
        assertThat(
            SttParametersReport.timeLabel(testedAtMs, ZoneId.of("Europe/Vienna"), Locale.ROOT)
        ).isEqualTo("2026-12-30 10:05")
        assertThat(
            SttParametersReport.timeLabel(testedAtMs, ZoneId.of("UTC"), Locale.US)
        ).isEqualTo("2026-12-30 09:05")
        assertThat(
            SttParametersReport.timeLabel(testedAtMs, ZoneId.of("UTC"), Locale.GERMANY)
        ).isEqualTo("2026-12-30 09:05")
    }

    @Test
    fun `a failure record is returned as stored`() {
        seedProvider()
        val result = failureResult()
        store.rememberEndpointTestResult("https://a/v1/", "m", result)
        val report = SttParametersReport.build(store, SttDefaults(emptyMap()))
        assertThat(report.testResult).isEqualTo(result)
        assertThat(report.testResult!!.failure).isEqualTo("AUTH")
        assertThat(report.testResult!!.latencyMs).isNull()
    }

    @Test
    fun `a result under another model is not returned`() {
        seedProvider(model = "m")
        store.rememberEndpointTestResult("https://a/v1/", "other", successResult())
        val report = SttParametersReport.build(store, SttDefaults(emptyMap()))
        assertThat(report.testResult).isNull()
    }

    @Test
    fun `building the report writes no preference`() {
        seedProvider()
        store.rememberShape("https://a/v1/", "m", LearnedSttShape("json", true))
        store.rememberEndpointTestResult("https://a/v1/", "m", successResult())
        val before = prefs().all.toMap()
        val report = SttParametersReport.build(store)
        val after = prefs().all.toMap()
        assertThat(report.learnedFormat).isEqualTo("json")
        assertThat(after).isEqualTo(before)
    }
}
