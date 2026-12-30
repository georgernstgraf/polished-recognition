package com.georgernstgraf.polishedrecognition.pipeline

import com.georgernstgraf.polishedrecognition.api.OpenAiSttApiService
import com.georgernstgraf.polishedrecognition.api.dto.SttResponse
import com.georgernstgraf.polishedrecognition.audio.AudioDuration
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.google.gson.GsonBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

/**
 * Runs ONE STT request for one audio file with the #116 retry policy, refined
 * by the #183 failure classification: up to [MAX_ATTEMPTS] attempts, retried
 * only while the failure class allows it (see [attemptsFor]) —
 *
 * - **[SttFailure.TRANSIENT]** (IOException/timeouts, 408, 429, 5xx) backs off
 *   and retries, honouring `Retry-After` up to [maxRetryWaitMs] per wait and
 *   [maxTotalWaitMs] per request.
 * - **[SttFailure.AUTH]** (401/403), **[SttFailure.BUDGET]** (#75: a 4xx whose
 *   body names a spend/quota wall), **[SttFailure.TERMINAL]** (other 4xx) and
 *   **[SttFailure.PROTOCOL]** (2xx without a transcript, undecodable body) get
 *   exactly ONE request: a dead token must not be hammered, a budget cannot
 *   clear by asking again, a broken envelope breaks the same way twice (#183
 *   repeated PROTOCOL once; #75 cut it to one attempt because the class has
 *   never occurred in the logs and the manual Retry STT covers a glitch).
 *
 * #75: on a non-2xx the provider's own error body is read (capped) and parsed
 * ([ProviderError]) — its sentence becomes part of the user-visible message and
 * its `type`/`code` decide BUDGET. `SttRequestException` carries the parsed
 * error and the limits-only response headers, so the transcriber can record
 * them in the bundle without re-reading anything.
 *
 * #186: when [isOnline] says the device has no validated network, [run] returns
 * a [SttFailure.OFFLINE] failure WITHOUT a request and without any evidence
 * record — "saved for later", not "failed". A connection that dies mid-request
 * re-reads the same gate, so a genuine outage is recorded as OFFLINE while any
 * other exception keeps its #183 class. #337: the gate receives the target
 * `baseUrl` and is endpoint-aware (loopback and LAN targets pass while the
 * device is offline) — so an `IOException` against such a target is the
 * #183 `TRANSIENT` (3 attempts, 1 s / 2 s backoff), never `OFFLINE`.
 *
 * #246: a second gate, [canReach], covers Android 17's `ACCESS_LOCAL_NETWORK`:
 * a LAN target (non-loopback private range) without the grant returns a
 * [SttFailure.LOCAL_NETWORK] failure — again without a request and without an
 * evidence record. Public and loopback targets always pass (fail-open).
 *
 * #346 / #350: both fallback rungs share ONE pure decision
 * ([SttLadderPolicy]): any HTTP 400 classified TERMINAL steps the request
 * shape down — wording-independent, format rung first (`verbose_json` →
 * `json`), then the prompt rung (drop the prompt once on `json`). A rung
 * retry costs no backoff, is the next attempt within [MAX_ATTEMPTS] and
 * writes no knowledge; [SttLadderKnowledge] is written only when the request
 * of that rung succeeds. The result reports [RunResult.promptRefused]
 * (success) or [SttRequestException.promptRefused] (a failure after the
 * prompt rung). Since #355 the starting shape comes from [startingShape]
 * (learned → shipped default → richest); the runner and the callers use it.
 *
 * Writes two evidence streams:
 * - `stt-upload.json` (unchanged #115 semantics): pre-send proof that the
 *   request went out, with size/model/endpoint — on a read-timeout no
 *   response ever arrives, so this is the only immediate proof of the send.
 *   #346: exactly ONE record per [run] (a prompt retry is no second run).
 * - `stt-latency.json` (new, #116): one completion record PER ATTEMPT with
 *   the audio duration (`durationMs`, parsed via [AudioDuration]), HTTP
 *   code, elapsed time and failure class. This is the Phase 2 per-provider
 *   latency-profile input (robust fit of t(S) ≈ a + b·S → auto fragment
 *   size) and closes the #64 evidence gap ("&gt;2 min per
 *   600-s chunk" was neither provable nor refutable from the old logs).
 *   #75 adds a LIMITS-ONLY header block (`retry-after`, `x-ratelimit-*`) and
 *   the provider's parsed refusal — on the success path too, so a session can
 *   be read after the fact ("how much budget was left at 14:12?"). Both
 *   fields are omitted when absent, so a pre-#75 record keeps its shape.
 *   #346: `attempt` numbers stay continuous (1, 2, …) across the whole
 *   ladder — the format rung and the prompt rung share the loop.
 *
 * #184 → #224: the runner receives the fragment identity (`session_id`,
 * `fragment_index`, `attempt`) and mirrors it into the LOCAL `stt-upload.json`
 * record — the wire carries none of them. #184 originally also sent them as
 * multipart fields; that serialization is reverted because schema-strict
 * OpenAI-compatible providers (Groq) answer HTTP 400 `unknown param` to any
 * extra field. A request belongs to its fragment locally, never on the wire.
 *
 * Completion records go into a dedicated rotation stream instead of extra
 * `stt-upload.json` entries: [RotatingJsonLogger] shifts history per call,
 * so two entries per request would halve the 9-slot depth of both streams.
 *
 * #215 (follow-up) / #350 / #355: the wire sends `response_format=verbose_json`
 * by default because it carries `language` in one call. A provider that refuses
 * it (HTTP 400) steps down to `json` via [SttLadderPolicy]. The starting shape
 * is resolved by [startingShape] per dimension — learned in [ladderKnowledge],
 * then the shipped default in [sttDefaults], then the richest shape — and the
 * runner sends no prompt when that shape refuses the prompt. A dimension is
 * learned only when the request of that rung succeeded (across app restarts
 * when the app's `SettingsStore` persists it). The alternate attempt keeps the
 * same prompt and audio. A `json` answer has no `language` — the pipeline
 * treats it as absent like any provider without it. Each completion record
 * carries the `responseFormat` it tried; `stt-upload` stays unchanged (field
 * omitted).
 */
class SttRequestRunner(
    private val getSttApi: (String) -> OpenAiSttApiService,
    private val logger: RotatingJsonLogger? = null,
    private val backoffMs: List<Long> = listOf(1_000L, 2_000L),
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    /**
     * Successful-completion hook (#116 Phase 2): the per-provider latency
     * profile's sample feed. Invoked on the caller's context for every
     * successful request. `durationMs` is the uploaded audio duration
     * (pre-roll included — the uploaded-size truth), `elapsedMs` this
     * single attempt's round-trip.
     */
    private val onCompletion: ((Completion) -> Unit)? = null,
    /**
     * #183: the longest a single wait may last. A `Retry-After` asking for
     * more is NOT honoured by waiting less (that is what a rate limiter
     * punishes) — the request fails instead.
     */
    private val maxRetryWaitMs: Long = MAX_RETRY_WAIT_MS,
    /** #183: the whole request's wait budget, so no server can stall the worker. */
    private val maxTotalWaitMs: Long = MAX_TOTAL_WAIT_MS,
    /**
     * #186: the network gate. A plain, non-suspending read of the LAST KNOWN
     * state — the app wires it to `ConnectivityManager`'s
     * `NET_CAPABILITY_VALIDATED`. `false` means "do not even build the
     * request": the fragment fails as [SttFailure.OFFLINE] (not an error — the
     * audio is kept and transcribed later), and no `stt-latency` record is
     * written because nothing went out. Default `true` keeps every existing
     * call site (and every test that does not care) unchanged.
     *
     * #337: receives the target `baseUrl` — the app's gate answers
     * endpoint-aware (loopback and LAN targets pass while offline, public
     * targets do not).
     */
    private val isOnline: (String) -> Boolean = { true },
    /**
     * #246: the local-network gate. Android 17 (targeting 37) refuses
     * non-loopback private-range targets unless `ACCESS_LOCAL_NETWORK` is
     * granted; the app wires this to `LocalNetworkGate.blocked(host, granted)`.
     * A `false` answer means "do not even build the request": the fragment
     * fails as [SttFailure.LOCAL_NETWORK] (not an error — the audio is kept),
     * and no `stt-upload`/`stt-latency` record is written because nothing went
     * out. Public and loopback targets always return `true` (fail-open), so
     * the default keeps every existing call site unchanged.
     */
    private val canReach: (String) -> Boolean = { true },
    /**
     * #350: learned request-shape knowledge per `(baseUrl, model)` (format and
     * prompt refusal). Public because it is the structural sharing seam:
     * `FragmentTranscriber` and `JournalReplay` default their own knowledge to
     * this instance, so every production caller shares the runner's one
     * object by construction. Default is process-local
     * ([InMemorySttLadderKnowledge]); the app passes its persistent
     * `SettingsStore`.
     */
    val ladderKnowledge: SttLadderKnowledge = InMemorySttLadderKnowledge(),
    /**
     * #346: wall-clock seam for the #148 latency pair. Defaults to the real
     * clock; tests inject a fake one to prove that the recorded window is the
     * successful attempt's alone.
     */
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    /**
     * #355: the shipped default request shapes per `(normalizedBaseUrl, model)`
     * (AFK decisions 5 and 7). Defaults to the lazily loaded `:core` resource,
     * so the app and the analyzer inherit the same defaults by construction;
     * an empty instance makes [startingShape] fall straight through to the
     * richest shape (the #354 bypass).
     */
    private val sttDefaults: SttDefaults = SttDefaults.shipped
) {

    /**
     * #355: the starting request shape for one endpoint+model pair — per
     * dimension learned shape, then the shipped default, then the richest
     * shape ([SttRequestShape]).
     *
     * #354 bypass: a runner built with an empty knowledge object
     * (`InMemorySttLadderKnowledge()`) and `SttDefaults(emptyMap())` resolves
     * to the richest shape ([SttRequestShape]()) for every pair and ignores
     * learned knowledge — the endpoint test starts there without a second
     * code path.
     */
    fun startingShape(baseUrl: String, model: String): SttRequestShape =
        SttLadderPolicy.startingShape(
            ladderKnowledge.known(baseUrl, model),
            sttDefaults.defaultFor(baseUrl, model)
        )

    /**
     * #346: the outcome of one [run] — the provider's envelope plus what the
     * runner had to do to get it and the wall clock of the successful attempt.
     */
    data class RunResult(
        /** The provider's transcript envelope (`text` non-null). */
        val response: SttResponse,
        /** True when the success required dropping a prompt the provider refused. */
        val promptRefused: Boolean,
        /** Wall clock of the SUCCESSFUL request alone (bundle #148 fields). */
        val sentAtMs: Long,
        val receivedAtMs: Long
    )

    /** Successful request measurement (#116 Phase 2 profile sample). */
    data class Completion(
        val config: SttProviderConfig,
        val mediaType: String,
        val durationMs: Long?,
        val elapsedMs: Long,
        val attempt: Int
    )

    /**
     * #353: one ladder step — the shape that failed and the shape the next
     * attempt carries. [httpCode] is the failure's HTTP code (400 on a ladder
     * step, `null` when absent).
     */
    data class Step(val from: SttRequestShape, val to: SttRequestShape, val httpCode: Int?)

    /**
     * Final failure after all attempts; [httpCode] is set for HTTP failures and
     * [failure] carries the #183 class the caller acts on (the transcriber
     * stops a session on AUTH/BUDGET, the journal marks PROTOCOL as manual
     * work). Defaults to TERMINAL: a failure nobody classified is not
     * retry-worthy.
     *
     * #75: [providerError] is the provider's parsed refusal (its own sentence
     * included) and [headers] the limits-only response headers of the LAST
     * attempt — both nullable and absent on the pre-#75 paths. **The LLM path
     * shares this carrier:** `TranscriptionPipeline` raises the same exception
     * for a refused polish call, so the polish's class (`BUDGET` included) and
     * message arrive at the user through the same values as an STT failure.
     *
     * #346: [promptRefused] is `true` only for a run that entered the prompt
     * rung (dropped a refused prompt) and failed afterwards; the callers read
     * it in the failure branch so the session flag is set as before. The
     * default keeps every other construction site (incl. the LLM failures)
     * unchanged.
     */
    class SttRequestException(
        message: String,
        val httpCode: Int? = null,
        val failure: SttFailure = SttFailure.TERMINAL,
        /** #75: the parsed error body, when the provider sent one. */
        val providerError: ProviderError? = null,
        /** #75: limits-only response headers (`retry-after`, `x-ratelimit-*`), lowercased. */
        val headers: Map<String, String>? = null,
        /** #346: the run dropped a refused prompt before this failure. */
        val promptRefused: Boolean = false,
        /**
         * #353: the failed attempt was sent at the ladder's bottom rung —
         * `response_format = json` and no prompt. Independent of the failure
         * class; the IME's hint additionally requires a TERMINAL failure.
         */
        val atBottomRung: Boolean = false
    ) : Exception(message) {

        /**
         * #75: the per-fragment limits block for the forensic bundle
         * (`session.json`), or `null` when the refusal was not an HTTP one —
         * an IOException has no body and no headers. The bundling itself is
         * the transcriber's; this is the shape, so it is testable without one.
         */
        fun rateLimitBlock(): Map<String, Any?>? {
            if (providerError == null && headers == null) return null
            return buildMap {
                httpCode?.let { put("httpCode", it) }
                providerError?.type?.let { put("type", it) }
                providerError?.message?.let { put("message", it) }
                headers?.let { put("headers", it) }
            }
        }

        /**
         * #353: the same failure carrying `atBottomRung = true` (the failed
         * attempt was sent at the ladder's bottom rung); every other field
         * carried.
         */
        fun withBottomRung(): SttRequestException =
            if (atBottomRung) this else copyWith(atBottomRung = true)

        /**
         * #353: the same failure with a message prefix — every field carried
         * (`httpCode`, `failure`, `providerError`, `headers`, `promptRefused`,
         * `atBottomRung`), so a re-wrap on the way to the IME cannot drop
         * one (plan section 4.2).
         */
        fun withMessagePrefix(prefix: String): SttRequestException =
            copyWith(message = "$prefix${message ?: ""}")

        private fun copyWith(
            message: String? = this.message,
            atBottomRung: Boolean = this.atBottomRung
        ): SttRequestException = SttRequestException(
            message ?: "",
            httpCode = httpCode,
            failure = failure,
            providerError = providerError,
            headers = headers,
            promptRefused = promptRefused,
            atBottomRung = atBottomRung
        )
    }

    /**
     * #75: how many requests a failure class is worth. [MAX_ATTEMPTS] stays the
     * hard bound (a class can never ask for more), and only TRANSIENT may use
     * all of it:
     *
     * | class | attempts | why |
     * |---|---|---|
     * | TRANSIENT | [MAX_ATTEMPTS] (3) | the same request may succeed later |
     * | BUDGET | 1 | a spend cap cannot clear between two attempts |
     * | AUTH | 1 | a dead token must not be hammered |
     * | PROTOCOL | 1 | the envelope broke; a repeat breaks the same way |
     * | TERMINAL | 1 | the request itself is refused |
     * | OFFLINE (#186) | 1 | no request is attempted; the gate returns first |
     * | LOCAL_NETWORK (#246) | 1 | no request is attempted; the LAN gate returns first |
     */
    fun attemptsFor(failure: SttFailure): Int = when (failure) {
        SttFailure.TRANSIENT -> MAX_ATTEMPTS
        SttFailure.BUDGET,
        SttFailure.AUTH,
        SttFailure.PROTOCOL,
        SttFailure.TERMINAL,
        // #186: unreachable by request — the gate returns before the attempt
        // loop. The value exists so the table stays total, and 1 is the honest
        // number for a fragment that never asked the network.
        SttFailure.OFFLINE,
        // #246: same contract — a missing grant is not cleared by asking
        // again, and the gate returns before the attempt loop.
        SttFailure.LOCAL_NETWORK -> 1
    }

    /**
     * Executes one upload. Fails fast on non-retryable errors; otherwise
     * retries up to [MAX_ATTEMPTS] total attempts, as far as the failure
     * class and the wait budget allow.
     *
     * [prompt] (#117): optional Whisper conditioning prompt — the tail of
     * the previous fragment's transcript. Conditioned text is NOT echoed
     * into the output, so no join-side dedup is needed.
     *
     * #346 / #350: any HTTP 400 classified TERMINAL steps the request shape
     * down via [SttLadderPolicy] — no sleep, no knowledge written, next
     * attempt within [MAX_ATTEMPTS]. The returned [RunResult] reports
     * `promptRefused` and the wall clock of the successful attempt alone; the
     * learned shape is written only when the request of that rung succeeded.
     */
    suspend fun run(
        audioFile: File,
        config: SttProviderConfig,
        chunk: Int? = null,
        chunkCount: Int? = null,
        prompt: String? = null,
        /**
         * The fragment's durable identity — LOCAL only (#224): it feeds the
         * `stt-upload` record below and the journal/bundle, never the wire.
         * #184 originally also sent `session_id`, `fragment_index` and
         * `attempt` as multipart fields so a server could dedupe on
         * `session_id:fragment_index`; that wire copy is reverted —
         * schema-strict OpenAI-compatible providers (Groq) answer HTTP 400
         * `unknown param` to any extra field. `null` (the legacy batch/chunk
         * path) logs no fragment identity.
         */
        sessionId: String? = null,
        fragmentIndex: Int? = null,
        /**
         * #353: ladder-step hook — invoked synchronously before each rung
         * whose next attempt will actually be sent, with the shape that
         * failed and the shape the next attempt carries. `null` (the default)
         * reports nothing: the live fragment path passes one, the journal
         * replay and the batch path do not (AFK decision 3).
         */
        onStep: ((Step) -> Unit)? = null,
        /**
         * #354: optional pinned request shape. When given, this call sends
         * EXACTLY that shape — `response_format` from
         * [SttRequestShape.responseFormat], the `prompt` part only when
         * [SttRequestShape.prompt] is true (a passed [prompt] is dropped
         * otherwise) — whatever is learned or shipped: [startingShape] is not
         * consulted, the ladder decision ([SttLadderPolicy.next]) is skipped
         * and no knowledge is written. `null` (the default) keeps the #355
         * starting-shape and ladder behaviour.
         */
        pinnedShape: SttRequestShape? = null
    ): Result<RunResult> {
        // #186: the gate, BEFORE anything observable — no upload record, no
        // latency record, no request. A fragment recorded without a usable
        // network is not a failed upload; it is a saved one.
        if (!isOnline(config.baseUrl)) return Result.failure(offlineFailure())
        // #246: same contract for the local-network gate — an ungranted LAN
        // target produces no evidence record and no request either.
        if (!canReach(config.baseUrl)) return Result.failure(localNetworkFailure())

        val mediaType = if (isOgg(audioFile)) "audio/ogg" else "audio/wav"
        val uploadName = if (isOgg(audioFile)) "audio.ogg" else "audio.wav"
        val durationMs = AudioDuration.estimateMs(audioFile)

        // Pre-send evidence (#115 semantics, unchanged shape).
        logger?.log(
            "stt-upload",
            gson(SttRequestLog(
                chunk = chunk,
                chunkCount = chunkCount,
                file = audioFile.name,
                bytes = audioFile.length(),
                mediaType = mediaType,
                model = config.model,
                baseUrl = config.baseUrl,
                sessionId = sessionId,
                fragmentIndex = fragmentIndex
            ))
        )

        var lastFailure: SttRequestException? = null
        var waitedMs = 0L
        // #355: one starting shape for both dimensions — learned, then shipped
        // default, then richest. A refused prompt is never sent. #354: a pinned
        // shape bypasses that resolution completely.
        val start = pinnedShape ?: startingShape(config.baseUrl, config.model)
        var responseFormat = start.responseFormat
        var effectivePrompt = if (start.prompt) prompt else null
        var promptRefused = false
        // #350: the rung that produced the current shape. Reset only when a
        // new rung fires; preserved across transient retries of the same shape.
        var lastRung: Rung? = null
        // #353: the shape of the last attempted request — the loop-end
        // fallback decides `atBottomRung` from it.
        var lastShape = SttRequestShape()
        var zeroBased = 0
        while (zeroBased < MAX_ATTEMPTS) {
            val attempt = zeroBased + 1
            val startedAt = System.nanoTime()
            val sentAtMs = nowMs()
            var retryAfter: Long? = null
            // The failure is the try-block's VALUE: `val` cannot be assigned
            // from both the try body and the catch clause (Kotlin's definite
            // assignment cannot prove exclusivity).
            val failure: SttRequestException = try {
                val response = getSttApi(config.baseUrl).transcribeAudioSync(
                    authorization = "Bearer ${config.apiToken}",
                    file = MultipartBody.Part.createFormData(
                        "file", uploadName, audioFile.asRequestBody(mediaType.toMediaTypeOrNull())
                    ),
                    model = config.model.toRequestBody("text/plain".toMediaTypeOrNull()),
                    responseFormat = responseFormat.toRequestBody("text/plain".toMediaTypeOrNull()),
                    prompt = effectivePrompt?.toRequestBody("text/plain".toMediaTypeOrNull())
                ).execute()
                val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
                val receivedAtMs = nowMs()
                val code = response.code()
                // #75: limits-only headers — diagnostics, never a decision
                // (the gateway may strip them; the body is the signal).
                val headers = limitHeaders(response.headers())

                if (response.isSuccessful) {
                    val body = response.body()
                    // #183: a 2xx is only a success when the envelope carries a
                    // transcript. A blank transcript is legitimate (a silent
                    // fragment); a MISSING one is not — Gson leaves `text` null
                    // and Retrofit validates nothing.
                    if (body != null && hasTranscript(body)) {
                        logCompletion(
                            audioFile, config, mediaType, durationMs, attempt, code, elapsedMs,
                            null, effectivePrompt, headers = headers, responseFormat = responseFormat
                        )
                        if (durationMs != null) {
                            onCompletion?.invoke(Completion(config, mediaType, durationMs, elapsedMs, attempt))
                        }
                        // #350: learn only the dimension of the rung whose
                        // request succeeded; a first-attempt success learns
                        // nothing, and no failure path writes knowledge.
                        when (lastRung) {
                            Rung.FORMAT -> ladderKnowledge.rememberFormat(
                                config.baseUrl, config.model, responseFormat
                            )
                            Rung.PROMPT -> ladderKnowledge.rememberPromptRefused(
                                config.baseUrl, config.model
                            )
                            null -> Unit
                        }
                        return Result.success(RunResult(body, promptRefused, sentAtMs, receivedAtMs))
                    }
                    logCompletion(
                        audioFile, config, mediaType, durationMs, attempt, code, elapsedMs,
                        if (body == null) "emptyBody" else "unusableEnvelope", effectivePrompt,
                        headers = headers, responseFormat = responseFormat
                    )
                    SttRequestException(
                        "HTTP $code (unusable response body)",
                        httpCode = code,
                        failure = SttFailureClassifier.classify(code, envelopeUnusable = true),
                        promptRefused = promptRefused
                    )
                } else {
                    retryAfter = RetryAfter.parse(response.headers()["Retry-After"])
                    // #75: the provider's own refusal. Read ONCE, capped, and
                    // carried on the exception so the bundle/journal see the
                    // same value without a second read of a consumed body.
                    val errorBody = ProviderError.bodyOf(response)
                    val providerError = ProviderError.parse(errorBody)
                    logCompletion(
                        audioFile, config, mediaType, durationMs, attempt, code, elapsedMs,
                        null, effectivePrompt, retryAfter, headers, providerError?.asMap(),
                        responseFormat = responseFormat
                    )
                    SttRequestException(
                        httpMessage(code, retryAfter, providerError),
                        httpCode = code,
                        failure = SttFailureClassifier.classify(code, providerError = providerError),
                        providerError = providerError,
                        headers = headers,
                        promptRefused = promptRefused
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
                logCompletion(
                    audioFile, config, mediaType, durationMs, attempt, null, elapsedMs,
                    e.javaClass.simpleName, effectivePrompt, responseFormat = responseFormat
                )
                // #186: a connection that died mid-request is only OFFLINE when
                // the platform agrees the device has no validated network —
                // otherwise it is exactly the #183 TRANSIENT it always was.
                // #337: the same endpoint-aware read of the same URL — a
                // loopback/LAN gate stays open while offline, so its failure
                // is TRANSIENT, not OFFLINE.
                SttRequestException(
                    e.message ?: e.javaClass.simpleName,
                    failure = if (isOnline(config.baseUrl)) {
                        SttFailureClassifier.classify(null, e)
                    } else {
                        SttFailure.OFFLINE
                    },
                    promptRefused = promptRefused
                )
            }
            lastFailure = failure

            // #350: one decision for both rungs — any HTTP 400 classified
            // TERMINAL steps the request shape down: the rung is the NEXT
            // ATTEMPT, not a backoff-worthy retry, it carries no sleep, writes
            // no knowledge and still honours MAX_ATTEMPTS as the hard bound.
            // It bypasses the TERMINAL-attempts=1 stop below; every other
            // failure keeps the #183/#75 table untouched.
            val current = SttRequestShape(responseFormat, effectivePrompt != null)
            lastShape = current
            // #354: a pinned shape never steps — the decision logic is skipped.
            val next = if (pinnedShape != null) {
                null
            } else {
                SttLadderPolicy.next(current, failure.httpCode, failure.failure)
            }
            if (next != null) {
                // #353: report the step only when the next attempt is really
                // sent — on the last allowed attempt the loop ends without
                // another request (AFK decision 11).
                if (zeroBased + 1 < MAX_ATTEMPTS) {
                    onStep?.invoke(Step(current, next, failure.httpCode))
                }
                lastRung = if (next.responseFormat != current.responseFormat) Rung.FORMAT else Rung.PROMPT
                responseFormat = next.responseFormat
                effectivePrompt = if (next.prompt) prompt else null
                if (lastRung == Rung.PROMPT) {
                    promptRefused = true
                    // #346: a failure returned after the prompt rung reports it,
                    // including when the rung fires on the last allowed attempt.
                    lastFailure = failure.withPromptRefused()
                }
                zeroBased += 1
                continue
            }

            // #75: the class decides the attempts (TRANSIENT 3, everything else
            // ONE) — AUTH must not be hammered, a budget cannot clear, TERMINAL
            // cannot be fixed by asking again, and a broken envelope breaks the
            // same way twice. MAX_ATTEMPTS stays the hard bound.
            val allowed = minOf(attemptsFor(failure.failure), MAX_ATTEMPTS)
            if (attempt >= allowed) return Result.failure(failure.atLadderBottom(current))
            // null = do not retry: the server asked for longer than we are
            // willing to wait, or this request's whole budget is spent.
            val wait = nextWaitMs(zeroBased, retryAfter, waitedMs)
                ?: return Result.failure(failure.atLadderBottom(current))
            if (wait > 0) {
                sleep(wait)
                waitedMs += wait
            }
            zeroBased += 1
        }
        return Result.failure(
            lastFailure?.atLadderBottom(lastShape) ?: SttRequestException("unknown STT failure")
        )
    }

    /** #350: which rung produced the current request shape. */
    private enum class Rung { FORMAT, PROMPT }

    /**
     * #353: the failed attempt's shape was the ladder's bottom rung —
     * `response_format = json` and no prompt.
     */
    private fun SttRequestException.atLadderBottom(shape: SttRequestShape): SttRequestException =
        if (shape.responseFormat == SttRequestShape.JSON && !shape.prompt) withBottomRung() else this

    /** #350: the same failure carrying `promptRefused = true` (prompt rung ran). */
    private fun SttRequestException.withPromptRefused(): SttRequestException =
        if (promptRefused) this else SttRequestException(
            message ?: "",
            httpCode = httpCode,
            failure = failure,
            providerError = providerError,
            headers = headers,
            promptRefused = true,
            atBottomRung = atBottomRung
        )

    /**
     * #183: the wait before the next attempt, or `null` when we must not
     * retry — a `Retry-After` above [maxRetryWaitMs] is honoured by giving up
     * rather than by waiting less, and a request whose [maxTotalWaitMs] is
     * spent stops instead of hammering. The configured backoff stays the
     * floor, so a server without `Retry-After` sees the #116 ladder unchanged.
     */
    private fun nextWaitMs(attemptIndex: Int, retryAfterMs: Long?, waitedMs: Long): Long? {
        val floor = backoffMs.getOrElse(attemptIndex) { backoffMs.lastOrNull() ?: 0L }
        val wanted = maxOf(floor, retryAfterMs ?: 0L)
        if (wanted > maxRetryWaitMs) return null
        if (waitedMs + wanted > maxTotalWaitMs) return null
        return wanted
    }

    /**
     * #183: is a 2xx body usable? Deliberately `text == null` and not
     * `isBlank()` — an empty transcript is a legitimate answer for a silent
     * fragment, a MISSING one means the server sent something else entirely.
     * The Kotlin type claims non-null, but Gson bypasses the constructor and
     * leaves absent reference fields null, so the comparison is real.
     */
    @Suppress("SENSELESS_COMPARISON")
    private fun hasTranscript(body: SttResponse): Boolean = body.text != null

    /**
     * #186: the failure a gated request reports — no HTTP code, because
     * nothing was asked. The wording is the user-facing one (CONVENTIONS: say
     * what happened AND that nothing was lost).
     */
    private fun offlineFailure(): SttRequestException = SttRequestException(
        OFFLINE_MESSAGE,
        httpCode = null,
        failure = SttFailure.OFFLINE
    )

    /**
     * #246: the failure an ungranted LAN target reports — no HTTP code,
     * because nothing was asked; the audio is kept and transcribes once the
     * permission is granted.
     */
    private fun localNetworkFailure(): SttRequestException = SttRequestException(
        LOCAL_NETWORK_MESSAGE,
        httpCode = null,
        failure = SttFailure.LOCAL_NETWORK
    )

    /**
     * #183: the user/log visible message, with the server's wait advice.
     */
    private fun httpMessage(code: Int, retryAfterMs: Long?): String =
        if (retryAfterMs == null) "HTTP $code" else "HTTP $code (Retry-After ${retryAfterMs / 1_000}s)"

    /**
     * #75: the user-visible refusal — the status line, the wait advice, and the
     * PROVIDER'S OWN sentence appended when its body named one:
     * `HTTP 429 — ExceededBudget: … Spend=5.0006, Budget=5.0`. The technical
     * detail stays first (CONVENTIONS: the user must see what broke), and
     * nothing is invented when the body was an HTML page or empty.
     */
    private fun httpMessage(code: Int, retryAfterMs: Long?, providerError: ProviderError?): String {
        val base = httpMessage(code, retryAfterMs)
        return providerError?.appendTo(base) ?: base
    }

    /**
     * #75: the LIMITS-ONLY slice of a response's headers (`retry-after` and
     * every `x-ratelimit-*`), lowercased with values capped at
     * [MAX_HEADER_VALUE_CHARS]. Deliberately a diagnostic, never an input to a
     * decision: the school gateway may strip or rewrite them, while the body
     * is what the provider actually says. `null` when there is nothing to log,
     * so Gson omits the field and a pre-#75 record keeps its shape.
     */
    private fun limitHeaders(headers: okhttp3.Headers): Map<String, String>? {
        val limits = buildMap {
            for (index in 0 until headers.size) {
                val name = headers.name(index).lowercase()
                if (name == "retry-after" || name.startsWith("x-ratelimit-")) {
                    put(name, headers.value(index).take(MAX_HEADER_VALUE_CHARS))
                }
            }
        }
        return limits.ifEmpty { null }
    }

    private fun logCompletion(
        audioFile: File,
        config: SttProviderConfig,
        mediaType: String,
        durationMs: Long?,
        attempt: Int,
        httpCode: Int?,
        elapsedMs: Long,
        error: String?,
        prompt: String? = null,
        /** #183: the server's wait advice, when it sent one. */
        retryAfterMs: Long? = null,
        /** #75: the limits-only response headers of this attempt, if any. */
        headers: Map<String, String>? = null,
        /** #75: the provider's parsed refusal (type/code/redacted message), if any. */
        providerError: Map<String, Any?>? = null,
        /** #215 (follow-up): the `response_format` this attempt carried. */
        responseFormat: String? = null
    ) {
        logger?.log(
            "stt-latency",
            gson(SttRequestLog(
                event = EVENT_COMPLETION,
                file = audioFile.name,
                bytes = audioFile.length(),
                mediaType = mediaType,
                model = config.model,
                baseUrl = config.baseUrl,
                durationMs = durationMs,
                attempt = attempt,
                httpCode = httpCode,
                elapsedMs = elapsedMs,
                // prompt marker (#117): keeps the Phase 2 t(S) fit unpolluted
                // — prompt-induced latency must not read as audio-size cost
                promptChars = prompt?.length,
                retryAfterMs = retryAfterMs,
                headers = headers,
                providerError = providerError,
                responseFormat = responseFormat,
                error = error
            ))
        )
    }

    private fun gson(log: SttRequestLog): String =
        GsonBuilder().setPrettyPrinting().create().toJson(log)

    private fun isOgg(audioFile: File): Boolean =
        audioFile.extension.equals("ogg", ignoreCase = true)

    /**
     * Per-request record for both streams. Nullable fields are omitted by
     * Gson, so the `stt-upload.json` entry stays byte-shape-identical to the
     * pre-#116 `SttUploadLog`.
     */
    private data class SttRequestLog(
        val event: String? = null,
        val chunk: Int? = null,
        val chunkCount: Int? = null,
        val file: String,
        val bytes: Long,
        val mediaType: String,
        val model: String,
        val baseUrl: String,
        val durationMs: Long? = null,
        val attempt: Int? = null,
        val httpCode: Int? = null,
        val elapsedMs: Long? = null,
        val promptChars: Int? = null,
        /** #184: the fragment's wire identity (null for the legacy chunk path). */
        val sessionId: String? = null,
        val fragmentIndex: Int? = null,
        /** #183: the server's `Retry-After` advice for this attempt, if any. */
        val retryAfterMs: Long? = null,
        /**
         * #75: the limits-only response headers (`retry-after`, `x-ratelimit-*`,
         * lowercased). Omitted when the provider sent none — a pre-#75 record
         * keeps its exact shape.
         */
        val headers: Map<String, String>? = null,
        /** #75: the provider's parsed refusal (type/code/redacted message). */
        val providerError: Map<String, Any?>? = null,
        /**
         * #215 (follow-up): the `response_format` an attempt carried
         * (`verbose_json`/`json`). Set on completion records only; omitted on
         * the `stt-upload` record so its shape stays unchanged.
         */
        val responseFormat: String? = null,
        val error: String? = null
    )

    companion object {
        const val MAX_ATTEMPTS = 3
        const val EVENT_COMPLETION = "complete"

        /** #75: per-header cap in the limits block — a value, not a document. */
        const val MAX_HEADER_VALUE_CHARS = 64

        /**
         * #186: what a gated (no usable network) request reports. It is not an
         * error sentence: the audio is saved and will transcribe later.
         */
        const val OFFLINE_MESSAGE = "No usable network — saved for later"

        /**
         * #246: what an ungranted local-network target reports. Not an error
         * sentence: the audio is saved and transcribes once the Android 17
         * permission is granted.
         */
        const val LOCAL_NETWORK_MESSAGE = "Local network access not granted — saved for later"

        /**
         * #183: ceiling for ONE wait. A gateway that asks for more is obeyed
         * by giving up (see [nextWaitMs]) instead of retrying early, which a
         * rate limiter treats as a violation.
         */
        const val MAX_RETRY_WAIT_MS = 10_000L

        /**
         * #183: the whole request's wait budget. Three attempts can therefore
         * cost at most ~20 s of waiting — a pathological server cannot stall
         * the worker, and the user-visible stop→raw path stays bounded.
         */
        const val MAX_TOTAL_WAIT_MS = 20_000L
    }
}
