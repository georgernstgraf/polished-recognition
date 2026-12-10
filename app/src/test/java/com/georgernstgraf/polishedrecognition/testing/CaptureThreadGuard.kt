package com.georgernstgraf.polishedrecognition.testing

import java.io.File

/**
 * #198 / #269: makes an uncaught background exception a READABLE test failure
 * instead of a dead test fork.
 *
 * `PolishedRecognitionApp.onCreate` installs a JVM-global
 * `Thread.setDefaultUncaughtExceptionHandler` that ends in
 * `Process.killProcess` + `System.exit(2)`. Robolectric creates the
 * Application inside the test JVM, so the app's handler is the test JVM's
 * handler: ONE throwable on any background thread (a capture thread writing
 * its spool, the fragment worker reading it) killed the whole fork with
 * `finished with non-zero exit value 2` — no failing test, no stack trace
 * (`#198`).
 *
 * Since #269 the guard is installed ONCE PER FORK, before the first
 * Application exists ([ForkWideCaptureShadows], a Robolectric shadow provider
 * loaded through `META-INF/services`, see `app/src/test/resources`). That placement
 * is the mechanism: `PolishedRecognitionApp.onCreate` chains onto the handler
 * that is the default when it runs (#194), so the guard sits at the bottom of
 * every later app-handler chain. On a throwable the guard collects it and
 * then THROWS — the throw unwinds the app's chain before
 * `Process.killProcess`/`System.exit(2)` is reached, the JVM prints the
 * handler's throwable and the fork survives.
 *
 * Reporting: [restoreAndFail] (still called at the end of `@After` by the
 * classes that run audio-pipeline threads) turns the collected throwables
 * into a real failure of that test, naming the thread and carrying the trace.
 * A throwable no test claims is mirrored into the file named by the
 * `polished.test.uncaughtLog` system property; the Gradle test task fails the
 * build on a non-empty file, so the fork end stays readable too.
 *
 * [install] is now only a re-assert (the guard is already in place); it stays
 * because a test may want to prove the default slot is guarded. The app's own
 * crash-handler path stays reachable through [withHandler] for a test that has
 * to exercise it (VoiceSessionControllerTest's #198 seam) — [install] and
 * [restoreAndFail] always return the guard, never the app's exit(2) handler.
 */
object CaptureThreadGuard {

    /** One uncaught background throwable, named after the thread that threw it. */
    class Captured(val threadName: String, val throwable: Throwable)

    /** Set by the Gradle test task; unset in an IDE run, where only [restoreAndFail] reports. */
    const val LOG_PROPERTY = "polished.test.uncaughtLog"

    private val captured = mutableListOf<Captured>()
    private val logFile: File? = System.getProperty(LOG_PROPERTY)?.let(::File)

    /**
     * The capturing handler. It throws AFTER collecting: the throw is what
     * stops the app's handler chain from reaching `System.exit(2)`; the JVM
     * catches an exception thrown by an uncaught-exception handler, prints it
     * and keeps the process alive.
     */
    val handler = Thread.UncaughtExceptionHandler { thread: Thread, throwable: Throwable ->
        record(thread.name, throwable)
        throw AssertionError(
            "uncaught background exception on thread '${thread.name}': $throwable — " +
                "captured by the fork-wide guard; the app's crash handler (System.exit(2)) " +
                "was never reached (#269)",
            throwable
        )
    }

    /** Puts the guard into the default slot. Idempotent; the guard is never uninstalled. */
    fun install() {
        Thread.setDefaultUncaughtExceptionHandler(handler)
    }

    /**
     * #198 name kept: "restore" now means the guard stays installed — putting
     * the app's exit(2) handler back is exactly the hole #269 closed.
     */
    fun restore() = install()

    /**
     * Fails the test when a background thread threw since the last call —
     * with the throwable as the failure's cause, so the trace names the
     * thread and the code, not "exit value 2".
     */
    fun restoreAndFail() {
        restore()
        val seen = takeCaptures()
        if (seen.isEmpty()) return
        val first = seen.first()
        val failure = AssertionError(
            "uncaught exception on thread '${first.threadName}': ${first.throwable} — " +
                "on a device the app's crash handler would have killed the process " +
                "mid-dictation (#198)",
            first.throwable
        )
        seen.drop(1).forEach { failure.addSuppressed(it.throwable) }
        throw failure
    }

    /**
     * Runs [block] with [handler] in the default slot — the seam for a test
     * that must exercise the app's real crash-handler path. The guard is back
     * afterwards, whatever [block] does.
     */
    inline fun <T> withHandler(handler: Thread.UncaughtExceptionHandler?, block: () -> T): T {
        Thread.setDefaultUncaughtExceptionHandler(handler)
        try {
            return block()
        } finally {
            install()
        }
    }

    /** The collected throwables, oldest first; the collection and the report file are emptied. */
    @Synchronized
    fun takeCaptures(): List<Captured> {
        val seen = captured.toList()
        captured.clear()
        writeReport()
        return seen
    }

    /** Drops everything collected so far (a test that deliberately throws cleans up after itself). */
    @Synchronized
    fun clearCaptures() {
        captured.clear()
        writeReport()
    }

    @Synchronized
    private fun record(threadName: String, throwable: Throwable) {
        captured += Captured(threadName, throwable)
        writeReport()
    }

    /** Mirrors [captured] into the Gradle-side report file; empty once everything is claimed. */
    @Synchronized
    private fun writeReport() {
        val file = logFile ?: return
        file.parentFile?.mkdirs()
        file.writeText(
            buildString {
                captured.forEach { seen ->
                    appendLine("uncaught background exception on thread '${seen.threadName}' (#269)")
                    seen.throwable.stackTraceToString().lineSequence().forEach { appendLine("  $it") }
                    appendLine()
                }
            }
        )
    }
}
