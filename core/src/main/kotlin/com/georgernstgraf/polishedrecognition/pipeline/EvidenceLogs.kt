package com.georgernstgraf.polishedrecognition.pipeline

import java.io.File
import java.io.RandomAccessFile

/**
 * #348: the read-only view of the audio-evidence root for the Debugging
 * screen's log viewer. Pure JVM with an injectable root dir, best-effort by
 * contract: never creates, writes or evicts anything and never throws.
 *
 * The listing is an ALLOW-list over text extensions only — the evidence root
 * also holds the retained audio under `uploads/` (wav/ogg files), which is never listed
 * and can never be opened through this reader. Paths outside the root are
 * refused as well.
 */
object EvidenceLogs {

    val TEXT_EXTENSIONS = setOf("json", "log", "txt")

    const val MAX_TAIL_BYTES = 32 * 1024

    /** One listable text file: path relative to the root (`/`-separated) plus its age. */
    data class Entry(val relativePath: String, val file: File, val ageMs: Long)

    /** The end of a file; [truncated] is true when only the tail was read. */
    data class Tail(val text: String, val truncated: Boolean)

    /**
     * Recursive listing of the text files under [rootDir], newest session
     * first. A missing or unreadable root yields an empty list and is NOT
     * created. Sorting is a total order: session age descending
     * ([SessionDirTime.of] for a file below a top-level session dir, the
     * file's own `lastModified` otherwise), then the file's `lastModified`
     * descending, then the relative path descending.
     */
    fun list(rootDir: File): List<Entry> {
        if (!rootDir.isDirectory) return emptyList()
        val files: List<File> = try {
            rootDir.walkTopDown()
                .filter { it.isFile && it.extension.lowercase() in TEXT_EXTENSIONS }
                .toList()
        } catch (_: Throwable) {
            return emptyList()
        }
        val entries: List<Entry> = files.map { file ->
            val relativePath = file.relativeTo(rootDir).invariantSeparatorsPath
            val ageMs = ageOf(rootDir, relativePath, file)
            Entry(relativePath, file, ageMs)
        }
        return entries.sortedWith(
            compareByDescending<Entry> { it.ageMs }
                .thenByDescending { it.file.lastModified() }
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

    /** Session age for a file below a top-level session dir; own mtime otherwise. */
    private fun ageOf(rootDir: File, relativePath: String, file: File): Long {
        val slash = relativePath.indexOf('/')
        if (slash <= 0) return file.lastModified()
        val sessionDir = File(rootDir, relativePath.substring(0, slash))
        return SessionDirTime.of(sessionDir) ?: file.lastModified()
    }
}
