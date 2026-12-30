package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.georgernstgraf.polishedrecognition.analyzer.drift.DriftCommand
import com.georgernstgraf.polishedrecognition.analyzer.drift.DriftDiff
import com.georgernstgraf.polishedrecognition.analyzer.drift.Fingerprint
import com.georgernstgraf.polishedrecognition.analyzer.drift.FingerprintCell
import com.georgernstgraf.polishedrecognition.analyzer.drift.FingerprintKey
import com.georgernstgraf.polishedrecognition.config.BaseUrls
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.abs

/**
 * #356/#368 (S6): `analyzer stt-probe self-test` (alias `--self-test`) — the
 * offline parity matrix of the retired Python harness `self_test()` (#347/#352).
 *
 * Every check is offline (no network, no credentials). The mapping of the 120
 * Python checks:
 *
 * - ported 1:1 under the same name: redaction (5), endpoint labels (10),
 *   ledger/snapshot (18), cost parsing (3), multipart/wav (3), matrix cells (7),
 *   fingerprint (16), defaults (32), drift diff/confirm (14), fingerprint mode
 *   checks `fingerprint-requires-mode`/`fingerprint-modes-exclusive` (2) and
 *   `parser-matrix-default-budget` (1).
 * - retired wrapper (subject `cmd_fingerprint --diff` wrapper, replaced by
 *   `analyzer drift` which always exits 0 with one status line): the six
 *   `wrapper-*` checks are replaced by `drift-exception-status-line-redacted`
 *   and `drift-empty-scope`; `wrapper-empty-scope-exit2` maps to the scope
 *   rule, `wrapper-exit0-no-change`/`wrapper-exit1-confirmed-body` to the
 *   `diff-unchanged`/`diff-confirmed-app-exit1`/`diff-body-app-section` checks
 *   and `DriftCommandTest`.
 * - deviated with reason: `parser-fingerprint-default-budget` (0.20 USD) ->
 *   `drift-default-budget-5-usd` (owner decision F2: the drift cap is 5.0 USD);
 *   `parser-fingerprint-explicit-budget` -> `parser-budget-override` (the
 *   shared `--budget-usd` option parser); `fingerprint-diff-requires-out`
 *   -> `fingerprint-diff-retired-exit2` (`--diff` is not part of `stt-probe`
 *   any more; `analyzer drift` has no `--out`).
 * - Kotlin additions: rounding tie cases (CPython-exact `roundTo`), the
 *   stt-probe exit-code convention (0 success, 1 reserved, 2
 *   environment/usage/infrastructure).
 *
 * Prints one `PASS <name>` / `FAIL <name> <detail>` line per check, a failure
 * summary and `all self-test checks PASS (offline, no network)` only when
 * every check passed; exit 0 on all-pass, 1 otherwise.
 */
internal object SelfTestCommand {

    private class Checker(private val print: (String) -> Unit) {
        val failures = mutableListOf<String>()
        var total = 0

        fun check(name: String, cond: Boolean, detail: String = "") {
            total++
            if (cond) {
                print("PASS $name")
            } else {
                print("FAIL $name $detail")
                failures.add(name)
            }
        }
    }

    fun run(seams: SttProbeCommand.Seams): Int {
        val checker = Checker(seams.print)
        ProbeRedaction.resetForTests()
        try {
            checkRedaction(checker)
            checkLabels(checker)
            checkLedgerAndSnapshot(checker)
            checkParsingHelpers(checker)
            checkMultipartAndWav(checker)
            checkMatrixCells(checker)
            checkFingerprint(checker)
            checkDefaults(checker)
            checkDriftDiff(checker)
            checkWrapperAndParser(checker)
            checkConventions(checker)
        } catch (e: Exception) {
            val raw = e.message ?: e.javaClass.simpleName
            checker.check(
                "self-test-exception",
                false,
                ProbeRedaction.redact(raw) ?: raw
            )
        } finally {
            ProbeRedaction.resetForTests()
        }
        if (checker.failures.isNotEmpty()) {
            seams.print("")
            seams.print(
                "${checker.failures.size} check(s) FAILED: ${checker.failures.joinToString(", ")}"
            )
            return 1
        }
        seams.print("")
        seams.print("all self-test checks PASS (offline, no network)")
        return 0
    }

    // 1) redaction: exact secret value + backstop shapes + truncation
    private fun checkRedaction(c: Checker) {
        val fakeSecret = "FAKE-" + "SECRET-" + "0123456789"
        ProbeRedaction.registerSecret(fakeSecret)
        val headerWord = "Bea" + "rer"
        val sample = "HTTP error: $headerWord $fakeSecret rejected; token $fakeSecret"
        val red = ProbeRedaction.redact(sample) ?: ""
        c.check("redact-exact-secret", fakeSecret !in red && ProbeConstants.REDACTED in red, red)
        val shaped = "leak " + "s" + "k-" + "ABCDEFGHJKLMNPQRSTUVWXYZ012345" + " end"
        val shapedRed = ProbeRedaction.redact(shaped) ?: ""
        c.check("redact-backstop-sk", "ABCDEFGHJKLMNPQRSTUVWXYZ" !in shapedRed)
        val gq = "leak " + "g" + "sk_" + "ABCDEFGHJKLMNPQRSTUVWXYZ012345" + " end"
        val gqRed = ProbeRedaction.redact(gq) ?: ""
        c.check("redact-backstop-gsk", "ABCDEFGHJKLMNPQRSTUVWXYZ" !in gqRed)
        val hdr = "leak " + headerWord + " " + "TOKENVALUE0123456789"
        val hdrRed = ProbeRedaction.redact(hdr) ?: ""
        c.check("redact-backstop-bearer", "TOKENVALUE0123456789" !in hdrRed)
        val longText = "x".repeat(900)
        c.check(
            "redact-truncate",
            (ProbeRedaction.redact(longText) ?: "").length <= ProbeConstants.TEXT_LIMIT + 1
        )
    }

    // 2) endpoint classification (B2 rules)
    private fun checkLabels(c: Checker) {
        c.check(
            "label-exists",
            deriveEndpointLabel(200, 400) == Labels.EXISTS
        )
        c.check(
            "label-exists-401",
            deriveEndpointLabel(200, 401) == Labels.EXISTS
        )
        c.check(
            "label-exists-422",
            deriveEndpointLabel(200, 422) == Labels.EXISTS
        )
        c.check(
            "label-no-endpoint",
            deriveEndpointLabel(200, 404) == Labels.NO_ENDPOINT
        )
        c.check(
            "label-no-endpoint-405",
            deriveEndpointLabel(200, 405) == Labels.NO_ENDPOINT
        )
        c.check(
            "label-unclear-auth",
            deriveEndpointLabel(401, 400) == "unclear (auth/base)"
        )
        c.check(
            "label-unclear-network",
            deriveEndpointLabel(null, null) == "unclear (network)"
        )
        c.check(
            "label-residual",
            deriveEndpointLabel(200, 429) == "unclear (429)"
        )
        c.check(
            "label-oauth",
            deriveEndpointLabel(401, null, oauth = true) == "not checked (http 401)"
        )
        c.check(
            "label-oauth-ok",
            deriveEndpointLabel(200, 404, oauth = true) == Labels.NO_ENDPOINT
        )
    }

    // 3) budget brake + ledger resume + CSV snapshot (temp dir, no network)
    private fun checkLedgerAndSnapshot(c: Checker) {
        val fakeSecret = "FAKE-" + "SECRET-" + "0123456789"
        val tmp = Files.createTempDirectory("stt-probe-selftest-")
        try {
            val led = Ledger(tmp, 1.0)
            c.check("ledger-empty", led.total == 0.0)
            c.check("ledger-can-spend", led.canSpend(0.5) && !led.canSpend(1.5))
            val rec = baseRecord(
                run = "matrix", provider = "openrouter", model = "m1",
                axis = "baseline_verbose", encoding = "multipart", format = "wav",
                bytes = 100, durationS = 3.0,
                params = MatrixCells.params("response_format" to "verbose_json"),
                httpStatus = 200, elapsedMs = 12, classification = Labels.OK,
                errorClass = "none", errorText = null,
                responseFields = JsonParser().parse("{\"text\":true}"),
                usageCost = null, cost = 0.25, costSource = "estimate", note = "hello"
            )
            led.append("matrix.jsonl", rec)
            c.check("ledger-cumulative", abs(led.total - 0.25) < 1e-9)
            val firstRow = Files.readAllLines(tmp.resolve("matrix.jsonl"))[0]
            val firstParsed = JsonParser().parse(firstRow).asJsonObject
            c.check(
                "ledger-record-cumulative",
                abs(firstParsed.doubleOrZero("cumulativeCostUsd") - 0.25) < 1e-9
            )
            // central redaction: a secret seeded into errorText must never
            // reach the JSONL row
            val poisonedRec = baseRecord(
                run = "matrix", provider = "openrouter", model = "m_secret",
                axis = "baseline_verbose", encoding = "multipart", format = "wav",
                bytes = 100, durationS = 3.0, params = JsonObject(),
                httpStatus = 400, elapsedMs = 5, classification = "http 400",
                errorClass = "bad_request",
                errorText = "bad key $fakeSecret rejected",
                cost = 0.0, costSource = "none"
            )
            led.append("matrix.jsonl", poisonedRec)
            val jsonlText = Files.readString(tmp.resolve("matrix.jsonl"))
            c.check("jsonl-no-secret-values", fakeSecret !in jsonlText)
            c.check("jsonl-error-redacted", ProbeConstants.REDACTED in jsonlText)
            val written = jsonlText.split("\n")
                .filter { it.isNotEmpty() }
                .map { JsonParser().parse(it).asJsonObject }
            c.check("jsonl-lead-total-still-025", abs(led.total - 0.25) < 1e-9)
            val required = listOf(
                "timestamp", "run", "provider", "host", "model", "axis",
                "encoding", "format", "bytes", "durationS", "params",
                "httpStatus", "elapsedMs", "classification", "errorClass",
                "errorText", "responseFields", "usageCostUsd", "costUsd",
                "costSource", "cumulativeCostUsd"
            )
            c.check(
                "jsonl-schema-keys",
                written.all { row -> required.all { row.has(it) } }
            )
            c.check(
                "jsonl-schema-classification",
                written.all { row ->
                    val element = row.get("classification")
                    element != null && !element.isJsonNull && element.asString.isNotEmpty()
                }
            )
            c.check(
                "jsonl-schema-errortext-limit",
                written.all { row ->
                    val element = row.get("errorText")
                    element == null || element.isJsonNull ||
                        element.asString.length <= ProbeConstants.TEXT_LIMIT + 1
                }
            )
            // resume across runs: a fresh Ledger recovers the total from JSONL
            val led2 = Ledger(tmp, 1.0)
            c.check("ledger-resume", abs(led2.total - 0.25) < 1e-9)
            c.check("ledger-brake-blocks", led2.canSpend(0.5) && !led2.canSpend(0.9))
            // CSV snapshot export
            val budgetRec = baseRecord(
                run = "matrix", provider = "openrouter", model = "m2",
                axis = "baseline_verbose", encoding = "multipart", format = "wav",
                bytes = 100, durationS = 3.0, params = JsonObject(),
                classification = Labels.NOT_MEASURED_BUDGET,
                cost = 0.0, costSource = "none"
            )
            led2.append("matrix.jsonl", budgetRec)
            // second layer: a row that never passed base_record (hand-edited
            // file / older tool version) still must not export its secret
            val handRow = "{\"timestamp\": \"2026-01-01T00:00:00Z\", \"run\": \"matrix\", " +
                "\"provider\": \"openrouter\", \"model\": \"hand\", \"axis\": \"x\", " +
                "\"classification\": \"http 400\", " +
                "\"errorText\": \"raw bad key $fakeSecret leaked\", \"costUsd\": 0.0}"
            Files.writeString(tmp.resolve("hand.jsonl"), handRow + "\n")
            val csvPath = tmp.resolve("out.csv")
            val snapshotSeams = SttProbeCommand.Seams(
                authPath = tmp.resolve("no-auth.json"),
                print = { },
                printErr = { }
            )
            SttProbeCommand.execute(
                Args(
                    listOf(
                        "snapshot", "--from", tmp.toString(),
                        "--csv", csvPath.toString()
                    )
                ),
                snapshotSeams
            )
            val text = Files.readString(csvPath)
            val csvLines = text.trimEnd('\n').split("\n")
            c.check(
                "snapshot-header",
                csvLines[0].split(",")[0] == "timestamp" && "costUsd" in csvLines[0]
            )
            c.check("snapshot-rows", csvLines.size == 5, csvLines.size.toString())
            c.check("snapshot-budget-label", Labels.NOT_MEASURED_BUDGET in text)
            val parsedRows = FingerprintCommand.parseCsv(text)
            val m1Row = parsedRows.firstOrNull { it["model"] == "m1" }
            val fieldsCell = m1Row?.get("responseFields") ?: ""
            c.check(
                "snapshot-fields-json",
                parsedRows.size == 4 && m1Row != null && "\"text\":true" in fieldsCell
            )
            c.check("snapshot-no-secret-values", fakeSecret !in text)
            c.check("snapshot-redacts-foreign-row", ProbeConstants.REDACTED in text)
        } finally {
            deleteRecursively(tmp)
        }
    }

    // 4) cost parsing helpers
    private fun checkParsingHelpers(c: Checker) {
        val body = "{\"text\":\"hi\",\"usage\":{\"cost\":0.00123}}".toByteArray(Charsets.UTF_8)
        val cost = usageCostFromBody(body)
        c.check("usage-cost", cost != null && abs(cost - 0.00123) < 1e-9)
        val fields = responseFieldsOf(body)
        val textFlag = fields?.get("text")
        val segmentsFlag = fields?.get("segments")
        c.check(
            "response-fields",
            textFlag != null && textFlag.asBoolean &&
                segmentsFlag != null && !segmentsFlag.asBoolean
        )
        c.check(
            "usage-cost-absent",
            usageCostFromBody("{\"text\":\"x\"}".toByteArray(Charsets.UTF_8)) == null
        )
    }

    // 5) request serialisation: multipart and wav helpers
    private fun checkMultipartAndWav(c: Checker) {
        val multipart = buildMultipart(
            listOf("model" to "m", "response_format" to "json"),
            FilePart("file", "audio.wav", "audio/wav", "RIFF".toByteArray(Charsets.UTF_8))
        )
        c.check(
            "multipart-content-type",
            multipart.contentType.startsWith("multipart/form-data; boundary=")
        )
        val bodyText = String(multipart.body, Charsets.UTF_8)
        c.check(
            "multipart-has-parts",
            "name=\"model\"" in bodyText && "name=\"file\"" in bodyText
        )
        val pcm = ByteArray(200) { index -> if (index % 2 == 0) 0 else 1 }
        val wav = Fixtures.wavBytesOf(200_100, pcm)
        c.check(
            "wav-helper-size",
            wav.size == 200_100 && String(wav, 0, 4, Charsets.US_ASCII) == "RIFF"
        )
    }

    // 6) matrix cells cover the axes
    private fun checkMatrixCells(c: Checker) {
        val axes = MatrixCells.all().map { it.axis }
        for (needed in listOf(
            "baseline_verbose", "encoding_json", "response_format_json",
            "param_language", "format_ogg", "error_bad_format"
        )) {
            c.check("cell-$needed", needed in axes)
        }
        c.check("cell-count", axes.size == 15, axes.size.toString())
    }

    // 7) #347 fingerprint canonicalisation, baseline reproduction
    private fun checkFingerprint(c: Checker) {
        c.check(
            "fingerprint-app-relevant-set",
            Fingerprint.APP_RELEVANT_AXES == setOf(
                "baseline_verbose", "response_format_json", "param_prompt",
                "format_ogg", "limit_duration_bound", "limit_bytes_bound"
            )
        )
        c.check(
            "fingerprint-app-relevant-non-axis",
            !Fingerprint.isAppRelevant("encoding_json") &&
                !Fingerprint.isAppRelevant("error_bad_format")
        )
        c.check(
            "fingerprint-skip-axes",
            Fingerprint.SKIP_FINGERPRINT_AXES == setOf(
                "catalog", "limit_duration", "limit_bytes",
                "limit_duration_summary", "limit_bytes_summary"
            )
        )
        val fieldNames = Fingerprint.responseFieldNames(
            JsonParser().parse("{\"_keys\":[\"b\",\"a\"]}")
        )
        c.check(
            "fingerprint-fields-json-text",
            fieldNames == "a,b" && Fingerprint.responseFieldNames(null) == ""
        )

        fun rec(
            provider: String,
            model: String,
            axis: String,
            status: String,
            classification: String,
            errorClass: String,
            responseFields: String,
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

        val synth = listOf(
            rec(
                "z", "m2", "baseline_verbose", "200", Labels.OK, "none",
                "{\"_keys\":[\"usage\",\"text\"],\"text\":true}",
                mapOf("timestamp" to "t1", "elapsedMs" to "10", "costUsd" to "0.5")
            ),
            rec(
                "a", "m1", "param_prompt", "400", "http 400", "bad_request", "",
                mapOf("timestamp" to "t2", "elapsedMs" to "99", "costUsd" to "0.0")
            ),
            rec(
                "a", "m1", "encoding_json", "200", Labels.OK, "none",
                "{\"_keys\":[\"b\",\"a\"]}",
                mapOf("timestamp" to "t3", "elapsedMs" to "1", "costUsd" to "0.1")
            ),
            rec("a", "m1", "catalog", "200", Labels.OK, "none", ""),
            rec("a", "m1", "limit_duration", "200", Labels.OK, "none", "")
        )
        val synthRows = FingerprintCommand.fingerprintRows(synth)
        val keyEncoding = FingerprintKey("a", "m1", "encoding_json")
        val keyPrompt = FingerprintKey("a", "m1", "param_prompt")
        val keyBaseline = FingerprintKey("z", "m2", "baseline_verbose")
        c.check(
            "fingerprint-synthetic-keys",
            synthRows.keys.sorted() == listOf(keyEncoding, keyPrompt, keyBaseline),
            synthRows.keys.sorted().toString()
        )
        c.check(
            "fingerprint-fields-sorted",
            synthRows[keyBaseline]?.responseFields == "text,usage" &&
                synthRows[keyEncoding]?.responseFields == "a,b"
        )
        val synthText = Fingerprint.render(synthRows)
        val synthLines = synthText.trimEnd('\n').split("\n")
        c.check(
            "fingerprint-header",
            synthLines[0] == Fingerprint.COLUMNS.joinToString("\t")
        )
        c.check(
            "fingerprint-app-column",
            synthLines[1].split("\t")[3] == "false" &&
                synthLines[2].split("\t")[3] == "true" &&
                synthLines[3].split("\t")[3] == "true"
        )
        c.check(
            "fingerprint-round-trip",
            Fingerprint.parse(synthText) == synthRows
        )
        c.check(
            "fingerprint-render-deterministic",
            Fingerprint.render(FingerprintCommand.fingerprintRows(synth.reversed())) == synthText
        )

        val dupIdentical = listOf(
            rec(
                "p", "m", "baseline_verbose", "200", Labels.OK, "none",
                "{\"_keys\":[\"text\"]}",
                mapOf("timestamp" to "t1", "elapsedMs" to "10", "costUsd" to "0.1")
            ),
            rec(
                "p", "m", "baseline_verbose", "200", Labels.OK, "none",
                "{\"_keys\":[\"text\"]}",
                mapOf("timestamp" to "t2", "elapsedMs" to "99", "costUsd" to "0.9")
            )
        )
        val dupRows = FingerprintCommand.fingerprintRows(dupIdentical)
        val dupKey = FingerprintKey("p", "m", "baseline_verbose")
        c.check(
            "fingerprint-identical-duplicates-collapse",
            dupRows.size == 1 &&
                dupRows[dupKey] == FingerprintCell("200", Labels.OK, "none", "text")
        )
        c.check(
            "fingerprint-metadata-ignored",
            Fingerprint.render(FingerprintCommand.fingerprintRows(dupIdentical.take(1))) ==
                Fingerprint.render(FingerprintCommand.fingerprintRows(dupIdentical))
        )
        val conflictA = rec(
            "p", "m", "baseline_verbose", "400", "http 400", "bad_request", ""
        )
        val conflictB = rec(
            "p", "m", "baseline_verbose", "200", Labels.OK, "none",
            "{\"_keys\":[\"text\"]}"
        )
        val cellA = FingerprintCommand.measurementTuple(conflictA)
        val cellB = FingerprintCommand.measurementTuple(conflictB)
        val comparator = compareBy<FingerprintCell> { it.status }
            .thenBy { it.classification }
            .thenBy { it.errorClass }
            .thenBy { it.responseFields }
        val maxTuple = if (comparator.compare(cellA, cellB) >= 0) cellA else cellB
        val rowsAB = FingerprintCommand.fingerprintRows(listOf(conflictA, conflictB))
        val rowsBA = FingerprintCommand.fingerprintRows(listOf(conflictB, conflictA))
        c.check(
            "fingerprint-conflicting-duplicates-max",
            rowsAB[dupKey] == maxTuple && rowsBA[dupKey] == maxTuple
        )

        val repoRoot = repoRoot()
        val measurementsCsv = repoRoot?.resolve("docs/research/2026-12-stt-endpoints-measurements.csv")
        if (measurementsCsv != null && Files.isRegularFile(measurementsCsv)) {
            val baselineRows = FingerprintCommand.fingerprintFromCsv(measurementsCsv)
            val baselineApp = baselineRows.keys.count { Fingerprint.isAppRelevant(it.axis) }
            c.check(
                "fingerprint-baseline-keys",
                baselineRows.size == 831,
                baselineRows.size.toString()
            )
            c.check(
                "fingerprint-baseline-app-relevant",
                baselineApp == 224,
                baselineApp.toString()
            )
            val baselineText = Fingerprint.render(baselineRows)
            val fingerprintPath = repoRoot.resolve("scripts/stt-probe/fingerprint.tsv")
            if (Files.isRegularFile(fingerprintPath)) {
                c.check(
                    "fingerprint-baseline-byte-identical",
                    Files.readString(fingerprintPath, Charsets.UTF_8) == baselineText
                )
            } else {
                c.check("fingerprint-baseline-file-present", false, "$fingerprintPath missing")
            }
        }
    }

    // 9) #352 shipped STT defaults from the fingerprint (offline)
    private fun checkDefaults(c: Checker) {
        val normCases = listOf(
            Triple(
                "openrouter-case", "https://OpenRouter.ai/api/v1",
                "https://openrouter.ai/api/v1/"
            ),
            Triple(
                "trimmed", " https://openrouter.ai/api/v1/ ",
                "https://openrouter.ai/api/v1/"
            ),
            Triple(
                "multi-slash", "https://openrouter.ai/api/v1///",
                "https://openrouter.ai/api/v1/"
            ),
            Triple("empty", "", ""),
            Triple("blank", "   ", ""),
            Triple("no-scheme", "not a url", "not a url/"),
            Triple(
                "path-case", "https://api.example/OpenAI/v1",
                "https://api.example/OpenAI/v1/"
            ),
            Triple(
                "scheme-case", "HTTPS://OpenRouter.ai/api/v1/",
                "https://openrouter.ai/api/v1/"
            )
        )
        for ((label, raw, want) in normCases) {
            val got = BaseUrls.normalizeBaseUrl(raw)
            c.check("defaults-normalize-$label", got == want, "$got != $want")
        }

        fun dcell(status: String, classification: String): FingerprintCell =
            FingerprintCell(
                status, classification,
                if (classification == Labels.OK) "none" else "bad_request", ""
            )

        val synth = linkedMapOf(
            FingerprintKey("groq", "m-ok", "baseline_verbose") to dcell("200", Labels.OK),
            FingerprintKey("groq", "m-ok", "param_prompt") to dcell("200", Labels.OK),
            FingerprintKey("groq", "m-json", "baseline_verbose") to dcell("400", "http 400"),
            FingerprintKey("groq", "m-json", "response_format_json") to dcell("200", Labels.OK),
            FingerprintKey("groq", "m-json", "param_prompt") to dcell("400", "http 400"),
            FingerprintKey("groq", "m-json-unproven", "baseline_verbose") to dcell("400", "http 400"),
            FingerprintKey("groq", "m-json-unproven", "response_format_json") to dcell("404", "http 404"),
            FingerprintKey("groq", "m-json-unproven", "param_prompt") to dcell("200", Labels.OK),
            FingerprintKey("groq", "m-nothing", "baseline_verbose") to dcell("404", "http 404"),
            FingerprintKey("groq", "m-nothing", "param_prompt") to
                FingerprintCell("", Labels.NOT_MEASURED_NO_KEY, "config", ""),
            FingerprintKey("groq", "m-prompt-only", "param_prompt") to dcell("200", Labels.OK),
            FingerprintKey("groq", "m-batch:batch", "param_prompt") to dcell("400", "http 400"),
            FingerprintKey("groq", ProbeConstants.PROBE_MODEL, "baseline_verbose") to
                dcell("200", Labels.OK),
            FingerprintKey("groq", "", "baseline_verbose") to dcell("200", Labels.OK),
            FingerprintKey("opencode", "m-open", "baseline_verbose") to dcell("200", Labels.OK),
            FingerprintKey("opencode-go", "m-go", "baseline_verbose") to dcell("200", Labels.OK)
        )
        val ents = DefaultsCommand.defaultsEntries(synth, "2026-12-29")
        val groqUrl = "https://api.groq.com/openai/v1/"
        val opencodeUrl = "https://opencode.ai/inference/openai/v1/"
        val opencodeGoUrl = "https://opencode.ai/inference/go/openai/v1/"
        val groqBucket: JsonObject? = ents.get(groqUrl)
            ?.takeIf { it.isJsonObject }?.asJsonObject

        fun entryIs(model: String, expected: String): Boolean {
            val got = groqBucket?.get(model) ?: return false
            return got == JsonParser().parse(expected)
        }

        c.check(
            "defaults-verbose-prompt",
            entryIs(
                "m-ok",
                "{\"responseFormat\":\"verbose_json\",\"prompt\":true,\"fingerprintDate\":\"2026-12-29\"}"
            ),
            groqBucket?.get("m-ok")?.toString() ?: ""
        )
        c.check(
            "defaults-json-refusal",
            entryIs(
                "m-json",
                "{\"responseFormat\":\"json\",\"prompt\":false,\"fingerprintDate\":\"2026-12-29\"}"
            ),
            groqBucket?.get("m-json")?.toString() ?: ""
        )
        c.check(
            "defaults-json-unproven-omits-format",
            entryIs(
                "m-json-unproven",
                "{\"prompt\":true,\"fingerprintDate\":\"2026-12-29\"}"
            ),
            groqBucket?.get("m-json-unproven")?.toString() ?: ""
        )
        c.check("defaults-unknown-omitted", groqBucket?.has("m-nothing") != true)
        c.check(
            "defaults-prompt-only-omits-format",
            entryIs(
                "m-prompt-only",
                "{\"prompt\":true,\"fingerprintDate\":\"2026-12-29\"}"
            )
        )
        c.check("defaults-skip-batch", groqBucket?.has("m-batch:batch") != true)
        c.check("defaults-skip-probe-model", groqBucket?.has(ProbeConstants.PROBE_MODEL) != true)
        c.check("defaults-skip-provider-level", groqBucket?.has("") != true)
        val opencodeBucket: JsonObject? = ents.get(opencodeUrl)
            ?.takeIf { it.isJsonObject }?.asJsonObject
        val opencodeGoBucket: JsonObject? = ents.get(opencodeGoUrl)
            ?.takeIf { it.isJsonObject }?.asJsonObject
        c.check(
            "defaults-provider-url-mapping",
            ents.keySet().toSet() == setOf(groqUrl, opencodeUrl, opencodeGoUrl) &&
                opencodeBucket?.has("m-open") == true &&
                opencodeGoBucket?.has("m-go") == true
        )
        var unknownRaised = false
        try {
            DefaultsCommand.defaultsEntries(
                mapOf(
                    FingerprintKey("nope", "m", "param_prompt") to dcell("200", Labels.OK)
                ),
                "2026-12-29"
            )
        } catch (e: IllegalArgumentException) {
            unknownRaised = "nope" in (e.message ?: "")
        }
        c.check("defaults-unknown-provider-raises", unknownRaised)

        val reversedSynth = LinkedHashMap<FingerprintKey, FingerprintCell>()
        for (key in synth.keys.reversed()) reversedSynth[key] = synth.getValue(key)
        val defaultsText = DefaultsCommand.renderDefaults(
            DefaultsCommand.defaultsEntries(synth, "2026-12-29")
        )
        c.check(
            "defaults-render-deterministic",
            defaultsText == DefaultsCommand.renderDefaults(
                DefaultsCommand.defaultsEntries(reversedSynth, "2026-12-29")
            )
        )
        val payload = JsonParser().parse(defaultsText).asJsonObject
        val formatVersion = payload.get("formatVersion")
        c.check(
            "defaults-top-level-keys",
            payload.keySet().toSet() == setOf("entries", "formatVersion") &&
                formatVersion != null && !formatVersion.isJsonNull &&
                formatVersion.asInt == 1
        )
        val payloadEntries = payload.get("entries")
        var datesOk = payloadEntries != null && payloadEntries.isJsonObject
        if (payloadEntries != null && payloadEntries.isJsonObject) {
            for ((_, bucketElement) in payloadEntries.asJsonObject.entrySet()) {
                if (!bucketElement.isJsonObject) {
                    datesOk = false
                    continue
                }
                for ((_, entryElement) in bucketElement.asJsonObject.entrySet()) {
                    val dateElement = if (entryElement.isJsonObject) {
                        entryElement.asJsonObject.get("fingerprintDate")
                    } else {
                        null
                    }
                    if (dateElement == null || dateElement.isJsonNull ||
                        dateElement.asString != "2026-12-29"
                    ) {
                        datesOk = false
                    }
                }
            }
        }
        c.check("defaults-date-on-every-entry", datesOk)

        val tmp = Files.createTempDirectory("stt-probe-selftest-defaults-")
        try {
            val synthFile = tmp.resolve("fingerprint.tsv")
            Files.writeString(synthFile, Fingerprint.render(synth), Charsets.UTF_8)
            val outFile = tmp.resolve("defaults.json")

            fun callCli(vararg argv: String): Triple<Int, String, String> {
                val out = StringBuilder()
                val err = StringBuilder()
                val seams = SttProbeCommand.Seams(
                    authPath = tmp.resolve("no-auth.json"),
                    print = { },
                    printErr = { err.append(it).append("\n") },
                    writeOut = { out.append(it) }
                )
                val rc = SttProbeCommand.execute(Args(listOf("defaults") + argv), seams)
                return Triple(rc, out.toString(), err.toString())
            }

            val (rc1, out1, err1) = callCli(
                "--baseline", synthFile.toString(),
                "--out", outFile.toString(), "--date", "2026-12-29"
            )
            c.check(
                "defaults-e2e-out-file",
                rc1 == 0 && out1.isEmpty() && err1.isEmpty() &&
                    Files.isRegularFile(outFile) &&
                    Files.readString(outFile, Charsets.UTF_8) == defaultsText,
                "rc=$rc1 out=$out1 err=$err1"
            )
            val (rc2, out2, err2) = callCli(
                "--baseline", synthFile.toString(), "--date", "2026-12-29"
            )
            c.check(
                "defaults-e2e-stdout",
                rc2 == 0 && out2 == defaultsText && err2.isEmpty(),
                "rc=$rc2 out=$out2 err=$err2"
            )
            val (rc3, out3, err3) = callCli(
                "--baseline", synthFile.toString(), "--out", outFile.toString()
            )
            c.check(
                "defaults-missing-date-exit2",
                rc3 == 2 && out3.isEmpty() && "--date" in err3,
                "rc=$rc3 err=$err3"
            )
            val (rc4, out4, err4) = callCli(
                "--baseline", tmp.resolve("missing.tsv").toString(),
                "--date", "2026-12-29"
            )
            c.check(
                "defaults-missing-baseline-exit2",
                rc4 == 2 && out4.isEmpty() && err4.startsWith("defaults:"),
                err4
            )
            for (badDate in listOf("29.12.2026", "2026-02-30")) {
                val (rc, out, err) = callCli(
                    "--baseline", synthFile.toString(), "--date", badDate
                )
                c.check(
                    "defaults-malformed-date-$badDate-exit2",
                    rc == 2 && out.isEmpty() && err.startsWith("defaults:"),
                    err
                )
            }
            val badFile = tmp.resolve("bad.tsv")
            Files.writeString(badFile, "not a fingerprint\n", Charsets.UTF_8)
            val (rcBad, outBad, errBad) = callCli(
                "--baseline", badFile.toString(), "--date", "2026-12-29"
            )
            c.check(
                "defaults-malformed-baseline-exit2",
                rcBad == 2 && outBad.isEmpty() && errBad.startsWith("defaults:"),
                errBad
            )
            val unknownFile = tmp.resolve("unknown.tsv")
            Files.writeString(
                unknownFile,
                Fingerprint.render(
                    mapOf(
                        FingerprintKey("nope", "m", "param_prompt") to
                            dcell("200", Labels.OK)
                    )
                ),
                Charsets.UTF_8
            )
            val (rcUnknown, outUnknown, errUnknown) = callCli(
                "--baseline", unknownFile.toString(), "--date", "2026-12-29"
            )
            c.check(
                "defaults-unknown-provider-exit2",
                rcUnknown == 2 && outUnknown.isEmpty() &&
                    errUnknown.startsWith("defaults:") && "nope" in errUnknown,
                errUnknown
            )
        } finally {
            deleteRecursively(tmp)
        }

        val repoRoot = repoRoot()
        val fingerprintPath = repoRoot?.resolve("scripts/stt-probe/fingerprint.tsv")
        if (fingerprintPath != null && Files.isRegularFile(fingerprintPath)) {
            val committed = Fingerprint.parse(Files.readString(fingerprintPath, Charsets.UTF_8))
            val probeModels = committed.keys
                .filter { it.axis == "error_unknown_model" }
                .map { it.model }
                .distinct()
                .sorted()
            c.check(
                "defaults-probe-model-matches-fingerprint",
                probeModels.size == 1 && probeModels[0] == ProbeConstants.PROBE_MODEL,
                probeModels.toString()
            )
            val defaultsPath = repoRoot.resolve(
                "core/src/main/resources/com/georgernstgraf/polishedrecognition/stt-defaults.json"
            )
            if (Files.isRegularFile(defaultsPath)) {
                val committedDefaultsText = Files.readString(defaultsPath, Charsets.UTF_8)
                val committedDefaults = JsonParser().parse(committedDefaultsText).asJsonObject
                val dates = mutableSetOf<String>()
                val committedEntries = committedDefaults.get("entries")
                if (committedEntries != null && committedEntries.isJsonObject) {
                    for ((_, bucketElement) in committedEntries.asJsonObject.entrySet()) {
                        if (!bucketElement.isJsonObject) continue
                        for ((_, entryElement) in bucketElement.asJsonObject.entrySet()) {
                            if (!entryElement.isJsonObject) continue
                            val dateElement = entryElement.asJsonObject.get("fingerprintDate")
                            if (dateElement != null && !dateElement.isJsonNull) {
                                dates.add(dateElement.asString)
                            }
                        }
                    }
                }
                c.check("defaults-committed-single-date", dates.size == 1, dates.toString())
                val committedDate = if (dates.size == 1) dates.first() else ""
                val regenerated = DefaultsCommand.renderDefaults(
                    DefaultsCommand.defaultsEntries(committed, committedDate)
                )
                c.check(
                    "defaults-committed-byte-identical",
                    committedDefaultsText == regenerated
                )
            } else {
                c.check("defaults-committed-file-present", false, "$defaultsPath missing")
            }
        }
    }

    // 9b) #347 drift diff/confirm rules
    private fun checkDriftDiff(c: Checker) {
        val baseKey = FingerprintKey("groq", "m", "baseline_verbose")
        val baseCell = FingerprintCell("200", Labels.OK, "none", "text,usage")
        val obsKey = FingerprintKey("groq", "m", "encoding_json")
        val obsCell = FingerprintCell("200", Labels.OK, "none", "text")
        val base = linkedMapOf(baseKey to baseCell, obsKey to obsCell)
        val changedCell = FingerprintCell("400", "http 400", "bad_request", "")
        val neverCalled: (FingerprintKey) -> FingerprintCell = {
            throw AssertionError("remeasure must not be called")
        }

        val unchanged = DriftDiff.diff(base, LinkedHashMap(base), neverCalled)
        c.check(
            "diff-unchanged",
            unchanged.code == 0 && unchanged.changed.isEmpty() &&
                unchanged.transient.isEmpty() && unchanged.infra == null
        )

        val freshChanged = base + (baseKey to changedCell)
        val calls = mutableListOf<FingerprintKey>()
        val confirmed = DriftDiff.diff(base, freshChanged, { key ->
            calls.add(key)
            changedCell
        })
        val body = if (confirmed.changed.isNotEmpty()) {
            DriftDiff.renderIssueBody(confirmed.changed)
        } else {
            ""
        }
        c.check(
            "diff-confirmed-app-exit1",
            confirmed.code == 1 && confirmed.changed.size == 1 &&
                calls == listOf(baseKey) && confirmed.transient.isEmpty() &&
                confirmed.infra == null
        )
        c.check(
            "diff-body-app-section",
            "### App-relevant" in body && "### Observation" !in body &&
                "- `groq` / `m` / `baseline_verbose`" in body &&
                "httpStatus `200` -> `400`" in body
        )

        val freshObs = base + (obsKey to changedCell)
        val observation = DriftDiff.diff(base, freshObs, { key -> freshObs.getValue(key) })
        val obsBody = if (observation.changed.isNotEmpty()) {
            DriftDiff.renderIssueBody(observation.changed)
        } else {
            ""
        }
        c.check(
            "diff-body-observation-section",
            observation.code == 1 && "### Observation" in obsBody &&
                "### App-relevant" !in obsBody &&
                "- `groq` / `m` / `encoding_json`" in obsBody
        )

        val transient = DriftDiff.diff(base, freshChanged, { key -> base.getValue(key) })
        c.check(
            "diff-transient-revert-exit0",
            transient.code == 0 && transient.changed.isEmpty() &&
                transient.transient.size == 1 && transient.infra == null
        )

        val unstable = DriftDiff.diff(base, freshChanged, {
            FingerprintCell("500", "http 500", "server", "")
        })
        c.check(
            "diff-unstable-exit2",
            unstable.code == 2 && unstable.changed.isEmpty() &&
                "unstable re-measurement" in (unstable.infra ?: "")
        )

        val boundKey = FingerprintKey("groq", "m", "limit_duration_bound")
        val baseBound = base + (boundKey to FingerprintCell("200", Labels.OK, "none", "text"))
        val newBound = FingerprintCell("413", "http 413", "too_large", "")
        val freshBound = baseBound + (boundKey to newBound)
        val boundConfirmed = DriftDiff.diff(baseBound, freshBound, { newBound })
        c.check(
            "diff-bound-confirmed-exit1",
            boundConfirmed.code == 1 && boundConfirmed.changed.size == 1 &&
                boundConfirmed.changed[0].key == boundKey &&
                boundKey.axis in Fingerprint.APP_RELEVANT_AXES
        )

        val credentialCases = listOf(
            "http-401" to FingerprintCell("401", "http 401", "auth", ""),
            "no-key" to FingerprintCell("", Labels.NOT_MEASURED_NO_KEY, "config", ""),
            "auth-base" to FingerprintCell("400", "unclear (auth/base)", "bad_request", ""),
            "not-checked-401" to FingerprintCell("", "not checked (http 401)", "", "")
        )
        for ((label, cell) in credentialCases) {
            val freshCred = base + (baseKey to cell)
            val result = DriftDiff.diff(base, freshCred, neverCalled)
            c.check(
                "diff-credential-$label-exit2",
                result.code == 2 && result.changed.isEmpty() &&
                    "credential failure on previously working endpoint groq" in
                    (result.infra ?: ""),
                result.infra ?: ""
            )
        }

        val baseNoWork = mapOf(
            FingerprintKey("google", "", "endpoint_existence") to
                FingerprintCell("404", "no endpoint", "bad_request", "")
        )
        val freshNoKey = mapOf(
            FingerprintKey("google", "", "endpoint_existence") to
                FingerprintCell("", Labels.NOT_MEASURED_NO_KEY, "config", "")
        )
        val noKey = DriftDiff.diff(baseNoWork, freshNoKey, neverCalled)
        c.check(
            "diff-not-measured-no-key-exit2",
            noKey.code == 2 && noKey.changed.isEmpty() &&
                "not measured cell" in (noKey.infra ?: "")
        )

        val freshBudget = base + (
            baseKey to FingerprintCell("", Labels.NOT_MEASURED_BUDGET, "config", "")
            )
        val budget = DriftDiff.diff(base, freshBudget, neverCalled)
        c.check(
            "diff-not-measured-budget-exit2",
            budget.code == 2 && budget.changed.isEmpty() &&
                "not measured cell" in (budget.infra ?: "")
        )

        val freshNetwork = base + (
            baseKey to FingerprintCell("", "network error", "network", "")
            )
        val network = DriftDiff.diff(base, freshNetwork, neverCalled)
        c.check(
            "diff-network-error-exit2",
            network.code == 2 && network.changed.isEmpty() &&
                "network error" in (network.infra ?: "")
        )
    }

    // 8) Kotlin replacements for the retired #347 `fingerprint --diff` wrapper
    // and the shared option parsing
    private fun checkWrapperAndParser(c: Checker) {
        fun callCommand(args: List<String>): Triple<Int, String, String> {
            val out = StringBuilder()
            val err = StringBuilder()
            val seams = SttProbeCommand.Seams(
                print = { out.append(it).append("\n") },
                printErr = { err.append(it).append("\n") },
                writeOut = { out.append(it) }
            )
            val rc = SttProbeCommand.execute(Args(args), seams)
            return Triple(rc, out.toString(), err.toString())
        }

        // wrapper-exception-exit2-no-body / wrapper-exception-redacted:
        // `analyzer drift` (the replacement for `fingerprint --diff`) never
        // throws and reports an unexpected exception as one redacted status line.
        val fakeSecret = "FAKE-" + "SECRET-" + "0123456789"
        val workBase = Files.createTempDirectory("stt-probe-selftest-drift-")
        val driftLines = mutableListOf<String>()
        try {
            DriftCommand.run(
                Args(listOf("--repo", workBase.toString())),
                DriftCommand.Seams(
                    runner = object : Runner {
                        override fun run(
                            command: List<String>,
                            stdin: String?,
                            directory: Path?,
                            timeoutSeconds: Long
                        ): RunResult = RunResult(0, "", "")
                    },
                    today = { throw RuntimeException("boom with $fakeSecret") },
                    workBase = { workBase },
                    print = { driftLines.add(it) }
                )
            )
        } finally {
            deleteRecursively(workBase)
        }
        c.check(
            "drift-exception-status-line-redacted",
            driftLines.size == 1 &&
                "boom" in driftLines[0] &&
                fakeSecret !in driftLines[0] &&
                ProbeConstants.REDACTED in driftLines[0],
            driftLines.joinToString(" | ")
        )

        // parser-fingerprint-default-budget (0.20): deviated — the drift cap is
        // 5.0 USD per run (owner decision F2).
        c.check(
            "drift-default-budget-5-usd",
            abs(DriftCommand.DEFAULT_BUDGET_USD - 5.0) < 1e-9,
            DriftCommand.DEFAULT_BUDGET_USD.toString()
        )
        // parser-fingerprint-explicit-budget: the shared --budget-usd option.
        val captureSeams = SttProbeCommand.Seams(print = { }, printErr = { })
        val override = SttProbeCommand.budgetOf(
            Args(listOf("x", "--budget-usd", "0.05")),
            captureSeams
        )
        c.check(
            "parser-budget-override",
            override != null && abs(override - 0.05) < 1e-9,
            override.toString()
        )
        // parser-matrix-default-budget: matrix default cap 15.0 (HARD_CAP_USD).
        val matrixDefault = SttProbeCommand.budgetOf(
            Args(listOf("matrix", "--out", "x")),
            captureSeams
        )
        c.check(
            "parser-matrix-default-budget",
            matrixDefault != null && abs(matrixDefault - 15.0) < 1e-9,
            matrixDefault.toString()
        )
        // wrapper-empty-scope-exit2 -> the scope rule: an endpoint filter with
        // no matching baseline key yields an empty scope.
        val scopeBase = mapOf(
            FingerprintKey("groq", "m", "baseline_verbose") to
                FingerprintCell("200", Labels.OK, "none", "text")
        )
        c.check(
            "drift-empty-scope",
            Fingerprint.fingerprintScope(scopeBase, endpoints = listOf("no-such-provider"))
                .isEmpty()
        )
        // fingerprint-requires-mode (ported)
        val (rcNoMode, outNoMode, _) = callCommand(listOf("fingerprint"))
        c.check("fingerprint-requires-mode", rcNoMode == 2 && outNoMode.isEmpty())
        // fingerprint-modes-exclusive (ported)
        val (rcExclusive, outExclusive, _) = callCommand(
            listOf("fingerprint", "--from-csv", "x", "--diff", "--out", "y")
        )
        c.check(
            "fingerprint-modes-exclusive",
            rcExclusive == 2 && outExclusive.isEmpty()
        )
        // fingerprint-diff-requires-out -> retired mode: `--diff` now points at
        // `analyzer drift` and exits 2.
        val (rcDiff, outDiff, errDiff) = callCommand(
            listOf("fingerprint", "--diff", "--out", "x")
        )
        c.check(
            "fingerprint-diff-retired-exit2",
            rcDiff == 2 && outDiff.isEmpty() && "analyzer drift" in errDiff,
            errDiff
        )
    }

    // Kotlin additions: CPython-exact rounding and the stt-probe exit-code
    // convention (0 success, 1 reserved, 2 environment/usage/infrastructure).
    private fun checkConventions(c: Checker) {
        c.check("rounding-cpython-tie-137-575", roundTo(137.575, 2) == 137.57)
        c.check("rounding-cpython-tie-2-675", roundTo(2.675, 2) == 2.67)
        c.check("rounding-cpython-tie-1-005", roundTo(1.005, 2) == 1.0)
        c.check("rounding-cpython-half-even-1-125", roundTo(1.125, 2) == 1.12)
        c.check(
            "rounding-non-finite-unchanged",
            roundTo(Double.POSITIVE_INFINITY, 2) == Double.POSITIVE_INFINITY
        )

        fun rcOf(args: List<String>): Pair<Int, String> {
            val err = StringBuilder()
            val seams = SttProbeCommand.Seams(
                print = { },
                printErr = { err.append(it).append("\n") }
            )
            val rc = SttProbeCommand.execute(Args(args), seams)
            return rc to err.toString()
        }
        val (unknownRc, unknownErr) = rcOf(listOf("nope"))
        c.check(
            "exitcode-unknown-subcommand-2",
            unknownRc == 2 && "unknown subcommand" in unknownErr
        )
        val (missingRc, missingErr) = rcOf(emptyList())
        c.check(
            "exitcode-missing-subcommand-2",
            missingRc == 2 && "missing subcommand" in missingErr
        )
        val (timeoutRc, timeoutErr) = rcOf(
            listOf("matrix", "--out", "/nonexistent/stt-probe-selftest", "--timeout", "abc")
        )
        c.check(
            "exitcode-invalid-option-2",
            timeoutRc == 2 && "invalid --timeout" in timeoutErr
        )
        val (budgetRc, budgetErr) = rcOf(
            listOf("endpoints", "--out", "/nonexistent/stt-probe-selftest", "--budget-usd", "abc")
        )
        c.check(
            "exitcode-invalid-budget-2",
            budgetRc == 2 && "invalid --budget-usd" in budgetErr
        )
    }

    /** Walks up from the working directory to the repository checkout (or null). */
    private fun repoRoot(): Path? {
        val markers = listOf(
            "scripts/stt-probe/fingerprint.tsv",
            "docs/research/2026-12-stt-endpoints-measurements.csv"
        )
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile.normalize()
        while (dir != null) {
            if (markers.any { File(dir, it).isFile }) return dir.toPath()
            dir = dir.parentFile
        }
        return null
    }

    private fun deleteRecursively(path: Path) {
        try {
            if (!Files.exists(path)) return
            Files.walk(path).use { stream ->
                stream.sorted(Comparator.reverseOrder()).forEach { candidate ->
                    try {
                        Files.deleteIfExists(candidate)
                    } catch (_: Exception) {
                        // best effort
                    }
                }
            }
        } catch (_: Exception) {
            // best effort
        }
    }
}
