package com.georgernstgraf.polishedrecognition.analyzer.drift

import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Fixtures
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.RunResult
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Runner
import com.google.common.truth.Truth.assertThat
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.TimeUnit

/**
 * #363: the audio fixtures of the drift path — probe bytes from
 * `SttProbeAudio`, the literal `bad.wav`, the 3 s slice (96 044 B) and the
 * 25 MiB bound WAV (26 214 400 B at 48 kHz), and the ffmpeg OGG command
 * (injectable process, so the tests never require ffmpeg).
 */
class DriftFixturesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val pcm = Fixtures.probePcm()

    private fun le32(buf: ByteArray, offset: Int): Int =
        (buf[offset].toInt() and 0xFF) or
            ((buf[offset + 1].toInt() and 0xFF) shl 8) or
            ((buf[offset + 2].toInt() and 0xFF) shl 16) or
            ((buf[offset + 3].toInt() and 0xFF) shl 24)

    private fun le16(buf: ByteArray, offset: Int): Int =
        (buf[offset].toInt() and 0xFF) or ((buf[offset + 1].toInt() and 0xFF) shl 8)

    private fun headerTag(buf: ByteArray, offset: Int): String =
        String(buf, offset, 4, Charsets.US_ASCII)

    @Test
    fun `three second slice is a 16 kHz mono 16-bit WAV of exactly 96 044 bytes`() {
        val wav = Fixtures.wavBytesForDuration(3.0, pcm)
        assertThat(wav.size).isEqualTo(96_044)
        assertThat(headerTag(wav, 0)).isEqualTo("RIFF")
        assertThat(headerTag(wav, 8)).isEqualTo("WAVE")
        assertThat(le32(wav, 24)).isEqualTo(16_000)
        assertThat(le32(wav, 28)).isEqualTo(32_000)
        assertThat(le16(wav, 22)).isEqualTo(1)
        assertThat(le16(wav, 34)).isEqualTo(16)
        assertThat(headerTag(wav, 36)).isEqualTo("data")
        assertThat(le32(wav, 40)).isEqualTo(96_000)
        // the payload is the probe PCM from the start (the probe is longer than 3 s)
        assertThat(wav.copyOfRange(44, 96_044).contentEquals(pcm.copyOfRange(0, 96_000))).isTrue()
    }

    @Test
    fun `25 MiB bound WAV is a 48 kHz WAV of exactly 26 214 400 bytes with even payload`() {
        val target = 25 * 1024 * 1024
        val wav = Fixtures.wavBytesOf(target, pcm)
        assertThat(wav.size).isEqualTo(26_214_400)
        assertThat(headerTag(wav, 0)).isEqualTo("RIFF")
        assertThat(headerTag(wav, 8)).isEqualTo("WAVE")
        assertThat(le16(wav, 22)).isEqualTo(1)
        assertThat(le32(wav, 24)).isEqualTo(48_000)
        assertThat(le32(wav, 28)).isEqualTo(96_000)
        assertThat(le16(wav, 34)).isEqualTo(16)
        assertThat(headerTag(wav, 36)).isEqualTo("data")
        assertThat(le32(wav, 40)).isEqualTo(target - 44)
        assertThat(le32(wav, 4)).isEqualTo(target - 8)
        assertThat(le32(wav, 40) % 2).isEqualTo(0)
    }

    @Test
    fun `wav bytes of an odd target size is rounded down to an even payload`() {
        val wav = Fixtures.wavBytesOf(101, pcm)
        assertThat(wav.size).isEqualTo(100)
        assertThat(le32(wav, 40)).isEqualTo(56)
        val tiny = Fixtures.wavBytesOf(10, pcm)
        assertThat(tiny.size).isEqualTo(46)
        assertThat(le32(tiny, 40)).isEqualTo(2)
    }

    @Test
    fun `probe bytes come from SttProbeAudio and bad wav is the literal`() {
        assertThat(Fixtures.probeWavBytes().size).isEqualTo(395_842)
        assertThat(Fixtures.probeOggBytes().size).isEqualTo(33_497)
        assertThat(headerTag(Fixtures.probeOggBytes(), 0)).isEqualTo("OggS")
        assertThat(pcm.size).isEqualTo(395_764)
        assertThat(String(Fixtures.badWavBytes(), Charsets.UTF_8))
            .isEqualTo("not a valid audio file (#347 probe)\n")

        val (size, duration) = Fixtures.wavParams(Fixtures.probeWavBytes())
        assertThat(size).isEqualTo(395_842)
        assertThat(duration).isWithin(1e-9).of(395_764.0 / 32_000.0)
        assertThat(duration).isWithin(1e-9).of(12.367625)
    }

    @Test
    fun `ogg encode issues the ffmpeg libopus 24 kbps command`() {
        val wav = tmp.newFile("probe.wav").toPath()
        val ogg = tmp.root.toPath().resolve("probe.ogg")
        val commands = mutableListOf<List<String>>()
        val runner = object : Runner {
            override fun run(
                command: List<String>,
                stdin: String?,
                directory: Path?,
                timeoutSeconds: Long
            ): RunResult {
                commands.add(command)
                return RunResult(0, "", "")
            }
        }
        Fixtures.encodeOgg(wav, ogg, runner)
        assertThat(commands).hasSize(1)
        assertThat(commands[0]).isEqualTo(
            listOf(
                "ffmpeg", "-y", "-v", "error", "-i", wav.toString(),
                "-c:a", "libopus", "-b:a", "24k", "-ac", "1", ogg.toString()
            )
        )
    }

    @Test
    fun `ogg encode failure reports the ffmpeg stderr`() {
        val wav = tmp.newFile("probe.wav").toPath()
        val ogg = tmp.root.toPath().resolve("probe.ogg")
        val runner = object : Runner {
            override fun run(
                command: List<String>,
                stdin: String?,
                directory: Path?,
                timeoutSeconds: Long
            ): RunResult = RunResult(1, "", "boom\n")
        }
        try {
            Fixtures.encodeOgg(wav, ogg, runner)
            error("expected failure")
        } catch (e: IllegalStateException) {
            assertThat(e.message).isEqualTo("stt-probe: ffmpeg failed: boom")
        }
    }

    @Test
    fun `real ffmpeg encodes the probe to an Ogg Opus file when ffmpeg is installed`() {
        assumeTrue("ffmpeg not installed", ffmpegAvailable())
        val wav = tmp.root.toPath().resolve("slice.wav")
        val ogg = tmp.root.toPath().resolve("slice.ogg")
        Files.write(wav, Fixtures.wavBytesForDuration(1.0, pcm))
        Fixtures.encodeOgg(wav, ogg)
        assertThat(Files.isRegularFile(ogg)).isTrue()
        val bytes = Files.readAllBytes(ogg)
        assertThat(bytes.size).isGreaterThan(100)
        assertThat(String(bytes, 0, 4, Charsets.US_ASCII)).isEqualTo("OggS")
    }

    private fun ffmpegAvailable(): Boolean {
        val path = System.getenv("PATH") ?: return false
        for (entry in path.split(":")) {
            if (entry.isNotEmpty() && Files.isExecutable(Paths.get(entry, "ffmpeg"))) return true
        }
        return false
    }

    @Test
    fun `the injectable runner drains output larger than the pipe buffer`() {
        val runner = com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProcessRunner()
        val result = runner.run(
            listOf("sh", "-c", "head -c 200000 /dev/zero | base64"),
            timeoutSeconds = 10
        )
        assertThat(result.exit).isEqualTo(0)
        assertThat(result.stdout.length).isGreaterThan(200_000)
        val timedOut = runner.run(listOf("sh", "-c", "sleep 5"), timeoutSeconds = 1)
        assertThat(timedOut.exit).isEqualTo(-1)
        assertThat(timedOut.stderr).contains("timed out")
        // stdin reaches the child
        val echoed = runner.run(listOf("cat"), stdin = "hello", timeoutSeconds = 5)
        assertThat(echoed.stdout).isEqualTo("hello")
    }

    @Test
    fun `process wait timeout is bounded`() {
        val runner = com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProcessRunner()
        val started = System.nanoTime()
        runner.run(listOf("sh", "-c", "sleep 30"), timeoutSeconds = 1)
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        assertThat(elapsedMs).isLessThan(10_000)
    }
}
