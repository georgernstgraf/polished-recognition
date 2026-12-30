package com.georgernstgraf.polishedrecognition.analyzer.drift

import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProbeRedaction
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.RunResult
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Runner
import com.google.gson.JsonArray
import com.google.gson.JsonParser
import java.nio.file.Path

/** One open `STT drift ` issue as returned by `gh issue list --json`. */
data class DriftIssueInfo(
    val number: Int,
    val title: String,
    val body: String,
    val comments: List<String>
)

/**
 * #356/#363: the `gh` issue handling of the weekly drift run, ported from the
 * #356 plan (§4 C):
 *
 * - at most one open `STT drift ` issue; several open → the one with the
 *   highest bullet overlap (tie: lowest number), never a second issue;
 * - create with `--body-file -` and **no labels and no milestone**;
 * - comment only new bullets, via `--body-file -` in the same two-section
 *   shape;
 * - silence when the open issue already lists every changed cell;
 * - non-bullet text is ignored; bullet identity is the full rendered line;
 * - a `gh` failure is reported as an outcome, never thrown; never
 *   close/edit/label.
 */
class DriftIssue(
    private val runner: Runner,
    private val ghBinary: String = "gh",
    private val repoDir: Path
) {

    /** Applies the drift result to the issue tracker; returns the status action text. */
    fun handle(title: String, changed: List<Change>, body: String): String {
        val listed = runGh(
            listOf(
                "issue", "list", "--state", "open", "--limit", "100",
                "--json", "number,title,body,comments"
            ),
            null
        )
        if (listed.exit != 0) {
            return "gh failed: ${firstLine(listed)}"
        }
        val open = parseIssues(listed.stdout).filter { it.title.startsWith("STT drift ") }
        if (open.isEmpty()) {
            val created = runGh(listOf("issue", "create", "--title", title, "--body-file", "-"), body)
            if (created.exit != 0) return "gh failed: ${firstLine(created)}"
            val number = Regex("/issues/(\\d+)").find(created.stdout)?.groupValues?.get(1)
                ?: Regex("#(\\d+)").find(created.stdout)?.groupValues?.get(1)
            return if (number != null) "created issue #$number" else "created issue"
        }
        val newBullets = changed.map { DriftDiff.bulletLine(it) }
        val scored = open.map { issue ->
            val existing = existingBullets(issue)
            issue to newBullets.count { it in existing }
        }
        val chosen = scored
            .sortedWith(
                compareByDescending<Pair<DriftIssueInfo, Int>> { it.second }
                    .thenBy { it.first.number }
            )
            .first().first
        val existing = existingBullets(chosen)
        val newChanged = changed.filter { DriftDiff.bulletLine(it) !in existing }
        if (newChanged.isEmpty()) {
            return "silent (open issue #${chosen.number} already lists the change)"
        }
        val commentBody = DriftDiff.renderIssueBody(newChanged)
        val commented = runGh(
            listOf("issue", "comment", chosen.number.toString(), "--body-file", "-"),
            commentBody
        )
        if (commented.exit != 0) return "gh failed: ${firstLine(commented)}"
        return "commented new cells on #${chosen.number}"
    }

    private fun runGh(args: List<String>, stdin: String?): RunResult = try {
        runner.run(listOf(ghBinary) + args, stdin, repoDir, 60)
    } catch (e: Exception) {
        RunResult(-1, "", "${e.javaClass.simpleName}: ${e.message}")
    }

    private fun firstLine(result: RunResult): String {
        val text = result.stderr.ifBlank { result.stdout }.trim()
        val line = text.lineSequence().firstOrNull() ?: "exit ${result.exit}"
        return (ProbeRedaction.redact(line, 160) ?: "").trim()
    }

    private fun existingBullets(issue: DriftIssueInfo): Set<String> {
        val bullets = mutableSetOf<String>()
        bullets.addAll(bulletsOf(issue.body))
        for (comment in issue.comments) bullets.addAll(bulletsOf(comment))
        return bullets
    }

    /** Bullet lines only (non-bullet text ignored); identity = the full trimmed line. */
    private fun bulletsOf(text: String): List<String> =
        text.lines().map { it.trim() }.filter { it.startsWith("- ") }

    internal fun parseIssues(json: String): List<DriftIssueInfo> {
        val parsed = try {
            JsonParser().parse(json)
        } catch (_: Exception) {
            return emptyList()
        }
        if (parsed == null || !parsed.isJsonArray) return emptyList()
        val array: JsonArray = parsed.asJsonArray
        val issues = mutableListOf<DriftIssueInfo>()
        for (element in array) {
            if (element == null || !element.isJsonObject) continue
            val obj = element.asJsonObject
            val number = obj.get("number")?.let { if (it.isJsonPrimitive) it.asInt else null } ?: continue
            val title = obj.get("title")?.let { if (it.isJsonPrimitive) it.asString else "" } ?: ""
            val body = obj.get("body")?.let { if (it.isJsonNull) "" else if (it.isJsonPrimitive) it.asString else "" } ?: ""
            val comments = mutableListOf<String>()
            val commentsElement = obj.get("comments")
            if (commentsElement != null && commentsElement.isJsonArray) {
                for (comment in commentsElement.asJsonArray) {
                    if (comment == null || !comment.isJsonObject) continue
                    val bodyElement = comment.asJsonObject.get("body")
                    if (bodyElement != null && bodyElement.isJsonPrimitive) {
                        comments.add(bodyElement.asString)
                    }
                }
            }
            issues.add(DriftIssueInfo(number, title, body, comments))
        }
        return issues
    }
}
