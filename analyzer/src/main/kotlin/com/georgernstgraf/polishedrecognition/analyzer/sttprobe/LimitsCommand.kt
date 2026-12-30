package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.google.gson.JsonObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

/**
 * #356/#366 (S4): `analyzer stt-probe limits` — port of `cmd_limits`: the
 * byte and duration limit search up to the confirmed bounds.
 *
 * Targets: `openrouter` (`openai/whisper-large-v3-turbo`,
 * `qwen/qwen-audio-3.1-asr-flash`) and `groq` (`whisper-large-v3-turbo`,
 * `whisper-large-v3`), restricted by `--model`. `--bound-only` sends only the
 * two `*_bound` probes at exactly the confirmed upper bounds (300 s OGG /
 * 25 MiB WAV); otherwise each target bisects duration (`low = min(10, max)`,
 * `high = max`, mid rounded to 0.1, tol `max(10, 5 %)`) and bytes (`low =
 * 200 000`, `high = 25 MiB`, integer mid, tol `1 000 000`) with a per-step
 * budget check and summary records. OpenRouter's `response_format` follows
 * the catalog snapshot (`limit_response_format`).
 *
 * Inputs: the external fixture contract `<out>/audio/clip_3s.{wav,48k.wav,
 * ogg,mp3}` + `bad.wav` (`requireFixtures`, read-only, espeak-ng+ffmpeg
 * provenance); the generated search files live under `<out>/audio/limits/`
 * (WavWriter + ffmpeg libopus 24 kbps). Output: `<out>/limits.jsonl` + ledger.
 */
internal object LimitsCommand {

    private const val NO_ACCEPTED_SIZE = "not measured (no accepted size)"

    private val TARGETS: Map<String, List<String>> = linkedMapOf(
        "openrouter" to listOf("openai/whisper-large-v3-turbo", "qwen/qwen-audio-3.1-asr-flash"),
        "groq" to listOf("whisper-large-v3-turbo", "whisper-large-v3")
    )

    private data class SentAudio(
        val data: ByteArray,
        val contentType: String,
        val durationS: Double
    )

    fun run(args: Args, seams: SttProbeCommand.Seams): Int {
        val timeout = SttProbeCommand.timeoutOf(args, seams) ?: return 2
        val budget = SttProbeCommand.budgetOf(args, seams) ?: return 2
        val maxSecondsRaw = args.opt("max-seconds")
        val maxSeconds = if (maxSecondsRaw == null) {
            ProbeConstants.UPPER_BOUND_SECONDS
        } else {
            val parsed = maxSecondsRaw.toDoubleOrNull()
            if (parsed == null) {
                seams.printErr("${Providers.PROG}: invalid --max-seconds $maxSecondsRaw")
                return 2
            }
            parsed
        }
        val out = SttProbeCommand.outOf(args)
        try {
            Files.createDirectories(out)
            val paths = try {
                Fixtures.requireFixtures(out)
            } catch (e: IllegalStateException) {
                seams.printErr(e.message ?: "${Providers.PROG}: missing audio fixtures")
                return 2
            }
            val auth = try {
                Auth.load(seams.authPath)
            } catch (e: Exception) {
                seams.printErr(
                    ProbeRedaction.redact(e.message ?: "${Providers.PROG}: missing credentials file")!!
                )
                return 2
            }
            val ledger = Ledger(out, budget)
            val pricing = Pricing(out)
            val maxBytes = ProbeConstants.UPPER_BOUND_BYTES
            val pcm16 = Fixtures.pcmFrames(paths.getValue("wav"))
            val pcm48 = Fixtures.pcmFrames(paths.getValue("wav48"))
            val work = out.resolve("audio").resolve("limits")
            Files.createDirectories(work)

            val sendDuration: (Double) -> SentAudio = { midSeconds ->
                sendDuration(midSeconds, work, pcm16, seams.runner)
            }
            val sendBytes: (Double) -> SentAudio = { midBytes ->
                sendBytes(midBytes.toInt(), pcm48)
            }
            val only = (args.opt("model") ?: "").split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            for ((provider, models) in TARGETS) {
                val (token, _) = auth.credentialFor(provider)
                if (token == null) {
                    seams.print("limits $provider: no credential — skipped")
                    continue
                }
                for (model in models) {
                    if (only.isNotEmpty() && model !in only) continue
                    val rf = MatrixCommand.limitResponseFormat(out, provider, model)
                    if (args.flag("bound-only")) {
                        seams.print("limits $provider/$model: bound probes only (response_format=$rf)")
                        boundProbe(
                            "audio.ogg", provider, model, token, "limit_duration",
                            ledger, pricing, maxSeconds, maxSeconds.toString(),
                            sendDuration, timeout, rf, quiet = false, seams
                        )
                        boundProbe(
                            "audio.wav", provider, model, token, "limit_bytes",
                            ledger, pricing, maxBytes.toDouble(), maxBytes.toString(),
                            sendBytes, timeout, rf, quiet = false, seams
                        )
                        continue
                    }
                    seams.print(
                        "limits $provider/$model: duration search up to $maxSeconds s " +
                            "(response_format=$rf)"
                    )
                    runBinarySearch(
                        axis = "limit_duration", format = "ogg", label = "audio.ogg",
                        provider = provider, model = model, token = token,
                        ledger = ledger, pricing = pricing,
                        low = minOf(10.0, maxSeconds), high = maxSeconds,
                        tol = maxOf(10.0, maxSeconds * 0.05),
                        upper = ProbeConstants.UPPER_BOUND_SECONDS,
                        midFn = { lo, hi -> pythonRound((lo + hi) / 2.0, 1) },
                        midText = { it.toString() },
                        summaryField = "duration",
                        send = sendDuration, timeout = timeout, rf = rf, seams = seams
                    )
                    seams.print("limits $provider/$model: byte search up to $maxBytes bytes")
                    runBinarySearch(
                        axis = "limit_bytes", format = "wav", label = "audio.wav",
                        provider = provider, model = model, token = token,
                        ledger = ledger, pricing = pricing,
                        low = 200_000.0, high = maxBytes.toDouble(),
                        tol = 1_000_000.0,
                        upper = ProbeConstants.UPPER_BOUND_BYTES.toDouble(),
                        midFn = { lo, hi -> ((lo + hi) / 2.0).toLong().toDouble() },
                        midText = { it.toLong().toString() },
                        summaryField = "bytes",
                        send = sendBytes, timeout = timeout, rf = rf, seams = seams
                    )
                }
            }
            seams.print(
                "limits done: ledger total " +
                    "${String.format(Locale.ROOT, "%.4f", ledger.total)} USD"
            )
            return 0
        } catch (e: Exception) {
            val raw = e.message ?: e.javaClass.simpleName
            val redacted = ProbeRedaction.redact(raw) ?: raw
            seams.printErr(
                if (redacted.contains("${Providers.PROG}:")) redacted else "limits: $redacted"
            )
            return 2
        }
    }

    /**
     * CPython `round(value, digits)` for floats: half-even on the exact binary
     * value (`BigDecimal(double)`, not the shortest decimal string, which can
     * disagree on values like 137.575).
     */
    private fun pythonRound(value: Double, digits: Int): Double =
        BigDecimal(value).setScale(digits, RoundingMode.HALF_EVEN).toDouble()

    /** Port of `send_duration`: generate (cached) WAV+OGG for a bisect duration. */
    private fun sendDuration(
        midSeconds: Double,
        work: Path,
        pcm16: ByteArray,
        runner: Runner
    ): SentAudio {
        val stem = String.format(Locale.ROOT, "dur_%.1fs", midSeconds)
        val wavPath = work.resolve("$stem.wav")
        val oggPath = work.resolve("$stem.ogg")
        if (!Files.exists(oggPath)) {
            Files.write(wavPath, Fixtures.wavBytesForDuration(midSeconds, pcm16))
            Fixtures.encodeOgg(wavPath, oggPath, runner)
        }
        return SentAudio(Files.readAllBytes(oggPath), "audio/ogg", midSeconds)
    }

    /** Port of `send_bytes`: a valid 48 kHz WAV of exactly `midBytes` bytes. */
    private fun sendBytes(midBytes: Int, pcm48: ByteArray): SentAudio {
        val data = Fixtures.wavBytesOf(midBytes, pcm48)
        return SentAudio(data, "audio/wav", data.size / 96_000.0)
    }

    /** Port of `_limit_request`: multipart `model` + `response_format` + file part. */
    private fun limitRequest(
        provider: String,
        model: String,
        token: String,
        filename: String,
        contentType: String,
        data: ByteArray,
        timeout: Double,
        rf: String,
        seams: SttProbeCommand.Seams
    ): HttpResult {
        val fields = listOf("model" to model, "response_format" to rf)
        val multipart = buildMultipart(
            fields,
            FilePart("file", filename, contentType, data)
        )
        return seams.http.requestWithRetry(
            "POST", seams.endpoints.transcriptionUrl(provider), token,
            multipart.body, multipart.contentType, timeout
        )
    }

    /** Port of `_run_binary_search`: bisect [low, high] on accepted/rejected. */
    private fun runBinarySearch(
        axis: String,
        format: String,
        label: String,
        provider: String,
        model: String,
        token: String,
        ledger: Ledger,
        pricing: Pricing,
        low: Double,
        high: Double,
        tol: Double,
        upper: Double,
        midFn: (Double, Double) -> Double,
        midText: (Double) -> String,
        summaryField: String,
        send: (Double) -> SentAudio,
        timeout: Double,
        rf: String,
        seams: SttProbeCommand.Seams
    ) {
        var lo = low
        var hi = high
        var maxAccepted: Double? = null
        var acceptedAny = false
        while (hi - lo > tol) {
            val mid = midFn(lo, hi)
            val sent = send(mid)
            val estimate = pricing.estimate(provider, model, sent.durationS)
            if (!ledger.canSpend(estimate)) {
                ledger.append(
                    "limits.jsonl",
                    baseRecord(
                        run = "limits", provider = provider, model = model, axis = axis,
                        encoding = "multipart", format = format, bytes = sent.data.size,
                        durationS = pythonRound(sent.durationS, 2),
                        params = MatrixCells.params("response_format" to rf),
                        classification = Labels.NOT_MEASURED_BUDGET,
                        cost = 0.0, costSource = "none",
                        note = "budget cap reached before request"
                    )
                )
                break
            }
            val result = limitRequest(
                provider, model, token, label, sent.contentType, sent.data, timeout, rf, seams
            )
            val status = result.status
            val usage = if (status == 200) usageCostFromBody(result.body) else null
            val cost: Double
            val source: String
            if (status == 200) {
                cost = usage ?: estimate
                source = if (usage != null) "usage.cost" else "estimate"
                pricing.calibrate(provider, model, usage, sent.durationS)
            } else {
                cost = 0.0
                source = "none"
            }
            val ok = status == 200
            ledger.append(
                "limits.jsonl",
                baseRecord(
                    run = "limits", provider = provider, model = model, axis = axis,
                    encoding = "multipart", format = format, bytes = sent.data.size,
                    durationS = pythonRound(sent.durationS, 2),
                    params = MatrixCells.params("response_format" to rf),
                    httpStatus = status, elapsedMs = result.elapsedMs,
                    classification = if (ok) Labels.OK
                    else if (status != null) "http $status" else "network error",
                    errorClass = errorClass(status, result.error),
                    errorText = when {
                        result.error != null -> ProbeRedaction.redact(result.error)
                        status != 200 -> extractErrorText(result.body)
                        else -> null
                    },
                    responseFields = if (ok) responseFieldsOf(result.body) else null,
                    usageCost = usage, cost = cost, costSource = source,
                    note = "bisect mid=${midText(mid)}; " + (if (ok) "accepted" else "rejected")
                )
            )
            seams.print(
                "limits $provider/$model/$axis: mid=${midText(mid)} -> " +
                    SttProbeCommand.py(status)
            )
            if (ok) {
                lo = mid
                maxAccepted = mid
                acceptedAny = true
            } else {
                hi = mid
            }
        }
        val classification = when {
            !acceptedAny -> NO_ACCEPTED_SIZE
            maxAccepted != null && maxAccepted >= upper - tol -> Labels.UPPER_BOUND_REACHED
            else -> Labels.LIMIT_FOUND
        }
        val summaryNote = if (summaryField == "bytes") {
            maxAccepted?.toInt()?.toString() ?: "None"
        } else {
            maxAccepted?.toString() ?: "None"
        }
        ledger.append(
            "limits.jsonl",
            baseRecord(
                run = "limits", provider = provider, model = model,
                axis = axis + "_summary", encoding = "multipart", format = format,
                bytes = if (summaryField == "bytes") maxAccepted?.toInt() else null,
                durationS = if (summaryField == "duration") maxAccepted else null,
                params = MatrixCells.params("response_format" to rf),
                classification = classification,
                cost = 0.0, costSource = "none",
                note = "maxAccepted=$summaryNote"
            )
        )
    }

    /** Port of `_bound_probe`: one explicit request at exactly the upper bound. */
    private fun boundProbe(
        label: String,
        provider: String,
        model: String,
        token: String,
        axis: String,
        ledger: Ledger,
        pricing: Pricing,
        value: Double,
        valueText: String,
        send: (Double) -> SentAudio,
        timeout: Double,
        rf: String,
        quiet: Boolean,
        seams: SttProbeCommand.Seams
    ): JsonObject {
        val sent = send(value)
        val estimate = pricing.estimate(provider, model, sent.durationS)
        val format = if ("duration" in axis) "ogg" else "wav"
        if (!ledger.canSpend(estimate)) {
            val record = baseRecord(
                run = "limits", provider = provider, model = model, axis = axis + "_bound",
                encoding = "multipart", format = format, bytes = sent.data.size,
                durationS = pythonRound(sent.durationS, 2),
                params = MatrixCells.params("response_format" to rf),
                classification = Labels.NOT_MEASURED_BUDGET,
                cost = 0.0, costSource = "none",
                note = "budget cap reached before request"
            )
            ledger.append("limits.jsonl", record)
            return record
        }
        val result = limitRequest(
            provider, model, token, label, sent.contentType, sent.data, timeout, rf, seams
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
            durationS = pythonRound(sent.durationS, 2),
            params = MatrixCells.params("response_format" to rf),
            httpStatus = status, elapsedMs = result.elapsedMs,
            classification = if (ok) Labels.OK
            else if (status != null) "http $status" else "network error",
            errorClass = errorClass(status, result.error),
            errorText = when {
                result.error != null -> ProbeRedaction.redact(result.error)
                !ok -> extractErrorText(result.body)
                else -> null
            },
            responseFields = if (ok) responseFieldsOf(result.body) else null,
            usageCost = usage, cost = cost, costSource = source,
            note = "upper bound probe at $valueText"
        )
        ledger.append("limits.jsonl", record)
        if (!quiet) {
            seams.print(
                "limits $provider/$model/${axis}_bound: -> ${SttProbeCommand.py(status)}"
            )
        }
        return record
    }
}
