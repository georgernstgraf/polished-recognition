package com.georgernstgraf.polishedrecognition.pipeline

import com.georgernstgraf.polishedrecognition.api.OpenAiSttApiService
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.google.common.truth.Truth.assertThat
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.Executor

/**
 * #354, acceptance 10: the endpoint test against the REAL `SettingsStore` —
 * the learned shape lands on success (replacing both dimensions in one
 * `rememberShape` write), stays untouched on total failure, and no latency
 * profile sample is fed (`sttProfile(..., "audio/wav" | "audio/ogg")` stay
 * null). Fake local server only.
 */
@RunWith(RobolectricTestRunner::class)
class SttEndpointTestProfileTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: HttpServer
    private lateinit var config: SttProviderConfig
    private lateinit var wavFile: File
    private lateinit var oggFile: File

    @Volatile
    private var respondAccepted: Boolean = true

    private val successBody = """{"text":"hallo welt","language":"en"}"""
    private val failureBody =
        """{"error":{"message":"bad request","type":"invalid_request_error"}}"""

    @Before
    fun setUp() {
        prefs().edit().clear().commit()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/audio/transcriptions") { exchange ->
            exchange.requestBody.readBytes()
            val bytes = (if (respondAccepted) successBody else failureBody).toByteArray()
            val status = if (respondAccepted) 200 else 400
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        config = SttProviderConfig(
            displayName = "Fake",
            baseUrl = "http://127.0.0.1:${server.address.port}/v1/",
            apiToken = "token",
            model = "test-model"
        )
        wavFile = tmp.newFile("probe.wav").apply { writeBytes(SttProbeAudio.wavBytes()) }
        oggFile = tmp.newFile("probe.ogg").apply { writeBytes(SttProbeAudio.oggBytes()) }
    }

    @After
    fun stopServer() = server.stop(0)

    private fun prefs() = RuntimeEnvironment.getApplication()
        .getSharedPreferences(SettingsStore.SETTINGS_PREFS_NAME, 0)

    private fun store() = SettingsStore(RuntimeEnvironment.getApplication(), Executor { it.run() })

    private fun orchestrator(knowledge: SttLadderKnowledge) =
        SttEndpointTestOrchestrator(
            getSttApi = { url ->
                Retrofit.Builder()
                    .baseUrl(url)
                    .addConverterFactory(GsonConverterFactory.create())
                    .build()
                    .create(OpenAiSttApiService::class.java)
            },
            ladderKnowledge = knowledge,
            backoffMs = listOf(1L, 2L),
            sleep = { }
        )

    @Test
    fun `a successful endpoint test writes the learned shape and feeds no latency profile`() =
        runBlocking {
            val store = store()

            val result = orchestrator(store).run(config, wavFile, oggFile)

            assertThat(result.failure).isNull()
            assertThat(result.acceptedFormat).isEqualTo(SttRequestShape.VERBOSE_JSON)
            assertThat(result.encoding).isEqualTo(SttEndpointTestOrchestrator.ENCODING_OGG)
            assertThat(store.learned(config.baseUrl, config.model))
                .isEqualTo(LearnedSttShape(SttRequestShape.VERBOSE_JSON, promptRefused = false))
            assertThat(store.sttProfile(config.baseUrl, config.model, "audio/wav")).isNull()
            assertThat(store.sttProfile(config.baseUrl, config.model, "audio/ogg")).isNull()
        }

    @Test
    fun `a failed endpoint test leaves the learned shape untouched`() = runBlocking {
        respondAccepted = false
        val store = store()
        store.rememberFormat(config.baseUrl, config.model, SttRequestShape.JSON)
        store.rememberPromptRefused(config.baseUrl, config.model)

        val result = orchestrator(store).run(config, wavFile, oggFile)

        assertThat(result.failure).isEqualTo("TERMINAL")
        assertThat(result.cells.values)
            .containsExactly(
                SttEndpointTestOutcome.REFUSED,
                SttEndpointTestOutcome.REFUSED,
                SttEndpointTestOutcome.REFUSED
            )
        assertThat(store.learned(config.baseUrl, config.model))
            .isEqualTo(LearnedSttShape(SttRequestShape.JSON, promptRefused = true))
        assertThat(store.sttProfile(config.baseUrl, config.model, "audio/wav")).isNull()
        assertThat(store.sttProfile(config.baseUrl, config.model, "audio/ogg")).isNull()
    }

    @Test
    fun `a successful endpoint test replaces a pre-existing learned shape in both dimensions`() =
        runBlocking {
            val store = store()
            store.rememberFormat(config.baseUrl, config.model, SttRequestShape.JSON)
            store.rememberPromptRefused(config.baseUrl, config.model)
            var rememberShapeCalls = 0
            val knowledge = object : SttLadderKnowledge {
                override fun learned(baseUrl: String, model: String) =
                    store.learned(baseUrl, model)

                override fun known(baseUrl: String, model: String) =
                    store.known(baseUrl, model)

                override fun promptRefused(baseUrl: String, model: String) =
                    store.promptRefused(baseUrl, model)

                override fun rememberFormat(baseUrl: String, model: String, responseFormat: String) =
                    store.rememberFormat(baseUrl, model, responseFormat)

                override fun rememberPromptRefused(baseUrl: String, model: String) =
                    store.rememberPromptRefused(baseUrl, model)

                override fun rememberShape(baseUrl: String, model: String, shape: LearnedSttShape) {
                    rememberShapeCalls += 1
                    store.rememberShape(baseUrl, model, shape)
                }
            }

            val result = orchestrator(knowledge).run(config, wavFile, oggFile)

            assertThat(result.failure).isNull()
            assertThat(rememberShapeCalls).isEqualTo(1)
            assertThat(store.learned(config.baseUrl, config.model))
                .isEqualTo(LearnedSttShape(SttRequestShape.VERBOSE_JSON, promptRefused = false))
        }
}
