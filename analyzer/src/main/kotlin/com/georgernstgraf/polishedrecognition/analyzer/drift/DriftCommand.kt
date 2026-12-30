package com.georgernstgraf.polishedrecognition.analyzer.drift

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Auth
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.PROBE_PRETTY_GSON
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProbeConstants
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProbeHttp
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProbeRedaction
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProcessRunner
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProviderEndpoints
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Runner
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.PosixFilePermissions
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Comparator
import java.util.Locale

/**
 * #356/#363 (`analyzer drift`): the weekly STT drift sweep, step 0 of the
 * owner's merged janitor/triage automation job.
 *
 * Gates (weekday first, then the dirty-clone check) run before any
 * network/auth/`gh`; a fresh temp work dir is created per run and deleted in
 * `finally`; the command **always returns normally (exit 0)** on every
 * scheduled path and prints ONE status line.
 *
 * The command measures the baseline cells of the selected endpoints with
 * [DriftMeasure], diffs them against the committed fingerprint with
 * [DriftDiff] (confirm-once) and applies the result to the issue tracker via
 * [DriftIssue] (at most one open `STT drift ` issue, create with no labels or
 * milestone, comment only new bullets, silent on identical cells). It never
 * commits, writes the repo, updates the fingerprint, labels or closes.
 */
object DriftCommand {

    const val DEFAULT_BUDGET_USD = 5.0
    const val DEFAULT_ENDPOINTS = "openrouter,groq,opencode"
    const val DEFAULT_WEEKDAY = "mon"

    /** Injectable seams (tests replace process, HTTP, date and work-root). */
    data class Seams(
        val runner: Runner = ProcessRunner(),
        val http: ProbeHttp = ProbeHttp(),
        val endpoints: ProviderEndpoints = ProviderEndpoints(),
        val today: () -> LocalDate = { LocalDate.now() },
        val workBase: () -> Path? = { defaultWorkBase() },
        val print: (String) -> Unit = { println(it) }
    )

    fun run(args: Args) = run(args, Seams())

    fun run(args: Args, seams: Seams) {
        var workDir: Path? = null
        val line = try {
            execute(args, seams) { workDir = it }
        } catch (t: Throwable) {
            "drift: error: " + (ProbeRedaction.redact(t.message ?: t.javaClass.simpleName) ?: "error")
        } finally {
            if (workDir != null) deleteRecursively(workDir!!)
        }
        seams.print(line)
        appendLog(seams, line)
    }

    private fun execute(args: Args, seams: Seams, setWorkDir: (Path) -> Unit): String {
        val repo = Paths.get(args.optOr("repo", System.getProperty("user.dir")))
            .toAbsolutePath().normalize()
        val todayStr = args.opt("today")
        val today = if (todayStr != null) {
            try {
                LocalDate.parse(todayStr)
            } catch (_: DateTimeParseException) {
                return "drift: error: invalid --today $todayStr"
            }
        } else {
            seams.today()
        }
        val weekdayRaw = args.opt("weekday") ?: System.getenv("DRIFT_WEEKDAY") ?: DEFAULT_WEEKDAY
        val weekday = parseWeekday(weekdayRaw)
            ?: return "drift: error: invalid --weekday $weekdayRaw"
        if (today.dayOfWeek != weekday) {
            return "drift: skipped (not the selected weekday ${displayWeekday(weekday)})"
        }

        // Dirty-clone gate: read-only `git status` + unpushed-commit check.
        val gitBinary = args.optOr("git", "git")
        val status = seams.runner.run(
            listOf(gitBinary, "-C", repo.toString(), "status", "--porcelain"),
            null, repo, 60
        )
        if (status.exit != 0 || status.stdout.trim().isNotEmpty()) {
            return "drift: skipped (clone not clean)"
        }
        val ahead = seams.runner.run(
            listOf(gitBinary, "-C", repo.toString(), "rev-list", "origin/main..HEAD"),
            null, repo, 60
        )
        if (ahead.exit != 0 || ahead.stdout.trim().isNotEmpty()) {
            return "drift: skipped (clone not clean)"
        }

        val budgetStr = args.opt("budget-usd")
        val budget = if (budgetStr == null) DEFAULT_BUDGET_USD else (
            budgetStr.toDoubleOrNull()
                ?: return "drift: error: invalid --budget-usd $budgetStr"
            )
        val timeoutStr = args.opt("timeout")
        val timeout = if (timeoutStr == null) ProbeConstants.DEFAULT_TIMEOUT else (
            timeoutStr.toDoubleOrNull()
                ?: return "drift: error: invalid --timeout $timeoutStr"
            )
        val endpoints = commaList(args.optOr("endpoint", DEFAULT_ENDPOINTS))
        val baselinePath = args.opt("baseline")?.let { Paths.get(it) }
            ?: repo.resolve("scripts/stt-probe/fingerprint.tsv")
        val authPath = args.opt("auth-file")?.let { Paths.get(it) } ?: Auth.defaultPath()
        val ghBinary = args.optOr("gh", "gh")

        val workBase = seams.workBase() ?: Paths.get(System.getProperty("java.io.tmpdir"))
        Files.createDirectories(workBase)
        val workDir = Files.createTempDirectory(workBase, "stt-drift-")
        setWorkDir(workDir)

        if (!Files.isRegularFile(baselinePath)) {
            return "drift: error: missing baseline file $baselinePath"
        }
        val baseline = try {
            Fingerprint.parse(Files.readString(baselinePath))
        } catch (e: Exception) {
            return "drift: error: ${ProbeRedaction.redact(e.message ?: "invalid baseline")}"
        }
        val auth = try {
            Auth.load(authPath)
        } catch (e: Exception) {
            return "drift: error: ${ProbeRedaction.redact(e.message ?: "missing credentials file")}"
        }
        val scope = Fingerprint.fingerprintScope(baseline, endpoints = endpoints)
        if (scope.isEmpty()) {
            return "drift: error: empty scope: no baseline cell matches the filter"
        }

        // Catalog-first free OpenRouter pricing fetch into the fresh work dir.
        fetchOpenRouterPricing(auth, workDir, timeout, seams.http, seams.endpoints)

        val measure = DriftMeasure(
            workDir = workDir,
            baseline = baseline,
            auth = auth,
            timeout = timeout,
            budgetUsd = budget,
            http = seams.http,
            endpoints = seams.endpoints,
            runner = seams.runner
        )
        val fresh = linkedMapOf<FingerprintKey, FingerprintCell>()
        for (key in scope) fresh[key] = measure.measure(key)
        val working = DriftDiff.workingProviders(baseline)
        val baselineScoped = scope.associateWith { baseline.getValue(it) }
        val result = DriftDiff.diff(
            baselineScoped, fresh, { key -> measure.measure(key) }, working
        )
        return when (result.code) {
            2 -> "drift: infrastructure error: " +
                (ProbeRedaction.redact(result.infra ?: "infrastructure error") ?: "infrastructure error")
            1 -> {
                val title = DriftDiff.issueTitle(today, result.changed)
                val body = DriftDiff.renderIssueBody(result.changed)
                val action = DriftIssue(seams.runner, ghBinary, repo)
                    .handle(title, result.changed, body)
                "drift: confirmed change (${result.changed.size} cells, " +
                    "${result.transient.size} transient) — $action"
            }
            else -> "drift: no change (${scope.size} cells compared, " +
                "${result.transient.size} transient)"
        }
    }

    private fun fetchOpenRouterPricing(
        auth: Auth,
        workDir: Path,
        timeout: Double,
        http: ProbeHttp,
        endpoints: ProviderEndpoints
    ) {
        val (token, _) = auth.credentialFor("openrouter")
        if (token == null) return
        try {
            val url = endpoints.modelsUrl("openrouter") + "?output_modalities=transcription"
            val result = http.requestWithRetry(
                "GET", url, token, timeout = minOf(timeout, ProbeConstants.CONTROL_TIMEOUT)
            )
            if (result.status != 200) return
            val parsed = JsonParser().parse(String(result.body, Charsets.UTF_8))
            if (parsed == null || !parsed.isJsonObject) return
            val data = parsed.asJsonObject.get("data")
            if (data == null || !data.isJsonArray) return
            val pricing = JsonObject()
            for (item in data.asJsonArray) {
                if (item == null || !item.isJsonObject) continue
                val obj = item.asJsonObject
                val idElement = obj.get("id")
                if (idElement == null || !idElement.isJsonPrimitive) continue
                val id = idElement.asString
                val pElement = obj.get("pricing")
                val p = if (pElement != null && pElement.isJsonObject) pElement.asJsonObject else null
                val entry = JsonObject()
                val promptElement = p?.get("prompt")
                val prompt = jsonNumber(promptElement)
                if (prompt != null) entry.addProperty("prompt", prompt) else entry.add("prompt", JsonNull.INSTANCE)
                val completionElement = p?.get("completion")
                if (completionElement == null || completionElement.isJsonNull) {
                    entry.add("completion", JsonNull.INSTANCE)
                } else {
                    entry.add("completion", completionElement)
                }
                pricing.add(id, entry)
            }
            if (pricing.size() > 0) {
                Files.writeString(workDir.resolve("pricing.json"), PROBE_PRETTY_GSON.toJson(pricing))
            }
        } catch (_: Exception) {
            // best effort: the $0.01/s fallback and the budget cap cover it
        }
    }

    private fun jsonNumber(element: JsonElement?): Double? {
        if (element == null || element.isJsonNull || !element.isJsonPrimitive) return null
        val p = element.asJsonPrimitive
        return if (p.isNumber) p.asDouble else p.asString.toDoubleOrNull()
    }

    private fun parseWeekday(value: String): DayOfWeek? =
        when (value.trim().lowercase(Locale.ROOT).take(3)) {
            "mon" -> DayOfWeek.MONDAY
            "tue" -> DayOfWeek.TUESDAY
            "wed" -> DayOfWeek.WEDNESDAY
            "thu" -> DayOfWeek.THURSDAY
            "fri" -> DayOfWeek.FRIDAY
            "sat" -> DayOfWeek.SATURDAY
            "sun" -> DayOfWeek.SUNDAY
            else -> null
        }

    private fun displayWeekday(day: DayOfWeek): String =
        day.name.substring(0, 1) + day.name.substring(1, 3).lowercase(Locale.ROOT)

    private fun commaList(value: String): List<String> =
        value.split(",").map { it.trim() }.filter { it.isNotEmpty() }

    private fun appendLog(seams: Seams, line: String) {
        try {
            val base = seams.workBase() ?: return
            if (!Files.isDirectory(base)) return
            Files.writeString(
                base.resolve("stt-drift.log"),
                "${com.georgernstgraf.polishedrecognition.analyzer.sttprobe.nowIso()} $line\n",
                java.nio.file.StandardOpenOption.CREATE,
                java.nio.file.StandardOpenOption.APPEND
            )
        } catch (_: Exception) {
            // optional append; never fails the run
        }
    }

    private fun defaultWorkBase(): Path? {
        val user = System.getProperty("user.name") ?: return null
        val path = Paths.get("/tmp", "opencode-$user")
        try {
            if (!Files.exists(path)) {
                Files.createDirectory(
                    path,
                    PosixFilePermissions.asFileAttribute(
                        PosixFilePermissions.fromString("rwx------")
                    )
                )
            }
            if (Files.isDirectory(path) && Files.isWritable(path)) return path
        } catch (_: Exception) {
            // fall through to java.io.tmpdir
        }
        return null
    }

    private fun deleteRecursively(path: Path) {
        try {
            if (!Files.exists(path)) return
            Files.walk(path).use { stream ->
                stream.sorted(Comparator.reverseOrder()).forEach { candidate ->
                    try {
                        Files.deleteIfExists(candidate)
                    } catch (_: Exception) {
                        // best effort
                    }
                }
            }
        } catch (_: Exception) {
            // best effort
        }
    }
}
