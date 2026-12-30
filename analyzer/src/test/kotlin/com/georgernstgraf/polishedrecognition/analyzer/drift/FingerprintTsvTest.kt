package com.georgernstgraf.polishedrecognition.analyzer.drift

import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonObject
import com.google.gson.JsonArray
import org.junit.Test
import java.io.File

/**
 * #363: the Kotlin fingerprint TSV parser/renderer must reproduce the
 * committed #347 baseline byte-identically (831 keys, 224 app-relevant) and
 * pin the scope and derived-response-format rules of the harness.
 */
class FingerprintTsvTest {

    private fun repoRoot(): File {
        var dir: File? = File(".").absoluteFile.normalize()
        while (dir != null) {
            if (File(dir, "scripts/stt-probe/fingerprint.tsv").isFile) return dir
            dir = dir.parentFile
        }
        error("repository root not found from ${File(".").absolutePath}")
    }

    private fun committedText(): String =
        File(repoRoot(), "scripts/stt-probe/fingerprint.tsv").readText(Charsets.UTF_8)

    @Test
    fun `committed baseline round-trips byte-identically with 831 keys and 224 app-relevant`() {
        val text = committedText()
        val rows = Fingerprint.parse(text)

        assertThat(rows.size).isEqualTo(831)
        assertThat(rows.keys.count { Fingerprint.isAppRelevant(it.axis) }).isEqualTo(224)
        assertThat(Fingerprint.render(rows)).isEqualTo(text)
        assertThat(text.count { it == '\n' }).isEqualTo(832)
        assertThat(text.endsWith("\n")).isTrue()
        assertThat(text.split("\n").first()).isEqualTo(Fingerprint.COLUMNS.joinToString("\t"))
    }

    @Test
    fun `baseline provider counts and the default drift scope`() {
        val rows = Fingerprint.parse(committedText())
        assertThat(rows.keys.count { it.provider == "openrouter" }).isEqualTo(681)
        assertThat(rows.keys.count { it.provider == "opencode" }).isEqualTo(107)
        assertThat(rows.keys.count { it.provider == "groq" }).isEqualTo(36)
        assertThat(rows.keys.count { it.provider == "openrouter" && Fingerprint.isAppRelevant(it.axis) }).isEqualTo(184)
        assertThat(rows.keys.count { it.provider == "opencode" && Fingerprint.isAppRelevant(it.axis) }).isEqualTo(28)
        assertThat(rows.keys.count { it.provider == "groq" && Fingerprint.isAppRelevant(it.axis) }).isEqualTo(12)

        val scope = Fingerprint.fingerprintScope(
            rows, endpoints = listOf("openrouter", "groq", "opencode")
        )
        assertThat(scope.size).isEqualTo(824)
        assertThat(scope.count { Fingerprint.isAppRelevant(it.axis) }).isEqualTo(224)
        assertThat(scope.map { it.provider }.toSet())
            .containsExactly("openrouter", "groq", "opencode")
    }

    @Test
    fun `parse rejects empty files, wrong headers and malformed lines`() {
        try {
            Fingerprint.parse("")
            error("expected failure")
        } catch (e: IllegalArgumentException) {
            assertThat(e.message).isEqualTo("empty fingerprint file")
        }
        try {
            Fingerprint.parse("provider\tmodel\n")
            error("expected failure")
        } catch (e: IllegalArgumentException) {
            assertThat(e.message).isEqualTo("unexpected fingerprint header")
        }
        try {
            Fingerprint.parse(Fingerprint.COLUMNS.joinToString("\t") + "\nonly\tthree\tcols\n")
            error("expected failure")
        } catch (e: IllegalArgumentException) {
            assertThat(e.message).startsWith("malformed fingerprint line:")
        }
    }

    @Test
    fun `parse keeps empty trailing fields`() {
        val line = "cortecs\t\tendpoint_existence\tfalse\t422\texists\tbad_request\t"
        val text = Fingerprint.COLUMNS.joinToString("\t") + "\n" + line + "\n"
        val rows = Fingerprint.parse(text)
        val key = FingerprintKey("cortecs", "", "endpoint_existence")
        assertThat(rows[key]).isEqualTo(FingerprintCell("422", "exists", "bad_request", ""))
        assertThat(Fingerprint.render(rows)).isEqualTo(text)
    }

    @Test
    fun `fingerprint scope applies endpoints, models and provider-level keys per the harness rule`() {
        val baseline = mapOf(
            FingerprintKey("groq", "whisper-large-v3-turbo", "baseline_verbose") to
                FingerprintCell("200", "ok", "none", "text"),
            FingerprintKey("groq", "", "endpoint_existence") to
                FingerprintCell("400", "exists", "bad_request", ""),
            FingerprintKey("groq", "other-model", "baseline_verbose") to
                FingerprintCell("200", "ok", "none", "text"),
            FingerprintKey("openrouter", "m1", "baseline_verbose") to
                FingerprintCell("200", "ok", "none", "text"),
            FingerprintKey("openrouter", "", "endpoint_existence") to
                FingerprintCell("400", "exists", "bad_request", "")
        )
        val byModel = Fingerprint.fingerprintScope(baseline, models = listOf("whisper-large-v3-turbo"))
        assertThat(byModel.map { it.joined() }).containsExactly(
            "groq//endpoint_existence",
            "groq/whisper-large-v3-turbo/baseline_verbose"
        )
        val byProvider = Fingerprint.fingerprintScope(baseline, endpoints = listOf("groq"))
        assertThat(byProvider.map { it.joined() }).containsExactly(
            "groq//endpoint_existence",
            "groq/other-model/baseline_verbose",
            "groq/whisper-large-v3-turbo/baseline_verbose"
        )
        val byAxis = Fingerprint.fingerprintScope(baseline, axes = listOf("endpoint_existence"))
        assertThat(byAxis.map { it.joined() }).containsExactly(
            "groq//endpoint_existence",
            "openrouter//endpoint_existence"
        )
        assertThat(Fingerprint.fingerprintScope(baseline, endpoints = listOf("no-such"))).isEmpty()
    }

    @Test
    fun `derived response format is the deterministic OpenRouter rule`() {
        val jsonKey = FingerprintKey("openrouter", "m", "response_format_json")
        val verboseKey = FingerprintKey("openrouter", "m", "baseline_verbose")
        val jsonOk = FingerprintCell("200", "ok", "none", "text")
        val verboseRefused = FingerprintCell("400", "http 400", "bad_request", "")

        assertThat(
            Fingerprint.derivedResponseFormat(
                mapOf(jsonKey to jsonOk, verboseKey to verboseRefused),
                "openrouter", "m"
            )
        ).isEqualTo("json")
        // verbose restores: verbose_json wins
        assertThat(
            Fingerprint.derivedResponseFormat(
                mapOf(jsonKey to jsonOk, verboseKey to jsonOk),
                "openrouter", "m"
            )
        ).isEqualTo("verbose_json")
        // no verbose cell at all: json when the json cell is ok
        assertThat(
            Fingerprint.derivedResponseFormat(mapOf(jsonKey to jsonOk), "openrouter", "m")
        ).isEqualTo("json")
        // non-OpenRouter providers always send verbose_json
        assertThat(
            Fingerprint.derivedResponseFormat(
                mapOf(jsonKey to jsonOk, verboseKey to verboseRefused),
                "groq", "m"
            )
        ).isEqualTo("verbose_json")
        // json cell refused: verbose_json
        assertThat(
            Fingerprint.derivedResponseFormat(
                mapOf(jsonKey to verboseRefused, verboseKey to verboseRefused),
                "openrouter", "m"
            )
        ).isEqualTo("verbose_json")
    }

    @Test
    fun `measurement tuple maps a record to the canonical cell`() {
        val record = JsonObject()
        record.add("httpStatus", com.google.gson.JsonNull.INSTANCE)
        record.addProperty("classification", "not measured (no key)")
        record.addProperty("errorClass", "config")
        record.add("responseFields", com.google.gson.JsonNull.INSTANCE)
        assertThat(Fingerprint.measurementTuple(record))
            .isEqualTo(FingerprintCell("", "not measured (no key)", "config", ""))

        val okRecord = JsonObject()
        okRecord.addProperty("httpStatus", 200)
        okRecord.addProperty("classification", "ok")
        okRecord.addProperty("errorClass", "none")
        val fields = JsonObject()
        val keys = JsonArray()
        keys.add("text")
        keys.add("language")
        keys.add("segments")
        fields.add("_keys", keys)
        okRecord.add("responseFields", fields)
        assertThat(Fingerprint.measurementTuple(okRecord))
            .isEqualTo(FingerprintCell("200", "ok", "none", "language,segments,text"))
    }

    @Test
    fun `response field names read a JSON string or an object and give empty without one`() {
        assertThat(Fingerprint.responseFieldNames(null)).isEqualTo("")
        assertThat(Fingerprint.responseFieldNames(com.google.gson.JsonNull.INSTANCE)).isEqualTo("")
        assertThat(Fingerprint.responseFieldNames(com.google.gson.JsonPrimitive(""))).isEqualTo("")
        assertThat(Fingerprint.responseFieldNames(com.google.gson.JsonPrimitive("not json"))).isEqualTo("")
        assertThat(
            Fingerprint.responseFieldNames(com.google.gson.JsonPrimitive("{\"_keys\":[\"z\",\"a\"]}"))
        ).isEqualTo("a,z")
        assertThat(
            Fingerprint.responseFieldNames(com.google.gson.JsonPrimitive("{\"text\":\"x\"}"))
        ).isEqualTo("")
    }
}
