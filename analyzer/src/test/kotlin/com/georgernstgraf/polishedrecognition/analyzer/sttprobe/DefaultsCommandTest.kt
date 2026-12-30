package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.georgernstgraf.polishedrecognition.analyzer.drift.Fingerprint
import com.georgernstgraf.polishedrecognition.analyzer.drift.FingerprintCell
import com.georgernstgraf.polishedrecognition.analyzer.drift.FingerprintKey
import com.georgernstgraf.polishedrecognition.config.BaseUrls
import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

/**
 * #367 (S5): `analyzer stt-probe defaults` — ports of the harness defaults
 * self-test cases (verbose/prompt, json refusal, unproven format omitted,
 * unknown omitted, prompt-only, skip batch/probe model/provider-level,
 * provider URL mapping, unknown provider raises, deterministic render,
 * top-level keys, date on every entry, E2E stdout/file, exit codes) plus the
 * byte-identity pin against the committed `stt-defaults.json`.
 */
class DefaultsCommandTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun repoRoot(): File {
        var dir: File? = File(".").absoluteFile.normalize()
        while (dir != null) {
            if (File(dir, "scripts/stt-probe/fingerprint.tsv").isFile) return dir
            dir = dir.parentFile
        }
        error("repository root not found from ${File(".").absolutePath}")
    }

    private fun committedFingerprint(): Path =
        repoRoot().toPath().resolve("scripts/stt-probe/fingerprint.tsv")

    private fun committedDefaults(): Path =
        repoRoot().toPath().resolve(
            "core/src/main/resources/com/georgernstgraf/polishedrecognition/stt-defaults.json"
        )

    private fun dcell(status: String, classification: String): FingerprintCell =
        FingerprintCell(
            status, classification,
            if (classification == Labels.OK) "none" else "bad_request", ""
        )

    private fun synth(): Map<FingerprintKey, FingerprintCell> {
        val rows = LinkedHashMap<FingerprintKey, FingerprintCell>()
        fun put(provider: String, model: String, axis: String, cell: FingerprintCell) {
            rows[FingerprintKey(provider, model, axis)] = cell
        }
        put("groq", "m-ok", "baseline_verbose", dcell("200", Labels.OK))
        put("groq", "m-ok", "param_prompt", dcell("200", Labels.OK))
        put("groq", "m-json", "baseline_verbose", dcell("400", "http 400"))
        put("groq", "m-json", "response_format_json", dcell("200", Labels.OK))
        put("groq", "m-json", "param_prompt", dcell("400", "http 400"))
        put("groq", "m-json-unproven", "baseline_verbose", dcell("400", "http 400"))
        put("groq", "m-json-unproven", "response_format_json", dcell("404", "http 404"))
        put("groq", "m-json-unproven", "param_prompt", dcell("200", Labels.OK))
        put("groq", "m-nothing", "baseline_verbose", dcell("404", "http 404"))
        put("groq", "m-nothing", "param_prompt", dcell("", "not measured (no key)"))
        put("groq", "m-prompt-only", "param_prompt", dcell("200", Labels.OK))
        put("groq", "m-batch:batch", "param_prompt", dcell("400", "http 400"))
        put("groq", ProbeConstants.PROBE_MODEL, "baseline_verbose", dcell("200", Labels.OK))
        put("groq", "", "baseline_verbose", dcell("200", Labels.OK))
        put("opencode", "m-open", "baseline_verbose", dcell("200", Labels.OK))
        put("opencode-go", "m-go", "baseline_verbose", dcell("200", Labels.OK))
        return rows
    }

    private fun json(text: String): JsonObject = JsonParser().parse(text).asJsonObject

    private inner class Harness {
        val errors = mutableListOf<String>()
        val stdout = StringBuilder()

        fun seams(): SttProbeCommand.Seams = SttProbeCommand.Seams(
            print = { },
            printErr = { errors.add(it) },
            writeOut = { stdout.append(it) }
        )

        fun run(vararg args: String): Int =
            SttProbeCommand.execute(Args(listOf("defaults") + args), seams())
    }

    @Test
    fun `committed fingerprint regenerates stt-defaults json byte-identically`() {
        val baseline = Fingerprint.parse(Files.readString(committedFingerprint(), Charsets.UTF_8))
        val committedText = Files.readString(committedDefaults(), Charsets.UTF_8)
        val payload = json(committedText)
        val entries = payload.getAsJsonObject("entries")
        val dates = entries.entrySet().flatMap { (_, bucket) ->
            bucket.asJsonObject.entrySet().map { (_, entry) ->
                entry.asJsonObject.get("fingerprintDate").asString
            }
        }.toSet()
        assertThat(dates).containsExactly("2026-12-29")

        val regenerated = DefaultsCommand.renderDefaults(
            DefaultsCommand.defaultsEntries(baseline, "2026-12-29")
        )
        assertThat(regenerated).isEqualTo(committedText)

        val total = entries.entrySet().sumOf { it.value.asJsonObject.size() }
        assertThat(total).isEqualTo(50)
        assertThat(entries.getAsJsonObject("https://api.groq.com/openai/v1/").size()).isEqualTo(2)
        assertThat(entries.getAsJsonObject("https://opencode.ai/inference/openai/v1/").size())
            .isEqualTo(7)
        assertThat(entries.getAsJsonObject("https://openrouter.ai/api/v1/").size()).isEqualTo(41)
    }

    @Test
    fun `cli writes the byte-identical defaults to --out and stdout`() {
        val committedText = Files.readString(committedDefaults(), Charsets.UTF_8)

        val h = Harness()
        val out = tmp.root.toPath().resolve("nested/defaults.json")
        val code = h.run(
            "--baseline", committedFingerprint().toString(),
            "--date", "2026-12-29",
            "--out", out.toString()
        )
        assertThat(code).isEqualTo(0)
        assertThat(h.errors).isEmpty()
        assertThat(h.stdout.toString()).isEmpty()
        assertThat(Files.readString(out, Charsets.UTF_8)).isEqualTo(committedText)

        val h2 = Harness()
        val code2 = h2.run(
            "--baseline", committedFingerprint().toString(),
            "--date", "2026-12-29"
        )
        assertThat(code2).isEqualTo(0)
        assertThat(h2.errors).isEmpty()
        assertThat(h2.stdout.toString()).isEqualTo(committedText)
    }

    @Test
    fun `normalize base url cases match the harness self-test`() {
        val cases = listOf(
            "https://OpenRouter.ai/api/v1" to "https://openrouter.ai/api/v1/",
            " https://openrouter.ai/api/v1/ " to "https://openrouter.ai/api/v1/",
            "https://openrouter.ai/api/v1///" to "https://openrouter.ai/api/v1/",
            "" to "",
            "   " to "",
            "not a url" to "not a url/",
            "https://api.example/OpenAI/v1" to "https://api.example/OpenAI/v1/",
            "HTTPS://OpenRouter.ai/api/v1/" to "https://openrouter.ai/api/v1/"
        )
        for ((raw, want) in cases) {
            assertThat(BaseUrls.normalizeBaseUrl(raw)).isEqualTo(want)
        }
    }

    @Test
    fun `synthetic defaults entries cover every harness rule`() {
        val ents = DefaultsCommand.defaultsEntries(synth(), "2026-12-29")
        val groq = ents.getAsJsonObject("https://api.groq.com/openai/v1/")

        assertThat(groq.getAsJsonObject("m-ok")).isEqualTo(
            json("""{"responseFormat":"verbose_json","prompt":true,"fingerprintDate":"2026-12-29"}""")
        )
        assertThat(groq.getAsJsonObject("m-json")).isEqualTo(
            json("""{"responseFormat":"json","prompt":false,"fingerprintDate":"2026-12-29"}""")
        )
        assertThat(groq.getAsJsonObject("m-json-unproven")).isEqualTo(
            json("""{"prompt":true,"fingerprintDate":"2026-12-29"}""")
        )
        assertThat(groq.keySet()).doesNotContain("m-nothing")
        assertThat(groq.getAsJsonObject("m-prompt-only")).isEqualTo(
            json("""{"prompt":true,"fingerprintDate":"2026-12-29"}""")
        )
        assertThat(groq.keySet()).doesNotContain("m-batch:batch")
        assertThat(groq.keySet()).doesNotContain(ProbeConstants.PROBE_MODEL)
        assertThat(groq.keySet()).doesNotContain("")

        assertThat(ents.keySet()).containsExactly(
            "https://api.groq.com/openai/v1/",
            "https://opencode.ai/inference/openai/v1/",
            "https://opencode.ai/inference/go/openai/v1/"
        )
        assertThat(ents.getAsJsonObject("https://opencode.ai/inference/openai/v1/").keySet())
            .contains("m-open")
        assertThat(ents.getAsJsonObject("https://opencode.ai/inference/go/openai/v1/").keySet())
            .contains("m-go")

        try {
            DefaultsCommand.defaultsEntries(
                mapOf(FingerprintKey("nope", "m", "param_prompt") to dcell("200", Labels.OK)),
                "2026-12-29"
            )
            error("expected unknown provider failure")
        } catch (e: IllegalArgumentException) {
            assertThat(e.message).contains("nope")
            assertThat(e.message).contains("unknown provider")
        }
    }

    @Test
    fun `render is deterministic, top-level keys are entries and formatVersion 1, date on every entry`() {
        val forward = DefaultsCommand.renderDefaults(
            DefaultsCommand.defaultsEntries(synth(), "2026-12-29")
        )
        val reversedMap = LinkedHashMap<FingerprintKey, FingerprintCell>()
        for (key in synth().keys.reversed()) reversedMap[key] = synth().getValue(key)
        val reversed = DefaultsCommand.renderDefaults(
            DefaultsCommand.defaultsEntries(reversedMap, "2026-12-29")
        )
        assertThat(forward).isEqualTo(reversed)
        assertThat(forward.endsWith("\n")).isTrue()
        assertThat(forward).doesNotContain("\r")

        val payload = json(forward)
        assertThat(payload.keySet()).containsExactly("entries", "formatVersion")
        assertThat(payload.get("formatVersion").asInt).isEqualTo(1)
        for ((_, bucket) in payload.getAsJsonObject("entries").entrySet()) {
            for ((_, entry) in bucket.asJsonObject.entrySet()) {
                assertThat(entry.asJsonObject.get("fingerprintDate").asString)
                    .isEqualTo("2026-12-29")
            }
        }
    }

    @Test
    fun `probe model constant matches the committed fingerprint`() {
        val baseline = Fingerprint.parse(Files.readString(committedFingerprint(), Charsets.UTF_8))
        val probeModels = baseline.keys
            .filter { it.axis == "error_unknown_model" }
            .map { it.model }
            .toSet()
        assertThat(probeModels).containsExactly(ProbeConstants.PROBE_MODEL)
    }

    @Test
    fun `missing and malformed date, missing and malformed baseline exit with 2 and defaults prefix`() {
        val baseline = committedFingerprint().toString()

        val h = Harness()
        assertThat(h.run("--baseline", baseline, "--out", tmp.root.toPath().resolve("o.json").toString()))
            .isEqualTo(2)
        assertThat(h.errors.single()).startsWith("defaults:")
        assertThat(h.errors.single()).contains("--date")

        for (badDate in listOf("29.12.2026", "2026-02-30")) {
            val hBad = Harness()
            assertThat(hBad.run("--baseline", baseline, "--date", badDate)).isEqualTo(2)
            assertThat(hBad.errors.single()).startsWith("defaults:")
            assertThat(hBad.stdout.toString()).isEmpty()
        }

        val hMissing = Harness()
        assertThat(
            hMissing.run(
                "--baseline", tmp.root.toPath().resolve("missing.tsv").toString(),
                "--date", "2026-12-29"
            )
        ).isEqualTo(2)
        assertThat(hMissing.errors.single()).startsWith("defaults:")

        val badFile = tmp.root.toPath().resolve("bad.tsv")
        Files.writeString(badFile, "not a fingerprint\n")
        val hMalformed = Harness()
        assertThat(hMalformed.run("--baseline", badFile.toString(), "--date", "2026-12-29"))
            .isEqualTo(2)
        assertThat(hMalformed.errors.single()).startsWith("defaults:")
        assertThat(hMalformed.stdout.toString()).isEmpty()
    }

    @Test
    fun `unknown provider in the baseline exits with 2`() {
        val unknownFile = tmp.root.toPath().resolve("unknown.tsv")
        Files.writeString(
            unknownFile,
            Fingerprint.render(
                mapOf(FingerprintKey("nope", "m", "param_prompt") to dcell("200", Labels.OK))
            )
        )
        val h = Harness()
        assertThat(h.run("--baseline", unknownFile.toString(), "--date", "2026-12-29"))
            .isEqualTo(2)
        assertThat(h.errors.single()).startsWith("defaults:")
        assertThat(h.errors.single()).contains("nope")
        assertThat(h.stdout.toString()).isEmpty()
    }

    @Test
    fun `date validation accepts real dates only`() {
        assertThat(DefaultsCommand.validDate("2026-12-29")).isTrue()
        assertThat(DefaultsCommand.validDate("2026-02-30")).isFalse()
        assertThat(DefaultsCommand.validDate("29.12.2026")).isFalse()
        assertThat(DefaultsCommand.validDate("2026-2-3")).isFalse()
        assertThat(DefaultsCommand.validDate("")).isFalse()
    }
}
