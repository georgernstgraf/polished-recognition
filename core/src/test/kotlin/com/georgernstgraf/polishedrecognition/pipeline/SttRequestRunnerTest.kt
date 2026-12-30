package com.georgernstgraf.polishedrecognition.pipeline

import com.georgernstgraf.polishedrecognition.api.OpenAiSttApiService
import com.georgernstgraf.polishedrecognition.api.dto.SttResponse
import com.georgernstgraf.polishedrecognition.audio.WavWriter
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.Call
import retrofit2.Response
import java.io.File
import java.io.IOException

/**
 * #116: single-request STT execution with retry ×3 (transient-only) and
 * per-attempt completion records in `stt-latency.json`.
 */
class SttRequestRunnerTest {

    private val sttApi = mockk<OpenAiSttApiService>(relaxed = true)

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var logDir: File
    private val delays = mutableListOf<Long>()

    private val config = SttProviderConfig(
        displayName = "LAN",
        baseUrl = "http://10.8.0.16:11437/v1/",
        apiToken = "token",
        model = "large-v3"
    )

    @Before
    fun setUp() {
        logDir = tmp.newFolder("logs")
        delays.clear()
    }

    private fun runner(
        ladderKnowledge: SttLadderKnowledge = InMemorySttLadderKnowledge(),
        nowMs: () -> Long = { System.currentTimeMillis() },
        sttDefaults: SttDefaults = SttDefaults.shipped
    ): SttRequestRunner =
        SttRequestRunner(
            getSttApi = { sttApi },
            logger = RotatingJsonLogger(logDir),
            backoffMs = listOf(1L, 2L),
            sleep = { delays.add(it) },
            ladderKnowledge = ladderKnowledge,
            nowMs = nowMs,
            sttDefaults = sttDefaults
        )

    /** #355: a one-entry shipped-defaults lookup for this test's config pair. */
    private fun defaultsFor(
        responseFormat: String? = null,
        promptRefused: Boolean? = null
    ): SttDefaults = SttDefaults(
        mapOf(
            config.baseUrl to mapOf(
                config.model to SttDefaultShape(
                    responseFormat = responseFormat,
                    promptRefused = promptRefused
                )
            )
        )
    )

    private fun runnerOnline(online: () -> Boolean): SttRequestRunner =
        SttRequestRunner(
            getSttApi = { sttApi },
            logger = RotatingJsonLogger(logDir),
            backoffMs = listOf(1L, 2L),
            sleep = { delays.add(it) },
            isOnline = { online() }
        )

    private fun failureOf(result: Result<SttRequestRunner.RunResult>): SttRequestRunner.SttRequestException =
        result.exceptionOrNull() as SttRequestRunner.SttRequestException

    /** #354: records every knowledge interaction (reads through `known`/`learned`, writes). */
    private class RecordingKnowledge(
        initial: KnownSttShape = KnownSttShape()
    ) : SttLadderKnowledge {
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

    private fun mockStt(response: Response<SttResponse>) {
        val call = mockk<Call<SttResponse>>()
        every { call.execute() } returns response
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } returns call
    }

    private fun mockSttMany(vararg responses: Response<SttResponse>) {
        val call = mockk<Call<SttResponse>>()
        every { call.execute() } returnsMany responses.toList()
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } returns call
    }

    private fun success(text: String = "hallo welt") =
        Response.success(SttResponse(text = text, language = "de"))

    private fun httpError(code: Int) =
        Response.error<SttResponse>(code, "error".toResponseBody())

    /** 16-bit mono @ 16 kHz: 16000 data bytes = 500 ms (WavWriter layout). */
    private fun wavFile(name: String = "fragment.wav"): File =
        tmp.newFile(name).apply { writeBytes(WavWriter.write(ByteArray(16_000), sampleRate = 16_000)) }

    private fun readLog(baseName: String): Map<*, *> =
        com.google.gson.Gson().fromJson(File(logDir, "$baseName.json").readText(), Map::class.java)

    @Test
    fun `success on first attempt logs upload and completion with duration`() = kotlinx.coroutines.runBlocking {
        mockStt(success())
        val wav = wavFile()

        val result = runner().run(wav, config, chunk = 1, chunkCount = 1)

        assertThat(result.isSuccess).isTrue()
        assertThat(result.getOrThrow().response.text).isEqualTo("hallo welt")

        val upload = readLog("stt-upload")
        assertThat(upload["chunk"]).isEqualTo(1.0)
        assertThat(upload["file"]).isEqualTo("fragment.wav")
        assertThat(upload["mediaType"]).isEqualTo("audio/wav")
        assertThat(upload["model"]).isEqualTo("large-v3")
        assertThat(upload["baseUrl"]).isEqualTo("http://10.8.0.16:11437/v1/")
        // legacy upload entries carry no completion fields
        assertThat(upload.containsKey("durationMs")).isFalse()
        assertThat(upload.containsKey("httpCode")).isFalse()

        val completion = readLog("stt-latency")
        assertThat(completion["event"]).isEqualTo("complete")
        assertThat((completion["durationMs"] as Double).toLong()).isEqualTo(500L)
        assertThat((completion["httpCode"] as Double).toInt()).isEqualTo(200)
        assertThat((completion["attempt"] as Double).toInt()).isEqualTo(1)
        assertThat(completion["elapsedMs"] as Double).isAtLeast(0.0)
        assertThat(completion["error"]).isNull()
    }

    @Test
    fun `ogg duration is parsed from the last page granule`() = kotlinx.coroutines.runBlocking {
        mockStt(success())
        val ogg = tmp.newFile("fragment.ogg")
        ogg.writeBytes(singlePageOgg(granulePosition = 336_000)) // 7 s

        val result = runner().run(ogg, config)

        assertThat(result.isSuccess).isTrue()
        assertThat((readLog("stt-latency")["durationMs"] as Double).toLong()).isEqualTo(7_000L)
    }

    @Test
    fun `transient HTTP 500 retries and succeeds`() = kotlinx.coroutines.runBlocking {
        mockSttMany(httpError(500), success("second try"))

        val result = runner().run(wavFile(), config)

        assertThat(result.isSuccess).isTrue()
        assertThat(result.getOrThrow().response.text).isEqualTo("second try")
        assertThat(delays).containsExactly(1L).inOrder()
        // attempt 1 (500) rotated into _1, attempt 2 (200) is current
        assertThat((readLog("stt-latency")["attempt"] as Double).toInt()).isEqualTo(2)
        assertThat((readLog("stt-latency")["httpCode"] as Double).toInt()).isEqualTo(200)
        assertThat((readLog("stt-latency_1")["httpCode"] as Double).toInt()).isEqualTo(500)
    }

    @Test
    fun `HTTP 429 is transient and retries`() = kotlinx.coroutines.runBlocking {
        mockSttMany(httpError(429), success())

        val result = runner().run(wavFile(), config)

        assertThat(result.isSuccess).isTrue()
        assertThat(delays).containsExactly(1L).inOrder()
    }

    @Test
    fun `HTTP 400 walks the ladder without backoff and fails at the bottom rung`() =
        kotlinx.coroutines.runBlocking {
            // #350: any 400 classified TERMINAL steps the ladder down
            // (verbose_json → json) without a sleep; at the bottom rung the
            // failure is TERMINAL with exactly one attempt (no backoff retry).
            mockSttMany(httpError(400), httpError(400))

            val result = runner().run(wavFile(), config)

            assertThat(result.isFailure).isTrue()
            assertThat(result.exceptionOrNull()!!.message).isEqualTo("HTTP 400")
            assertThat((result.exceptionOrNull() as SttRequestRunner.SttRequestException).httpCode).isEqualTo(400)
            assertThat(delays).isEmpty()
            assertThat((readLog("stt-latency")["attempt"] as Double).toInt()).isEqualTo(2)
            verify(exactly = 2) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
        }

    @Test
    fun `persistent HTTP 500 fails after three attempts with backoff`() = kotlinx.coroutines.runBlocking {
        mockStt(httpError(500))

        val result = runner().run(wavFile(), config)

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()!!.message).isEqualTo("HTTP 500")
        assertThat(delays).containsExactly(1L, 2L).inOrder()
    }

    @Test
    fun `IOException is transient and fails after three attempts`() = kotlinx.coroutines.runBlocking {
        val call = mockk<Call<SttResponse>>()
        every { call.execute() } throws IOException("read timeout")
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } returns call

        val result = runner().run(wavFile(), config)

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()!!.message).isEqualTo("read timeout")
        assertThat(delays).containsExactly(1L, 2L).inOrder()
        val completion = readLog("stt-latency")
        assertThat(completion["httpCode"]).isNull()
        assertThat(completion["error"]).isEqualTo("IOException")
    }

    /** Minimal structurally valid Ogg page (see AudioDurationTest). */    private fun singlePageOgg(granulePosition: Long): ByteArray {
        val page = ByteArray(28)
        page[0] = 'O'.code.toByte()
        page[1] = 'g'.code.toByte()
        page[2] = 'g'.code.toByte()
        page[3] = 'S'.code.toByte()
        page[4] = 0
        for (i in 0 until 8) page[6 + i] = ((granulePosition shr (8 * i)) and 0xFF).toByte()
        page[26] = 1
        page[27] = 0
        return page
    }

    // ---- #117: prompt carry-over + evidence suppression --------------------

    private fun stubWithPromptSlot(): io.mockk.CapturingSlot<okhttp3.RequestBody?> {
        val promptSlot = slot<okhttp3.RequestBody?>()
        val call = mockk<Call<SttResponse>>()
        every { call.execute() } returns success()
        every {
            sttApi.transcribeAudioSync(any(), any(), any(), any(), captureNullable(promptSlot))
        } returns call
        return promptSlot
    }

    @Test
    fun `prompt is forwarded as the prompt multipart part`() = kotlinx.coroutines.runBlocking {
        val promptSlot = stubWithPromptSlot()

        val result = runner().run(wavFile(), config, chunk = 1, prompt = "context tail")

        assertThat(result.isSuccess).isTrue()
        val buffer = okio.Buffer()
        promptSlot.captured!!.writeTo(buffer)
        assertThat(buffer.readUtf8()).isEqualTo("context tail")
        // prompt marker in the completion record (#117) keeps the Phase 2
        // t(S) fit unpolluted by prompt-induced latency
        assertThat((readLog("stt-latency")["promptChars"] as Double).toInt()).isEqualTo(12)
    }

    @Test
    fun `no prompt means the prompt part is omitted`() = kotlinx.coroutines.runBlocking {
        val promptSlot = stubWithPromptSlot()

        val result = runner().run(wavFile(), config, chunk = 1)

        assertThat(result.isSuccess).isTrue()
        assertThat(promptSlot.captured).isNull()
        assertThat(readLog("stt-latency").containsKey("promptChars")).isFalse()
    }

    // ---- #184 → #224: fragment identity is LOCAL, never on the wire --------

    /**
     * #224: the Retrofit interface has no `extraFields` part anymore — the
     * compiled five-argument signature IS the "no identity fields on the
     * wire" guarantee. What these tests pin at runtime is the local side:
     * the identity the runner receives reaches the log records intact.
     */

    @Test
    fun `a fragment request records its identity in the local upload log`() = kotlinx.coroutines.runBlocking {
        mockStt(success())

        val result = runner().run(
            wavFile(),
            config,
            chunk = 8,
            sessionId = "20260101-1200-aaaaaaaa",
            fragmentIndex = 7
        )

        assertThat(result.isSuccess).isTrue()
        val upload = readLog("stt-upload")
        assertThat(upload["sessionId"]).isEqualTo("20260101-1200-aaaaaaaa")
        assertThat(upload["fragmentIndex"]).isEqualTo(7.0)
    }

    @Test
    fun `a retry repeats the same local identity and bumps the attempt`() = kotlinx.coroutines.runBlocking {
        mockSttMany(httpError(500), httpError(429), success())

        runner().run(
            wavFile(),
            config,
            sessionId = "20260101-1200-bbbbbbbb",
            fragmentIndex = 2
        )

        // one pre-send upload record, identity intact across all three attempts
        assertThat(readLog("stt-upload")["sessionId"]).isEqualTo("20260101-1200-bbbbbbbb")
        assertThat(readLog("stt-upload")["fragmentIndex"]).isEqualTo(2.0)
        // the completion records count the attempts 1 → 2 → 3
        assertThat((readLog("stt-latency")["attempt"] as Double).toInt()).isEqualTo(3)
        assertThat((readLog("stt-latency_1")["attempt"] as Double).toInt()).isEqualTo(2)
        assertThat((readLog("stt-latency_2")["attempt"] as Double).toInt()).isEqualTo(1)
    }

    @Test
    fun `without a session identity the upload log carries none`() = kotlinx.coroutines.runBlocking {
        mockStt(success())

        val result = runner().run(wavFile(), config, chunk = 1, chunkCount = 2)

        assertThat(result.isSuccess).isTrue()
        // the pre-send record stays byte-shape-identical (Gson omits nulls)
        assertThat(readLog("stt-upload").containsKey("sessionId")).isFalse()
    }

    // ---- #183: failure classification -------------------------------------

    /** An HTTP failure WITH headers, so `Retry-After` can be exercised. */
    private fun httpError(code: Int, retryAfter: String? = null): Response<SttResponse> {
        val body = "error".toResponseBody()
        val raw = okhttp3.Response.Builder()
            .request(okhttp3.Request.Builder().url("http://localhost/v1/audio/transcriptions").build())
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(code)
            .message("error")
            .apply { if (retryAfter != null) header("Retry-After", retryAfter) }
            .body(body)
            .build()
        return Response.error(body, raw)
    }

    private fun runnerWithCaps(
        totalWaitMs: Long,
        retryWaitMs: Long = 10_000L,
        backoff: List<Long> = listOf(1L, 2L)
    ): SttRequestRunner =
        SttRequestRunner(
            getSttApi = { sttApi },
            logger = RotatingJsonLogger(logDir),
            backoffMs = backoff,
            sleep = { delays.add(it) },
            maxRetryWaitMs = retryWaitMs,
            maxTotalWaitMs = totalWaitMs
        )

    /** A 2xx body as a real server sends it: the transcript key is absent. */
    private fun envelopeWithoutText(): SttResponse =
        com.google.gson.Gson().fromJson("""{"error":"bad gateway"}""", SttResponse::class.java)

    @Test
    fun `401 fails immediately with the auth class`() = kotlinx.coroutines.runBlocking {
        mockStt(httpError(401))

        val result = runner().run(wavFile(), config)

        assertThat(result.isFailure).isTrue()
        assertThat(failureOf(result).httpCode).isEqualTo(401)
        assertThat(failureOf(result).failure).isEqualTo(SttFailure.AUTH)
        assertThat(delays).isEmpty()
        verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `403 is auth too`() = kotlinx.coroutines.runBlocking {
        mockStt(httpError(403))

        val result = runner().run(wavFile(), config)

        assertThat(failureOf(result).failure).isEqualTo(SttFailure.AUTH)
        assertThat(delays).isEmpty()
    }

    @Test
    fun `retry-after is honoured over the configured backoff`() = kotlinx.coroutines.runBlocking {
        mockSttMany(httpError(429, retryAfter = "3"), success())

        val result = runner().run(wavFile(), config)

        assertThat(result.isSuccess).isTrue()
        assertThat(delays).containsExactly(3_000L).inOrder()
        assertThat((readLog("stt-latency_1")["retryAfterMs"] as Double).toLong()).isEqualTo(3_000L)
    }

    @Test
    fun `a retry-after above the per-wait cap stops instead of waiting less`() =
        kotlinx.coroutines.runBlocking {
            mockSttMany(httpError(429, retryAfter = "60"), success())

            // cap 2 s: the server asks for 60 s. Retrying after 2 s would be a
            // violation of the very advice we asked for, so the request fails.
            val result = runnerWithCaps(totalWaitMs = 20_000L, retryWaitMs = 2_000L)
                .run(wavFile(), config)

            assertThat(result.isFailure).isTrue()
            assertThat(failureOf(result).message).contains("Retry-After 60s")
            assertThat(delays).isEmpty()
            verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
        }

    @Test
    fun `a wait that exceeds the total budget stops instead of stalling`() =
        kotlinx.coroutines.runBlocking {
            mockSttMany(httpError(500), success())

            // the production 1 s backoff no longer fits the request's budget
            val result = runnerWithCaps(totalWaitMs = 500L, backoff = listOf(1_000L, 2_000L))
                .run(wavFile(), config)

            assertThat(result.isFailure).isTrue()
            assertThat(delays).isEmpty()
            verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
        }

    @Test
    fun `a 2xx without a transcript is a protocol failure with exactly one request`() =
        kotlinx.coroutines.runBlocking {
            // #75: PROTOCOL dropped from two attempts to ONE — the class has
            // never occurred in the device logs, and the manual Retry STT
            // covers a one-off glitch.
            mockSttMany(Response.success(envelopeWithoutText()), success("should not be asked"))

            val result = runner().run(wavFile(), config)

            assertThat(result.isFailure).isTrue()
            assertThat(failureOf(result).failure).isEqualTo(SttFailure.PROTOCOL)
            assertThat(failureOf(result).message).isEqualTo("HTTP 200 (unusable response body)")
            assertThat(delays).isEmpty()
            assertThat((readLog("stt-latency")["error"] as String)).isEqualTo("unusableEnvelope")
            verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
        }

    @Test
    fun `an empty transcript is a legitimate silent fragment, not a protocol failure`() =
        kotlinx.coroutines.runBlocking {
            mockStt(success(""))

            val result = runner().run(wavFile(), config)

            assertThat(result.isSuccess).isTrue()
            assertThat(result.getOrThrow().response.text).isEmpty()
            verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
        }

    @Test
    fun `an undecodable body is protocol with exactly one request`() = kotlinx.coroutines.runBlocking {
        val call = mockk<Call<SttResponse>>()
        every { call.execute() } throws com.google.gson.JsonSyntaxException("Expected BEGIN_OBJECT")
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } returns call

        val result = runner().run(wavFile(), config)

        assertThat(result.isFailure).isTrue()
        assertThat(failureOf(result).failure).isEqualTo(SttFailure.PROTOCOL)
        verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
    }

    // ---- #75: the provider's own refusal ----------------------------------

    /** The body the device actually produced (LiteLLM spend cap, OPO logs). */
    private val budgetBody =
        """{"error":{"message":"ExceededBudget: User=grafg over budget. Spend=5.00060467499998, Budget=5.0","type":"budget_exceeded","code":"429"}}"""

    private val rateLimitBody =
        """{"error":{"message":"Rate limit reached for requests","type":"rate_limit_exceeded","code":"429"}}"""

    /**
     * An HTTP failure with a real body (and optional headers) to parse. Named
     * apart from [httpError] on purpose: a 2-arg call would otherwise resolve
     * to the `retryAfter` overload and silently skip the body.
     */
    private fun errorWithBody(
        code: Int,
        body: String,
        headers: Map<String, String> = emptyMap()
    ): Response<SttResponse> {
        val responseBody = body.toResponseBody("application/json".toMediaTypeOrNull())
        val raw = okhttp3.Response.Builder()
            .request(okhttp3.Request.Builder().url("http://localhost/v1/audio/transcriptions").build())
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(code)
            .message("error")
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .body(responseBody)
            .build()
        return Response.error(responseBody, raw)
    }

    @Test
    fun `a budget refusal makes exactly one request and carries the provider's sentence`() =
        kotlinx.coroutines.runBlocking {
            mockStt(errorWithBody(429, budgetBody))

            val result = runner().run(wavFile(), config)

            assertThat(result.isFailure).isTrue()
            val failure = failureOf(result)
            // the #183 matrix alone would call a 429 TRANSIENT and spend three
            // attempts against a wall that cannot clear
            assertThat(failure.failure).isEqualTo(SttFailure.BUDGET)
            assertThat(failure.httpCode).isEqualTo(429)
            // the user sees the provider's own line, after what the app did
            assertThat(failure.message).isEqualTo(
                "HTTP 429 — ExceededBudget: User=grafg over budget. " +
                    "Spend=5.00060467499998, Budget=5.0"
            )
            assertThat(failure.providerError!!.type).isEqualTo("budget_exceeded")
            assertThat(delays).isEmpty()
            verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
        }

    @Test
    fun `a rate_limit_exceeded body keeps the transient retries`() = kotlinx.coroutines.runBlocking {
        mockSttMany(errorWithBody(429, rateLimitBody), success("second try"))

        val result = runner().run(wavFile(), config)

        // one minute later the same request may work — this is not a spend cap
        assertThat(result.isSuccess).isTrue()
        assertThat(delays).containsExactly(1L).inOrder()
        verify(exactly = 2) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `an unparseable 429 body keeps the transient retries`() = kotlinx.coroutines.runBlocking {
        // an nginx HTML page says nothing about a budget
        mockSttMany(errorWithBody(429, "<html><body>429 Too Many Requests</body></html>"), success())
        assertThat(runner().run(wavFile(), config).isSuccess).isTrue()

        delays.clear()
        // ... and neither does an empty body
        mockSttMany(errorWithBody(429, ""), success())
        assertThat(runner().run(wavFile("empty-body.wav"), config).isSuccess).isTrue()
        assertThat(delays).isNotEmpty()
    }

    @Test
    fun `attempts per failure class are the #75 contract`() {
        val runner = runner()

        assertThat(runner.attemptsFor(SttFailure.BUDGET)).isEqualTo(1)
        assertThat(runner.attemptsFor(SttFailure.PROTOCOL)).isEqualTo(1)
        assertThat(runner.attemptsFor(SttFailure.AUTH)).isEqualTo(1)
        assertThat(runner.attemptsFor(SttFailure.TERMINAL)).isEqualTo(1)
        assertThat(runner.attemptsFor(SttFailure.TRANSIENT))
            .isEqualTo(SttRequestRunner.MAX_ATTEMPTS)
    }

    @Test
    fun `a transient failure still uses all three attempts`() = kotlinx.coroutines.runBlocking {
        mockStt(errorWithBody(503, "upstream unavailable"))

        val result = runner().run(wavFile(), config)

        assertThat(result.isFailure).isTrue()
        assertThat(failureOf(result).failure).isEqualTo(SttFailure.TRANSIENT)
        verify(exactly = 3) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `the completion record carries the limits block and the parsed refusal`() =
        kotlinx.coroutines.runBlocking {
            mockStt(
                errorWithBody(
                    429,
                    budgetBody,
                    mapOf(
                        "x-ratelimit-remaining-requests" to "0",
                        "Retry-After" to "30",
                        "X-Request-Id" to "not-a-limit"
                    )
                )
            )

            runner().run(wavFile(), config)

            val record = readLog("stt-latency")
            val headers = record["headers"] as Map<*, *>
            // limits only, names lowercased — an unrelated header is no evidence
            assertThat(headers.keys).containsExactly("x-ratelimit-remaining-requests", "retry-after")
            assertThat(headers["x-ratelimit-remaining-requests"]).isEqualTo("0")
            assertThat(headers["retry-after"]).isEqualTo("30")

            val providerError = record["providerError"] as Map<*, *>
            assertThat(providerError["type"]).isEqualTo("budget_exceeded")
            assertThat(providerError["message"] as String).startsWith("ExceededBudget:")
        }

    @Test
    fun `a record without limits omits both fields`() = kotlinx.coroutines.runBlocking {
        mockStt(success())

        runner().run(wavFile(), config)

        val record = readLog("stt-latency")
        // pre-#75 records keep their exact shape (Gson omits nulls)
        assertThat(record.containsKey("headers")).isFalse()
        assertThat(record.containsKey("providerError")).isFalse()
    }

    @Test
    fun `the success path logs the limits too`() = kotlinx.coroutines.runBlocking {
        // a 200 still carries the gateway's budget state — that is what makes
        // a "how much was left at 14:12" question answerable afterwards
        val raw = okhttp3.Response.Builder()
            .request(okhttp3.Request.Builder().url("http://localhost/v1/audio/transcriptions").build())
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("x-ratelimit-remaining-tokens", "42")
            .body("{}".toResponseBody("application/json".toMediaTypeOrNull()))
            .build()
        mockStt(Response.success(success().body()!!, raw.headers))

        val result = runner().run(wavFile(), config)

        assertThat(result.isSuccess).isTrue()
        val headers = readLog("stt-latency")["headers"] as Map<*, *>
        assertThat(headers["x-ratelimit-remaining-tokens"]).isEqualTo("42")
    }

    @Test
    fun `the failure carries the limits block for the bundle`() = kotlinx.coroutines.runBlocking {
        mockStt(errorWithBody(429, budgetBody, mapOf("x-ratelimit-remaining-requests" to "0")))

        val block = failureOf(runner().run(wavFile(), config)).rateLimitBlock()!!

        assertThat(block["httpCode"]).isEqualTo(429)
        assertThat(block["type"]).isEqualTo("budget_exceeded")
        assertThat(block["message"] as String).startsWith("ExceededBudget:")
        assertThat((block["headers"] as Map<*, *>)["x-ratelimit-remaining-requests"]).isEqualTo("0")

        // a transport failure has neither body nor headers — nothing to record
        val call = mockk<Call<SttResponse>>()
        every { call.execute() } throws IOException("read timeout")
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } returns call
        assertThat(failureOf(runner().run(wavFile("timeout.wav"), config)).rateLimitBlock()).isNull()
    }

    // ---- #186: the network gate -------------------------------------------

    @Test
    fun `a closed gate fails as OFFLINE without a request and without evidence`() =
        kotlinx.coroutines.runBlocking {
            mockStt(success())

            val result = runnerOnline { false }.run(wavFile(), config, chunk = 1, chunkCount = 1)

            // no attempt at all — not even the pre-send record: nothing went out
            verify(exactly = 0) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(File(logDir, "stt-upload.json").exists()).isFalse()
            assertThat(File(logDir, "stt-latency.json").exists()).isFalse()
            assertThat(delays).isEmpty()

            val failure = failureOf(result)
            assertThat(failure.failure).isEqualTo(SttFailure.OFFLINE)
            assertThat(failure.httpCode).isNull()
            assertThat(failure.message).isEqualTo("No usable network — saved for later")
        }

    @Test
    fun `a connection that dies while the gate closes is OFFLINE, not transient`() =
        kotlinx.coroutines.runBlocking {
            var online = true
            val call = mockk<Call<SttResponse>>()
            // the request went out, then the network vanished: the platform
            // reports no validated network when the throw is classified
            every { call.execute() } answers {
                online = false
                throw java.net.UnknownHostException("no dns")
            }
            every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } returns call

            val failure = failureOf(runnerOnline { online }.run(wavFile(), config))

            assertThat(failure.failure).isEqualTo(SttFailure.OFFLINE)
            // one attempt: an offline request is not retried
            verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(delays).isEmpty()
            // the attempt really happened, so its completion record exists
            val record = readLog("stt-latency")
            assertThat(record["error"]).isEqualTo("UnknownHostException")
        }

    @Test
    fun `the same dns failure with the gate still open stays TRANSIENT`() =
        kotlinx.coroutines.runBlocking {
            val call = mockk<Call<SttResponse>>()
            every { call.execute() } throws java.net.UnknownHostException("no dns")
            every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } returns call

            val failure = failureOf(runnerOnline { true }.run(wavFile(), config))

            assertThat(failure.failure).isEqualTo(SttFailure.TRANSIENT)
            // the #116 retry ladder is untouched
            assertThat(delays).containsExactly(1L, 2L).inOrder()
        }

    @Test
    fun `the offline class is worth one attempt in the table`() {
        assertThat(runner().attemptsFor(SttFailure.OFFLINE)).isEqualTo(1)
    }

    // ---- #337: endpoint-aware online gate ----------------------------------

    @Test
    fun `the online gate receives the target base url (#337)`() = kotlinx.coroutines.runBlocking {
        mockStt(success())
        val checked = mutableListOf<String>()

        SttRequestRunner(
            getSttApi = { sttApi },
            sleep = { },
            isOnline = { url -> checked += url; true }
        ).run(wavFile(), config)

        assertThat(checked).containsExactly(config.baseUrl)
        Unit
    }

    @Test
    fun `loopback stays reachable while the device is offline (#337)`() = kotlinx.coroutines.runBlocking {
        mockStt(success())
        val loopback = config.copy(baseUrl = "http://127.0.0.1:8178/v1/")

        val result = SttRequestRunner(
            getSttApi = { sttApi },
            logger = RotatingJsonLogger(logDir),
            sleep = { delays.add(it) },
            isOnline = { url -> url.startsWith("http://127.0.0.1") }
        ).run(wavFile(), loopback, chunk = 1, chunkCount = 1)

        assertThat(result.isSuccess).isTrue()
        verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
        val completion = readLog("stt-latency")
        assertThat(completion["baseUrl"]).isEqualTo("http://127.0.0.1:8178/v1/")
        assertThat((completion["httpCode"] as Double).toInt()).isEqualTo(200)
    }

    @Test
    fun `an exception against an open loopback gate stays TRANSIENT (#337)`() =
        kotlinx.coroutines.runBlocking {
            val call = mockk<Call<SttResponse>>()
            every { call.execute() } throws IOException("connection refused")
            every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } returns call
            val loopback = config.copy(baseUrl = "http://127.0.0.1:8178/v1/")

            val failure = failureOf(
                SttRequestRunner(
                    getSttApi = { sttApi },
                    logger = RotatingJsonLogger(logDir),
                    backoffMs = listOf(1L, 2L),
                    sleep = { delays.add(it) },
                    isOnline = { url -> url.startsWith("http://127.0.0.1") }
                ).run(wavFile(), loopback)
            )

            assertThat(failure.failure).isEqualTo(SttFailure.TRANSIENT)
            verify(exactly = 3) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(delays).containsExactly(1L, 2L).inOrder()
        }

    /**
     * #246: an ungranted LAN target is blocked BEFORE anything observable —
     * no request, no stt-upload record, no latency record — and the class is
     * LOCAL_NETWORK, distinguishable from OFFLINE.
     */
    @Test
    fun `a blocked local-network target fails as LOCAL_NETWORK without a request or evidence`() =
        kotlinx.coroutines.runBlocking {
            mockStt(success())

            val result = SttRequestRunner(
                getSttApi = { sttApi },
                logger = RotatingJsonLogger(logDir),
                sleep = { delays.add(it) },
                isOnline = { true },
                canReach = { false }
            ).run(wavFile(), config, chunk = 1, chunkCount = 1)

            verify(exactly = 0) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(File(logDir, "stt-upload.json").exists()).isFalse()
            assertThat(File(logDir, "stt-latency.json").exists()).isFalse()
            assertThat(delays).isEmpty()

            val failure = failureOf(result)
            assertThat(failure.failure).isEqualTo(SttFailure.LOCAL_NETWORK)
            assertThat(failure.httpCode).isNull()
            assertThat(failure.message).isEqualTo(SttRequestRunner.LOCAL_NETWORK_MESSAGE)
        }

    @Test
    fun `the local-network gate receives the target url and passes a reachable one`() =
        kotlinx.coroutines.runBlocking {
            mockStt(success())
            val checked = mutableListOf<String>()

            SttRequestRunner(
                getSttApi = { sttApi },
                sleep = { },
                canReach = { url -> checked += url; true }
            ).run(wavFile(), config)

            assertThat(checked).containsExactly(config.baseUrl)
            Unit
        }

    @Test
    fun `the local-network class is worth one attempt in the table`() {
        assertThat(runner().attemptsFor(SttFailure.LOCAL_NETWORK)).isEqualTo(1)
    }

    // ---- #215 (follow-up): response_format compatibility -------------------

    /** The observed OpenRouter refusal for meta/muse-voice-transcribe-1.0. */
    private val openRouterFormatBody =
        """{"error":{"message":"The selected model does not support response_format \"verbose_json\". Use \"json\" instead.","type":"invalid_request_error"}}"""

    private val jsonFormatRejectedBody =
        """{"error":{"message":"The selected model does not support response_format \"json\".","type":"invalid_request_error"}}"""

    /** The prompt refusal the measured OpenRouter endpoints answer (#346). */
    private val promptRejectionBody =
        """{"error":{"message":"unknown param 'prompt'","type":"invalid_request_error"}}"""

    private data class SentRequest(
        val responseFormat: String?,
        val prompt: String?
    )

    private fun bodyText(body: okhttp3.RequestBody?): String? {
        if (body == null) return null
        val buffer = okio.Buffer()
        body.writeTo(buffer)
        return buffer.readUtf8()
    }

    /**
     * Stubs a sequence of responses and records, per CALL, the multipart
     * `response_format` (arg 3) and `prompt` (arg 4) actually sent.
     */
    private fun mockSttRecording(vararg responses: Response<SttResponse>): List<SentRequest> {
        val sent = mutableListOf<SentRequest>()
        val call = mockk<Call<SttResponse>>()
        every { call.execute() } returnsMany responses.toList()
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } answers {
            sent.add(
                SentRequest(
                    responseFormat = bodyText(invocation.args[3] as okhttp3.RequestBody),
                    prompt = bodyText(invocation.args[4] as okhttp3.RequestBody?)
                )
            )
            call
        }
        return sent
    }

    /**
     * Like [mockSttRecording], but `execute()` also advances [clock] by the
     * matching [advances] entry — the deterministic #346 latency seam.
     */
    private fun mockSttRecordingClock(
        clock: LongArray,
        advances: List<Long>,
        vararg responses: Response<SttResponse>
    ): List<SentRequest> {
        val sent = mutableListOf<SentRequest>()
        val call = mockk<Call<SttResponse>>()
        var index = 0
        every { call.execute() } answers {
            clock[0] += advances[index]
            index++
            responses[index - 1]
        }
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } answers {
            sent.add(
                SentRequest(
                    responseFormat = bodyText(invocation.args[3] as okhttp3.RequestBody),
                    prompt = bodyText(invocation.args[4] as okhttp3.RequestBody?)
                )
            )
            call
        }
        return sent
    }

    @Test
    fun `a standard request carries response_format verbose_json`() =
        kotlinx.coroutines.runBlocking {
            val sent = mockSttRecording(success())

            val result = runner().run(wavFile(), config)

            assertThat(result.isSuccess).isTrue()
            assertThat(sent.single().responseFormat).isEqualTo("verbose_json")
            assertThat(readLog("stt-latency")["responseFormat"]).isEqualTo("verbose_json")
            // the upload record keeps its shape: no responseFormat there
            assertThat(readLog("stt-upload").containsKey("responseFormat")).isFalse()
        }

    @Test
    fun `a verbose_json 400 falls back once to json without backoff`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            // json-shaped success: text only, no language field
            val sent = mockSttRecording(
                errorWithBody(400, openRouterFormatBody),
                Response.success(SttResponse(text = "hallo welt"))
            )

            val result = runner(knowledge).run(wavFile(), config)

            assertThat(result.isSuccess).isTrue()
            val body = result.getOrThrow().response
            assertThat(body.text).isEqualTo("hallo welt")
            assertThat(body.language).isNull()
            assertThat(sent.map { it.responseFormat }).containsExactly("verbose_json", "json").inOrder()
            assertThat(delays).isEmpty()
            assertThat(knowledge.learned(config.baseUrl, config.model).responseFormat)
                .isEqualTo(SttRequestShape.JSON)

            val current = readLog("stt-latency")
            assertThat((current["httpCode"] as Double).toInt()).isEqualTo(200)
            assertThat((current["attempt"] as Double).toInt()).isEqualTo(2)
            assertThat(current["responseFormat"]).isEqualTo("json")
            val first = readLog("stt-latency_1")
            assertThat((first["httpCode"] as Double).toInt()).isEqualTo(400)
            assertThat((first["attempt"] as Double).toInt()).isEqualTo(1)
            assertThat(first["responseFormat"]).isEqualTo("verbose_json")
        }

    @Test
    fun `a rejected json retry ends after two requests and learns nothing`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            val sent = mockSttRecording(
                errorWithBody(400, openRouterFormatBody),
                errorWithBody(400, jsonFormatRejectedBody)
            )

            val result = runner(knowledge).run(wavFile(), config)

            assertThat(result.isFailure).isTrue()
            assertThat(failureOf(result).httpCode).isEqualTo(400)
            assertThat(sent.map { it.responseFormat }).containsExactly("verbose_json", "json").inOrder()
            assertThat(delays).isEmpty()
            verify(exactly = 2) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }

            val current = readLog("stt-latency")
            assertThat((current["attempt"] as Double).toInt()).isEqualTo(2)
            assertThat((current["httpCode"] as Double).toInt()).isEqualTo(400)
            assertThat(current["responseFormat"]).isEqualTo("json")
            val first = readLog("stt-latency_1")
            assertThat((first["attempt"] as Double).toInt()).isEqualTo(1)
            assertThat((first["httpCode"] as Double).toInt()).isEqualTo(400)
            assertThat(first["responseFormat"]).isEqualTo("verbose_json")

            // #350: the chain ended in failure — nothing is learned
            assertThat(knowledge.learned(config.baseUrl, config.model)).isEqualTo(LearnedSttShape())
        }

    @Test
    fun `a learned json run sends json immediately and never switches back on 400`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            knowledge.rememberFormat(config.baseUrl, config.model, SttRequestShape.JSON)
            val sent = mockSttRecording(errorWithBody(400, openRouterFormatBody))

            val result = runner(knowledge).run(wavFile(), config)

            assertThat(result.isFailure).isTrue()
            assertThat(failureOf(result).httpCode).isEqualTo(400)
            // no second request, no switch back to verbose_json
            assertThat(sent.map { it.responseFormat }).containsExactly("json")
            assertThat(delays).isEmpty()
            verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(knowledge.learned(config.baseUrl, config.model).responseFormat)
                .isEqualTo(SttRequestShape.JSON)
        }

    @Test
    fun `format knowledge is keyed by baseUrl and model and shared across runner instances`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            val sharedRunner = runner(knowledge)

            val first = mockSttRecording(errorWithBody(400, openRouterFormatBody), success("erster"))
            assertThat(sharedRunner.run(wavFile("a.wav"), config).isSuccess).isTrue()
            assertThat(first.map { it.responseFormat }).containsExactly("verbose_json", "json").inOrder()

            // same runner afterwards: directly json, a single request
            val second = mockSttRecording(success("zweiter"))
            assertThat(sharedRunner.run(wavFile("b.wav"), config).isSuccess).isTrue()
            assertThat(second.map { it.responseFormat }).containsExactly("json")

            // a fresh runner instance sharing the knowledge (restart)
            val fresh = mockSttRecording(success("dritter"))
            assertThat(runner(knowledge).run(wavFile("c.wav"), config).isSuccess).isTrue()
            assertThat(fresh.map { it.responseFormat }).containsExactly("json")

            // another model and another endpoint stay on verbose_json
            val otherModel = mockSttRecording(success("vierter"))
            assertThat(
                runner(knowledge).run(wavFile("d.wav"), config.copy(model = "other-model")).isSuccess
            ).isTrue()
            assertThat(otherModel.map { it.responseFormat }).containsExactly("verbose_json")

            val otherEndpoint = mockSttRecording(success("fuenfter"))
            assertThat(
                runner(knowledge).run(
                    wavFile("e.wav"),
                    config.copy(baseUrl = "https://other.example/v1/")
                ).isSuccess
            ).isTrue()
            assertThat(otherEndpoint.map { it.responseFormat }).containsExactly("verbose_json")
            Unit
        }

    @Test
    fun `a prompt-400 on verbose_json takes the format rung first and keeps the prompt`() =
        kotlinx.coroutines.runBlocking {
            // #350: the trigger is wording-independent, so a 400 on
            // verbose_json+prompt steps the format down first and keeps the
            // prompt; the prompt rung only comes on a 400 of the json shape.
            val knowledge = InMemorySttLadderKnowledge()
            val sent = mockSttRecording(errorWithBody(400, promptRejectionBody), success())

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isSuccess).isTrue()
            val run = result.getOrThrow()
            assertThat(run.promptRefused).isFalse()
            assertThat(run.response.text).isEqualTo("hallo welt")
            assertThat(sent.map { it.responseFormat })
                .containsExactly("verbose_json", "json").inOrder()
            assertThat(sent.map { it.prompt })
                .containsExactly("context tail", "context tail").inOrder()
            assertThat(delays).isEmpty()
            assertThat(knowledge.learned(config.baseUrl, config.model))
                .isEqualTo(LearnedSttShape(SttRequestShape.JSON, false))
            verify(exactly = 2) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
        }

    @Test
    fun `the prompt is preserved across the format fallback`() = kotlinx.coroutines.runBlocking {
        val sent = mockSttRecording(errorWithBody(400, openRouterFormatBody), success())

        val result = runner().run(wavFile(), config, prompt = "context tail")

        assertThat(result.isSuccess).isTrue()
        assertThat(sent.map { it.responseFormat }).containsExactly("verbose_json", "json").inOrder()
        assertThat(sent.map { it.prompt }).containsExactly("context tail", "context tail").inOrder()
    }

    @Test
    fun `format fallback followed by transient 500 stays within MAX_ATTEMPTS`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            val sent = mockSttRecording(
                errorWithBody(400, openRouterFormatBody),
                errorWithBody(500, "upstream unavailable"),
                errorWithBody(500, "upstream unavailable")
            )

            val result = runner(knowledge).run(wavFile(), config)

            assertThat(result.isFailure).isTrue()
            assertThat(sent.map { it.responseFormat }).containsExactly("verbose_json", "json", "json").inOrder()
            verify(exactly = 3) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            // attempt 1 (400) switches format without sleep; attempt 2 (500)
            // waits the SECOND backoff stage (zeroBased = 1 → 2 ms here).
            assertThat(delays).containsExactly(2L).inOrder()
        }

    // ---- #346: the prompt rung lives in the runner --------------------------

    @Test
    fun `an accepted prompt makes one request and reports it as not refused`() =
        kotlinx.coroutines.runBlocking {
            val sent = mockSttRecording(success())

            val result = runner().run(wavFile(), config, prompt = "context tail")

            assertThat(result.isSuccess).isTrue()
            assertThat(result.getOrThrow().promptRefused).isFalse()
            assertThat(sent).hasSize(1)
            assertThat(sent.single().prompt).isEqualTo("context tail")
            verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
        }

    @Test
    fun `a prompt refusal retries without the prompt inside one run and logs the evidence`() =
        kotlinx.coroutines.runBlocking {
            // #350: on a json shape a prompt 400 enters the prompt rung.
            val knowledge = InMemorySttLadderKnowledge()
            knowledge.rememberFormat(config.baseUrl, config.model, SttRequestShape.JSON)
            val sent = mockSttRecording(errorWithBody(400, promptRejectionBody), success())

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isSuccess).isTrue()
            assertThat(result.getOrThrow().promptRefused).isTrue()
            assertThat(sent.map { it.prompt }).containsExactly("context tail", null).inOrder()
            assertThat(sent.map { it.responseFormat })
                .containsExactly("json", "json").inOrder()
            assertThat(delays).isEmpty()
            // one stt-upload record per run — the prompt retry is no second run
            assertThat(File(logDir, "stt-upload.json").exists()).isTrue()
            assertThat(File(logDir, "stt-upload_1.json").exists()).isFalse()
            val second = readLog("stt-latency")
            assertThat((second["attempt"] as Double).toInt()).isEqualTo(2)
            assertThat((second["httpCode"] as Double).toInt()).isEqualTo(200)
            assertThat(second.containsKey("promptChars")).isFalse()
            val first = readLog("stt-latency_1")
            assertThat((first["attempt"] as Double).toInt()).isEqualTo(1)
            assertThat((first["httpCode"] as Double).toInt()).isEqualTo(400)
            assertThat((first["promptChars"] as Double).toInt()).isEqualTo(12)
        }

    @Test
    fun `a 400 with an unrelated body still drops the prompt once on a json shape`() =
        kotlinx.coroutines.runBlocking {
            // #350: the prompt rung triggers on ANY 400 on the json shape — no
            // filter on the body text (the body need not name the prompt).
            val knowledge = InMemorySttLadderKnowledge()
            knowledge.rememberFormat(config.baseUrl, config.model, SttRequestShape.JSON)
            val sent = mockSttRecording(errorWithBody(400, "bad request"), success())

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isSuccess).isTrue()
            assertThat(result.getOrThrow().promptRefused).isTrue()
            assertThat(sent.map { it.prompt }).containsExactly("context tail", null).inOrder()
            assertThat(sent.map { it.responseFormat })
                .containsExactly("json", "json").inOrder()
            assertThat(delays).isEmpty()
            verify(exactly = 2) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
        }

    @Test
    fun `a prompt refusal after a format fallback ends in a prompt-less json success`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            // the format rung wins when one 400 carries both signals; here the
            // format 400 comes first and the prompt 400 second
            val sent = mockSttRecording(
                errorWithBody(400, openRouterFormatBody),
                errorWithBody(400, promptRejectionBody),
                Response.success(SttResponse(text = "hallo welt"))
            )

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isSuccess).isTrue()
            assertThat(result.getOrThrow().promptRefused).isTrue()
            assertThat(sent.map { it.responseFormat })
                .containsExactly("verbose_json", "json", "json").inOrder()
            assertThat(sent.map { it.prompt })
                .containsExactly("context tail", "context tail", null).inOrder()
            assertThat(delays).isEmpty()
            verify(exactly = 3) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }

            // #350 acceptance: a refused prompt with an accepted format keeps
            // verbose_json and learns the prompt as refused; the next run with
            // the gated prompt succeeds on verbose_json in one request.
            assertThat(knowledge.learned(config.baseUrl, config.model))
                .isEqualTo(LearnedSttShape(SttRequestShape.VERBOSE_JSON, true))
            val followUp = mockSttRecording(success("zweiter"))
            val again = runner(knowledge).run(wavFile("b.wav"), config, prompt = null)
            assertThat(again.isSuccess).isTrue()
            assertThat(followUp.map { it.responseFormat }).containsExactly("verbose_json")
            assertThat(followUp.map { it.prompt }).containsExactly(null)
            Unit
        }

    @Test
    fun `a one-400 format-and-prompt refusal takes the format rung first`() =
        kotlinx.coroutines.runBlocking {
            // one 400 body naming both signals: format wins, prompt stays on
            // the json attempt, a later prompt 400 drops it
            val knowledge = InMemorySttLadderKnowledge()
            val bothBody =
                """{"error":{"message":"The selected model does not support response_format \"verbose_json\" and unknown param 'prompt'.","type":"invalid_request_error"}}"""
            val sent = mockSttRecording(
                errorWithBody(400, bothBody),
                errorWithBody(400, promptRejectionBody),
                Response.success(SttResponse(text = "hallo welt"))
            )

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isSuccess).isTrue()
            assertThat(result.getOrThrow().promptRefused).isTrue()
            assertThat(sent.map { it.responseFormat })
                .containsExactly("verbose_json", "json", "json").inOrder()
            assertThat(sent.map { it.prompt })
                .containsExactly("context tail", "context tail", null).inOrder()
            assertThat(knowledge.learned(config.baseUrl, config.model))
                .isEqualTo(LearnedSttShape(SttRequestShape.VERBOSE_JSON, true))
        }

    @Test
    fun `a non-400 failure keeps the prompt on the retry and never enters the prompt rung`() =
        kotlinx.coroutines.runBlocking {
            val sent = mockSttRecording(
                errorWithBody(500, "upstream unavailable"),
                errorWithBody(500, "upstream unavailable"),
                errorWithBody(500, "upstream unavailable")
            )

            val result = runner().run(wavFile(), config, prompt = "context tail")

            assertThat(result.isFailure).isTrue()
            assertThat(failureOf(result).promptRefused).isFalse()
            assertThat(sent.map { it.prompt })
                .containsExactly("context tail", "context tail", "context tail").inOrder()
            verify(exactly = 3) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
        }

    @Test
    fun `a prompt refusal followed by a failed prompt-less attempt reports promptRefused`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            knowledge.rememberFormat(config.baseUrl, config.model, SttRequestShape.JSON)
            val sent = mockSttRecording(
                errorWithBody(400, promptRejectionBody),
                errorWithBody(400, "another refusal")
            )

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isFailure).isTrue()
            val failure = failureOf(result)
            assertThat(failure.promptRefused).isTrue()
            assertThat(failure.httpCode).isEqualTo(400)
            assertThat(sent.map { it.prompt }).containsExactly("context tail", null).inOrder()
            verify(exactly = 2) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            // #350: the chain failed — no knowledge is written
            assertThat(knowledge.learned(config.baseUrl, config.model))
                .isEqualTo(LearnedSttShape(SttRequestShape.JSON, false))
        }

    @Test
    fun `the prompt rung on the last allowed attempt stays within MAX_ATTEMPTS`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            val sent = mockSttRecording(
                errorWithBody(400, openRouterFormatBody),
                errorWithBody(400, promptRejectionBody),
                errorWithBody(500, "upstream unavailable")
            )

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isFailure).isTrue()
            val failure = failureOf(result)
            assertThat(failure.httpCode).isEqualTo(500)
            assertThat(failure.promptRefused).isTrue()
            assertThat(sent.map { it.responseFormat })
                .containsExactly("verbose_json", "json", "json").inOrder()
            assertThat(sent.map { it.prompt })
                .containsExactly("context tail", "context tail", null).inOrder()
            verify(exactly = 3) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(delays).isEmpty()
            // #350: the chain ended in failure — nothing is learned
            assertThat(knowledge.learned(config.baseUrl, config.model)).isEqualTo(LearnedSttShape())
        }

    @Test
    fun `attempts exhausted before the refusal send no prompt-less request (N1)`() =
        kotlinx.coroutines.runBlocking {
            // #350: pre-learned json so the 400 on the last attempt is the
            // prompt rung, not the format rung.
            val knowledge = InMemorySttLadderKnowledge()
            knowledge.rememberFormat(config.baseUrl, config.model, SttRequestShape.JSON)
            val sent = mockSttRecording(
                errorWithBody(500, "upstream unavailable"),
                errorWithBody(500, "upstream unavailable"),
                errorWithBody(400, promptRejectionBody)
            )

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isFailure).isTrue()
            val failure = failureOf(result)
            assertThat(failure.httpCode).isEqualTo(400)
            assertThat(failure.promptRefused).isTrue()
            // every one of the three allowed attempts still carried the prompt
            assertThat(sent.map { it.prompt })
                .containsExactly("context tail", "context tail", "context tail").inOrder()
            verify(exactly = 3) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(delays).containsExactly(1L, 2L).inOrder()
        }

    @Test
    fun `a prompt refusal followed by retryable failures stays bounded and does not loop`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            knowledge.rememberFormat(config.baseUrl, config.model, SttRequestShape.JSON)
            val sent = mockSttRecording(
                errorWithBody(400, promptRejectionBody),
                errorWithBody(500, "upstream unavailable"),
                errorWithBody(500, "upstream unavailable")
            )

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isFailure).isTrue()
            assertThat(failureOf(result).promptRefused).isTrue()
            assertThat(sent.map { it.prompt })
                .containsExactly("context tail", null, null).inOrder()
            // one backoff only: between attempt 2 and 3 at index 1 of backoffMs
            assertThat(delays).containsExactly(2L).inOrder()
            verify(exactly = 3) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
        }

    @Test
    fun `the recorded latency pair excludes the refused attempt`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            knowledge.rememberFormat(config.baseUrl, config.model, SttRequestShape.JSON)
            val clock = longArrayOf(0L)
            mockSttRecordingClock(
                clock,
                listOf(4_000L, 100L),
                errorWithBody(400, promptRejectionBody),
                success()
            )

            val result = runner(knowledge, nowMs = { clock[0] })
                .run(wavFile(), config, prompt = "context tail")

            assertThat(result.isSuccess).isTrue()
            val run = result.getOrThrow()
            assertThat(run.promptRefused).isTrue()
            assertThat(run.sentAtMs).isEqualTo(4_000L)
            assertThat(run.receivedAtMs).isEqualTo(4_100L)
            val second = readLog("stt-latency")
            assertThat((second["attempt"] as Double).toInt()).isEqualTo(2)
            assertThat((second["httpCode"] as Double).toInt()).isEqualTo(200)
            val first = readLog("stt-latency_1")
            assertThat((first["attempt"] as Double).toInt()).isEqualTo(1)
            assertThat((first["httpCode"] as Double).toInt()).isEqualTo(400)
        }

    @Test
    fun `the success pair is the second attempt's window after a transient or format retry`() =
        kotlinx.coroutines.runBlocking {
            // 500 → 200 (no rung; the prompt is kept)
            val transientClock = longArrayOf(0L)
            val transientSent = mockSttRecordingClock(
                transientClock,
                listOf(3_000L, 50L),
                errorWithBody(500, "upstream unavailable"),
                success()
            )
            val transientRun = runner(nowMs = { transientClock[0] })
                .run(wavFile("transient.wav"), config, prompt = "context tail")
                .getOrThrow()
            assertThat(transientRun.promptRefused).isFalse()
            assertThat(transientRun.sentAtMs).isEqualTo(3_000L)
            assertThat(transientRun.receivedAtMs).isEqualTo(3_050L)
            assertThat(transientSent.map { it.prompt })
                .containsExactly("context tail", "context tail").inOrder()

            // format 400 → 200 (the format rung keeps the prompt)
            val formatClock = longArrayOf(0L)
            val knowledge = InMemorySttLadderKnowledge()
            val formatSent = mockSttRecordingClock(
                formatClock,
                listOf(4_000L, 100L),
                errorWithBody(400, openRouterFormatBody),
                Response.success(SttResponse(text = "hallo welt"))
            )
            val formatRun = runner(knowledge, nowMs = { formatClock[0] })
                .run(wavFile("format.wav"), config, prompt = "context tail")
                .getOrThrow()
            assertThat(formatRun.promptRefused).isFalse()
            assertThat(formatRun.sentAtMs).isEqualTo(4_000L)
            assertThat(formatRun.receivedAtMs).isEqualTo(4_100L)
            assertThat(formatSent.map { it.responseFormat })
                .containsExactly("verbose_json", "json").inOrder()
            assertThat(formatSent.map { it.prompt })
                .containsExactly("context tail", "context tail").inOrder()
        }

    // ---- #350: wording-independent ladder, learn on success -------------------

    @Test
    fun `a wording-free 400 on a promptless request walks verbose_json to json and learns the format`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            val sent = mockSttRecording(errorWithBody(400, "bad request"), success("hallo welt"))

            val result = runner(knowledge).run(wavFile(), config)

            assertThat(result.isSuccess).isTrue()
            assertThat(sent.map { it.responseFormat })
                .containsExactly("verbose_json", "json").inOrder()
            assertThat(sent.map { it.prompt }).containsExactly(null, null).inOrder()
            assertThat(knowledge.learned(config.baseUrl, config.model))
                .isEqualTo(LearnedSttShape(SttRequestShape.JSON, false))

            // the next run with the same knowledge sends json directly
            val next = mockSttRecording(success("zweiter"))
            assertThat(runner(knowledge).run(wavFile("b.wav"), config).isSuccess).isTrue()
            assertThat(next.map { it.responseFormat }).containsExactly("json")
            assertThat(next.map { it.prompt }).containsExactly(null)
            Unit
        }

    @Test
    fun `an unknown model 400 on both shapes fails and learns nothing`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            val unknown = """{"error":{"message":"Model is unavailable.","type":"invalid_request_error"}}"""
            val sent = mockSttRecording(
                errorWithBody(400, unknown),
                errorWithBody(400, unknown)
            )

            val result = runner(knowledge).run(wavFile(), config)

            assertThat(result.isFailure).isTrue()
            assertThat(failureOf(result).httpCode).isEqualTo(400)
            assertThat(sent.map { it.responseFormat })
                .containsExactly("verbose_json", "json").inOrder()
            assertThat(delays).isEmpty()
            verify(exactly = 2) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(knowledge.learned(config.baseUrl, config.model)).isEqualTo(LearnedSttShape())
        }

    @Test
    fun `a refused prompt with an accepted format keeps verbose_json and learns the prompt as refused`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            val sent = mockSttRecording(
                errorWithBody(400, "bad request"),
                errorWithBody(400, "unknown param 'prompt'"),
                success("hallo welt")
            )

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isSuccess).isTrue()
            assertThat(result.getOrThrow().promptRefused).isTrue()
            assertThat(sent.map { it.responseFormat })
                .containsExactly("verbose_json", "json", "json").inOrder()
            assertThat(sent.map { it.prompt })
                .containsExactly("context tail", "context tail", null).inOrder()
            assertThat(delays).isEmpty()
            verify(exactly = 3) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(knowledge.learned(config.baseUrl, config.model))
                .isEqualTo(LearnedSttShape(SttRequestShape.VERBOSE_JSON, true))

            // a following run with the gated prompt: verbose_json, one request
            val next = mockSttRecording(success("zweiter"))
            assertThat(runner(knowledge).run(wavFile("b.wav"), config, prompt = null).isSuccess).isTrue()
            assertThat(next.map { it.responseFormat }).containsExactly("verbose_json")
            assertThat(next.map { it.prompt }).containsExactly(null)
            Unit
        }

    @Test
    fun `a refused prompt and a refused format end at json without prompt and learn the prompt first`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            val sent = mockSttRecording(
                errorWithBody(400, "bad request"),
                errorWithBody(400, "unknown param 'prompt'"),
                success("hallo welt")
            )

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isSuccess).isTrue()
            assertThat(result.getOrThrow().promptRefused).isTrue()
            assertThat(sent.map { it.responseFormat })
                .containsExactly("verbose_json", "json", "json").inOrder()
            assertThat(sent.map { it.prompt })
                .containsExactly("context tail", "context tail", null).inOrder()
            assertThat(delays).isEmpty()
            verify(exactly = 3) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(knowledge.learned(config.baseUrl, config.model))
                .isEqualTo(LearnedSttShape(SttRequestShape.VERBOSE_JSON, true))

            // the second run starts verbose without prompt: 400 → json 200,
            // which confirms the format and keeps the prompt refusal
            val second = mockSttRecording(errorWithBody(400, "bad request"), success("zweiter"))
            assertThat(runner(knowledge).run(wavFile("b.wav"), config, prompt = null).isSuccess).isTrue()
            assertThat(second.map { it.responseFormat })
                .containsExactly("verbose_json", "json").inOrder()
            assertThat(knowledge.learned(config.baseUrl, config.model))
                .isEqualTo(LearnedSttShape(SttRequestShape.JSON, true))
        }

    @Test
    fun `the format rung with an accepted prompt learns only the format`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            val sent = mockSttRecording(errorWithBody(400, "bad request"), success("hallo welt"))

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isSuccess).isTrue()
            assertThat(result.getOrThrow().promptRefused).isFalse()
            assertThat(sent.map { it.responseFormat })
                .containsExactly("verbose_json", "json").inOrder()
            assertThat(sent.map { it.prompt })
                .containsExactly("context tail", "context tail").inOrder()
            assertThat(knowledge.learned(config.baseUrl, config.model))
                .isEqualTo(LearnedSttShape(SttRequestShape.JSON, false))
        }

    @Test
    fun `a chain that ends in failure after the format rung learns nothing`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            val sent = mockSttRecording(
                errorWithBody(400, "bad request"),
                errorWithBody(500, "upstream unavailable"),
                errorWithBody(500, "upstream unavailable")
            )

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isFailure).isTrue()
            assertThat(sent.map { it.responseFormat })
                .containsExactly("verbose_json", "json", "json").inOrder()
            assertThat(sent.map { it.prompt })
                .containsExactly("context tail", "context tail", "context tail").inOrder()
            assertThat(delays).containsExactly(2L).inOrder()
            verify(exactly = 3) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(knowledge.learned(config.baseUrl, config.model)).isEqualTo(LearnedSttShape())
        }

    @Test
    fun `a prompt-rung chain that ends in failure learns nothing`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            knowledge.rememberFormat(config.baseUrl, config.model, SttRequestShape.JSON)
            val sent = mockSttRecording(
                errorWithBody(400, "unknown param 'prompt'"),
                errorWithBody(500, "upstream unavailable"),
                errorWithBody(500, "upstream unavailable")
            )

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isFailure).isTrue()
            assertThat(failureOf(result).promptRefused).isTrue()
            assertThat(sent.map { it.prompt })
                .containsExactly("context tail", null, null).inOrder()
            verify(exactly = 3) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(knowledge.learned(config.baseUrl, config.model))
                .isEqualTo(LearnedSttShape(SttRequestShape.JSON, false))
        }

    @Test
    fun `a rung followed by a transient retry learns the format on the eventual success`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            val sent = mockSttRecording(
                errorWithBody(400, "bad request"),
                errorWithBody(500, "upstream unavailable"),
                success("hallo welt")
            )

            val result = runner(knowledge).run(wavFile(), config)

            assertThat(result.isSuccess).isTrue()
            assertThat(sent.map { it.responseFormat })
                .containsExactly("verbose_json", "json", "json").inOrder()
            assertThat(delays).containsExactly(2L).inOrder()
            verify(exactly = 3) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(knowledge.learned(config.baseUrl, config.model))
                .isEqualTo(LearnedSttShape(SttRequestShape.JSON, false))
        }

    @Test
    fun `no knowledge is written before the json request succeeds`() =
        kotlinx.coroutines.runBlocking {
            // #350 regression: the old #215 path wrote rememberJson on the
            // first 400, before the json request ever succeeded.
            val writes = mutableListOf<String>()
            val delegate = InMemorySttLadderKnowledge()
            val knowledge = object : SttLadderKnowledge {
                override fun learned(baseUrl: String, model: String) =
                    delegate.learned(baseUrl, model)

                override fun known(baseUrl: String, model: String) =
                    delegate.known(baseUrl, model)

                override fun promptRefused(baseUrl: String, model: String) =
                    delegate.promptRefused(baseUrl, model)

                override fun rememberFormat(baseUrl: String, model: String, responseFormat: String) {
                    writes += "format:$responseFormat"
                    delegate.rememberFormat(baseUrl, model, responseFormat)
                }

                override fun rememberPromptRefused(baseUrl: String, model: String) {
                    writes += "prompt"
                    delegate.rememberPromptRefused(baseUrl, model)
                }

                override fun rememberShape(baseUrl: String, model: String, shape: LearnedSttShape) {
                    writes += "shape"
                    delegate.rememberShape(baseUrl, model, shape)
                }
            }
            val sent = mockSttRecording(
                errorWithBody(400, "bad request"),
                errorWithBody(400, "no json either")
            )

            val result = runner(knowledge).run(wavFile(), config)

            assertThat(result.isFailure).isTrue()
            assertThat(sent.map { it.responseFormat })
                .containsExactly("verbose_json", "json").inOrder()
            assertThat(writes).isEmpty()
        }

    @Test
    fun `both rungs plus a transient stay within MAX_ATTEMPTS three requests`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            val sent = mockSttRecording(
                errorWithBody(400, "bad request"),
                errorWithBody(400, "unknown param 'prompt'"),
                errorWithBody(500, "upstream unavailable")
            )

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isFailure).isTrue()
            val failure = failureOf(result)
            assertThat(failure.httpCode).isEqualTo(500)
            assertThat(failure.promptRefused).isTrue()
            assertThat(sent.map { it.responseFormat })
                .containsExactly("verbose_json", "json", "json").inOrder()
            assertThat(sent.map { it.prompt })
                .containsExactly("context tail", "context tail", null).inOrder()
            assertThat(delays).isEmpty()
            verify(exactly = 3) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(knowledge.learned(config.baseUrl, config.model)).isEqualTo(LearnedSttShape())
        }

    // ---- #350 follow-up (review N1): runner-level negatives ---------------------

    @Test
    fun `a non-400 terminal answer makes exactly one request and never steps`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            val sent = mockSttRecording(errorWithBody(410, "gone"))

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isFailure).isTrue()
            val failure = failureOf(result)
            assertThat(failure.failure).isEqualTo(SttFailure.TERMINAL)
            assertThat(failure.httpCode).isEqualTo(410)
            assertThat(failure.promptRefused).isFalse()
            assertThat(sent.map { it.responseFormat }).containsExactly("verbose_json")
            assertThat(sent.map { it.prompt }).containsExactly("context tail")
            assertThat(delays).isEmpty()
            verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(knowledge.learned(config.baseUrl, config.model)).isEqualTo(LearnedSttShape())
            Unit
        }

    @Test
    fun `a 400 whose body names a budget makes exactly one request and never steps`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            val sent = mockSttRecording(errorWithBody(400, budgetBody))

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isFailure).isTrue()
            val failure = failureOf(result)
            assertThat(failure.failure).isEqualTo(SttFailure.BUDGET)
            assertThat(failure.httpCode).isEqualTo(400)
            assertThat(failure.promptRefused).isFalse()
            assertThat(sent.map { it.responseFormat }).containsExactly("verbose_json")
            assertThat(sent.map { it.prompt }).containsExactly("context tail")
            assertThat(delays).isEmpty()
            verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(knowledge.learned(config.baseUrl, config.model)).isEqualTo(LearnedSttShape())
            Unit
        }

    // ---- #355: the starting shape comes from learned → shipped default → richest ---

    @Test
    fun `a shipped default json starts the request directly without a prior 400`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            val sent = mockSttRecording(success())

            val result = runner(knowledge, sttDefaults = defaultsFor(responseFormat = SttRequestShape.JSON))
                .run(wavFile(), config, prompt = "context tail")

            assertThat(result.isSuccess).isTrue()
            assertThat(sent.map { it.responseFormat }).containsExactly("json")
            assertThat(sent.map { it.prompt }).containsExactly("context tail")
            assertThat(delays).isEmpty()
            verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            // a default-start success learns nothing
            assertThat(knowledge.known(config.baseUrl, config.model)).isEqualTo(KnownSttShape())
            assertThat(knowledge.learned(config.baseUrl, config.model)).isEqualTo(LearnedSttShape())
            Unit
        }

    @Test
    fun `a learned format overrides the shipped default`() = kotlinx.coroutines.runBlocking {
        val knowledge = InMemorySttLadderKnowledge()
        knowledge.rememberFormat(config.baseUrl, config.model, SttRequestShape.VERBOSE_JSON)
        val sent = mockSttRecording(success())

        val result = runner(knowledge, sttDefaults = defaultsFor(responseFormat = SttRequestShape.JSON))
            .run(wavFile(), config)

        assertThat(result.isSuccess).isTrue()
        assertThat(sent.map { it.responseFormat }).containsExactly("verbose_json")
        verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
        Unit
    }

    @Test
    fun `an unknown endpoint or model starts at the richest shape`() =
        kotlinx.coroutines.runBlocking {
            val defaults = defaultsFor(responseFormat = SttRequestShape.JSON)

            val unknownModel = mockSttRecording(success())
            val byModel = runner(sttDefaults = defaults)
                .run(wavFile("model.wav"), config.copy(model = "other-model"), prompt = "context tail")
            assertThat(byModel.isSuccess).isTrue()
            assertThat(unknownModel.map { it.responseFormat }).containsExactly("verbose_json")
            assertThat(unknownModel.map { it.prompt }).containsExactly("context tail")

            val unknownEndpoint = mockSttRecording(success())
            val byUrl = runner(sttDefaults = defaults)
                .run(
                    wavFile("endpoint.wav"),
                    config.copy(baseUrl = "https://other.example/v1/"),
                    prompt = "context tail"
                )
            assertThat(byUrl.isSuccess).isTrue()
            assertThat(unknownEndpoint.map { it.responseFormat }).containsExactly("verbose_json")
            assertThat(unknownEndpoint.map { it.prompt }).containsExactly("context tail")
            Unit
        }

    @Test
    fun `empty knowledge and empty defaults resolve to the richest shape and ignore learned knowledge`() =
        kotlinx.coroutines.runBlocking {
            // #354 bypass: the endpoint test builds a runner with empty
            // knowledge and empty defaults and starts at the richest shape.
            val bypassKnowledge = InMemorySttLadderKnowledge()
            val bypass = runner(
                ladderKnowledge = bypassKnowledge,
                sttDefaults = SttDefaults(emptyMap())
            )

            assertThat(bypassKnowledge.known(config.baseUrl, config.model))
                .isEqualTo(KnownSttShape())
            assertThat(bypass.startingShape(config.baseUrl, config.model))
                .isEqualTo(SttRequestShape())

            val sent = mockSttRecording(success())
            val result = bypass.run(wavFile(), config, prompt = "context tail")

            assertThat(result.isSuccess).isTrue()
            assertThat(sent.map { it.responseFormat }).containsExactly("verbose_json")
            assertThat(sent.map { it.prompt }).containsExactly("context tail")
            assertThat(bypassKnowledge.known(config.baseUrl, config.model))
                .isEqualTo(KnownSttShape())
            Unit
        }

    @Test
    fun `a shipped prompt refusal drops the prompt the caller passed`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            val sent = mockSttRecording(success())

            val result = runner(knowledge, sttDefaults = defaultsFor(promptRefused = true))
                .run(wavFile(), config, prompt = "context tail")

            assertThat(result.isSuccess).isTrue()
            assertThat(sent.map { it.responseFormat }).containsExactly("verbose_json")
            assertThat(sent.map { it.prompt }).containsExactly(null)
            assertThat(result.getOrThrow().promptRefused).isFalse()
            verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(knowledge.known(config.baseUrl, config.model)).isEqualTo(KnownSttShape())
            Unit
        }

    // ---- #353: ladder steps and the bottom-rung flag -------------------------

    @Test
    fun `a format rung reports one step with from, to and the http code (#353)`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            mockSttRecording(
                errorWithBody(400, openRouterFormatBody),
                Response.success(SttResponse(text = "hallo welt"))
            )
            val steps = mutableListOf<SttRequestRunner.Step>()

            val result = runner(knowledge).run(wavFile(), config, onStep = { steps.add(it) })

            assertThat(result.isSuccess).isTrue()
            assertThat(steps).containsExactly(
                SttRequestRunner.Step(
                    from = SttRequestShape(SttRequestShape.VERBOSE_JSON, false),
                    to = SttRequestShape(SttRequestShape.JSON, false),
                    httpCode = 400
                )
            ).inOrder()
        }

    @Test
    fun `a prompt rung reports one step keeping the format and dropping the prompt (#353)`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            knowledge.rememberFormat(config.baseUrl, config.model, SttRequestShape.JSON)
            mockSttRecording(
                errorWithBody(400, promptRejectionBody),
                Response.success(SttResponse(text = "hallo welt"))
            )
            val steps = mutableListOf<SttRequestRunner.Step>()

            val result = runner(knowledge)
                .run(wavFile(), config, prompt = "context tail", onStep = { steps.add(it) })

            assertThat(result.isSuccess).isTrue()
            assertThat(steps).containsExactly(
                SttRequestRunner.Step(
                    from = SttRequestShape(SttRequestShape.JSON, true),
                    to = SttRequestShape(SttRequestShape.JSON, false),
                    httpCode = 400
                )
            ).inOrder()
        }

    @Test
    fun `both rungs report the format step first and the prompt step second (#353)`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            mockSttRecording(
                errorWithBody(400, openRouterFormatBody),
                errorWithBody(400, promptRejectionBody),
                Response.success(SttResponse(text = "hallo welt"))
            )
            val steps = mutableListOf<SttRequestRunner.Step>()

            val result = runner(knowledge)
                .run(wavFile(), config, prompt = "context tail", onStep = { steps.add(it) })

            assertThat(result.isSuccess).isTrue()
            assertThat(steps).containsExactly(
                SttRequestRunner.Step(
                    from = SttRequestShape(SttRequestShape.VERBOSE_JSON, true),
                    to = SttRequestShape(SttRequestShape.JSON, true),
                    httpCode = 400
                ),
                SttRequestRunner.Step(
                    from = SttRequestShape(SttRequestShape.JSON, true),
                    to = SttRequestShape(SttRequestShape.JSON, false),
                    httpCode = 400
                )
            ).inOrder()
        }

    @Test
    fun `a non-400 terminal failure raises no step and is not at the bottom rung (#353)`() =
        kotlinx.coroutines.runBlocking {
            mockStt(httpError(413))
            val steps = mutableListOf<SttRequestRunner.Step>()

            val result = runner().run(wavFile(), config, onStep = { steps.add(it) })

            assertThat(result.isFailure).isTrue()
            assertThat(failureOf(result).failure).isEqualTo(SttFailure.TERMINAL)
            assertThat(failureOf(result).atBottomRung).isFalse()
            assertThat(steps).isEmpty()
        }

    @Test
    fun `auth, transient, budget and protocol failures raise no step (#353)`() =
        kotlinx.coroutines.runBlocking {
            val steps = mutableListOf<SttRequestRunner.Step>()

            mockStt(httpError(401))
            assertThat(runner().run(wavFile("a.wav"), config, onStep = { steps.add(it) }).isFailure)
                .isTrue()

            mockStt(httpError(500))
            assertThat(runner().run(wavFile("b.wav"), config, onStep = { steps.add(it) }).isFailure)
                .isTrue()

            mockStt(errorWithBody(400, budgetBody))
            assertThat(runner().run(wavFile("c.wav"), config, onStep = { steps.add(it) }).isFailure)
                .isTrue()

            mockStt(Response.success(envelopeWithoutText()))
            assertThat(runner().run(wavFile("d.wav"), config, onStep = { steps.add(it) }).isFailure)
                .isTrue()

            assertThat(steps).isEmpty()
        }

    @Test
    fun `the bottom-rung 400 raises no step for the failure itself and sets atBottomRung (#353)`() =
        kotlinx.coroutines.runBlocking {
            mockSttMany(
                errorWithBody(400, openRouterFormatBody),
                errorWithBody(400, "no shape works")
            )
            val steps = mutableListOf<SttRequestRunner.Step>()

            val result = runner().run(wavFile(), config, onStep = { steps.add(it) })

            assertThat(result.isFailure).isTrue()
            val failure = failureOf(result)
            assertThat(failure.failure).isEqualTo(SttFailure.TERMINAL)
            assertThat(failure.httpCode).isEqualTo(400)
            assertThat(failure.atBottomRung).isTrue()
            // only the format rung that actually ran was reported
            assertThat(steps).containsExactly(
                SttRequestRunner.Step(
                    from = SttRequestShape(SttRequestShape.VERBOSE_JSON, false),
                    to = SttRequestShape(SttRequestShape.JSON, false),
                    httpCode = 400
                )
            ).inOrder()
        }

    @Test
    fun `a 404 on an unknown model makes one request, raises no step and is not at the bottom rung (#353)`() =
        kotlinx.coroutines.runBlocking {
            mockStt(errorWithBody(404, """{"error":{"message":"model not found"}}"""))
            val steps = mutableListOf<SttRequestRunner.Step>()

            val result = runner().run(wavFile(), config, onStep = { steps.add(it) })

            assertThat(result.isFailure).isTrue()
            val failure = failureOf(result)
            assertThat(failure.failure).isEqualTo(SttFailure.TERMINAL)
            assertThat(failure.httpCode).isEqualTo(404)
            assertThat(failure.atBottomRung).isFalse()
            assertThat(steps).isEmpty()
            verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
        }

    @Test
    fun `a rung decided on the last allowed attempt raises no step (#353)`() =
        kotlinx.coroutines.runBlocking {
            mockSttRecording(
                errorWithBody(500, "upstream unavailable"),
                errorWithBody(500, "upstream unavailable"),
                errorWithBody(400, openRouterFormatBody)
            )
            val steps = mutableListOf<SttRequestRunner.Step>()

            val result = runner().run(wavFile(), config, onStep = { steps.add(it) })

            assertThat(result.isFailure).isTrue()
            val failure = failureOf(result)
            assertThat(failure.httpCode).isEqualTo(400)
            assertThat(failure.atBottomRung).isFalse()
            assertThat(steps).isEmpty()
            verify(exactly = 3) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
        }

    @Test
    fun `a run started at the bottom rung sets atBottomRung on a failure (#353)`() =
        kotlinx.coroutines.runBlocking {
            mockStt(errorWithBody(400, "no shape works"))
            val steps = mutableListOf<SttRequestRunner.Step>()

            val result = runner(sttDefaults = defaultsFor(responseFormat = SttRequestShape.JSON))
                .run(wavFile(), config, onStep = { steps.add(it) })

            assertThat(result.isFailure).isTrue()
            val failure = failureOf(result)
            assertThat(failure.failure).isEqualTo(SttFailure.TERMINAL)
            assertThat(failure.atBottomRung).isTrue()
            assertThat(steps).isEmpty()
        }

    @Test
    fun `atBottomRung defaults to false and after a failure without a step (#353)`() =
        kotlinx.coroutines.runBlocking {
            assertThat(SttRequestRunner.SttRequestException("x").atBottomRung).isFalse()

            mockStt(httpError(500))
            val result = runner().run(wavFile(), config)
            assertThat(failureOf(result).atBottomRung).isFalse()
        }

    @Test
    fun `withMessagePrefix carries every field of the failure (#353)`() {
        val providerError = ProviderError.parse(
            """{"error":{"message":"bad","type":"invalid_request_error"}}"""
        )
        val original = SttRequestRunner.SttRequestException(
            message = "HTTP 400",
            httpCode = 400,
            failure = SttFailure.TERMINAL,
            providerError = providerError,
            headers = mapOf("retry-after" to "5"),
            promptRefused = true,
            atBottomRung = true
        )

        val prefixed = original.withMessagePrefix("fragment 2/4: ")

        assertThat(prefixed.message).isEqualTo("fragment 2/4: HTTP 400")
        assertThat(prefixed.httpCode).isEqualTo(400)
        assertThat(prefixed.failure).isEqualTo(SttFailure.TERMINAL)
        assertThat(prefixed.providerError).isEqualTo(providerError)
        assertThat(prefixed.headers).isEqualTo(mapOf("retry-after" to "5"))
        assertThat(prefixed.promptRefused).isTrue()
        assertThat(prefixed.atBottomRung).isTrue()
    }

    // ---- #354: the optional pinned shape on run -------------------------------

    @Test
    fun `a pinned shape on a 400 terminal makes exactly one request and writes no knowledge`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = RecordingKnowledge()
            val sent = mockSttRecording(errorWithBody(400, "bad request"))

            val result = runner(knowledge).run(
                wavFile(), config,
                prompt = "context tail",
                pinnedShape = SttRequestShape(SttRequestShape.VERBOSE_JSON, prompt = true)
            )

            assertThat(result.isFailure).isTrue()
            val failure = failureOf(result)
            assertThat(failure.failure).isEqualTo(SttFailure.TERMINAL)
            assertThat(failure.httpCode).isEqualTo(400)
            assertThat(sent).hasSize(1)
            assertThat(sent.single().responseFormat).isEqualTo("verbose_json")
            assertThat(sent.single().prompt).isEqualTo("context tail")
            assertThat(delays).isEmpty()
            verify(exactly = 1) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
            assertThat(knowledge.writes).isEmpty()
            assertThat(knowledge.knownCalls).isEmpty()
            assertThat(knowledge.learnedCalls).isEmpty()
        }

    @Test
    fun `a pinned shape on a 200 succeeds and writes no knowledge`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = RecordingKnowledge()
            val sent = mockSttRecording(success())

            val result = runner(knowledge).run(
                wavFile(), config,
                prompt = "context tail",
                pinnedShape = SttRequestShape(SttRequestShape.JSON, prompt = false)
            )

            assertThat(result.isSuccess).isTrue()
            assertThat(result.getOrThrow().promptRefused).isFalse()
            assertThat(sent.single().responseFormat).isEqualTo("json")
            assertThat(sent.single().prompt).isNull()
            assertThat(knowledge.writes).isEmpty()
            assertThat(knowledge.knownCalls).isEmpty()
            assertThat(knowledge.learnedCalls).isEmpty()
        }

    @Test
    fun `pinnedShape null keeps the #355 starting shape and ladder behaviour`() =
        kotlinx.coroutines.runBlocking {
            val knowledge = RecordingKnowledge()
            val sent = mockSttRecording(errorWithBody(400, "bad request"), success())

            val result = runner(knowledge).run(wavFile(), config, prompt = "context tail")

            assertThat(result.isSuccess).isTrue()
            assertThat(sent.map { it.responseFormat })
                .containsExactly("verbose_json", "json").inOrder()
            assertThat(sent.map { it.prompt })
                .containsExactly("context tail", "context tail").inOrder()
            assertThat(knowledge.writes).containsExactly("format:json")
            assertThat(knowledge.knownCalls).hasSize(1)
        }

    @Test
    fun `a pinned shape beats learned knowledge and shipped defaults in both dimensions`() =
        kotlinx.coroutines.runBlocking {
            // Knowledge says json; the shipped default says json AND refuses the prompt.
            val knowledge = RecordingKnowledge(
                KnownSttShape(responseFormat = SttRequestShape.JSON, promptRefused = null)
            )
            val defaults = defaultsFor(
                responseFormat = SttRequestShape.JSON,
                promptRefused = true
            )

            // Dimension 1: pinned verbose_json + pinned prompt beats both.
            val firstSent = mockSttRecording(errorWithBody(400, "bad request"))
            val steps = mutableListOf<SttRequestRunner.Step>()
            val first = runner(knowledge, sttDefaults = defaults).run(
                wavFile(), config,
                prompt = "context tail",
                onStep = { steps.add(it) },
                pinnedShape = SttRequestShape(SttRequestShape.VERBOSE_JSON, prompt = true)
            )

            assertThat(first.isFailure).isTrue()
            assertThat(failureOf(first).failure).isEqualTo(SttFailure.TERMINAL)
            assertThat(firstSent).hasSize(1)
            assertThat(firstSent.single().responseFormat).isEqualTo("verbose_json")
            assertThat(firstSent.single().prompt).isEqualTo("context tail")
            assertThat(steps).isEmpty()
            assertThat(knowledge.writes).isEmpty()
            assertThat(knowledge.knownCalls).isEmpty()
            assertThat(knowledge.learnedCalls).isEmpty()
            assertThat(knowledge.state)
                .isEqualTo(KnownSttShape(SttRequestShape.JSON, promptRefused = null))

            // Dimension 2: pinned prompt=false sends no prompt part even with a prompt string.
            val secondSent = mockSttRecording(success())
            val second = runner(knowledge, sttDefaults = defaults).run(
                wavFile("b.wav"), config,
                prompt = "context tail",
                pinnedShape = SttRequestShape(SttRequestShape.VERBOSE_JSON, prompt = false)
            )

            assertThat(second.isSuccess).isTrue()
            assertThat(secondSent.single().responseFormat).isEqualTo("verbose_json")
            assertThat(secondSent.single().prompt).isNull()
            assertThat(knowledge.writes).isEmpty()
            assertThat(knowledge.knownCalls).isEmpty()
        }
}
