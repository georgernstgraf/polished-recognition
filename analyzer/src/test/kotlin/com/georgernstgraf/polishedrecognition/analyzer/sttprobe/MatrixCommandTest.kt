package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.Locale

/**
 * #365: `analyzer stt-probe matrix` against a local fake server and temp work
 * dirs — catalog-driven model ordering/filtering, the 15 axes, response-format
 * override, budget-stop rows, the unknown-model cell, JSONL record shapes and
 * the external fixture contract (all offline).
 */
class MatrixCommandTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private data class FakeResponse(
        val status: Int,
        val body: String = "{}"
    )

    private data class RecordedRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: ByteArray
    ) {
        val text: String get() = String(body, Charsets.UTF_8)
    }

    private class FakeRunner(var duration: String? = "3.0") : Runner {
        val commands = mutableListOf<List<String>>()
        override fun run(
            command: List<String>,
            stdin: String?,
            directory: Path?,
            timeoutSeconds: Long
        ): RunResult {
            commands.add(command)
            val d = duration
            return if (d != null) RunResult(0, "$d\n", "") else RunResult(1, "", "ffprobe: not found")
        }
    }

    private lateinit var server: HttpServer
    private val requests = mutableListOf<RecordedRequest>()
    private var responder: (RecordedRequest) -> FakeResponse = { okOrUnknown(it) }

    private fun okOrUnknown(req: RecordedRequest): FakeResponse =
        if (req.text.contains(ProbeConstants.PROBE_MODEL)) {
            FakeResponse(
                400,
                "{\"error\":{\"message\":\"model not found\"," +
                    "\"type\":\"invalid_request_error\",\"code\":\"model_not_found\"}}"
            )
        } else {
            FakeResponse(
                200,
                "{\"text\":\"hello world\",\"language\":\"en\",\"usage\":{\"cost\":0.00012}}"
            )
        }

    @Before
    fun startServer() {
        ProbeRedaction.resetForTests()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val body = exchange.requestBody.readBytes()
            val headers = mutableMapOf<String, String>()
            for ((name, values) in exchange.requestHeaders) {
                if (values.isNotEmpty()) headers[name.lowercase(Locale.ROOT)] = values[0]
            }
            val req = RecordedRequest(
                exchange.requestMethod, exchange.requestURI.toString(), headers, body
            )
            synchronized(requests) { requests.add(req) }
            val resp = responder(req)
            exchange.responseHeaders.add("Content-Type", "application/json")
            val bytes = resp.body.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(resp.status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @After
    fun stopServer() {
        server.stop(0)
        ProbeRedaction.resetForTests()
    }

    private fun base(provider: String): String =
        "http://127.0.0.1:${server.address.port}/$provider/v1"

    private fun endpoints(): ProviderEndpoints = ProviderEndpoints(
        mapOf(
            "openrouter" to base("openrouter"),
            "groq" to base("groq"),
            "opencode" to base("opencode")
        )
    )

    private fun writeAuth(content: String): Path {
        val file = tmp.newFile("auth-${System.nanoTime()}.json").toPath()
        Files.writeString(file, content)
        return file
    }

    private fun writeFixtures(out: Path) {
        val audio = out.resolve("audio")
        Files.createDirectories(audio)
        val pcm = Fixtures.probePcm()
        Files.write(audio.resolve("clip_3s.wav"), Fixtures.wavBytesForDuration(3.0, pcm))
        Files.write(audio.resolve("clip_3s_48k.wav"), Fixtures.wavBytesOf(120_000, pcm))
        Files.write(audio.resolve("clip_3s.ogg"), byteArrayOf(1, 2, 3, 4))
        Files.write(audio.resolve("clip_3s.mp3"), byteArrayOf(5, 6, 7, 8))
        Files.write(audio.resolve("bad.wav"), Fixtures.badWavBytes())
    }

    private fun writeSnapshot(out: Path, name: String, bodyJson: String) {
        val dir = out.resolve("catalog")
        Files.createDirectories(dir)
        Files.writeString(dir.resolve(name), "{\"body\": $bodyJson}")
    }

    private fun writeStandardOpenRouterCatalog(out: Path) {
        writeSnapshot(
            out,
            "openrouter_models_output_modalities_transcription.json",
            "{\"data\":[" +
                "{\"id\":\"expensive-verbose\",\"pricing\":{\"prompt\":\"0.0005\"}}," +
                "{\"id\":\"cheap-json\",\"pricing\":{\"prompt\":\"0.0001\"}}," +
                "{\"id\":\"noprice\"}" +
                "]}"
        )
        writeSnapshot(
            out,
            "openrouter_audio_transcriptions_models.json",
            "{\"data\":[" +
                "{\"id\":\"cheap-json\",\"output_modalities\":[{" +
                "\"supported_parameters\":{\"response_format\":{\"values\":[\"json\"]}}}]}," +
                "{\"id\":\"expensive-verbose\",\"output_modalities\":[{" +
                "\"supported_parameters\":{\"response_format\":" +
                "{\"values\":[\"verbose_json\",\"json\"]}}}]}" +
                "]}"
        )
        // the catalog step writes pricing.json alongside the snapshots
        Files.writeString(
            out.resolve("pricing.json"),
            "{\"cheap-json\":{\"prompt\":0.0001,\"completion\":null}," +
                "\"expensive-verbose\":{\"prompt\":0.0005,\"completion\":null}}"
        )
    }

    private inner class Harness(
        withFixtures: Boolean = true,
        authContent: String? = DEFAULT_AUTH
    ) {
        val out: Path = tmp.newFolder().toPath()
        val lines = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val runner = FakeRunner()
        val authPath: Path = writeAuth(authContent ?: DEFAULT_AUTH)

        init {
            if (withFixtures) writeFixtures(out)
        }

        fun run(vararg extra: String): Int {
            val all = mutableListOf("matrix", "--out", out.toString())
            all.addAll(extra)
            val seams = SttProbeCommand.Seams(
                http = ProbeHttp(OkHttpClient()),
                endpoints = endpoints(),
                authPath = authPath,
                print = { lines.add(it) },
                printErr = { errors.add(it) },
                runner = runner
            )
            return SttProbeCommand.execute(Args(all), seams)
        }

        fun records(): List<JsonObject> =
            Files.readAllLines(out.resolve("matrix.jsonl"))
                .filter { it.isNotBlank() }
                .map { JsonParser().parse(it).asJsonObject }
    }

    private val multipartModel = Regex("""name="model"\r\n\r\n([^\r\n]+)""")

    private fun multipartModelOf(req: RecordedRequest): String? =
        multipartModel.find(req.text)?.groupValues?.get(1)

    private fun requestModel(req: RecordedRequest): String? {
        val contentType = req.headers["content-type"] ?: ""
        if (contentType.startsWith("application/json")) {
            return JsonParser().parse(req.text).asJsonObject.get("model")?.asString
        }
        return multipartModelOf(req)
    }

    @Test
    fun `usage lists matrix in the main and group help`() {
        val original = System.out
        val buffer = ByteArrayOutputStream()
        try {
            System.setOut(PrintStream(buffer, true, "UTF-8"))
            com.georgernstgraf.polishedrecognition.analyzer.main(arrayOf("help"))
        } finally {
            System.setOut(original)
        }
        assertThat(buffer.toString("UTF-8")).contains("stt-probe matrix")

        val lines = mutableListOf<String>()
        val seams = SttProbeCommand.Seams(print = { lines.add(it) }, printErr = { })
        assertThat(SttProbeCommand.execute(Args(listOf("help")), seams)).isEqualTo(0)
        assertThat(lines.single()).contains("matrix")
        assertThat(lines.single()).contains("--endpoint openrouter,groq")
    }

    @Test
    fun `missing fixtures abort with the harness message before any network`() {
        val harness = Harness(withFixtures = false)
        assertThat(harness.run()).isEqualTo(2)
        val message = harness.errors.single()
        val audio = harness.out.resolve("audio")
        assertThat(message).isEqualTo(
            "stt-probe: missing audio fixtures: " +
                "${audio.resolve("clip_3s.wav")}, ${audio.resolve("clip_3s_48k.wav")}, " +
                "${audio.resolve("clip_3s.ogg")}, ${audio.resolve("clip_3s.mp3")}, " +
                "${audio.resolve("bad.wav")} (build them under $audio first)"
        )
        assertThat(requests).isEmpty()
        assertThat(Files.exists(harness.out.resolve("matrix.jsonl"))).isFalse()

        // partial fixture set: only the missing paths are named, in fixture order
        val partial = Harness(withFixtures = false)
        val audioDir = partial.out.resolve("audio")
        Files.createDirectories(audioDir)
        Files.write(audioDir.resolve("clip_3s.wav"), ByteArray(8))
        Files.write(audioDir.resolve("bad.wav"), ByteArray(8))
        assertThat(partial.run()).isEqualTo(2)
        val partialMessage = partial.errors.single()
        assertThat(partialMessage).isEqualTo(
            "stt-probe: missing audio fixtures: " +
                "${audioDir.resolve("clip_3s_48k.wav")}, ${audioDir.resolve("clip_3s.ogg")}, " +
                "${audioDir.resolve("clip_3s.mp3")} (build them under $audioDir first)"
        )
    }

    @Test
    fun `openrouter models come from the catalog cheapest first with unknown-model cell`() {
        val harness = Harness()
        writeStandardOpenRouterCatalog(harness.out)
        assertThat(harness.run("--endpoint", "openrouter", "--axis", "baseline_verbose", "--verbose"))
            .isEqualTo(0)

        // cheap-json, expensive-verbose, noprice (missing price = infinity last)
        assertThat(requests.map { requestModel(it) }).containsExactly(
            "cheap-json", "expensive-verbose", "noprice", ProbeConstants.PROBE_MODEL
        ).inOrder()
        assertThat(requests).hasSize(4)
        assertThat(requests.all { it.path == "/openrouter/v1/audio/transcriptions" }).isTrue()
        assertThat(requests.all { it.headers["authorization"] == "Bearer sk-test-openrouter-123456" })
            .isTrue()
        assertThat(requests.all { it.method == "POST" }).isTrue()

        assertThat(harness.lines).contains(
            "matrix openrouter: 3 models x 1 axes (cap 15.0 USD, spent 0.0)"
        )
        assertThat(harness.lines).contains(
            "  openrouter/cheap-json/baseline_verbose: 200 cost=0.000120"
        )
        assertThat(harness.lines.last()).startsWith("matrix done: 4 requests, 4 rows, ledger total ")

        // the ffprobe fixture metadata seam ran for the OGG fixture
        assertThat(harness.runner.commands.single().first()).isEqualTo("ffprobe")
        assertThat(harness.runner.commands.single().last())
            .isEqualTo(harness.out.resolve("audio/clip_3s.ogg").toString())

        val records = harness.records()
        assertThat(records).hasSize(4)
        val ok = records[0]
        assertThat(ok.get("run").asString).isEqualTo("matrix")
        assertThat(ok.get("provider").asString).isEqualTo("openrouter")
        assertThat(ok.get("host").asString).isEqualTo("openrouter.ai")
        assertThat(ok.get("model").asString).isEqualTo("cheap-json")
        assertThat(ok.get("axis").asString).isEqualTo("baseline_verbose")
        assertThat(ok.get("encoding").asString).isEqualTo("multipart")
        assertThat(ok.get("format").asString).isEqualTo("wav")
        assertThat(ok.get("bytes").asInt).isEqualTo(96_044)
        assertThat(ok.get("durationS").asDouble).isEqualTo(3.0)
        assertThat(ok.getAsJsonObject("params").get("response_format").asString)
            .isEqualTo("verbose_json")
        assertThat(ok.get("httpStatus").asInt).isEqualTo(200)
        assertThat(ok.get("controlStatus").isJsonNull).isTrue()
        assertThat(ok.get("classification").asString).isEqualTo("ok")
        assertThat(ok.get("errorClass").asString).isEqualTo("none")
        assertThat(ok.get("errorText").isJsonNull).isTrue()
        val responseFields = ok.getAsJsonObject("responseFields")
        assertThat(responseFields.get("text").asBoolean).isTrue()
        assertThat(responseFields.get("language").asBoolean).isTrue()
        assertThat(responseFields.get("segments").asBoolean).isFalse()
        assertThat(responseFields.getAsJsonArray("_keys").map { it.asString })
            .containsExactly("language", "text", "usage")
        assertThat(ok.get("usageCostUsd").asDouble).isEqualTo(0.00012)
        assertThat(ok.get("costUsd").asDouble).isEqualTo(0.00012)
        assertThat(ok.get("costSource").asString).isEqualTo("usage.cost")
        assertThat(ok.get("note").asString).isEqualTo("hello world")
        assertThat(ok.get("budgetCapUsd").asDouble).isEqualTo(15.0)
        assertThat(ok.get("cumulativeCostUsd").asDouble).isEqualTo(0.00012)

        val unknown = records.last()
        assertThat(unknown.get("model").asString).isEqualTo(ProbeConstants.PROBE_MODEL)
        assertThat(unknown.get("axis").asString).isEqualTo("error_unknown_model")
        assertThat(unknown.get("encoding").asString).isEqualTo("multipart")
        assertThat(unknown.get("format").asString).isEqualTo("wav")
        assertThat(unknown.get("params").asJsonObject.get("response_format").asString)
            .isEqualTo("verbose_json")
        assertThat(unknown.get("httpStatus").asInt).isEqualTo(400)
        assertThat(unknown.get("classification").asString).isEqualTo("http 400")
        assertThat(unknown.get("errorClass").asString).isEqualTo("bad_request")
        assertThat(unknown.get("errorText").asString)
            .isEqualTo("model not found (code=model_not_found)")
        assertThat(unknown.get("responseFields").isJsonNull).isTrue()
        assertThat(unknown.get("usageCostUsd").isJsonNull).isTrue()
        assertThat(unknown.get("costUsd").asDouble).isEqualTo(0.0)
        assertThat(unknown.get("costSource").asString).isEqualTo("none")
        assertThat(unknown.get("note").isJsonNull).isTrue()
        val unknownBody = requests.last().text
        assertThat(unknownBody).contains("name=\"model\"\r\n\r\n${ProbeConstants.PROBE_MODEL}")
        assertThat(unknownBody).contains("name=\"response_format\"\r\n\r\nverbose_json")
        assertThat(unknownBody).contains("filename=\"audio.wav\"")
        assertThat(unknownBody).contains("Content-Type: audio/wav")
    }

    @Test
    fun `model filter preserves the catalog order`() {
        val harness = Harness()
        writeStandardOpenRouterCatalog(harness.out)
        assertThat(
            harness.run(
                "--endpoint", "openrouter", "--axis", "baseline_verbose",
                "--model", "expensive-verbose,cheap-json"
            )
        ).isEqualTo(0)
        assertThat(harness.lines).contains(
            "matrix openrouter: 2 models x 1 axes (cap 15.0 USD, spent 0.0)"
        )
        assertThat(requests.map { requestModel(it) }).containsExactly(
            "cheap-json", "expensive-verbose", ProbeConstants.PROBE_MODEL
        ).inOrder()
    }

    @Test
    fun `groq uses whisper models by price with the built-in fallback`() {
        val withCatalog = Harness()
        writeSnapshot(
            withCatalog.out, "groq_models.json",
            "{\"data\":[" +
                "{\"id\":\"llama-3.3-70b-versatile\"}," +
                "{\"id\":\"whisper-large-v3\"}," +
                "{\"id\":\"whisper-large-v3-turbo\"}" +
                "]}"
        )
        assertThat(withCatalog.run("--endpoint", "groq", "--axis", "baseline_verbose"))
            .isEqualTo(0)
        assertThat(requests.map { requestModel(it) }).containsExactly(
            "whisper-large-v3-turbo", "whisper-large-v3", ProbeConstants.PROBE_MODEL
        ).inOrder()

        requests.clear()
        val fallback = Harness()
        assertThat(fallback.run("--endpoint", "groq", "--axis", "baseline_verbose"))
            .isEqualTo(0)
        assertThat(requests.map { requestModel(it) }).containsExactly(
            "whisper-large-v3-turbo", "whisper-large-v3", ProbeConstants.PROBE_MODEL
        ).inOrder()
    }

    @Test
    fun `non-catalog endpoints require an explicit model list`() {
        val harness = Harness()
        assertThat(harness.run("--endpoint", "opencode", "--axis", "baseline_verbose"))
            .isEqualTo(0)
        assertThat(harness.lines).contains(
            "matrix opencode: no catalog — pass --model with explicit names — skipped"
        )
        assertThat(harness.lines.last()).isEqualTo(
            "matrix done: 0 requests, 0 rows, ledger total 0.0000 USD"
        )
        assertThat(requests).isEmpty()
        assertThat(Files.exists(harness.out.resolve("matrix.jsonl"))).isFalse()

        assertThat(
            harness.run(
                "--endpoint", "opencode", "--axis", "baseline_verbose",
                "--model", "custom-model"
            )
        ).isEqualTo(0)
        assertThat(requests.map { requestModel(it) }).containsExactly(
            "custom-model", ProbeConstants.PROBE_MODEL
        ).inOrder()
    }

    @Test
    fun `encoding_json sends a base64 input_audio JSON body`() {
        val harness = Harness()
        assertThat(
            harness.run(
                "--endpoint", "groq", "--model", "whisper-large-v3",
                "--axis", "encoding_json"
            )
        ).isEqualTo(0)
        val jsonRequest = requests.first()
        assertThat(jsonRequest.headers["content-type"]).isEqualTo("application/json")
        val payload = JsonParser().parse(jsonRequest.text).asJsonObject
        assertThat(payload.get("model").asString).isEqualTo("whisper-large-v3")
        val audio = payload.getAsJsonObject("input_audio")
        val fixtureBytes = Files.readAllBytes(harness.out.resolve("audio/clip_3s.wav"))
        assertThat(audio.get("data").asString)
            .isEqualTo(Base64.getEncoder().encodeToString(fixtureBytes))
        assertThat(audio.get("format").asString).isEqualTo("wav")

        val record = harness.records().first()
        assertThat(record.get("encoding").asString).isEqualTo("json")
        assertThat(record.get("format").asString).isEqualTo("wav")
        assertThat(record.getAsJsonObject("params").get("encoding").asString).isEqualTo("json")
        assertThat(record.getAsJsonObject("params").get("format").asString).isEqualTo("wav")
    }

    @Test
    fun `openrouter response format override follows the transcription catalog`() {
        val harness = Harness()
        writeStandardOpenRouterCatalog(harness.out)
        assertThat(
            harness.run(
                "--endpoint", "openrouter", "--model", "cheap-json",
                "--axis", "format_ogg,error_bad_format"
            )
        ).isEqualTo(0)
        // cheap-json only accepts json; the unknown-model cell stays verbose_json
        val swept = requests.take(2)
        assertThat(swept[0].text).contains("name=\"response_format\"\r\n\r\njson")
        assertThat(swept[0].text).contains("filename=\"audio.ogg\"")
        assertThat(swept[0].text).contains("Content-Type: audio/ogg")
        assertThat(swept[1].text).contains("name=\"response_format\"\r\n\r\njson")
        assertThat(swept[1].text).contains("filename=\"bad.wav\"")
        assertThat(swept[1].text).contains("Content-Type: audio/wav")
        assertThat(requests.last().text)
            .contains("name=\"response_format\"\r\n\r\nverbose_json")

        val records = harness.records()
        assertThat(records[0].get("axis").asString).isEqualTo("format_ogg")
        assertThat(records[0].get("format").asString).isEqualTo("ogg")
        assertThat(records[0].get("durationS").asDouble).isEqualTo(3.0)
        assertThat(records[0].getAsJsonObject("params").get("response_format").asString)
            .isEqualTo("json")
        assertThat(records[1].get("axis").asString).isEqualTo("error_bad_format")
        assertThat(records[1].get("format").asString).isEqualTo("bad")
        assertThat(records[1].get("durationS").isJsonNull).isTrue()
        assertThat(records[1].getAsJsonObject("params").get("response_format").asString)
            .isEqualTo("json")

        // a model absent from the transcription catalog defaults to verbose_json
        requests.clear()
        val other = Harness()
        writeStandardOpenRouterCatalog(other.out)
        assertThat(
            other.run(
                "--endpoint", "openrouter", "--model", "noprice", "--axis", "format_ogg"
            )
        ).isEqualTo(0)
        assertThat(requests.first().text)
            .contains("name=\"response_format\"\r\n\r\nverbose_json")
    }

    @Test
    fun `budget stop writes not measured rows without sending any request`() {
        val harness = Harness()
        writeStandardOpenRouterCatalog(harness.out)
        assertThat(
            harness.run(
                "--endpoint", "openrouter", "--model", "cheap-json",
                "--axis", "baseline_verbose,encoding_json",
                "--budget-usd", "0"
            )
        ).isEqualTo(0)
        assertThat(requests).isEmpty()
        assertThat(harness.lines).contains(
            "matrix budget cap reached before openrouter/cheap-json/baseline_verbose " +
                "(spent 0.0000 + est 0.000300 > 0.0)"
        )
        assertThat(harness.lines.last())
            .isEqualTo("matrix done: 0 requests, 2 rows, ledger total 0.0000 USD")

        val records = harness.records()
        assertThat(records).hasSize(2)
        for (record in records) {
            assertThat(record.get("classification").asString)
                .isEqualTo("not measured (budget)")
            assertThat(record.get("note").asString)
                .isEqualTo("budget cap reached before request")
            assertThat(record.get("costUsd").asDouble).isEqualTo(0.0)
            assertThat(record.get("costSource").asString).isEqualTo("none")
            assertThat(record.get("httpStatus").isJsonNull).isTrue()
            assertThat(record.get("errorClass").isJsonNull).isTrue()
            assertThat(record.get("errorText").isJsonNull).isTrue()
            assertThat(record.get("format").asString).isEqualTo("wav")
            assertThat(record.get("bytes").asInt).isEqualTo(96_044)
            assertThat(record.get("durationS").asDouble).isEqualTo(3.0)
        }
        assertThat(records[0].get("axis").asString).isEqualTo("baseline_verbose")
        assertThat(records[0].get("encoding").asString).isEqualTo("multipart")
        assertThat(records[1].get("axis").asString).isEqualTo("encoding_json")
        assertThat(records[1].get("encoding").asString).isEqualTo("json")
        // the budget stop also suppresses the per-endpoint unknown-model cell
        assertThat(records.none { it.get("axis").asString == "error_unknown_model" }).isTrue()
    }

    @Test
    fun `missing openrouter catalog snapshot aborts like the harness`() {
        val harness = Harness()
        assertThat(harness.run("--endpoint", "openrouter", "--axis", "baseline_verbose"))
            .isEqualTo(2)
        val path = harness.out.resolve(
            "catalog/openrouter_models_output_modalities_transcription.json"
        )
        assertThat(harness.errors.single())
            .isEqualTo("stt-probe: run the catalog subcommand first ($path missing)")
        assertThat(requests).isEmpty()
    }

    @Test
    fun `provider without credential is skipped`() {
        val harness = Harness(
            authContent = "{\"groq\":{\"key\":\"gsk_testkey12345678\"}}"
        )
        writeSnapshot(
            harness.out, "groq_models.json",
            "{\"data\":[{\"id\":\"whisper-large-v3-turbo\"}]}"
        )
        assertThat(harness.run("--endpoint", "openrouter,groq", "--axis", "baseline_verbose"))
            .isEqualTo(0)
        assertThat(harness.lines).contains("matrix openrouter: no credential — skipped")
        assertThat(requests.map { requestModel(it) }).containsExactly(
            "whisper-large-v3-turbo", ProbeConstants.PROBE_MODEL
        ).inOrder()
    }

    @Test
    fun `error text is redacted centrally on write`() {
        responder = { req ->
            if (req.text.contains(ProbeConstants.PROBE_MODEL)) {
                FakeResponse(
                    400,
                    "{\"error\":{\"message\":\"bad key sk-test-openrouter-123456 rejected\"}}"
                )
            } else {
                FakeResponse(200, "{\"text\":\"ok\"}")
            }
        }
        val harness = Harness()
        writeStandardOpenRouterCatalog(harness.out)
        assertThat(
            harness.run(
                "--endpoint", "openrouter", "--model", "cheap-json",
                "--axis", "baseline_verbose"
            )
        ).isEqualTo(0)
        val raw = Files.readString(harness.out.resolve("matrix.jsonl"))
        assertThat(raw).doesNotContain("sk-test-openrouter-123456")
        val unknown = harness.records().last()
        assertThat(unknown.get("errorText").asString).contains("[REDACTED]")
    }

    companion object {
        private const val DEFAULT_AUTH = """
            {
              "openrouter": {"key": "sk-test-openrouter-123456"},
              "groq": {"key": "gsk_testkey12345678"},
              "opencode": {"key": "sk-test-opencode-123456"}
            }
        """
    }
}
