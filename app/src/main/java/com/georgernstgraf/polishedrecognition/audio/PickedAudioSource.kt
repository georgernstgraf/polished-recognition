package com.georgernstgraf.polishedrecognition.audio

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * #370: the streaming source copy of a picked audio document.
 *
 * The Uri comes from the system document picker (SAF, a per-Uri read grant —
 * nothing is persisted, no storage permission). The stream is copied to a
 * private temp directory under `cacheDir` with a fixed 64 KiB buffer; the
 * copy cap ([FileAudioChunkPolicy.MAX_SOURCE_BYTES]) is only a copy-time
 * guard, never the duration policy. Nothing here ever loads the whole file
 * into a `ByteArray`.
 *
 * Leftover `cacheDir/file-transcribe-*` directories of a previous process
 * death are swept best-effort at the start of every job.
 */
class PickedAudioSource(
    context: Context,
    private val cacheDir: File = context.cacheDir,
    private val newToken: () -> String = { "${System.currentTimeMillis()}-${counter.getAndIncrement()}" },
    private val maxSourceBytes: Long = FileAudioChunkPolicy.MAX_SOURCE_BYTES
) {

    private val resolver = context.applicationContext.contentResolver

    /** Deletes every leftover session directory of an earlier run; never throws. */
    fun sweepLeftoverSessions() {
        val leftovers = runCatching {
            cacheDir.listFiles { file -> file.isDirectory && file.name.startsWith(DIR_PREFIX) }
        }.getOrNull() ?: return
        for (dir in leftovers) runCatching { dir.deleteRecursively() }
    }

    /** Creates the private temp directory of one job. */
    fun newSessionDir(): File {
        val dir = File(cacheDir, "$DIR_PREFIX${newToken()}")
        if (!dir.mkdirs()) throw FileAudioException("cannot create the temporary audio directory")
        return dir
    }

    /**
     * Copies the document stream at [uri] into [destDir] and returns the
     * copied file. Streams with a fixed buffer and refuses a source above the
     * copy cap with [FileAudioException].
     */
    fun copy(uri: Uri, destDir: File): File {
        val target = File(destDir, "source${extensionFor(uri)}")
        try {
            val input = resolver.openInputStream(uri)
                ?: throw FileAudioException("cannot open the picked document")
            var total = 0L
            input.use { stream ->
                target.outputStream().use { out ->
                    val buffer = ByteArray(FileAudioChunkPolicy.BUFFER_BYTES)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > maxSourceBytes) {
                            throw FileAudioException("picked source exceeds the copy cap")
                        }
                        out.write(buffer, 0, read)
                    }
                }
            }
            return target
        } catch (e: FileAudioException) {
            runCatching { target.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { target.delete() }
            throw FileAudioException(
                "cannot copy the picked document: ${e.message ?: e.javaClass.simpleName}"
            )
        }
    }

    /**
     * The temp file's extension: the display name's extension when it is
     * simple, else derived from the MIME type, else `.bin`. The decoder
     * decision is content-based (canonical WAV header), never the extension.
     */
    private fun extensionFor(uri: Uri): String {
        val mime = runCatching { resolver.getType(uri) }.getOrNull()
        val displayName = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        val fromName = displayName?.substringAfterLast('.', "")?.lowercase()
            ?.takeIf { it.length in 1..8 && it.all { c -> c.isLetterOrDigit() } }
        if (fromName != null) return ".$fromName"
        val fromMime = when {
            mime == null -> null
            mime.contains("wav", ignoreCase = true) -> "wav"
            mime.contains("ogg", ignoreCase = true) -> "ogg"
            mime.contains("opus", ignoreCase = true) -> "opus"
            mime.contains("mpeg", ignoreCase = true) || mime.contains("mp3", ignoreCase = true) -> "mp3"
            mime.contains("mp4", ignoreCase = true) || mime.contains("m4a", ignoreCase = true) -> "m4a"
            mime.contains("aac", ignoreCase = true) -> "aac"
            mime.contains("flac", ignoreCase = true) -> "flac"
            mime.contains("webm", ignoreCase = true) -> "webm"
            else -> null
        }
        return if (fromMime != null) ".$fromMime" else ".bin"
    }

    companion object {
        const val DIR_PREFIX = "file-transcribe-"
        private val counter = AtomicInteger(0)
    }
}
