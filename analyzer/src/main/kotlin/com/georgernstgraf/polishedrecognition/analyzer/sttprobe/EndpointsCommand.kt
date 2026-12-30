package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.analyzer.Args
import java.nio.file.Files

/**
 * #356/#364: `analyzer stt-probe endpoints` — port of `cmd_endpoints` and
 * `probe_endpoint_existence`: per provider from the credential file (all
 * providers in auth order / `PROVIDER_ORDER`), a free existence probe with a
 * mandatory positive control (`GET {base}/models`), then a structurally
 * invalid `POST {base}/audio/transcriptions` (empty body, `text/plain`).
 * OAuth entries are single-shot: the probe is sent only after a 200 control.
 * Writes `endpoints.jsonl` rows and ledger prints.
 */
internal object EndpointsCommand {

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

    fun run(args: Args, seams: SttProbeCommand.Seams): Int {
        val timeout = SttProbeCommand.timeoutOf(args, seams) ?: return 2
        val budget = SttProbeCommand.budgetOf(args, seams) ?: return 2
        val out = SttProbeCommand.outOf(args)
        Files.createDirectories(out)
        val auth = try {
            Auth.load(seams.authPath)
        } catch (e: Exception) {
            seams.printErr(ProbeRedaction.redact(e.message ?: "${Providers.PROG}: missing credentials file")!!)
            return 2
        }
        val ledger = Ledger(out, budget)
        val authOrder = auth.providers()
        val providers = mutableListOf<String>()
        for (provider in Providers.ORDER) if (provider in authOrder) providers.add(provider)
        for (provider in authOrder) if (provider !in providers) providers.add(provider)

        for (provider in providers) {
            val base = seams.endpoints.baseOf(provider)
            if (base == null) {
                ledger.append(
                    "endpoints.jsonl",
                    baseRecord(
                        run = "endpoints", provider = provider,
                        axis = "endpoint_existence", encoding = "none",
                        classification = Labels.NOT_CHECKED, errorClass = "config",
                        note = "no base URL known"
                    )
                )
                continue
            }
            val (token, kind) = auth.credentialFor(provider)
            if (token == null) {
                ledger.append(
                    "endpoints.jsonl",
                    baseRecord(
                        run = "endpoints", provider = provider,
                        axis = "endpoint_existence", encoding = "none",
                        classification = Labels.NOT_MEASURED_NO_KEY, errorClass = "config",
                        note = "no credential in auth file"
                    )
                )
                continue
            }
            val probed = probeEndpointExistence(provider, token, kind ?: "api", timeout, seams)
            val record = baseRecord(
                run = "endpoints", provider = provider, axis = "endpoint_existence",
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
            ledger.append("endpoints.jsonl", record)
            seams.print(
                "endpoints ${provider.padEnd(18)} control=${SttProbeCommand.py(probed.controlStatus)} " +
                    "probe=${SttProbeCommand.py(probed.httpStatus)} -> ${probed.classification}"
            )
        }
        return 0
    }

    private fun probeEndpointExistence(
        provider: String,
        token: String,
        kind: String,
        timeout: Double,
        seams: SttProbeCommand.Seams
    ): EndpointProbe {
        val oauth = kind == "oauth"
        val base = seams.endpoints.baseOf(provider) ?: ""
        // 1) mandatory positive control: GET {base}/models (single-shot for OAuth)
        val control = seams.http.endpointCall(
            oauth, "GET", seams.endpoints.modelsUrl(provider), token,
            timeout = minOf(timeout, ProbeConstants.CONTROL_TIMEOUT)
        )
        val controlStatus = control.status
        val controlText = if (control.error != null) {
            ProbeRedaction.redact(control.error)
        } else {
            extractErrorText(control.body)
        }

        // 2) probe: POST {base}/audio/transcriptions with a structurally invalid
        //    body (empty body, text/plain) — never a valid request; for OAuth
        //    only after a 200 control (the N9 rule).
        var probeStatus: Int? = null
        var probeElapsed: Int? = null
        var probeText: String? = null
        var probeError: String? = null
        val note: String
        if (oauth && controlStatus != 200) {
            note = "OAuth credential: probe skipped (control call not 200)"
        } else {
            val probe = seams.http.endpointCall(
                oauth, "POST", seams.endpoints.transcriptionUrl(provider), token,
                data = ByteArray(0), contentType = "text/plain",
                timeout = ProbeConstants.CONTROL_TIMEOUT
            )
            probeStatus = probe.status
            probeElapsed = probe.elapsedMs
            probeError = probe.error
            probeText = if (probe.error != null) {
                ProbeRedaction.redact(probe.error)
            } else {
                extractErrorText(probe.body)
            }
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
