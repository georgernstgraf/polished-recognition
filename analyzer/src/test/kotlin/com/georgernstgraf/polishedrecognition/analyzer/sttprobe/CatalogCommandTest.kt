package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

/**
 * #364: `analyzer stt-probe catalog` against a local fake server — the three
 * snapshots (format incl. `indent=1`), `pricing.json` (`sort_keys`, `prompt`/
 * `completion`), `catalog.jsonl` records, the skipped credential-less provider
 * and the redacted body fallback.
 */
class CatalogCommandTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private data class FakeResponse(
        val status: Int,
        val body: String = "",
        val headers: Map<String, String> = emptyMap()
    )

    private data class RecordedRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: ByteArray
    )

    private lateinit var server: HttpServer
    private val requests = mutableListOf<RecordedRequest>()
    private var responder: (RecordedRequest) -> FakeResponse = { FakeResponse(200, "{\"data\":[]}") }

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
            for ((name, value) in resp.headers) exchange.responseHeaders.add(name, value)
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
        mapOf("openrouter" to base("openrouter"), "groq" to base("groq"))
    )

    private fun writeAuth(content: String): Path {
        val file = tmp.newFile("auth-${System.nanoTime()}.json").toPath()
        Files.writeString(file, content)
        return file
    }

    private inner class Harness {
        val out: Path = tmp.newFolder().toPath()
        val lines = mutableListOf<String>()
        val errors = mutableListOf<String>()
        var authPath: Path = writeAuth(
            """
            {
              "openrouter": {"key": "sk-test-openrouter-123456"},
              "groq": {"key": "gsk_testkey12345678"}
            }
            """.trimIndent()
        )

        fun run(vararg args: String): Int {
            val all = mutableListOf("catalog", "--out", out.toString())
            all.addAll(args)
            val seams = SttProbeCommand.Seams(
                http = ProbeHttp(OkHttpClient()),
                endpoints = endpoints(),
                authPath = authPath,
                print = { lines.add(it) },
                printErr = { errors.add(it) }
            )
            return SttProbeCommand.execute(Args(all), seams)
        }

        fun rawLines(): List<String> =
            Files.readAllLines(out.resolve("catalog.jsonl"))
                .filter { it.isNotBlank() }

        fun records(): List<com.google.gson.JsonObject> =
            rawLines().map { JsonParser().parse(it).asJsonObject }
    }

    private fun happyResponder(): (RecordedRequest) -> FakeResponse = { req ->
        when {
            req.path == "/openrouter/v1/audio/transcriptions/models" ->
                FakeResponse(200, "{\"data\":[{\"id\":\"m1\"},{\"id\":\"m2\"}]}")
            req.path == "/openrouter/v1/models?output_modalities=transcription" ->
                FakeResponse(
                    200,
                    "{\"data\":[" +
                        "{\"id\":\"m1\",\"pricing\":{\"prompt\":\"0.0001\",\"completion\":\"0.0002\"}}," +
                        "{\"id\":\"m2\",\"pricing\":{\"prompt\":null}}" +
                        "]}"
                )
            req.path == "/groq/v1/models" ->
                FakeResponse(200, "{\"data\":[{\"id\":\"whisper-large-v3\"}]}")
            else -> FakeResponse(404, "{\"error\":{\"message\":\"nope\"}}")
        }
    }

    @Test
    fun `snapshots, pricing json and catalog jsonl records`() {
        responder = happyResponder()
        val h = Harness()
        assertThat(h.run()).isEqualTo(0)
        assertThat(h.errors).isEmpty()

        val catalogDir = h.out.resolve("catalog")
        val audioCatalog = catalogDir.resolve("openrouter_audio_transcriptions_models.json")
        val transcription = catalogDir.resolve("openrouter_models_output_modalities_transcription.json")
        val groqModels = catalogDir.resolve("groq_models.json")
        assertThat(audioCatalog.toFile().exists()).isTrue()
        assertThat(transcription.toFile().exists()).isTrue()
        assertThat(groqModels.toFile().exists()).isTrue()

        val transcriptionText = Files.readString(transcription)
        assertThat(transcriptionText).startsWith("{\n \"retrievedAt\": \"")
        assertThat(transcriptionText).doesNotContain("\r")
        val transcriptionSnapshot = JsonParser().parse(transcriptionText).asJsonObject
        assertThat(transcriptionSnapshot.get("retrievedAt").asString)
            .matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z")
        assertThat(transcriptionSnapshot.get("url").asString)
            .isEqualTo("${base("openrouter")}/models?output_modalities=transcription")
        assertThat(transcriptionSnapshot.get("httpStatus").asInt).isEqualTo(200)
        assertThat(transcriptionSnapshot.get("itemCount").asInt).isEqualTo(2)
        assertThat(transcriptionSnapshot.get("label").asString)
            .isEqualTo("transcription-filtered model list")
        assertThat(transcriptionSnapshot.getAsJsonObject("body").getAsJsonArray("data")).hasSize(2)
        // Python json.dumps(indent=1): one-space indentation, ": " separator
        assertThat(transcriptionText).contains("\n \"body\": {\n  \"data\": [\n   {\n    \"id\": \"m1\"")
        assertThat(transcriptionText).doesNotContain("\n\n")

        val audioSnapshot = JsonParser().parse(Files.readString(audioCatalog)).asJsonObject
        assertThat(audioSnapshot.get("url").asString)
            .isEqualTo("${base("openrouter")}/audio/transcriptions/models")
        assertThat(audioSnapshot.get("itemCount").asInt).isEqualTo(2)
        assertThat(audioSnapshot.get("label").asString).isEqualTo("audio transcription catalog")

        val groqSnapshot = JsonParser().parse(Files.readString(groqModels)).asJsonObject
        assertThat(groqSnapshot.get("url").asString).isEqualTo("${base("groq")}/models")
        assertThat(groqSnapshot.get("itemCount").asInt).isEqualTo(1)
        assertThat(groqSnapshot.get("label").asString).isEqualTo("model list")

        // pricing.json: sorted keys, indent=1, Python float repr, null preserved
        val pricingText = Files.readString(h.out.resolve("pricing.json"))
        assertThat(pricingText).isEqualTo(
            "{\n" +
                " \"m1\": {\n" +
                "  \"completion\": \"0.0002\",\n" +
                "  \"prompt\": 0.0001\n" +
                " },\n" +
                " \"m2\": {\n" +
                "  \"completion\": null,\n" +
                "  \"prompt\": null\n" +
                " }\n" +
                "}"
        )

        val records = h.records()
        assertThat(records).hasSize(3)
        assertThat(records.map { it.get("provider").asString })
            .containsExactly("openrouter", "openrouter", "groq").inOrder()
        val first = records[0]
        assertThat(first.get("run").asString).isEqualTo("catalog")
        assertThat(first.get("axis").asString).isEqualTo("catalog")
        assertThat(first.get("encoding").asString).isEqualTo("none")
        assertThat(first.get("httpStatus").asInt).isEqualTo(200)
        assertThat(first.get("classification").asString).isEqualTo("ok")
        assertThat(first.get("errorClass").asString).isEqualTo("none")
        // Python `json.dumps` parity: null-valued keys are present with literal null
        assertThat(first.has("errorText")).isTrue()
        assertThat(first.get("errorText").isJsonNull).isTrue()
        assertThat(first.has("model")).isTrue()
        assertThat(first.get("model").isJsonNull).isTrue()
        val firstLine = h.rawLines()[0]
        assertThat(firstLine).contains("\"model\":null")
        assertThat(firstLine).contains("\"durationS\":null")
        assertThat(firstLine).contains("\"errorText\":null")
        assertThat(firstLine).contains("\"responseFields\":null")
        assertThat(firstLine).contains("\"usageCostUsd\":null")
        assertThat(firstLine).contains("\"controlStatus\":null")
        assertThat(first.get("costUsd").asDouble).isEqualTo(0.0)
        assertThat(first.get("costSource").asString).isEqualTo("free")
        assertThat(first.get("cumulativeCostUsd").asDouble).isEqualTo(0.0)
        assertThat(first.get("note").asString)
            .isEqualTo("audio transcription catalog: 2 items, snapshot openrouter_audio_transcriptions_models.json")
        assertThat(first.get("baseUrl").asString)
            .isEqualTo("${base("openrouter")}/audio/transcriptions/models")
        assertThat(first.get("elapsedMs").asInt).isAtLeast(0)
        assertThat(records[1].get("note").asString)
            .isEqualTo("transcription-filtered model list: 2 items, snapshot openrouter_models_output_modalities_transcription.json")
        assertThat(records[2].get("note").asString)
            .isEqualTo("model list: 1 items, snapshot groq_models.json")

        assertThat(h.lines).containsExactly(
            "catalog ${"openrouter".padEnd(11)} audio transcription catalog: status=200 items=2 " +
                "-> catalog/openrouter_audio_transcriptions_models.json",
            "catalog ${"openrouter".padEnd(11)} transcription-filtered model list: status=200 items=2 " +
                "-> catalog/openrouter_models_output_modalities_transcription.json",
            "catalog ${"groq".padEnd(11)} model list: status=200 items=1 -> catalog/groq_models.json"
        ).inOrder()

        // requests: bearer token from the auth file, all GET
        assertThat(requests.map { "${it.method} ${it.path}" }).containsExactly(
            "GET /openrouter/v1/audio/transcriptions/models",
            "GET /openrouter/v1/models?output_modalities=transcription",
            "GET /groq/v1/models"
        ).inOrder()
        assertThat(requests[0].headers["authorization"]).isEqualTo("Bearer sk-test-openrouter-123456")
        assertThat(requests[2].headers["authorization"]).isEqualTo("Bearer gsk_testkey12345678")
    }

    @Test
    fun `a credential-less provider is skipped without network access`() {
        responder = happyResponder()
        val h = Harness()
        h.authPath = writeAuth("{\"openrouter\":{\"key\":\"sk-test-openrouter-123456\"}}")
        assertThat(h.run()).isEqualTo(0)
        assertThat(h.lines.last()).isEqualTo("catalog groq skipped: no credential")
        assertThat(h.out.resolve("catalog").resolve("groq_models.json").toFile().exists()).isFalse()
        assertThat(h.records()).hasSize(2)
        assertThat(requests.map { it.path }).containsExactly(
            "/openrouter/v1/audio/transcriptions/models",
            "/openrouter/v1/models?output_modalities=transcription"
        ).inOrder()
    }

    @Test
    fun `an error body falls back to redacted text and is classified`() {
        responder = { FakeResponse(500, "server broke sk-test-openrouter-123456") }
        val h = Harness()
        h.authPath = writeAuth("{\"openrouter\":{\"key\":\"sk-test-openrouter-123456\"}}")
        assertThat(h.run()).isEqualTo(0)
        val snapshotText = Files.readString(
            h.out.resolve("catalog").resolve("openrouter_audio_transcriptions_models.json")
        )
        assertThat(snapshotText).contains("\"httpStatus\": 500")
        assertThat(snapshotText).contains("\"itemCount\": null")
        assertThat(snapshotText).contains("\"body\": \"server broke [REDACTED]\"")
        assertThat(snapshotText).doesNotContain("sk-test-openrouter-123456")

        val record = h.records().first()
        assertThat(record.get("classification").asString).isEqualTo("http 500")
        assertThat(record.get("errorClass").asString).isEqualTo("server")
        assertThat(record.get("errorText").asString).isEqualTo("server broke [REDACTED]")
        assertThat(record.get("note").asString)
            .isEqualTo("audio transcription catalog: None items, snapshot openrouter_audio_transcriptions_models.json")
        assertThat(Files.exists(h.out.resolve("pricing.json"))).isFalse()
    }

    @Test
    fun `missing credentials file and invalid options fail with exit code 2`() {
        val h = Harness()
        h.authPath = tmp.root.toPath().resolve("no-such-auth.json")
        assertThat(h.run()).isEqualTo(2)
        assertThat(h.errors.single()).contains("missing credentials file")

        val h2 = Harness()
        assertThat(h2.run("--timeout", "nope")).isEqualTo(2)
        assertThat(h2.errors.single()).contains("invalid --timeout nope")

        val h3 = Harness()
        assertThat(h3.run("--budget-usd", "nope")).isEqualTo(2)
        assertThat(h3.errors.single()).contains("invalid --budget-usd nope")
    }

}
