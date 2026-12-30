package com.georgernstgraf.polishedrecognition.pipeline

import com.google.gson.JsonParser
import java.io.File

/**
 * #360: the read-only, aggregated log lines of the app's log folder for the
 * Debugging screen. Pure JVM with an injectable dir, best-effort by contract:
 * never creates, writes or deletes anything and never throws.
 *
 * Sources (one folder level only; subdirectories and other extensions are
 * ignored):
 * - `*.json` record files (`RotatingJsonLogger`): one line per file, time =
 *   the file's write time ([File.lastModified]), stream = base name without
 *   the rotation index (`stt-response_3.json` → `stt-response`), text = the
 *   record re-serialized compact on one line (raw text with whitespace runs
 *   collapsed when it is not valid JSON). A file above [MAX_FILE_BYTES] is
 *   not read and becomes one placeholder line naming its size.
 * - `*.log` trace lines (`ImeLifecycleTrace`): one line per non-blank line,
 *   time = the leading epoch-milliseconds token (the file's write time when a
 *   line has none), stream = base name without extension, text = the line
 *   with the leading token and one separating space stripped (the whole
 *   trimmed line when there is no token). A file above [MAX_FILE_BYTES] is
 *   ignored entirely.
 *
 * Order: newest first; ties deterministic (stream ascending, then text
 * ascending). At most [MAX_LINES] lines are emitted (only the newest
 * [MAX_LINES] record files are read — an older record can never enter the
 * overall top [MAX_LINES]); [Result.omittedCount] counts what was left out
 * of the candidate total. Per-line text is cut at [MAX_TEXT_CHARS] with a
 * marker naming the cut character count.
 */
object LogTimeline {

    /** The largest number of lines a [Result] carries. */
    const val MAX_LINES = 500

    /** Files above this size are not read (a json record becomes a placeholder, a log is ignored). */
    const val MAX_FILE_BYTES = 1_048_576L

    /** Longer line texts are cut at this many characters with a marker. */
    const val MAX_TEXT_CHARS = 20_000

    private val ROTATION_SUFFIX = Regex("_\\d+$")
    private val WHITESPACE_RUN = Regex("\\s+")

    /** One aggregated log line: [timeMs] epoch milliseconds, [stream] and [text]. */
    data class Line(val timeMs: Long, val stream: String, val text: String)

    /** The aggregated lines (newest first, at most [MAX_LINES]) and how many candidates were left out (`0` = none). */
    data class Result(val lines: List<Line>, val omittedCount: Int)

    /**
     * Reads the log folder [logDir]. A missing or unreadable folder yields an
     * empty result and is never created.
     */
    fun read(logDir: File): Result {
        val files: List<File> = try {
            if (!logDir.isDirectory) return Result(emptyList(), 0)
            logDir.listFiles()?.filter { it.isFile }.orEmpty()
        } catch (_: Throwable) {
            return Result(emptyList(), 0)
        }

        val jsonFiles = mutableListOf<JsonCandidate>()
        val logFiles = mutableListOf<LogCandidate>()
        for (file in files) {
            val extension = file.extension.lowercase()
            if (extension == "json") {
                val timeMs = try {
                    file.lastModified()
                } catch (_: Throwable) {
                    0L
                }
                jsonFiles += JsonCandidate(file, timeMs)
            } else if (extension == "log") {
                val timeMs = try {
                    file.lastModified()
                } catch (_: Throwable) {
                    0L
                }
                logFiles += LogCandidate(file, timeMs)
            }
        }

        // Only the newest MAX_LINES record files are read; sort ties by name so
        // the selection is deterministic. Their modification time is cached here
        // and never re-read in the comparator.
        val newestJson = jsonFiles
            .sortedWith(
                compareByDescending<JsonCandidate> { it.timeMs }
                    .thenBy { it.file.name }
            )
            .take(MAX_LINES)

        val candidates = mutableListOf<Line>()
        for (candidate in newestJson) {
            readJsonLine(candidate)?.let { candidates += it }
        }

        var logLines = 0
        for (candidate in logFiles) {
            val lines = readLogLines(candidate)
            if (lines == null) continue // above the size bound → ignored entirely, counts 0
            logLines += lines.size
            candidates += lines
        }

        val totalCandidates = jsonFiles.size + logLines
        val sorted = candidates.sortedWith(
            compareByDescending<Line> { it.timeMs }
                .thenBy { it.stream }
                .thenBy { it.text }
        )
        val emitted = sorted.take(MAX_LINES)
        val omitted = (totalCandidates - emitted.size).coerceAtLeast(0)
        return Result(emitted, omitted)
    }

    private data class JsonCandidate(val file: File, val timeMs: Long)
    private data class LogCandidate(val file: File, val timeMs: Long)

    private fun readJsonLine(candidate: JsonCandidate): Line? {
        val stream = candidate.file.nameWithoutExtension.replace(ROTATION_SUFFIX, "")
        val text = try {
            val length = candidate.file.length()
            if (length > MAX_FILE_BYTES) {
                "[log record too large: $length bytes]"
            } else {
                compactJsonOrRaw(candidate.file.readText())
            }
        } catch (_: Throwable) {
            return null
        }
        return Line(candidate.timeMs, stream, cutText(text))
    }

    private fun compactJsonOrRaw(raw: String): String {
        if (raw.isBlank()) return raw.replace(WHITESPACE_RUN, " ").trim()
        return try {
            val parsed = JsonParser().parse(raw)
            if (parsed == null || (parsed.isJsonNull && raw.trim() != "null")) {
                raw.replace(WHITESPACE_RUN, " ").trim()
            } else {
                parsed.toString()
            }
        } catch (_: Throwable) {
            raw.replace(WHITESPACE_RUN, " ").trim()
        }
    }

    /**
     * Reads the lines of a `.log` file; `null` when the file is above
     * [MAX_FILE_BYTES] (ignored entirely) or cannot be read.
     */
    private fun readLogLines(candidate: LogCandidate): List<Line>? {
        return try {
            val length = candidate.file.length()
            if (length > MAX_FILE_BYTES) return null
            val stream = candidate.file.nameWithoutExtension
            val result = mutableListOf<Line>()
            for (line in candidate.file.readLines()) {
                if (line.isBlank()) continue
                val space = line.indexOf(' ')
                val token = if (space > 0) line.substring(0, space) else ""
                val timeMs = if (token.isNotEmpty() && token.all { it.isDigit() }) {
                    token.toLongOrNull()
                } else {
                    null
                }
                if (timeMs != null) {
                    result += Line(timeMs, stream, cutText(line.substring(space + 1)))
                } else {
                    result += Line(candidate.timeMs, stream, cutText(line.trim()))
                }
            }
            result
        } catch (_: Throwable) {
            null
        }
    }

    private fun cutText(text: String): String {
        if (text.length <= MAX_TEXT_CHARS) return text
        val cut = text.length - MAX_TEXT_CHARS
        return text.take(MAX_TEXT_CHARS) + " … [$cut characters cut]"
    }
}
