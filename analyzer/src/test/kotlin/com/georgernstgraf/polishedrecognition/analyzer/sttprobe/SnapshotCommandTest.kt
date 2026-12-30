package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonParser
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path

/**
 * #364: `analyzer stt-probe snapshot` — CSV header, sorted `*.jsonl`, one row
 * per parsed record, compact sorted JSON for `params`/`responseFields`,
 * `errorText` re-redacted even for foreign rows, nulls → empty cells, LF
 * endings, quoting, the `snapshot: <n> rows -> <csv>` line and the
 * best-effort secret registration from the auth file.
 */
class SnapshotCommandTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Before
    fun resetRedaction() {
        ProbeRedaction.resetForTests()
    }

    @After
    fun cleanupRedaction() {
        ProbeRedaction.resetForTests()
    }

    private inner class Harness {
        val src: Path = tmp.newFolder("src-${System.nanoTime()}").toPath()
        val csv: Path = tmp.root.toPath().resolve("out-${System.nanoTime()}.csv")
        val lines = mutableListOf<String>()
        val errors = mutableListOf<String>()
        var authPath: Path = tmp.root.toPath().resolve("no-auth-${System.nanoTime()}.json")

        fun run(vararg args: String): Int {
            val all = mutableListOf("snapshot", "--from", src.toString(), "--csv", csv.toString())
            all.addAll(args)
            val seams = SttProbeCommand.Seams(
                authPath = authPath,
                print = { lines.add(it) },
                printErr = { errors.add(it) }
            )
            return SttProbeCommand.execute(Args(all), seams)
        }

        fun writeAuth(key: String) {
            authPath = tmp.root.toPath().resolve("auth-${System.nanoTime()}.json")
            Files.writeString(authPath, "{\"provider\":{\"key\":\"$key\"}}")
        }
    }

    private fun writeJsonl(dir: Path, name: String, vararg lines: String) {
        Files.writeString(dir.resolve(name), lines.joinToString("\n") + "\n")
    }

    /** Minimal RFC-4180 parser for the exported lines (quotes + doubled quotes). */
    private fun parseCsvLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < line.length && line[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        out.add(field.toString())
                        field.clear()
                    }
                    else -> field.append(ch)
                }
            }
            i++
        }
        out.add(field.toString())
        return out
    }

    @Test
    fun `header, sorted jsonl order, json cells, redaction of foreign rows and nulls`() {
        val h = Harness()
        h.writeAuth("FAKE-SECRET-0123456789")
        // write hand.jsonl before a.jsonl to prove the sorted file order
        writeJsonl(
            h.src, "hand.jsonl",
            "{\"timestamp\":\"2026-01-01T00:00:01Z\",\"run\":\"matrix\",\"provider\":\"openrouter\"," +
                "\"model\":\"hand\",\"axis\":\"x\",\"classification\":\"http 400\"," +
                "\"errorText\":\"raw bad key FAKE-SECRET-0123456789 leaked\",\"costUsd\":0.0}"
        )
        writeJsonl(
            h.src, "a.jsonl",
            "{\"timestamp\":\"2026-01-01T00:00:00Z\",\"run\":\"matrix\",\"provider\":\"openrouter\"," +
                "\"host\":\"openrouter.ai\",\"model\":\"m1\",\"axis\":\"baseline_verbose\"," +
                "\"encoding\":\"multipart\",\"format\":\"wav\",\"bytes\":100,\"durationS\":3.0," +
                "\"params\":{\"response_format\":\"verbose_json\"},\"httpStatus\":200," +
                "\"elapsedMs\":12,\"classification\":\"ok\",\"errorClass\":\"none\"," +
                "\"errorText\":null,\"responseFields\":{\"text\":true}," +
                "\"usageCostUsd\":null,\"costUsd\":0.25,\"costSource\":\"estimate\"," +
                "\"cumulativeCostUsd\":0.25}",
            "not json at all",
            "",
            "{\"timestamp\":\"2026-01-01T00:00:00Z\",\"run\":\"matrix\",\"provider\":\"openrouter\"," +
                "\"model\":\"m2\",\"axis\":\"baseline_verbose\"," +
                "\"classification\":\"not measured (budget)\",\"costUsd\":0.0}"
        )
        writeJsonl(
            h.src, "b.jsonl",
            "{\"run\":\"matrix\",\"model\":\"nested\"," +
                "\"params\":{\"b\":1,\"a\":{\"d\":2,\"c\":3}}," +
                "\"responseFields\":{\"z\":[2,1],\"a\":true}}"
        )

        assertThat(h.run()).isEqualTo(0)
        assertThat(h.errors).isEmpty()
        assertThat(h.lines).containsExactly("snapshot: 4 rows -> ${h.csv}")

        val text = Files.readString(h.csv)
        assertThat(text).doesNotContain("\r")
        val lines = text.split("\n").filter { it.isNotEmpty() }
        assertThat(lines).hasSize(5)
        assertThat(lines[0]).isEqualTo(SttProbeCommand.CSV_COLUMNS.joinToString(","))

        val parsed = lines.drop(1).map { parseCsvLine(it) }
        assertThat(parsed.all { it.size == SttProbeCommand.CSV_COLUMNS.size }).isTrue()
        // sorted *.jsonl: a.jsonl (m1, m2), b.jsonl (nested), hand.jsonl (hand)
        assertThat(parsed.map { row -> row[2] }).containsExactly(
            "openrouter", "openrouter", "", "openrouter"
        ).inOrder()
        assertThat(parsed.map { row -> row[4] }).containsExactly(
            "m1", "m2", "nested", "hand"
        ).inOrder()

        val m1 = parsed[0]
        val index = SttProbeCommand.CSV_COLUMNS.withIndex().associate { it.value to it.index }
        assertThat(m1[index.getValue("params")]).isEqualTo("{\"response_format\":\"verbose_json\"}")
        assertThat(m1[index.getValue("responseFields")]).isEqualTo("{\"text\":true}")
        assertThat(m1[index.getValue("responseFields")]).doesNotContain(" ")
        assertThat(m1[index.getValue("httpStatus")]).isEqualTo("200")
        assertThat(m1[index.getValue("durationS")]).isEqualTo("3.0")
        assertThat(m1[index.getValue("bytes")]).isEqualTo("100")
        assertThat(m1[index.getValue("usageCostUsd")]).isEqualTo("")
        assertThat(m1[index.getValue("errorText")]).isEqualTo("")
        assertThat(m1[index.getValue("costUsd")]).isEqualTo("0.25")

        assertThat(parsed[1][index.getValue("classification")]).isEqualTo("not measured (budget)")
        assertThat(parsed[1][index.getValue("httpStatus")]).isEqualTo("")

        val nested = parsed[2]
        assertThat(nested[index.getValue("params")])
            .isEqualTo("{\"a\":{\"c\":3,\"d\":2},\"b\":1}")
        assertThat(nested[index.getValue("responseFields")])
            .isEqualTo("{\"a\":true,\"z\":[2,1]}")

        val hand = parsed[3]
        assertThat(hand[index.getValue("errorText")])
            .isEqualTo("raw bad key [REDACTED] leaked")
        assertThat(hand[index.getValue("httpStatus")]).isEqualTo("")
        assertThat(hand[index.getValue("responseFields")]).isEqualTo("")

        assertThat(text).doesNotContain("FAKE-SECRET-0123456789")
        assertThat(text).contains("[REDACTED]")
    }

    @Test
    fun `engine jsonl null keys flow into the csv cells and empty top-level columns`() {
        val h = Harness()
        val params = JsonParser().parse("{\"a\":null,\"b\":1}").asJsonObject
        val ledger = Ledger(h.src, 15.0)
        ledger.append(
            "engine.jsonl",
            baseRecord(
                run = "catalog", provider = "openrouter", axis = "catalog",
                encoding = "none", params = params, cost = 0.0, costSource = "free"
            )
        )
        val raw = Files.readString(h.src.resolve("engine.jsonl"))
        assertThat(raw).contains("\"model\":null")
        assertThat(raw).contains("\"errorText\":null")
        assertThat(raw).contains("\"params\":{\"a\":null,\"b\":1}")

        assertThat(h.run()).isEqualTo(0)
        val cells = parseCsvLine(Files.readAllLines(h.csv)[1])
        val index = SttProbeCommand.CSV_COLUMNS.withIndex().associate { it.value to it.index }
        // compact sorted JSON cells keep the null key, like `json.dumps`
        assertThat(cells[index.getValue("params")]).isEqualTo("{\"a\":null,\"b\":1}")
        // top-level nulls still become empty columns
        assertThat(cells[index.getValue("model")]).isEqualTo("")
        assertThat(cells[index.getValue("errorText")]).isEqualTo("")
        assertThat(cells[index.getValue("usageCostUsd")]).isEqualTo("")
    }

    @Test
    fun `fields with commas and quotes are quoted like the python csv writer`() {
        val h = Harness()
        writeJsonl(
            h.src, "rows.jsonl",
            "{\"model\":\"m\",\"errorText\":\"bad, \\\"quoted\\\" text\"}"
        )
        assertThat(h.run()).isEqualTo(0)
        val body = Files.readAllLines(h.csv)[1]
        assertThat(body).contains("\"bad, \"\"quoted\"\" text\"")
        val cells = parseCsvLine(body)
        assertThat(cells[SttProbeCommand.CSV_COLUMNS.indexOf("errorText")])
            .isEqualTo("bad, \"quoted\" text")
    }

    @Test
    fun `the export succeeds without an auth file and skips malformed lines`() {
        val h = Harness()
        writeJsonl(
            h.src, "only.jsonl",
            "{broken",
            "{\"model\":\"ok\",\"errorText\":\"",
            "{\"model\":\"clean\"}"
        )
        assertThat(h.run()).isEqualTo(0)
        assertThat(h.lines).containsExactly("snapshot: 1 rows -> ${h.csv}")
        assertThat(h.errors).isEmpty()
    }

    @Test
    fun `missing source dir and missing csv option fail with exit code 2`() {
        val h = Harness()
        val missing = h.src.resolve("does-not-exist")
        val seams = SttProbeCommand.Seams(
            authPath = h.authPath,
            print = { h.lines.add(it) },
            printErr = { h.errors.add(it) }
        )
        val code = SttProbeCommand.execute(
            Args(listOf("snapshot", "--from", missing.toString(), "--csv", h.csv.toString())),
            seams
        )
        assertThat(code).isEqualTo(2)
        assertThat(h.errors.single()).contains("snapshot source $missing does not exist")
        assertThat(Files.exists(h.csv)).isFalse()

        val h2 = Harness()
        val seams2 = SttProbeCommand.Seams(
            authPath = h2.authPath,
            print = { h2.lines.add(it) },
            printErr = { h2.errors.add(it) }
        )
        val code2 = SttProbeCommand.execute(
            Args(listOf("snapshot", "--from", h2.src.toString())),
            seams2
        )
        assertThat(code2).isEqualTo(2)
        assertThat(h2.errors.single()).contains("missing required --csv")
    }
}
