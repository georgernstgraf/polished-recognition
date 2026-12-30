package com.georgernstgraf.polishedrecognition.analyzer.drift

import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.RunResult
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Runner
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Path

/**
 * #363: `gh` issue handling — create without labels/milestone, silence on
 * identical cells, comment only new bullets in the same two-section shape,
 * best-overlap choice among several open issues, gh failures never throw,
 * and no close/edit/label command ever.
 */
class DriftIssueTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class Call(val command: List<String>, val stdin: String?, val directory: Path?)

    private class FakeRunner : Runner {
        val calls = mutableListOf<Call>()
        var handler: (List<String>, String?) -> RunResult = { _, _ -> RunResult(0, "", "") }

        override fun run(
            command: List<String>,
            stdin: String?,
            directory: Path?,
            timeoutSeconds: Long
        ): RunResult {
            calls.add(Call(command, stdin, directory))
            return handler(command, stdin)
        }
    }

    private fun issue(number: Int, title: String, body: String, comments: List<String> = emptyList()): String {
        val commentsJson = comments.joinToString(",") { """{"body":${quote(it)}}""" }
        return """{"number":$number,"title":${quote(title)},"body":${quote(body)},"comments":[$commentsJson]}"""
    }

    private fun quote(text: String): String = com.google.gson.JsonPrimitive(text).toString()

    private fun change(
        provider: String = "groq",
        model: String = "m",
        axis: String = "baseline_verbose",
        old: FingerprintCell = FingerprintCell("200", "ok", "none", "text"),
        new: FingerprintCell = FingerprintCell("400", "http 400", "bad_request", "")
    ): Change = Change(FingerprintKey(provider, model, axis), old, new)

    private fun listResponse(vararg issues: String): String = "[${issues.joinToString(",")}]"

    @Test
    fun `creates a new issue with --body-file and no labels or milestone`() {
        val runner = FakeRunner()
        val changed = listOf(change())
        val body = DriftDiff.renderIssueBody(changed)
        val title = DriftDiff.issueTitle(java.time.LocalDate.parse("2026-12-28"), changed)
        runner.handler = { command, _ ->
            if (command.contains("create")) {
                RunResult(0, "https://github.com/georgernstgraf/polished-recognition/issues/123\n", "")
            } else {
                RunResult(0, listResponse(), "")
            }
        }
        val issue = DriftIssue(runner, "gh", tmp.root.toPath())
        val outcome = issue.handle(title, changed, body)

        assertThat(outcome).isEqualTo("created issue #123")
        assertThat(runner.calls).hasSize(2)
        assertThat(runner.calls[0].command).isEqualTo(
            listOf(
                "gh", "issue", "list", "--state", "open", "--limit", "100",
                "--json", "number,title,body,comments"
            )
        )
        val create = runner.calls[1]
        assertThat(create.command).isEqualTo(
            listOf(
                "gh", "issue", "create", "--title", "STT drift 2026-12-28 (app-relevant)",
                "--body-file", "-"
            )
        )
        assertThat(create.stdin).isEqualTo(body)
        assertThat(create.directory).isEqualTo(tmp.root.toPath())
        for (call in runner.calls) {
            assertThat(call.command).doesNotContain("--label")
            assertThat(call.command).doesNotContain("--milestone")
        }
    }

    @Test
    fun `non-drift open issues are ignored and never chosen`() {
        val runner = FakeRunner()
        val changed = listOf(change())
        runner.handler = { command, _ ->
            if (command.contains("create")) RunResult(0, ".../issues/9\n", "")
            else RunResult(0, listResponse(issue(5, "Something else", "- a bullet")), "")
        }
        val outcome = DriftIssue(runner, "gh", tmp.root.toPath())
            .handle("STT drift 2026-12-28 (app-relevant)", changed, DriftDiff.renderIssueBody(changed))
        assertThat(outcome).isEqualTo("created issue #9")
        assertThat(runner.calls.map { it.command[2] }).containsExactly("list", "create")
    }

    @Test
    fun `identical cells stay silent - non-bullet text does not count`() {
        val runner = FakeRunner()
        val changed = listOf(change())
        val body = DriftDiff.renderIssueBody(changed)
        val existing = "## Confirmed STT provider changes\n\nsome note text\n\n" + body
        runner.handler = { _, _ ->
            RunResult(0, listResponse(issue(7, "STT drift 2026-12-21 (app-relevant)", existing)), "")
        }
        val outcome = DriftIssue(runner, "gh", tmp.root.toPath())
            .handle("STT drift 2026-12-28 (app-relevant)", changed, body)
        assertThat(outcome).isEqualTo("silent (open issue #7 already lists the change)")
        assertThat(runner.calls).hasSize(1)
    }

    @Test
    fun `bullets in comments count as existing cells`() {
        val runner = FakeRunner()
        val changed = listOf(change())
        val body = DriftDiff.renderIssueBody(changed)
        runner.handler = { _, _ ->
            RunResult(
                0,
                listResponse(issue(7, "STT drift 2026-12-21 (app-relevant)", "## heading", listOf(body))),
                ""
            )
        }
        val outcome = DriftIssue(runner, "gh", tmp.root.toPath())
            .handle("STT drift 2026-12-28 (app-relevant)", changed, body)
        assertThat(outcome).isEqualTo("silent (open issue #7 already lists the change)")
        assertThat(runner.calls).hasSize(1)
    }

    @Test
    fun `comments only the new bullets in the two-section shape`() {
        val runner = FakeRunner()
        val oldChange = change()
        val newChange = change(axis = "format_ogg", old = FingerprintCell("200", "ok", "none", "text"),
            new = FingerprintCell("400", "http 400", "bad_request", ""))
        val combined = listOf(oldChange, newChange)
        val fullBody = DriftDiff.renderIssueBody(combined)
        val existingBody = DriftDiff.renderIssueBody(listOf(oldChange))
        runner.handler = { command, _ ->
            if (command.contains("comment")) RunResult(0, "ok\n", "")
            else RunResult(0, listResponse(issue(7, "STT drift 2026-12-21 (app-relevant)", existingBody)), "")
        }
        val outcome = DriftIssue(runner, "gh", tmp.root.toPath())
            .handle("STT drift 2026-12-28 (app-relevant)", combined, fullBody)

        assertThat(outcome).isEqualTo("commented new cells on #7")
        assertThat(runner.calls).hasSize(2)
        val comment = runner.calls[1]
        assertThat(comment.command).isEqualTo(
            listOf("gh", "issue", "comment", "7", "--body-file", "-")
        )
        assertThat(comment.stdin).isEqualTo(
            "## Confirmed STT provider changes\n" +
                "\n" +
                "### App-relevant\n" +
                "- `groq` / `m` / `format_ogg`: httpStatus `200` -> `400`; " +
                "classification `ok` -> `http 400`; errorClass `none` -> `bad_request`; " +
                "responseFields `text` -> ``\n"
        )
    }

    @Test
    fun `a re-changed value makes a new bullet and therefore a comment`() {
        val oldChange = change()
        val newChange = change(
            old = FingerprintCell("200", "ok", "none", "text"),
            new = FingerprintCell("422", "http 422", "bad_request", "")
        )
        val runner = FakeRunner()
        val existingBody = DriftDiff.renderIssueBody(listOf(oldChange))
        runner.handler = { command, _ ->
            if (command.contains("comment")) RunResult(0, "", "")
            else RunResult(0, listResponse(issue(7, "STT drift 2026-12-21 (app-relevant)", existingBody)), "")
        }
        val outcome = DriftIssue(runner, "gh", tmp.root.toPath())
            .handle(
                "STT drift 2026-12-28 (app-relevant)", listOf(newChange),
                DriftDiff.renderIssueBody(listOf(newChange))
            )
        assertThat(outcome).isEqualTo("commented new cells on #7")
        assertThat(runner.calls[1].stdin).contains("httpStatus `200` -> `422`")
    }

    @Test
    fun `several open issues choose the highest overlap with the lowest number as tie break`() {
        val c1 = change(axis = "format_ogg")
        val c2 = change(axis = "param_prompt")
        val c3 = change(axis = "baseline_verbose")
        // overlap 2 (#12: c1, c2) vs overlap 1 (#4: c3) -> #12 gets the comment with only c3
        val runner = FakeRunner()
        runner.handler = { command, _ ->
            if (command.contains("comment")) RunResult(0, "", "")
            else RunResult(
                0,
                listResponse(
                    issue(12, "STT drift 2026-12-21 (app-relevant)", DriftDiff.renderIssueBody(listOf(c1, c2))),
                    issue(4, "STT drift 2026-12-14 (app-relevant)", DriftDiff.renderIssueBody(listOf(c3)))
                ),
                ""
            )
        }
        val changed = listOf(c1, c2, c3)
        val outcome = DriftIssue(runner, "gh", tmp.root.toPath())
            .handle("STT drift 2026-12-28 (app-relevant)", changed, DriftDiff.renderIssueBody(changed))
        assertThat(outcome).isEqualTo("commented new cells on #12")
        assertThat(runner.calls[1].command).isEqualTo(
            listOf("gh", "issue", "comment", "12", "--body-file", "-")
        )
        assertThat(runner.calls[1].stdin).doesNotContain("param_prompt")
        assertThat(runner.calls[1].stdin).contains("`groq` / `m` / `baseline_verbose`")

        // tie on overlap (0 both): the lowest number wins
        val tieRunner = FakeRunner()
        tieRunner.handler = { command, _ ->
            if (command.contains("comment")) RunResult(0, "", "")
            else RunResult(
                0,
                listResponse(
                    issue(12, "STT drift 2026-12-21 (observation)", DriftDiff.renderIssueBody(listOf(c2))),
                    issue(4, "STT drift 2026-12-07 (observation)", DriftDiff.renderIssueBody(listOf(c2)))
                ),
                ""
            )
        }
        DriftIssue(tieRunner, "gh", tmp.root.toPath())
            .handle("STT drift 2026-12-28 (app-relevant)", listOf(c1), DriftDiff.renderIssueBody(listOf(c1)))
        assertThat(tieRunner.calls[1].command).isEqualTo(
            listOf("gh", "issue", "comment", "4", "--body-file", "-")
        )
    }

    @Test
    fun `a single open issue with no overlap still receives a comment - never a second issue`() {
        val runner = FakeRunner()
        val changed = listOf(change())
        runner.handler = { command, _ ->
            if (command.contains("comment")) RunResult(0, "", "")
            else RunResult(0, listResponse(issue(9, "STT drift 2026-12-21 (observation)", "")), "")
        }
        val outcome = DriftIssue(runner, "gh", tmp.root.toPath())
            .handle("STT drift 2026-12-28 (app-relevant)", changed, DriftDiff.renderIssueBody(changed))
        assertThat(outcome).isEqualTo("commented new cells on #9")
        assertThat(runner.calls.map { it.command[2] }).containsExactly("list", "comment")
    }

    @Test
    fun `gh failures are reported and never throw`() {
        val runner = FakeRunner()
        runner.handler = { _, _ -> RunResult(1, "", "auth required: run gh auth login") }
        val outcome = DriftIssue(runner, "gh", tmp.root.toPath())
            .handle("STT drift 2026-12-28 (app-relevant)", listOf(change()), "body")
        assertThat(outcome).isEqualTo("gh failed: auth required: run gh auth login")
        assertThat(runner.calls).hasSize(1)

        val createFail = FakeRunner()
        val changed = listOf(change())
        createFail.handler = { command, _ ->
            if (command.contains("create")) RunResult(1, "", "boom\nsecond line")
            else RunResult(0, listResponse(), "")
        }
        assertThat(
            DriftIssue(createFail, "gh", tmp.root.toPath()).handle(
                "t", changed, DriftDiff.renderIssueBody(changed)
            )
        ).isEqualTo("gh failed: boom")

        val commentFail = FakeRunner()
        commentFail.handler = { command, _ ->
            if (command.contains("comment")) RunResult(1, "", "comment denied")
            else RunResult(0, listResponse(issue(3, "STT drift x", "")), "")
        }
        assertThat(
            DriftIssue(commentFail, "gh", tmp.root.toPath()).handle(
                "t", changed, DriftDiff.renderIssueBody(changed)
            )
        ).isEqualTo("gh failed: comment denied")

        val throwing = object : Runner {
            override fun run(
                command: List<String>,
                stdin: String?,
                directory: Path?,
                timeoutSeconds: Long
            ): RunResult = throw IllegalStateException("gh not found")
        }
        assertThat(
            DriftIssue(throwing, "gh", tmp.root.toPath()).handle("t", changed, "b")
        ).contains("gh failed:")
    }

    @Test
    fun `never issues a close, edit or label command`() {
        val runner = FakeRunner()
        val changed = listOf(change())
        runner.handler = { command, _ ->
            if (command.contains("create")) RunResult(0, ".../issues/1", "")
            else RunResult(0, listResponse(), "")
        }
        DriftIssue(runner, "gh", tmp.root.toPath())
            .handle("t", changed, DriftDiff.renderIssueBody(changed))
        for (call in runner.calls) {
            val joined = call.command.joinToString(" ")
            assertThat(joined).doesNotContain("close")
            assertThat(joined).doesNotContain("edit")
            assertThat(joined).doesNotContain("label")
            assertThat(joined).doesNotContain("milestone")
        }
    }
}
