package com.georgernstgraf.polishedrecognition.ui

import java.time.ZoneId
import java.util.Locale

/**
 * #375: the status block of an unfinished leftover — the pure part.
 *
 * The page no longer offers Retry STT / Share audio / Dismiss: it says "Not yet
 * healed", when the healer last tried and the short problem label. The block
 * replaces the buttons and the reason moved out of the when-line (which keeps
 * only seconds · fragment(s)) into this body.
 *
 * Pure JVM (no Android): the last-try stamp is [WorkbenchStamp.label] (the same
 * tiered stamp every when-line uses) and the body is a plain template
 * substitution, so the "not tried yet" switch is unit-testable without
 * Robolectric. The caller resolves the strings.
 */
object LeftoverStatus {

    /**
     * The tiered stamp of the healer's last try, or `null` when the session
     * was never tried (the caller then substitutes the "not tried yet" text).
     */
    fun lastTry(
        lastReplayAttemptAtMs: Long?,
        nowMs: Long,
        locale: Locale,
        zone: ZoneId = ZoneId.systemDefault()
    ): String? = WorkbenchStamp.label(lastReplayAttemptAtMs, nowMs, locale, zone)

    /**
     * The body text: [template] (`workbench_leftover_status_body` with its two
     * placeholders `%1$s` = last try, `%2$s` = problem) filled with [lastTry]
     * (or [notTried] before the first attempt) and [problem]. A literal
     * replacement, never `String.format`: the substituted texts may carry a
     * `%` and a locale-specific number format must not touch them.
     */
    fun body(template: String, lastTry: String?, notTried: String, problem: String): String =
        template
            .replace("%1\$s", lastTry ?: notTried)
            .replace("%2\$s", problem)
}
