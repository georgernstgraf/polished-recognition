package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.analyzer.Args
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.system.exitProcess

/**
 * #356/#364: the `analyzer stt-probe` command group — Kotlin port of the
 * free harness subcommands `endpoints`, `catalog` and `snapshot` on the S1
 * `sttprobe` engine. Plain `when` dispatch, [Args]-based options, no
 * arg-parsing dependency.
 *
 * Common options (mirroring the harness parser): `--out DIR`, `--from DIR`,
 * `--csv FILE`, `--budget-usd 15.0`, `--timeout 120`, `--verbose`.
 * #365 (S3) adds the catalog-driven `matrix` sweep; #366 (S4) the byte and
 * duration limit search `limits`. #367 (S5) adds the two offline generators
 * `fingerprint --from-csv` and `defaults`. #368 (S6) adds the offline
 * parity matrix `self-test` (alias `--self-test`).
 *
 * Exit-code convention (#368): 0 success, 1 reserved, 2 environment / usage /
 * infrastructure error.
 */
object SttProbeCommand {

    const val DEFAULT_BUDGET_USD = 15.0

    /** `CSV_COLUMNS` of the harness snapshot export. */
    val CSV_COLUMNS: List<String> = listOf(
        "timestamp", "run", "provider", "host", "model", "axis", "encoding",
        "format", "bytes", "durationS", "params", "httpStatus", "controlStatus",
        "elapsedMs", "classification", "errorClass", "errorText",
        "responseFields", "usageCostUsd", "costUsd", "costSource",
        "cumulativeCostUsd"
    )

    /** Injectable seams (tests replace HTTP, endpoint table, auth file and prints). */
    data class Seams(
        val http: ProbeHttp = ProbeHttp(),
        val endpoints: ProviderEndpoints = ProviderEndpoints(),
        val authPath: Path = Auth.defaultPath(),
        val print: (String) -> Unit = { println(it) },
        val printErr: (String) -> Unit = { System.err.println(it) },
        /** Raw stdout writer for the offline generators (`--out` omitted). */
        val writeOut: (String) -> Unit = { System.out.print(it) },
        /** Process seam for the fixture metadata (`ffprobe`) and ffmpeg. */
        val runner: Runner = ProcessRunner()
    )

    fun run(args: Args) {
        val code = execute(args, Seams())
        if (code != 0) exitProcess(code)
    }

    fun execute(args: Args, seams: Seams): Int {
        if (args.flag("self-test") || args.positionals.firstOrNull() == "self-test") {
            return SelfTestCommand.run(seams)
        }
        val sub = args.positionals.firstOrNull()
        val wantsHelp = args.flag("help") || args.flag("h") ||
            sub == "help" || sub == "--help" || sub == "-h"
        if (wantsHelp) {
            seams.print(usage())
            return 0
        }
        if (sub == null) {
            seams.printErr("${Providers.PROG}: missing subcommand")
            seams.print(usage())
            return 2
        }
        return when (sub) {
            "endpoints" -> EndpointsCommand.run(args, seams)
            "catalog" -> CatalogCommand.run(args, seams)
            "matrix" -> MatrixCommand.run(args, seams)
            "limits" -> LimitsCommand.run(args, seams)
            "snapshot" -> SnapshotCommand.run(args, seams)
            "fingerprint" -> FingerprintCommand.run(args, seams)
            "defaults" -> DefaultsCommand.run(args, seams)
            else -> {
                seams.printErr("${Providers.PROG}: unknown subcommand: $sub")
                seams.print(usage())
                2
            }
        }
    }

    fun usage(): String =
        """
        usage: analyzer stt-probe <subcommand> [options]

        subcommands:
          endpoints  free endpoint-existence probe (control GET + invalid POST)
                     [--out DIR] [--budget-usd 15.0] [--timeout 120]
          catalog    OpenRouter/Groq model-catalog snapshots + pricing.json
                     [--out DIR] [--budget-usd 15.0] [--timeout 120]
          matrix     catalog-driven capability matrix sweep (15 axes per model)
                     --out DIR [--endpoint openrouter,groq] [--model M,...]
                     [--axis A,...] [--budget-usd 15.0] [--timeout 120]
                     [--verbose]
          limits     byte and duration limit search up to the confirmed bounds
                     --out DIR [--max-seconds 300] [--model M,...] [--bound-only]
                     [--budget-usd 15.0] [--timeout 120] [--verbose]
          snapshot   redacted CSV snapshot from all JSONL rows
                     --from DIR --csv FILE
          fingerprint
                     offline fingerprint TSV from a measurement CSV
                     --from-csv CSV [--out TSV]
          defaults   shipped STT defaults JSON from the committed fingerprint
                     --date YYYY-MM-DD [--baseline TSV] [--out FILE]
          self-test  offline parity self-test of the whole probe engine
                     (alias `--self-test`; no network, no credentials)

        exit codes: 0 success, 1 reserved, 2 environment/usage/infrastructure.
        credentials: ~/.local/share/opencode/auth.json (runtime only, never
        committed; `key` else `access`, `refresh` is never used).
        """.trimIndent()

    // --- shared option helpers -------------------------------------------------

    fun timeoutOf(args: Args, seams: Seams): Double? {
        val raw = args.opt("timeout") ?: return ProbeConstants.DEFAULT_TIMEOUT
        val value = raw.toDoubleOrNull()
        if (value == null) {
            seams.printErr("${Providers.PROG}: invalid --timeout $raw")
            return null
        }
        return value
    }

    fun budgetOf(args: Args, seams: Seams): Double? {
        val raw = args.opt("budget-usd") ?: return DEFAULT_BUDGET_USD
        val value = raw.toDoubleOrNull()
        if (value == null) {
            seams.printErr("${Providers.PROG}: invalid --budget-usd $raw")
            return null
        }
        return value
    }

    fun outOf(args: Args): Path =
        args.opt("out")?.takeIf { it.isNotEmpty() }?.let { Paths.get(it) } ?: defaultOut()

    fun defaultOut(): Path {
        val user = System.getProperty("user.name")
        return if (!user.isNullOrEmpty()) {
            Paths.get("/tmp", "opencode-$user", "stt-probe")
        } else {
            Paths.get(System.getProperty("java.io.tmpdir"), "stt-probe")
        }
    }

    /** Python `str(value)` for a nullable scalar (`None` prints as `None`). */
    fun py(value: Any?): String = value?.toString() ?: "None"
}
