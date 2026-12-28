---
type: State
title: Project State — STT, LLM and Providers
description: Failure classification, uploads, provider behaviour.
tags: [knowledge, state, stt-providers]
generated: { by: opencode/knowledge-persistence, at: 2026-12-28T10:17:29Z }
verified: { by: opencode/knowledge-persistence, at: 2026-12-28T10:17:29Z }
sources: ["#206", "#153", "#224", "#215", "#338"]
status: stable
---

# Project State — STT, LLM and Providers

Moved out of `STATE.md` in #206; sections are verbatim, newest first. The current status line, focus and pending items stay in `STATE.md`.

## #338 — Endpoints without `/models`: `HTTP_ANSWERED`, model-list hint instead of token error (2026-12-28, implemented — CLOSED)

- **Observation (issue report, local `whisper-server`):** the server serves only `POST /v1/audio/transcriptions` and answers `GET /v1/models` with HTTP 404. The app reported the saved token as "not verified (offline)" and Validate & Fetch Models put an HTTP 404 error on the token field.
- **Token probe (owner decision F1, variant A):** `SavedTokenGuard.Outcome` is a sealed class with `VERIFIED`, `AUTH_REJECTED`, `HTTP_ANSWERED(status)` and `UNREACHABLE`. `classifyStatus` maps 2xx → `VERIFIED`, 401/403 → `AUTH_REJECTED`, `code <= 0` → `UNREACHABLE`, every other answered status (404/405/400/429/5xx/3xx) → `HTTP_ANSWERED(code)`; `HttpTokenProbe.classifyListingWithoutModel` maps 401/403 → `AUTH_REJECTED`, every other answer (incl. a 2xx listing without a model) → `HTTP_ANSWERED(code)`, so a 2xx listing is never `VERIFIED`. `messageFor` renders `settings_token_http_unverified` ("%1$s token not verified (HTTP %2$d) — saved") for `HTTP_ANSWERED`; `settings_token_unverified` ("… (offline) — saved") stays for `UNREACHABLE` only. The #278 matrix is unchanged: `verdict` rolls back and probes the predecessor only on `AUTH_REJECTED`; `HTTP_ANSWERED` keeps the token, and a predecessor probe answering `HTTP_ANSWERED` lands in the existing "previous restored, unverified" branch. `logVerdict` keeps the stable `outcome` names and adds `"httpStatus":<code>` for `HTTP_ANSWERED`.
- **Validate & Fetch Models (owner decision F2):** `SttModelListPolicy.FetchResult` (`Success`/`ListingUnavailable`/`Failure`) with pure `isListingUnavailable(code)` (404/405) and `classifyFailure(code, detail)`. `ProvidersActivity.fetchSttModels` classifies the FINAL response after the STT-only one-shot OpenRouter fallback; `fetchLlmModels` classifies the direct listing the same way. `ListingUnavailable` clears the token-field error, writes no model cache (`setSttModels`/`setLlmModels`, so the learned `stt_response_format_json` knowledge stays), keeps the typed model name/dropdown and shows the toast `model_list_unavailable` ("Model list unavailable (HTTP %1$d) — type the model", 51 chars resolved) for STT and LLM. Other failures (401/403/5xx/network) keep the existing token-field error; early aborts and the `finally` re-enable are unchanged. No test transcription or other token confirmation without `/models`.
- **Tests:** `SavedTokenGuardTest` (+ classification/404 pins/wording/verdict/modelless listing), `SettingsActivityTest` (HTTP_ANSWERED log/status pin, token kept), `SttModelListPolicyTest` (404/405 unavailable, other failures, OpenRouter fallback before classification), `ProvidersActivityTest` (`ProvidersActivity.ModelFetcher` seam: STT 404 no error/no cache, STT 401 keeps field error, LLM 404), `ToastTextPolicyTest` (both new strings in the 70-character budget; `resolved()` handles `%2$d`). `N5`: tapping the empty model field still says `no_models_yet` — accepted unchanged.
- **Verification:** targeted classes green, forced full suite + lint green (1799 tests, 0 failures, 12 skipped; lint "No issues found."), `assembleRelease` warning-free, four docs gates green, grep gates, pre-push green; post-flight forced filtered verification green (5 classes, 33 tasks executed); no version bump/release. **Pipeline:** plan-review 1/5 approved (4 non-blocking), code-review 1/5 approved (N1 cache assertions on an empty store, N2 predecessor `HTTP_ANSWERED`/throwing-probe pin gaps, N3 2xx unparsable body still throws to `UNREACHABLE`, N4 `RC_LOCAL_NETWORK` visibility); autonomous close; details in [decisions/stt-providers.md](../decisions/stt-providers.md) and [log.md](../log.md). **#337 expectation change:** against `whisper-server` the save toast now reads "Transcription token not verified (HTTP 404) — saved" instead of "… (offline) — saved".

## #215 Follow-up — `response_format` compatibility (2026-12-21, implemented — CLOSED on owner instruction)

- **Observation (owner device investigation 2026-12-21, OnePlus 7T, Release 1.7.2 / 10702):** `meta/muse-voice-transcribe-1.0` at `https://openrouter.ai/api/v1/` rejects `response_format=verbose_json` with HTTP 400 (`The selected model does not support response_format "verbose_json". Use "json" instead.`, sessions `stt-response_5.json`/`stt-response_6.json`); `assemblyai/universal-3-5-pro`, `microsoft/mai-transcribe-2.5` and `cohere/transcribe-2-nano` on the same endpoint accept `verbose_json`.
- **Implementation:** new pure `ResponseFormatPolicy` (400 + `response_format`/`verbose_json` in the provider sentence or raw body, case-insensitive; `cacheKey` normalises trailing slashes) and `ResponseFormatKnowledge` seam (`InMemoryResponseFormatKnowledge` as the default for `:analyzer`/tests). `SttRequestRunner` keeps sending `verbose_json` by default, falls back once and without backoff to `json` on exactly this 400 (same prompt, same audio file, next attempt within `MAX_ATTEMPTS=3`; `attemptsFor` table otherwise unchanged), remembers `(baseUrl, model)` and sends `json` directly on subsequent runs (never switches back to `verbose_json`). Completion records carry `responseFormat` (`stt-upload` unchanged). `SttRequestLog`/logs and `SttResponse` (`language == null` accepted) accordingly.
- **Persistence + invalidation (owner aside F3):** `SettingsStore` implements `ResponseFormatKnowledge` — app-local `polished_recognition_settings` (`MODE_PRIVATE`, not shared/exported), key `stt_response_format_json` = JSON `Map<normalizedBaseUrl, List<modelId>>` (URL via `normalizeBaseUrl`, `@Synchronized`, no TTL, corrupt data reads as empty). `PolishedRecognitionApp` wires `responseFormatKnowledge = settingsStore` into the shared runner. `setSttModels(baseUrl, models)` (success branch of Validate & Fetch Models in `ProvidersActivity`) calls `clearResponseFormatKnowledge(baseUrl)` — only the affected endpoint loses the knowledge, a failed fetch and an LLM refresh (`setLlmModels`) do not; afterwards the next run sends `verbose_json` first again.
- **Deliberately unchanged:** multipart field names/wire shape, prompt-400 fallback in `FragmentTranscriber`/`JournalReplay`, `SttFailureClassifier`, `TranscriptionPipeline` calls, no version bump/release. `:analyzer`/batch/replay benefit via the shared runner without their own change.
- **Tests:** new `ResponseFormatPolicyTest`; `SttRequestRunnerTest` extended with format pins, successful fallback with json-shaped response, rejected json attempt (2 requests, learned knowledge stays), learned run with 400 (1 request, no switch back), key separation/runner restart, independent prompt 400, prompt preservation and MAX_ATTEMPTS; `FragmentTranscriberTest` interaction test with the real runner (format 400 does not hijack the prompt fallback, later prompt 400 keeps disabling prompts); `SettingsStoreTest` extended with persistence across instances, URL normalisation and endpoint invalidation; new `SttResponseFormatPersistenceTest` (store/runner generations, model-list refresh). Existing 400 test and regression suite green.
- **Docs:** `DOMAIN.md` drift removed (the outdated claim of a second language request with `response_format=json`); `CONVENTIONS.md` API pattern, `ARCHITECTURE.md` runner line, `decisions`/`pitfalls` above, `FEATURES.md` sentence with the implementation.
- **Device status:** release with fix (`3957cc0`) installed in place on OnePlus 7T `f6de166c` (`lastUpdateTime=2026-12-21 02:18:34`) and A03 `R7SRB06XF5K` (`02:18:56`); Pixel 10a `68251JEA307489` was skipped in this run (no known AGENTS.md serial at the time; since the owner aside in #314 it is in AGENTS.md and the follow-up build `c0fd8d5` was installed afterwards at 17:57:37). Tester checklist attached to the issue; closure on 2026-12-21 on owner instruction, `owner-verdict` removed.

## #215 — OpenRouter STT models selectable, typed model names, normalised base URL (2026-12-20, shipped — CLOSED 2026-12-21 on owner instruction, FEATURES sentence added, `owner-verdict` label removed)

- **F2 (OpenRouter listing):** `SttModelListPolicy` (pure): `wantsTranscriptionModality` gates the query parameter to exactly `openrouter.ai` (case-insensitive via `LocalNetworkGate.hostOf`, no suffix match); `fetchSttModelList` makes ONE request with `?output_modalities=transcription` for OpenRouter and ONE fallback without the parameter on non-2xx (other hosts only without the parameter). `OpenAiSttApiService.listModels`/`listModelsSync` have an optional `@Query("output_modalities")` with default `null` for this (existing callers unchanged). A successful transcription query is adopted unfiltered; otherwise the extended STT filter (`whisper`, `asr`, `transcribe`, `transcription`, `stt`, `scribe`, `deepgram`, `assemblyai`) with fallback to all IDs.
- **F1 (typed model names):** `SettingsValidation.failedChecks` checks only Empty for STT/LLM; `nonBlockingModelHints` returns `stt-model-not-in-list`/`llm-model-not-in-list` as a hint; `SettingsActivity.handleBackExit` shows the hint toast `model_not_in_fetched_list_saved` on save (save is applied, `settings_save_blocked` takes precedence, empty draft stays "Settings saved"). `ProvidersActivity.validateModelField` sets a field error only for empty text; `modelFieldAfterFetch` preserves typed names on fetch (default/clear only on an empty field). `SavedTokenGuard.attempts` couples provider writing only to `_EMPTY` now. `select_model_from_list` removed.
- **F3 + "small extra" (base URL):** `SettingsStore.normalizeBaseUrl` (canonicalProviderUrl + exactly one `/`, empty stays empty, invalid URL stays invalid); model cache (STT/LLM/reasoning efforts) normalises keys on reading and writing, `sttProfileKey` likewise; `SettingsValidation.apply` persists the normalised `baseUrl`; all three Retrofit builders (`PolishedRecognitionApp.getSttApi`/`getChatApi`, `HttpTokenProbe.api`) use it as cache key and `.baseUrl(...)`.
- **Deliberately unchanged:** Validate-&-Fetch feedback (write-through model cache, existing `models_fetched`/`token_valid`/field-error toasts), STT upload wire shape (multipart byte-identical), no version bump.
- **Owner follow-up 2026-12-21:** `OpenRouter` is now also in `stt_presets` (`https://openrouter.ai/api/v1/`, `default_model: openai/whisper-large-v3-turbo`, `models: []`); README preset table and `ProviderPresetLoaderTest` extended. Gate: model name from the verified transcription list.
- **Tests:** new `SttModelListPolicyTest` (host gating, filter, fallback, fetch preservation), extended `SettingsValidationTest`/`SettingsActivityTest`/`ProvidersActivityTest`/`SettingsStoreTest`, new `AppRetrofitUrlTest` (base URL without slash builds, invalid URL stays rejected), `ProviderPresetLoaderTest` extended with the OpenRouter STT preset. Evidence of the live probe 2026-12-20 in `decisions/stt-providers.md`.

## #224 — the wire identity fields are dropped; Groq works again (2026-11-29, shipped — GESCHLOSSEN 2026-12-12 im Sammel-Verdikt, Feld-Abwesenheit grep-belegt)

- **Incident:** switching STT to Groq Whisper broke every dictation with
  `HTTP 400 — unknown param 'session_id'` (OnePlus screenshot 2026-11-29 09:25). The two takes
  of that morning survived as incomplete Workbench dictations (the #182 journal — nothing lost).
- **Root cause:** #184 sent `session_id`/`fragment_index`/`attempt` as multipart fields; Groq's
  schema-strict API 400s on the first unknown param. "Unknown fields are ignored" was an
  assumption, not a property of OpenAI-compatible servers.
- **Fix (6fb6e87):** the serialization is gone, the LOCAL attribution stays —
  `SttRequestRunner.idempotencyFields()` deleted, the multipart body is byte-identical to
  pre-#184 (file / model / response_format / prompt); `OpenAiSttApiService` lost the
  `@PartMap extraFields` parameter from both variants (the runner was its only caller — the
  compiled five-arg signature IS the no-extra-fields guarantee). `run(sessionId, fragmentIndex)`
  and the local log records are KEPT: the fragment identity still lands in `stt-upload.json`
  (sessionId, fragmentIndex) and `stt-latency.json` (attempt 1→2→3).
- **Principle (owner):** a specific request object belongs to a specific fragment — the
  assignment lives in our own code objects and can never become a provider-compatibility
  problem. See `decisions/stt-providers.md`.
- **Consciously given up:** server-side dedupe of repeated uploads (only the own aitranscribe
  gateway ever saw the fields).
- **Tests:** the three #184 wire assertions inverted (local records MUST carry the identity);
  full suite green (`:core:test` + `:app:testDebugUnitTest`), lint 0, release on all three
  devices (OnePlus `f6de166c`, A03 `R7SRB06XF5K`, Pixel `68251JEA307489`).
- **Owner check:** (a) Retry STT on the two saved dictations — both transcribe through Groq;
  (b) a fresh dictation — no 400 toast.

## #153 — reasoning_effort on the LLM chat wire (2026-11-26, shipped)

- **What the provider says:** the opencode-go endpoint's `/v1/models` response carries per-model
  capability extensions — verbatim `capabilities.reasoning { "supported": true, "effort": ["low",
  "high", "max"] }` (probe: `/tmp/opencode/go-models.json`, 2026-11-26). The level vocabulary is
  PER MODEL: `none, minimal, low, medium, high, xhigh, max` all occur in one catalog. The standard
  OpenAI body (and the LiteLLM gateway's Whisper-only setup) carries none of it — the app treats
  the extension as optional everywhere. **Scope guard: the ticket touches ONLY the LLM polish path;
  the STT multipart upload is byte-identical to before.**
- **Request:** `ChatRequest.reasoningEffort` (`@SerializedName("reasoning_effort")`, nullable) —
  Gson omits the member when null, so a provider that never heard of the field receives a
  byte-identical request. `ModelEntry.capabilities` parses the extension additively.
- **Config:** `LlmProviderConfig.reasoningEffort: String?` rides the provider JSON round-trip
  (`readProvider`/`writeProvider` untouched — the null member is simply never serialized).
- **Cache:** `CachedModels.reasoningEfforts: Map<String, List<String>>?` — nullable on purpose;
  the Gson-bypasses-Kotlin-defaults pitfall (#101 comment) applies, readers normalize `orEmpty()`.
  TTL/prune shared with the id list.
- **Normalization:** `SettingsValidation.apply` writes the effort only when the configured model's
  cached list advertises it — a stale value decays to `null` (nothing sent) instead of going on
  the wire against the provider's vocabulary.
- **Header requirement (device finding 2026-11-26, superseding the docs' "no longer
  necessary" note):** OpenCode's **Go** endpoint answers HTTP 400 without `x-opencode-session` —
  the app sends a stable per-install UUID on Go-URLs only (`OpenCodeSessionInterceptor`, owner
  requirement: never on the Console endpoint or any other host); see `state/settings.md`.
- **Verified end-to-end on device (2026-12-13, owner verdict „it works"):** a real chat
  completion with a picked effort runs through — the probe's 401 gap was an artifact of
  keyless probing; the OpenCode-Go setup, the spinner choice and a full dictation polish
  pass on the installed release.

## #75 — provider refusals: the body decides, a budget wall is asked ONCE (2026-11-22, shipped)

- **Was:** the only refusal the app has ever produced is a spend cap that cannot clear on retry. LiteLLM answers `429` with `{"type":"budget_exceeded","message":"ExceededBudget: … Spend=5.0006, Budget=5.0"}`; the #183 matrix reads "429 → TRANSIENT", the runner spends three attempts per fragment, #185 auto-retries the parked session on the next Workbench visit — and the user is told "HTTP 429". 9 of 100 measured request records were exactly that.
- **`ProviderError` (`:core`, pure, new):** parses the error envelope defensively (`{"error":{…}}` OR flat, `type`/`code` as string OR number, HTML/empty/unparseable → `null`), collapses the message to one line, runs it through `LogRedaction` (an error page may echo the authorization header) and caps it at 300 chars. `isBudget` is true only for `budget_exceeded`/`insufficient_quota`/`quota_exceeded`, matched case-insensitively against `type` AND `code`.
- **`SttFailure.BUDGET` + `attemptsFor`:** a 4xx whose body names a budget wall is BUDGET — exactly one attempt. The attempt table is now explicit: TRANSIENT 3 (`MAX_ATTEMPTS` stays the hard bound), BUDGET/AUTH/PROTOCOL/TERMINAL 1. **PROTOCOL dropping from 2 to 1 supersedes #183's "repeat exactly once"** (the class never occurred in the device logs; the manual Retry STT of #188 covers a one-off glitch). A bare `429`, a `rate_limit_exceeded` and an HTML/empty body stay TRANSIENT.
- **The sentence reaches the user:** the exception message is `HTTP 429 — ExceededBudget: … Spend=5.0006, Budget=5.0`; `SttFailureText` maps BUDGET to "Provider budget exhausted — top up or switch provider" and the IME prefixes it to the detail, unchanged (`failureText`).
- **The latch generalises:** `FragmentTranscriber.authBlocked` became `blockedFailure: SttFailure?` covering AUTH and BUDGET. A 3-fragment session whose first fragment hits BUDGET makes ONE request; the other two are recorded as failed without one, their composed uploads still reach the journal as PENDING with `failureClass = BUDGET`. `resetFailures()` clears it (a new Send may follow a top-up).
- **Diagnostics — existing containers only:** `stt-latency` gains `headers` (`retry-after` + `x-ratelimit-*`, lowercased, 64-char values) and `providerError` (type/code/message), on the success path too; both are omitted when absent, so a pre-#75 record keeps its shape. `session.json`'s fragment record gains the additive `rateLimit` block (`httpCode`, `type`, `message`, the limit headers) written where `sttError` is written. No new file, no new stream, no Settings change.
- **LLM path:** both chat call sites parse the same envelope and raise the same carrier (`SttRequestException`, class included), message `LLM post-processing failed: HTTP 429 — …`; the RAW text is still stored (`PipelineOutcome.rawText`), unchanged.
- **Recovery:** `RecoveryReason.of("BUDGET")` → `Kind.BUDGET` ("Provider budget exhausted"), `autoRetryable` = false. `JournalReplay` records the class for free (it already stores `failure.failure.name`), so a re-run that hits the wall stays in the manual list.
- **Deliberate cut:** the issue also sketched a "gate skip" log line for a fragment that never made a request. Not built — the fragment already carries class + text in the journal AND in the bundle.
- **Tests:** 902 → **932** (`:core` 270 → 297: `ProviderErrorTest` 9, `SttFailureClassifierTest` +5, `SttRequestRunnerTest` +8 net (two PROTOCOL-retry tests rewritten), `FragmentTranscriberTest` +4, `SessionBundleTest` +1; `:app` 577 → 580: `SttFailureTextTest` +1, `RecoveryReasonTest` +1, `TranscriptionPipelineTest` +1). No version bump.
- **Docs drift fixed en route:** CONVENTIONS still claimed "PROTOCOL exactly once", `docs/ai/ARCHITECTURE.md` still described the 2-attempt PROTOCOL, and HANDOFF claimed #75's device evidence was unreadable on this host — `adb devices` on `think` shows `R7SRB06XF5K` (Samsung SM-A032F) and `f6de166c` (OnePlus HD1903), and the logs read fine under `/sdcard/Android/data/com.georgernstgraf.polishedrecognition/files/logs`.
- **Not verified:** the school gateway's own behaviour (whether it really strips the headers) — the body signal is the guarantee, not a measurement, and the header block is best-effort by design.

## #183 — STT failures are classified before anything acts (2026-11-20, shipped)

- **Was:** the runner knew "transient" (5xx/429/IOException) and "everything else". A dead token (five 401s in one session after an endpoint migration) and an unusable 200 were therefore the same category: neither stopped the hammering nor told the user anything they could act on.
- **`SttFailureClassifier` (`:core`, pure):** TRANSIENT (IOException/timeouts, 408, 429, 5xx), AUTH (401/403), PROTOCOL (a 2xx with no transcript, or an undecodable body — Gson/Retrofit validate nothing), TERMINAL (other 4xx, unexpected exceptions). `MalformedJsonException`/`EOFException` are IOExceptions and are matched BEFORE the transient branch.
- **Runner:** AUTH and TERMINAL fail immediately, TRANSIENT retries with `max(backoff, Retry-After)` (10 s per wait, 20 s per request — a longer advice fails instead of retrying early), PROTOCOL repeats the identical request exactly once. `Retry-After` accepts delta-seconds and an HTTP date (`RetryAfter`, injectable clock). The completion log carries `retryAfterMs`; `SttRequestException` carries `failure`.
- **Transcriber:** an AUTH failure sets a session latch — later fragments are recorded as failed WITHOUT a request, and their composed upload still reaches the journal. `resetFailures()`/`cancel()` clear it. PROTOCOL is journaled `NEEDS_MANUAL`; AUTH/TRANSIENT stay PENDING (retryable). "Resume after a token change" needed no new mechanism: the token is read per fragment from `SettingsStore` and `runTranscription` already calls `resetFailures()` — only the latch was missing.
- **Surfacing:** the controller wraps the failure in a `SttRequestException` carrying the class instead of a bare `Exception`; the IME maps AUTH/PROTOCOL through `SttFailureText` to a hint and APPENDS the technical detail. One Toast at stop, no new event, the bar parks PAUSED so Send retries.
- **Redaction:** `LogRedaction` (Bearer, `sk-`/`gsk_`-style keys) runs in `ResponseLoggerInterceptor` before the body reaches `stt-response.json`. The token charset excludes `"`/`'` — a `\S` class ate the JSON's closing quote and produced an invalid log body (found by test).
- **Deliberate deviation:** PROTOCOL repeats the request byte-identically instead of "a conservative shape" as the issue sketched — the only optional field is the prompt, and a prompt problem answers 4xx, not a broken 200. Recorded in DECISIONS.
- **Tests:** 807 → **840** (`SttFailureClassifierTest` 7, `RetryAfterTest` 4, `LogRedactionTest` 4, `SttRequestRunnerTest` +9, `FragmentJournalTest` +2, `FragmentTranscriberTest` +3, `SttFailureTextTest` 4). No version bump.
- **Not verified:** the school gateway itself (the reporter's network) — the caps are the guarantee, not a measurement.

## #184 — idempotent fragment uploads (2026-11-20, shipped)

- **Was:** every request was a bare multipart WAV with an optional prompt — the third attempt of fragment 7 was indistinguishable from fragment 8, so a lost acknowledgement plus a retry could append the same text twice at a server that does not dedupe.
- **Wire:** `session_id`, `fragment_index` (0-based, the journal/`session.json` key) and `attempt` go out as ordinary multipart fields through ONE `@PartMap` on `transcribeAudioSync`/`transcribeAudio`. An **empty** map omits all three, so the legacy chunk path and every server that ignores unknown fields keep the exact pre-#184 request.
- **Retries:** all attempts repeat the same identity and bump only `attempt`; the #117 prompt-rejection retry (HTTP 400) also re-sends the same identity, or a server would see two fragments.
- **Client guarantee:** `offer()` + the worker already key on the fragment index, and `transcripts.putIfAbsent` is the second line — a second success for one index is dropped with a `duplicate success … dropped` log line instead of doubling the joined text.
- **Pitfall found:** Retrofit rejects Kotlin's `Map<String, out RequestBody>` (`? extends` wildcard) — `@JvmSuppressWildcards` is mandatory, and the failure appears only at the first REAL call; the `:analyzer` `ReplayCommandTest` (real Retrofit) caught it, no mocked test could.
- **Deviation:** no new `session.json` fields — `SessionBundle.sessionId` IS the sent `session_id` and the fragment record is keyed by the same index, so duplicating them would add no verifiable information (DECISIONS entry).
- **Tests:** 802 → **806** (`SttRequestRunnerTest` +3: identity fields, retry identity, empty map; `FragmentTranscriberTest` +1: per-fragment identity). No version bump.

