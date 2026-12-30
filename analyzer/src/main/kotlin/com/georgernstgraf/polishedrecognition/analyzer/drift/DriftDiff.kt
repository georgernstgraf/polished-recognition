package com.georgernstgraf.polishedrecognition.analyzer.drift

import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Labels
import java.time.LocalDate

/** One confirmed (or transient) changed cell with its baseline and fresh tuples. */
data class Change(
    val key: FingerprintKey,
    val old: FingerprintCell,
    val new: FingerprintCell
)

/** Result of [DriftDiff.diff]: exit code 0/1/2, changed/transient cells and an infra reason. */
data class DiffResult(
    val code: Int,
    val changed: List<Change>,
    val transient: List<Change>,
    val infra: String?
)

/**
 * #356/#363: the drift diff and confirmation rules of the #347 harness
 * (`diff_fingerprints` and `render_issue_body`), ported 1:1.
 */
object DriftDiff {

    fun isUnmeasuredCell(cell: FingerprintCell): Boolean =
        cell.classification.startsWith("not measured")

    fun isNetworkErrorCell(cell: FingerprintCell): Boolean =
        cell.classification == "network error" ||
            cell.classification == "not checked (network)" ||
            cell.errorClass == "network" ||
            cell.errorClass == "timeout" ||
            cell.status == "" ||
            cell.status == "None" ||
            cell.status == "null"

    fun isCredentialFailureCell(cell: FingerprintCell): Boolean {
        if (cell.classification == Labels.NOT_MEASURED_NO_KEY) return true
        if (cell.status == "401" || cell.status == "403") return true
        if (cell.classification == "unclear (auth/base)" ||
            cell.classification == "not checked (http 401)"
        ) {
            return true
        }
        if (cell.classification.startsWith("not checked (http 401)")) return true
        if (cell.errorClass == "auth") return true
        return false
    }

    /** Providers with at least one successful baseline cell (ok/exists/HTTP 200). */
    fun workingProviders(baseline: Map<FingerprintKey, FingerprintCell>): Set<String> =
        baseline.entries
            .filter { (_, cell) ->
                cell.classification == Labels.OK ||
                    cell.classification == Labels.EXISTS ||
                    cell.status == "200"
            }
            .map { it.key.provider }
            .toSet()

    /**
     * Port of `diff_fingerprints`: compare, confirm each differing cell once.
     * Exit 0 no change, 1 confirmed change, 2 infrastructure problem.
     */
    fun diff(
        baseline: Map<FingerprintKey, FingerprintCell>,
        fresh: Map<FingerprintKey, FingerprintCell>,
        remeasure: (FingerprintKey) -> FingerprintCell,
        workingProviders: Set<String>? = null
    ): DiffResult {
        val working = workingProviders ?: workingProviders(baseline)
        val keys = baseline.keys.sorted()
        for (key in keys) {
            if (key !in fresh) {
                return DiffResult(2, emptyList(), emptyList(), "no fresh measurement for ${key.joined()}")
            }
        }
        for (key in keys) {
            val cell = fresh.getValue(key)
            if (key.provider in working && isCredentialFailureCell(cell)) {
                return DiffResult(
                    2, emptyList(), emptyList(),
                    "credential failure on previously working endpoint ${key.provider}"
                )
            }
        }
        for (key in keys) {
            val cell = fresh.getValue(key)
            if (isUnmeasuredCell(cell)) {
                return DiffResult(
                    2, emptyList(), emptyList(),
                    "not measured cell ${key.joined()}: ${cell.classification}"
                )
            }
            if (isNetworkErrorCell(cell)) {
                return DiffResult(
                    2, emptyList(), emptyList(),
                    "network error for cell ${key.joined()}: ${cell.classification}"
                )
            }
        }
        val changed = mutableListOf<Change>()
        val transient = mutableListOf<Change>()
        for (key in keys) {
            val old = baseline.getValue(key)
            val new = fresh.getValue(key)
            if (old == new) continue
            val again = remeasure(key)
            if (key.provider in working && isCredentialFailureCell(again)) {
                return DiffResult(
                    2, emptyList(), emptyList(),
                    "credential failure on previously working endpoint ${key.provider}"
                )
            }
            if (isUnmeasuredCell(again)) {
                return DiffResult(
                    2, emptyList(), emptyList(),
                    "not measured cell ${key.joined()}: ${again.classification}"
                )
            }
            if (isNetworkErrorCell(again)) {
                return DiffResult(
                    2, emptyList(), emptyList(),
                    "network error for cell ${key.joined()}: ${again.classification}"
                )
            }
            when {
                again == new -> changed.add(Change(key, old, new))
                again == old -> transient.add(Change(key, old, new))
                else -> return DiffResult(
                    2, emptyList(), emptyList(),
                    "unstable re-measurement for ${key.joined()}"
                )
            }
        }
        return if (changed.isNotEmpty()) DiffResult(1, changed, transient, null)
        else DiffResult(0, emptyList(), transient, null)
    }

    /** The frozen bullet line of one confirmed change (identity of a drift cell in an issue). */
    fun bulletLine(change: Change): String {
        val key = change.key
        val old = change.old
        val new = change.new
        return "- `" + key.provider + "` / `" + key.model + "` / `" + key.axis + "`: " +
            "httpStatus `" + old.status + "` -> `" + new.status + "`; " +
            "classification `" + old.classification + "` -> `" + new.classification + "`; " +
            "errorClass `" + old.errorClass + "` -> `" + new.errorClass + "`; " +
            "responseFields `" + old.responseFields + "` -> `" + new.responseFields + "`"
    }

    /** Port of `render_issue_body`: byte-identical Markdown body, no date. */
    fun renderIssueBody(changed: List<Change>): String {
        val appLines = mutableListOf<String>()
        val observationLines = mutableListOf<String>()
        for (change in changed.sortedBy { it.key }) {
            val line = bulletLine(change)
            if (Fingerprint.isAppRelevant(change.key.axis)) appLines.add(line)
            else observationLines.add(line)
        }
        val lines = mutableListOf("## Confirmed STT provider changes", "")
        if (appLines.isNotEmpty()) {
            lines.add("### App-relevant")
            lines.addAll(appLines)
            lines.add("")
        }
        if (observationLines.isNotEmpty()) {
            lines.add("### Observation")
            lines.addAll(observationLines)
            lines.add("")
        }
        return lines.joinToString("\n").trimEnd('\n') + "\n"
    }

    /** `STT drift <YYYY-MM-DD> (app-relevant|observation)` — app iff any app bullet. */
    fun issueTitle(date: LocalDate, changed: List<Change>): String {
        val app = changed.any { Fingerprint.isAppRelevant(it.key.axis) }
        return "STT drift $date (${if (app) "app-relevant" else "observation"})"
    }
}
