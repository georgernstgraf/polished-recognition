package com.georgernstgraf.polishedrecognition.audio

import java.io.File
import java.io.FileInputStream

/**
 * #370: a canonical WAV file (already validated via the header-only
 * [WavReader.readHeader]) streamed as mono 16-bit PCM. Reads 64 KiB blocks,
 * never the whole audio body.
 */
class WavPcmAudioSource(
    file: File,
    header: WavReader.Header
) : PcmAudioSource {

    private val input = FileInputStream(file)
    private var remaining: Long = header.dataSize.toLong()
    override val sampleRate: Int = header.sampleRate
    override val estimatedDataBytes: Long = header.dataSize.toLong()

    init {
        if (file.length() < FileAudioChunkPolicy.WAV_HEADER_BYTES + header.dataSize.toLong()) {
            input.close()
            throw FileAudioException("truncated WAV data chunk")
        }
        var skipped = 0L
        while (skipped < FileAudioChunkPolicy.WAV_HEADER_BYTES) {
            val n = input.skip(FileAudioChunkPolicy.WAV_HEADER_BYTES - skipped)
            if (n <= 0) {
                input.close()
                throw FileAudioException("cannot read the WAV header")
            }
            skipped += n
        }
    }

    override fun read(buffer: ByteArray, length: Int): Int {
        if (remaining <= 0) return -1
        val want = minOf(length.toLong(), remaining).toInt().let { it - it % 2 }
        if (want <= 0) return -1
        var offset = 0
        while (offset < want) {
            val n = input.read(buffer, offset, want - offset)
            if (n < 0) break
            offset += n
        }
        if (offset == 0) return -1
        val usable = offset - offset % 2
        remaining -= offset
        return usable
    }

    override fun close() {
        runCatching { input.close() }
    }
}

/**
 * #370: resolves the decoder path by CONTENT: a file whose first 44 bytes are
 * a canonical WAV header (`WavReader.readHeader`) is streamed directly; every
 * other input (OGG included — no pass-through) goes through the platform
 * decoder, which emits mono 16-bit PCM WAV at the source sample rate.
 */
object FileAudioSourceFactory {
    fun open(file: File): PcmAudioSource {
        val header = readCanonicalWavHeader(file)
        return if (header != null) {
            WavPcmAudioSource(file, header)
        } else {
            CodecPcmSource(file)
        }
    }

    private fun readCanonicalWavHeader(file: File): WavReader.Header? {
        if (file.length() < FileAudioChunkPolicy.WAV_HEADER_BYTES) return null
        val bytes = ByteArray(FileAudioChunkPolicy.WAV_HEADER_BYTES)
        val read = runCatching {
            FileInputStream(file).use { input ->
                var offset = 0
                while (offset < bytes.size) {
                    val n = input.read(bytes, offset, bytes.size - offset)
                    if (n < 0) break
                    offset += n
                }
                offset
            }
        }.getOrElse { error ->
            throw FileAudioException("cannot read the picked audio: ${error.message}")
        }
        if (read < bytes.size) return null
        return try {
            WavReader.readHeader(bytes)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
