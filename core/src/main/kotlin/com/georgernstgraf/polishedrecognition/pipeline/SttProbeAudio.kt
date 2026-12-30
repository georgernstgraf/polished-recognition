package com.georgernstgraf.polishedrecognition.pipeline

/**
 * #354: class-path access to the ONE committed STT audio probe
 * (`scripts/stt-probe/audio/probe.wav` / `probe.ogg`, #347). The `:core`
 * build's `processResources` packages those two files as Java resources, so
 * no second copy exists in the repository and the app reads the bytes through
 * the class loader (the same path #355's `stt-defaults.json` uses).
 */
object SttProbeAudio {

    /** The `:core` resource directory the build's `processResources` writes. */
    const val RESOURCE_DIR = "com/georgernstgraf/polishedrecognition/stt-probe"

    const val WAV_RESOURCE = "$RESOURCE_DIR/probe.wav"

    const val OGG_RESOURCE = "$RESOURCE_DIR/probe.ogg"

    /** The committed probe as WAV bytes (PCM 16 kHz mono 16-bit). */
    fun wavBytes(): ByteArray = read(WAV_RESOURCE)

    /** The committed probe as OGG Opus bytes. */
    fun oggBytes(): ByteArray = read(OGG_RESOURCE)

    private fun read(resource: String): ByteArray =
        SttProbeAudio::class.java.classLoader.getResourceAsStream(resource)
            ?.use { it.readBytes() }
            ?: error(
                "Missing STT probe resource '$resource' — expected the committed " +
                    "scripts/stt-probe/audio file packaged by :core processResources"
            )
}
