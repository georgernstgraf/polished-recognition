package com.georgernstgraf.polishedrecognition.pipeline

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * #354 (AFK decision 1): the packaged probe resources are byte-identical to
 * the ONE committed probe pair under `scripts/stt-probe/audio/` (#347) and to
 * the SHA-256 values in its README — no second committed copy exists.
 */
class SttProbeAudioTest {

    private fun repoRoot(): File {
        var dir: File? = File(".").absoluteFile.normalize()
        while (dir != null) {
            if (File(dir, "scripts/stt-probe/audio/probe.wav").isFile) return dir
            dir = dir.parentFile
        }
        error("repository root not found from ${File(".").absolutePath}")
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun `the packaged probe resources match the committed probe files and README hashes`() {
        val root = repoRoot()
        val committedWav = File(root, "scripts/stt-probe/audio/probe.wav")
        val committedOgg = File(root, "scripts/stt-probe/audio/probe.ogg")

        val wavHash = sha256(SttProbeAudio.wavBytes())
        val oggHash = sha256(SttProbeAudio.oggBytes())

        assertThat(wavHash).isEqualTo(sha256(committedWav.readBytes()))
        assertThat(wavHash)
            .isEqualTo("6c6077da4f34624953260cafae07a1760f724447f55c83d0c317dfad95528fe5")
        assertThat(oggHash).isEqualTo(sha256(committedOgg.readBytes()))
        assertThat(oggHash)
            .isEqualTo("1932749f95e7b5ececc11e21c3e0057355fa1a978001cf9759ca806753534126")
        assertThat(SttProbeAudio.wavBytes().size).isEqualTo(395_842)
        assertThat(SttProbeAudio.oggBytes().size).isEqualTo(33_497)
    }
}
