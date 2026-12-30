package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #368 (S6): the Kotlin `self-test` command ports the offline parity matrix
 * of the retired Python harness — wired into JUnit so `./gradlew test` and
 * the pre-push hook cover it. The run is offline (no network, no credentials)
 * and every check must pass with exit 0.
 */
class SelfTestCommandTest {

    @Test
    fun `self-test reports all checks pass offline with exit 0`() {
        val prints = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val rc = SttProbeCommand.execute(
            Args(listOf("--self-test")),
            SttProbeCommand.Seams(
                print = { prints.add(it) },
                printErr = { errors.add(it) }
            )
        )
        assertThat(rc).isEqualTo(0)
        assertThat(errors).isEmpty()
        assertThat(prints.filter { it.startsWith("FAIL ") }).isEmpty()
        assertThat(prints.last()).isEqualTo("all self-test checks PASS (offline, no network)")
        assertThat(prints.count { it.startsWith("PASS ") }).isEqualTo(125)
    }

    @Test
    fun `self-test covers every mapped section and the kotlin additions`() {
        val prints = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val rc = SttProbeCommand.execute(
            Args(listOf("self-test")),
            SttProbeCommand.Seams(
                print = { prints.add(it) },
                printErr = { errors.add(it) }
            )
        )
        assertThat(rc).isEqualTo(0)
        assertThat(errors).isEmpty()
        for (name in listOf(
            "redact-exact-secret",
            "label-oauth-ok",
            "snapshot-redacts-foreign-row",
            "usage-cost",
            "wav-helper-size",
            "cell-count",
            "fingerprint-baseline-byte-identical",
            "defaults-committed-byte-identical",
            "diff-confirmed-app-exit1",
            "drift-exception-status-line-redacted",
            "drift-default-budget-5-usd",
            "fingerprint-diff-retired-exit2",
            "rounding-cpython-tie-137-575",
            "exitcode-unknown-subcommand-2"
        )) {
            assertThat(prints).contains("PASS $name")
        }
    }
}
