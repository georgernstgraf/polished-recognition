package com.georgernstgraf.polishedrecognition.audio

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** #370: the canonical-WAV streaming source (header-only validation, no body load). */
class WavPcmAudioSourceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `streams a canonical WAV in blocks and preserves rate and data`() {
        val pcm = ByteArray(5_000) { (it % 113).toByte() }
        val file = tmp.newFile("tone.wav").apply { writeBytes(WavWriter.write(pcm, 44_100)) }

        val source = FileAudioSourceFactory.open(file)

        assertThat(source).isInstanceOf(WavPcmAudioSource::class.java)
        assertThat(source.sampleRate).isEqualTo(44_100)
        assertThat(source.estimatedDataBytes).isEqualTo(5_000L)
        val buffer = ByteArray(333)
        val out = java.io.ByteArrayOutputStream()
        while (true) {
            val n = source.read(buffer, buffer.size)
            if (n < 0) break
            assertThat(n % 2).isEqualTo(0)
            out.write(buffer, 0, n)
        }
        source.close()
        assertThat(out.toByteArray()).isEqualTo(pcm)
    }

    @Test
    fun `re-chunks a canonical WAV lazily one chunk at a time`() {
        val pcm = ByteArray(12_000) { (it % 37).toByte() }
        val file = tmp.newFile("long.wav").apply { writeBytes(WavWriter.write(pcm, 10)) }
        val outDir = tmp.newFolder("chunks")

        FileAudioSourceFactory.open(file).use { source ->
            val stream = FileAudioChunkStream(
                source = source,
                outDir = outDir,
                maxChunkSeconds = 1.0 // 10 Hz mono 16-bit = 20 bytes/s
            )
            assertThat(stream.chunkDataBytes).isEqualTo(20)
            var count = 0
            var total = 0
            while (true) {
                val chunk = stream.nextChunk() ?: break
                // The stream produces lazily: exactly one chunk file exists.
                assertThat(outDir.listFiles()!!.map { it.name }).containsExactly(chunk.name)
                val parsed = WavReader.read(chunk.readBytes())
                assertThat(parsed.sampleRate).isEqualTo(10)
                assertThat(parsed.data.size).isAtMost(20)
                total += parsed.data.size
                count++
                chunk.delete()
            }
            stream.close()
            assertThat(total).isEqualTo(12_000)
            assertThat(count).isEqualTo(600)
        }
        assertThat(outDir.listFiles()!!).isEmpty()
    }

    @Test
    fun `a WAV header whose body is missing is a typed failure`() {
        val headerOnly = WavWriter.write(ByteArray(1_000), 16_000).copyOfRange(0, 44)
        val file = tmp.newFile("broken.wav").apply { writeBytes(headerOnly) }

        assertThrows(FileAudioException::class.java) {
            FileAudioSourceFactory.open(file).close()
        }
    }

    @Test
    fun `a short non-WAV file is not treated as a canonical WAV`() {
        val file = tmp.newFile("tiny.mp3").apply { writeBytes(ByteArray(10)) }
        // On Robolectric the platform decoder is absent — the path ends as a
        // typed failure, never as a canonical-WAV read.
        assertThrows(FileAudioException::class.java) {
            FileAudioSourceFactory.open(file).close()
        }
    }
}
