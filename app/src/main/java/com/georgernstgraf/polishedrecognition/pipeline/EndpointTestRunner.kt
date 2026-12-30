package com.georgernstgraf.polishedrecognition.pipeline

import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * #357: app-side glue around the `:core` [SttEndpointTestOrchestrator] —
 * materialises the committed probe (`SttProbeAudio`) under `cacheDir`, runs the
 * orchestrator off the main thread (`SttRequestRunner` has no dispatcher of
 * its own) and deletes the probe directory in a `finally` (also on exception).
 * Each run gets its own directory below `cacheDir/stt-endpoint-test/` so two
 * runs never share probe files; the file names stay `probe.wav` and
 * `probe.ogg`. Creating the runner deletes leftover run directories of an
 * interrupted previous process once.
 */
class EndpointTestRunner(
    private val orchestrator: SttEndpointTestOrchestrator,
    private val cacheDir: File
) {

    init {
        // A process death mid-run skips the finally: clear leftovers once.
        File(cacheDir, ROOT_DIR_NAME).deleteRecursively()
    }

    suspend fun run(config: SttProviderConfig): SttEndpointTestResult =
        withContext(Dispatchers.IO) {
            val runDir = File(File(cacheDir, ROOT_DIR_NAME), "run-${UUID.randomUUID()}")
            try {
                if (!runDir.mkdirs() && !runDir.isDirectory) {
                    throw IOException("cannot create probe directory ${runDir.absolutePath}")
                }
                val probeWav = File(runDir, WAV_NAME).apply {
                    writeBytes(SttProbeAudio.wavBytes())
                }
                val probeOgg = File(runDir, OGG_NAME).apply {
                    writeBytes(SttProbeAudio.oggBytes())
                }
                orchestrator.run(config, probeWav, probeOgg)
            } finally {
                runDir.deleteRecursively()
            }
        }

    companion object {
        const val ROOT_DIR_NAME = "stt-endpoint-test"
        const val WAV_NAME = "probe.wav"
        const val OGG_NAME = "probe.ogg"
    }
}
