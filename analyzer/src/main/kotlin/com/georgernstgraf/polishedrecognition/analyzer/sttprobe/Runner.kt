package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import java.io.ByteArrayOutputStream
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** Outcome of one external command (ffmpeg, git, gh). */
data class RunResult(val exit: Int, val stdout: String, val stderr: String)

/** Injectable process seam: tests replace ffmpeg/git/gh with fakes. */
interface Runner {
    fun run(
        command: List<String>,
        stdin: String? = null,
        directory: Path? = null,
        timeoutSeconds: Long = 60
    ): RunResult
}

/**
 * Default [Runner]: `ProcessBuilder` with drained stdout/stderr and stdin
 * written on a background thread (the `PullCommand` drain pattern; a reader
 * after `waitFor` deadlocks on any output above the pipe buffer).
 */
class ProcessRunner : Runner {

    override fun run(
        command: List<String>,
        stdin: String?,
        directory: Path?,
        timeoutSeconds: Long
    ): RunResult {
        val builder = ProcessBuilder(command)
        if (directory != null) builder.directory(directory.toFile())
        val process = try {
            builder.start()
        } catch (e: Exception) {
            return RunResult(-1, "", "${e.javaClass.simpleName}: ${e.message}")
        }
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val outThread = kotlin.concurrent.thread(isDaemon = true) {
            process.inputStream.use { it.copyTo(out) }
        }
        val errThread = kotlin.concurrent.thread(isDaemon = true) {
            process.errorStream.use { it.copyTo(err) }
        }
        val inThread = kotlin.concurrent.thread(isDaemon = true) {
            try {
                process.outputStream.use { stream ->
                    if (stdin != null) stream.write(stdin.toByteArray(Charsets.UTF_8))
                }
            } catch (_: Exception) {
                // the child may close its stdin early
            }
        }
        val finished = try {
            process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            false
        }
        if (!finished) {
            process.destroyForcibly()
            outThread.join(1000)
            errThread.join(1000)
            inThread.join(1000)
            return RunResult(-1, out.toString(Charsets.UTF_8), "timed out: $command")
        }
        outThread.join(5000)
        errThread.join(5000)
        inThread.join(5000)
        return RunResult(process.exitValue(), out.toString(Charsets.UTF_8), err.toString(Charsets.UTF_8))
    }
}
