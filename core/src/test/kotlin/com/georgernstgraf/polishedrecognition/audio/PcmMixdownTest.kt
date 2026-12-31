package com.georgernstgraf.polishedrecognition.audio

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** #370: the pure downmix behind the platform decoder seam. */
class PcmMixdownTest {

    private fun shorts(vararg samples: Int): ByteBuffer {
        val buffer = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { buffer.putShort(it.toShort()) }
        buffer.flip()
        return buffer
    }

    private fun floats(vararg samples: Float): ByteBuffer {
        val buffer = ByteBuffer.allocate(samples.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { buffer.putFloat(it) }
        buffer.flip()
        return buffer
    }

    private fun outShorts(out: ByteArray, count: Int): List<Short> =
        (0 until count).map { i ->
            ((out[i * 2].toInt() and 0xFF) or (out[i * 2 + 1].toInt() shl 8)).toShort()
        }

    @Test
    fun `stereo 16-bit is averaged to mono`() {
        val input = shorts(2000, 0, -1000, -3000, 100, 100)
        val out = ByteArray(6)
        val written = PcmMixdown.downmixToMono16(input, 2, PcmEncoding.PCM_16BIT, out)
        assertThat(written).isEqualTo(6)
        assertThat(outShorts(out, 3)).containsExactly(1000.toShort(), (-2000).toShort(), 100.toShort())
    }

    @Test
    fun `mono 16-bit passes through unchanged`() {
        val input = shorts(1234, -1234)
        val out = ByteArray(4)
        PcmMixdown.downmixToMono16(input, 1, PcmEncoding.PCM_16BIT, out)
        assertThat(outShorts(out, 2)).containsExactly(1234.toShort(), (-1234).toShort())
    }

    @Test
    fun `float stereo is averaged, clamped and scaled to 16-bit`() {
        val input = floats(0.5f, 0.5f, 2.0f, 2.0f, -2.0f, -2.0f)
        val out = ByteArray(6)
        val written = PcmMixdown.downmixToMono16(input, 2, PcmEncoding.PCM_FLOAT, out)
        assertThat(written).isEqualTo(6)
        val samples = outShorts(out, 3)
        assertThat(samples[0]).isEqualTo((0.5f * Short.MAX_VALUE).toInt().toShort())
        assertThat(samples[1]).isEqualTo(Short.MAX_VALUE)
        assertThat(samples[2]).isEqualTo((-Short.MAX_VALUE).toShort())
    }

    @Test
    fun `a partial trailing frame is ignored`() {
        val buffer = ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putShort(100)
        buffer.putShort(100)
        buffer.put(1.toByte())
        buffer.flip()
        val out = ByteArray(4)
        val written = PcmMixdown.downmixToMono16(buffer, 2, PcmEncoding.PCM_16BIT, out)
        assertThat(written).isEqualTo(2)
    }
}
