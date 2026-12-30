package com.georgernstgraf.polishedrecognition.analyzer.drift

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProbeHttp
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProviderEndpoints
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.RunResult
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Runner
import com.google.common.truth.Truth.assertThat
import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate

/**
 * #363: the `analyzer drift` command — weekday gate first (before any
 * network/auth/gh), dirty-clone gate, fresh work dir deleted in `finally`,
 * the always-exit-0 contract (skip, no change, confirmed change with gh
 * failure, unexpected exception), the gh issue path and the CLI dispatch.
 */
class DriftCommandTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class ScriptedRunner : Runner {
        val calls = mutableListOf<Triple<List<String>, String?, Path?>>()
        var handler: (List<String>) -> RunResult = { RunResult(0, "", "") }

        override fun run(
            command: List<String>,
            stdin: String?,
            directory: Path?,
            timeoutSeconds: Long
        ): RunResult {
            calls.add(Triple(command, stdin, directory))
            return handler(command)
        }
    }

    private inner class Harness {
        val base: Path = tmp.newFolder().toPath()
        val repo: Path = tmp.newFolder().toPath()
        val lines = mutableListOf<String>()
        val runner = ScriptedRunner()
        var http: ProbeHttp = ProbeHttp(OkHttpClient())
        var endpoints: ProviderEndpoints = ProviderEndpoints()
        var today: LocalDate = LocalDate.parse("2026-12-28")

        fun run(vararg args: String) {
            val all = mutableListOf("--repo", repo.toString())
            all.addAll(args)
            val seams = DriftCommand.Seams(
                runner = runner,
                http = http,
                endpoints = endpoints,
                today = { today },
                workBase = { base },
                print = { lines.add(it) }
            )
            DriftCommand.run(Args(all), seams)
        }

        fun tempWorkDirs(): List<Path> = Files.list(base).use { stream ->
            stream.filter { it.fileName.toString().startsWith("stt-drift-") }.toList()
        }
    }

    private fun baselineText(vararg keys: FingerprintKey): String {
        val rows = keys.associateWith { FingerprintCell("200", "ok", "none", "text") }
        return Fingerprint.render(rows)
    }

    private fun writeAuth(): Path {
        val file = tmp.root.toPath().resolve("auth-${System.nanoTime()}.json")
        Files.writeString(file, "{\"groq\":{\"key\":\"gsk_testkey12345678\"}}")
        return file
    }

    @Test
    fun `weekday gate runs first, before git, auth, network or gh`() {
        val h = Harness()
        h.runner.handler = { throw AssertionError("git/gh must not run on a weekday skip") }
        h.run("--today", "2026-12-29")
        assertThat(h.lines).containsExactly(
            "drift: skipped (not the selected weekday Mon)"
        )
        assertThat(h.runner.calls).isEmpty()
        assertThat(h.tempWorkDirs()).isEmpty()
    }

    @Test
    fun `matching weekday passes the gate and an invalid weekday is reported`() {
        val h = Harness()
        h.run("--weekday", "xyz")
        assertThat(h.lines).containsExactly("drift: error: invalid --weekday xyz")
        assertThat(h.runner.calls).isEmpty()

        val h2 = Harness()
        val missing = h2.base.resolveSibling("no-such-baseline.tsv")
        h2.run("--weekday", "Monday", "--baseline", missing.toString())
        assertThat(h2.lines.last()).isEqualTo("drift: error: missing baseline file $missing")
    }

    @Test
    fun `dirty clone is skipped after the weekday gate without touching auth or gh`() {
        val h = Harness()
        h.runner.handler = { command ->
            if (command.contains("status")) RunResult(0, "?? .drift-dirty-probe\n", "")
            else RunResult(0, "", "")
        }
        h.run("--today", "2026-12-28", "--weekday", "mon")
        assertThat(h.lines).containsExactly("drift: skipped (clone not clean)")
        assertThat(h.runner.calls).hasSize(1)
        assertThat(h.runner.calls[0].first).isEqualTo(
            listOf("git", "-C", h.repo.toString(), "status", "--porcelain")
        )
        assertThat(h.tempWorkDirs()).isEmpty()
    }

    @Test
    fun `unpushed commits skip the run as dirty`() {
        val h = Harness()
        h.runner.handler = { command ->
            if (command.contains("rev-list")) RunResult(0, "abc1234\n", "")
            else RunResult(0, "", "")
        }
        h.run("--today", "2026-12-28")
        assertThat(h.lines).containsExactly("drift: skipped (clone not clean)")
        assertThat(h.runner.calls).hasSize(2)
        assertThat(h.runner.calls[1].first).isEqualTo(
            listOf("git", "-C", h.repo.toString(), "rev-list", "origin/main..HEAD")
        )
    }

    @Test
    fun `a failed git call skips safely`() {
        val h = Harness()
        h.runner.handler = { RunResult(128, "", "not a git repository") }
        h.run("--today", "2026-12-28")
        assertThat(h.lines).containsExactly("drift: skipped (clone not clean)")
    }

    @Test
    fun `the fresh work dir is deleted in finally and only the optional log stays outside the repo`() {
        val h = Harness()
        val missing = tmp.root.toPath().resolve("missing-baseline.tsv")
        h.run("--today", "2026-12-28", "--baseline", missing.toString())
        assertThat(h.lines).containsExactly("drift: error: missing baseline file $missing")
        assertThat(h.tempWorkDirs()).isEmpty()
        assertThat(Files.exists(h.base.resolve("stt-drift.log"))).isTrue()
    }

    @Test
    fun `missing credentials file and empty scope are reported with exit 0`() {
        val h = Harness()
        val baseline = tmp.newFile("baseline.tsv").toPath()
        Files.writeString(
            baseline,
            Fingerprint.render(
                mapOf(
                    FingerprintKey("groq", "m", "baseline_verbose") to
                        FingerprintCell("200", "ok", "none", "text")
                )
            )
        )
        val noAuth = tmp.root.toPath().resolve("no-auth.json")
        h.run(
            "--today", "2026-12-28",
            "--baseline", baseline.toString(),
            "--auth-file", noAuth.toString()
        )
        assertThat(h.lines.last()).contains("missing credentials file $noAuth")
        assertThat(h.tempWorkDirs()).isEmpty()

        val h2 = Harness()
        h2.run(
            "--today", "2026-12-28",
            "--baseline", baseline.toString(),
            "--auth-file", writeAuth().toString(),
            "--endpoint", "no-such-provider"
        )
        assertThat(h2.lines.last())
            .isEqualTo("drift: error: empty scope: no baseline cell matches the filter")
        assertThat(h2.tempWorkDirs()).isEmpty()
    }

    @Test
    fun `invalid budget and timeout values are reported`() {
        val h = Harness()
        h.run("--today", "2026-12-28", "--budget-usd", "nope")
        assertThat(h.lines.last()).isEqualTo("drift: error: invalid --budget-usd nope")

        val h2 = Harness()
        h2.run("--today", "2026-12-28", "--timeout", "later")
        assertThat(h2.lines.last()).isEqualTo("drift: error: invalid --timeout later")
    }

    @Test
    fun `an unexpected exception still returns normally with an error status line`() {
        val h = Harness()
        h.runner.handler = { throw RuntimeException("git exploded") }
        h.run("--today", "2026-12-28")
        assertThat(h.lines).containsExactly("drift: error: git exploded")
    }

    @Test
    fun `defaults match the settled owner decisions`() {
        assertThat(DriftCommand.DEFAULT_BUDGET_USD).isEqualTo(5.0)
        assertThat(DriftCommand.DEFAULT_ENDPOINTS).isEqualTo("openrouter,groq,opencode")
        assertThat(DriftCommand.DEFAULT_WEEKDAY).isEqualTo("mon")
    }

    @Test
    fun `no change path measures, compares and never calls gh`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.requestBody.readBytes()
            val bytes = "{\"text\":\"hi\"}".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val h = Harness()
            val baseline = tmp.newFile("baseline-ok.tsv").toPath()
            Files.writeString(
                baseline,
                baselineText(FingerprintKey("groq", "m", "baseline_verbose"))
            )
            h.endpoints = ProviderEndpoints(
                mapOf("groq" to "http://127.0.0.1:${server.address.port}/groq/v1")
            )
            h.run(
                "--today", "2026-12-28",
                "--baseline", baseline.toString(),
                "--auth-file", writeAuth().toString()
            )
            assertThat(h.lines).containsExactly(
                "drift: no change (1 cells compared, 0 transient)"
            )
            assertThat(h.runner.calls.none { it.first.firstOrNull() == "gh" }).isTrue()
            assertThat(h.tempWorkDirs()).isEmpty()
            // nothing written into the repo clone
            assertThat(Files.list(h.repo).use { it.toList() }).isEmpty()
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `confirmed change creates one issue with the frozen title and body`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.requestBody.readBytes()
            val bytes = "{\"text\":\"hi\"}".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val h = Harness()
            val changedKey = FingerprintKey("groq", "m", "baseline_verbose")
            val baseline = tmp.newFile("baseline-change.tsv").toPath()
            Files.writeString(
                baseline,
                Fingerprint.render(
                    mapOf(changedKey to FingerprintCell("400", "http 400", "bad_request", ""))
                )
            )
            h.endpoints = ProviderEndpoints(
                mapOf("groq" to "http://127.0.0.1:${server.address.port}/groq/v1")
            )
            val ghCalls = mutableListOf<List<String>>()
            h.runner.handler = { command ->
                if (command.firstOrNull() == "gh") {
                    ghCalls.add(command)
                    if (command.contains("create")) RunResult(0, "https://github.com/x/y/issues/42\n", "")
                    else RunResult(0, "[]", "")
                } else {
                    RunResult(0, "", "")
                }
            }
            h.run(
                "--today", "2026-12-28",
                "--baseline", baseline.toString(),
                "--auth-file", writeAuth().toString()
            )
            assertThat(h.lines).containsExactly(
                "drift: confirmed change (1 cells, 0 transient) — created issue #42"
            )
            assertThat(ghCalls).hasSize(2)
            val create = ghCalls[1]
            assertThat(create).isEqualTo(
                listOf(
                    "gh", "issue", "create",
                    "--title", "STT drift 2026-12-28 (app-relevant)",
                    "--body-file", "-"
                )
            )
            assertThat(create.none { it == "--label" || it == "--milestone" }).isTrue()
            val stdin = h.runner.calls.first { it.first == create }.second
            assertThat(stdin).isEqualTo(
                "## Confirmed STT provider changes\n" +
                    "\n" +
                    "### App-relevant\n" +
                    "- `groq` / `m` / `baseline_verbose`: httpStatus `400` -> `200`; " +
                    "classification `http 400` -> `ok`; errorClass `bad_request` -> `none`; " +
                    "responseFields `` -> `text`\n"
            )
            assertThat(h.tempWorkDirs()).isEmpty()
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `a gh failure on a confirmed change is logged with exit 0`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.requestBody.readBytes()
            val bytes = "{\"text\":\"hi\"}".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val h = Harness()
            val baseline = tmp.newFile("baseline-ghfail.tsv").toPath()
            Files.writeString(
                baseline,
                Fingerprint.render(
                    mapOf(
                        FingerprintKey("groq", "m", "baseline_verbose") to
                            FingerprintCell("400", "http 400", "bad_request", "")
                    )
                )
            )
            h.endpoints = ProviderEndpoints(
                mapOf("groq" to "http://127.0.0.1:${server.address.port}/groq/v1")
            )
            h.runner.handler = { command ->
                if (command.firstOrNull() == "gh") RunResult(1, "", "gh: not logged in")
                else RunResult(0, "", "")
            }
            h.run(
                "--today", "2026-12-28",
                "--baseline", baseline.toString(),
                "--auth-file", writeAuth().toString()
            )
            assertThat(h.lines).containsExactly(
                "drift: confirmed change (1 cells, 0 transient) — gh failed: gh: not logged in"
            )
            assertThat(h.tempWorkDirs()).isEmpty()
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `help usage lists the drift command`() {
        val original = System.out
        val buffer = ByteArrayOutputStream()
        try {
            System.setOut(PrintStream(buffer, true, "UTF-8"))
            com.georgernstgraf.polishedrecognition.analyzer.main(arrayOf("help"))
        } finally {
            System.setOut(original)
        }
        val usage = buffer.toString("UTF-8")
        assertThat(usage).contains("drift")
        assertThat(usage).contains("weekly STT drift sweep")
        assertThat(usage).contains("--budget-usd 5.0")
    }

    @Test
    fun `standard arguments parse through Args`() {
        val args = Args(
            listOf(
                "--repo", ".",
                "--weekday", "mon",
                "--today", "2026-12-28",
                "--budget-usd", "5.0",
                "--endpoint", "openrouter,groq,opencode",
                "--baseline", "scripts/stt-probe/fingerprint.tsv",
                "--auth-file", "~/.local/share/opencode/auth.json",
                "--timeout", "30",
                "--gh", "gh",
                "--git", "git"
            )
        )
        assertThat(args.opt("repo")).isEqualTo(".")
        assertThat(args.opt("weekday")).isEqualTo("mon")
        assertThat(args.opt("today")).isEqualTo("2026-12-28")
        assertThat(args.optDouble("budget-usd", 0.0)).isEqualTo(5.0)
        assertThat(args.opt("endpoint")).isEqualTo("openrouter,groq,opencode")
        assertThat(args.opt("baseline")).isEqualTo("scripts/stt-probe/fingerprint.tsv")
        assertThat(args.opt("auth-file")).isEqualTo("~/.local/share/opencode/auth.json")
        assertThat(args.opt("timeout")).isEqualTo("30")
        assertThat(args.opt("gh")).isEqualTo("gh")
        assertThat(args.opt("git")).isEqualTo("git")
    }
}
