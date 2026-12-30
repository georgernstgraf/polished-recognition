package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.PrintStream

/**
 * #364: the `stt-probe` group dispatch, usage text, common option defaults and
 * the reserved `--self-test` entry point.
 */
class SttProbeCommandTest {

    @Test
    fun `group help lists endpoints, catalog and snapshot in the main usage`() {
        val original = System.out
        val buffer = ByteArrayOutputStream()
        try {
            System.setOut(PrintStream(buffer, true, "UTF-8"))
            com.georgernstgraf.polishedrecognition.analyzer.main(arrayOf("help"))
        } finally {
            System.setOut(original)
        }
        val usage = buffer.toString("UTF-8")
        assertThat(usage).contains("stt-probe")
        assertThat(usage).contains("endpoints")
        assertThat(usage).contains("catalog")
        assertThat(usage).contains("snapshot")
        assertThat(usage).contains("--budget-usd 15.0")
    }

    @Test
    fun `group usage is printed by the group help and unknown subcommands fail with 2`() {
        val lines = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val seams = SttProbeCommand.Seams(
            print = { lines.add(it) },
            printErr = { errors.add(it) }
        )
        assertThat(SttProbeCommand.execute(Args(listOf("help")), seams)).isEqualTo(0)
        val usage = lines.single()
        assertThat(usage).contains("usage: analyzer stt-probe <subcommand>")
        assertThat(usage).contains("endpoints")
        assertThat(usage).contains("catalog")
        assertThat(usage).contains("snapshot")

        val lines2 = mutableListOf<String>()
        val errors2 = mutableListOf<String>()
        val seams2 = SttProbeCommand.Seams(
            print = { lines2.add(it) },
            printErr = { errors2.add(it) }
        )
        assertThat(SttProbeCommand.execute(Args(listOf("nope")), seams2)).isEqualTo(2)
        assertThat(errors2.single()).isEqualTo("stt-probe: unknown subcommand: nope")
        assertThat(lines2.single()).contains("usage: analyzer stt-probe")

        val errors3 = mutableListOf<String>()
        val seams3 = SttProbeCommand.Seams(
            print = { },
            printErr = { errors3.add(it) }
        )
        assertThat(SttProbeCommand.execute(Args(emptyList()), seams3)).isEqualTo(2)
        assertThat(errors3.single()).isEqualTo("stt-probe: missing subcommand")
    }

    @Test
    fun `self-test flag and subcommand run the offline parity matrix`() {
        for (args in listOf(listOf("--self-test"), listOf("self-test"))) {
            val lines = mutableListOf<String>()
            val errors = mutableListOf<String>()
            val seams = SttProbeCommand.Seams(
                print = { lines.add(it) },
                printErr = { errors.add(it) }
            )
            assertThat(SttProbeCommand.execute(Args(args), seams)).isEqualTo(0)
            assertThat(errors).isEmpty()
            assertThat(lines.last()).isEqualTo("all self-test checks PASS (offline, no network)")
            assertThat(lines.count { it.startsWith("PASS ") }).isEqualTo(125)
            assertThat(lines.none { it.startsWith("FAIL ") }).isTrue()
        }
    }

    @Test
    fun `defaults and common options`() {
        assertThat(SttProbeCommand.DEFAULT_BUDGET_USD).isEqualTo(15.0)
        val args = Args(
            listOf(
                "snapshot",
                "--out", "/tmp/work",
                "--from", "/tmp/source",
                "--csv", "/tmp/out.csv",
                "--budget-usd", "15.0",
                "--timeout", "120",
                "--verbose"
            )
        )
        assertThat(args.positionals).containsExactly("snapshot")
        assertThat(args.opt("out")).isEqualTo("/tmp/work")
        assertThat(args.opt("from")).isEqualTo("/tmp/source")
        assertThat(args.opt("csv")).isEqualTo("/tmp/out.csv")
        assertThat(args.optDouble("budget-usd", 0.0)).isEqualTo(15.0)
        assertThat(args.optDouble("timeout", 0.0)).isEqualTo(120.0)
        assertThat(args.flag("verbose")).isTrue()
        assertThat(SttProbeCommand.defaultOut().toString()).contains("stt-probe")
    }
}
