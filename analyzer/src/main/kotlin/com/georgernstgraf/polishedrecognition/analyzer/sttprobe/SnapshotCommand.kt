package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * #356/#364: `analyzer stt-probe snapshot` — port of `cmd_snapshot`: reads
 * every `*.jsonl` in the source dir in sorted file order and writes the
 * `CSV_COLUMNS` header plus one row per parsed record (LF endings).
 *
 * Double redaction: the exact secret values from the auth file (when present,
 * never failing the export) are registered, and `errorText` is redacted again
 * on export even for hand-edited/foreign rows. `params`/`responseFields` are
 * compact sorted JSON; nulls become empty cells.
 */
internal object SnapshotCommand {

    fun run(args: Args, seams: SttProbeCommand.Seams): Int {
        val src = args.opt("from")?.takeIf { it.isNotEmpty() }?.let { Paths.get(it) }
            ?: SttProbeCommand.defaultOut()
        val csvRaw = args.opt("csv")
        if (csvRaw == null || csvRaw.isEmpty()) {
            seams.printErr("${Providers.PROG}: snapshot: missing required --csv")
            return 2
        }
        val dst = Paths.get(csvRaw)

        // Register the exact secret values from the auth file so the export can
        // scrub them even from rows that never passed base_record.
        try {
            if (Files.isRegularFile(seams.authPath)) Auth.load(seams.authPath)
        } catch (_: Exception) {
            // best effort: the export must not fail on a bad auth file
        }

        if (!Files.exists(src)) {
            seams.printErr("${Providers.PROG}: snapshot source $src does not exist")
            return 2
        }

        val jsonlFiles: List<Path> = Files.list(src).use { stream ->
            stream
                .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".jsonl") }
                .sorted(compareBy { it.fileName.toString() })
                .toList()
        }

        val text = StringBuilder()
        text.append(SttProbeCommand.CSV_COLUMNS.joinToString(",")).append("\n")
        var rows = 0
        for (path in jsonlFiles) {
            val content = try {
                Files.readString(path)
            } catch (_: Exception) {
                continue
            }
            for (rawLine in content.split("\n")) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue
                val parsed = try {
                    JsonParser().parse(line)
                } catch (_: Exception) {
                    continue
                }
                if (parsed == null || !parsed.isJsonObject) continue
                val rec = parsed as JsonObject
                val cells = SttProbeCommand.CSV_COLUMNS.map { column -> cellOf(rec, column) }
                text.append(cells.joinToString(",") { csvField(it) }).append("\n")
                rows++
            }
        }
        dst.parent?.let { Files.createDirectories(it) }
        Files.writeString(dst, text.toString())
        seams.print("snapshot: $rows rows -> $dst")
        return 0
    }

    private fun cellOf(rec: JsonObject, column: String): String {
        val value = rec.get(column)
        if (column == "params" || column == "responseFields") {
            if (value == null || value.isJsonNull) return ""
            return PythonJson.cell(value)
        }
        if (column == "errorText") {
            if (value == null || value.isJsonNull) return ""
            val text = if (value.isJsonPrimitive && value.asJsonPrimitive.isString) {
                value.asString
            } else {
                value.toString()
            }
            if (text.isEmpty()) return ""
            return ProbeRedaction.redact(text) ?: ""
        }
        return PythonJson.csvText(value)
    }

    /** Python `csv.writer(..., lineterminator="\n")` QUOTE_MINIMAL field form. */
    private fun csvField(value: String): String {
        val needsQuote = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuote) "\"" + value.replace("\"", "\"\"") + "\"" else value
    }
}
