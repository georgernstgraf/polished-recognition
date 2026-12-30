package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.georgernstgraf.polishedrecognition.analyzer.drift.Fingerprint
import com.georgernstgraf.polishedrecognition.analyzer.drift.FingerprintCell
import com.georgernstgraf.polishedrecognition.analyzer.drift.FingerprintKey
import com.georgernstgraf.polishedrecognition.config.BaseUrls
import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * #356/#367 (S5): `analyzer stt-probe defaults --date YYYY-MM-DD
 * [--baseline TSV] [--out FILE]` — offline port of `defaults_entries` /
 * `render_defaults` / `cmd_defaults` (#352).
 *
 * Derives the shipped STT defaults from the parsed fingerprint: only the three
 * app-relevant axes `baseline_verbose`, `response_format_json` and
 * `param_prompt`; `:batch` models, the probe model `probe-no-such-model-332`
 * and provider-level keys (empty model) are skipped. `responseFormat` is
 * `verbose_json` on an accepted verbose cell, `json` only when verbose is a
 * refusal and json is accepted; `prompt` is `true`/`false` on acceptance/
 * refusal; anything unproven is omitted (unknown). An entry without either
 * dimension is skipped; every surviving entry carries `fingerprintDate`.
 * Provider base URLs are normalized with [BaseUrls.normalizeBaseUrl]; an
 * unknown provider raises.
 *
 * Output JSON: `{"formatVersion": 1, "entries": {...}}`, sorted keys,
 * indent 2, `ensure_ascii`, trailing LF (stdout when `--out` is omitted).
 * Exit 0 on success; 2 with `defaults:` on stderr for a missing/malformed
 * date, missing/malformed baseline or an unknown provider.
 */
internal object DefaultsCommand {

    val DEFAULTS_AXES: Set<String> = setOf(
        "baseline_verbose", "response_format_json", "param_prompt"
    )

    const val DEFAULTS_FORMAT_VERSION = 1

    private val DATE_PATTERN = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

    fun run(args: Args, seams: SttProbeCommand.Seams): Int {
        fun fail(message: String): Int {
            seams.printErr("defaults: " + (ProbeRedaction.redact(message) ?: message))
            return 2
        }

        try {
            val date = args.opt("date")
            if (date.isNullOrEmpty() || !validDate(date)) {
                return fail("invalid --date ${pyRepr(date)} (expected YYYY-MM-DD)")
            }
            val baselineOpt = args.opt("baseline")?.takeIf { it.isNotEmpty() }
            val baselinePath = if (baselineOpt != null) Paths.get(baselineOpt) else defaultBaseline()
            if (!Files.exists(baselinePath)) {
                return fail("missing baseline file $baselinePath")
            }
            val baseline = try {
                Fingerprint.parse(Files.readString(baselinePath, Charsets.UTF_8))
            } catch (e: IllegalArgumentException) {
                return fail("ValueError: ${e.message}")
            }
            val entries = try {
                defaultsEntries(baseline, date)
            } catch (e: IllegalArgumentException) {
                return fail("ValueError: ${e.message}")
            }
            val text = renderDefaults(entries)
            val out = args.opt("out")?.takeIf { it.isNotEmpty() }
            if (out != null) {
                val outPath = Paths.get(out)
                outPath.parent?.let { Files.createDirectories(it) }
                Files.writeString(outPath, text, Charsets.UTF_8)
            } else {
                seams.writeOut(text)
            }
            return 0
        } catch (e: Exception) {
            return fail("${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /** `DEFAULT_FINGERPRINT` of the harness, anchored at the working directory. */
    fun defaultBaseline(): Path = Paths.get(
        System.getProperty("user.dir"), "scripts", "stt-probe", "fingerprint.tsv"
    )

    /** `YYYY-MM-DD` and a real calendar date (Python `strptime` semantics). */
    fun validDate(date: String): Boolean {
        if (!DATE_PATTERN.matches(date)) return false
        val parsed = try {
            LocalDate.parse(date)
        } catch (_: DateTimeParseException) {
            return false
        }
        return parsed.year >= 1
    }

    /** Port of `defaults_entries`: the `entries` object of the defaults payload. */
    fun defaultsEntries(
        baseline: Map<FingerprintKey, FingerprintCell>,
        date: String
    ): JsonObject {
        val cellsByModel = LinkedHashMap<Pair<String, String>, MutableMap<String, FingerprintCell>>()
        for ((key, cell) in baseline) {
            if (key.model.isEmpty() || key.axis !in DEFAULTS_AXES) continue
            if (key.model.endsWith(":batch") || key.model == ProbeConstants.PROBE_MODEL) continue
            cellsByModel.getOrPut(key.provider to key.model) { LinkedHashMap() }[key.axis] = cell
        }
        val sorted = cellsByModel.entries.sortedWith(
            compareBy({ it.key.first }, { it.key.second })
        )
        val entries = JsonObject()
        for (modelEntry in sorted) {
            val provider = modelEntry.key.first
            val model = modelEntry.key.second
            val cells = modelEntry.value
            val baseUrl = Providers.BASE[provider]
                ?: throw IllegalArgumentException("unknown provider '$provider' in fingerprint")
            val base = BaseUrls.normalizeBaseUrl(baseUrl)
            val verbose = cells["baseline_verbose"]
            val jsonCell = cells["response_format_json"]
            val promptCell = cells["param_prompt"]
            val entry = JsonObject()
            if (isOk(verbose)) {
                entry.addProperty("responseFormat", "verbose_json")
            } else if (isRefusal(verbose) && isOk(jsonCell)) {
                entry.addProperty("responseFormat", "json")
            }
            if (isOk(promptCell)) {
                entry.addProperty("prompt", true)
            } else if (isRefusal(promptCell)) {
                entry.addProperty("prompt", false)
            }
            if (entry.size() == 0) continue
            entry.addProperty("fingerprintDate", date)
            val bucket = entries.getAsJsonObject(base)
                ?: JsonObject().also { entries.add(base, it) }
            bucket.add(model, entry)
        }
        return entries
    }

    /** Port of `render_defaults`: sorted keys, indent 2, `ensure_ascii`, trailing LF. */
    fun renderDefaults(entries: JsonObject): String {
        val payload = JsonObject()
        payload.addProperty("formatVersion", DEFAULTS_FORMAT_VERSION)
        payload.add("entries", entries)
        return PythonJson.dumps(payload, sortKeys = true, indent = 2, ensureAscii = true) + "\n"
    }

    private fun isOk(cell: FingerprintCell?): Boolean =
        cell != null && cell.status == "200" && cell.classification == Labels.OK

    /** `_cell_is_refusal`: a non-`ok` cell with status 400. */
    private fun isRefusal(cell: FingerprintCell?): Boolean =
        cell != null && cell.status == "400" && cell.classification != Labels.OK

    /** Python `repr(value)` for the `invalid --date` message (`None` when absent). */
    private fun pyRepr(value: String?): String {
        if (value == null) return "None"
        if (value.contains('\'') && !value.contains('"')) return "\"$value\""
        return "'" + value.replace("\\", "\\\\").replace("'", "\\'") + "'"
    }
}
