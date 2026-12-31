package com.georgernstgraf.polishedrecognition.audio

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** #370: the pure chunk/stream policy of a picked audio file. */
class FileAudioChunkPolicyTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeSource(
        override val sampleRate: Int,
        private val data: ByteArray,
        override val estimatedDataBytes: Long? = data.size.toLong(),
        blip: Boolean = false
    ) : PcmAudioSource {
        private var offset = 0
        private var blipLeft = if (blip) 1 else 0

        override fun read(buffer: ByteArray, length: Int): Int {
            if (blipLeft > 0) {
                blipLeft--
                return 0
            }
            if (offset >= data.size) return -1
            val n = minOf(length, data.size - offset)
            System.arraycopy(data, offset, buffer, 0, n)
            offset += n
            return n
        }

        override fun close() = Unit
    }

    private fun pcm(count: Int): ByteArray = ByteArray(count) { (it % 251).toByte() }

    @Test
    fun `the duration limit dominates at the recorder rate`() {
        val bytes = FileAudioChunkPolicy.chunkDataBytes(16_000)
        assertThat(bytes).isEqualTo(300 * 16_000 * 2)
        assertThat(bytes % 2).isEqualTo(0)
        assertThat(bytes + FileAudioChunkPolicy.WAV_HEADER_BYTES)
            .isAtMost(WavChunker.MAX_CHUNK_BYTES)
    }

    @Test
    fun `the byte limit dominates at 44 point 1 kHz`() {
        val bytes = FileAudioChunkPolicy.chunkDataBytes(44_100)
        assertThat(bytes).isEqualTo(WavChunker.MAX_CHUNK_BYTES - 44)
        assertThat(bytes % 2).isEqualTo(0)
        assertThat(bytes + FileAudioChunkPolicy.WAV_HEADER_BYTES)
            .isEqualTo(WavChunker.MAX_CHUNK_BYTES)
    }

    @Test
    fun `an odd size-derived limit is frame aligned and never exceeds maxChunkBytes`() {
        val bytes = FileAudioChunkPolicy.chunkDataBytes(
            sampleRate = 48_000,
            maxChunkBytes = 1_001
        )
        assertThat(bytes).isEqualTo(956)
        assertThat(bytes % 2).isEqualTo(0)
        assertThat(bytes + FileAudioChunkPolicy.WAV_HEADER_BYTES)
            .isAtMost(1_001)
    }

    @Test
    fun `a maxChunkBytes without room for a frame is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            FileAudioChunkPolicy.chunkDataBytes(16_000, maxChunkBytes = 45)
        }
    }

    @Test
    fun `estimated chunk counts cover empty, exact and remainder sizes`() {
        assertThat(FileAudioChunkPolicy.estimatedChunkCount(0, 1_000)).isEqualTo(0)
        assertThat(FileAudioChunkPolicy.estimatedChunkCount(1_000, 1_000)).isEqualTo(1)
        assertThat(FileAudioChunkPolicy.estimatedChunkCount(2_000, 1_000)).isEqualTo(2)
        assertThat(FileAudioChunkPolicy.estimatedChunkCount(2_001, 1_000)).isEqualTo(3)
    }

    @Test
    fun `the decoded duration cap is a named constant of three hours`() {
        assertThat(FileAudioChunkPolicy.MAX_DECODED_SECONDS).isEqualTo(10_800.0)
        assertThat(FileAudioChunkPolicy.maxDecodedBytes(16_000))
            .isEqualTo(10_800L * 16_000L * 2L)
        assertThat(FileAudioChunkPolicy.MAX_SOURCE_BYTES)
            .isAtLeast(FileAudioChunkPolicy.maxDecodedBytes(16_000))
    }

    @Test
    fun `a small PCM stream becomes one canonical WAV chunk`() {
        val out = tmp.newFolder("one")
        val pcm = pcm(2_000)
        val stream = FileAudioChunkStream(
            source = FakeSource(sampleRate = 8_000, data = pcm),
            outDir = out,
            maxChunkSeconds = 1.0
        )
        val chunk = stream.nextChunk()
        assertThat(chunk).isNotNull()
        val parsed = WavReader.read(chunk!!.readBytes())
        assertThat(parsed.sampleRate).isEqualTo(8_000)
        assertThat(parsed.data).isEqualTo(pcm)
        assertThat(stream.nextChunk()).isNull()
        stream.close()
        assertThat(chunk.name).endsWith(".wav")
    }

    @Test
    fun `an exact multiple produces no empty trailing chunk`() {
        val out = tmp.newFolder("exact")
        val capacity = FileAudioChunkPolicy.chunkDataBytes(8_000, maxChunkSeconds = 1.0)
        val pcm = pcm(capacity * 2)
        val stream = FileAudioChunkStream(
            source = FakeSource(sampleRate = 8_000, data = pcm),
            outDir = out,
            maxChunkSeconds = 1.0
        )
        assertThat(stream.estimatedChunkCount).isEqualTo(2)
        val first = stream.nextChunk()!!
        val second = stream.nextChunk()!!
        assertThat(stream.nextChunk()).isNull()
        assertThat(WavReader.read(first.readBytes()).data).hasLength(capacity)
        assertThat(WavReader.read(second.readBytes()).data).hasLength(capacity)
        assertThat(out.listFiles()!!.map { it.name }).containsExactly("chunk-1.wav", "chunk-2.wav")
        stream.close()
    }

    @Test
    fun `a remainder fills a final lazy chunk exactly once`() {
        val out = tmp.newFolder("remainder")
        val capacity = FileAudioChunkPolicy.chunkDataBytes(8_000, maxChunkSeconds = 1.0)
        val stream = FileAudioChunkStream(
            source = FakeSource(sampleRate = 8_000, data = pcm(capacity + 100)),
            outDir = out,
            maxChunkSeconds = 1.0
        )
        val first = WavReader.read(stream.nextChunk()!!.readBytes())
        val second = WavReader.read(stream.nextChunk()!!.readBytes())
        assertThat(first.data).hasLength(capacity)
        assertThat(second.data).hasLength(100)
        assertThat(stream.nextChunk()).isNull()
        stream.close()
    }

    @Test
    fun `a source that returns zero bytes once is skipped, not treated as end`() {
        val out = tmp.newFolder("blip")
        val pcm = pcm(400)
        val stream = FileAudioChunkStream(
            source = FakeSource(sampleRate = 8_000, data = pcm, blip = true),
            outDir = out,
            maxChunkSeconds = 1.0
        )
        val chunk = stream.nextChunk()!!
        assertThat(WavReader.read(chunk.readBytes()).data).isEqualTo(pcm)
        stream.close()
    }

    @Test
    fun `an audio-less stream is a typed failure, not an empty chunk`() {
        val out = tmp.newFolder("empty")
        val stream = FileAudioChunkStream(
            source = FakeSource(sampleRate = 8_000, data = ByteArray(0)),
            outDir = out,
            maxChunkSeconds = 1.0
        )
        assertThrows(FileAudioException::class.java) { stream.nextChunk() }
        assertThat(out.listFiles()!!).isEmpty()
        stream.close()
    }

    @Test
    fun `the decoded duration cap refuses a runaway stream and deletes the partial chunk`() {
        val out = tmp.newFolder("cap")
        val stream = FileAudioChunkStream(
            source = FakeSource(sampleRate = 8_000, data = pcm(20_000)),
            outDir = out,
            maxChunkSeconds = 1.0,
            maxDecodedSeconds = 1.0 // 16,000 bytes allowed
        )
        assertThat(stream.nextChunk()).isNotNull()
        assertThrows(FileAudioException::class.java) { stream.nextChunk() }
        assertThat(out.listFiles()!!.map { it.name }).containsExactly("chunk-1.wav")
        stream.close()
    }

    @Test
    fun `an odd trailing byte of a corrupt source is dropped`() {
        val out = tmp.newFolder("odd")
        val stream = FileAudioChunkStream(
            source = FakeSource(sampleRate = 8_000, data = ByteArray(5)),
            outDir = out,
            maxChunkSeconds = 1.0
        )
        val chunk = stream.nextChunk()!!
        assertThat(WavReader.read(chunk.readBytes()).data).hasLength(4)
        stream.close()
    }

    @Test
    fun `close closes the source and a second close is harmless`() {
        val out = tmp.newFolder("close")
        var closed = 0
        val source = object : PcmAudioSource {
            override val sampleRate = 8_000
            override val estimatedDataBytes: Long? = null
            override fun read(buffer: ByteArray, length: Int): Int = -1
            override fun close() {
                closed++
            }
        }
        val stream = FileAudioChunkStream(source = source, outDir = out)
        stream.close()
        stream.close()
        assertThat(closed).isEqualTo(1)
        assertThat(out.listFiles()!!).isEmpty()
    }

    @Test
    fun `the stream and the policy agree with WavWriter's canonical header`() {
        val out = tmp.newFolder("canonical")
        val stream = FileAudioChunkStream(
            source = FakeSource(sampleRate = 16_000, data = ByteArray(1_000)),
            outDir = out
        )
        val chunk = stream.nextChunk()!!
        val bytes = chunk.readBytes()
        assertThat(bytes.size).isEqualTo(FileAudioChunkPolicy.WAV_HEADER_BYTES + 1_000)
        assertThat(bytes).isEqualTo(WavWriter.write(ByteArray(1_000), 16_000))
        stream.close()
    }
}
