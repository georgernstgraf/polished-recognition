package com.georgernstgraf.polishedrecognition.pipeline

import com.georgernstgraf.polishedrecognition.api.OpenAiSttApiService
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.google.common.truth.Truth.assertThat
import com.google.gson.Gson
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

/**
 * #354: acceptance tests 1–10 of the endpoint test orchestrator, through the
 * app's own request path (real [SttRequestRunner] + real Retrofit against a
 * fake local `HttpServer` on `127.0.0.1:0`; no external network).
 */
class SttEndpointTestOrchestratorTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private lateinit var config: SttProviderConfig
    private lateinit var wavFile: File
    private lateinit var oggFile: File

    private val requests = mutableListOf<SentRequest>()

    @Volatile
    private var responder: (SentRequest) -> FakeResponse = { okResponse() }

    private data class SentRequest(
        val responseFormat: String?,
        val prompt: String?,
        val promptPresent: Boolean,
        val filename: String?,
        val fileContentType: String?
    )

    private data class FakeResponse(val status: Int, val body: String)

    /**
     * This spy never reaches the runner: the orchestrator hands its own runner
     * an own in-memory knowledge, so its `known`/`learned` recording stays
     * empty by construction. The wire assertions are the proof; the spy records
     * the one `rememberShape` write the orchestrator itself performs.
     */
    private class SpyKnowledge(initial: KnownSttShape = KnownSttShape()) : SttLadderKnowledge {
        var state: KnownSttShape = initial
        val knownCalls = mutableListOf<String>()
        val learnedCalls = mutableListOf<String>()
        val writes = mutableListOf<String>()

        override fun learned(baseUrl: String, model: String): LearnedSttShape {
            learnedCalls += "$baseUrl|$model"
            return LearnedSttShape(
                responseFormat = state.responseFormat ?: SttRequestShape.VERBOSE_JSON,
                promptRefused = state.promptRefused ?: false
            )
        }

        override fun known(baseUrl: String, model: String): KnownSttShape {
            knownCalls += "$baseUrl|$model"
            return state
        }

        override fun promptRefused(baseUrl: String, model: String): Boolean =
            state.promptRefused ?: false

        override fun rememberFormat(baseUrl: String, model: String, responseFormat: String) {
            writes += "format:$responseFormat"
            state = state.copy(responseFormat = responseFormat)
        }

        override fun rememberPromptRefused(baseUrl: String, model: String) {
            writes += "prompt"
            state = state.copy(promptRefused = true)
        }

        override fun rememberShape(baseUrl: String, model: String, shape: LearnedSttShape) {
            writes += "shape:${shape.responseFormat}:${shape.promptRefused}"
            state = KnownSttShape(shape.responseFormat, shape.promptRefused)
        }
    }

    @Before
    fun setUp() {
        requests.clear()
        responder = { okResponse() }
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/audio/transcriptions") { exchange ->
            val body = exchange.requestBody.readBytes().toString(Charsets.ISO_8859_1)
            val request = parseRequest(body)
            synchronized(requests) { requests.add(request) }
            val response = responder(request)
            val bytes = response.body.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(response.status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}/v1/"
        config = SttProviderConfig(
            displayName = "Fake",
            baseUrl = baseUrl,
            apiToken = "token",
            model = "test-model"
        )
        wavFile = tmp.newFile("probe.wav").apply { writeBytes(SttProbeAudio.wavBytes()) }
        oggFile = tmp.newFile("probe.ogg").apply { writeBytes(SttProbeAudio.oggBytes()) }
    }

    @After
    fun stopServer() = server.stop(0)

    private fun parseRequest(body: String): SentRequest {
        val filename = Regex("filename=\"([^\"]+)\"").find(body)?.groupValues?.get(1)
        val fileContentType =
            Regex("Content-Type: (audio/(?:ogg|wav))").find(body)?.groupValues?.get(1)
        return SentRequest(
            responseFormat = partValue(body, "response_format"),
            prompt = partValue(body, "prompt"),
            promptPresent = body.contains("name=\"prompt\""),
            filename = filename,
            fileContentType = fileContentType
        )
    }

    private fun partValue(body: String, name: String): String? {
        val marker = "name=\"$name\""
        val index = body.indexOf(marker)
        if (index < 0) return null
        val headerEnd = body.indexOf("\r\n\r\n", index)
        if (headerEnd < 0) return null
        val start = headerEnd + 4
        val lineEnd = body.indexOf("\r\n", start)
        return if (lineEnd < 0) body.substring(start) else body.substring(start, lineEnd)
    }

    private fun okResponse(text: String = "hallo welt", language: String? = "de"): FakeResponse {
        val json = if (language == null) {
            """{"text":"$text"}"""
        } else {
            """{"text":"$text","language":"$language"}"""
        }
        return FakeResponse(200, json)
    }

    private fun errorResponse(
        code: Int = 400,
        message: String = "bad request",
        type: String = "invalid_request_error"
    ): FakeResponse = FakeResponse(code, """{"error":{"message":"$message","type":"$type"}}""")

    private fun orchestrator(
        knowledge: SttLadderKnowledge = SpyKnowledge(),
        nowMs: () -> Long = { System.currentTimeMillis() }
    ): SttEndpointTestOrchestrator = SttEndpointTestOrchestrator(
        getSttApi = { url ->
            Retrofit.Builder()
                .baseUrl(url)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(OpenAiSttApiService::class.java)
        },
        ladderKnowledge = knowledge,
        backoffMs = listOf(1L, 2L),
        sleep = { },
        nowMs = nowMs
    )

    @Test
    fun `everything accepted stops at rung 1 on OGG and learns verbose_json`() = runBlocking {
        val knowledge = SpyKnowledge()
        responder = { okResponse(language = "de") }

        val result = orchestrator(knowledge).run(config, wavFile, oggFile)

        assertThat(requests).hasSize(1)
        val sent = requests.single()
        assertThat(sent.responseFormat).isEqualTo("verbose_json")
        assertThat(sent.prompt).isEqualTo(SttEndpointTestOrchestrator.DEFAULT_PROMPT)
        assertThat(sent.promptPresent).isTrue()
        assertThat(sent.filename).isEqualTo("audio.ogg")
        assertThat(sent.fileContentType).isEqualTo("audio/ogg")

        assertThat(result.cells[SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON])
            .isEqualTo(SttEndpointTestOutcome.NOT_TESTED)
        assertThat(result.cells[SttEndpointTestOrchestrator.CELL_PARAM_PROMPT])
            .isEqualTo(SttEndpointTestOutcome.ACCEPTED)
        assertThat(result.cells[SttEndpointTestOrchestrator.CELL_FORMAT_OGG])
            .isEqualTo(SttEndpointTestOutcome.ACCEPTED)
        assertThat(result.acceptedFormat).isEqualTo("verbose_json")
        assertThat(result.encoding).isEqualTo("ogg")
        assertThat(result.responseFields).containsExactly("language", "text").inOrder()
        assertThat(result.transcript).isEqualTo("hallo welt")
        assertThat(result.latencyMs).isNotNull()
        assertThat(result.testedAtMs).isGreaterThan(0L)
        assertThat(result.failure).isNull()
        assertThat(result.errorMessage).isNull()
        assertThat(knowledge.state)
            .isEqualTo(KnownSttShape(SttRequestShape.VERBOSE_JSON, promptRefused = false))

        // Gson writes the harness wire strings for the outcome enum.
        val json = Gson().toJson(result)
        assertThat(json).contains("\"format_ogg\":\"accepted\"")
        assertThat(json).contains("\"response_format_json\":\"not_tested\"")
    }

    @Test
    fun `json only refuses verbose_json twice and accepts rung 2`() = runBlocking {
        val knowledge = SpyKnowledge()
        responder = { request ->
            if (request.responseFormat == "verbose_json") {
                errorResponse(message = "unknown param 'response_format'")
            } else {
                okResponse(language = null)
            }
        }

        val result = orchestrator(knowledge).run(config, wavFile, oggFile)

        assertThat(requests).hasSize(3)
        assertThat(requests.map { it.responseFormat })
            .containsExactly("verbose_json", "verbose_json", "json").inOrder()
        assertThat(requests.map { it.promptPresent })
            .containsExactly(true, true, true).inOrder()
        assertThat(result.cells[SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON])
            .isEqualTo(SttEndpointTestOutcome.ACCEPTED)
        assertThat(result.cells[SttEndpointTestOrchestrator.CELL_PARAM_PROMPT])
            .isEqualTo(SttEndpointTestOutcome.ACCEPTED)
        assertThat(result.cells[SttEndpointTestOrchestrator.CELL_FORMAT_OGG])
            .isEqualTo(SttEndpointTestOutcome.ACCEPTED)
        assertThat(result.acceptedFormat).isEqualTo("json")
        assertThat(result.responseFields).containsExactly("text")
        assertThat(knowledge.state)
            .isEqualTo(KnownSttShape(SttRequestShape.JSON, promptRefused = false))
    }

    @Test
    fun `a refused prompt walks to rung 3 in 5 requests and learns json plus promptRefused`() =
        runBlocking {
            val knowledge = SpyKnowledge()
            responder = { request ->
                if (request.promptPresent) {
                    errorResponse(message = "unknown param 'prompt'")
                } else {
                    okResponse(language = null)
                }
            }

            val result = orchestrator(knowledge).run(config, wavFile, oggFile)

            assertThat(requests).hasSize(5)
            assertThat(requests.map { it.responseFormat })
                .containsExactly("verbose_json", "verbose_json", "json", "json", "json").inOrder()
            assertThat(requests.map { it.promptPresent })
                .containsExactly(true, true, true, true, false).inOrder()
            assertThat(result.cells[SttEndpointTestOrchestrator.CELL_PARAM_PROMPT])
                .isEqualTo(SttEndpointTestOutcome.REFUSED)
            assertThat(result.cells[SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON])
                .isEqualTo(SttEndpointTestOutcome.ACCEPTED)
            assertThat(result.cells[SttEndpointTestOrchestrator.CELL_FORMAT_OGG])
                .isEqualTo(SttEndpointTestOutcome.ACCEPTED)
            assertThat(result.acceptedFormat).isEqualTo("json")
            assertThat(result.responseFields).containsExactly("text")
            assertThat(knowledge.state)
                .isEqualTo(KnownSttShape(SttRequestShape.JSON, promptRefused = true))
        }

    @Test
    fun `OGG refused and WAV accepted at rung 1 reports all three cells`() = runBlocking {
        val knowledge = SpyKnowledge()
        responder = { request ->
            if (request.fileContentType == "audio/ogg") {
                errorResponse()
            } else {
                okResponse(language = "de")
            }
        }

        val result = orchestrator(knowledge).run(config, wavFile, oggFile)

        assertThat(requests).hasSize(7)
        assertThat(requests.map { it.fileContentType })
            .containsExactly(
                "audio/ogg", "audio/ogg", "audio/ogg", "audio/ogg", "audio/ogg", "audio/ogg",
                "audio/wav"
            ).inOrder()
        assertThat(result.cells[SttEndpointTestOrchestrator.CELL_FORMAT_OGG])
            .isEqualTo(SttEndpointTestOutcome.REFUSED)
        assertThat(result.cells[SttEndpointTestOrchestrator.CELL_PARAM_PROMPT])
            .isEqualTo(SttEndpointTestOutcome.ACCEPTED)
        assertThat(result.cells[SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON])
            .isEqualTo(SttEndpointTestOutcome.NOT_TESTED)
        assertThat(result.encoding).isEqualTo("wav")
        assertThat(result.acceptedFormat).isEqualTo("verbose_json")
        // #354 decision 9: written all the same after a WAV-only success.
        assertThat(knowledge.state)
            .isEqualTo(KnownSttShape(SttRequestShape.VERBOSE_JSON, promptRefused = false))
    }

    @Test
    fun `the OGG walk ends before the WAV fallback on the wire filenames`() = runBlocking {
        responder = { request ->
            if (request.fileContentType == "audio/ogg") {
                errorResponse()
            } else {
                okResponse(language = "de")
            }
        }

        orchestrator().run(config, wavFile, oggFile)

        assertThat(requests.map { it.filename }.take(6))
            .containsExactly("audio.ogg", "audio.ogg", "audio.ogg", "audio.ogg", "audio.ogg", "audio.ogg")
            .inOrder()
        assertThat(requests.last().filename).isEqualTo("audio.wav")
    }

    @Test
    fun `a single spurious 400 is confirmed away and latency comes from the second request`() =
        runBlocking {
            val knowledge = SpyKnowledge()
            val counter = AtomicInteger(0)
            responder = {
                if (counter.getAndIncrement() == 0) {
                    errorResponse(message = "spurious")
                } else {
                    okResponse(language = "de")
                }
            }
            val times = ArrayDeque(listOf(1_000L, 1_500L, 2_000L, 2_500L, 9_000L))
            val result = orchestrator(knowledge, nowMs = { times.removeFirst() })
                .run(config, wavFile, oggFile)

            assertThat(requests).hasSize(2)
            assertThat(result.cells.values).doesNotContain(SttEndpointTestOutcome.REFUSED)
            assertThat(result.cells[SttEndpointTestOrchestrator.CELL_PARAM_PROMPT])
                .isEqualTo(SttEndpointTestOutcome.ACCEPTED)
            assertThat(result.cells[SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON])
                .isEqualTo(SttEndpointTestOutcome.NOT_TESTED)
            assertThat(result.cells[SttEndpointTestOrchestrator.CELL_FORMAT_OGG])
                .isEqualTo(SttEndpointTestOutcome.ACCEPTED)
            assertThat(result.latencyMs).isEqualTo(500L)
            assertThat(result.testedAtMs).isEqualTo(9_000L)
            assertThat(result.responseFields).containsExactly("language", "text").inOrder()
            assertThat(knowledge.state)
                .isEqualTo(KnownSttShape(SttRequestShape.VERBOSE_JSON, promptRefused = false))
        }

    @Test
    fun `total failure sends 12 requests, refuses every cell and leaves knowledge untouched`() =
        runBlocking {
            val knowledge = SpyKnowledge(
                KnownSttShape(SttRequestShape.JSON, promptRefused = true)
            )
            responder = { errorResponse(message = "bad request") }

            val result = orchestrator(knowledge).run(config, wavFile, oggFile)

            assertThat(requests).hasSize(12)
            assertThat(requests.map { it.fileContentType }.take(6))
                .containsExactlyElementsIn(
                    listOf(
                        "audio/ogg", "audio/ogg", "audio/ogg",
                        "audio/ogg", "audio/ogg", "audio/ogg"
                    )
                ).inOrder()
            assertThat(result.cells[SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON])
                .isEqualTo(SttEndpointTestOutcome.REFUSED)
            assertThat(result.cells[SttEndpointTestOrchestrator.CELL_PARAM_PROMPT])
                .isEqualTo(SttEndpointTestOutcome.REFUSED)
            assertThat(result.cells[SttEndpointTestOrchestrator.CELL_FORMAT_OGG])
                .isEqualTo(SttEndpointTestOutcome.REFUSED)
            assertThat(result.failure).isEqualTo("TERMINAL")
            assertThat(result.errorMessage).contains("bad request")
            assertThat(result.acceptedFormat).isNull()
            assertThat(result.encoding).isNull()
            assertThat(result.transcript).isNull()
            assertThat(result.latencyMs).isNull()
            assertThat(result.responseFields).isEmpty()
            assertThat(result.testedAtMs).isGreaterThan(0L)
            assertThat(knowledge.writes).isEmpty()
            assertThat(knowledge.knownCalls).isEmpty()
            assertThat(knowledge.learnedCalls).isEmpty()
            assertThat(knowledge.state)
                .isEqualTo(KnownSttShape(SttRequestShape.JSON, promptRefused = true))
        }

    @Test
    fun `a non-refusal failure aborts after one request with all cells not tested`() =
        runBlocking {
            val knowledge = SpyKnowledge(
                KnownSttShape(SttRequestShape.JSON, promptRefused = true)
            )
            responder = { errorResponse(code = 401, message = "invalid api key") }

            val result = orchestrator(knowledge).run(config, wavFile, oggFile)

            assertThat(requests).hasSize(1)
            assertThat(result.failure).isEqualTo("AUTH")
            assertThat(result.errorMessage).contains("invalid api key")
            assertThat(result.cells[SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON])
                .isEqualTo(SttEndpointTestOutcome.NOT_TESTED)
            assertThat(result.cells[SttEndpointTestOrchestrator.CELL_PARAM_PROMPT])
                .isEqualTo(SttEndpointTestOutcome.NOT_TESTED)
            assertThat(result.cells[SttEndpointTestOrchestrator.CELL_FORMAT_OGG])
                .isEqualTo(SttEndpointTestOutcome.NOT_TESTED)
            assertThat(result.acceptedFormat).isNull()
            assertThat(result.encoding).isNull()
            assertThat(result.transcript).isNull()
            assertThat(result.latencyMs).isNull()
            assertThat(knowledge.writes).isEmpty()
            assertThat(knowledge.state)
                .isEqualTo(KnownSttShape(SttRequestShape.JSON, promptRefused = true))
        }

    @Test
    fun `learned knowledge is ignored at start and never read on the app knowledge`() =
        runBlocking {
            val knowledge = SpyKnowledge(
                KnownSttShape(SttRequestShape.JSON, promptRefused = true)
            )
            responder = { okResponse(language = "de") }

            val result = orchestrator(knowledge).run(config, wavFile, oggFile)

            assertThat(requests).hasSize(1)
            assertThat(requests.single().responseFormat).isEqualTo("verbose_json")
            assertThat(requests.single().promptPresent).isTrue()
            assertThat(result.cells[SttEndpointTestOrchestrator.CELL_PARAM_PROMPT])
                .isEqualTo(SttEndpointTestOutcome.ACCEPTED)
            assertThat(knowledge.knownCalls).isEmpty()
            assertThat(knowledge.learnedCalls).isEmpty()
            assertThat(knowledge.writes).containsExactly("shape:verbose_json:false")
            Unit
        }

    @Test
    fun `a pre-existing learned shape is replaced in both dimensions in one write`() =
        runBlocking {
            val knowledge = SpyKnowledge(
                KnownSttShape(SttRequestShape.JSON, promptRefused = true)
            )
            responder = { okResponse(language = "de") }

            val result = orchestrator(knowledge).run(config, wavFile, oggFile)

            assertThat(result.acceptedFormat).isEqualTo("verbose_json")
            assertThat(knowledge.writes).containsExactly("shape:verbose_json:false")
            assertThat(knowledge.state)
                .isEqualTo(KnownSttShape(SttRequestShape.VERBOSE_JSON, promptRefused = false))
        }

    @Test
    fun `an abort on the WAV fallback keeps format_ogg refused and the other cells not tested`() =
        runBlocking {
            val knowledge = SpyKnowledge(
                KnownSttShape(SttRequestShape.JSON, promptRefused = true)
            )
            responder = { request ->
                if (request.fileContentType == "audio/ogg") {
                    errorResponse()
                } else {
                    errorResponse(code = 401, message = "invalid api key")
                }
            }

            val result = orchestrator(knowledge).run(config, wavFile, oggFile)

            assertThat(requests).hasSize(7)
            assertThat(requests.map { it.fileContentType }.take(6))
                .containsExactly(
                    "audio/ogg", "audio/ogg", "audio/ogg",
                    "audio/ogg", "audio/ogg", "audio/ogg"
                ).inOrder()
            assertThat(requests.last().fileContentType).isEqualTo("audio/wav")
            assertThat(result.cells[SttEndpointTestOrchestrator.CELL_FORMAT_OGG])
                .isEqualTo(SttEndpointTestOutcome.REFUSED)
            assertThat(result.cells[SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON])
                .isEqualTo(SttEndpointTestOutcome.NOT_TESTED)
            assertThat(result.cells[SttEndpointTestOrchestrator.CELL_PARAM_PROMPT])
                .isEqualTo(SttEndpointTestOutcome.NOT_TESTED)
            assertThat(result.failure).isEqualTo("AUTH")
            assertThat(result.errorMessage).contains("invalid api key")
            assertThat(result.acceptedFormat).isNull()
            assertThat(result.encoding).isNull()
            assertThat(result.transcript).isNull()
            assertThat(result.latencyMs).isNull()
            assertThat(knowledge.writes).isEmpty()
            assertThat(knowledge.state)
                .isEqualTo(KnownSttShape(SttRequestShape.JSON, promptRefused = true))
        }

    @Test
    fun `swapped or misnamed probe files are rejected before any request`() = runBlocking {
        val swapped = runCatching { orchestrator().run(config, oggFile, wavFile) }.exceptionOrNull()
        assertThat(swapped).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(swapped!!.message).contains("probeWav")

        val misnamedOgg = runCatching { orchestrator().run(config, wavFile, wavFile) }.exceptionOrNull()
        assertThat(misnamedOgg).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(misnamedOgg!!.message).contains("probeOgg")

        assertThat(requests).isEmpty()
    }
}
