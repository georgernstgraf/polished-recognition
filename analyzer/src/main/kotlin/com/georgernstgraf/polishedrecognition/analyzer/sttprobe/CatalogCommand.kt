package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import java.nio.file.Files

/**
 * #356/#364: `analyzer stt-probe catalog` — port of `cmd_catalog`: snapshots
 * OpenRouter `/audio/transcriptions/models` and
 * `/models?output_modalities=transcription` (incl. `pricing.prompt` /
 * `pricing.completion` → `pricing.json`) and Groq `/models` into
 * `<out>/catalog/<name>.json` (`retrievedAt`, `url`, `httpStatus`,
 * `itemCount`, `label`, `body`), with `catalog.jsonl` ledger rows.
 * Credential-less providers are skipped; the command is free.
 */
internal object CatalogCommand {

    private data class Job(
        val provider: String,
        val url: String,
        val filename: String,
        val label: String
    )

    fun run(args: Args, seams: SttProbeCommand.Seams): Int {
        val timeout = SttProbeCommand.timeoutOf(args, seams) ?: return 2
        val budget = SttProbeCommand.budgetOf(args, seams) ?: return 2
        val out = SttProbeCommand.outOf(args)
        Files.createDirectories(out)
        val catalogDir = out.resolve("catalog")
        Files.createDirectories(catalogDir)
        val auth = try {
            Auth.load(seams.authPath)
        } catch (e: Exception) {
            seams.printErr(ProbeRedaction.redact(e.message ?: "${Providers.PROG}: missing credentials file")!!)
            return 2
        }
        val ledger = Ledger(out, budget)

        fun baseOf(provider: String): String =
            seams.endpoints.baseOf(provider) ?: Providers.BASE.getValue(provider)

        val jobs = listOf(
            Job(
                "openrouter",
                baseOf("openrouter") + "/audio/transcriptions/models",
                "openrouter_audio_transcriptions_models.json",
                "audio transcription catalog"
            ),
            Job(
                "openrouter",
                baseOf("openrouter") + "/models?output_modalities=transcription",
                "openrouter_models_output_modalities_transcription.json",
                "transcription-filtered model list"
            ),
            Job(
                "groq",
                baseOf("groq") + "/models",
                "groq_models.json",
                "model list"
            )
        )

        val pricing = JsonObject()
        for (job in jobs) {
            val (token, _) = auth.credentialFor(job.provider)
            if (token == null) {
                seams.print("catalog ${job.provider} skipped: no credential")
                continue
            }
            val result = seams.http.requestWithRetry("GET", job.url, token, timeout = timeout)
            val status = result.status
            var count: Int? = null
            val text = String(result.body, Charsets.UTF_8)
            val payload = parseJsonOrNull(text)
            if (payload != null && payload.isJsonObject) {
                val data = payload.asJsonObject.get("data")
                if (data != null && data.isJsonArray) {
                    val array = data.asJsonArray
                    count = array.size()
                    if (job.filename.startsWith("openrouter_models_output_modalities")) {
                        collectPricing(array, pricing)
                    }
                }
            }
            val snapshot = JsonObject()
            snapshot.addProperty("retrievedAt", nowIso())
            snapshot.addProperty("url", job.url)
            addNullable(snapshot, "httpStatus", status)
            addNullable(snapshot, "itemCount", count)
            snapshot.addProperty("label", job.label)
            if (payload != null) {
                snapshot.add("body", payload)
            } else {
                snapshot.addProperty(
                    "body",
                    ProbeRedaction.redact(text, 2000) ?: ""
                )
            }
            Files.writeString(
                catalogDir.resolve(job.filename),
                PythonJson.dumps(snapshot, sortKeys = false, indent = 1, ensureAscii = true)
            )
            if (pricing.size() > 0) {
                Files.writeString(
                    out.resolve("pricing.json"),
                    PythonJson.dumps(pricing, sortKeys = true, indent = 1, ensureAscii = true)
                )
            }
            val record = baseRecord(
                run = "catalog", provider = job.provider, axis = "catalog",
                encoding = "none",
                httpStatus = status, elapsedMs = result.elapsedMs,
                classification = if (status == 200) Labels.OK else "http ${SttProbeCommand.py(status)}",
                errorClass = errorClass(status, result.error),
                errorText = if (result.error != null) {
                    ProbeRedaction.redact(result.error)
                } else if (status != 200) {
                    extractErrorText(result.body)
                } else {
                    null
                },
                cost = 0.0, costSource = "free",
                note = "${job.label}: ${SttProbeCommand.py(count)} items, snapshot ${job.filename}",
                extra = linkedMapOf("baseUrl" to job.url)
            )
            ledger.append("catalog.jsonl", record)
            seams.print(
                "catalog ${job.provider.padEnd(11)} ${job.label}: " +
                    "status=${SttProbeCommand.py(status)} items=${SttProbeCommand.py(count)} " +
                    "-> catalog/${job.filename}"
            )
        }
        return 0
    }

    private fun collectPricing(data: JsonArray, pricing: JsonObject) {
        for (item in data) {
            if (item == null || !item.isJsonObject) continue
            val obj = item.asJsonObject
            val idElement = obj.get("id")
            val id = when {
                idElement == null || idElement.isJsonNull -> "null"
                idElement.isJsonPrimitive -> idElement.asString
                else -> idElement.toString()
            }
            val pricingElement = obj.get("pricing")
            val p = if (pricingElement != null && pricingElement.isJsonObject) {
                pricingElement.asJsonObject
            } else {
                null
            }
            val promptElement = p?.get("prompt")
            val prompt: Double? = when {
                promptElement == null || promptElement.isJsonNull -> null
                promptElement.isJsonPrimitive && promptElement.asJsonPrimitive.isNumber ->
                    promptElement.asJsonPrimitive.asDouble
                promptElement.isJsonPrimitive && promptElement.asJsonPrimitive.isString ->
                    promptElement.asJsonPrimitive.asString.toDoubleOrNull()
                else -> null
            }
            val entry = JsonObject()
            entry.add("prompt", if (prompt != null) JsonPrimitive(prompt) else JsonNull.INSTANCE)
            val completion = p?.get("completion")
            entry.add(
                "completion",
                if (completion == null || completion.isJsonNull) JsonNull.INSTANCE else completion
            )
            pricing.add(id, entry)
        }
    }

    private fun parseJsonOrNull(text: String): JsonElement? {
        if (text.isEmpty()) return null
        return try {
            val parsed = JsonParser().parse(text)
            if (parsed == null || parsed.isJsonNull) null else parsed
        } catch (_: Exception) {
            null
        }
    }

    private fun addNullable(obj: JsonObject, name: String, value: Any?) {
        when (value) {
            null -> obj.add(name, JsonNull.INSTANCE)
            is Int -> obj.addProperty(name, value)
            is Long -> obj.addProperty(name, value)
            is String -> obj.addProperty(name, value)
            else -> obj.addProperty(name, value.toString())
        }
    }
}
