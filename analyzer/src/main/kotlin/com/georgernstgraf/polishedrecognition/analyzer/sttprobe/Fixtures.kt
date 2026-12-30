package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.audio.WavPcm
import com.georgernstgraf.polishedrecognition.audio.WavWriter
import com.georgernstgraf.polishedrecognition.pipeline.SttProbeAudio
import java.nio.file.Files
import java.nio.file.Path

/** Audio fixture metadata (port of `fixture_info`). */
data class FixtureInfo(
    val key: String,
    val path: Path?,
    val data: ByteArray,
    val bytes: Int,
    val durationS: Double?,
    val filename: String,
    val contentType: String
)

/**
 * Port of the harness audio-fixture helpers (#347/#332): the committed probe
 * bytes from [SttProbeAudio], the literal `bad.wav`, the 3 s slice and the
 * 25 MiB bound WAV, and the ffmpeg OGG encode.
 */
object Fixtures {

    const val BAD_WAV_TEXT = "not a valid audio file (#347 probe)\n"

    fun probeWavBytes(): ByteArray = SttProbeAudio.wavBytes()

    fun probeOggBytes(): ByteArray = SttProbeAudio.oggBytes()

    fun badWavBytes(): ByteArray = BAD_WAV_TEXT.toByteArray(Charsets.UTF_8)

    /** Raw PCM data bytes of the committed probe (16 kHz mono 16-bit). */
    fun probePcm(): ByteArray = WavPcm.extract(probeWavBytes())

    /**
     * Port of `wav_params`: walk the RIFF chunk list and return
     * `(total bytes, data size / byte rate)`.
     */
    fun wavParams(data: ByteArray): Pair<Int, Double> {
        require(data.size >= 12) { "not a WAV file" }
        require(
            String(data, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(data, 8, 4, Charsets.US_ASCII) == "WAVE"
        ) { "not a WAV file" }
        var pos = 12
        var byteRate: Int? = null
        var dataSize = data.size - 44
        while (pos + 8 <= data.size) {
            val chunkId = String(data, pos, 4, Charsets.US_ASCII)
            val chunkSize = le32(data, pos + 4)
            if (chunkId == "fmt ") {
                byteRate = le32(data, pos + 16)
            }
            if (chunkId == "data") {
                dataSize = minOf(chunkSize, data.size - pos - 8)
                break
            }
            pos += 8 + chunkSize + (chunkSize and 1)
        }
        val rate = byteRate ?: error("no byte rate in WAV")
        return data.size to (dataSize.toDouble() / rate.toDouble())
    }

    /**
     * Port of `wav_bytes_of`: a valid 16-bit mono PCM WAV of exactly
     * `targetBytes` (48 kHz header, even payload, PCM repeated).
     */
    fun wavBytesOf(targetBytes: Int, pcm: ByteArray): ByteArray {
        val target = maxOf(44 + 2, targetBytes)
        var payloadBytes = target - 44
        payloadBytes -= payloadBytes % 2
        val payload = repeatTo(payloadBytes, pcm)
        return WavWriter.write(payload, 48_000)
    }

    /**
     * Port of `wav_bytes_for_duration`: a 16 kHz mono 16-bit WAV of roughly
     * `durationS` (32 000 payload bytes per second, even payload).
     */
    fun wavBytesForDuration(durationS: Double, pcm16: ByteArray): ByteArray {
        var bytesNeeded = (durationS * 32_000.0).toInt()
        bytesNeeded -= bytesNeeded % 2
        val payload = repeatTo(bytesNeeded, pcm16)
        return WavWriter.write(payload, 16_000)
    }

    private fun repeatTo(size: Int, pcm: ByteArray): ByteArray {
        val out = ByteArray(size)
        if (pcm.isEmpty()) return out
        var offset = 0
        while (offset < size) {
            val n = minOf(pcm.size, size - offset)
            System.arraycopy(pcm, 0, out, offset, n)
            offset += n
        }
        return out
    }

    /** Port of `encode_ogg`: ffmpeg -> OGG Opus 24 kbps (libopus). */
    fun encodeOgg(wav: Path, ogg: Path, runner: Runner = ProcessRunner()) {
        val command = listOf(
            "ffmpeg", "-y", "-v", "error", "-i", wav.toString(),
            "-c:a", "libopus", "-b:a", "24k", "-ac", "1", ogg.toString()
        )
        val result = runner.run(command, timeoutSeconds = 600)
        if (result.exit != 0) {
            throw IllegalStateException(
                "${Providers.PROG}: ffmpeg failed: " + result.stderr.trim().take(200)
            )
        }
    }

    /** Builds a [FixtureInfo] from raw bytes; filename/media type from the fixture key. */
    fun fixtureInfo(
        key: String,
        data: ByteArray,
        durationS: Double?,
        filename: String,
        contentType: String,
        path: Path? = null
    ): FixtureInfo = FixtureInfo(key, path, data, data.size, durationS, filename, contentType)

    /**
     * Port of `fixture_paths`: the external matrix/limits input fixtures under
     * `<out>/audio/` (espeak-ng + ffmpeg provenance; never committed).
     */
    fun fixturePaths(outDir: Path): Map<String, Path> {
        val audioDir = outDir.resolve("audio")
        return linkedMapOf(
            "wav" to audioDir.resolve("clip_3s.wav"),
            "wav48" to audioDir.resolve("clip_3s_48k.wav"),
            "ogg" to audioDir.resolve("clip_3s.ogg"),
            "mp3" to audioDir.resolve("clip_3s.mp3"),
            "bad" to audioDir.resolve("bad.wav")
        )
    }

    /**
     * Port of `require_fixtures`: the five external input fixtures must exist;
     * throws with the harness message naming every missing path.
     */
    fun requireFixtures(outDir: Path): Map<String, Path> {
        val paths = fixturePaths(outDir)
        val missing = paths.values.filter { !Files.exists(it) }.map { it.toString() }
        if (missing.isNotEmpty()) {
            throw IllegalStateException(
                "${Providers.PROG}: missing audio fixtures: ${missing.joinToString(", ")} " +
                    "(build them under ${outDir.resolve("audio")} first)"
            )
        }
        return paths
    }

    /**
     * Port of `_pcm_frames`: the raw PCM bytes of a 16-bit mono WAV (skips the
     * header by walking the RIFF chunks). Raises with the harness message when
     * no `data` chunk exists.
     */
    fun pcmFrames(path: Path): ByteArray {
        val data = Files.readAllBytes(path)
        var pos = 12
        while (pos + 8 <= data.size) {
            val chunkId = String(data, pos, 4, Charsets.US_ASCII)
            val size = le32(data, pos + 4)
            if (chunkId == "data") {
                val end = minOf(data.size, pos + 8 + size)
                return data.copyOfRange(pos + 8, end)
            }
            pos += 8 + size + (size and 1)
        }
        error("${Providers.PROG}: no data chunk in $path")
    }

    /** Port of `ogg_duration`: ffprobe when available, else null (never throws). */
    fun oggDuration(path: Path, runner: Runner = ProcessRunner()): Double? {
        val result = runner.run(
            listOf(
                "ffprobe", "-v", "error", "-show_entries", "format=duration",
                "-of", "csv=p=0", path.toString()
            ),
            timeoutSeconds = 60
        )
        if (result.exit == 0) return result.stdout.trim().toDoubleOrNull()
        return null
    }

    /**
     * Port of `fixture_info` over the external fixture files: bytes plus the
     * duration (WAV header for `wav`/`wav48`, ffprobe for `ogg`, null else).
     */
    fun fixtureInfoFromPaths(
        paths: Map<String, Path>,
        key: String,
        runner: Runner = ProcessRunner()
    ): FixtureInfo {
        val path = paths.getValue(key)
        val media = MatrixCells.FIXTURE_MEDIA.getValue(key)
        val data = Files.readAllBytes(path)
        val duration: Double? = when (key) {
            "wav", "wav48" -> wavDurationOfFile(path, data)
            "ogg" -> oggDuration(path, runner)
            else -> null
        }
        return FixtureInfo(key, path, data, data.size, duration, media.first, media.second)
    }

    private fun wavDurationOfFile(path: Path, data: ByteArray): Double {
        if (data.size < 12 ||
            String(data, 0, 4, Charsets.US_ASCII) != "RIFF" ||
            String(data, 8, 4, Charsets.US_ASCII) != "WAVE"
        ) {
            throw IllegalStateException("${Providers.PROG}: $path is not a WAV file")
        }
        var pos = 12
        var byteRate: Int? = null
        var dataSize = data.size - 44
        while (pos + 8 <= data.size) {
            val chunkId = String(data, pos, 4, Charsets.US_ASCII)
            val chunkSize = le32(data, pos + 4)
            if (chunkId == "fmt ") byteRate = le32(data, pos + 16)
            if (chunkId == "data") {
                dataSize = minOf(chunkSize, data.size - pos - 8)
                break
            }
            pos += 8 + chunkSize + (chunkSize and 1)
        }
        val rate = byteRate ?: throw IllegalStateException("${Providers.PROG}: no byte rate in $path")
        return dataSize.toDouble() / rate.toDouble()
    }

    private fun le32(buf: ByteArray, offset: Int): Int =
        (buf[offset].toInt() and 0xFF) or
            ((buf[offset + 1].toInt() and 0xFF) shl 8) or
            ((buf[offset + 2].toInt() and 0xFF) shl 16) or
            ((buf[offset + 3].toInt() and 0xFF) shl 24)
}
