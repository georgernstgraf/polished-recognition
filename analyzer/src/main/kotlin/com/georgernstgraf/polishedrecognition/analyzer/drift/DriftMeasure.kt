package com.georgernstgraf.polishedrecognition.analyzer.drift

import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Auth
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.FixtureInfo
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Fixtures
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.HttpResult
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Labels
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Ledger
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.MatrixCell
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.MatrixCells
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.PROBE_GSON
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Pricing
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProbeConstants
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProbeHttp
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProbeRedaction
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProcessRunner
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.ProviderEndpoints
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Providers
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.Runner
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.baseRecord
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.buildMultipart
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.deriveEndpointLabel
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.errorClass
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.extractErrorText
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.responseFieldsOf
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.roundTo
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.textSampleOf
import com.georgernstgraf.polishedrecognition.analyzer.sttprobe.usageCostFromBody
import com.georgernstgraf.polishedrecognition.audio.AudioDuration
import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.Locale

/**
 * #356/#363: the live measurement (`LiveMeasure` port) of the baseline cells
 * of `analyzer drift` / `fingerprint --diff`: `endpoint_existence`,
 * `error_unknown_model` (3 s slice), the `*_bound` probes (300 s OGG / 25 MiB
 * WAV) and the 15 matrix axes (OpenRouter derived response_format on
 * `format_ogg`/`error_bad_format`).
 */
class DriftMeasure(
    private val workDir: Path,
    private val baseline: Map<FingerprintKey, FingerprintCell>,
    private val auth: Auth,
    private val timeout: Double = ProbeConstants.DEFAULT_TIMEOUT,
    budgetUsd: Double = 5.0,
    private val http: ProbeHttp = ProbeHttp(),
    private val endpoints: ProviderEndpoints = ProviderEndpoints(),
    private val runner: Runner = ProcessRunner()
) {

    private data class SentAudio(
        val data: ByteArray,
        val contentType: String,
        val durationS: Double
    )

    private data class EndpointProbe(
        val base: String,
        val controlStatus: Int?,
        val controlErrorText: String?,
        val httpStatus: Int?,
        val elapsedMs: Int?,
        val classification: String,
        val errorClass: String?,
        val errorText: String?,
        val note: String,
        val credentialKind: String
    )

    private val ledger = Ledger(workDir, budgetUsd)
    private val pricing = Pricing(workDir)
    private val audioDir: Path = workDir.resolve("audio")
    private val work: Path = audioDir.resolve("limits")
    private val cells: Map<String, MatrixCell> = MatrixCells.byAxis()
    private val fixtures: Map<String, FixtureInfo>
    private val pcm16: ByteArray = Fixtures.probePcm()
    private val tokens = mutableMapOf<String, Pair<String?, String?>>()
    private var sliceFixture: FixtureInfo? = null

    init {
        Files.createDirectories(audioDir)
        val probeWav = Fixtures.probeWavBytes()
        val probeOgg = Fixtures.probeOggBytes()
        val badBytes = Fixtures.badWavBytes()
        val badPath = audioDir.resolve("bad.wav")
        if (!Files.exists(badPath)) Files.write(badPath, badBytes)
        val oggProbePath = audioDir.resolve("probe.ogg")
        if (!Files.exists(oggProbePath)) Files.write(oggProbePath, probeOgg)
        val oggDuration = AudioDuration.estimateMs(oggProbePath.toFile())?.let { it / 1000.0 }
        val wavDuration = Fixtures.wavParams(probeWav).second
        val (wavName, wavType) = MatrixCells.FIXTURE_MEDIA.getValue("wav")
        val (oggName, oggType) = MatrixCells.FIXTURE_MEDIA.getValue("ogg")
        val (badName, badType) = MatrixCells.FIXTURE_MEDIA.getValue("bad")
        fixtures = mapOf(
            "wav" to Fixtures.fixtureInfo("wav", probeWav, wavDuration, wavName, wavType),
            "ogg" to Fixtures.fixtureInfo("ogg", probeOgg, oggDuration, oggName, oggType),
            "bad" to Fixtures.fixtureInfo("bad", badBytes, null, badName, badType, badPath)
        )
    }

    private fun tokenFor(provider: String): Pair<String?, String?> =
        tokens.getOrPut(provider) { auth.credentialFor(provider) }

    /**
     * Fresh measurement of one baseline cell; returns its canonical
     * [FingerprintCell]. Records land in `<work>/fingerprint.jsonl` /
     * `<work>/limits.jsonl` and the `<work>/ledger.json`.
     */
    fun measure(key: FingerprintKey): FingerprintCell {
        val provider = key.provider
        val model = key.model
        val axis = key.axis
        val (token, kind) = tokenFor(provider)
        if (token == null) {
            return recordNotMeasured(
                provider, model, axis, Labels.NOT_MEASURED_NO_KEY,
                "no credential in auth file"
            )
        }
        if (axis == "endpoint_existence") {
            val probed = probeEndpointExistence(provider, token, kind ?: "api", timeout)
            val record = baseRecord(
                run = "fingerprint", provider = provider, axis = "endpoint_existence",
                encoding = "none",
                httpStatus = probed.httpStatus, elapsedMs = probed.elapsedMs,
                classification = probed.classification,
                errorClass = probed.errorClass, errorText = probed.errorText,
                cost = 0.0, costSource = "free", note = probed.note,
                extra = linkedMapOf(
                    "controlStatus" to probed.controlStatus,
                    "controlErrorText" to probed.controlErrorText,
                    "credentialKind" to probed.credentialKind,
                    "baseUrl" to probed.base
                )
            )
            ledger.append("fingerprint.jsonl", record)
            return Fingerprint.measurementTuple(record)
        }
        if (axis == "error_unknown_model") {
            // A 3 s slice of the probe matches the baseline's 3 s fixture so
            // the cost estimate and the request agree.
            val fixture = probeSlice(3.0)
            val estimate = pricing.estimate(
                provider, ProbeConstants.PROBE_MODEL, fixture.durationS ?: 3.0
            )
            if (!ledger.canSpend(estimate)) {
                return recordNotMeasured(
                    provider, model, axis, Labels.NOT_MEASURED_BUDGET,
                    "budget cap reached before request"
                )
            }
            val params = MatrixCells.params("response_format" to "verbose_json")
            val (result, encoding) = sendCell(
                provider, ProbeConstants.PROBE_MODEL, "multipart",
                listOf("response_format" to "verbose_json"), params,
                fixture, token, timeout
            )
            val status = result.status
            val usageCost = if (status == 200) usageCostFromBody(result.body) else null
            val cost: Double
            val source: String
            if (status == 200) {
                cost = usageCost ?: estimate
                source = if (usageCost != null) "usage.cost" else "estimate"
            } else {
                cost = 0.0
                source = "none"
            }
            val record = baseRecord(
                run = "fingerprint", provider = provider, model = ProbeConstants.PROBE_MODEL,
                axis = "error_unknown_model", encoding = encoding, format = "wav",
                bytes = fixture.bytes, durationS = fixture.durationS,
                params = params,
                httpStatus = status, elapsedMs = result.elapsedMs,
                classification = classificationFor(status),
                errorClass = errorClass(status, result.error),
                errorText = if (result.error != null) ProbeRedaction.redact(result.error)
                else if (status != 200) extractErrorText(result.body) else null,
                usageCost = usageCost, cost = cost, costSource = source
            )
            ledger.append("fingerprint.jsonl", record)
            return Fingerprint.measurementTuple(record)
        }
        if (axis == "limit_duration_bound" || axis == "limit_bytes_bound") {
            val baseAxis = axis.removeSuffix("_bound")
            val rf = Fingerprint.derivedResponseFormat(baseline, provider, model)
            val record = if (axis == "limit_duration_bound") {
                boundProbe(
                    label = "audio.ogg", provider = provider, model = model, token = token,
                    axis = baseAxis,
                    value = ProbeConstants.UPPER_BOUND_SECONDS,
                    valueText = "${ProbeConstants.UPPER_BOUND_SECONDS}",
                    send = { seconds -> sendDuration(seconds) },
                    timeout = timeout, rf = rf, quiet = true
                )
            } else {
                boundProbe(
                    label = "audio.wav", provider = provider, model = model, token = token,
                    axis = baseAxis,
                    value = ProbeConstants.UPPER_BOUND_BYTES.toDouble(),
                    valueText = "${ProbeConstants.UPPER_BOUND_BYTES}",
                    send = { bytes -> sendBytes(bytes) },
                    timeout = timeout, rf = rf, quiet = true
                )
            }
            return Fingerprint.measurementTuple(record)
        }
        val cell = cells[axis]
            ?: throw IllegalStateException("${Providers.PROG}: unknown matrix axis $axis")
        var fields = cell.fields
        var params = cell.params
        if (provider == "openrouter" && (axis == "format_ogg" || axis == "error_bad_format")) {
            val rf = Fingerprint.derivedResponseFormat(baseline, provider, model)
            fields = listOf("response_format" to rf)
            params = MatrixCells.params("response_format" to rf)
        }
        val fixture = fixtures.getValue(cell.fixture)
        val estimate = pricing.estimate(provider, model, fixture.durationS ?: 3.0)
        if (!ledger.canSpend(estimate)) {
            return recordNotMeasured(
                provider, model, axis, Labels.NOT_MEASURED_BUDGET,
                "budget cap reached before request"
            )
        }
        val (result, encoding) = sendCell(
            provider, model, cell.kind, fields, params, fixture, token, timeout
        )
        val record = matrixCellRecord(
            "fingerprint", provider, model, axis, fixture, params, result, encoding, estimate
        )
        ledger.append("fingerprint.jsonl", record)
        return Fingerprint.measurementTuple(record)
    }

    private fun recordNotMeasured(
        provider: String,
        model: String?,
        axis: String,
        classification: String,
        note: String
    ): FingerprintCell {
        val record = baseRecord(
            run = "fingerprint", provider = provider, model = model, axis = axis,
            encoding = "none", classification = classification, errorClass = "config",
            cost = 0.0, costSource = "none", note = note
        )
        ledger.append("fingerprint.jsonl", record)
        return Fingerprint.measurementTuple(record)
    }

    private fun classificationFor(status: Int?): String = when (status) {
        200 -> Labels.OK
        null -> "network error"
        else -> "http $status"
    }

    private fun sendCell(
        provider: String,
        model: String,
        kind: String,
        fields: List<Pair<String, String>>,
        params: JsonObject,
        fixture: FixtureInfo,
        token: String,
        timeout: Double
    ): Pair<HttpResult, String> {
        val url = endpoints.transcriptionUrl(provider)
        if (kind == "multipart") {
            val allFields = listOf("model" to model) + fields
            val multipart = buildMultipart(
                allFields,
                com.georgernstgraf.polishedrecognition.analyzer.sttprobe.FilePart(
                    "file", fixture.filename, fixture.contentType, fixture.data
                )
            )
            val result = http.requestWithRetry("POST", url, token, multipart.body, multipart.contentType, timeout)
            return result to "multipart"
        }
        val payload = JsonObject()
        payload.addProperty("model", model)
        val inputAudio = JsonObject()
        inputAudio.addProperty("data", Base64.getEncoder().encodeToString(fixture.data))
        val format = params.get("format")?.let {
            if (it.isJsonPrimitive) it.asString else null
        } ?: "wav"
        inputAudio.addProperty("format", format)
        payload.add("input_audio", inputAudio)
        val body = PROBE_GSON.toJson(payload).toByteArray(Charsets.UTF_8)
        val result = http.requestWithRetry("POST", url, token, body, "application/json", timeout)
        return result to "json"
    }

    private fun matrixCellRecord(
        run: String,
        provider: String,
        model: String,
        axis: String,
        fixture: FixtureInfo,
        params: JsonObject,
        result: HttpResult,
        encoding: String,
        estimate: Double
    ): JsonObject {
        val status = result.status
        val body = result.body
        val usageCost = if (status == 200) usageCostFromBody(body) else null
        val cost: Double
        val source: String
        if (status == 200) {
            cost = usageCost ?: estimate
            source = if (usageCost != null) "usage.cost" else "estimate"
            pricing.calibrate(provider, model, usageCost, fixture.durationS)
        } else {
            cost = 0.0
            source = "none"
        }
        return baseRecord(
            run = run, provider = provider, model = model, axis = axis,
            encoding = encoding, format = fixture.key, bytes = fixture.bytes,
            durationS = fixture.durationS, params = params,
            httpStatus = status, elapsedMs = result.elapsedMs,
            classification = classificationFor(status),
            errorClass = errorClass(status, result.error),
            errorText = if (result.error != null) ProbeRedaction.redact(result.error)
            else if (status != 200) extractErrorText(body) else null,
            responseFields = if (status == 200) responseFieldsOf(body) else null,
            usageCost = usageCost, cost = cost, costSource = source,
            note = if (status == 200) textSampleOf(body) else null
        )
    }

    private fun limitRequest(
        provider: String,
        model: String,
        token: String,
        filename: String,
        contentType: String,
        data: ByteArray,
        timeout: Double,
        rf: String
    ): HttpResult {
        val fields = listOf("model" to model, "response_format" to rf)
        val multipart = buildMultipart(
            fields,
            com.georgernstgraf.polishedrecognition.analyzer.sttprobe.FilePart(
                "file", filename, contentType, data
            )
        )
        return http.requestWithRetry(
            "POST", endpoints.transcriptionUrl(provider), token,
            multipart.body, multipart.contentType, timeout
        )
    }

    private fun boundProbe(
        label: String,
        provider: String,
        model: String,
        token: String,
        axis: String,
        value: Double,
        valueText: String,
        send: (Double) -> SentAudio,
        timeout: Double,
        rf: String,
        quiet: Boolean
    ): JsonObject {
        val sent = send(value)
        val estimate = pricing.estimate(provider, model, sent.durationS)
        val format = if ("duration" in axis) "ogg" else "wav"
        if (!ledger.canSpend(estimate)) {
            val record = baseRecord(
                run = "limits", provider = provider, model = model, axis = axis + "_bound",
                encoding = "multipart", format = format, bytes = sent.data.size,
                durationS = roundTo(sent.durationS, 2),
                params = MatrixCells.params("response_format" to rf),
                classification = Labels.NOT_MEASURED_BUDGET,
                cost = 0.0, costSource = "none",
                note = "budget cap reached before request"
            )
            ledger.append("limits.jsonl", record)
            return record
        }
        val result = limitRequest(
            provider, model, token, label, sent.contentType, sent.data, timeout, rf
        )
        val status = result.status
        val usage = if (status == 200) usageCostFromBody(result.body) else null
        val ok = status == 200
        val cost = if (ok) (usage ?: estimate) else 0.0
        val source = if (ok) (if (usage != null) "usage.cost" else "estimate") else "none"
        if (ok) pricing.calibrate(provider, model, usage, sent.durationS)
        val record = baseRecord(
            run = "limits", provider = provider, model = model, axis = axis + "_bound",
            encoding = "multipart", format = format, bytes = sent.data.size,
            durationS = roundTo(sent.durationS, 2),
            params = MatrixCells.params("response_format" to rf),
            httpStatus = status, elapsedMs = result.elapsedMs,
            classification = classificationFor(status),
            errorClass = errorClass(status, result.error),
            errorText = if (result.error != null) ProbeRedaction.redact(result.error)
            else if (!ok) extractErrorText(result.body) else null,
            responseFields = if (ok) responseFieldsOf(result.body) else null,
            usageCost = usage, cost = cost, costSource = source,
            note = "upper bound probe at $valueText"
        )
        ledger.append("limits.jsonl", record)
        if (!quiet) println("limits $provider/$model/${axis}_bound: -> $status")
        return record
    }

    private fun sendDuration(seconds: Double): SentAudio {
        Files.createDirectories(work)
        val stem = String.format(Locale.ROOT, "dur_%.1fs", seconds)
        val wavPath = work.resolve("$stem.wav")
        val oggPath = work.resolve("$stem.ogg")
        if (!Files.exists(oggPath)) {
            Files.write(wavPath, Fixtures.wavBytesForDuration(seconds, pcm16))
            Fixtures.encodeOgg(wavPath, oggPath, runner)
        }
        return SentAudio(Files.readAllBytes(oggPath), "audio/ogg", seconds)
    }

    private fun sendBytes(nbytes: Double): SentAudio {
        val data = Fixtures.wavBytesOf(nbytes.toInt(), pcm16)
        return SentAudio(data, "audio/wav", data.size / 96000.0)
    }

    private fun probeSlice(seconds: Double = 3.0): FixtureInfo {
        sliceFixture?.let { return it }
        val data = Fixtures.wavBytesForDuration(seconds, pcm16)
        val path = audioDir.resolve(
            String.format(Locale.ROOT, "probe_slice_%.0fs.wav", seconds)
        )
        Files.createDirectories(path.parent)
        Files.write(path, data)
        val (name, type) = MatrixCells.FIXTURE_MEDIA.getValue("wav")
        val info = Fixtures.fixtureInfo("wav", data, seconds, name, type, path)
        sliceFixture = info
        return info
    }

    private fun probeEndpointExistence(
        provider: String,
        token: String,
        kind: String,
        timeout: Double
    ): EndpointProbe {
        val oauth = kind == "oauth"
        val base = endpoints.baseOf(provider) ?: ""
        // 1) mandatory positive control: GET {base}/models
        val control = http.endpointCall(
            oauth, "GET", endpoints.modelsUrl(provider), token,
            timeout = minOf(timeout, ProbeConstants.CONTROL_TIMEOUT)
        )
        val controlStatus = control.status
        val controlText = if (control.error != null) ProbeRedaction.redact(control.error)
        else extractErrorText(control.body)
        var probeStatus: Int? = null
        var probeElapsed: Int? = null
        var probeText: String? = null
        var probeError: String? = null
        val note: String
        if (oauth && controlStatus != 200) {
            note = "OAuth credential: probe skipped (control call not 200)"
        } else {
            val probe = http.endpointCall(
                oauth, "POST", endpoints.transcriptionUrl(provider), token,
                data = ByteArray(0), contentType = "text/plain",
                timeout = ProbeConstants.CONTROL_TIMEOUT
            )
            probeStatus = probe.status
            probeElapsed = probe.elapsedMs
            probeError = probe.error
            probeText = if (probe.error != null) ProbeRedaction.redact(probe.error)
            else extractErrorText(probe.body)
            note = "structurally invalid POST (empty body, no file part)"
        }
        val label = deriveEndpointLabel(controlStatus, probeStatus, oauth = oauth)
        return EndpointProbe(
            base = base,
            controlStatus = controlStatus,
            controlErrorText = controlText,
            httpStatus = probeStatus,
            elapsedMs = probeElapsed,
            classification = label,
            errorClass = if (probeStatus != null || probeError != null) {
                errorClass(probeStatus, probeError)
            } else {
                null
            },
            errorText = probeText,
            note = note,
            credentialKind = kind
        )
    }
}
