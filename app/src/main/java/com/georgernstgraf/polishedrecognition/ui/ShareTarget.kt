package com.georgernstgraf.polishedrecognition.ui

import android.content.ComponentName
import android.content.Intent

/**
 * #263 (share wave): the remembered share target as a FULL component.
 *
 * The chooser callback hands us a [ComponentName] (package + entry). Storing
 * only its package — as the icon path does — would make a later send to that
 * app an implicit `ACTION_SEND`: Android then has to guess the entry and
 * shows a second chooser for apps with several candidates. This object is the
 * seam for the direct send of #264:
 *
 * - [directIntent] addresses the remembered component explicitly (no
 *   package-visibility queries needed, no chooser),
 * - [fallbackIntent] keeps working for a legacy stored value that only knows
 *   the package,
 * - [parse] reads the persisted [ComponentName.flattenToString] form and
 *   answers `null` for empty or broken values — the caller falls back instead
 *   of crashing on a stale/corrupt preference.
 *
 * Deliberately pure: no startActivity, no Activity, no navigation context —
 * starting the intent is #264's job, which keeps this testable on the JVM.
 *
 * #271: every builder carries the **subject** as well — the dictation's
 * summary, which target apps like the GitHub app read as the issue TITLE
 * while `EXTRA_TEXT` becomes the body. One builder for the chooser and the
 * direct send alike ([send]), so a subject can never land on one path only.
 */
object ShareTarget {

    /**
     * The one `ACTION_SEND` payload all share paths send — [text] as
     * `EXTRA_TEXT` and, when there is one, [subject] as `EXTRA_SUBJECT`.
     *
     * The chooser path (`shareVisibleText`) and the direct path both come
     * through here, so their payloads cannot drift apart (#271, risk R5).
     */
    fun send(text: String, subject: String?): Intent = plainTextSend(text, subject)

    /**
     * An `ACTION_SEND` of [text] addressed DIRECTLY to [component] — the
     * explicit target the user picked, without a chooser in between.
     */
    fun directIntent(component: ComponentName, text: String, subject: String?): Intent =
        plainTextSend(text, subject).setComponent(component)

    /**
     * The same `ACTION_SEND` by PACKAGE only — the ladder for a stored value
     * from before #263 (or one whose component does not parse). Package
     * visibility is not needed for this either; the platform resolves the
     * app's own SEND activity.
     */
    fun fallbackIntent(pkg: String, text: String, subject: String?): Intent =
        plainTextSend(text, subject).setPackage(pkg)

    /**
     * Reads the persisted form ([ComponentName.flattenToString]) back.
     * `null` for an absent, blank, unparseable or incomplete value — never a
     * half-filled component.
     */
    fun parse(stored: String?): ComponentName? {
        val raw = stored?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val component = runCatching { ComponentName.unflattenFromString(raw) }.getOrNull()
            ?: return null
        if (component.packageName.isEmpty() || component.className.isEmpty()) return null
        return component
    }

    /**
     * The one payload all share buttons send: the visible text, plain, plus —
     * #271 — the dictation's summary as `EXTRA_SUBJECT`. A blank or absent
     * subject adds NO extra at all (an empty title is worse than none: some
     * receivers would show an empty line instead of falling back to the text).
     */
    private fun plainTextSend(text: String, subject: String?): Intent =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            subject?.trim()?.takeIf { it.isNotEmpty() }?.let {
                putExtra(Intent.EXTRA_SUBJECT, it)
            }
        }
}
