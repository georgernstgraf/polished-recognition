package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.georgernstgraf.polishedrecognition.analyzer.drift.Fingerprint
import com.georgernstgraf.polishedrecognition.analyzer.drift.FingerprintCell
import com.georgernstgraf.polishedrecognition.analyzer.drift.FingerprintKey
import com.google.gson.JsonPrimitive
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * #356/#367 (S5): `analyzer stt-probe fingerprint --from-csv CSV [--out TSV]` —
 * offline port of the harness `fingerprint_from_csv` /
 * `fingerprint_from_csv_command` (reached through `cmd_fingerprint --from-csv`).
 *
 * Reads the measurement CSV, derives the canonical tuple per
 * `(provider, model, axis)` (skip list, identical duplicates collapse,
 * conflicting duplicates reduce to the lexicographically greatest tuple) and
 * renders the deterministic TSV with the S1 [Fingerprint.render] (same header,
 * sort, LF and trailing LF). Prints to stdout when `--out` is omitted; creates
 * parent directories when it is set. No network, no credential access.
 */
internal object FingerprintCommand {

    fun run(args: Args, seams: SttProbeCommand.Seams): Int {
        fun fail(message: String): Int {
            seams.printErr(
                "fingerprint: " + (ProbeRedaction.redact(message) ?: message)
            )
            return 2
        }

        val fromCsv = args.opt("from-csv")
        val diff = args.flag("diff")
        try {
            if (!fromCsv.isNullOrEmpty() && diff) {
                return fail("--from-csv and --diff are exclusive")
            }
            if (!fromCsv.isNullOrEmpty()) {
                val path = Paths.get(fromCsv)
                if (!Files.isRegularFile(path)) {
                    return fail("missing CSV file $path")
                }
                val rows = fingerprintFromCsv(path)
                val text = Fingerprint.render(rows)
                val out = args.opt("out")?.takeIf { it.isNotEmpty() }
                if (out != null) {
                    val outPath = Paths.get(out)
                    outPath.parent?.let { Files.createDirectories(it) }
                    Files.writeString(outPath, text, Charsets.UTF_8)
                } else {
                    seams.writeOut(text)
                }
                return 0
            }
            if (diff) {
                return fail("--diff is not part of stt-probe; use analyzer drift")
            }
            return fail("fingerprint needs --from-csv")
        } catch (e: Exception) {
            return fail("${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /** Port of `fingerprint_from_csv`: parse the CSV and collapse the rows. */
    fun fingerprintFromCsv(path: Path): Map<FingerprintKey, FingerprintCell> =
        fingerprintRows(parseCsv(Files.readString(path, Charsets.UTF_8)))

    /**
     * Port of `fingerprint_rows`: skip `SKIP_FINGERPRINT_AXES`, one
     * deterministic tuple per key; identical duplicates collapse, conflicting
     * duplicates keep the lexicographically greatest tuple.
     */
    fun fingerprintRows(records: List<Map<String, String>>): Map<FingerprintKey, FingerprintCell> {
        val rows = LinkedHashMap<FingerprintKey, FingerprintCell>()
        for (record in records) {
            val axis = record["axis"] ?: ""
            if (axis in Fingerprint.SKIP_FINGERPRINT_AXES) continue
            val key = FingerprintKey(
                record["provider"] ?: "",
                record["model"] ?: "",
                axis
            )
            val tuple = measurementTuple(record)
            val current = rows[key]
            if (current == null || compareCells(tuple, current) > 0) rows[key] = tuple
        }
        return rows
    }

    /** Port of `measurement_tuple` over one CSV record (all cells are strings). */
    fun measurementTuple(record: Map<String, String>): FingerprintCell {
        val status = record["httpStatus"] ?: ""
        val classification = record["classification"] ?: ""
        val errorClass = record["errorClass"] ?: ""
        val responseFields = record["responseFields"] ?: ""
        val fields = if (responseFields.isEmpty()) {
            ""
        } else {
            Fingerprint.responseFieldNames(JsonPrimitive(responseFields))
        }
        return FingerprintCell(status, classification, errorClass, fields)
    }

    /** Python tuple comparison `(status, classification, errorClass, fields)`. */
    private fun compareCells(a: FingerprintCell, b: FingerprintCell): Int {
        val status = a.status.compareTo(b.status)
        if (status != 0) return status
        val classification = a.classification.compareTo(b.classification)
        if (classification != 0) return classification
        val errorClass = a.errorClass.compareTo(b.errorClass)
        if (errorClass != 0) return errorClass
        return a.responseFields.compareTo(b.responseFields)
    }

    /**
     * `csv.DictReader` with the default Excel dialect (RFC 4180): comma
     * delimiter, `"` quoting with doubled quotes, quoted newlines/commas,
     * CRLF/LF/CR record ends, blank lines skipped, short rows filled with
     * `""`, extra values ignored.
     */
    fun parseCsv(text: String): List<Map<String, String>> {
        val records = ArrayList<List<String>>()
        val row = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var fieldStarted = false
        var i = 0
        val length = text.length

        fun endField() {
            row.add(field.toString())
            field.setLength(0)
            fieldStarted = false
        }

        fun endRecord() {
            endField()
            records.add(row.toList())
            row.clear()
        }

        while (i < length) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < length && text[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    }
                    inQuotes = false
                    i++
                    continue
                }
                field.append(ch)
                i++
                continue
            }
            when (ch) {
                '"' -> {
                    if (!fieldStarted) {
                        inQuotes = true
                        fieldStarted = true
                    } else {
                        field.append('"')
                    }
                    i++
                }
                ',' -> {
                    endField()
                    i++
                }
                '\r', '\n' -> {
                    val crlf = ch == '\r' && i + 1 < length && text[i + 1] == '\n'
                    val step = if (crlf) 2 else 1
                    if (row.isEmpty() && field.isEmpty() && !fieldStarted) {
                        i += step
                        continue
                    }
                    endRecord()
                    i += step
                }
                else -> {
                    field.append(ch)
                    fieldStarted = true
                    i++
                }
            }
        }
        if (field.isNotEmpty() || fieldStarted || row.isNotEmpty()) {
            endRecord()
        }
        if (records.isEmpty()) return emptyList()
        val header = records[0]
        val mapped = ArrayList<Map<String, String>>()
        for (index in 1 until records.size) {
            val values = records[index]
            val record = LinkedHashMap<String, String>()
            for ((column, name) in header.withIndex()) {
                record[name] = if (column < values.size) values[column] else ""
            }
            mapped.add(record)
        }
        return mapped
    }
}
