package com.georgernstgraf.polishedrecognition.pipeline

import com.georgernstgraf.polishedrecognition.api.OpenAiSttApiService
import com.georgernstgraf.polishedrecognition.api.dto.SttResponse
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.delay
import java.io.File

/**
 * #354: the outcome of one cell of the endpoint test — the harness axis names
 * (`scripts/stt-probe/probe_stt.py`): `response_format_json`, `param_prompt`,
 * `format_ogg`.
 */
enum class SttEndpointTestOutcome(val wire: String) {
    @SerializedName("accepted")
    ACCEPTED("accepted"),

    @SerializedName("refused")
    REFUSED("refused"),

    @SerializedName("not_tested")
    NOT_TESTED("not_tested")
}

/**
 * #354: the result record of one endpoint test run — Gson-serialisable, the
 * schema is documented in `docs/ai/state/stt-providers.md` (#354). Nullable
 * fields are omitted by the app's default Gson when null.
 */
data class SttEndpointTestResult(
    /** Cell name → outcome (`response_format_json`, `param_prompt`, `format_ogg`). */
    val cells: Map<String, SttEndpointTestOutcome>,
    /** The `response_format` of the accepted rung (`verbose_json` | `json` | null). */
    val acceptedFormat: String? = null,
    /** The audio encoding of the accepted request (`ogg` | `wav` | null). */
    val encoding: String? = null,
    /** Sorted fields the app can see after parsing (`text`, plus `language` when present). */
    val responseFields: List<String> = emptyList(),
    /** The probe's transcript of the accepted request. */
    val transcript: String? = null,
    /** `receivedAtMs - sentAtMs` of the accepted request alone. */
    val latencyMs: Long? = null,
    /** Wall clock of the record's creation (`nowMs`). */
    val testedAtMs: Long,
    /** The failure class name when no shape was accepted. */
    val failure: String? = null,
    /** The classified message the IME shows when no shape was accepted. */
    val errorMessage: String? = null
)

/**
 * #354: Test 1 — finds the best request shape for ONE STT endpoint and model
 * through the app's own request path ([SttRequestRunner], never a second
 * request path): starts at the richest shape ([SttRequestShape] — learned
 * knowledge and shipped defaults are ignored), repeats a refused rung once
 * before counting it as refused, tries the other audio encoding when every
 * rung of the first is refused, and produces a [SttEndpointTestResult]. On
 * success it replaces the learned shape for that endpoint and model in ONE
 * [SttLadderKnowledge.rememberShape] call; on total failure and on every
 * abort the knowledge stays untouched.
 *
 * Encoding order: OGG first, WAV as the other encoding. Refusal is the
 * policy's one predicate ([SttLadderPolicy.isRefusal], HTTP 400 `TERMINAL`);
 * any other failure ends the whole test at once with its classified failure.
 * The orchestrator builds its OWN [SttRequestRunner] with `logger = null` and
 * `onCompletion = null` — the latency profile is never fed and no evidence
 * record is written. Request budget: at most 2 requests per rung × 3 rungs ×
 * 2 encodings = 12.
 */
class SttEndpointTestOrchestrator(
    private val getSttApi: (String) -> OpenAiSttApiService,
    private val ladderKnowledge: SttLadderKnowledge = InMemorySttLadderKnowledge(),
    private val isOnline: (String) -> Boolean = { true },
    private val canReach: (String) -> Boolean = { true },
    private val backoffMs: List<Long> = listOf(1_000L, 2_000L),
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {

    private val runner = SttRequestRunner(
        getSttApi = getSttApi,
        logger = null,
        backoffMs = backoffMs,
        sleep = sleep,
        onCompletion = null,
        isOnline = isOnline,
        canReach = canReach,
        // The app knowledge is never read or written by the runner: every
        // call pins the shape, so startingShape and the ladder are skipped.
        ladderKnowledge = InMemorySttLadderKnowledge(),
        nowMs = nowMs
    )

    private sealed interface RungOutcome {
        data class Accepted(val run: SttRequestRunner.RunResult) : RungOutcome
        data class Refused(val failure: SttRequestRunner.SttRequestException) : RungOutcome
        data class Aborted(val failure: SttRequestRunner.SttRequestException) : RungOutcome
    }

    /**
     * Runs the endpoint test for [config] with the probe files [probeWav] and
     * [probeOgg] (materialised from [SttProbeAudio] by the caller) and the
     * conditioning sentence [prompt]. The file extensions drive the wire media
     * type ([SttRequestRunner]), so a swapped pair is rejected before any
     * request: [probeWav] must end in `.wav`, [probeOgg] in `.ogg`.
     */
    suspend fun run(
        config: SttProviderConfig,
        probeWav: File,
        probeOgg: File,
        prompt: String = DEFAULT_PROMPT
    ): SttEndpointTestResult {
        require(probeWav.extension.equals("wav", ignoreCase = true)) {
            "probeWav must be a .wav file (got ${probeWav.name})"
        }
        require(probeOgg.extension.equals("ogg", ignoreCase = true)) {
            "probeOgg must be an .ogg file (got ${probeOgg.name})"
        }
        val cells = linkedMapOf(
            CELL_RESPONSE_FORMAT_JSON to SttEndpointTestOutcome.NOT_TESTED,
            CELL_PARAM_PROMPT to SttEndpointTestOutcome.NOT_TESTED,
            CELL_FORMAT_OGG to SttEndpointTestOutcome.NOT_TESTED
        )
        var lastFailure: SttRequestRunner.SttRequestException? = null
        val encodings = listOf(
            ENCODING_OGG to probeOgg,
            ENCODING_WAV to probeWav
        )

        for ((encoding, audioFile) in encodings) {
            var shape = SttRequestShape(SttRequestShape.VERBOSE_JSON, prompt = true)
            while (true) {
                when (val outcome = attemptRung(audioFile, config, prompt, shape)) {
                    is RungOutcome.Accepted -> {
                        val run = outcome.run
                        val rung = rungOf(shape)
                        cells[CELL_RESPONSE_FORMAT_JSON] =
                            if (rung == 1) SttEndpointTestOutcome.NOT_TESTED
                            else SttEndpointTestOutcome.ACCEPTED
                        cells[CELL_PARAM_PROMPT] =
                            if (rung == 3) SttEndpointTestOutcome.REFUSED
                            else SttEndpointTestOutcome.ACCEPTED
                        cells[CELL_FORMAT_OGG] =
                            if (encoding == ENCODING_OGG) SttEndpointTestOutcome.ACCEPTED
                            else SttEndpointTestOutcome.REFUSED
                        // #354 decision 3/9: one call, both dimensions, only
                        // after a confirmed success (also after the WAV
                        // fallback — encoding is not a learned dimension).
                        ladderKnowledge.rememberShape(
                            config.baseUrl,
                            config.model,
                            LearnedSttShape(
                                responseFormat = shape.responseFormat,
                                promptRefused = !shape.prompt
                            )
                        )
                        return SttEndpointTestResult(
                            cells = cells.toMap(),
                            acceptedFormat = shape.responseFormat,
                            encoding = encoding,
                            responseFields = responseFields(run.response),
                            transcript = run.response.text,
                            latencyMs = run.receivedAtMs - run.sentAtMs,
                            testedAtMs = nowMs()
                        )
                    }

                    is RungOutcome.Refused -> {
                        lastFailure = outcome.failure
                        val next = SttLadderPolicy.next(
                            shape,
                            outcome.failure.httpCode,
                            outcome.failure.failure
                        )
                        if (next == null) {
                            // every rung of this encoding is refused twice
                            if (encoding == ENCODING_OGG) {
                                cells[CELL_FORMAT_OGG] = SttEndpointTestOutcome.REFUSED
                            }
                            break
                        }
                        shape = next
                    }

                    is RungOutcome.Aborted -> {
                        // Confirmed refusals (only `format_ogg` after an
                        // exhausted OGG walk) stay `refused`; every cell not
                        // reached stays `not_tested`.
                        return failureResult(cells, outcome.failure)
                    }
                }
            }
        }

        // Both encodings exhausted: a total failure, every cell refused.
        cells[CELL_RESPONSE_FORMAT_JSON] = SttEndpointTestOutcome.REFUSED
        cells[CELL_PARAM_PROMPT] = SttEndpointTestOutcome.REFUSED
        cells[CELL_FORMAT_OGG] = SttEndpointTestOutcome.REFUSED
        val failure = lastFailure
            ?: SttRequestRunner.SttRequestException("unknown STT failure")
        return failureResult(cells, failure)
    }

    /**
     * One rung: send the pinned [shape] once; on a refusal repeat the SAME
     * rung once (a spurious 400 confirmed away). Any other failure aborts.
     */
    private suspend fun attemptRung(
        audioFile: File,
        config: SttProviderConfig,
        prompt: String,
        shape: SttRequestShape
    ): RungOutcome {
        val first = runner.run(
            audioFile = audioFile,
            config = config,
            prompt = prompt,
            pinnedShape = shape
        )
        first.getOrNull()?.let { return RungOutcome.Accepted(it) }
        val firstFailure = failureOf(first)
        if (!SttLadderPolicy.isRefusal(firstFailure.httpCode, firstFailure.failure)) {
            return RungOutcome.Aborted(firstFailure)
        }
        val repeat = runner.run(
            audioFile = audioFile,
            config = config,
            prompt = prompt,
            pinnedShape = shape
        )
        repeat.getOrNull()?.let { return RungOutcome.Accepted(it) }
        val repeatFailure = failureOf(repeat)
        if (!SttLadderPolicy.isRefusal(repeatFailure.httpCode, repeatFailure.failure)) {
            return RungOutcome.Aborted(repeatFailure)
        }
        return RungOutcome.Refused(repeatFailure)
    }

    private fun failureOf(result: Result<SttRequestRunner.RunResult>): SttRequestRunner.SttRequestException =
        result.exceptionOrNull() as? SttRequestRunner.SttRequestException
            ?: SttRequestRunner.SttRequestException("unknown STT failure")

    /** Rung 1 = `verbose_json` + prompt, 2 = `json` + prompt, 3 = `json` alone. */
    private fun rungOf(shape: SttRequestShape): Int = when {
        shape.responseFormat == SttRequestShape.VERBOSE_JSON && shape.prompt -> 1
        shape.prompt -> 2
        else -> 3
    }

    /**
     * The fields the app can see after parsing [response]: always `text`,
     * plus `language` when the response carried one, sorted (#354 decision 4).
     */
    private fun responseFields(response: SttResponse): List<String> =
        listOfNotNull(
            "text",
            response.language?.let { "language" }
        ).sorted()

    private fun failureResult(
        cells: Map<String, SttEndpointTestOutcome>,
        failure: SttRequestRunner.SttRequestException
    ): SttEndpointTestResult = SttEndpointTestResult(
        cells = cells.toMap(),
        testedAtMs = nowMs(),
        failure = failure.failure.name,
        errorMessage = failure.message
    )

    companion object {

        /** #354 decision 5: the neutral conditioning sentence of the test. */
        const val DEFAULT_PROMPT = "The quick brown fox jumps over the lazy dog."

        const val CELL_RESPONSE_FORMAT_JSON = "response_format_json"
        const val CELL_PARAM_PROMPT = "param_prompt"
        const val CELL_FORMAT_OGG = "format_ogg"

        const val ENCODING_OGG = "ogg"
        const val ENCODING_WAV = "wav"
    }
}
