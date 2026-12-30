package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.georgernstgraf.polishedrecognition.analyzer.drift.Fingerprint
import com.georgernstgraf.polishedrecognition.analyzer.drift.FingerprintCell
import com.georgernstgraf.polishedrecognition.analyzer.drift.FingerprintKey
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

/**
 * #367 (S5): `analyzer stt-probe fingerprint --from-csv` — CSV → canonical
 * fingerprint TSV (row derivation, skip axes, duplicate collapse/max, fields
 * sort, app-relevant column, determinism), CLI file/stdout output, errors,
 * and the byte-identity pin against the committed `fingerprint.tsv`.
 */
class FingerprintCommandTest {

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

    private fun committedCsv(): Path =
        repoRoot().toPath().resolve("docs/research/2026-12-stt-endpoints-measurements.csv")

    private fun committedFingerprint(): Path =
        repoRoot().toPath().resolve("scripts/stt-probe/fingerprint.tsv")

    private inner class Harness {
        val errors = mutableListOf<String>()
        val prints = mutableListOf<String>()
        val stdout = StringBuilder()

        fun seams(): SttProbeCommand.Seams = SttProbeCommand.Seams(
            print = { prints.add(it) },
            printErr = { errors.add(it) },
            writeOut = { stdout.append(it) }
        )

        fun run(vararg args: String): Int =
            SttProbeCommand.execute(Args(listOf("fingerprint") + args), seams())
    }

    private fun csvField(value: String): String {
        val needsQuote = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuote) "\"" + value.replace("\"", "\"\"") + "\"" else value
    }

    private fun csvText(rows: List<Map<String, String>>): String {
        val lines = ArrayList<String>()
        lines.add(SttProbeCommand.CSV_COLUMNS.joinToString(","))
        for (row in rows) {
            lines.add(SttProbeCommand.CSV_COLUMNS.joinToString(",") { name -> csvField(row[name] ?: "") })
        }
        return lines.joinToString("\n") + "\n"
    }

    private fun row(
        provider: String,
        model: String,
        axis: String,
        status: String = "",
        classification: String = "",
        errorClass: String = "",
        responseFields: String = "",
        extra: Map<String, String> = emptyMap()
    ): Map<String, String> {
        val values = LinkedHashMap<String, String>()
        values["provider"] = provider
        values["model"] = model
        values["axis"] = axis
        values["httpStatus"] = status
        values["classification"] = classification
        values["errorClass"] = errorClass
        values["responseFields"] = responseFields
        values.putAll(extra)
        return values
    }

    @Test
    fun `committed measurement csv regenerates fingerprint tsv byte-identically`() {
        val rows = FingerprintCommand.fingerprintFromCsv(committedCsv())
        val text = Fingerprint.render(rows)

        assertThat(rows.size).isEqualTo(831)
        assertThat(rows.keys.count { Fingerprint.isAppRelevant(it.axis) }).isEqualTo(224)
        assertThat(text).isEqualTo(Files.readString(committedFingerprint(), Charsets.UTF_8))
        assertThat(text.count { it == '\n' }).isEqualTo(832)
        assertThat(rows.keys.count { it.provider == "openrouter" }).isEqualTo(681)
        assertThat(rows.keys.count { it.provider == "opencode" }).isEqualTo(107)
        assertThat(rows.keys.count { it.provider == "groq" }).isEqualTo(36)
    }

    @Test
    fun `cli writes the byte-identical fingerprint to --out and creates parent dirs`() {
        val h = Harness()
        val out = tmp.root.toPath().resolve("nested/dir/fingerprint.tsv")

        val code = h.run(
            "--from-csv", committedCsv().toString(),
            "--out", out.toString()
        )

        assertThat(code).isEqualTo(0)
        assertThat(h.errors).isEmpty()
        assertThat(h.stdout.toString()).isEmpty()
        assertThat(Files.readString(out, Charsets.UTF_8))
            .isEqualTo(Files.readString(committedFingerprint(), Charsets.UTF_8))
    }

    @Test
    fun `cli prints the fingerprint to stdout when --out is omitted`() {
        val h = Harness()
        val code = h.run("--from-csv", committedCsv().toString())
        assertThat(code).isEqualTo(0)
        assertThat(h.errors).isEmpty()
        assertThat(h.stdout.toString())
            .isEqualTo(Files.readString(committedFingerprint(), Charsets.UTF_8))
    }

    @Test
    fun `synthetic rows become sorted keys with sorted fields, app-relevant flags and skipped axes`() {
        val csv = csvText(
            listOf(
                row(
                    "z", "m2", "baseline_verbose", "200", "ok", "none",
                    "{\"_keys\":[\"usage\",\"text\"],\"text\":true}",
                    extra = mapOf("timestamp" to "t1", "elapsedMs" to "10", "costUsd" to "0.5")
                ),
                row(
                    "a", "m1", "param_prompt", "400", "http 400", "bad_request", "",
                    extra = mapOf("timestamp" to "t2", "errorText" to "bad, \"quoted\" text")
                ),
                row(
                    "a", "m1", "encoding_json", "200", "ok", "none",
                    "{\"_keys\":[\"b\",\"a\"]}",
                    extra = mapOf("timestamp" to "t3")
                ),
                row("a", "m1", "catalog", "200", "ok", "none", ""),
                row("a", "m1", "limit_duration", "200", "ok", "none", ""),
                row("a", "m1", "limit_duration_summary", "200", "ok", "none", ""),
                row("a", "m1", "limit_bytes", "200", "ok", "none", ""),
                row("a", "m1", "limit_bytes_summary", "200", "ok", "none", ""),
                // unmeasured + error-only rows, missing price cells
                row(
                    "x", "u", "response_format_json", "", "not measured (no key)", "config", "",
                    extra = mapOf("costUsd" to "", "usageCostUsd" to "")
                ),
                row("x", "e", "format_ogg", "", "network error", "network", "")
            )
        )

        val rows = FingerprintCommand.fingerprintRows(FingerprintCommand.parseCsv(csv))
        assertThat(rows.keys.sorted().map { it.joined() }).containsExactly(
            "a/m1/encoding_json",
            "a/m1/param_prompt",
            "x/e/format_ogg",
            "x/u/response_format_json",
            "z/m2/baseline_verbose"
        ).inOrder()

        val text = Fingerprint.render(rows)
        val lines = text.split("\n")
        assertThat(lines[0]).isEqualTo(Fingerprint.COLUMNS.joinToString("\t"))

        assertThat(rows.getValue(FingerprintKey("z", "m2", "baseline_verbose")).responseFields)
            .isEqualTo("text,usage")
        assertThat(rows.getValue(FingerprintKey("a", "m1", "encoding_json")).responseFields)
            .isEqualTo("a,b")
        assertThat(rows.getValue(FingerprintKey("x", "u", "response_format_json"))).isEqualTo(
            FingerprintCell(
                "", "not measured (no key)", "config", ""
            )
        )
        assertThat(rows.getValue(FingerprintKey("x", "e", "format_ogg"))).isEqualTo(
            FingerprintCell(
                "", "network error", "network", ""
            )
        )

        val byAxis = lines.drop(1).filter { it.isNotEmpty() }.associateBy { it.split("\t")[2] }
        assertThat(byAxis.getValue("param_prompt").split("\t")[3]).isEqualTo("true")
        assertThat(byAxis.getValue("baseline_verbose").split("\t")[3]).isEqualTo("true")
        assertThat(byAxis.getValue("format_ogg").split("\t")[3]).isEqualTo("true")
        assertThat(byAxis.getValue("encoding_json").split("\t")[3]).isEqualTo("false")
        assertThat(byAxis.keys).containsNoneOf(
            "catalog", "limit_duration", "limit_duration_summary",
            "limit_bytes", "limit_bytes_summary"
        )
        // quoted errorText with comma/quotes did not shift the later columns
        assertThat(byAxis.getValue("param_prompt").split("\t")[1]).isEqualTo("m1")
    }

    @Test
    fun `identical duplicates collapse and metadata is ignored`() {
        val first = row(
            "p", "m", "baseline_verbose", "200", "ok", "none", "{\"_keys\":[\"text\"]}",
            extra = mapOf("timestamp" to "t1", "elapsedMs" to "10", "costUsd" to "0.1")
        )
        val second = row(
            "p", "m", "baseline_verbose", "200", "ok", "none", "{\"_keys\":[\"text\"]}",
            extra = mapOf("timestamp" to "t2", "elapsedMs" to "99", "costUsd" to "0.9")
        )
        val rows = FingerprintCommand.fingerprintRows(listOf(first, second))
        assertThat(rows).hasSize(1)
        assertThat(rows.getValue(FingerprintKey("p", "m", "baseline_verbose")))
            .isEqualTo(
                FingerprintCell(
                    "200", "ok", "none", "text"
                )
            )
        assertThat(Fingerprint.render(FingerprintCommand.fingerprintRows(listOf(first))))
            .isEqualTo(Fingerprint.render(rows))
    }

    @Test
    fun `conflicting duplicates reduce to the lexicographically greatest tuple in both orders`() {
        val refusal = row("p", "m", "baseline_verbose", "400", "http 400", "bad_request", "")
        val ok = row(
            "p", "m", "baseline_verbose", "200", "ok", "none", "{\"_keys\":[\"text\"]}"
        )
        val key = FingerprintKey("p", "m", "baseline_verbose")
        // Python tuple max: "400" sorts after "200", so the refusal tuple wins
        val expected = FingerprintCell(
            "400", "http 400", "bad_request", ""
        )
        assertThat(FingerprintCommand.fingerprintRows(listOf(refusal, ok)).getValue(key))
            .isEqualTo(expected)
        assertThat(FingerprintCommand.fingerprintRows(listOf(ok, refusal)).getValue(key))
            .isEqualTo(expected)
    }

    @Test
    fun `generation is deterministic regardless of CSV row order`() {
        val records = FingerprintCommand.parseCsv(csvText(
            listOf(
                row("b", "m", "baseline_verbose", "200", "ok", "none", "{\"_keys\":[\"text\"]}"),
                row("a", "m", "param_prompt", "400", "http 400", "bad_request", "")
            )
        ))
        val forward = Fingerprint.render(FingerprintCommand.fingerprintRows(records))
        val reversed = Fingerprint.render(FingerprintCommand.fingerprintRows(records.reversed()))
        assertThat(forward).isEqualTo(reversed)
    }

    @Test
    fun `csv parser handles quoted commas, doubled quotes and quoted newlines`() {
        val csv = "header,second\n" +
            "\"a,b\",\"line1\nline2\"\n" +
            "\"say \"\"hi\"\"\",plain\n" +
            "\n" +
            "short\n"
        val records = FingerprintCommand.parseCsv(csv)
        assertThat(records).hasSize(3)
        assertThat(records[0]["header"]).isEqualTo("a,b")
        assertThat(records[0]["second"]).isEqualTo("line1\nline2")
        assertThat(records[1]["header"]).isEqualTo("say \"hi\"")
        assertThat(records[1]["second"]).isEqualTo("plain")
        assertThat(records[2]["header"]).isEqualTo("short")
        assertThat(records[2]["second"]).isEqualTo("")
    }

    @Test
    fun `missing options, missing csv and mode conflicts exit with 2 and a fingerprint prefix`() {
        val h = Harness()
        assertThat(h.run("--from-csv", tmp.root.toPath().resolve("missing.csv").toString()))
            .isEqualTo(2)
        assertThat(h.errors.last()).startsWith("fingerprint:")
        assertThat(h.errors.last()).contains("missing CSV file")

        val h2 = Harness()
        assertThat(h2.run()).isEqualTo(2)
        assertThat(h2.errors.single()).startsWith("fingerprint:")
        assertThat(h2.errors.single()).contains("--from-csv")

        val h3 = Harness()
        assertThat(h3.run("--from-csv", committedCsv().toString(), "--diff", "--out", "x"))
            .isEqualTo(2)
        assertThat(h3.errors.single()).contains("exclusive")

        val h4 = Harness()
        assertThat(h4.run("--diff", "--out", "x")).isEqualTo(2)
        assertThat(h4.errors.single()).contains("analyzer drift")
    }
}
