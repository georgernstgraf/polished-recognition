package com.georgernstgraf.polishedrecognition.ui.contrast

import com.google.common.truth.Truth.assertWithMessage

/**
 * #161 wave 1B, amended by #314: the MECHANIC gate, shared by the light and
 * the night audit test.
 *
 * #314 owner decision 1: readability is inherited from the system theme, not
 * guaranteed. The WCAG ratio (4.5/3.0) is measured and printed for the owner
 * checklist but is NO LONGER a gate on either theme family. What stays asserted,
 * on both themes:
 *  - every text view is measured (the walk matched);
 *  - no text is invisible (alpha > 0x20, the #160 class);
 *  - an unresolved background is only excused on a platform Button;
 *  - the app theme has no structural violation.
 *
 * [ContrastAudit] only measures; every assertion lives here so the two audit
 * tests cannot drift apart.
 */
object ContrastGate {

    /** Every screen that shows text must have produced at least one measured row. */
    fun assertWalkMatched(results: List<ContrastAudit.AuditResult>) {
        results.filter { it.expectsText }.forEach { result ->
            assertWithMessage(
                "${result.screen} [${result.mode}/${result.theme}] produced no measured text view"
            ).that(result.textViews).isGreaterThan(0)
        }
    }

    /**
     * No text may be effectively invisible (#160) — the one gate the OEM runs keep.
     *
     * The message carries the whole row, not just the failing alpha: #160 was a resource id
     * read as ARGB, so the foreground hex (whose alpha byte is the resource id's high byte),
     * the background it was painted on and the resulting ratio are what make the failure
     * diagnosable from the log alone.
     */
    fun assertNoInvisibleText(results: List<ContrastAudit.AuditResult>) {
        results.flatMap { it.rows }.forEach { row ->
            assertWithMessage(
                "${row.screen} [${row.mode}/${row.theme}] ${row.viewId} '${row.text}' " +
                    "fg=${Contrast.hex(row.fg)} bg=${Contrast.hex(row.bg)} " +
                    "ratio=${Contrast.formatRatio(row.ratio)} " +
                    "< ${Contrast.formatThreshold(row.threshold)} " +
                    "(alpha=${Contrast.alpha(row.fg)} of 255)"
            ).that(Contrast.alpha(row.fg)).isGreaterThan(0x20)
        }
    }

    /**
     * UNMEASURED is reserved for the platform `Button` fill the host cannot resolve — the
     * 9-patch/ripple chain whose theme reference Robolectric substitutes with opaque white.
     * The host limitation is covered by the pixel test #162; here it may only ever excuse a
     * Button. Every other view with an unresolvable background is a
     * [ContrastAudit.Violation.KIND_UNRESOLVED_BACKGROUND] failure, in BOTH theme families.
     */
    fun assertUnmeasuredOnlyButtons(results: List<ContrastAudit.AuditResult>) {
        val rows = results.flatMap { it.rows }

        rows.filter { it.unmeasured }.forEach { row ->
            assertWithMessage(
                "${row.screen} [${row.mode}/${row.theme}] ${row.viewId} is UNMEASURED but is a " +
                    "${row.viewClass} — only android.widget.Button may be UNMEASURED"
            ).that(isButton(row.viewClass)).isTrue()
        }

        // The same rule from the other side: an unresolved background on a non-Button is a
        // violation even in the report-only OEM runs.
        val structural = results.flatMap { it.violations }
            .filter { it.kind == ContrastAudit.Violation.KIND_UNRESOLVED_BACKGROUND }
        assertWithMessage(
            "unresolvable background on a non-Button view (${structural.size}):\n" +
                format(structural)
        ).that(structural).isEmpty()
    }

    /**
     * The app-theme structural gate (#314): no unresolved background and (checked
     * separately) no invisible text. The WCAG ratio is informational only.
     */
    fun assertAppThemeGate(results: List<ContrastAudit.AuditResult>) {
        val violations = results.filter { it.theme == ContrastMatrix.THEME_APP }
            .flatMap { it.violations }
        assertWithMessage(
            "app-theme structural gate: ${violations.size} violation(s)\n" + format(violations)
        ).that(violations).isEmpty()
    }

    /** The OEM runs: no ratio gate — the numbers are printed for triage, not asserted. */
    fun assertOemRunsAreMeasured(results: List<ContrastAudit.AuditResult>) {
        val oem = results.filter { it.theme == ContrastMatrix.THEME_OEM }
        assertWithMessage("the OEM matrix must be measured").that(oem).isNotEmpty()
    }

    /** One line per violation, worst first — the message body of a failing gate. */
    fun format(violations: List<ContrastAudit.Violation>): String =
        violations.sortedBy { it.ratio }.joinToString("\n") {
            "  ${it.screen} [${it.mode}/${it.theme}] ${it.viewId} '${it.textSnippet}' " +
                "fg=${it.fgHex} bg=${it.bgHex} ratio=${Contrast.formatRatio(it.ratio)} " +
                "< ${Contrast.formatThreshold(it.threshold)} (${it.kind})"
        }

    /** The lines the audit tests print — shared so the two reports stay identical. */
    fun report(results: List<ContrastAudit.AuditResult>) {
        results.forEach { result ->
            val below = result.rows.count { !it.passes && it.gated }
            println(
                "contrast ${result.mode}/${result.theme} ${result.screen}: " +
                    "${result.textViews} text views, $below below old WCAG floor (info), " +
                    "${result.violations.size} structural, " +
                    "${result.rows.count { it.unmeasured }} unmeasured" +
                    (result.note?.let { " ($it)" } ?: "")
            )
        }
        results.flatMap { it.rows }.filter { !it.passes && it.gated }.sortedBy { it.ratio }
            .forEach { row ->
                println(
                    "contrast FAIL ${row.mode}/${row.theme} ${row.screen} ${row.viewId} " +
                        "'${row.text}' fg=${Contrast.hex(row.fg)} bg=${Contrast.hex(row.bg)} " +
                        "ratio=${Contrast.formatRatio(row.ratio)} " +
                        "< ${Contrast.formatThreshold(row.threshold)}"
                )
            }
    }

    private fun isButton(className: String): Boolean = try {
        android.widget.Button::class.java.isAssignableFrom(Class.forName(className))
    } catch (_: ClassNotFoundException) {
        false
    }
}
