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
import java.util.Locale

/**
 * #366 (S4): `analyzer stt-probe limits` against a local fake server, a fake
 * ffmpeg runner and temp work dirs — bound-only probes, the duration/bytes
 * bisection decision sequence, summary records, response-format override,
 * budget stops, the external fixture contract and the JSONL record shapes.
 */
class LimitsCommandTest {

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
    )

    /** Fake ffmpeg: writes the requested duration into the target OGG file. */
    private class FakeRunner : Runner {
        val commands = mutableListOf<List<String>>()
        override fun run(
            command: List<String>,
            stdin: String?,
            directory: Path?,
            timeoutSeconds: Long
        ): RunResult {
            commands.add(command)
            val target = Path.of(command.last())
            Files.write(target, target.fileName.toString().toByteArray(Charsets.UTF_8))
            return RunResult(0, "", "")
        }
    }

    private lateinit var server: HttpServer
    private val requests = mutableListOf<RecordedRequest>()
    private var responder: (RecordedRequest) -> FakeResponse = { FakeResponse(200, "{\"text\":\"ok\"}") }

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

    private fun writeJsonSnapshot(out: Path, name: String, bodyJson: String) {
        val dir = out.resolve("catalog")
        Files.createDirectories(dir)
        Files.writeString(dir.resolve(name), "{\"body\": $bodyJson}")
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
            val all = mutableListOf("limits", "--out", out.toString())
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
            Files.readAllLines(out.resolve("limits.jsonl"))
                .filter { it.isNotBlank() }
                .map { JsonParser().parse(it).asJsonObject }
    }

    private fun prefixText(req: RecordedRequest, n: Int): String =
        String(req.body, 0, minOf(n, req.body.size), Charsets.ISO_8859_1)

    private fun tailText(req: RecordedRequest, n: Int): String =
        String(
            req.body,
            maxOf(0, req.body.size - n),
            minOf(n, req.body.size),
            Charsets.ISO_8859_1
        )

    private fun le32(buf: ByteArray, offset: Int): Int =
        (buf[offset].toInt() and 0xFF) or
            ((buf[offset + 1].toInt() and 0xFF) shl 8) or
            ((buf[offset + 2].toInt() and 0xFF) shl 16) or
            ((buf[offset + 3].toInt() and 0xFF) shl 24)

    /** Total WAV size declared by the RIFF header inside the multipart body. */
    private fun wavTotalSize(body: ByteArray): Int {
        val riff = byteArrayOf('R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte())
        var i = 0
        while (i + 8 <= body.size) {
            if (body[i] == riff[0] && body[i + 1] == riff[1] &&
                body[i + 2] == riff[2] && body[i + 3] == riff[3]
            ) {
                return le32(body, i + 4) + 8
            }
            i++
        }
        error("no RIFF header in request body")
    }

    private fun isOggRequest(req: RecordedRequest): Boolean =
        prefixText(req, 500).contains("filename=\"audio.ogg\"")

    private fun oggDurationOf(req: RecordedRequest): Double {
        val tail = tailText(req, 100)
        return Regex("dur_([0-9.]+)s\\.ogg").find(tail)!!.groupValues[1].toDouble()
    }

    @Test
    fun `usage lists limits in the main and group help`() {
        val original = System.out
        val buffer = ByteArrayOutputStream()
        try {
            System.setOut(PrintStream(buffer, true, "UTF-8"))
            com.georgernstgraf.polishedrecognition.analyzer.main(arrayOf("help"))
        } finally {
            System.setOut(original)
        }
        assertThat(buffer.toString("UTF-8")).contains("stt-probe limits")

        val lines = mutableListOf<String>()
        val seams = SttProbeCommand.Seams(print = { lines.add(it) }, printErr = { })
        assertThat(SttProbeCommand.execute(Args(listOf("help")), seams)).isEqualTo(0)
        assertThat(lines.single()).contains("limits")
        assertThat(lines.single()).contains("--max-seconds 300")
        assertThat(lines.single()).contains("--bound-only")
    }

    @Test
    fun `missing fixtures abort with the harness message before any network`() {
        val harness = Harness(withFixtures = false)
        assertThat(harness.run()).isEqualTo(2)
        val audio = harness.out.resolve("audio")
        assertThat(harness.errors.single()).isEqualTo(
            "stt-probe: missing audio fixtures: " +
                "${audio.resolve("clip_3s.wav")}, ${audio.resolve("clip_3s_48k.wav")}, " +
                "${audio.resolve("clip_3s.ogg")}, ${audio.resolve("clip_3s.mp3")}, " +
                "${audio.resolve("bad.wav")} (build them under $audio first)"
        )
        assertThat(requests).isEmpty()
        assertThat(Files.exists(harness.out.resolve("limits.jsonl"))).isFalse()

        val partial = Harness(withFixtures = false)
        val audioDir = partial.out.resolve("audio")
        Files.createDirectories(audioDir)
        Files.write(audioDir.resolve("clip_3s.wav"), ByteArray(8))
        Files.write(audioDir.resolve("bad.wav"), ByteArray(8))
        assertThat(partial.run()).isEqualTo(2)
        assertThat(partial.errors.single()).isEqualTo(
            "stt-probe: missing audio fixtures: " +
                "${audioDir.resolve("clip_3s_48k.wav")}, ${audioDir.resolve("clip_3s.ogg")}, " +
                "${audioDir.resolve("clip_3s.mp3")} (build them under $audioDir first)"
        )
    }

    @Test
    fun `bound-only probes the 300 second ogg and the 25 MiB wav`() {
        val harness = Harness()
        assertThat(
            harness.run(
                "--model", "openai/whisper-large-v3-turbo", "--bound-only"
            )
        ).isEqualTo(0)
        assertThat(requests).hasSize(2)
        assertThat(requests.all { it.method == "POST" }).isTrue()
        assertThat(requests.all { it.path == "/openrouter/v1/audio/transcriptions" }).isTrue()
        assertThat(requests.all { it.headers["authorization"] == "Bearer sk-test-openrouter-123456" })
            .isTrue()

        val oggReq = requests[0]
        val oggHead = prefixText(oggReq, 700)
        assertThat(oggHead).contains("name=\"model\"\r\n\r\nopenai/whisper-large-v3-turbo")
        assertThat(oggHead).contains("name=\"response_format\"\r\n\r\nverbose_json")
        assertThat(oggHead).contains("filename=\"audio.ogg\"")
        assertThat(oggHead).contains("Content-Type: audio/ogg")
        assertThat(tailText(oggReq, 100)).contains("dur_300.0s.ogg")
        assertThat(oggReq.headers.getValue("content-type"))
            .startsWith("multipart/form-data; boundary=----sttprobe")

        val wavReq = requests[1]
        val wavHead = prefixText(wavReq, 700)
        assertThat(wavHead).contains("name=\"model\"\r\n\r\nopenai/whisper-large-v3-turbo")
        assertThat(wavHead).contains("name=\"response_format\"\r\n\r\nverbose_json")
        assertThat(wavHead).contains("filename=\"audio.wav\"")
        assertThat(wavHead).contains("Content-Type: audio/wav")
        assertThat(wavTotalSize(wavReq.body)).isEqualTo(26_214_400)

        assertThat(harness.runner.commands).hasSize(1)
        val cmd = harness.runner.commands.single()
        assertThat(cmd.first()).isEqualTo("ffmpeg")
        assertThat(cmd[cmd.indexOf("-i") + 1]).endsWith("dur_300.0s.wav")
        assertThat(cmd.last()).endsWith("dur_300.0s.ogg")
        assertThat(cmd).contains("-c:a")
        assertThat(cmd).contains("libopus")
        assertThat(Files.isRegularFile(harness.out.resolve("audio/limits/dur_300.0s.ogg"))).isTrue()

        assertThat(harness.lines).containsExactly(
            "limits openrouter/openai/whisper-large-v3-turbo: bound probes only " +
                "(response_format=verbose_json)",
            "limits openrouter/openai/whisper-large-v3-turbo/limit_duration_bound: -> 200",
            "limits openrouter/openai/whisper-large-v3-turbo/limit_bytes_bound: -> 200",
            "limits done: ledger total 5.7307 USD"
        ).inOrder()

        val records = harness.records()
        assertThat(records).hasSize(2)
        val duration = records[0]
        assertThat(duration.get("run").asString).isEqualTo("limits")
        assertThat(duration.get("provider").asString).isEqualTo("openrouter")
        assertThat(duration.get("host").asString).isEqualTo("openrouter.ai")
        assertThat(duration.get("model").asString).isEqualTo("openai/whisper-large-v3-turbo")
        assertThat(duration.get("axis").asString).isEqualTo("limit_duration_bound")
        assertThat(duration.get("encoding").asString).isEqualTo("multipart")
        assertThat(duration.get("format").asString).isEqualTo("ogg")
        assertThat(duration.get("bytes").asInt).isEqualTo("dur_300.0s.ogg".length)
        assertThat(duration.get("durationS").asDouble).isEqualTo(300.0)
        assertThat(duration.getAsJsonObject("params").get("response_format").asString)
            .isEqualTo("verbose_json")
        assertThat(duration.get("httpStatus").asInt).isEqualTo(200)
        assertThat(duration.get("controlStatus").isJsonNull).isTrue()
        assertThat(duration.get("classification").asString).isEqualTo("ok")
        assertThat(duration.get("errorClass").asString).isEqualTo("none")
        assertThat(duration.get("errorText").isJsonNull).isTrue()
        assertThat(duration.getAsJsonObject("responseFields").get("text").asBoolean).isTrue()
        assertThat(duration.get("usageCostUsd").isJsonNull).isTrue()
        assertThat(duration.get("costUsd").asDouble).isEqualTo(3.0)
        assertThat(duration.get("costSource").asString).isEqualTo("estimate")
        assertThat(duration.get("note").asString).isEqualTo("upper bound probe at 300.0")
        assertThat(duration.get("budgetCapUsd").asDouble).isEqualTo(15.0)
        assertThat(duration.get("cumulativeCostUsd").asDouble).isEqualTo(3.0)

        val bytes = records[1]
        assertThat(bytes.get("axis").asString).isEqualTo("limit_bytes_bound")
        assertThat(bytes.get("format").asString).isEqualTo("wav")
        assertThat(bytes.get("bytes").asInt).isEqualTo(26_214_400)
        assertThat(bytes.get("durationS").asDouble).isEqualTo(273.07)
        assertThat(bytes.get("classification").asString).isEqualTo("ok")
        assertThat(bytes.get("costSource").asString).isEqualTo("estimate")
        assertThat(bytes.get("note").asString).isEqualTo("upper bound probe at 26214400")
        assertThat(bytes.get("cumulativeCostUsd").asDouble).isEqualTo(5.73066667)
    }

    @Test
    fun `openrouter response format follows the transcription catalog`() {
        val harness = Harness()
        writeJsonSnapshot(
            harness.out, "openrouter_audio_transcriptions_models.json",
            "{\"data\":[{\"id\":\"openai/whisper-large-v3-turbo\",\"output_modalities\":[{" +
                "\"supported_parameters\":{\"response_format\":{\"values\":[\"json\"]}}}]}]}"
        )
        assertThat(
            harness.run("--model", "openai/whisper-large-v3-turbo", "--bound-only")
        ).isEqualTo(0)
        assertThat(harness.lines).contains(
            "limits openrouter/openai/whisper-large-v3-turbo: bound probes only " +
                "(response_format=json)"
        )
        assertThat(harness.records().all {
            it.getAsJsonObject("params").get("response_format").asString == "json"
        }).isTrue()
        for (req in requests) {
            assertThat(prefixText(req, 700))
                .contains("name=\"response_format\"\r\n\r\njson")
        }
    }

    @Test
    fun `credential-less provider is skipped and model filter keeps target order`() {
        val harness = Harness(authContent = "{\"groq\":{\"key\":\"gsk_testkey12345678\"}}")
        assertThat(harness.run("--model", "whisper-large-v3", "--bound-only")).isEqualTo(0)
        assertThat(harness.lines).contains("limits openrouter: no credential — skipped")
        assertThat(harness.lines).contains(
            "limits groq/whisper-large-v3: bound probes only (response_format=verbose_json)"
        )
        assertThat(harness.lines).contains(
            "limits groq/whisper-large-v3/limit_duration_bound: -> 200"
        )
        assertThat(harness.lines).contains(
            "limits groq/whisper-large-v3/limit_bytes_bound: -> 200"
        )
        assertThat(requests).hasSize(2)
        assertThat(requests.all { it.path == "/groq/v1/audio/transcriptions" }).isTrue()
        assertThat(requests.all { it.headers["authorization"] == "Bearer gsk_testkey12345678" })
            .isTrue()
        assertThat(harness.records().map { it.get("model").asString })
            .containsExactly("whisper-large-v3", "whisper-large-v3")
    }

    @Test
    fun `bisection follows the harness mids, tolerances and summary classifications`() {
        responder = { req ->
            if (isOggRequest(req)) {
                if (oggDurationOf(req) <= 25.0) {
                    FakeResponse(200, "{\"text\":\"ok\"}")
                } else {
                    FakeResponse(
                        413,
                        "{\"error\":{\"message\":\"bad key sk-test-openrouter-123456 rejected\"}}"
                    )
                }
            } else {
                if (wavTotalSize(req.body) <= 5_000_000) {
                    FakeResponse(200, "{\"text\":\"ok\"}")
                } else {
                    FakeResponse(413, "{\"error\":{\"message\":\"too large\"}}")
                }
            }
        }
        val harness = Harness()
        assertThat(
            harness.run("--model", "openai/whisper-large-v3-turbo", "--max-seconds", "40")
        ).isEqualTo(0)
        assertThat(requests).hasSize(7)
        assertThat(requests.map { isOggRequest(it) })
            .containsExactly(true, true, false, false, false, false, false).inOrder()

        assertThat(harness.lines.first())
            .isEqualTo(
                "limits openrouter/openai/whisper-large-v3-turbo: duration search up to " +
                    "40.0 s (response_format=verbose_json)"
            )
        assertThat(harness.lines).contains(
            "limits openrouter/openai/whisper-large-v3-turbo/limit_duration: mid=25.0 -> 200"
        )
        assertThat(harness.lines).contains(
            "limits openrouter/openai/whisper-large-v3-turbo/limit_duration: mid=32.5 -> 413"
        )
        assertThat(harness.lines).contains(
            "limits openrouter/openai/whisper-large-v3-turbo: byte search up to 26214400 bytes"
        )
        for (line in listOf(
            "limit_bytes: mid=13207200 -> 413",
            "limit_bytes: mid=6703600 -> 413",
            "limit_bytes: mid=3451800 -> 200",
            "limit_bytes: mid=5077700 -> 413",
            "limit_bytes: mid=4264750 -> 200"
        )) {
            assertThat(harness.lines).contains(
                "limits openrouter/openai/whisper-large-v3-turbo/$line"
            )
        }
        assertThat(harness.lines.last()).startsWith("limits done: ledger total ")

        val records = harness.records()
        assertThat(records.map { it.get("axis").asString }).containsExactly(
            "limit_duration", "limit_duration", "limit_duration_summary",
            "limit_bytes", "limit_bytes", "limit_bytes", "limit_bytes",
            "limit_bytes", "limit_bytes_summary"
        ).inOrder()

        val accepted = records[0]
        assertThat(accepted.get("axis").asString).isEqualTo("limit_duration")
        assertThat(accepted.get("format").asString).isEqualTo("ogg")
        assertThat(accepted.get("bytes").asInt).isEqualTo("dur_25.0s.ogg".length)
        assertThat(accepted.get("durationS").asDouble).isEqualTo(25.0)
        assertThat(accepted.get("httpStatus").asInt).isEqualTo(200)
        assertThat(accepted.get("classification").asString).isEqualTo("ok")
        assertThat(accepted.get("errorClass").asString).isEqualTo("none")
        assertThat(accepted.get("errorText").isJsonNull).isTrue()
        assertThat(accepted.get("usageCostUsd").isJsonNull).isTrue()
        assertThat(accepted.get("costUsd").asDouble).isEqualTo(0.25)
        assertThat(accepted.get("costSource").asString).isEqualTo("estimate")
        assertThat(accepted.get("note").asString).isEqualTo("bisect mid=25.0; accepted")
        assertThat(accepted.get("cumulativeCostUsd").asDouble).isEqualTo(0.25)

        val rejected = records[1]
        assertThat(rejected.get("durationS").asDouble).isEqualTo(32.5)
        assertThat(rejected.get("httpStatus").asInt).isEqualTo(413)
        assertThat(rejected.get("classification").asString).isEqualTo("http 413")
        assertThat(rejected.get("errorClass").asString).isEqualTo("too_large")
        assertThat(rejected.get("errorText").asString)
            .isEqualTo("bad key [REDACTED] rejected")
        assertThat(rejected.get("responseFields").isJsonNull).isTrue()
        assertThat(rejected.get("costUsd").asDouble).isEqualTo(0.0)
        assertThat(rejected.get("costSource").asString).isEqualTo("none")
        assertThat(rejected.get("note").asString).isEqualTo("bisect mid=32.5; rejected")
        val raw = Files.readString(harness.out.resolve("limits.jsonl"))
        assertThat(raw).doesNotContain("sk-test-openrouter-123456")
        assertThat(raw).contains("[REDACTED]")

        val durationSummary = records[2]
        assertThat(durationSummary.get("axis").asString).isEqualTo("limit_duration_summary")
        assertThat(durationSummary.get("format").asString).isEqualTo("ogg")
        assertThat(durationSummary.get("bytes").isJsonNull).isTrue()
        assertThat(durationSummary.get("durationS").asDouble).isEqualTo(25.0)
        assertThat(durationSummary.get("classification").asString).isEqualTo("limit found")
        assertThat(durationSummary.get("httpStatus").isJsonNull).isTrue()
        assertThat(durationSummary.get("costUsd").asDouble).isEqualTo(0.0)
        assertThat(durationSummary.get("costSource").asString).isEqualTo("none")
        assertThat(durationSummary.get("note").asString).isEqualTo("maxAccepted=25.0")
        assertThat(durationSummary.getAsJsonObject("params").get("response_format").asString)
            .isEqualTo("verbose_json")

        val bytesStep = records[3]
        assertThat(bytesStep.get("format").asString).isEqualTo("wav")
        assertThat(bytesStep.get("bytes").asInt).isEqualTo(13207200)
        assertThat(bytesStep.get("durationS").asDouble).isEqualTo(137.57)
        assertThat(bytesStep.get("note").asString).isEqualTo("bisect mid=13207200; rejected")

        val bytesSummary = records[8]
        assertThat(bytesSummary.get("axis").asString).isEqualTo("limit_bytes_summary")
        assertThat(bytesSummary.get("format").asString).isEqualTo("wav")
        assertThat(bytesSummary.get("bytes").asInt).isEqualTo(4264750)
        assertThat(bytesSummary.get("durationS").isJsonNull).isTrue()
        assertThat(bytesSummary.get("classification").asString).isEqualTo("limit found")
        assertThat(bytesSummary.get("note").asString).isEqualTo("maxAccepted=4264750")

        // one ffmpeg encode per distinct duration mid (cached OGG)
        assertThat(harness.runner.commands).hasSize(2)
        assertThat(harness.runner.commands[0].last()).endsWith("dur_25.0s.ogg")
        assertThat(harness.runner.commands[1].last()).endsWith("dur_32.5s.ogg")
    }

    @Test
    fun `upper bound reached stops the duration search and budget stops the byte search`() {
        responder = { req ->
            check(isOggRequest(req)) { "a WAV request was sent despite the budget stop" }
            FakeResponse(200, "{\"text\":\"ok\"}")
        }
        val harness = Harness()
        assertThat(
            harness.run(
                "--model", "openai/whisper-large-v3-turbo",
                "--max-seconds", "300", "--budget-usd", "13"
            )
        ).isEqualTo(0)
        assertThat(requests).hasSize(5)
        assertThat(requests.map { oggDurationOf(it) })
            .containsExactly(155.0, 227.5, 263.8, 281.9, 290.9).inOrder()

        val records = harness.records()
        assertThat(records).hasSize(8)
        val summary = records[5]
        assertThat(summary.get("axis").asString).isEqualTo("limit_duration_summary")
        assertThat(summary.get("classification").asString).isEqualTo("upper bound reached")
        assertThat(summary.get("durationS").asDouble).isEqualTo(290.9)
        assertThat(summary.get("note").asString).isEqualTo("maxAccepted=290.9")

        val budgetRow = records[6]
        assertThat(budgetRow.get("axis").asString).isEqualTo("limit_bytes")
        assertThat(budgetRow.get("classification").asString).isEqualTo("not measured (budget)")
        assertThat(budgetRow.get("note").asString).isEqualTo("budget cap reached before request")
        assertThat(budgetRow.get("costUsd").asDouble).isEqualTo(0.0)
        assertThat(budgetRow.get("costSource").asString).isEqualTo("none")
        assertThat(budgetRow.get("httpStatus").isJsonNull).isTrue()
        assertThat(budgetRow.get("format").asString).isEqualTo("wav")
        assertThat(budgetRow.get("bytes").asInt).isEqualTo(13207200)
        assertThat(budgetRow.get("durationS").asDouble).isEqualTo(137.57)

        val bytesSummary = records[7]
        assertThat(bytesSummary.get("axis").asString).isEqualTo("limit_bytes_summary")
        assertThat(bytesSummary.get("classification").asString)
            .isEqualTo("not measured (no accepted size)")
        assertThat(bytesSummary.get("bytes").isJsonNull).isTrue()
        assertThat(bytesSummary.get("durationS").isJsonNull).isTrue()
        assertThat(bytesSummary.get("note").asString).isEqualTo("maxAccepted=None")
    }

    @Test
    fun `invalid max-seconds exits 2 with a harness message before anything else`() {
        val harness = Harness(withFixtures = false)
        assertThat(harness.run("--max-seconds", "abc")).isEqualTo(2)
        assertThat(harness.errors.single())
            .isEqualTo("stt-probe: invalid --max-seconds abc")
        assertThat(requests).isEmpty()
    }

    companion object {
        private const val DEFAULT_AUTH = """
            {
              "openrouter": {"key": "sk-test-openrouter-123456"},
              "groq": {"key": "gsk_testkey12345678"}
            }
        """
    }
}
