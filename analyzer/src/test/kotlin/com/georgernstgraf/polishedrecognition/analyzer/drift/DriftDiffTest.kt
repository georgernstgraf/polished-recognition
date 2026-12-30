package com.georgernstgraf.polishedrecognition.analyzer.drift

import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Labels
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

/**
 * #363: the drift diff/confirm rules and the issue-body/title formats ported
 * from the #347 harness include the harness `self_test` cases (exit codes,
 * transient revert, unstable, credential failure, unmeasured, network).
 */
class DriftDiffTest {

    private val baseKey = FingerprintKey("groq", "m", "baseline_verbose")
    private val baseCell = FingerprintCell("200", Labels.OK, "none", "text,usage")
    private val obsKey = FingerprintKey("groq", "m", "encoding_json")
    private val obsBaseCell = FingerprintCell("200", Labels.OK, "none", "text")
    private val base = mapOf(baseKey to baseCell, obsKey to obsBaseCell)
    private val changedCell = FingerprintCell("400", "http 400", "bad_request", "")

    private val neverCalled: (FingerprintKey) -> FingerprintCell = {
        throw AssertionError("remeasure must not be called")
    }

    @Test
    fun `unchanged cells produce exit 0`() {
        val result = DriftDiff.diff(base, dict(base), neverCalled)
        assertThat(result.code).isEqualTo(0)
        assertThat(result.changed).isEmpty()
        assertThat(result.transient).isEmpty()
        assertThat(result.infra).isNull()
    }

    @Test
    fun `confirmed app-relevant change is exit 1 with the exact app section body`() {
        val freshChanged = base + (baseKey to changedCell)
        val calls = mutableListOf<FingerprintKey>()
        val result = DriftDiff.diff(base, freshChanged, { key ->
            calls.add(key)
            changedCell
        })
        assertThat(result.code).isEqualTo(1)
        assertThat(result.changed).hasSize(1)
        assertThat(calls).containsExactly(baseKey)
        assertThat(result.transient).isEmpty()
        assertThat(result.infra).isNull()

        val body = DriftDiff.renderIssueBody(result.changed)
        assertThat(body).isEqualTo(
            "## Confirmed STT provider changes\n" +
                "\n" +
                "### App-relevant\n" +
                "- `groq` / `m` / `baseline_verbose`: httpStatus `200` -> `400`; " +
                "classification `ok` -> `http 400`; errorClass `none` -> `bad_request`; " +
                "responseFields `text,usage` -> ``\n"
        )
        assertThat(body).contains("### App-relevant")
        assertThat(body).doesNotContain("### Observation")
        assertThat(DriftDiff.issueTitle(LocalDate.parse("2026-12-28"), result.changed))
            .isEqualTo("STT drift 2026-12-28 (app-relevant)")
    }

    @Test
    fun `confirmed observation change renders only the observation section`() {
        val freshObs = base + (obsKey to changedCell)
        val result = DriftDiff.diff(base, freshObs, { key -> freshObs.getValue(key) })
        assertThat(result.code).isEqualTo(1)
        val body = DriftDiff.renderIssueBody(result.changed)
        assertThat(body).isEqualTo(
            "## Confirmed STT provider changes\n" +
                "\n" +
                "### Observation\n" +
                "- `groq` / `m` / `encoding_json`: httpStatus `200` -> `400`; " +
                "classification `ok` -> `http 400`; errorClass `none` -> `bad_request`; " +
                "responseFields `text` -> ``\n"
        )
        assertThat(body).doesNotContain("### App-relevant")
        assertThat(DriftDiff.issueTitle(LocalDate.parse("2026-12-28"), result.changed))
            .isEqualTo("STT drift 2026-12-28 (observation)")
    }

    @Test
    fun `both sections sort by key and omit nothing when both exist`() {
        val obsChanged = FingerprintCell("400", "http 400", "bad_request", "")
        val fresh = mapOf(baseKey to changedCell, obsKey to obsChanged)
        val result = DriftDiff.diff(base, fresh, { key -> fresh.getValue(key) })
        assertThat(result.code).isEqualTo(1)
        val body = DriftDiff.renderIssueBody(result.changed)
        assertThat(body).isEqualTo(
            "## Confirmed STT provider changes\n" +
                "\n" +
                "### App-relevant\n" +
                "- `groq` / `m` / `baseline_verbose`: httpStatus `200` -> `400`; " +
                "classification `ok` -> `http 400`; errorClass `none` -> `bad_request`; " +
                "responseFields `text,usage` -> ``\n" +
                "\n" +
                "### Observation\n" +
                "- `groq` / `m` / `encoding_json`: httpStatus `200` -> `400`; " +
                "classification `ok` -> `http 400`; errorClass `none` -> `bad_request`; " +
                "responseFields `text` -> ``\n"
        )
    }

    @Test
    fun `a re-measurement equal to the baseline is transient and exit 0`() {
        val freshChanged = base + (baseKey to changedCell)
        val result = DriftDiff.diff(base, freshChanged, { key -> base.getValue(key) })
        assertThat(result.code).isEqualTo(0)
        assertThat(result.changed).isEmpty()
        assertThat(result.transient).hasSize(1)
        assertThat(result.infra).isNull()
    }

    @Test
    fun `a re-measurement equal to neither value is unstable exit 2`() {
        val freshChanged = base + (baseKey to changedCell)
        val result = DriftDiff.diff(base, freshChanged, {
            FingerprintCell("500", "http 500", "server", "")
        })
        assertThat(result.code).isEqualTo(2)
        assertThat(result.changed).isEmpty()
        assertThat(result.infra).contains("unstable re-measurement")
    }

    @Test
    fun `a confirmed bound change is app-relevant`() {
        val boundKey = FingerprintKey("groq", "m", "limit_duration_bound")
        val baseBound = base + (boundKey to FingerprintCell("200", Labels.OK, "none", "text"))
        val newBound = FingerprintCell("413", "http 413", "too_large", "")
        val fresh = baseBound + (boundKey to newBound)
        val result = DriftDiff.diff(baseBound, fresh, { newBound })
        assertThat(result.code).isEqualTo(1)
        assertThat(result.changed).hasSize(1)
        assertThat(result.changed[0].key).isEqualTo(boundKey)
        assertThat(Fingerprint.isAppRelevant(boundKey.axis)).isTrue()
    }

    @Test
    fun `credential failures on a previously working provider are infrastructure`() {
        val cases = listOf(
            FingerprintCell("401", "http 401", "auth", ""),
            FingerprintCell("", Labels.NOT_MEASURED_NO_KEY, "config", ""),
            FingerprintCell("400", "unclear (auth/base)", "bad_request", ""),
            FingerprintCell("", "not checked (http 401)", "", "")
        )
        for (cell in cases) {
            val fresh = base + (baseKey to cell)
            val result = DriftDiff.diff(base, fresh, neverCalled)
            assertThat(result.code).isEqualTo(2)
            assertThat(result.changed).isEmpty()
            assertThat(result.infra)
                .isEqualTo("credential failure on previously working endpoint groq")
        }
    }

    @Test
    fun `not measured no key on a non-working provider is infrastructure`() {
        val baseNoWork = mapOf(
            FingerprintKey("google", "", "endpoint_existence") to
                FingerprintCell("404", "no endpoint", "bad_request", "")
        )
        val fresh = mapOf(
            FingerprintKey("google", "", "endpoint_existence") to
                FingerprintCell("", Labels.NOT_MEASURED_NO_KEY, "config", "")
        )
        val result = DriftDiff.diff(baseNoWork, fresh, neverCalled)
        assertThat(result.code).isEqualTo(2)
        assertThat(result.infra).contains("not measured cell")
    }

    @Test
    fun `not measured budget and network errors are infrastructure`() {
        val budget = DriftDiff.diff(
            base,
            base + (baseKey to FingerprintCell("", Labels.NOT_MEASURED_BUDGET, "config", "")),
            neverCalled
        )
        assertThat(budget.code).isEqualTo(2)
        assertThat(budget.infra).contains("not measured cell")

        val network = DriftDiff.diff(
            base,
            base + (baseKey to FingerprintCell("", "network error", "network", "")),
            neverCalled
        )
        assertThat(network.code).isEqualTo(2)
        assertThat(network.infra).contains("network error")

        val timeout = DriftDiff.diff(
            base,
            base + (baseKey to FingerprintCell("", "http 400", "timeout", "")),
            neverCalled
        )
        assertThat(timeout.code).isEqualTo(2)
        assertThat(timeout.infra).contains("network error")
    }

    @Test
    fun `a missing fresh cell is infrastructure`() {
        val result = DriftDiff.diff(base, mapOf(obsKey to obsBaseCell), neverCalled)
        assertThat(result.code).isEqualTo(2)
        assertThat(result.infra).isEqualTo("no fresh measurement for groq/m/baseline_verbose")
    }

    @Test
    fun `credential failure on a re-measurement is infrastructure`() {
        val freshChanged = base + (baseKey to changedCell)
        val result = DriftDiff.diff(base, freshChanged, {
            FingerprintCell("403", "http 403", "auth", "")
        })
        assertThat(result.code).isEqualTo(2)
        assertThat(result.infra)
            .isEqualTo("credential failure on previously working endpoint groq")
    }

    @Test
    fun `working providers are those with ok, exists or HTTP 200 baseline cells`() {
        val baseline = mapOf(
            FingerprintKey("a", "", "endpoint_existence") to
                FingerprintCell("400", Labels.EXISTS, "bad_request", ""),
            FingerprintKey("b", "m", "baseline_verbose") to
                FingerprintCell("200", Labels.OK, "none", ""),
            FingerprintKey("c", "m", "baseline_verbose") to
                FingerprintCell("200", "http 200", "none", ""),
            FingerprintKey("d", "", "endpoint_existence") to
                FingerprintCell("404", Labels.NO_ENDPOINT, "bad_request", "")
        )
        assertThat(DriftDiff.workingProviders(baseline)).containsExactly("a", "b", "c")
    }

    private fun dict(
        map: Map<FingerprintKey, FingerprintCell>
    ): Map<FingerprintKey, FingerprintCell> = LinkedHashMap(map)
}
