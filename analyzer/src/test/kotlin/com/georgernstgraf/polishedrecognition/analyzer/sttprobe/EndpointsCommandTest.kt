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
 * #364: `analyzer stt-probe endpoints` against a local fake HTTP server —
 * provider order, mandatory control GET + invalid POST, OAuth single-shot
 * (probe only after a 200 control), 429 retry for API keys, labels incl.
 * `unclear (...)`/`not checked (...)`, missing-credential skip, config errors
 * and the `endpoints.jsonl` record shape.
 */
class EndpointsCommandTest {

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
        mapOf(
            "openrouter" to base("openrouter"),
            "groq" to base("groq"),
            "cortecs" to base("cortecs"),
            "github-copilot" to base("github-copilot")
        )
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
        val delays = mutableListOf<Long>()
        var authPath: Path = writeAuth(
            """
            {
              "custom-provider": {"key": "custom-key-12345678"},
              "groq": {"key": "gsk_testkey12345678"},
              "cortecs": {"refresh": "refresh-only-12345678"},
              "github-copilot": {"access": "access-copilot-12345678",
                                 "refresh": "refresh-copilot-12345678"},
              "openrouter": {"key": "sk-test-openrouter-123456"}
            }
            """.trimIndent()
        )

        fun run(vararg args: String): Int {
            val all = mutableListOf("endpoints", "--out", out.toString())
            all.addAll(args)
            val seams = SttProbeCommand.Seams(
                http = ProbeHttp(OkHttpClient()) { ms -> delays.add(ms) },
                endpoints = endpoints(),
                authPath = authPath,
                print = { lines.add(it) },
                printErr = { errors.add(it) }
            )
            return SttProbeCommand.execute(Args(all), seams)
        }

        fun rawLines(): List<String> =
            Files.readAllLines(out.resolve("endpoints.jsonl"))
                .filter { it.isNotBlank() }

        fun records(): List<com.google.gson.JsonObject> =
            rawLines().map { JsonParser().parse(it).asJsonObject }
    }

    @Test
    fun `provider order, control and probe labels and the record shape`() {
        responder = { req ->
            when {
                req.path == "/openrouter/v1/models" -> FakeResponse(200, "{\"data\":[]}")
                req.path == "/openrouter/v1/audio/transcriptions" ->
                    FakeResponse(400, "{\"error\":{\"message\":\"missing file\",\"code\":\"invalid\"}}")
                req.path == "/groq/v1/models" -> FakeResponse(200, "{\"data\":[]}")
                req.path == "/groq/v1/audio/transcriptions" ->
                    FakeResponse(404, "{\"error\":{\"message\":\"not found\"}}")
                req.path == "/github-copilot/v1/models" ->
                    FakeResponse(401, "{\"error\":{\"message\":\"bad token\"}}")
                else -> FakeResponse(200, "{\"data\":[]}")
            }
        }
        val h = Harness()
        assertThat(h.run()).isEqualTo(0)

        val records = h.records()
        assertThat(records.map { it.get("provider").asString }).containsExactly(
            "openrouter", "groq", "cortecs", "github-copilot", "custom-provider"
        ).inOrder()

        // openrouter: exists via POST 400
        val openrouter = records[0]
        assertThat(openrouter.get("run").asString).isEqualTo("endpoints")
        assertThat(openrouter.get("axis").asString).isEqualTo("endpoint_existence")
        assertThat(openrouter.get("encoding").asString).isEqualTo("none")
        assertThat(openrouter.get("httpStatus").asInt).isEqualTo(400)
        assertThat(openrouter.get("controlStatus").asInt).isEqualTo(200)
        // the control body is passed through extract_error_text (JSON without
        // an `error` member → the raw body, like the harness)
        assertThat(openrouter.get("controlErrorText").asString).isEqualTo("{\"data\":[]}")
        assertThat(openrouter.get("elapsedMs").asInt).isAtLeast(0)
        assertThat(openrouter.get("classification").asString).isEqualTo("exists")
        assertThat(openrouter.get("errorClass").asString).isEqualTo("bad_request")
        assertThat(openrouter.get("errorText").asString).isEqualTo("missing file (code=invalid)")
        assertThat(openrouter.get("note").asString)
            .isEqualTo("structurally invalid POST (empty body, no file part)")
        assertThat(openrouter.get("credentialKind").asString).isEqualTo("api")
        assertThat(openrouter.get("baseUrl").asString).isEqualTo(base("openrouter"))
        assertThat(openrouter.get("costUsd").asDouble).isEqualTo(0.0)
        assertThat(openrouter.get("costSource").asString).isEqualTo("free")
        assertThat(openrouter.get("cumulativeCostUsd").asDouble).isEqualTo(0.0)
        assertThat(openrouter.get("budgetCapUsd").asDouble).isEqualTo(15.0)
        assertThat(openrouter.get("host").asString).isEqualTo("openrouter.ai")
        assertThat(openrouter.has("timestamp")).isTrue()

        // groq: 404 -> no endpoint
        val groq = records[1]
        assertThat(groq.get("classification").asString).isEqualTo("no endpoint")
        assertThat(groq.get("httpStatus").asInt).isEqualTo(404)
        assertThat(groq.get("errorClass").asString).isEqualTo("bad_request")

        // cortecs: no usable credential (refresh only)
        val cortecs = records[2]
        assertThat(cortecs.get("classification").asString).isEqualTo("not measured (no key)")
        assertThat(cortecs.get("errorClass").asString).isEqualTo("config")
        assertThat(cortecs.get("note").asString).isEqualTo("no credential in auth file")

        // github-copilot: OAuth control 401 -> single-shot, probe skipped
        val copilot = records[3]
        assertThat(copilot.get("classification").asString).isEqualTo("not checked (http 401)")
        assertThat(copilot.get("controlStatus").asInt).isEqualTo(401)
        assertThat(copilot.get("credentialKind").asString).isEqualTo("oauth")
        assertThat(copilot.get("note").asString)
            .isEqualTo("OAuth credential: probe skipped (control call not 200)")
        // Python `json.dumps` parity: null-valued keys are present with literal null
        assertThat(copilot.has("errorClass")).isTrue()
        assertThat(copilot.get("errorClass").isJsonNull).isTrue()
        assertThat(copilot.has("httpStatus")).isTrue()
        assertThat(copilot.get("httpStatus").isJsonNull).isTrue()
        assertThat(copilot.has("errorText")).isTrue()
        assertThat(copilot.get("errorText").isJsonNull).isTrue()
        val copilotLine = h.rawLines()[3]
        assertThat(copilotLine).contains("\"httpStatus\":null")
        assertThat(copilotLine).contains("\"errorClass\":null")
        assertThat(copilotLine).contains("\"errorText\":null")

        // custom-provider: no base URL known
        val custom = records[4]
        assertThat(custom.get("classification").asString).isEqualTo("not checked")
        assertThat(custom.get("errorClass").asString).isEqualTo("config")
        assertThat(custom.get("note").asString).isEqualTo("no base URL known")

        // request log: control GET then invalid POST, OAuth never retried, no refresh token
        assertThat(h.requestsPaths()).containsExactly(
            "GET /openrouter/v1/models",
            "POST /openrouter/v1/audio/transcriptions",
            "GET /groq/v1/models",
            "POST /groq/v1/audio/transcriptions",
            "GET /github-copilot/v1/models"
        ).inOrder()
        val post = requests.first { it.method == "POST" && it.path.startsWith("/openrouter") }
        assertThat(post.headers["content-type"]).isEqualTo("text/plain")
        assertThat(post.body).isEmpty()
        assertThat(post.headers["authorization"]).isEqualTo("Bearer sk-test-openrouter-123456")
        assertThat(post.headers["user-agent"]).isEqualTo("stt-probe/1.0 (#332)")
        val copilotGet = requests.first { it.path.startsWith("/github-copilot") }
        assertThat(copilotGet.headers["authorization"])
            .isEqualTo("Bearer access-copilot-12345678")
        assertThat(requests.joinToString(" ") { it.headers.toString() })
            .doesNotContain("refresh-copilot")
        assertThat(requests.joinToString(" ") { it.headers.toString() })
            .doesNotContain("refresh-only-12345678")

        // ledger print lines
        assertThat(h.lines).containsExactly(
            "endpoints ${"openrouter".padEnd(18)} control=200 probe=400 -> exists",
            "endpoints ${"groq".padEnd(18)} control=200 probe=404 -> no endpoint",
            "endpoints ${"github-copilot".padEnd(18)} control=401 probe=None -> not checked (http 401)"
        ).inOrder()
        assertThat(h.errors).isEmpty()
    }

    private fun Harness.requestsPaths(): List<String> {
        val seamRequests = requests.toList()
        return seamRequests.map { "${it.method} ${it.path}" }
    }

    @Test
    fun `an oauth probe after a 200 control is sent once and a 429 is not retried`() {
        responder = { req ->
            if (req.method == "GET") FakeResponse(200, "{\"data\":[]}")
            else FakeResponse(429, "{\"error\":{\"message\":\"slow down\"}}")
        }
        val h = Harness()
        h.authPath = writeAuth(
            "{\"github-copilot\":{\"access\":\"access-copilot-12345678\"}}"
        )
        assertThat(h.run()).isEqualTo(0)
        assertThat(requests.map { "${it.method} ${it.path}" }).containsExactly(
            "GET /github-copilot/v1/models",
            "POST /github-copilot/v1/audio/transcriptions"
        ).inOrder()
        assertThat(h.delays).isEmpty()
        val record = h.records().single()
        assertThat(record.get("classification").asString).isEqualTo("unclear (429)")
        assertThat(record.get("httpStatus").asInt).isEqualTo(429)
        assertThat(record.get("errorClass").asString).isEqualTo("rate_limit")
        assertThat(record.get("errorText").asString).isEqualTo("slow down")
        assertThat(record.get("credentialKind").asString).isEqualTo("oauth")
    }

    @Test
    fun `an api key probe retries a 429 with the clamped Retry-After delay`() {
        var postCalls = 0
        responder = { req ->
            if (req.method == "GET") {
                FakeResponse(200, "{\"data\":[]}")
            } else {
                postCalls++
                if (postCalls == 1) {
                    FakeResponse(429, "{\"error\":{\"message\":\"slow\"}}", mapOf("Retry-After" to "0.5"))
                } else {
                    FakeResponse(400, "{\"error\":{\"message\":\"missing file\"}}")
                }
            }
        }
        val h = Harness()
        h.authPath = writeAuth("{\"groq\":{\"key\":\"gsk_testkey12345678\"}}")
        assertThat(h.run()).isEqualTo(0)
        assertThat(postCalls).isEqualTo(2)
        assertThat(h.delays).containsExactly(1000L)
        val record = h.records().single()
        assertThat(record.get("classification").asString).isEqualTo("exists")
        assertThat(record.get("httpStatus").asInt).isEqualTo(400)
        assertThat(record.get("errorText").asString).isEqualTo("missing file")
    }

    @Test
    fun `network failure reports unclear network and redacts error text`() {
        responder = { req ->
            if (req.method == "GET") FakeResponse(200, "{\"data\":[]}")
            else FakeResponse(500, "boom sk-leak-ABCDEFGHIJKLMNOPQRSTUVWXYZ")
        }
        val h = Harness()
        h.authPath = writeAuth("{\"groq\":{\"key\":\"gsk_testkey12345678\"}}")
        assertThat(h.run()).isEqualTo(0)
        val record = h.records().single()
        assertThat(record.get("classification").asString).isEqualTo("unclear (500)")
        assertThat(record.get("errorClass").asString).isEqualTo("server")
        assertThat(record.get("errorText").asString).contains("[REDACTED]")
        assertThat(record.toString()).doesNotContain("sk-leak-ABCDEFGHIJKLMNOPQRSTUVWXYZ")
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
