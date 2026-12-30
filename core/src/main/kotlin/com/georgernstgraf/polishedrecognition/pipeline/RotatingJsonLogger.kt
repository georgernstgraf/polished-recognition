package com.georgernstgraf.polishedrecognition.pipeline

import java.io.File

class RotatingJsonLogger(private val logDir: File, private val maxCount: Int = 9) {

    init {
        logDir.mkdirs()
        // one-time cleanup of legacy log file names
        File(logDir, "prompt.md").delete()
        for (i in 1..5) File(logDir, "prompt_$i.md").delete()
        File(logDir, "prompt.json").delete()
        for (i in 1..maxCount) File(logDir, "prompt_$i.json").delete()
        sweepOrphanRotationFiles()
    }

    fun log(baseName: String, content: String) {
        try {
            File(logDir, "${baseName}_$maxCount.json").delete()
            for (i in maxCount - 1 downTo 1) {
                File(logDir, "${baseName}_$i.json")
                    .renameTo(File(logDir, "${baseName}_${i + 1}.json"))
            }
            File(logDir, "$baseName.json").renameTo(File(logDir, "${baseName}_1.json"))
            File(logDir, "$baseName.json").writeText(content)
        } catch (_: Exception) {
            // never break transcription for logging failures
        }
    }

    /**
     * One-time sweep at logger creation: deletes every `<stream>_<i>.json` in
     * the log folder whose index `i` lies above [maxCount]. Such files are
     * left over from a build with a larger rotation depth; since the depth
     * became smaller, the shift in [log] never touches them again. The rule
     * is generic in the stream name — no stream is exempt, so retired streams
     * (for example `stt-shadow`, removed in #143) lose only their files above
     * the depth, never the rotation window itself. A suffix with leading
     * zeros counts numerically (`x_033.json` = 33); a pure digit suffix too
     * large for a Long counts as above the depth; anything else (no or
     * non-numeric suffix, uppercase extension, empty stream prefix) stays.
     * Best-effort: a failure is ignored and never breaks logging.
     */
    private fun sweepOrphanRotationFiles() {
        try {
            for (file in logDir.listFiles().orEmpty()) {
                val match = ORPHAN_PATTERN.matchEntire(file.name) ?: continue
                val index = match.groupValues[2].toLongOrNull() ?: Long.MAX_VALUE
                if (index > maxCount) file.delete()
            }
        } catch (_: Exception) {
            // never break logging for sweep failures
        }
    }

    companion object {
        private val ORPHAN_PATTERN = Regex("^(.+)_(\\d+)\\.json$")
    }
}
