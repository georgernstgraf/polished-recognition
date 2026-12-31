package com.georgernstgraf.polishedrecognition.audio

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/**
 * #370: a typed failure of the picked-file audio path — a corrupt stream, an
 * unsupported format, no audio at all or the decoded-duration cap. The cause
 * message stays in the log; the screen shows one short toast.
 */
class FileAudioException(message: String) : Exception(message)

/**
 * Monos 16-bit little-endian PCM source (the decoder seam): the app supplies
 * a canonical-WAV stream or a `MediaCodec`-decoded stream; tests supply a
 * fake. `sampleRate` is valid at construction.
 */
interface PcmAudioSource : Closeable {
    val sampleRate: Int

    /** Total PCM bytes when the source knows them (WAV header, container duration), else null. */
    val estimatedDataBytes: Long?

    /**
     * Reads up to [length] (even) bytes of mono 16-bit PCM into [buffer] and
     * returns the number of bytes read (even), or `-1` at the end of audio.
     */
    fun read(buffer: ByteArray, length: Int): Int
}

/**
 * #370: the pull-style chunk stream of a picked file — lazy, O(1) memory,
 * one chunk file on disk at a time.
 *
 * Every [nextChunk] pulls PCM from [source] until one chunk (cut per
 * [FileAudioChunkPolicy]) is full, finalises its canonical 44-byte header with
 * [WavWriter.writeHeader] and returns the file; the caller uploads it and
 * deletes it before asking for the next. A chunk file is created only when
 * its first PCM byte arrives, so an exact multiple of the chunk size never
 * leaves an empty trailing chunk. The decoded-duration cap
 * ([FileAudioChunkPolicy.MAX_DECODED_SECONDS]) refuses a runaway stream; zero
 * audio raises [FileAudioException].
 */
class FileAudioChunkStream(
    private val source: PcmAudioSource,
    private val outDir: File,
    maxChunkBytes: Int = WavChunker.MAX_CHUNK_BYTES,
    maxChunkSeconds: Double = WavChunker.MAX_CHUNK_SECONDS,
    private val maxDecodedSeconds: Double = FileAudioChunkPolicy.MAX_DECODED_SECONDS,
    private val bufferBytes: Int = FileAudioChunkPolicy.BUFFER_BYTES
) : Closeable {

    private val sampleRate: Int = source.sampleRate.also {
        require(it > 0) { "sample rate must be positive" }
    }

    /** PCM bytes per chunk, derived once from the sample rate and the WAV limits. */
    val chunkDataBytes: Int = FileAudioChunkPolicy.chunkDataBytes(
        sampleRate = sampleRate,
        maxChunkBytes = maxChunkBytes,
        maxChunkSeconds = maxChunkSeconds
    )

    /** Ceiling chunk count when the source knows its length, else `null`. */
    val estimatedChunkCount: Int? = source.estimatedDataBytes
        ?.let { FileAudioChunkPolicy.estimatedChunkCount(it, chunkDataBytes) }
        ?.takeIf { it > 0 }

    private val maxDecodedBytes: Long = (maxDecodedSeconds * sampleRate.toDouble() * 2).toLong()
    private val buffer = ByteArray(bufferBytes - bufferBytes % 2)
    private val chunkFile = { index: Int -> File(outDir, "chunk-${index + 1}.wav") }

    private var chunkIndex = 0
    private var currentFile: File? = null
    private var currentOut: RandomAccessFile? = null
    private var currentBytes = 0
    private var totalBytes = 0L
    private var eof = false
    private var closed = false

    /**
     * Returns the next complete WAV chunk file, or `null` when the source is
     * exhausted. The caller owns the returned file and deletes it after the
     * upload.
     */
    fun nextChunk(): File? {
        check(!closed) { "chunk stream is closed" }
        if (eof) return null
        while (true) {
            val current = currentFile
            if (current != null && currentBytes >= chunkDataBytes) {
                return finalizeCurrent()
            }
            val want = minOf(buffer.size, chunkDataBytes - currentBytes)
            val read = if (want > 0) source.read(buffer, want) else -1
            if (read < 0) {
                eof = true
                if (currentFile != null && currentBytes > 0) return finalizeCurrent()
                if (totalBytes == 0L) throw FileAudioException("no audio data")
                return null
            }
            if (read == 0) continue
            // Mono 16-bit frames: drop a trailing odd byte (corrupt tail).
            val usable = read - read % 2
            if (usable == 0) continue
            ensureCurrent()
            val out = requireNotNull(currentOut)
            out.seek(FileAudioChunkPolicy.WAV_HEADER_BYTES.toLong() + currentBytes)
            out.write(buffer, 0, usable)
            currentBytes += usable
            totalBytes += usable
            if (totalBytes > maxDecodedBytes) {
                discardCurrent()
                throw FileAudioException("decoded audio exceeds the duration cap")
            }
        }
    }

    private fun ensureCurrent() {
        if (currentFile != null) return
        outDir.mkdirs()
        val file = chunkFile(chunkIndex++)
        val raf = RandomAccessFile(file, "rw")
        raf.setLength(0)
        // Reserve the canonical header — patched in finalizeCurrent().
        raf.write(ByteArray(FileAudioChunkPolicy.WAV_HEADER_BYTES))
        currentFile = file
        currentOut = raf
        currentBytes = 0
    }

    private fun finalizeCurrent(): File {
        val file = requireNotNull(currentFile)
        val out = requireNotNull(currentOut)
        val header = ByteArray(FileAudioChunkPolicy.WAV_HEADER_BYTES)
        WavWriter.writeHeader(
            wav = header,
            dataSize = currentBytes,
            sampleRate = sampleRate,
            channels = 1,
            bitsPerSample = 16
        )
        out.seek(0)
        out.write(header)
        out.close()
        currentFile = null
        currentOut = null
        currentBytes = 0
        return file
    }

    private fun discardCurrent() {
        runCatching { currentOut?.close() }
        currentOut = null
        val file = currentFile
        currentFile = null
        currentBytes = 0
        if (file != null) runCatching { file.delete() }
    }

    override fun close() {
        if (closed) return
        closed = true
        discardCurrent()
        runCatching { source.close() }
    }
}
