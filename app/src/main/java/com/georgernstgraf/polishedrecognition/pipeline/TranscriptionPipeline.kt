package com.georgernstgraf.polishedrecognition.pipeline

import com.georgernstgraf.polishedrecognition.api.OpenAiChatApiService
import com.georgernstgraf.polishedrecognition.api.OpenAiSttApiService
import com.georgernstgraf.polishedrecognition.api.dto.ChatMessage
import com.georgernstgraf.polishedrecognition.api.dto.ChatRequest
import com.georgernstgraf.polishedrecognition.config.LanguageMapper
import com.georgernstgraf.polishedrecognition.config.LlmProviderConfig
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Response
import java.io.File
import java.io.StringReader

class TranscriptionPipeline(
    private val getSttApi: (String) -> OpenAiSttApiService,
    private val getChatApi: (String) -> OpenAiChatApiService,
    private val promptStore: PromptStore,
    private val settingsStore: SettingsStore,
    private val logger: RotatingJsonLogger? = null,
    private val sttRunner: SttRequestRunner = SttRequestRunner(getSttApi, logger),
    /**
     * #186: the same network gate the STT runner uses. The polish call is a
     * network request too, so a closed gate must not spend a failed round-trip
     * on it: the RAW text is stored (the half that cost the recording) and the
     * failure is [SttFailure.OFFLINE] — "saved", not "broken". Default `true`
     * keeps every existing construction unchanged. #337: receives the target
     * `baseUrl` (the LLM endpoint) — the app's gate answers endpoint-aware
     * (loopback and LAN targets pass while offline, public targets do not).
     */
    private val isOnline: (String) -> Boolean = { true },
    /**
     * #246: the local-network gate, the same one the STT runner uses. The
     * polish call targets the LLM endpoint, which may be a LAN address — on
     * Android 17 a missing `ACCESS_LOCAL_NETWORK` grant must fail as
     * [SttFailure.LOCAL_NETWORK] before the round-trip (and without losing the
     * raw text), exactly like an offline polish. Default `true` keeps every
     * existing construction unchanged.
     */
    private val canReach: (String) -> Boolean = { true }
) {

    data class SttResult(
        val text: String,
        val language: String? = null,
        val languageProbability: Float? = null,
        val chunkCount: Int = 1,
        val chunkLengths: List<Int> = listOf(text.length)
    )

    /**
     * #305: the result of one ✦ run — the polished text and, when the summary
     * prompt is non-empty and the model provided one, the fresh headline.
     * `summary = null` is a legitimate result (empty summary prompt, or the
     * optional summary part failed in the fallback, F1).
     */
    data class PolishResult(
        val text: String,
        val summary: String? = null
    )

    private val gson = Gson()

    /** #305: typed DTO with nullable fields for the combined JSON answer. */
    private data class CombinedPolishDto(
        val text: String? = null,
        val summary: String? = null
    )

    sealed class TranscriptionStage {
        object CompressingAudio : TranscriptionStage()
        object RequestingStt : TranscriptionStage()
        /**
         * #116 (owner decision 2026-11-12): the AUDIO LENGTH of the fragment
         * currently being transcribed — not the backlog. The stage line reads
         * "STT · 16 s Audio" and always describes the running request.
         */
        data class RequestingSttFragment(val audioSeconds: Int) : TranscriptionStage()
        data class RequestingLlm(val wordCount: Int) : TranscriptionStage()
    }

    /** The shared per-request STT engine (#116) — the live fragment worker runs on it too. */
    val sttRequestRunner: SttRequestRunner get() = sttRunner

    suspend fun transcribe(
        audioFiles: List<File>,
        onStageChange: ((TranscriptionStage) -> Unit)? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val sttConfig = settingsStore.sttProvider
            ?: return@withContext Result.failure(Exception("STT provider not configured"))

        onStageChange?.invoke(TranscriptionStage.RequestingStt)
        finishTranscription(runStt(audioFiles, sttConfig), onStageChange)
    }

    /**
     * #142 forensic hook: set ONCE by the controller (which owns the live
     * session bundle) — invoked at the END of every [finishTranscription]
     * with the outcome (raw text + the LLM pass). The closure reads the
     * CURRENT session bundle, so per-session wiring is unnecessary. The
     * theoretical multi-controller race (a study controller + the IME
     * controller on the
     * SAME pipeline instance) cannot happen in practice: only one
     * PROCESSING session at a time.
     */
    /**
     * #142: what the pipeline DID with the session's raw input — the raw
     * transcript, whether polish ran, and the full LLM pass (prompts +
     * response, or the error). The forensic record consumes it.
     * #146: extracted to its own top-level file in :core so [SessionBundle]
     * can reference it without dragging :app's pipeline wiring along;
     * same package, type unchanged.
     */
    var onOutcome: ((PipelineOutcome) -> Unit)? = null

    /**
     * #168 (epic #166 D7): a **session-scoped** raw override the controller
     * sets for the duration of one run — the IME forces raw while dictating
     * into the app's own Workbench. Never persisted, never written to
     * `SettingsStore.rawMode`; the controller resets it when the run ends.
     */
    @Volatile
    var forceRawMode: Boolean = false

    /**
     * The post-STT half of [transcribe], exposed for the live fragment
     * worker path (#116): the worker has already transcribed the committed
     * fragments DURING dictation and the controller hands in the ordered
     * joined [SttResult] — what remains here is the stt-text evidence, the
     * language clauses, the raw-mode branch and the single full-context LLM
     * pass (owner decision: the polish always sees the whole transcript in
     * one piece).
     */
    suspend fun finishTranscription(
        sttResult: Result<SttResult>,
        onStageChange: ((TranscriptionStage) -> Unit)? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        if (sttResult.isFailure) return@withContext Result.failure(
            Exception("STT transcription failed: ${sttResult.exceptionOrNull()?.message}")
        )

        val raw = sttResult.getOrThrow()
        val rawMode = settingsStore.rawMode || forceRawMode
        val targetLanguage = settingsStore.targetLanguage
        val whisper = raw.copy(text = raw.text.trim())

        // Persistent STT evidence (#115): chunk count + per-chunk text
        // lengths + detected language land in `stt-text.json` (rotated like
        // `llm-prompt.json`) in BOTH modes — raw mode never reaches the
        // llm-prompt log, so without this a raw-mode long dictation would
        // leave no adb-readable trace of how many uploads happened.
        // `Log.i` is not enough: Oplus suppresses app logcat from the IME
        // process, but the /sdcard JSON logs stay adb-readable.
        logger?.log(
            "stt-text",
            GsonBuilder().setPrettyPrinting().create().toJson(
                SttLog(
                    chunkCount = raw.chunkCount,
                    chunkLengths = raw.chunkLengths,
                    language = raw.language,
                    languageProbability = raw.languageProbability,
                    textLength = whisper.text.length,
                    text = whisper.text
                )
            )
        )

        val targetLanguageClause = targetLanguageClause(targetLanguage)

        val sourceLanguageClause = if (isLanguageUnknown(whisper.language)) {
            ""
        } else if (whisper.languageProbability != null) {
            "The Whisper service detected the recognized language as ${LanguageMapper.toDisplayName(whisper.language)} with a probability of ${Math.round(whisper.languageProbability * 100)} percent."
        } else {
            "The STT service transcribed audio spoken in ${LanguageMapper.toDisplayName(whisper.language)}."
        }

        val systemPrompt = promptStore.systemPrompt
            .replace("{{source_language_clause}}", sourceLanguageClause)
            .replace("{{target_language_clause}}", targetLanguageClause)
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()

        val userPrompt = promptStore.userPromptTemplate
            .replace("{{text}}", whisper.text)

        if (rawMode) {
            onOutcome?.invoke(PipelineOutcome(rawText = whisper.text, rawMode = true))
            // #296: the line wrap sits at the delivery boundary
            // (VoiceSessionController), never in the pipeline.
            return@withContext Result.success(whisper.text)
        }

        val llmConfig = settingsStore.llmProvider
            ?: return@withContext Result.failure(Exception("LLM provider not configured"))

        onStageChange?.invoke(
            TranscriptionStage.RequestingLlm(
                whisper.text.trim().split(Regex("\\s+")).count { it.isNotBlank() }
            )
        )

        // #186: no request without a validated network. The raw text is the
        // outcome (it is stored by the caller), so the session loses nothing —
        // the polish is the part that waits.
        if (!isOnline(llmConfig.baseUrl)) {
            val failure = offlineFailure()
            onOutcome?.invoke(
                PipelineOutcome(
                    rawText = whisper.text,
                    rawMode = false,
                    llmError = failure.message
                )
            )
            return@withContext Result.failure(failure)
        }

        // #246: the polish call is a request to the LLM endpoint as well — a
        // LAN target without Android 17's permission must not spend a
        // round-trip either. The raw text is the outcome, so nothing is lost.
        if (!canReach(llmConfig.baseUrl)) {
            val failure = localNetworkFailure()
            onOutcome?.invoke(
                PipelineOutcome(
                    rawText = whisper.text,
                    rawMode = false,
                    llmError = failure.message
                )
            )
            return@withContext Result.failure(failure)
        }

        val request = ChatRequest(
            model = llmConfig.model,
            messages = listOf(
                ChatMessage(role = "system", content = systemPrompt),
                ChatMessage(role = "user", content = userPrompt)
            ),
            reasoningEffort = llmConfig.reasoningEffort
        )

        logger?.log("llm-prompt", GsonBuilder().setPrettyPrinting().create().toJson(request))

        val response = getChatApi(llmConfig.baseUrl).chatSync(
            authorization = "Bearer ${llmConfig.apiToken}",
            request = request
        ).execute()

        if (!response.isSuccessful || response.body() == null) {
            // #75: the polish call speaks the same language as the STT call —
            // the provider's own error body is parsed, its class travels (a
            // budget wall is a BUDGET here too) and its sentence rides the
            // message. The RAW text is still stored (rawText below), unchanged.
            val failure = llmFailure(response)
            onOutcome?.invoke(
                PipelineOutcome(
                    rawText = whisper.text,
                    rawMode = false,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    llmError = failure.message
                )
            )
            return@withContext Result.failure(failure)
        }

        val polished = response.body()!!.getContent().trim()
        onOutcome?.invoke(
            PipelineOutcome(
                rawText = whisper.text,
                rawMode = false,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                llmResponse = polished
            )
        )
        // #296: unwrapped — the delivery boundary wraps for foreign apps.
        Result.success(polished)
    }

    /**
     * #171 (epic #166 D9): the Workbench's manual **re-polish** — one explicit
     * raw text through the SAME prompt assembly and chat call as
     * [finishTranscription], with a per-dictation target language.
     *
     * Deliberately independent of `raw_mode` (the Workbench asks for a polish
     * explicitly) and it never writes `targetLanguage` or any preference: the
     * spinner's choice lives for this dictation only. Returns the trimmed,
     * UNWRAPPED model answer (#296); the caller owns the polished slot and the
     * clipboard (which wraps globally on delivery).
     */
    suspend fun polish(rawText: String, targetLanguage: String?): Result<String> =
        withContext(Dispatchers.IO) {
            val text = rawText.trim()
            if (text.isEmpty()) return@withContext Result.failure(
                Exception("nothing to polish")
            )
            val llmConfig = settingsStore.llmProvider ?: return@withContext Result.failure(
                Exception("LLM provider not configured")
            )
            // #186: the manual re-polish is a request as well — offline it
            // fails as OFFLINE instead of pretending the provider refused.
            if (!isOnline(llmConfig.baseUrl)) return@withContext Result.failure(offlineFailure())
            // #246: same for an ungranted LAN target (Android 17).
            if (!canReach(llmConfig.baseUrl)) {
                return@withContext Result.failure(localNetworkFailure())
            }
            executeChat(
                systemPrompt = polishSystemPrompt(targetLanguage),
                userPrompt = promptStore.userPromptTemplate.replace("{{text}}", text),
                llmConfig = llmConfig
            )
        }

    /**
     * #305: **the one ✦ run** — polish and a fresh headline in ONE chat
     * request, provider-agnostic (no `response_format`/JSON mode; the output
     * format is an instruction in the system prompt and is parsed tolerantly).
     *
     * The gates run ONCE before the request, in the order empty text → missing
     * LLM provider → `isOnline(baseUrl)` → `canReach(baseUrl)`. An empty
     * [PromptStore.summaryPrompt] remains the off switch: exactly one plain
     * polish request, `summary = null`.
     *
     * An HTTP/provider/body error is returned as a failure without a fallback
     * (F5). Only an unparseable 2xx answer (including an empty body) triggers
     * exactly ONE fallback: the plain [polish] plus — when the summary prompt
     * is non-empty — the separate [summarize] on the polish result. Those two
     * methods re-check the network gates themselves; if the plain polish fails
     * the run fails and nothing is written, while a failed separate summary
     * still returns the polished text with `summary = null` (F1, no toast).
     *
     * Deliberately independent of `raw_mode`, no `onOutcome` (not a
     * transcription) and no line wrap (the caller owns delivery, #296).
     */
    suspend fun polishWithSummary(
        rawText: String,
        targetLanguage: String?
    ): Result<PolishResult> = withContext(Dispatchers.IO) {
        val text = rawText.trim()
        if (text.isEmpty()) return@withContext Result.failure(
            Exception("nothing to polish")
        )
        val llmConfig = settingsStore.llmProvider ?: return@withContext Result.failure(
            Exception("LLM provider not configured")
        )
        // #186/#246: the same two gates as polish/summarize, in the same order,
        // checked ONCE for the combined request.
        if (!isOnline(llmConfig.baseUrl)) return@withContext Result.failure(offlineFailure())
        if (!canReach(llmConfig.baseUrl)) {
            return@withContext Result.failure(localNetworkFailure())
        }
        val summaryPrompt = promptStore.summaryPrompt.trim()
        val userPrompt = promptStore.userPromptTemplate.replace("{{text}}", text)

        if (summaryPrompt.isBlank()) {
            // The empty summary prompt is the off switch: one plain polish
            // request, no summary instruction and no JSON contract.
            return@withContext executeChat(
                systemPrompt = polishSystemPrompt(targetLanguage),
                userPrompt = userPrompt,
                llmConfig = llmConfig
            ).map { PolishResult(it, null) }
        }

        val combinedSystemPrompt = buildString {
            append(polishSystemPrompt(targetLanguage))
            append("\n\n")
            append(summaryPrompt)
            append("\n\n")
            append(COMBINED_OUTPUT_CONTRACT)
        }
        val combined = executeChat(
            systemPrompt = combinedSystemPrompt,
            userPrompt = userPrompt,
            llmConfig = llmConfig
        )
        // F5: an HTTP/provider/body error is the run's failure — no fallback.
        val combinedContent = combined.getOrElse { return@withContext Result.failure(it) }

        parseCombined(combinedContent)?.let { return@withContext Result.success(it) }

        // Unparseable 2xx answer (including an empty body): exactly one
        // fallback over the existing public methods. They re-check the gates
        // on purpose (F5): if the network dropped in the meantime they fail as
        // they always did.
        val polished = polish(text, targetLanguage).getOrElse { error ->
            return@withContext Result.failure(error)
        }
        val summary = runCatching { summarize(polished) }
            .getOrElse { Result.failure(it) }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        Result.success(PolishResult(polished, summary))
    }

    /**
     * #271/#305: the one-line **headline** of a text — the share title
     * (`Intent.EXTRA_SUBJECT`) and the Workbench overview line.
     *
     * #305: since the ✦ run sends polish and summary in one request
     * ([polishWithSummary]), this is the fallback helper for an unparseable
     * combined answer, and keeps its standalone contract (the same gates as
     * [polish], in the same order), deliberately nothing else: no line wrap
     * (a headline is one line), no `onOutcome` (the summary is not a
     * transcription), no raw-mode branch (the caller decides whether it asks
     * at all).
     *
     * The instruction is the editable [PromptStore.summaryPrompt]; an EMPTY
     * prompt is the off switch — no request is spent, the caller stores no
     * summary. The user carrier stays the shared `{{text}}` template.
     */
    suspend fun summarize(text: String): Result<String> = withContext(Dispatchers.IO) {
        val body = text.trim()
        if (body.isEmpty()) return@withContext Result.failure(Exception("nothing to summarize"))
        val summaryPrompt = promptStore.summaryPrompt
        if (summaryPrompt.isBlank()) {
            return@withContext Result.failure(Exception("summary prompt is empty"))
        }
        val llmConfig = settingsStore.llmProvider ?: return@withContext Result.failure(
            Exception("LLM provider not configured")
        )
        // #186/#246: the summary is a network request too — the same two gates
        // as the polish, in the same order.
        if (!isOnline(llmConfig.baseUrl)) return@withContext Result.failure(offlineFailure())
        if (!canReach(llmConfig.baseUrl)) {
            return@withContext Result.failure(localNetworkFailure())
        }
        executeChat(
            systemPrompt = summaryPrompt.trim(),
            userPrompt = promptStore.userPromptTemplate.replace("{{text}}", body),
            llmConfig = llmConfig
        )
    }

    /**
     * The polish system prompt with the source-language clause dropped (no
     * STT result exists for a ✦ run) and the per-dictation target language
     * clause resolved — shared by [polish] and [polishWithSummary].
     */
    private fun polishSystemPrompt(targetLanguage: String?): String =
        promptStore.systemPrompt
            .replace("{{source_language_clause}}", "")
            .replace("{{target_language_clause}}", targetLanguageClause(targetLanguage))
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()

    /**
     * #305: THE chat call — builds the request (model, system + user message,
     * `reasoningEffort`; no provider-specific fields), logs the exact request
     * to `llm-prompt` and executes it. HTTP/provider/body errors become a
     * failure via [llmFailure]; a 2xx answer is returned trimmed (possibly
     * empty — the combined path treats that as unparseable).
     */
    private fun executeChat(
        systemPrompt: String,
        userPrompt: String,
        llmConfig: LlmProviderConfig
    ): Result<String> {
        val request = ChatRequest(
            model = llmConfig.model,
            messages = listOf(
                ChatMessage(role = "system", content = systemPrompt),
                ChatMessage(role = "user", content = userPrompt)
            ),
            reasoningEffort = llmConfig.reasoningEffort
        )
        logger?.log("llm-prompt", GsonBuilder().setPrettyPrinting().create().toJson(request))
        val response = getChatApi(llmConfig.baseUrl).chatSync(
            authorization = "Bearer ${llmConfig.apiToken}",
            request = request
        ).execute()
        if (!response.isSuccessful || response.body() == null) {
            return Result.failure(llmFailure(response))
        }
        return Result.success(response.body()!!.getContent().trim())
    }

    /**
     * #305: parses the combined answer into a [PolishResult], or `null` when
     * the answer is not usable JSON (which triggers the one fallback).
     *
     * Accepts plain JSON, markdown-fenced JSON and JSON surrounded by prose by
     * extracting balanced `{...}` candidates (string- and escape-aware), then
     * parsing each strictly (no lenient mode) after normalizing unescaped
     * CR/LF/TAB inside JSON string literals. A missing `text` field is a parse
     * error; a present blank `text` (with blank summary) is the legitimate
     * "hallucinated transcription" answer (#305 N3). A missing/blank/null
     * summary becomes `null`, never `""`.
     */
    private fun parseCombined(content: String): PolishResult? {
        if (content.isBlank()) return null
        for (candidate in jsonObjectCandidates(content)) {
            val dto = parseStrictDto(normalizeControlCharsInStrings(candidate)) ?: continue
            val text = dto.text ?: continue
            val summary = dto.summary?.trim()?.takeIf { it.isNotBlank() }
            return PolishResult(text = text.trim(), summary = summary)
        }
        return null
    }

    private fun parseStrictDto(json: String): CombinedPolishDto? =
        runCatching {
            val reader = JsonReader(StringReader(json))
            reader.isLenient = false
            val dto = gson.getAdapter(CombinedPolishDto::class.java).read(reader)
            if (reader.peek() == JsonToken.END_DOCUMENT) dto else null
        }.getOrNull()

    /** All balanced `{...}` spans of [content], ignoring braces inside strings. */
    private fun jsonObjectCandidates(content: String): List<String> {
        val candidates = mutableListOf<String>()
        var start = -1
        var depth = 0
        var inString = false
        var escaped = false
        content.forEachIndexed { index, c ->
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
            } else {
                when (c) {
                    '"' -> if (depth > 0) inString = true
                    '{' -> {
                        if (depth == 0) start = index
                        depth++
                    }
                    '}' -> if (depth > 0) {
                        depth--
                        if (depth == 0 && start >= 0) {
                            candidates += content.substring(start, index + 1)
                            start = -1
                        }
                    }
                }
            }
        }
        return candidates
    }

    /**
     * Replaces unescaped CR/LF/TAB inside JSON string literals with their
     * escape sequences; outside strings the text is untouched. Strict parsing
     * still rejects anything else malformed.
     */
    private fun normalizeControlCharsInStrings(json: String): String {
        val out = StringBuilder(json.length + 8)
        var inString = false
        var escaped = false
        for (c in json) {
            if (inString) {
                if (escaped) {
                    escaped = false
                    out.append(c)
                } else {
                    when (c) {
                        '\\' -> {
                            escaped = true
                            out.append(c)
                        }
                        '"' -> {
                            inString = false
                            out.append(c)
                        }
                        '\n' -> out.append("\\n")
                        '\r' -> out.append("\\r")
                        '\t' -> out.append("\\t")
                        else -> out.append(c)
                    }
                }
            } else {
                if (c == '"') inString = true
                out.append(c)
            }
        }
        return out.toString()
    }

    /**
     * #75: a refused chat call as the same carrier the STT path uses
     * ([SttRequestRunner.SttRequestException]) — `LLM post-processing failed:
     * HTTP 429 — <provider sentence>`, with the provider's error body parsed by
     * [ProviderError] so a budget/quota refusal is classified `BUDGET` on this
     * path too (both endpoints sit behind the same gateway and the same spend
     * cap). Falls back to the plain status line when the body says nothing.
     */
    private fun llmFailure(response: Response<*>): SttRequestRunner.SttRequestException {
        val providerError = ProviderError.parse(ProviderError.bodyOf(response))
        val base = "LLM post-processing failed: HTTP ${response.code()}"
        return SttRequestRunner.SttRequestException(
            providerError?.appendTo(base) ?: base,
            httpCode = response.code(),
            failure = SttFailureClassifier.classify(response.code(), providerError = providerError),
            providerError = providerError
        )
    }

    /**
     * #186: the offline refusal of the polish path — the same carrier an STT
     * failure uses, with the class the ring and the IME act on. No HTTP code:
     * nothing was asked.
     */
    private fun offlineFailure(): SttRequestRunner.SttRequestException =
        SttRequestRunner.SttRequestException(
            SttRequestRunner.OFFLINE_MESSAGE,
            httpCode = null,
            failure = SttFailure.OFFLINE
        )

    /** #246: an ungranted Android-17 LAN permission — "saved", like offline. */
    private fun localNetworkFailure(): SttRequestRunner.SttRequestException =
        SttRequestRunner.SttRequestException(
            SttRequestRunner.LOCAL_NETWORK_MESSAGE,
            httpCode = null,
            failure = SttFailure.LOCAL_NETWORK
        )

    private fun targetLanguageClause(targetLanguage: String?): String =
        if (targetLanguage != null) {
            promptStore.targetLanguageClauseTemplate.replace("{{target_language}}", targetLanguage)
        } else {
            ""
        }

    /**
     * Transcribes one or more chunk files. Chunks (see `WavChunker`, #115)
     * are uploaded sequentially and their texts joined with a single space —
     * mirroring the sister project aitranscribe's `run_pipeline` in
     * `main.py`. A single LLM pass runs over the joined raw text, and the
     * language clause comes from the first chunk that reported a language.
     *
     * Each upload runs through [SttRequestRunner] (#116): retry ×3 on
     * transient failures only (1 s / 2 s backoff), per-attempt completion
     * records in `stt-latency.json`. The first (lowest-order) failing chunk
     * aborts the run, so the reported failure is always the lowest-order one.
     */
    private suspend fun runStt(audioFiles: List<File>, config: SttProviderConfig): Result<SttResult> {
        val transcripts = mutableListOf<String>()
        var language: String? = null
        var languageProbability: Float? = null
        audioFiles.forEachIndexed { index, audioFile ->
            val result = sttRunner.run(
                audioFile = audioFile,
                config = config,
                chunk = index + 1,
                chunkCount = audioFiles.size
            )
            val body = result.getOrElse { error ->
                val chunkInfo = if (audioFiles.size > 1) "chunk ${index + 1}/${audioFiles.size}: " else ""
                return Result.failure(Exception(chunkInfo + (error.message ?: "unknown error")))
            }.response
            transcripts.add(body.text)
            if (language == null && !body.language.isNullOrBlank()) {
                language = body.language
                languageProbability = body.languageProbability
            }
        }

        val text = transcripts.filter { it.isNotBlank() }.joinToString(" ").trim()
        return Result.success(
            SttResult(
                text = text,
                language = language,
                languageProbability = languageProbability,
                chunkCount = audioFiles.size,
                chunkLengths = transcripts.map { it.length }
            )
        )
    }

    /** Serializable STT evidence written to `stt-text.json` (#115). */
    private data class SttLog(
        val chunkCount: Int,
        val chunkLengths: List<Int>,
        val language: String?,
        val languageProbability: Float?,
        val textLength: Int,
        val text: String
    )

    companion object {
        /**
         * #305 F3: the final output contract of the combined request — a code
         * constant, NOT in `prompts.json` (no new key, no schema change). It is
         * language-neutral (the summary prompt stays editable) and binds the
         * summary's language to the `text` field (the cleaned-up transcription),
         * not to the raw input, because the user carrier carries the raw text
         * while `{{target_language_clause}}` may request another output language.
         */
        private val COMBINED_OUTPUT_CONTRACT = """
            OUTPUT CONTRACT: Reply with ONLY one JSON object and nothing else — no markdown fence, no commentary — of the form {"text": "<cleaned-up transcription>", "summary": "<headline>"}. "text" is the result of the cleaning instructions above. "summary" is the headline for that cleaned-up transcription, following the summary instructions above; it MUST be written in the same language as the "text" field (the cleaned-up transcription), even when the input text was in another language. Both fields follow the output-language instruction above.
        """.trimIndent()

        private fun isLanguageUnknown(raw: String?): Boolean {
            val v = raw?.trim()
            return v.isNullOrBlank() || v.equals("unknown", ignoreCase = true)
        }
    }
}
