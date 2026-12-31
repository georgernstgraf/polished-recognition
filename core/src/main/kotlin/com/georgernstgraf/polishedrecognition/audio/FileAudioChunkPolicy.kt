package com.georgernstgraf.polishedrecognition.audio

/**
 * #370: the stream policy for a picked audio file — the chunk size derived
 * from the WAV limits ([WavChunker.MAX_CHUNK_BYTES]/[WavChunker.MAX_CHUNK_SECONDS]),
 * the runaway copy cap and the decoded-duration cap.
 *
 * Pure JVM (`:core`): no `android.*` in the audio stream chain. The decoder
 * and the pull-and-delete loop live in `:app`/`FileAudioChunkStream`; this
 * object is the ONE source for the sizes so no second set of numbers appears.
 */
object FileAudioChunkPolicy {

    /** Bytes of the canonical WAV header [WavWriter] writes. */
    const val WAV_HEADER_BYTES: Int = 44

    /**
     * Generous runaway guard on the DECODED duration (`F3`): a picked file
     * that decodes to more than this is refused with a short toast, nothing
     * stored. Three hours of 16-bit mono 44.1 kHz ≈ 950 MB of decoded PCM —
     * the chunks themselves are lazy, so disk never holds more than one.
     */
    const val MAX_DECODED_SECONDS: Double = 3.0 * 60 * 60

    /**
     * Copy-time guard on the SOURCE stream (`F3`): never the duration policy,
     * only a bound against a runaway stream. 2 GiB is above any plausible
     * three-hour source, compressed or not.
     */
    const val MAX_SOURCE_BYTES: Long = 2L * 1024 * 1024 * 1024

    /** Fixed buffer for the stream copy and the streaming WAV read. */
    const val BUFFER_BYTES: Int = 64 * 1024

    /**
     * PCM bytes one chunk may carry: the smaller of the size-derived cap and
     * the duration-derived cap, frame-aligned (mono 16-bit = 2 bytes per
     * frame). Mirrors [WavChunker.chunk]'s two limits on a stream whose total
     * size is not known up front.
     */
    fun chunkDataBytes(
        sampleRate: Int,
        maxChunkBytes: Int = WavChunker.MAX_CHUNK_BYTES,
        maxChunkSeconds: Double = WavChunker.MAX_CHUNK_SECONDS
    ): Int {
        require(sampleRate > 0) { "sample rate must be positive" }
        require(maxChunkBytes >= WAV_HEADER_BYTES + 2) { "maxChunkBytes leaves no room for the header" }
        require(maxChunkSeconds > 0) { "maxChunkSeconds must be positive" }
        val bytesPerSecond = sampleRate.toDouble() * 2 // mono · 16 bit
        val durationBytes = (maxChunkSeconds * bytesPerSecond).toLong()
        val sizeBytes = (maxChunkBytes - WAV_HEADER_BYTES).toLong()
        val aligned = minOf(durationBytes, sizeBytes).let { it - it % 2 }
        return aligned.coerceAtLeast(2).toInt()
    }

    /** Decoded PCM bytes a source of [sampleRate] may hold before the cap refuses it. */
    fun maxDecodedBytes(sampleRate: Int): Long =
        (MAX_DECODED_SECONDS * sampleRate.toDouble() * 2).toLong()

    /** Ceiling chunk count for [totalDataBytes] at [chunkDataBytes]; 0 for no audio. */
    fun estimatedChunkCount(totalDataBytes: Long, chunkDataBytes: Int): Int {
        require(chunkDataBytes > 0) { "chunkDataBytes must be positive" }
        if (totalDataBytes <= 0) return 0
        return ((totalDataBytes + chunkDataBytes - 1) / chunkDataBytes).toInt()
    }
}
