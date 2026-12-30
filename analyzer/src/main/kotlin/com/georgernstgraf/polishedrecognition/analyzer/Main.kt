package com.georgernstgraf.polishedrecognition.analyzer

import com.georgernstgraf.polishedrecognition.analyzer.bundle.QRecomputeCommand
import com.georgernstgraf.polishedrecognition.analyzer.bundle.ReconstructCommand
import com.georgernstgraf.polishedrecognition.analyzer.bundle.ReplayCommand
import com.georgernstgraf.polishedrecognition.analyzer.bundle.ScanCommand
import com.georgernstgraf.polishedrecognition.analyzer.bundle.ReportCommand
import com.georgernstgraf.polishedrecognition.analyzer.compare.CompareCommand
import com.georgernstgraf.polishedrecognition.analyzer.corpus.PullCommand
import com.georgernstgraf.polishedrecognition.analyzer.corpus.RunCommand
import com.georgernstgraf.polishedrecognition.analyzer.drift.DriftCommand
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.SttProbeCommand
import kotlin.system.exitProcess

/**
 * The analyzer CLI (#146): a corpus-first analysis tool compiling the REAL
 * production pipeline (:core). Commands:
 *
 * - `run`      — corpus mode: WAV -> real fragment pipeline -> STT -> canonical result
 * - `scan`     — bundle mode: tabular inspection + the #129 Q-scan over session.json
 * - `report`   — provider-performance aggregation over many session.json
 * - `compare`  — cross-corpus comparison over results directories
 * - `pull`     — adb encapsulation: device bundles -> corpora/<name>/bundles/
 * - `reconstruct` — post-#142 bundles -> continuous session WAVs for the corpus (#149)
 * - `replay`   — bundle mode: re-send the EXACT uploads the device sent (#129)
 * - `qrecompute` — bundle mode: Q re-computation at the recorded seams (#129)
 * - `drift`    — weekly STT drift sweep from the committed fingerprint (#356)
 * - `stt-probe` — probe harness commands: `endpoints`, `catalog`, `snapshot`
 *                 (#356 S2/#364), `matrix` (#356 S3/#365), `limits`
 *                 (#356 S4/#366), `fingerprint`, `defaults` (#356 S5/#367),
 *                 `self-test` / `--self-test` (#356 S6/#368)
 *
 * Dispatch is a plain `when` — no heavyweight arg-parsing dependency (owner
 * decision; see analyzer/README.md for the full command surface).
 */
fun main(args: Array<String>) {
    if (args.isEmpty()) {
        usage()
        exitProcess(2)
    }
    when (args[0]) {
        "run" -> RunCommand.run(Args(args.drop(1)))
        "scan" -> ScanCommand.run(Args(args.drop(1)))
        "report" -> ReportCommand.run(Args(args.drop(1)))
        "compare" -> CompareCommand.run(Args(args.drop(1)))
        "pull" -> PullCommand.run(Args(args.drop(1)))
        "reconstruct" -> ReconstructCommand.run(Args(args.drop(1)))
        "replay" -> ReplayCommand.run(Args(args.drop(1)))
        "qrecompute" -> QRecomputeCommand.run(Args(args.drop(1)))
        "drift" -> DriftCommand.run(Args(args.drop(1)))
        "stt-probe" -> SttProbeCommand.run(Args(args.drop(1)))
        "help", "--help", "-h" -> usage()
        else -> {
            System.err.println("unknown command: ${args[0]}")
            usage()
            exitProcess(2)
        }
    }
}

private fun usage() {
    println(
        """
        polished-recognition analyzer (#146)

        usage: analyzer <command> [options]

        commands:
          run      run the real fragment pipeline over a corpus's WAVs
                   (--corpus NAME [--run-id ID] [--only SUBSTR] [--no-reference]
                    [--stt-url URL] [--stt-token TOK] [--model M]
                    [--slice-seconds S] [--search-percent P] [--pre-roll-seconds S]
                    [--prompt-chars N] [--policy qgate|all|forced_only|off]
                    [--axis-k K] [--axis-c C] [--quality-min Q] [--margin-k-ms K])
          scan     tabular inspection + Q-scan over session.json bundles
                   (<bundles-dir> | --corpus NAME) [--q-threshold Q] [--detail ID]
          report   provider-performance aggregation over session.json bundles
                   (<bundles-dir> | --corpus NAME)
          compare  cross-corpus comparison over results dirs (<dir>...) [--by-knob K]
          pull     pull device bundles into a corpus (--corpus NAME [--serial S])
          reconstruct
                   rebuild continuous session WAVs from post-#142 bundles
                   (--corpus NAME [--session ID] [--dry-run]) — incomplete
                   bundles are discarded whole; OGG uploads decode via ffmpeg
          replay   re-send the EXACT uploads the device sent, with the recorded
                   prompt/model/endpoint, and diff against sttRaw
                   (--corpus NAME [--session ID] [--repeat N] [--ab] [--limit N]
                    [--only-stitched] [--run-id ID] [--stt-url URL] [--model M])
                   — --ab adds the stitching A/B (composed vs bare vs bare+prompt)
          qrecompute
                   re-evaluate Q at the recorded seam windows under the recorded
                   and candidate knobs, print the qualityMin bracket
                   (--corpus NAME [--run-id ID] [--session ID] [--out DIR]
                    [--damage-from DIR]) — purely acoustic, no STT/network
          drift    weekly STT drift sweep from the committed fingerprint baseline;
                   measures the selected endpoints' cells, confirms each diff
                   once and keeps at most one open `STT drift ` issue
                   (--repo DIR [--weekday mon] [--today YYYY-MM-DD]
                    [--budget-usd 5.0] [--endpoint openrouter,groq,opencode]
                    [--baseline FILE] [--auth-file FILE] [--timeout S]
                    [--gh GH] [--git GIT]) — always exits 0, one status line
          stt-probe
                   STT probe harness commands on the shared probe engine
                   (endpoints, catalog, matrix, limits, snapshot, fingerprint,
                   defaults):
                     stt-probe endpoints [--out DIR] [--budget-usd 15.0]
                                         [--timeout 120] [--verbose]
                     stt-probe catalog   [--out DIR] [--budget-usd 15.0]
                                         [--timeout 120] [--verbose]
                     stt-probe matrix    --out DIR [--endpoint openrouter,groq]
                                         [--model M,...] [--axis A,...]
                                         [--budget-usd 15.0] [--timeout 120]
                                         [--verbose]
                     stt-probe limits    --out DIR [--max-seconds 300]
                                         [--model M,...] [--bound-only]
                                         [--budget-usd 15.0] [--timeout 120]
                                         [--verbose]
                     stt-probe snapshot  --from DIR --csv FILE
                     stt-probe fingerprint --from-csv CSV [--out TSV]
                     stt-probe defaults  --date YYYY-MM-DD [--baseline TSV]
                                         [--out FILE]
                     stt-probe self-test (alias `--self-test`, offline parity)

        STT credentials: --stt-token or ANALYZER_STT_TOKEN (never committed);
        endpoint: --stt-url or ANALYZER_STT_URL (default the local whisper
        server, http://10.8.0.16:11437/v1/ — gregor, strictly serial C=1).
        """.trimIndent()
    )
}

/**
 * Minimal argument container: positional arguments in order, `--flag value`
 * pairs, and bare `--flag` booleans. Every `--name` is stored; unknown flags
 * are accepted silently — a typo in any command except `qrecompute` (which
 * rejects unknown flags itself via `optionNames()`) keeps the default value.
 */
class Args(args: List<String>) {

    val positionals = mutableListOf<String>()
    private val options = mutableMapOf<String, String>()

    init {
        var i = 0
        while (i < args.size) {
            val a = args[i]
            if (a.startsWith("--")) {
                val name = a.substring(2)
                val next = args.getOrNull(i + 1)
                if (next == null || next.startsWith("--")) {
                    options[name] = ""
                    i++
                } else {
                    options[name] = next
                    i += 2
                }
            } else {
                positionals.add(a)
                i++
            }
        }
    }

    fun opt(name: String): String? = options[name]

    fun optOr(name: String, default: String): String = opt(name) ?: default

    fun optDouble(name: String, default: Double): Double = opt(name)?.toDoubleOrNull() ?: default

    fun optInt(name: String, default: Int): Int = opt(name)?.toIntOrNull() ?: default

    fun flag(name: String): Boolean = options.containsKey(name)

    /** The names of all `--name` options seen (a command validates its own). */
    fun optionNames(): Set<String> = options.keys.toSet()

    fun requireOne(name: String): String =
        opt(name) ?: throw IllegalArgumentException("missing required --$name")
}
