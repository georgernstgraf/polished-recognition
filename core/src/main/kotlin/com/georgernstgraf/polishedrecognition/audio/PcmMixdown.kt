package com.georgernstgraf.polishedrecognition.audio

import java.nio.ByteBuffer

/** The PCM encodings a platform decoder may deliver (single source of the mapping). */
enum class PcmEncoding { PCM_16BIT, PCM_FLOAT }

/**
 * #370: downmixes interleaved PCM frames to mono 16-bit little-endian PCM by
 * averaging the channels (float is clamped to [-1, 1] first). Pure JVM so the
 * conversion behind the `MediaCodec` decoder seam is unit-testable without a
 * codec. [input] must be little-endian (byte order set by the caller) and
 * positioned at the first frame.
 */
object PcmMixdown {

    fun downmixToMono16(
        input: ByteBuffer,
        channels: Int,
        encoding: PcmEncoding,
        out: ByteArray,
        outOffset: Int = 0
    ): Int {
        val ch = channels.coerceAtLeast(1)
        val bytesPerSample = if (encoding == PcmEncoding.PCM_16BIT) 2 else 4
        val frameBytes = bytesPerSample * ch
        val frames = input.remaining() / frameBytes
        if (frames <= 0) return 0
        require(outOffset + frames * 2 <= out.size) { "output buffer too small" }
        var pos = outOffset
        for (frame in 0 until frames) {
            val sample = when (encoding) {
                PcmEncoding.PCM_FLOAT -> {
                    var sum = 0f
                    for (channel in 0 until ch) sum += input.float
                    ((sum / ch).coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt()
                }
                PcmEncoding.PCM_16BIT -> {
                    var sum = 0
                    for (channel in 0 until ch) sum += input.short.toInt()
                    sum / ch
                }
            }
            val clamped = sample.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[pos] = (clamped and 0xFF).toByte()
            out[pos + 1] = ((clamped shr 8) and 0xFF).toByte()
            pos += 2
        }
        return pos - outOffset
    }
}
