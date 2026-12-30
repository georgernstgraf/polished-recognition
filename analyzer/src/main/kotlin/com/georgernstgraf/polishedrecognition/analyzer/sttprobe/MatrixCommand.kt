package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.Locale

/**
 * #356/#365 (S3): `analyzer stt-probe matrix` — port of `cmd_matrix`:
 * the catalog-driven standalone capability-matrix sweep.
 *
 * Model sets: OpenRouter from the catalog snapshot
 * `catalog/openrouter_models_output_modalities_transcription.json` (cheapest
 * first, `model_order`); Groq whisper-family models from `catalog/groq_models.json`
 * (`groq_model_order`, built-in fallback when the snapshot is absent); any
 * other endpoint sweeps the explicit `--model` list (skipped without one).
 * `--model` restricts the catalog endpoints; `--axis` restricts the 15
 * [MatrixCells] axes. OpenRouter's `format_ogg`/`error_bad_format` cells use
 * the catalog-derived `response_format` (`limit_response_format`).
 *
 * Inputs: the external fixture contract `<out>/audio/clip_3s.{wav,48k.wav,
 * ogg,mp3}` + `bad.wav` (`requireFixtures`, read-only, espeak-ng+ffmpeg
 * provenance — never built here) and the catalog step's snapshots/pricing.
 * Output: `<out>/matrix.jsonl` + `ledger.json`; pre-request budget check
 * with `not measured (budget)` rows and a per-endpoint `error_unknown_model`
 * cell (`probe-no-such-model-332`). No request is sent without budget room.
 */
internal object MatrixCommand {

    private class MatrixError(message: String) : IllegalStateException(message)

    private data class SentCell(val result: HttpResult, val encoding: String)

    fun run(args: Args, seams: SttProbeCommand.Seams): Int {
        val timeout = SttProbeCommand.timeoutOf(args, seams) ?: return 2
        val budget = SttProbeCommand.budgetOf(args, seams) ?: return 2
        val out = SttProbeCommand.outOf(args)
        try {
            Files.createDirectories(out)
            val paths = try {
                Fixtures.requireFixtures(out)
            } catch (e: IllegalStateException) {
                seams.printErr(e.message ?: "${Providers.PROG}: missing audio fixtures")
                return 2
            }
            val auth = try {
                Auth.load(seams.authPath)
            } catch (e: Exception) {
                seams.printErr(
                    ProbeRedaction.redact(e.message ?: "${Providers.PROG}: missing credentials file")!!
                )
                return 2
            }
            val ledger = Ledger(out, budget)
            val pricing = Pricing(out)
            val fixtures = linkedMapOf(
                "wav" to Fixtures.fixtureInfoFromPaths(paths, "wav", seams.runner),
                "ogg" to Fixtures.fixtureInfoFromPaths(paths, "ogg", seams.runner),
                "bad" to Fixtures.fixtureInfoFromPaths(paths, "bad", seams.runner)
            )

            val rawEndpoints = args.opt("endpoint") ?: ""
            val endpoints = if (rawEndpoints.isEmpty()) {
                listOf("openrouter", "groq")
            } else {
                rawEndpoints.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            }

            val allCells = MatrixCells.all()
            val onlyAxes = (args.opt("axis") ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
            val cells = if (onlyAxes.isEmpty()) allCells else allCells.filter { it.axis in onlyAxes }

            var budgetStopped = false
            var sent = 0
            var rows = 0

            for (provider in endpoints) {
                val (token, _) = auth.credentialFor(provider)
                if (token == null) {
                    seams.print("matrix $provider: no credential — skipped")
                    continue
                }
                val only = (args.opt("model") ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
                val models: List<String> = when (provider) {
                    "openrouter" -> modelOrder(out)
                    "groq" -> groqModelOrder(out).filter { it.lowercase(Locale.ROOT).contains("whisper") }
                    else -> {
                        if (only.isEmpty()) {
                            seams.print(
                                "matrix $provider: no catalog — pass --model with explicit " +
                                    "names — skipped"
                            )
                            continue
                        }
                        only
                    }
                }
                val sweep = if (only.isNotEmpty() && provider in listOf("openrouter", "groq")) {
                    models.filter { it in only }
                } else {
                    models
                }
                seams.print(
                    "matrix $provider: ${sweep.size} models x ${cells.size} axes " +
                        "(cap ${PythonJson.pythonFloatRepr(ledger.cap)} USD, " +
                        "spent ${PythonJson.pythonFloatRepr(ledger.total)})"
                )
                for (model in sweep) {
                    for (baseCell in cells) {
                        val cell = if (provider == "openrouter" &&
                            baseCell.axis in listOf("format_ogg", "error_bad_format")
                        ) {
                            val rf = limitResponseFormat(out, provider, model)
                            if (rf != "verbose_json") overrideResponseFormat(baseCell, rf) else baseCell
                        } else {
                            baseCell
                        }
                        val fixture = fixtures.getValue(cell.fixture)
                        val estimate = pricing.estimate(provider, model, estimateDuration(fixture))
                        if (!budgetStopped && !ledger.canSpend(estimate)) {
                            budgetStopped = true
                            seams.print(
                                "matrix budget cap reached before $provider/$model/${cell.axis} " +
                                    "(spent ${String.format(Locale.ROOT, "%.4f", ledger.total)} + " +
                                    "est ${String.format(Locale.ROOT, "%.6f", estimate)} > " +
                                    "${PythonJson.pythonFloatRepr(ledger.cap)})"
                            )
                        }
                        if (budgetStopped) {
                            val record = baseRecord(
                                run = "matrix", provider = provider, model = model, axis = cell.axis,
                                encoding = if (cell.kind == "json") "json" else "multipart",
                                format = cell.fixture, bytes = fixture.bytes,
                                durationS = fixture.durationS, params = cell.params,
                                classification = Labels.NOT_MEASURED_BUDGET, cost = 0.0,
                                costSource = "none", note = "budget cap reached before request"
                            )
                            ledger.append("matrix.jsonl", record)
                            rows++
                            continue
                        }
                        val outcome = sendCell(
                            provider, model, cell.kind, cell.fields, cell.params,
                            fixture, token, timeout, seams
                        )
                        sent++
                        val record = matrixCellRecord(
                            provider, model, cell, fixture, outcome, pricing, estimate
                        )
                        ledger.append("matrix.jsonl", record)
                        rows++
                        if (args.flag("verbose")) {
                            seams.print(
                                "  $provider/$model/${cell.axis}: " +
                                    "${SttProbeCommand.py(outcome.result.status)} " +
                                    "cost=${String.format(Locale.ROOT, "%.6f", record.doubleOrZero("costUsd"))}"
                            )
                        }
                    }
                }
                // per-endpoint error case: unknown model
                if (!budgetStopped) {
                    val fixture = fixtures.getValue("wav")
                    val estimate = pricing.estimate(
                        provider, ProbeConstants.PROBE_MODEL, estimateDuration(fixture)
                    )
                    if (ledger.canSpend(estimate)) {
                        val params = MatrixCells.params("response_format" to "verbose_json")
                        val outcome = sendCell(
                            provider, ProbeConstants.PROBE_MODEL, "multipart",
                            listOf("response_format" to "verbose_json"), params,
                            fixture, token, timeout, seams
                        )
                        sent++
                        val status = outcome.result.status
                        val record = baseRecord(
                            run = "matrix", provider = provider, model = ProbeConstants.PROBE_MODEL,
                            axis = "error_unknown_model", encoding = outcome.encoding, format = "wav",
                            bytes = fixture.bytes, durationS = fixture.durationS, params = params,
                            httpStatus = status, elapsedMs = outcome.result.elapsedMs,
                            classification = if (status == 200) Labels.OK
                            else if (status != null) "http $status" else "network error",
                            errorClass = errorClass(status, outcome.result.error),
                            errorText = if (outcome.result.error != null) {
                                ProbeRedaction.redact(outcome.result.error)
                            } else if (status != 200) {
                                extractErrorText(outcome.result.body)
                            } else {
                                null
                            },
                            cost = 0.0, costSource = "none"
                        )
                        ledger.append("matrix.jsonl", record)
                        rows++
                    }
                }
            }
            seams.print(
                "matrix done: $sent requests, $rows rows, ledger total " +
                    "${String.format(Locale.ROOT, "%.4f", ledger.total)} USD"
            )
            return 0
        } catch (e: MatrixError) {
            seams.printErr(e.message ?: "${Providers.PROG}: matrix failed")
            return 2
        } catch (e: Exception) {
            seams.printErr(
                "matrix: " + (ProbeRedaction.redact(e.message ?: e.javaClass.simpleName)
                    ?: e.javaClass.simpleName)
            )
            return 2
        }
    }

    private fun estimateDuration(fixture: FixtureInfo): Double {
        val duration = fixture.durationS
        return if (duration == null || duration == 0.0) 3.0 else duration
    }

    private fun overrideResponseFormat(cell: MatrixCell, rf: String): MatrixCell =
        cell.copy(
            fields = listOf("response_format" to rf),
            params = MatrixCells.params("response_format" to rf)
        )

    /** Port of `model_order`: OpenRouter catalog IDs, cheapest first. */
    internal fun modelOrder(outDir: Path): List<String> {
        val path = outDir.resolve("catalog")
            .resolve("openrouter_models_output_modalities_transcription.json")
        if (!Files.isRegularFile(path)) {
            throw MatrixError("${Providers.PROG}: run the catalog subcommand first ($path missing)")
        }
        val items = dataArray(parseJson(Files.readString(path, Charsets.UTF_8)))
        val price = LinkedHashMap<String, Double>()
        for (item in items) {
            if (!item.isJsonObject) continue
            val obj = item.asJsonObject
            val id = stringOf(obj.get("id")) ?: "null"
            price[id] = promptPrice(obj)
        }
        return price.entries
            .sortedWith(compareBy({ it.value }, { it.key }))
            .map { it.key }
    }

    /** Port of `groq_model_order`: whisper-family IDs by price, built-in fallback. */
    internal fun groqModelOrder(outDir: Path): List<String> {
        val path = outDir.resolve("catalog").resolve("groq_models.json")
        if (!Files.isRegularFile(path)) {
            return listOf("whisper-large-v3-turbo", "whisper-large-v3")
        }
        val items = dataArray(parseJson(Files.readString(path, Charsets.UTF_8)))
        val ids = mutableListOf<String>()
        for (item in items) {
            if (!item.isJsonObject) continue
            val id = stringOf(item.asJsonObject.get("id")) ?: continue
            if (id.lowercase(Locale.ROOT).contains("whisper")) ids.add(id)
        }
        return ids.sortedWith(
            compareBy({ ProbeConstants.GROQ_PRICE_PER_S[it] ?: 1.0 }, { it })
        )
    }

    /**
     * Port of `limit_response_format`: the OpenRouter audio-transcriptions
     * catalog may restrict `response_format`; verbose_json unless the catalog
     * lists only `json` (or `verbose_json` is absent and `json` is accepted).
     */
    internal fun limitResponseFormat(outDir: Path, provider: String, model: String): String {
        if (provider != "openrouter") return "verbose_json"
        val path = outDir.resolve("catalog").resolve("openrouter_audio_transcriptions_models.json")
        if (!Files.isRegularFile(path)) return "verbose_json"
        try {
            val items = dataArray(parseJson(Files.readString(path, Charsets.UTF_8)))
            for (item in items) {
                if (!item.isJsonObject) continue
                val obj = item.asJsonObject
                if (stringOf(obj.get("id")) != model) continue
                val outMods = obj.get("output_modalities")
                val first = if (outMods != null && outMods.isJsonArray && outMods.asJsonArray.size() > 0) {
                    outMods.asJsonArray.get(0)
                } else {
                    null
                }
                val params = if (first != null && first.isJsonObject) {
                    first.asJsonObject.get("supported_parameters")
                } else {
                    null
                }
                if (params == null || !params.isJsonObject) continue
                val responseFormat = params.asJsonObject.get("response_format")
                if (responseFormat == null || !responseFormat.isJsonObject) continue
                val values = responseFormat.asJsonObject.get("values")
                if (values == null || !values.isJsonArray) continue
                val accepted = values.asJsonArray
                    .mapNotNull { if (it.isJsonPrimitive) it.asString else null }
                if ("verbose_json" in accepted) return "verbose_json"
                if ("json" in accepted) return "json"
            }
        } catch (_: Exception) {
            // the harness falls back to verbose_json on any catalog problem
        }
        return "verbose_json"
    }

    private fun parseJson(text: String): JsonElement? {
        if (text.isEmpty()) return null
        return try {
            val parsed = JsonParser().parse(text)
            if (parsed == null || parsed.isJsonNull) null else parsed
        } catch (_: Exception) {
            null
        }
    }

    private fun dataArray(root: JsonElement?): List<JsonElement> {
        if (root == null || !root.isJsonObject) return emptyList()
        val body = root.asJsonObject.get("body")
        if (body == null || !body.isJsonObject) return emptyList()
        val data = body.asJsonObject.get("data")
        if (data == null || !data.isJsonArray) return emptyList()
        return data.asJsonArray.toList()
    }

    private fun promptPrice(item: JsonObject): Double {
        val pricing = item.get("pricing")
        if (pricing == null || !pricing.isJsonObject) return Double.POSITIVE_INFINITY
        val prompt = pricing.asJsonObject.get("prompt")
        if (prompt == null || prompt.isJsonNull || !prompt.isJsonPrimitive) {
            return Double.POSITIVE_INFINITY
        }
        val primitive = prompt.asJsonPrimitive
        return when {
            primitive.isNumber -> primitive.asDouble
            primitive.isString -> primitive.asString.toDoubleOrNull() ?: Double.POSITIVE_INFINITY
            else -> Double.POSITIVE_INFINITY
        }
    }

    private fun stringOf(element: JsonElement?): String? {
        if (element == null || element.isJsonNull || !element.isJsonPrimitive) return null
        return element.asString
    }

    /** Port of `send_cell`: multipart (model first, file last) or JSON input_audio. */
    private fun sendCell(
        provider: String,
        model: String,
        kind: String,
        fields: List<Pair<String, String>>,
        params: JsonObject,
        fixture: FixtureInfo,
        token: String,
        timeout: Double,
        seams: SttProbeCommand.Seams
    ): SentCell {
        val url = seams.endpoints.transcriptionUrl(provider)
        if (kind == "multipart") {
            val allFields = mutableListOf("model" to model)
            allFields.addAll(fields)
            val multipart = buildMultipart(
                allFields,
                FilePart("file", fixture.filename, fixture.contentType, fixture.data)
            )
            val result = seams.http.requestWithRetry(
                "POST", url, token, multipart.body, multipart.contentType, timeout
            )
            return SentCell(result, "multipart")
        }
        val payload = JsonObject()
        payload.addProperty("model", model)
        val audio = JsonObject()
        audio.addProperty("data", Base64.getEncoder().encodeToString(fixture.data))
        val formatElement = params.get("format")
        val format = if (formatElement != null && formatElement.isJsonPrimitive) {
            formatElement.asString
        } else {
            "wav"
        }
        audio.addProperty("format", format)
        payload.add("input_audio", audio)
        val body = PROBE_GSON.toJson(payload).toByteArray(Charsets.UTF_8)
        val result = seams.http.requestWithRetry(
            "POST", url, token, body, "application/json", timeout
        )
        return SentCell(result, "json")
    }

    /** Port of `matrix_cell_record`. */
    private fun matrixCellRecord(
        provider: String,
        model: String,
        cell: MatrixCell,
        fixture: FixtureInfo,
        sent: SentCell,
        pricing: Pricing,
        estimate: Double
    ): JsonObject {
        val status = sent.result.status
        val body = sent.result.body
        val usageCost = if (status == 200) usageCostFromBody(body) else null
        val cost: Double
        val source: String
        if (status == 200) {
            if (usageCost != null) {
                cost = usageCost
                source = "usage.cost"
            } else {
                cost = estimate
                source = "estimate"
            }
            pricing.calibrate(provider, model, usageCost, fixture.durationS)
        } else {
            cost = 0.0
            source = "none"
        }
        val classification = when {
            status == 200 -> Labels.OK
            status != null -> "http $status"
            else -> "network error"
        }
        return baseRecord(
            run = "matrix", provider = provider, model = model, axis = cell.axis,
            encoding = sent.encoding, format = cell.fixture, bytes = fixture.bytes,
            durationS = fixture.durationS, params = cell.params,
            httpStatus = status, elapsedMs = sent.result.elapsedMs,
            classification = classification,
            errorClass = errorClass(status, sent.result.error),
            errorText = when {
                sent.result.error != null -> ProbeRedaction.redact(sent.result.error)
                status != 200 -> extractErrorText(body)
                else -> null
            },
            responseFields = if (status == 200) responseFieldsOf(body) else null,
            usageCost = usageCost,
            cost = cost,
            costSource = source,
            note = if (status == 200) textSampleOf(body) else null
        )
    }
}
