package com.georgernstgraf.polishedrecognition.pipeline

import java.io.File
import java.io.RandomAccessFile

/**
 * #348: the read-only view of the audio-evidence root for the Debugging
 * screen's log viewer. Pure JVM with an injectable root dir, best-effort by
 * contract: never creates, writes or evicts anything and never throws.
 *
 * The listing is an ALLOW-list over text extensions only — the evidence root
 * also holds the retained audio under `uploads/`, which is never listed and
 * can never be opened through this reader; the walk does not even enter an
 * `uploads/` directory (only audio lives there). Paths outside the root are
 * refused as well.
 */
object EvidenceLogs {

    val TEXT_EXTENSIONS = setOf("json", "log", "txt")

    const val MAX_TAIL_BYTES = 32 * 1024

    /** The per-session audio directory — only audio lives there, so the walk skips it. */
    private const val AUDIO_ONLY_DIR = "uploads"

    /**
     * One listable text file: path relative to the root (`/`-separated),
     * its age and the file's modification time cached at list time (the
     * comparator never calls `lastModified()`).
     */
    data class Entry(
        val relativePath: String,
        val file: File,
        val ageMs: Long,
        val lastModifiedMs: Long,
    )

    /** The end of a file; [truncated] is true when only the tail was read. */
    data class Tail(val text: String, val truncated: Boolean)

    /**
     * Recursive listing of the text files under [rootDir], newest session
     * first. A missing or unreadable root yields an empty list and is NOT
     * created. Sorting is a total order: session age descending
     * ([SessionDirTime.of] for a file below a top-level session dir, the
     * file's own `lastModified` otherwise), then the cached file mtime
     * descending, then the relative path descending.
     */
    fun list(rootDir: File): List<Entry> {
        if (!rootDir.isDirectory) return emptyList()
        val files: List<File> = try {
            rootDir.walkTopDown()
                .onEnter { dir -> dir == rootDir || dir.name != AUDIO_ONLY_DIR }
                .filter { it.isFile && it.extension.lowercase() in TEXT_EXTENSIONS }
                .toList()
        } catch (_: Throwable) {
            return emptyList()
        }
        val entries: List<Entry> = files.map { file ->
            val relativePath = file.relativeTo(rootDir).invariantSeparatorsPath
            val lastModifiedMs = file.lastModified()
            Entry(
                relativePath,
                file,
                ageOf(rootDir, relativePath, lastModifiedMs),
                lastModifiedMs,
            )
        }
        return entries.sortedWith(
            compareByDescending<Entry> { it.ageMs }
                .thenByDescending { it.lastModifiedMs }
                .thenByDescending { it.relativePath }
        )
    }

    /**
     * Reads the tail of [file] (at most [maxBytes] bytes from the END via
     * `seek`; the whole file when it is smaller). Returns `null` when the
     * file is not inside the canonical [rootDir], is not a regular file, does
     * not carry a text extension or cannot be read — audio files and foreign
     * paths are never opened.
     */
    fun readTail(
        file: File,
        rootDir: File,
        maxBytes: Int = MAX_TAIL_BYTES
    ): Tail? {
        if (maxBytes < 0) return null
        return try {
            val canonicalRoot = rootDir.canonicalFile
            val canonicalFile = file.canonicalFile
            val rootPrefix = canonicalRoot.path + File.separator
            if (!canonicalFile.path.startsWith(rootPrefix)) return null
            if (!canonicalFile.isFile) return null
            if (canonicalFile.extension.lowercase() !in TEXT_EXTENSIONS) return null
            val length = canonicalFile.length()
            if (length <= maxBytes) {
                Tail(String(canonicalFile.readBytes(), Charsets.UTF_8), truncated = false)
            } else {
                val buffer = ByteArray(maxBytes)
                RandomAccessFile(canonicalFile, "r").use { raf ->
                    raf.seek(length - maxBytes)
                    raf.readFully(buffer)
                }
                Tail(String(buffer, Charsets.UTF_8), truncated = true)
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** Session age for a file below a top-level session dir; own cached mtime otherwise. */
    private fun ageOf(rootDir: File, relativePath: String, lastModifiedMs: Long): Long {
        val slash = relativePath.indexOf('/')
        if (slash <= 0) return lastModifiedMs
        val sessionDir = File(rootDir, relativePath.substring(0, slash))
        return SessionDirTime.of(sessionDir) ?: lastModifiedMs
    }
}
