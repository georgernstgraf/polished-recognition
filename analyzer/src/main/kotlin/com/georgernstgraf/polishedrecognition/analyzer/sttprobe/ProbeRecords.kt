package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Shared Gson without HTML escaping and with null-valued keys kept (Python `json.dumps` parity). */
val PROBE_GSON: Gson = GsonBuilder().disableHtmlEscaping().serializeNulls().create()

/** Shared pretty Gson for the local work-dir artefacts (ledger, pricing). */
val PROBE_PRETTY_GSON: Gson = GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create()

/** `YYYY-MM-DDTHH:MM:SSZ` (UTC, second precision — port of `now_iso`). */
fun nowIso(): String =
    Instant.now().truncatedTo(ChronoUnit.SECONDS).toString().replace("+00:00", "Z")

/**
 * CPython `round(value, digits)` for floats (#368): half-even on the exact
 * binary value (`BigDecimal(double)`, not the shortest decimal string, which
 * can disagree on values like `137.575 -> 137.57`). Every Python `round` call
 * of the ported harness goes through this helper. Non-finite values pass
 * through unchanged (Python returns `inf`/`nan` as-is when `ndigits` is
 * given).
 */
fun roundTo(value: Double, digits: Int): Double {
    if (!value.isFinite()) return value
    return BigDecimal(value).setScale(digits, RoundingMode.HALF_EVEN).toDouble()
}

private fun JsonObject.addScalar(name: String, value: Any?) {
    when (value) {
        null -> add(name, JsonNull.INSTANCE)
        is String -> addProperty(name, value)
        is Int -> addProperty(name, value)
        is Long -> addProperty(name, value)
        is Double -> addProperty(name, value)
        is Float -> addProperty(name, value)
        is Boolean -> addProperty(name, value)
        is JsonElement -> add(name, value)
        else -> addProperty(name, value.toString())
    }
}

/**
 * Port of `base_record`: the JSONL measurement record shape with the central
 * redaction of `errorText`/`controlErrorText` on write.
 */
fun baseRecord(
    run: String,
    provider: String,
    model: String? = null,
    axis: String? = null,
    encoding: String? = null,
    format: String? = null,
    bytes: Int? = null,
    durationS: Double? = null,
    params: JsonObject? = null,
    httpStatus: Int? = null,
    elapsedMs: Int? = null,
    classification: String? = null,
    errorClass: String? = null,
    errorText: String? = null,
    responseFields: JsonElement? = null,
    usageCost: Double? = null,
    cost: Double = 0.0,
    costSource: String = "none",
    note: String? = null,
    extra: Map<String, Any?> = emptyMap()
): JsonObject {
    val record = JsonObject()
    record.addScalar("timestamp", nowIso())
    record.addScalar("run", run)
    record.addScalar("provider", provider)
    record.addScalar("host", Providers.hostOf(Providers.BASE[provider] ?: ""))
    record.addScalar("model", model)
    record.addScalar("axis", axis)
    record.addScalar("encoding", encoding)
    record.addScalar("format", format)
    record.addScalar("bytes", bytes)
    record.addScalar("durationS", durationS)
    record.add("params", params ?: JsonObject())
    record.addScalar("httpStatus", httpStatus)
    record.add("controlStatus", JsonNull.INSTANCE)
    record.addScalar("elapsedMs", elapsedMs)
    record.addScalar("classification", classification)
    record.addScalar("errorClass", errorClass)
    record.addScalar("errorText", errorText)
    record.add("responseFields", responseFields ?: JsonNull.INSTANCE)
    record.addScalar("usageCostUsd", usageCost)
    record.addScalar("costUsd", roundTo(cost, 8))
    record.addScalar("costSource", costSource)
    record.addScalar("note", note)
    for ((key, value) in extra) record.addScalar(key, value)
    for (field in listOf("errorText", "controlErrorText")) {
        val element = record.get(field)
        if (element != null && !element.isJsonNull && element.isJsonPrimitive) {
            record.addProperty(field, ProbeRedaction.redact(element.asString))
        }
    }
    return record
}

/** Primitive-to-double helper for the local JSONL/ledger files. */
fun JsonObject.doubleOrZero(name: String): Double {
    val element = get(name) ?: return 0.0
    if (element.isJsonNull || !element.isJsonPrimitive) return 0.0
    val p = element.asJsonPrimitive
    return if (p.isNumber) p.asDouble else p.asString.toDoubleOrNull() ?: 0.0
}

fun JsonObject.doubleOrNull(name: String): Double? {
    val element = get(name) ?: return null
    if (element.isJsonNull || !element.isJsonPrimitive) return null
    val p = element.asJsonPrimitive
    return if (p.isNumber) p.asDouble else p.asString.toDoubleOrNull()
}

/**
 * Port of the harness `Ledger`: an append-only JSONL ledger with a hard cap
 * that resumes across runs from every `*.jsonl` file in the output dir.
 */
class Ledger(val dir: Path, val cap: Double) {

    var total: Double = 0.0
        private set
    private val statePath: Path = dir.resolve("ledger.json")

    init {
        Files.createDirectories(dir)
        total = recover()
    }

    private fun recover(): Double {
        var sum = 0.0
        val files = Files.list(dir).use { stream ->
            stream
                .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".jsonl") }
                .sorted()
                .toList()
        }
        for (path in files) {
            val lines = try {
                Files.readAllLines(path)
            } catch (_: Exception) {
                continue
            }
            for (rawLine in lines) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue
                try {
                    val parsed = JsonParser().parse(line)
                    if (parsed.isJsonObject) sum += parsed.asJsonObject.doubleOrZero("costUsd")
                } catch (_: Exception) {
                    continue
                }
            }
        }
        return roundTo(sum, 8)
    }

    private fun save() {
        val payload = JsonObject()
        payload.addProperty("capUsd", cap)
        payload.addProperty("totalUsd", roundTo(total, 8))
        payload.addProperty("updated", nowIso())
        Files.writeString(statePath, PROBE_PRETTY_GSON.toJson(payload) + "\n")
    }

    fun canSpend(estimateUsd: Double): Boolean =
        total + maxOf(0.0, estimateUsd) <= cap

    fun append(jsonlName: String, record: JsonObject): JsonObject {
        val cost = record.doubleOrZero("costUsd")
        total = roundTo(total + cost, 8)
        record.addProperty("cumulativeCostUsd", total)
        record.addProperty("budgetCapUsd", cap)
        val line = PROBE_GSON.toJson(record)
        Files.writeString(
            dir.resolve(jsonlName),
            line + "\n",
            StandardOpenOption.CREATE,
            StandardOpenOption.APPEND
        )
        save()
        return record
    }
}

/**
 * Port of the harness `Pricing`: Groq per-second constants, the OpenRouter
 * catalog price table (`pricing.json`, calibrated on `usage.cost`) and the
 * `$0.01/s` unknown-price fallback.
 */
class Pricing(private val dir: Path) {

    val cat: JsonObject = load()

    private fun load(): JsonObject {
        val path = dir.resolve("pricing.json")
        if (!Files.isRegularFile(path)) return JsonObject()
        return try {
            val parsed = JsonParser().parse(Files.readString(path))
            if (parsed != null && parsed.isJsonObject) parsed.asJsonObject else JsonObject()
        } catch (_: Exception) {
            JsonObject()
        }
    }

    fun pricePerS(provider: String, model: String): Double? {
        if (provider == "groq") return ProbeConstants.GROQ_PRICE_PER_S[model]
        if (provider == "openrouter") {
            val entry = cat.get(model) ?: return null
            if (entry.isJsonObject) {
                val obj = entry.asJsonObject
                val calibrated = obj.doubleOrNull("calibratedPerS")
                if (calibrated != null && calibrated != 0.0) return calibrated
                val prompt = obj.get("prompt")
                if (prompt != null && !prompt.isJsonNull && prompt.isJsonPrimitive) {
                    val p = prompt.asJsonPrimitive
                    return if (p.isNumber) p.asDouble else p.asString.toDoubleOrNull()
                }
                return null
            }
            if (entry.isJsonPrimitive && entry.asJsonPrimitive.isNumber) {
                return entry.asJsonPrimitive.asDouble
            }
        }
        return null
    }

    fun estimate(provider: String, model: String, durationS: Double?): Double {
        val perS = pricePerS(provider, model) ?: ProbeConstants.UNKNOWN_PRICE_PER_S
        return roundTo(perS * (durationS ?: 0.0), 8)
    }

    /** Replace the catalog-based estimate with the observed price/s. */
    fun calibrate(provider: String, model: String, cost: Double?, durationS: Double?) {
        if (provider != "openrouter" || durationS == null || durationS <= 0.0) return
        if (cost == null || cost <= 0.0) return
        val perS = roundTo(cost / durationS, 10)
        val entry = cat.get(model)
        if (entry != null && entry.isJsonObject) {
            entry.asJsonObject.addProperty("calibratedPerS", perS)
        } else {
            val replacement = JsonObject()
            replacement.add("prompt", if (entry == null) JsonNull.INSTANCE else entry)
            replacement.addProperty("calibratedPerS", perS)
            cat.add(model, replacement)
        }
        Files.writeString(dir.resolve("pricing.json"), PROBE_PRETTY_GSON.toJson(cat))
    }
}
