package com.georgernstgraf.polishedrecognition.analyzer.drift

import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Auth
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Fixtures
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Labels
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Pricing
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProbeConstants
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProbeHttp
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProbeRedaction
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProviderEndpoints
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.RunResult
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Runner
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.deriveEndpointLabel
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.errorClass
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.extractErrorText
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.responseFieldsOf
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.textSampleOf
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.usageCostFromBody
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
import java.util.Base64
import java.util.Locale

/**
 * #363: the drift measurement (`LiveMeasure` port) against a local fake HTTP
 * server — multipart field order/filenames/media types, JSON `input_audio`,
 * headers, 429 retry with Retry-After (API keys) and OAuth single-shot,
 * response fields, labels, error classes, budget stop, calibration and the
 * OpenRouter derived `response_format`.
 */
class DriftMeasureTest {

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
    private var responder: (RecordedRequest) -> FakeResponse = { FakeResponse(200, "{\"text\":\"ok\"}") }

    @Before
    fun startServer() {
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
    }

    private fun base(provider: String): String =
        "http://127.0.0.1:${server.address.port}/$provider/v1"

    private fun endpoints(): ProviderEndpoints = ProviderEndpoints(
        mapOf(
            "openrouter" to base("openrouter"),
            "groq" to base("groq"),
            "opencode" to base("opencode"),
            "github-copilot" to base("github-copilot")
        )
    )

    private fun authFile(): Path {
        val file = tmp.root.toPath().resolve("auth.json")
        Files.writeString(
            file,
            """
            {
              "openrouter": {"key": "sk-test-openrouter-123456"},
              "groq": {"key": "gsk_testkey12345678"},
              "opencode": {"access": "access-opencode-12345678"},
              "github-copilot": {"access": "access-copilot-12345678",
                                 "refresh": "refresh-copilot-12345678"}
            }
            """.trimIndent()
        )
        return file
    }

    private fun auth(): Auth = Auth.load(authFile())

    private fun newWorkDir(): Path = tmp.newFolder().toPath()

    private fun measure(
        baseline: Map<FingerprintKey, FingerprintCell>,
        workDir: Path = newWorkDir(),
        budget: Double = 5.0,
        sleep: (Long) -> Unit = {},
        runner: Runner = com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProcessRunner()
    ): DriftMeasure = DriftMeasure(
        workDir = workDir,
        baseline = baseline,
        auth = auth(),
        timeout = 10.0,
        budgetUsd = budget,
        http = ProbeHttp(OkHttpClient(), sleep),
        endpoints = endpoints(),
        runner = runner
    )

    private data class Part(
        val name: String?,
        val filename: String?,
        val contentType: String?,
        val data: ByteArray
    )

    private fun parts(req: RecordedRequest): List<Part> {
        val contentType = req.headers.getValue("content-type")
        val boundary = contentType.substringAfter("boundary=")
        val text = String(req.body, Charsets.ISO_8859_1)
        val delimiter = "--$boundary"
        val segments = text.split(delimiter)
        val out = mutableListOf<Part>()
        for (segment in segments.drop(1)) {
            if (segment.startsWith("--")) break
            val withoutLead = segment.removePrefix("\r\n")
            val headerEnd = withoutLead.indexOf("\r\n\r\n")
            val headerBlock = withoutLead.substring(0, headerEnd)
            var data = withoutLead.substring(headerEnd + 4)
            if (data.endsWith("\r\n")) data = data.dropLast(2)
            var name: String? = null
            var filename: String? = null
            var partType: String? = null
            for (line in headerBlock.split("\r\n")) {
                if (line.startsWith("Content-Disposition:")) {
                    name = Regex("name=\"([^\"]*)\"").find(line)?.groupValues?.get(1)
                    filename = Regex("filename=\"([^\"]*)\"").find(line)?.groupValues?.get(1)
                }
                if (line.startsWith("Content-Type:")) partType = line.substringAfter(":").trim()
            }
            out.add(Part(name, filename, partType, data.toByteArray(Charsets.ISO_8859_1)))
        }
        return out
    }

    private fun lastRecord(workDir: Path, file: String = "fingerprint.jsonl"): String =
        Files.readAllLines(workDir.resolve(file)).last()

    @Test
    fun `multipart sends model first, axis fields and the probe file last with the probe headers`() {
        val key = FingerprintKey("groq", "m", "baseline_verbose")
        val baseline = mapOf(key to FingerprintCell("200", "ok", "none", "text"))
        responder = { FakeResponse(200, "{\"text\":\"hello\",\"language\":\"en\"}") }
        val workDir = newWorkDir()
        val cell = measure(baseline, workDir).measure(key)

        assertThat(cell).isEqualTo(FingerprintCell("200", "ok", "none", "language,text"))
        assertThat(requests).hasSize(1)
        val request = requests[0]
        assertThat(request.method).isEqualTo("POST")
        assertThat(request.path).isEqualTo("/groq/v1/audio/transcriptions")
        assertThat(request.headers["user-agent"]).isEqualTo("stt-probe/1.0 (#332)")
        assertThat(request.headers["accept"]).isEqualTo("application/json")
        assertThat(request.headers["authorization"]).isEqualTo("Bearer gsk_testkey12345678")
        val contentType = request.headers.getValue("content-type")
        assertThat(contentType).startsWith("multipart/form-data; boundary=----sttprobe")
        val boundary = contentType.substringAfter("boundary=")
        assertThat(boundary.removePrefix("----sttprobe")).matches("[0-9a-f]{32}")

        val parts = parts(request)
        assertThat(parts).hasSize(3)
        assertThat(parts[0].name).isEqualTo("model")
        assertThat(String(parts[0].data, Charsets.UTF_8)).isEqualTo("m")
        assertThat(parts[1].name).isEqualTo("response_format")
        assertThat(String(parts[1].data, Charsets.UTF_8)).isEqualTo("verbose_json")
        val file = parts[2]
        assertThat(file.name).isEqualTo("file")
        assertThat(file.filename).isEqualTo("audio.wav")
        assertThat(file.contentType).isEqualTo("audio/wav")
        assertThat(file.data).isEqualTo(Fixtures.probeWavBytes())
    }

    @Test
    fun `json encoding cell sends base64 input_audio and records usage cost`() {
        val key = FingerprintKey("groq", "m", "encoding_json")
        val baseline = mapOf(key to FingerprintCell("200", "ok", "none", "text"))
        responder = { FakeResponse(200, "{\"text\":\"x\",\"usage\":{\"cost\":0.0005}}") }
        val workDir = newWorkDir()
        val cell = measure(baseline, workDir).measure(key)

        assertThat(cell.status).isEqualTo("200")
        assertThat(requests).hasSize(1)
        val request = requests[0]
        assertThat(request.headers["content-type"]).isEqualTo("application/json")
        val json = JsonParser().parse(String(request.body, Charsets.UTF_8)).asJsonObject
        assertThat(json.get("model").asString).isEqualTo("m")
        val inputAudio = json.getAsJsonObject("input_audio")
        assertThat(inputAudio.get("format").asString).isEqualTo("wav")
        assertThat(Base64.getDecoder().decode(inputAudio.get("data").asString))
            .isEqualTo(Fixtures.probeWavBytes())

        val record = JsonParser().parse(lastRecord(workDir)).asJsonObject
        assertThat(record.get("axis").asString).isEqualTo("encoding_json")
        assertThat(record.get("encoding").asString).isEqualTo("json")
        assertThat(record.get("costUsd").asDouble).isEqualTo(0.0005)
        assertThat(record.get("usageCostUsd").asDouble).isEqualTo(0.0005)
        assertThat(record.get("costSource").asString).isEqualTo("usage.cost")
    }

    @Test
    fun `endpoint existence probes the control then the invalid POST and labels exists`() {
        val key = FingerprintKey("groq", "", "endpoint_existence")
        val baseline = mapOf(key to FingerprintCell("400", "exists", "bad_request", ""))
        responder = { req ->
            if (req.method == "GET") FakeResponse(200, "{\"data\":[]}")
            else FakeResponse(400, "{\"error\":{\"message\":\"missing file\",\"code\":\"invalid\"}}")
        }
        val workDir = newWorkDir()
        val cell = measure(baseline, workDir).measure(key)

        assertThat(cell).isEqualTo(FingerprintCell("400", "exists", "bad_request", ""))
        assertThat(requests).hasSize(2)
        assertThat(requests[0].method).isEqualTo("GET")
        assertThat(requests[0].path).isEqualTo("/groq/v1/models")
        assertThat(requests[1].method).isEqualTo("POST")
        assertThat(requests[1].path).isEqualTo("/groq/v1/audio/transcriptions")
        assertThat(requests[1].headers["content-type"]).isEqualTo("text/plain")
        assertThat(requests[1].body).isEmpty()

        val record = JsonParser().parse(lastRecord(workDir)).asJsonObject
        assertThat(record.get("controlStatus").asInt).isEqualTo(200)
        assertThat(record.get("credentialKind").asString).isEqualTo("api")
        assertThat(record.get("baseUrl").asString).isEqualTo(base("groq"))
        assertThat(record.get("errorText").asString).isEqualTo("missing file (code=invalid)")
        assertThat(record.get("costSource").asString).isEqualTo("free")
        assertThat(record.get("classification").asString).isEqualTo("exists")
    }

    @Test
    fun `oauth endpoint existence is single-shot and skips the probe on a non-200 control`() {
        val key = FingerprintKey("github-copilot", "", "endpoint_existence")
        val baseline = mapOf(key to FingerprintCell("404", "no endpoint", "bad_request", ""))
        responder = { FakeResponse(401, "{\"error\":{\"message\":\"bad token\"}}") }
        val workDir = newWorkDir()
        val cell = measure(baseline, workDir).measure(key)

        assertThat(cell).isEqualTo(
            FingerprintCell("", "not checked (http 401)", "", "")
        )
        // single-shot: the control 401 is NOT retried and the probe is skipped
        assertThat(requests).hasSize(1)
        assertThat(requests[0].method).isEqualTo("GET")
        assertThat(requests[0].headers["authorization"])
            .isEqualTo("Bearer access-copilot-12345678")
        assertThat(requests[0].headers.values.joinToString(" ")).doesNotContain("refresh-copilot")
        val record = JsonParser().parse(lastRecord(workDir)).asJsonObject
        assertThat(record.get("credentialKind").asString).isEqualTo("oauth")
        assertThat(record.get("note").asString)
            .isEqualTo("OAuth credential: probe skipped (control call not 200)")
    }

    @Test
    fun `oauth probe after a 200 control is sent once - a 429 is not retried`() {
        val key = FingerprintKey("github-copilot", "", "endpoint_existence")
        val baseline = mapOf(key to FingerprintCell("404", "no endpoint", "bad_request", ""))
        responder = { req ->
            if (req.method == "GET") FakeResponse(200, "{\"data\":[]}")
            else FakeResponse(429, "{\"error\":{\"message\":\"slow down\"}}")
        }
        val workDir = newWorkDir()
        val cell = measure(baseline, workDir).measure(key)

        assertThat(requests).hasSize(2)
        assertThat(cell.status).isEqualTo("429")
        assertThat(cell.classification).isEqualTo("unclear (429)")
        assertThat(cell.errorClass).isEqualTo("rate_limit")
    }

    @Test
    fun `api key 429 is retried up to twice with Retry-After clamped to 1 to 60 seconds`() {
        val sleeps = mutableListOf<Long>()
        var attempts = 0
        responder = { _ ->
            attempts++
            if (attempts <= 2) FakeResponse(429, "{}", mapOf("Retry-After" to "1"))
            else FakeResponse(200, "{\"data\":[]}")
        }
        val http = ProbeHttp(OkHttpClient(), { sleeps.add(it) })
        val result = http.requestWithRetry("GET", base("groq") + "/models", "token-12345678", timeout = 5.0)
        assertThat(result.status).isEqualTo(200)
        assertThat(requests).hasSize(3)
        assertThat(sleeps).containsExactly(1000L, 1000L).inOrder()

        // exhaust the retries: always 429 -> three requests total, clamped waits
        val sleepBig = mutableListOf<Long>()
        val count = intArrayOf(0)
        responder = { _ ->
            count[0]++
            FakeResponse(429, "{}", mapOf("Retry-After" to "999"))
        }
        val httpBig = ProbeHttp(OkHttpClient(), { sleepBig.add(it) })
        val exhausted = httpBig.requestWithRetry("GET", base("groq") + "/models", "t", timeout = 5.0)
        assertThat(exhausted.status).isEqualTo(429)
        assertThat(sleepBig).containsExactly(60_000L, 60_000L).inOrder()

        val sleepLow = mutableListOf<Long>()
        responder = { _ -> FakeResponse(429, "{}", mapOf("Retry-After" to "0")) }
        val httpLow = ProbeHttp(OkHttpClient(), { sleepLow.add(it) })
        httpLow.requestWithRetry("GET", base("groq") + "/models", "t", timeout = 5.0)
        assertThat(sleepLow).containsExactly(1000L, 1000L).inOrder()

        val sleepInvalid = mutableListOf<Long>()
        responder = { _ -> FakeResponse(429, "{}", mapOf("Retry-After" to "soon")) }
        ProbeHttp(OkHttpClient(), { sleepInvalid.add(it) })
            .requestWithRetry("GET", base("groq") + "/models", "t", timeout = 5.0)
        assertThat(sleepInvalid).containsExactly(5000L, 5000L).inOrder()

        val sleepMissing = mutableListOf<Long>()
        responder = { _ -> FakeResponse(429, "{}") }
        ProbeHttp(OkHttpClient(), { sleepMissing.add(it) })
            .requestWithRetry("GET", base("groq") + "/models", "t", timeout = 5.0)
        assertThat(sleepMissing).containsExactly(5000L, 5000L).inOrder()
    }

    @Test
    fun `error_unknown_model sends the three second probe slice`() {
        val key = FingerprintKey("groq", ProbeConstants.PROBE_MODEL, "error_unknown_model")
        val baseline = mapOf(key to FingerprintCell("404", "http 404", "bad_request", ""))
        responder = { FakeResponse(404, "{\"error\":{\"message\":\"No such model\"}}") }
        val workDir = newWorkDir()
        val cell = measure(baseline, workDir).measure(key)

        assertThat(cell).isEqualTo(FingerprintCell("404", "http 404", "bad_request", ""))
        assertThat(requests).hasSize(1)
        val parts = parts(requests[0])
        assertThat(String(parts[0].data, Charsets.UTF_8)).isEqualTo(ProbeConstants.PROBE_MODEL)
        val file = parts.last()
        assertThat(file.filename).isEqualTo("audio.wav")
        assertThat(file.contentType).isEqualTo("audio/wav")
        assertThat(file.data.size).isEqualTo(96_044)
        assertThat(Files.size(workDir.resolve("audio/probe_slice_3s.wav"))).isEqualTo(96_044)
        val record = JsonParser().parse(lastRecord(workDir)).asJsonObject
        assertThat(record.get("axis").asString).isEqualTo("error_unknown_model")
        assertThat(record.get("format").asString).isEqualTo("wav")
        assertThat(record.get("durationS").asDouble).isEqualTo(3.0)
        assertThat(record.get("costUsd").asDouble).isEqualTo(0.0)
        assertThat(record.get("costSource").asString).isEqualTo("none")
    }

    @Test
    fun `budget stop records not measured budget without sending a request`() {
        val key = FingerprintKey("groq", "m", "baseline_verbose")
        val baseline = mapOf(key to FingerprintCell("200", "ok", "none", "text"))
        val workDir = newWorkDir()
        val cell = measure(baseline, workDir, budget = 0.0).measure(key)

        assertThat(cell).isEqualTo(FingerprintCell("", Labels.NOT_MEASURED_BUDGET, "config", ""))
        assertThat(requests).isEmpty()
        val record = JsonParser().parse(lastRecord(workDir)).asJsonObject
        assertThat(record.get("classification").asString).isEqualTo("not measured (budget)")
        assertThat(record.get("note").asString).isEqualTo("budget cap reached before request")
        val ledger = JsonParser().parse(Files.readString(workDir.resolve("ledger.json"))).asJsonObject
        assertThat(ledger.get("capUsd").asDouble).isEqualTo(0.0)
        assertThat(ledger.get("totalUsd").asDouble).isEqualTo(0.0)
    }

    @Test
    fun `openrouter calibration uses usage cost and persists the pricing table`() {
        val key = FingerprintKey("openrouter", "m", "baseline_verbose")
        val baseline = mapOf(key to FingerprintCell("200", "ok", "none", "text"))
        responder = { FakeResponse(200, "{\"text\":\"hi\",\"usage\":{\"cost\":0.00012}}") }
        val workDir = newWorkDir()
        measure(baseline, workDir).measure(key)

        val record = JsonParser().parse(lastRecord(workDir)).asJsonObject
        assertThat(record.get("costUsd").asDouble).isEqualTo(0.00012)
        assertThat(record.get("costSource").asString).isEqualTo("usage.cost")
        val pricing = Pricing(workDir)
        val perS = pricing.pricePerS("openrouter", "m")
        assertThat(perS).isNotNull()
        val duration = Fixtures.wavParams(Fixtures.probeWavBytes()).second
        assertThat(perS!!).isEqualTo(com.georgernstgraf.polishedrecognition.analyzer.sttprobe.roundTo(0.00012 / duration, 10))
    }

    @Test
    fun `pricing table, estimate and calibration match the harness rules`() {
        val dir = newWorkDir()
        Files.writeString(
            dir.resolve("pricing.json"),
            "{\"m\":{\"prompt\":0.002},\"n\":{\"prompt\":null}}"
        )
        val pricing = Pricing(dir)
        assertThat(pricing.pricePerS("openrouter", "m")).isEqualTo(0.002)
        assertThat(pricing.pricePerS("openrouter", "n")).isNull()
        assertThat(pricing.pricePerS("openrouter", "missing")).isNull()
        assertThat(pricing.pricePerS("opencode", "m")).isNull()
        assertThat(pricing.estimate("openrouter", "m", 3.0)).isEqualTo(0.006)
        assertThat(pricing.estimate("openrouter", "n", 3.0)).isEqualTo(0.03)
        assertThat(pricing.estimate("groq", "whisper-large-v3", 3600.0)).isEqualTo(0.111)
        assertThat(pricing.estimate("groq", "whisper-large-v3-turbo", 3600.0)).isEqualTo(0.04)
        assertThat(pricing.estimate("groq", "unknown-model", 2.0)).isEqualTo(0.02)

        pricing.calibrate("openrouter", "m", 0.001, 2.0)
        assertThat(pricing.pricePerS("openrouter", "m")).isEqualTo(0.0005)
        // calibration is a no-op for other providers and non-positive inputs
        pricing.calibrate("groq", "whisper-large-v3", 0.001, 2.0)
        assertThat(pricing.pricePerS("groq", "whisper-large-v3")).isEqualTo(0.111 / 3600.0)
        pricing.calibrate("openrouter", "m", 0.0, 2.0)
        assertThat(pricing.pricePerS("openrouter", "m")).isEqualTo(0.0005)
        // persisted for the next Pricing instance
        assertThat(Pricing(dir).pricePerS("openrouter", "m")).isEqualTo(0.0005)
    }

    @Test
    fun `openrouter derived response_format drives the ogg and bad-format cells`() {
        val jsonKey = FingerprintKey("openrouter", "m", "response_format_json")
        val verboseKey = FingerprintKey("openrouter", "m", "baseline_verbose")
        val oggKey = FingerprintKey("openrouter", "m", "format_ogg")
        val badKey = FingerprintKey("openrouter", "m", "error_bad_format")
        val baseline = mapOf(
            jsonKey to FingerprintCell("200", "ok", "none", "text"),
            verboseKey to FingerprintCell("400", "http 400", "bad_request", ""),
            oggKey to FingerprintCell("200", "ok", "none", "text"),
            badKey to FingerprintCell("400", "http 400", "bad_request", "")
        )
        responder = { FakeResponse(200, "{\"text\":\"ok\"}") }
        val workDir = newWorkDir()
        val measure = measure(baseline, workDir, budget = 10.0)
        measure.measure(oggKey)
        val oggParts = parts(requests[0])
        assertThat(String(oggParts.first { it.name == "response_format" }.data, Charsets.UTF_8))
            .isEqualTo("json")
        val oggFile = oggParts.last()
        assertThat(oggFile.filename).isEqualTo("audio.ogg")
        assertThat(oggFile.contentType).isEqualTo("audio/ogg")
        assertThat(oggFile.data).isEqualTo(Fixtures.probeOggBytes())

        measure.measure(badKey)
        val badParts = parts(requests[1])
        assertThat(String(badParts.first { it.name == "response_format" }.data, Charsets.UTF_8))
            .isEqualTo("json")
        val badFile = badParts.last()
        assertThat(badFile.filename).isEqualTo("bad.wav")
        assertThat(badFile.contentType).isEqualTo("audio/wav")
        assertThat(badFile.data).isEqualTo(Fixtures.badWavBytes())
        val records = Files.readAllLines(workDir.resolve("fingerprint.jsonl"))
        assertThat(JsonParser().parse(records[0]).asJsonObject.get("format").asString).isEqualTo("ogg")
        assertThat(JsonParser().parse(records[1]).asJsonObject.get("format").asString).isEqualTo("bad")
    }

    @Test
    fun `bound probes send the 300 second OGG and the 25 MiB WAV`() {
        val durationKey = FingerprintKey("groq", "m", "limit_duration_bound")
        val bytesKey = FingerprintKey("groq", "m", "limit_bytes_bound")
        val baseline = mapOf(
            durationKey to FingerprintCell("200", "ok", "none", "text"),
            bytesKey to FingerprintCell("200", "ok", "none", "text")
        )
        val commands = mutableListOf<List<String>>()
        val runner = object : Runner {
            override fun run(
                command: List<String>,
                stdin: String?,
                directory: Path?,
                timeoutSeconds: Long
            ): RunResult {
                commands.add(command)
                // fake ffmpeg: write the target OGG path (last argument)
                Files.write(Path.of(command.last()), "OggS-fake".toByteArray())
                return RunResult(0, "", "")
            }
        }
        responder = { FakeResponse(200, "{\"text\":\"ok\"}") }
        val workDir = newWorkDir()
        val measure = measure(baseline, workDir, budget = 10.0, runner = runner)

        val durationCell = measure.measure(durationKey)
        assertThat(durationCell.status).isEqualTo("200")
        assertThat(commands).hasSize(1)
        assertThat(commands[0].first()).isEqualTo("ffmpeg")
        assertThat(commands[0]).contains("-c:a")
        assertThat(commands[0][commands[0].indexOf("-i") + 1])
            .endsWith("dur_300.0s.wav")
        assertThat(commands[0].last()).endsWith("dur_300.0s.ogg")
        val durationParts = parts(requests[0])
        assertThat(String(durationParts.first { it.name == "model" }.data, Charsets.UTF_8))
            .isEqualTo("m")
        assertThat(String(durationParts.first { it.name == "response_format" }.data, Charsets.UTF_8))
            .isEqualTo("verbose_json")
        val oggFile = durationParts.last()
        assertThat(oggFile.filename).isEqualTo("audio.ogg")
        assertThat(oggFile.contentType).isEqualTo("audio/ogg")
        assertThat(String(oggFile.data, Charsets.UTF_8)).isEqualTo("OggS-fake")
        val durationRecord = JsonParser().parse(lastRecord(workDir, "limits.jsonl")).asJsonObject
        assertThat(durationRecord.get("axis").asString).isEqualTo("limit_duration_bound")
        assertThat(durationRecord.get("format").asString).isEqualTo("ogg")
        assertThat(durationRecord.get("durationS").asDouble).isEqualTo(300.0)
        assertThat(durationRecord.get("note").asString).isEqualTo("upper bound probe at 300.0")

        val bytesCell = measure.measure(bytesKey)
        assertThat(bytesCell.status).isEqualTo("200")
        val bytesParts = parts(requests[1])
        val wavFile = bytesParts.last()
        assertThat(wavFile.filename).isEqualTo("audio.wav")
        assertThat(wavFile.contentType).isEqualTo("audio/wav")
        assertThat(wavFile.data.size).isEqualTo(26_214_400)
        assertThat(String(wavFile.data, 0, 4, Charsets.US_ASCII)).isEqualTo("RIFF")
        val bytesRecord = JsonParser().parse(lastRecord(workDir, "limits.jsonl")).asJsonObject
        assertThat(bytesRecord.get("axis").asString).isEqualTo("limit_bytes_bound")
        assertThat(bytesRecord.get("format").asString).isEqualTo("wav")
        assertThat(bytesRecord.get("durationS").asDouble).isEqualTo(273.07)
        assertThat(bytesRecord.get("note").asString).isEqualTo("upper bound probe at 26214400")
        assertThat(Files.size(workDir.resolve("audio/limits/dur_300.0s.ogg"))).isGreaterThan(0)
    }

    @Test
    fun `missing credential records not measured no key and sends nothing`() {
        val file = tmp.root.toPath().resolve("auth-empty.json")
        Files.writeString(file, "{\"groq\":{\"key\":\"gsk_other12345678\"}}")
        val key = FingerprintKey("openrouter", "m", "baseline_verbose")
        val workDir = newWorkDir()
        val measure = DriftMeasure(
            workDir = workDir,
            baseline = mapOf(key to FingerprintCell("200", "ok", "none", "text")),
            auth = Auth.load(file),
            timeout = 10.0,
            budgetUsd = 5.0,
            http = ProbeHttp(OkHttpClient()),
            endpoints = endpoints()
        )
        val cell = measure.measure(key)
        assertThat(cell).isEqualTo(FingerprintCell("", Labels.NOT_MEASURED_NO_KEY, "config", ""))
        assertThat(requests).isEmpty()
    }

    @Test
    fun `response field helpers match the harness`() {
        val body = "{\"text\":\"a\",\"language\":\"en\",\"duration\":null,\"z\":1,\"b\":2}"
            .toByteArray(Charsets.UTF_8)
        val fields = responseFieldsOf(body)!!
        assertThat(fields.get("text").asBoolean).isTrue()
        assertThat(fields.get("language").asBoolean).isTrue()
        assertThat(fields.get("duration").asBoolean).isFalse()
        assertThat(fields.get("segments").asBoolean).isFalse()
        assertThat(fields.get("model").asBoolean).isFalse()
        val keys = fields.getAsJsonArray("_keys").map { it.asString }
        assertThat(keys).containsExactly("b", "duration", "language", "text", "z").inOrder()
        assertThat(responseFieldsOf("not json".toByteArray())).isNull()
        assertThat(responseFieldsOf("[1,2]".toByteArray())).isNull()
        assertThat(responseFieldsOf(ByteArray(0))).isNull()

        val many = (1..25).joinToString(",", "{", "}") { "\"k${it.toString().padStart(2, '0')}\":1" }
        val capped = responseFieldsOf(many.toByteArray())!!.getAsJsonArray("_keys")
        assertThat(capped.size()).isEqualTo(20)
        assertThat(capped[0].asString).isEqualTo("k01")
        assertThat(capped[19].asString).isEqualTo("k20")

        assertThat(textSampleOf("{\"text\":\"  Hello\\n  world  \"}".toByteArray())).isEqualTo("Hello world")
        assertThat(textSampleOf("{\"text\":\"abcdef\"}".toByteArray(), limit = 3)).isEqualTo("abc")
        assertThat(textSampleOf("{\"x\":1}".toByteArray())).isNull()
        assertThat(textSampleOf("nope".toByteArray())).isNull()

        assertThat(usageCostFromBody("{\"usage\":{\"cost\":0.1}}".toByteArray())).isEqualTo(0.1)
        assertThat(usageCostFromBody("{\"usage\":{\"total_cost\":0.2}}".toByteArray())).isEqualTo(0.2)
        assertThat(usageCostFromBody("{\"usage\":{\"totalCost\":0.3}}".toByteArray())).isEqualTo(0.3)
        assertThat(usageCostFromBody("{\"usage\":{}}".toByteArray())).isNull()
        assertThat(usageCostFromBody("not json".toByteArray())).isNull()
    }

    @Test
    fun `error class, endpoint label, error text and redaction match the harness`() {
        assertThat(errorClass(null, "timed out")).isEqualTo("timeout")
        assertThat(errorClass(null, "socket Timeout")).isEqualTo("timeout")
        assertThat(errorClass(null, "URLError: refused")).isEqualTo("network")
        assertThat(errorClass(null, null)).isEqualTo("network")
        assertThat(errorClass(200, null)).isEqualTo("none")
        assertThat(errorClass(401, null)).isEqualTo("auth")
        assertThat(errorClass(403, null)).isEqualTo("auth")
        assertThat(errorClass(429, null)).isEqualTo("rate_limit")
        assertThat(errorClass(413, null)).isEqualTo("too_large")
        assertThat(errorClass(400, null)).isEqualTo("bad_request")
        assertThat(errorClass(500, null)).isEqualTo("server")
        assertThat(errorClass(302, null)).isEqualTo("other")

        assertThat(deriveEndpointLabel(200, 400)).isEqualTo("exists")
        assertThat(deriveEndpointLabel(200, 401)).isEqualTo("exists")
        assertThat(deriveEndpointLabel(200, 422)).isEqualTo("exists")
        assertThat(deriveEndpointLabel(200, 404)).isEqualTo("no endpoint")
        assertThat(deriveEndpointLabel(200, 405)).isEqualTo("no endpoint")
        assertThat(deriveEndpointLabel(200, 501)).isEqualTo("no endpoint")
        assertThat(deriveEndpointLabel(200, 418)).isEqualTo("unclear (418)")
        assertThat(deriveEndpointLabel(401, 400)).isEqualTo("unclear (auth/base)")
        assertThat(deriveEndpointLabel(null, null)).isEqualTo("unclear (network)")
        assertThat(deriveEndpointLabel(200, null)).isEqualTo("unclear (network)")
        assertThat(deriveEndpointLabel(429, null, oauth = true)).isEqualTo("not checked (http 429)")
        assertThat(deriveEndpointLabel(null, null, oauth = true)).isEqualTo("not checked")
        assertThat(deriveEndpointLabel(200, 404, oauth = true)).isEqualTo("no endpoint")

        assertThat(
            extractErrorText(
                "{\"error\":{\"message\":\"bad request\",\"type\":\"t\",\"code\":\"c1\"}}"
                    .toByteArray()
            )
        ).isEqualTo("bad request (code=c1)")
        assertThat(
            extractErrorText("{\"error\":{\"message\":\"bad\"}}".toByteArray())
        ).isEqualTo("bad")
        assertThat(
            extractErrorText("{\"error\":{\"type\":\"type-only\"}}".toByteArray())
        ).isEqualTo("type-only")
        assertThat(
            extractErrorText("{\"error\":\"plain\"}".toByteArray())
        ).isEqualTo("plain")
        assertThat(extractErrorText("  hello\n   world  ".toByteArray())).isEqualTo("hello world")
        assertThat(extractErrorText(ByteArray(0))).isEqualTo("")

        val long = "x".repeat(400)
        assertThat(extractErrorText(long.toByteArray()).length).isEqualTo(300)
        assertThat(extractErrorText(long.toByteArray()).endsWith("\u2026")).isTrue()

        ProbeRedaction.registerSecret("EXACT-SECRET-12345")
        assertThat(extractErrorText("token EXACT-SECRET-12345 here".toByteArray()))
            .isEqualTo("token [REDACTED] here")
        val backstop = "sk-" + "abcdefghij"
        assertThat(ProbeRedaction.redact("key $backstop end")).isEqualTo("key [REDACTED] end")
        val bearer = "Bea" + "rer abcdefghij"
        assertThat(ProbeRedaction.redact(bearer)).isEqualTo("[REDACTED]")
    }
}
