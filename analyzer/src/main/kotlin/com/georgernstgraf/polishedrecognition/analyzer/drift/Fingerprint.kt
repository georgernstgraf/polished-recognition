package com.georgernstgraf.polishedrecognition.analyzer.drift

import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Labels
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** One `(provider, model, axis)` key of the provider fingerprint. */
data class FingerprintKey(
    val provider: String,
    val model: String,
    val axis: String
) : Comparable<FingerprintKey> {
    override fun compareTo(other: FingerprintKey): Int {
        val c = provider.compareTo(other.provider)
        if (c != 0) return c
        val m = model.compareTo(other.model)
        if (m != 0) return m
        return axis.compareTo(other.axis)
    }

    fun joined(): String = "$provider/$model/$axis"
}

/** The canonical fingerprint tuple: status, classification, error class, response fields. */
data class FingerprintCell(
    val status: String,
    val classification: String,
    val errorClass: String,
    val responseFields: String
)

/**
 * #356/#363: the deterministic fingerprint TSV (port of the #347 harness
 * `parse_fingerprint`/`render_fingerprint`/`fingerprint_scope`/
 * `derived_response_format`/`measurement_tuple`).
 */
object Fingerprint {

    val COLUMNS: List<String> = listOf(
        "provider", "model", "axis", "appRelevant",
        "httpStatus", "classification", "errorClass", "responseFields"
    )

    val APP_RELEVANT_AXES: Set<String> = setOf(
        "baseline_verbose", "response_format_json", "param_prompt",
        "format_ogg", "limit_duration_bound", "limit_bytes_bound"
    )

    val SKIP_FINGERPRINT_AXES: Set<String> = setOf(
        "catalog", "limit_duration", "limit_bytes",
        "limit_duration_summary", "limit_bytes_summary"
    )

    val PROVIDER_LEVEL_AXES: Set<String> = setOf("endpoint_existence", "error_unknown_model")

    fun isAppRelevant(axis: String): Boolean = axis in APP_RELEVANT_AXES

    /** `line.split("\t")` that keeps trailing empty fields (the TSV ends many lines with `\t`). */
    fun splitTabs(line: String): List<String> {
        val parts = ArrayList<String>()
        var start = 0
        while (true) {
            val index = line.indexOf('\t', start)
            if (index < 0) {
                parts.add(line.substring(start))
                break
            }
            parts.add(line.substring(start, index))
            start = index + 1
        }
        return parts
    }

    fun parse(text: String): Map<FingerprintKey, FingerprintCell> {
        val lines = if (text.isEmpty()) emptyList() else text.lines()
        if (lines.isEmpty()) throw IllegalArgumentException("empty fingerprint file")
        if (splitTabs(lines[0]) != COLUMNS) throw IllegalArgumentException("unexpected fingerprint header")
        val rows = linkedMapOf<FingerprintKey, FingerprintCell>()
        for (line in lines.drop(1)) {
            if (line.isEmpty()) continue
            val parts = splitTabs(line)
            if (parts.size != COLUMNS.size) {
                throw IllegalArgumentException("malformed fingerprint line: ${line.take(80)}")
            }
            val key = FingerprintKey(parts[0], parts[1], parts[2])
            rows[key] = FingerprintCell(parts[4], parts[5], parts[6], parts[7])
        }
        return rows
    }

    fun render(rows: Map<FingerprintKey, FingerprintCell>): String {
        val lines = ArrayList<String>()
        lines.add(COLUMNS.joinToString("\t"))
        for (key in rows.keys.sorted()) {
            val cell = rows.getValue(key)
            lines.add(
                listOf(
                    key.provider, key.model, key.axis,
                    if (isAppRelevant(key.axis)) "true" else "false",
                    cell.status, cell.classification, cell.errorClass, cell.responseFields
                ).joinToString("\t")
            )
        }
        return lines.joinToString("\n") + "\n"
    }

    /**
     * Port of `fingerprint_scope`: endpoint filter first, then the model filter
     * (provider-level keys follow providers that have a selected model key),
     * then the axis filter.
     */
    fun fingerprintScope(
        baseline: Map<FingerprintKey, FingerprintCell>,
        endpoints: List<String> = emptyList(),
        models: List<String> = emptyList(),
        axes: List<String> = emptyList()
    ): List<FingerprintKey> {
        var keys = baseline.keys.toList()
        if (endpoints.isNotEmpty()) keys = keys.filter { it.provider in endpoints }
        if (models.isNotEmpty()) {
            val providersForModel = keys
                .filter { it.axis !in PROVIDER_LEVEL_AXES && it.model in models }
                .map { it.provider }
                .toSet()
            keys = keys.filter { key ->
                (key.axis !in PROVIDER_LEVEL_AXES && key.model in models) ||
                    (key.axis in PROVIDER_LEVEL_AXES && key.provider in providersForModel)
            }
        }
        if (axes.isNotEmpty()) keys = keys.filter { it.axis in axes }
        return keys.distinct().sorted()
    }

    /**
     * Port of `derived_response_format`: the deterministic response_format for
     * the `format_ogg`/`error_bad_format` cells of an OpenRouter model.
     */
    fun derivedResponseFormat(
        baseline: Map<FingerprintKey, FingerprintCell>,
        provider: String,
        model: String
    ): String {
        if (provider == "openrouter") {
            val jsonCell = baseline[FingerprintKey(provider, model, "response_format_json")]
            val verboseCell = baseline[FingerprintKey(provider, model, "baseline_verbose")]
            if (jsonCell != null && jsonCell.classification == Labels.OK &&
                (verboseCell == null || verboseCell.classification != Labels.OK)
            ) {
                return "json"
            }
        }
        return "verbose_json"
    }

    /** Port of `response_field_names`: sorted `_keys` joined with `,`; `""` without a JSON object. */
    fun responseFieldNames(value: JsonElement?): String {
        if (value == null || value.isJsonNull) return ""
        if (value.isJsonPrimitive && value.asJsonPrimitive.isString && value.asString.isEmpty()) return ""
        val parsed: JsonElement = if (value.isJsonPrimitive && value.asJsonPrimitive.isString) {
            try {
                JsonParser().parse(value.asString)
            } catch (_: Exception) {
                return ""
            }
        } else {
            value
        }
        if (!parsed.isJsonObject) return ""
        val keys = parsed.asJsonObject.get("_keys")
        if (keys == null || !keys.isJsonArray) return ""
        val names = ArrayList<String>()
        for (element in keys.asJsonArray) {
            if (element == null || element.isJsonNull) continue
            names.add(if (element.isJsonPrimitive) element.asString else element.toString())
        }
        return names.sorted().joinToString(",")
    }

    /** Port of `measurement_tuple`: status (`""` when null), class, error class, fields. */
    fun measurementTuple(record: JsonObject): FingerprintCell {
        val statusElement = record.get("httpStatus")
        val statusText = when {
            statusElement == null || statusElement.isJsonNull -> ""
            statusElement.isJsonPrimitive -> statusElement.asString
            else -> statusElement.toString()
        }
        val classification = stringField(record, "classification")
        val errorCls = stringField(record, "errorClass")
        val fields = responseFieldNames(record.get("responseFields"))
        return FingerprintCell(statusText, classification, errorCls, fields)
    }

    private fun stringField(record: JsonObject, name: String): String {
        val element = record.get(name) ?: return ""
        if (element.isJsonNull) return ""
        if (element.isJsonPrimitive) return element.asString
        return element.toString()
    }
}
