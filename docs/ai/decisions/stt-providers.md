---
type: Decisions
title: Decisions — STT, LLM and Providers
description: Endpoint configuration, model listing, prompts, failure classification, retries, uploads, language handling and latency.
tags: [knowledge, decisions, stt-providers]
generated: { by: opencode/knowledge-persistence, at: 2026-12-30T17:00:00Z }
verified: { by: opencode/knowledge-persistence, at: 2026-12-30T17:00:00Z }
sources: ["#206", "#214", "#224", "#278", "#215", "#338", "#332", "#346", "#347", "#349", "#350", "#352", "#355", "#353", "#354", "#357", "#356", "#363", "#368"]
status: stable
---

# Decisions — STT, LLM and Providers

Moved out of `DECISIONS.md` in #206; entries are verbatim. New decisions in this area are appended here.

## 2026-12-30: #356 — `stt-probe self-test` parity, Python harness retired, engine-wide CPython rounding, exit-code convention (#368 S6)

- **Choice — self-test in Kotlin.** `analyzer stt-probe self-test` (alias `--self-test`, `SelfTestCommand.kt`) ports the offline check matrix of the retired Python harness `self_test()`: 125 checks over redaction, endpoint labels, ledger/JSONL/CSV snapshot, cost parsing, multipart/WAV, the 15 matrix cells, fingerprint canonicalisation + committed baseline byte-identity, shipped defaults + committed byte-identity, drift diff/confirm rules, option defaults, the Kotlin exit-code convention and CPython rounding tie cases. Prints `PASS <name>`/`FAIL <name> <detail>`, exit 0 only when all pass, 1 otherwise; offline (no network, no credentials); temp dirs cleaned in `finally`; `SelfTestCommandTest` runs it inside `./gradlew test`, so the pre-push hook covers it — `scripts/pre-push` carries no separate CLI self-test line (decision).
- **Choice — Python harness retired.** `scripts/stt-probe/probe_stt.py` is deleted (#368; git history and `docs/research/` keep the record — owner-veto default DELETE, not archive-in-tree); `scripts/stt-probe/` keeps `audio/probe.{wav,ogg}`, `fingerprint.tsv` and the rewritten `README.md`. The Kotlin CLI in `:analyzer` is now THE implementation; the external fixture contract for `matrix`/`limits` is kept unchanged.
- **Choice — rounding parity.** `ProbeRecords.roundTo` is now CPython-exact (`BigDecimal(double)` half-even, moved from the S4 `LimitsCommand` local helper into the engine) and used everywhere the harness rounded: drift `durationS` (`DriftMeasure`), cost/ledger (`ProbeRecords`), limit durations/mids (`LimitsCommand`). The shortest-decimal `BigDecimal.valueOf` form disagreed on binary-below-tie values (e.g. `137.575 → 137.57`); the tie cases are pinned in `ProbeRoundingTest` and the self-test.
- **Choice — exit codes.** `stt-probe` keeps the Kotlin convention **0** success, **1** reserved (`self-test` any-fail), **2** environment/usage/infrastructure; documented in both READMEs and asserted in the self-test. Recorded deviation: Python `SystemExit(str)` exited 1 for the same errors. `analyzer drift` keeps its own always-exit-0 status-line contract (#363).
- **Reason.** The Kotlin port replaces the 2 800-line Python harness only after parity is provable: the self-test matrix is the executable parity gate (run in JUnit/pre-push), the committed data artefacts pin the formats byte-identically, and one engine-wide rounding helper removes the last S4 parity debt.
- **Tradeoff / known limits.** The six Python `wrapper-*` checks and the `fingerprint --diff` parser checks have no direct subject any more (`--diff` is `analyzer drift`, always exit 0, default cap 5.0 USD per owner F2; no `--out`); they are mapped to the equivalent drift/scope checks and `DriftCommandTest`, and reported as deviated in the #368 report. `docs/ai/log.md` and past sections keep their historical `probe_stt.py` mentions; code KDoc in `:core` (`SttEndpointTestOrchestrator.kt`) and `sttprobe/` keeps the port-provenance reference.

## 2026-12-30: #356 — Weekly STT drift sweep as step 0: `analyzer drift` and the shared Kotlin probe engine (#363 S1)

- **Choice.** The original #356 deliverable ships as `analyzer drift` in `:analyzer` (Java-21 toolchain, `allWarningsAsErrors`, no new dependency, no Gradle change) with the shared probe engine in `analyzer/.../analyzer/sttprobe/` (`Providers`, `Auth`, `ProbeHttp`, `ProbeRecords` = `baseRecord`/`Ledger`/`Pricing`, `Fixtures`, `MatrixCells`, `Runner`) and the drift command in `analyzer/.../analyzer/drift/` (`Fingerprint`, `DriftDiff`, `DriftMeasure`, `DriftIssue`, `DriftCommand`). The raw probe client is lab-only on OkHttp/Gson and reuses `:core` value classes (`SttProbeAudio`, `BaseUrls`, `LogRedaction`, `WavPcm`/`WavWriter`/`AudioDuration`); the production request path (`OpenAiSttApiService`/`SttRequestRunner`/`SttLadderPolicy`) stays untouched (owner decision O2, raw probe client confirmed). The drift path ports the #347 harness fingerprint contract 1:1: TSV parse/render (831 keys / 224 app-relevant, byte-identical round-trip), `fingerprint_scope`, derived OpenRouter `response_format`, `LiveMeasure` cells, confirm-once diff, exit 0/1/2 rules, issue body and title formats.
- **Scheduling contract (owner decisions F2–F5).** The run is step 0 of the owner's merged janitor/triage job: weekday gate first (default `mon`, env `DRIFT_WEEKDAY`, overridable at wiring), then the dirty-clone gate (`git status --porcelain`, `git rev-list origin/main..HEAD`) — both before any network/auth/`gh`; fresh per-run work dir (`/tmp/opencode-<user>` else `java.io.tmpdir`) deleted in `finally`; per-run cap **5.0 USD** (`--budget-usd`, one constant); default scope `openrouter,groq,opencode` = 824 baseline keys (224 app-relevant; the 7 other `endpoint_existence` keys stay out); catalog-first free OpenRouter pricing fetch; **always exit 0** on every scheduled path with one status line (optionally appended to `/tmp/opencode-<user>/stt-drift.log` outside the repo). The command never commits, writes the repo, updates the fingerprint, labels or closes.
- **One open issue rule.** `gh issue list --state open --limit 100 --json number,title,body,comments`, titles starting `STT drift `; create with `--body-file -` and **no labels and no milestone**; comment only new bullets in the same two-section shape (bullet identity = full rendered line); silence on identical cells; several open → highest overlap (tie lowest number), never a second issue; bullet parsing ignores non-bullet text; a `gh` failure is logged, never thrown. Title `STT drift <YYYY-MM-DD> (app-relevant)` iff any app bullet else `(observation)`.
- **Reason.** The scheduling side of #347 must not wait for the remaining harness rewrite, and the drift path becomes the first consumer of the shared Kotlin probe engine the S2–S6 sub-issues build on; the port is pinned against the committed baseline and the harness `--self-test` cases so the Python harness can stay in place and green until S6.
- **Tradeoff / known limits.** The first live run may report a probe-size effect (baseline rows measured with 3 s clips vs the 12.4 s probe, #347 limit) — a stable difference is a confirmed change resolved by updating the fingerprint. `opencode` has no price source → `$0.01/s` fallback estimate; an expired credential reports `credential failure on previously working endpoint opencode` as infrastructure (internal exit 2 → status line, process exit 0), never a provider change. OAuth single-shot applies to the `endpoint_existence` control/probe (the harness rule); matrix cells use the retry-aware request as before. The triage→janitor merge and the step-0 wiring on think, the two observed scheduled runs and the three-month review (`STATE.md` watch line `Watch — STT drift sweep review (#356): 2027-03-30`, re-dated at wiring) stay owner-side.

## 2026-12-30: #357 — Test STT in provider settings: endpoint test result stored per endpoint and model

- **Choice.** The STT section of `ProvidersActivity` gains a `test_stt` button below `validate_stt` that runs the #354 `SttEndpointTestOrchestrator` (app helper `pipeline/EndpointTestRunner` materialises the committed probes under its own `cacheDir/stt-endpoint-test/run-<uuid>/`, runs on `Dispatchers.IO` and clears leftover run directories once when the runner is created) against the endpoint, token and model currently entered (AFK decision 9) after the #246 LAN grant gate; the orchestrator is wired in `PolishedRecognitionApp` from the shared `canReach`/`isOnline` gate lambdas (lifted to properties) and `ladderKnowledge = settingsStore`. The button is enabled only with non-blank URL, token and model, session state `IDLE` (AFK decision 4) and no running test; the missing-configuration hint shows only for missing fields (AFK decision 10); a secondary listener registered in `onResume` and removed in `onPause` refreshes the button on `Event.StateChanged` (B2). While running, the progress text replaces the result and `renderStoredResult()` is suppressed (AFK decision 5, N2). The result is stored BEFORE rendering in `SettingsStore` under the new key `stt_endpoint_test_results` in `SETTINGS_PREFS_NAME` — `Map<normalizedBaseUrl, Map<modelId, SttEndpointTestResult>>` using the `:core` record, pure-read `endpointTestResult(baseUrl, model)` tolerant of corrupt JSON/unknown cells, `rememberEndpointTestResult` one write; blank URLs ignored; no token stored. The screen shows the stored result for the fields' current pair, empty when none is stored (AFK decision 8); the text policy is the pure `ui/EndpointTestReport`: path wording from `cells` + accepted format (`verbose_json OK`; `verbose_json refused, json OK`; `verbose_json refused, json with prompt refused, json without prompt OK`; `, OGG refused, WAV OK`), `remembered` appended only when the path contains a refusal (AFK decision 3), `path()` null for a failure record (N1), guarded failure-name lookup, latency/fields/transcript helpers; the result area carries `accessibilityLiveRegion="polite"`. Failure rendering mirrors the IME label (`SttFailureText.resFor(failure) ?: R.string.ime_error`) plus the stored error text on a second line (AFK decision 6). `stt_endpoint_test_results` travels with config export/backup like `stt_ladder_knowledge` (AFK decision 1, pinned in `ConfigTransferTest`); a model-list refresh does not delete the stored result (AFK decision 2).
- **Reason.** The test button lets the owner see which request shape works and why without launching a dictation; the stored result feeds the Debugging panel (#358) and survives leaving the screen, while the pure report keeps wording testable without Android and the single orchestrator/runner path keeps test and dictation behaviour identical.
- **Tradeoff / known limit (N5, AFK decision 12).** Decisions 2 and 3 together leave a stored result line containing `remembered` after a model-list reload: the reload clears the learned shape (`setSttModels` → `clearSttLadderKnowledge`), while the stored test result stays; the owner can overturn either decision (deleting the stored result of an endpoint together with its learned shape). One result per `(normalizedBaseUrl, model)` — a new run replaces it, no history, no sharing; the orchestrator itself is untouched; a recorded `remembered` after an OGG-only refusal follows the literal path rule (any refusal in the path).

## 2026-12-30: #354 — endpoint test orchestrator in `:core` (one request path; a confirmed success replaces the learned shape, the runner gains a pinned shape parameter)

- **Choice.** A pure-JVM `SttEndpointTestOrchestrator` finds the best request shape for one endpoint+model through the app's own request path (`SttRequestRunner`, never a second path): it walks OGG first then WAV from `SttRequestShape(verbose_json, prompt = true)`, ignoring learned knowledge and shipped defaults; each rung is sent with the new optional `SttRequestRunner.run` parameter `pinnedShape: SttRequestShape? = null` (when set, exactly that shape goes on the wire — format from the shape, prompt only when `shape.prompt` — `startingShape` is not consulted, the ladder decision is skipped and no knowledge is written; `null` keeps #355 behaviour). A rung is refused only on the shared predicate `SttLadderPolicy.isRefusal(httpCode, failure)` (HTTP 400 `TERMINAL`), repeated once (spurious 400 confirmed away), then stepped by `SttLadderPolicy.next`; any other failure aborts the whole test at once with its `SttFailure` + message. On success it calls `SttLadderKnowledge.rememberShape(baseUrl, model, LearnedSttShape(format, promptRefused))` once — replacing BOTH dimensions in one write, also after a WAV-only success; the method has no default body because a merging default could never clear a stored prompt refusal. On total failure/abort nothing is written. `SttEndpointTestResult` records `cells` (`response_format_json`, `param_prompt`, `format_ogg`: `accepted`/`refused`/`not_tested`), `acceptedFormat`, `encoding`, sorted `responseFields`, `transcript`, `latencyMs` (successful request alone), `testedAtMs`, `failure`, `errorMessage`. The prompt sentence is the `:core` constant `"The quick brown fox jumps over the lazy dog."` (overridable). The single committed probe (`scripts/stt-probe/audio/probe.{wav,ogg}`) is packaged as a `:core` Java resource by `processResources` and read through the class loader via `SttProbeAudio`; no second committed copy. The orchestrator's own runner has `logger = null` and `onCompletion = null` (no evidence record, no latency profile sample).
- **Reason.** The endpoint test must test the real request path with the real ladder semantics, and the learned knowledge must be replaced from the test result only on a confirmed success; pinning the shape keeps one additive runner API change and avoids a scratch knowledge object.
- **Tradeoff / known limit.** A prompt refusal costs 5 requests (rungs 1 and 2 refused twice, rung 3 accepted) because the ladder is format-first; a WAV-only success still learns the shape (encoding is not a learned dimension) while `format_ogg` stays `refused` in the result; the endpoint test is the second, deliberate writer of `SttLadderKnowledge` beside the runner. No UI (#357), no other axes, no user-visible change.

## 2026-12-30: #353 — ladder steps in the IME, bottom-rung hint

- **Choice.** `SttRequestRunner.run` gains a defaulted last parameter `onStep: ((Step) -> Unit)? = null` with a nested `Step(from, to, httpCode)` data class, invoked synchronously only when the next attempt is actually sent (none for non-rung failures or a rung decided on the last allowed attempt; AFK decisions 3 and 11). A `run` parameter, not a constructor callback, because one runner is shared by the live fragment path, `JournalReplay` and the batch path. `FragmentTranscriber` gains last constructor parameter `onLadderStep: ((Step?) -> Unit)? = null`, forwards each step and emits the closing `null` in a `finally` around the runner call (success, failure, cancellation). `VoiceSessionController` adds `Event.LadderStep(step)` and `Event.LadderStepEnded`, wired in `buildTranscriber()`, and re-wraps a fragment failure with `SttRequestException.withMessagePrefix("$where: ")`; `PolishedRecognitionService.handleEvent` ignores both events (IME-only). `SttRequestException` gains `atBottomRung: Boolean = false` (the failed attempt was `json` without prompt), `withBottomRung()` and `withMessagePrefix(prefix)` carrying every field. The IME shows the step in the existing `ime_stage_text` — `ime_stage_switching_format` "Switching response format…" when the format changes, else `ime_stage_retrying_no_prompt` "Retrying without prompt…" — visible when `PROCESSING` or a step is active; the previous status returns on `LadderStepEnded` or the next `StageChanged`, and `StateChanged(IDLE)` clears the step text too (AFK decisions 1, 2, 10). Only `SttFailure.TERMINAL` + `atBottomRung` appends "Check your STT settings" (`SttFailureText.bottomRungHint`, `ime_stt_check_settings`) on a second line in `failureText` (AFK decisions 4, 5, 6); the raw-mode rescue toast carries no hint (AFK decision 13). No translation (AFK decision 8), no layout or `data-id` change, no change to `SttLadderPolicy` or the wire shape.
- **Reason.** The user sees what the ladder is doing, and a bottom-rung failure points at Settings; showing the step in the stage line reuses the one existing status element (ticket's alternative accepted as AFK decision 1) without a new view.
- **Tradeoff / known limit.** A step in RECORDING/PAUSED transiently shows the stage line in the top row (wrap-content head still inside the wrapping `FlexRow`); steps on the batch path (`TranscriptionPipeline.runStt`) and `JournalReplay` are not shown; the bottom-rung rule is shape-based, so a 404 at an already-learned `json` shape without prompt also sets `atBottomRung` while the default `verbose_json` shape never steps on 404 (Groq) and shows the plain error. Fragment 0 never carries a prompt, so on a model with a `json` starting format fragment 0 is at the bottom rung from its first request: any TERMINAL failure there carries the hint, while the same failure on a later stitched fragment does not.
- **Also stored elsewhere.** The IME side (`ime_stage_text` visibility rule, `failureText`) lives in [ime-field.md](ime-field.md); the #308 entry is amended for the step visibility.

## 2026-12-30: #355 — the starting shape is learned → shipped default → richest

- **Choice.** One pure function `SttLadderPolicy.startingShape(known: KnownSttShape, shipped: SttDefaultShape?): SttRequestShape` resolves both dimensions per dimension in the fixed order learned shape → shipped default → richest shape (`verbose_json` + prompt); `SttRequestRunner.startingShape(baseUrl, model)` exposes it. The runner starts from that shape (`response_format` from it; no prompt when the shape refuses the prompt); `FragmentTranscriber` and `JournalReplay` ask the same function for the prompt and drop their own knowledge parameters (the stitch seam gates stay). `SttLadderKnowledge.known(baseUrl, model)` is additive and reports per-dimension learned values (`null` = unknown); `learned()`/`promptRefused()` keep their #350 meaning. The shipped lookup is `SttDefaults` (final `:core` class, lazily loaded `shipped` from the classpath resource `com/georgernstgraf/polishedrecognition/stt-defaults.json`, `formatVersion == 1` only, tolerant parse catching every `Throwable`, keys and queries normalized by `:core` `BaseUrls`, never remote); the runner takes it as last constructor parameter `sttDefaults: SttDefaults = SttDefaults.shipped`, so the app and the analyzer inherit the defaults by construction (#358 reads the same class). **#354 bypass:** a runner built with empty knowledge and `SttDefaults(emptyMap())` resolves to the richest shape and ignores learned knowledge, stated in the KDoc and pinned by a test.
- **Normalization.** `canonicalProviderUrl`/`normalizeBaseUrl` moved unchanged from `SettingsStore` into `:core` `config/BaseUrls`; `SettingsStore` delegates, existing tests pass unchanged, new `BaseUrlsTest` pins both in `:core`.
- **Learning unchanged.** Knowledge is still written only on the 2xx-with-transcript branch for the dimension of the rung whose request succeeded; a run that succeeds from the shipped default learns nothing. `setSttModels` still clears the endpoint's entry, so the shipped default applies again after a refresh.
- **Analyzer replay guard (code review B1).** `ReplayCommand.send` asks `pipeline.runner.startingShape(baseUrl, model)`; when a prompt is given and that starting shape refuses the prompt, the arm is recorded as a failed attempt with its own error (`prompt not sent: refused by the learned or shipped starting shape`) and sends nothing. The #346 guarantee stays intact: no un-prompted transcript is ever recorded under a prompted arm (the runner's `RunResult.promptRefused` stays false when the starting shape dropped the prompt, so the old `prompt != null && promptRefused` guard alone was not enough). The report counts those arms separately (`N prompted arm(s) not sent`) and prints its own hint (the endpoint refuses the prompt) instead of the stale-model HTTP-400 hint.
- **Reason.** A measured default removes the known first-request 400s for providers the fingerprint sweep already tested, without a second hand-maintained table; per-dimension merging keeps a learned value from one dimension while the shipped default or the richest shape fills the other.

## 2026-12-29: #350 — wording-independent ladder, learn on success, persisted format+prompt knowledge

- **Choice.** The two ad-hoc rungs (`ResponseFormatPolicy.isUnsupportedVerboseJson` keyed on the 400 wording and the #346 prompt boolean) become ONE pure decision in `:core`: `SttRequestShape(responseFormat, prompt)` + `SttLadderPolicy.next(shape, httpCode, failure)` returns the next shape only for an HTTP 400 classified `TERMINAL` — format rung first (`verbose_json` → `json`, prompt kept), then the prompt rung (drop the prompt once on `json`), `null` at the bottom rung and for every AUTH/BUDGET/OFFLINE/LOCAL_NETWORK/TRANSIENT/PROTOCOL or non-400 TERMINAL failure. A rung is the next attempt within `MAX_ATTEMPTS = 3`, costs no backoff and writes no knowledge; `cacheKey` stays in the policy. `ResponseFormatPolicy.kt`/`ResponseFormatKnowledge.kt` and `ResponseFormatPolicyTest` are deleted (`SttLadderPolicyTest`).
- **Learn on success.** `SttLadderKnowledge` (`learned(baseUrl, model)`, `promptRefused`, `rememberFormat`, `rememberPromptRefused`; `LearnedSttShape(responseFormat = verbose_json, promptRefused = false)`; `InMemorySttLadderKnowledge` default) is written only on the 2xx-with-transcript branch, and only for the dimension of the rung whose request succeeded (`lastRung` survives transient retries of the same shape; a failed chain learns nothing). The runner starts from the learned format and does NOT consult prompt knowledge itself; the callers gate the prompt and ask `promptRefused(baseUrl, model)`.
- **Sharing seam.** `SttRequestRunner.ladderKnowledge` is a public `val`; `FragmentTranscriber(..., ladderKnowledge = sttRunner.ladderKnowledge)` and `JournalReplay(..., ladderKnowledge = runner.ladderKnowledge)` default to it, so the app (wired once `ladderKnowledge = settingsStore` in `PolishedRecognitionApp`) and the analyzer (`RunCommand` builds the runner and the transcriber from it) share one object by construction; no caller keeps a session `promptDisabled` flag. `RunResult.promptRefused` / `SttRequestException.promptRefused` keep their #346 meaning.
- **Persistence.** `SettingsStore` implements `SttLadderKnowledge` under `stt_ladder_knowledge` (`Map<normalizedBaseUrl, Map<model, {responseFormat, promptRefused}>>`, nullable fields merged per dimension, `@Synchronized`, no TTL, corrupt/missing data reads as defaults; since the review follow-up `45fa216` a stored format other than `verbose_json`/`json` — possible through a hand-edited or imported configuration, because the key is exported and imported — reads as not learned). The old #215 key `stt_response_format_json` is never read (no migration) and is removed in the same preference edit as the first write of the new key. `setSttModels(baseUrl, …)` clears the endpoint's whole entry (both dimensions); `setLlmModels` and a failed fetch do not. **Fact:** the new key sits in `polished_recognition_settings` like the old one, so `ConfigTransfer` (export/import) and the OS backup rules include it exactly as they included the old key — excluding it is outside #350.
- **Consequence documented in code/docs.** A chain that ends in failure learns nothing, so the next fragment retries the prompt once (smallest reversible step under "learn only from confirmed success"). The #346 callers' session flag is gone; the knowledge (in-memory or persisted) is the single source for the prompt gate.

> **Superseded in part by #355:** the callers no longer take a `ladderKnowledge` parameter; `FragmentTranscriber` and `JournalReplay` gate the prompt on `SttRequestRunner.startingShape(baseUrl, model)` (learned → shipped default → richest, `SttLadderKnowledge.known`), and the runner starts from that same shape.

## 2026-12-29: #352 — shipped STT defaults are generated offline from the fingerprint

- **Choice.** New offline harness subcommand `defaults` derives `core/src/main/resources/com/georgernstgraf/polishedrecognition/stt-defaults.json` from the committed fingerprint. Top-level `formatVersion` (1) + `entries`; `entries` keyed by normalized base URL, then model, with `responseFormat`, `prompt` and `fingerprintDate` per entry. Only the three app-relevant axes `baseline_verbose`, `response_format_json`, `param_prompt` feed it: `verbose_json` iff `baseline_verbose` 200/ok; `json` iff `baseline_verbose` 400 non-ok AND `response_format_json` 200/ok; `prompt` `true`/`false` on `param_prompt` 200/ok / 400 non-ok; unknown dims omitted, empty entries dropped. `:batch` models and the probe model skip by name; base URLs come from `PROVIDER_BASE` via a Python counterpart of `SettingsStore.normalizeBaseUrl` (pinned to the Kotlin test cases), unknown provider exits 2.
- **Reason.** #355 makes the app read a single compiled-in source of measured defaults without a second hand-maintained table; the date is a required `--date YYYY-MM-DD` with no default so a stale fingerprint cannot go unnoticed, and `:core` is pure JVM so a classpath Java resource (not an asset) is the packageable location.
- **Alternative considered.** Reading `fingerprint.tsv` at runtime — rejected (not packaged into the APK, TSV is harness bookkeeping with 831 keys); a Kotlin constant table — rejected (second source, drifts silently). Top-level date — rejected (per-entry date keeps the date with the data).

## 2026-12-29: #349 — honest SttResponse (language_probability removed) and :batch filter

- **Honest `SttResponse`.** `SttResponse` declares only `text` and `language`; `languageProbability` (`language_probability`) is removed from the DTO, the seam evidence (`stt-fragment.json`) and `stt-text.json` (`SttLog`), `FragmentTranscriber.Drained`, `TranscriptionPipeline.SttResult` and `VoiceSessionController.toSttResult`. Gson ignores unknown members, so a provider that still sends the field keeps parsing. `{{source_language_clause}}` keeps the single sentence "The STT service transcribed audio spoken in <Name>." (already what `strings.xml` documents); the probability variant is gone and no prompt is migrated.
- **`:batch` filter.** `SttModelListPolicy.isSyncUsable(id)` is `!id.endsWith(":batch")` (exact, case-sensitive suffix, every host); applied in `selectModels` on both branches (also the fallback-to-all) and in `SettingsStore.getSttModels` at read time, so cached lists on existing installs stop offering the four OpenRouter sync-404 ids without a re-fetch. The stored JSON cache stays unchanged. The mock server `scripts/mock_stt_llm.py` no longer returns the field; `scripts/stt-probe/**`, `samples/results/**` and `docs/research/**` stay untouched (measured data).

## 2026-12-29: #346 — the prompt rung moves into SttRequestRunner

- **One request path, both rungs in the runner.** The format rung (#215 follow-up) and the prompt rung (#117) both live in `SttRequestRunner.run`: a prompted request answering any HTTP 400 is retried once without the prompt — no backoff, no knowledge written, next attempt within the shared `MAX_ATTEMPTS = 3`. When one 400 carries both signals the format rung wins (`verbose+prompt → json+prompt → json without prompt`). `run` returns `Result<SttRequestRunner.RunResult>` (`response`, `promptRefused`, `sentAtMs`, `receivedAtMs`); `SttRequestException` carries `promptRefused: Boolean = false` for a failure after the rung, so the callers (`FragmentTranscriber`, `JournalReplay`) only read the flag for their per-session `promptDisabled` and keep one `run` call per fragment.
- **Latency and evidence.** `RunResult.sentAtMs`/`receivedAtMs` are the successful attempt's wall clock alone (also after transient/format retries; a new `nowMs` clock seam makes it deterministic in tests). One `stt-upload` record per `run`; `stt-latency` attempt numbers stay continuous across the ladder (no `promptChars` on the prompt-less attempt) — AFK decision 5.
- **Analyzer guard.** `ReplayCommand.send` turns a prompted arm with `promptRefused` into a failed `Attempt` ("prompt refused by provider (HTTP 400)", no text) — a refused prompt must never be mis-attributed as the un-prompted transcript in `replay.json` or the stitching A/B. The one extra prompt-less request is accepted.
- **Known differences (AFK decision 4, N1, N5).** The prompt rung shares the single `MAX_ATTEMPTS` budget of the run (today the caller's second `run` had a fresh 3): prompt refused + transient failures stops at 3 requests, and attempts exhausted before the refusal (e.g. `500, 500, 400` with prompt) fail with `promptRefused = true` and send no prompt-less request. Bundle timestamps now exclude every retry kind, not only the 400 retry.

> **Superseded in part by #350:** both rungs became one pure, wording-independent `SttLadderPolicy` (any HTTP 400 `TERMINAL`, format rung first), and the callers' `promptDisabled` session flag was replaced by the learned `SttLadderKnowledge` (`promptRefused(baseUrl, model)`); see the #350 entry above.

## 2026-12-29: #347 — Sweep 1 fingerprint: fixed semantic cells, confirmation before report, credential failure is infrastructure

- **Fingerprint format.** `scripts/stt-probe/fingerprint.tsv` is a TSV with header `provider, model, axis, appRelevant, httpStatus, classification, errorClass, responseFields`, one line per `(provider, model, axis)` sorted by that triple, no timestamp/latency/cost; `responseFields` is the sorted `_keys` list joined with `,`. `appRelevant` is `true` for exactly six fixed axes: `baseline_verbose`, `response_format_json`, `param_prompt`, `format_ogg`, `limit_duration_bound`, `limit_bytes_bound`. Identical duplicates collapse; conflicting duplicates reduce deterministically to the lexicographically greatest tuple (none in the committed baseline).
- **Bookkeeping axes skipped.** `catalog`, `limit_duration`, `limit_bytes`, `limit_duration_summary`, `limit_bytes_summary` are not fixed probe cells (variable row count/values); the two `*_bound` axes carry the limit cells. The committed CSV has 849 keys, 9 multi-row keys and 2 differing tuples — both in the skipped bisection axes; the kept baseline has 831 keys (224 app-relevant).
- **Confirm before report.** `fingerprint --diff` measures the baseline cells in scope with the committed probe (`audio/probe.{wav,ogg}`), compares, and re-measures each differing cell exactly once. Re-measured == fresh ⇒ confirmed change (exit 1, deterministic Markdown issue body with `App-relevant`/`Observation` sections, no date); re-measured == baseline ⇒ transient, not reported (exit 0); anything else ⇒ unstable measurement (exit 2). Only the parser's `--from-csv` and `--diff` modes exist; filters restrict measurement and comparison.
- **Exit-code ownership.** Exit 1 comes only after a confirmed change and the printed body; every infrastructure failure in the `--diff` wrapper maps to exit 2 on stderr without stdout body — missing baseline/probe, unreadable CSV, network error, cap reached, any `not measured (...)` cell (no key or budget), unstable re-measurement, and unexpected exceptions/`SystemExit` of reused helpers.
- **Credential failure on a previously working endpoint is infrastructure.** If a provider has at least one successful baseline cell (`ok`/`exists`/HTTP 200) and the fresh or re-measured value has no credential, HTTP 401/403, `unclear (auth/base)` or `not checked (http 401)`, the run is exit 2 with `credential failure on previously working endpoint <provider>`, never a diff. OAuth `refresh` is never sent or used (`credential_for` returns only `key`/`access`).
- **Budget.** `fingerprint --diff` requires `--out` (fresh directory, ledger starts at 0) and has a per-run default cap of 0.20 USD (`--budget-usd`); the #347 smoke pinned 0.05 explicitly. A request blocked by the cap is recorded `not measured (budget)` and leads to exit 2.
- **Live proof.** One paid smoke run (`--endpoint groq --model whisper-large-v3-turbo`, 19 cells, cap $0.05) returned exit 0 (no change), cost $0.00746683; the baseline was not changed by the smoke.

## 2026-12-29: #332 — measured STT capabilities keep the wire shape; the app caps bind, not provider limits

- **The non-streaming wire shape stays.** Measured over 45 OpenRouter + 2 Groq models (`docs/research/2026-12-stt-endpoints.md`): multipart with exactly `file`, `model`, `response_format`, optionally `prompt` is accepted everywhere; the JSON body (`input_audio` base64) adds nothing (works on all 41 synchronous OpenRouter models, rejected by Groq with 400 `invalid_multipart_form`, ×4/3 overhead) and is not adopted. OpenRouter rejects `text`/`srt`/`vtt` for every model, and 14/45 models reject `verbose_json` with the exact sentence `ResponseFormatPolicy` matches — the existing `verbose_json` default + one-shot `json` fallback (persisted per `(normalizedBaseUrl, model)`) covers all of them; no allow-list, no host gate, no new setting.
- **No pre-upload byte check, no 413 fallback.** No provider limit below the confirmed bounds 300 s / 25 MiB was found: all four representative models (OpenRouter `openai/whisper-large-v3-turbo`, `qwen/qwen-audio-3.1-asr-flash`; Groq `whisper-large-v3-turbo`, `whisper-large-v3`) accept exactly 300 s OGG (882 882 B) and 25 MiB WAV (26 214 400 B) with HTTP 200. The app's own 25 MB / 300 s cap (`WavChunker.MAX_CHUNK_BYTES`/`MAX_CHUNK_SECONDS`) is the binding constraint.
- **Model list:** the OpenRouter transcription list contains four `:batch` models that answer 404 "This endpoint is a batch-only endpoint and cannot be used with the synchronous transcription API." on every call; `fish-audio/transcribe-2-pro:free` works. `/audio/transcriptions/models` (40) is the stricter, exact synchronous list compared with `/models?output_modalities=transcription` (45). Preferred fix (follow-up): filter `:batch` out of the STT picker / prefer the 40-entry catalog.
- **`keyterms`/`diarize` stay opt-in and catalog-guided.** `keyterms` works on 20/45 OpenRouter models (catalog claims 23; `openai/whisper-1`, `openai/gpt-4o-mini-transcribe`, `openai/gpt-4o-transcribe` answer `HTTP 400: Invalid request.`); `diarize` only on the 8 catalog models + both Groq whisper models and only with `verbose_json`; `prompt` works on 40/45 OpenRouter + both Groq (one 400: `nvidia/parakeet-tdt-0.6b-v3`); OpenRouter ignores unknown fields, Groq rejects them (`unknown param`) — the #224 exactly-four-fields rule stays.
- **Response DTO:** `language_probability` is returned by 0 of 47 models (elevenlabs returns `language_confidence`); `language` only by 17/47 verbose_json answers; `duration`/`segments`/`usage` exist on most verbose_json answers. No provider echoes `model`/`provider`.
- **Follow-up issue (not implemented here):** drop `:batch` IDs from the STT model list (or prefer `/audio/transcriptions/models`), honest `SttResponse` fields, `keyterms`/`diarize` only where measured; details in the report's `Recommendation / implementation plan` section.

## 2026-12-28: #338 — an answered server without a token proof is `HTTP_ANSWERED`, not "offline"

- **Classification (`SavedTokenGuard.Outcome`, sealed since #338).** Every server answer other than 2xx and 401/403 is `HTTP_ANSWERED(status)`: 404/405 from a server without `GET /models` (a stock `whisper-server` answers 404 on `GET /v1/models` while `POST /v1/audio/transcriptions` works), 400 (the OpenCode Go endpoint without its session header, #153), 429, 5xx and a leftover 3xx. The modelless LLM listing (`HttpTokenProbe.classifyListingWithoutModel`) likewise returns `HTTP_ANSWERED(code)` for every answer except 401/403 — a 2xx listing still never reads as `VERIFIED` (#278 F5). `UNREACHABLE` is reserved for the absence of any server answer (timeout, DNS, offline, exception; synthetic `code <= 0`). The owner matrix from #278 is unchanged: only 401/403 is `AUTH_REJECTED`, rolls back and probes the predecessor once (F3/F4); `HTTP_ANSWERED` and `UNREACHABLE` keep the token saved.
- **Wording.** `HTTP_ANSWERED` shows the new string `settings_token_http_unverified` = "%1$s token not verified (HTTP %2$d) — saved" (never the word "offline"); `UNREACHABLE` keeps the existing `settings_token_unverified` ("… (offline) — saved") unchanged. The `settings` log keeps the stable outcome names (`VERIFIED`/`AUTH_REJECTED`/`HTTP_ANSWERED`/`UNREACHABLE`) and adds `"httpStatus":<code>` for `HTTP_ANSWERED` only; token material stays out (only `tokenLen`).
- **Validate & Fetch Models against a missing `/models` route (F2).** HTTP 404/405 on the final listing response — after the one-shot OpenRouter fallback in `SttModelListPolicy.fetchSttModelList` for STT, and on the direct listing for LLM — is `SttModelListPolicy.FetchResult.ListingUnavailable(code)`: no error at the token field (`error = null`), no model-cache write (`setSttModels`/`setLlmModels`, so the `stt_response_format_json` knowledge stays), the typed model name and dropdown stay untouched, and the toast `model_list_unavailable` = "Model list unavailable (HTTP %1$d) — type the model" is shown for STT and LLM alike. Every other non-2xx status (401/403/5xx …) keeps the existing `HTTP <code>[: detail]` error at the token field; the exception path is unchanged.
- **Known exception (code review N3).** A 2xx whose `/models` body the Gson converter cannot parse throws into the probe `catch` and still reads `UNREACHABLE` ("offline"); the plan kept `catch -> UNREACHABLE`, so this rare case stays outside #338.
- **No alternative token confirmation without `/models`.** Deliberately no test transcription and no other probe: the next real dictation validates the token anyway (401/403 sets the existing AUTH class/session latch, #183), and `Test Token` stays the LLM mini chat.
- **Tests.** `SavedTokenGuardTest` (classification incl. 404/405 ≠ offline/AUTH_REJECTED, `HTTP_ANSWERED` wording, 404 verdict keeps the token and probes no predecessor, modelless listing), `SettingsActivityTest` (log pin `outcome=HTTP_ANSWERED`/`httpStatus=404`), `SttModelListPolicyTest` (`isListingUnavailable`/`classifyFailure`, OpenRouter fallback before classification), `ProvidersActivityTest` (404 hint for STT and LLM without error/cache write, 401 keeps the field error, via the `ProvidersActivity.ModelFetcher` seam), `ToastTextPolicyTest` (both new strings within the 70-character budget).

## 2026-12-21: #215 (Follow-up) — `response_format` compatibility for OpenRouter STT models

- **Response-driven, one-time `json` fallback only on HTTP 400 with a format hint.** STT sends `response_format=verbose_json` by default (returns `text` + `language` in one call). Some OpenAI-compatible models — observed on `meta/muse-voice-transcribe-1.0` at `https://openrouter.ai/api/v1/` (sessions `stt-response_5/6.json`, Release 1.7.2 / OnePlus 7T) — reject the value with HTTP 400: "The selected model does not support response_format \"verbose_json\". Use \"json\" instead."; other models on the same endpoint (`assemblyai/universal-3-5-pro`, `microsoft/mai-transcribe-2.5`, `cohere/transcribe-2-nano`) accept `verbose_json`. The server remains the authority: **no** model allowlist code, **no** host gate, **no** new setting. `ResponseFormatPolicy` (pure) recognises the situation only when `httpCode == 400` and the provider sentence (`ProviderError.message`) or — if the body did not parse — the raw error body mentions `response_format` or `verbose_json` case-insensitively. A prompt 400 (`unknown param 'prompt'`) does not fall under this.
- **The fallback costs no backoff, keeps prompt and audio, and stays within `MAX_ATTEMPTS`.** The `SttRequestRunner` remembers the pair, retries once with `json` as the next attempt (the attempt number in the `stt-latency` log stays honestly consecutive), bypasses the `TERMINAL` attempts=1 for exactly this format switch, but never `MAX_ATTEMPTS = 3`. The `attemptsFor` table remains unchanged for all other errors. The prompt is not dropped; the independent prompt-400 fallback in `FragmentTranscriber`/`JournalReplay` remains effective unchanged. A `json` attempt that is 400 again ends after exactly two requests and never switches back to `verbose_json`.
- **Owner decision F3 (2026-12-21, sharpened): knowledge is persisted, not only held in the process.** "Ein Modell ändert seine Fähigkeiten nie, schon ein Extra-400 pro App-Lebenszyklus ist zu teuer." ("A model never changes its capabilities; even one extra 400 per app lifecycle is too expensive.") The `ResponseFormatKnowledge` seam (`:core`) keeps `:core` free of Android types; the default is `InMemoryResponseFormatKnowledge` (tests, `:analyzer`). The app passes in `SettingsStore`: `polished_recognition_settings` (`MODE_PRIVATE`, app-local, not shared/exported), key `stt_response_format_json` with JSON `Map<normalizedBaseUrl, List<modelId>>`, URL keys via `normalizeBaseUrl` (`…/v1` ≡ `…/v1/`), `@Synchronized` read-modify-write, no TTL, corrupt data reads as empty.
- **Invalidation on a successful model-list refresh.** `setSttModels(baseUrl, models)` (the success branch of Validate & Fetch Models in `ProvidersActivity`) calls `clearResponseFormatKnowledge(baseUrl)` and deletes the learned knowledge **only for this endpoint**; other endpoints remain untouched, a failed fetch leaves it in place, an LLM refresh (`setLlmModels`) does not touch STT knowledge. Afterwards the next run sends `verbose_json` first again.
- **`json` returns no `language`/`language_probability`.** The source-language clause is dropped as for any provider without a language field (accepted, F2); no additional language-detection request. `SttResponse`/`TranscriptionPipeline` already handle `null` correctly.
- **Evidence.** `SttRequestLog` gets a nullable field `responseFormat` (completion records only; the `stt-upload` record keeps the same shape). No multipart field name changed, no LLM chat path touched.
- **Evidence/tests:** new `ResponseFormatPolicyTest`, extended `SttRequestRunnerTest` (format pins, fallback with json-shaped response, rejected json attempt, learned run with 400, key separation, prompt preservation, independent prompt 400, MAX_ATTEMPTS), interaction test in `FragmentTranscriberTest` with the real runner, `SettingsStoreTest` (persistence across instances, URL normalisation, endpoint invalidation), new `SttResponseFormatPersistenceTest` (store/runner generations + model-list refresh). The outdated claim in `DOMAIN.md` (second language request with `response_format=json`) is removed.

> **Superseded in part by #350:** the format fallback is no longer keyed on the 400 wording (`ResponseFormatPolicy` is deleted) — any HTTP 400 `TERMINAL` walks `SttLadderPolicy` (format rung first, then prompt), and the persisted seam is `SttLadderKnowledge` under `stt_ladder_knowledge` (the old `stt_response_format_json` key is never read and removed on the first write); see the #350 entry above.

## 2026-12-20: #215 — OpenRouter transcription models, typed model names, normalised base URL

- **F2 — `?output_modalities=transcription` only for host `openrouter.ai`.** Live probe 2026-12-20: the parameter returns 40 transcription models incl. `assemblyai/universal-3-6-pro`; without the parameter (or with an unknown parameter such as `?bogus_param=1`) OpenRouter returns HTTP 200 with the full chat list (~450), only an invalid `output_modalities` value returns HTTP 400 (ZodError). The query parameter nevertheless remains strictly gated to `openrouter.ai` (`SttModelListPolicy.wantsTranscriptionModality`, exact host via `LocalNetworkGate.hostOf`, case-insensitive, no suffix match) — schema-strict providers may reject unknown parameters (`pitfalls/stt-providers.md`, Groq 400 #224). On non-2xx a one-time fallback to `/models` without the parameter; a successful transcription query is adopted unfiltered, other hosts use the extended client filter (`whisper`, `asr`, `transcribe`, `transcription`, `stt`, `scribe`, `deepgram`, `assemblyai`) with fallback to all IDs.
- **F1 — the strict #50 in-list rule is retired.** For STT AND LLM a typed model name not in the fetch list is accepted on save; `SettingsValidation.failedChecks` only checks Empty (`STT_MODEL_EMPTY`/`LLM_MODEL_EMPTY`), `nonBlockingModelHints` returns the in-list violation as a non-blocking hint, `SettingsActivity.handleBackExit` shows a hint toast for it instead of "Settings saved" (blocking errors take precedence). No red field error any more (`validateModelField` only flags empty). Fetch preserves typed names (`SttModelListPolicy.modelFieldAfterFetch`), preset default/clear only on an empty field.
- **F3 + "small extra" — normalise the base URL.** `SettingsStore.normalizeBaseUrl` = `canonicalProviderUrl` (trim, scheme/host lowercase, trailing slashes removed) + exactly one `/`; empty stays empty, other invalid URLs stay invalid. Persisted `baseUrl` (`SettingsValidation.apply`), model-cache keys (STT/LLM/reasoning efforts, reading AND writing) and all three Retrofit builders (`getSttApi`, `getChatApi`, `HttpTokenProbe.api`) use the normalisation — `baseUrl must end in /` can no longer occur. Old cache entries under raw URLs go cold once (deliberately no migration).
- **Validate & Fetch stays unchanged:** write-through of the model cache, provider values only when leaving Settings, existing toasts/errors (`models_fetched`, `token_valid`, `settings_save_blocked`) untouched; only the F1 hint toast on Settings save is new.
- **Owner follow-up 2026-12-21 — OpenRouter as STT preset:** `provider_presets.json` `stt_presets` now contains `OpenRouter` (`https://openrouter.ai/api/v1/`, `models: []`, `default_model: openai/whisper-large-v3-turbo`, model confirmed in the OpenRouter transcription list) — the path to the reporter's setup without manual URL/model entry; README preset table updated.
- **Owner follow-up 2026-12-21 — `response_format` compatibility (reopening, separate entry above):** models that reject `verbose_json` get a one-time, persistently learned `json` fallback; see "2026-12-21: #215 (Follow-up)".

## 2026-12-12: #278 — a rollback verifies itself and checks its predecessor

- **The return value is proof, not intent.** `rollbackSttToken`/`rollbackLlmToken` write
  in ONE `@Synchronized` block and then read back via `readProvider`; `RollbackResult`
  (APPLIED/SUPERSEDED/FAILED) says what the store resolves NOW. The message depends on the verified
  final state — the shipped build `8ded45c` claimed "the previous token is kept" because it
  read a setter's return value as success while the rejected token remained effective.
- **Deliberate deviation from the #214 vault rule in `writeProvider`.** The rollback writes the
  vault UNCONDITIONALLY — even with an empty predecessor and a shared endpoint. Precisely the
  `canonical != otherCanonical` skip let the rejected token survive as a vault entry, which
  `readProvider` then resolved again. The switch reminder of the other type is dispensable
  (its ACTIVE token wins on read, the next Apply recreates it); a rejected token
  is nowhere.
- **The predecessor is checked, not believed (owner decision F4).** Exactly ONE follow-up probe
  decides: 2xx keeps it, 401/403 deletes it (secret and vault, read-back-verified) and requests
  a valid token, everything else keeps it as explicitly "not verified". With a
  changed endpoint the predecessor is the vault entry of the NEW URL, never the active token of the
  old provider (#214).
- **LLM via mini chat (F5), STT on listing.** A `/models` 2xx proves nothing for the LLM token
  (unauthenticated on OpenRouter) and therefore reads as "not verified", never as VERIFIED;
  the ping (`max_tokens=1`) runs on the chat client so that the Go endpoint gets its
  `x-opencode-session` header (#153).

## 2026-11-29: #224 — the request↔fragment coupling is LOCAL; the wire carries no identity

#184's wire copy (`session_id`, `fragment_index`, `attempt` as multipart fields) is REVERTED
(6fb6e87): Groq answers every unknown multipart field with HTTP 400 `unknown param` —
"unknown fields are ignored" was an assumption about OpenAI-compatible servers that schema-strict
providers break. Owner principle that carries the decision:

- **A specific request object belongs to a specific fragment — and this assignment
  lives in our own code objects, never on the wire.** The runner still receives `sessionId`/
  `fragmentIndex`/`attempt` and writes them into the LOCAL `stt-upload`/`stt-latency`
  records; journal and `SessionBundle` carry the identity anyway. The assignment is thus
  locally complete and can never become a provider-compatibility problem.
- **The multipart body is again byte-identical to pre-#184** (file / model / response_format /
  prompt). `OpenAiSttApiService` has lost the `@PartMap extraFields` parameter entirely — the
  compiled five-argument signature is itself the "nothing extra on the wire" guarantee.
- **Deliberately given up:** server-side dedupe of repeated uploads. Only our own
  aitranscribe gateway ever saw the fields; the client (`offer()`/worker sorting,
  `transcripts.putIfAbsent`) was the first guarantee anyway.
- **Test picture shifted, not deleted:** the three #184 wire assertions in
  `SttRequestRunnerTest` are inverted — the local records MUST carry the identity
  (sessionId/fragmentIndex in the upload record, attempt 1→2→3 across the rotation), while the
  wire can no longer have any extra fields.

## 2026-11-26: #214 — tokens belong to the URL: shared vault, active beats vault, unvalidated is worthless

Three rules, owner-decided (addendum to the closed #214, reopened):

- **The token is remembered per provider URL** (`canonicalUrl → token`, one shared vault for
  STT and LLM in the secrets file — same endpoint = same credential). `canonicalProviderUrl`
  trims, lowercases scheme+host and removes trailing slashes: `…/v1` ≡ `…/v1/`; the path stays
  literal (self-hosted endpoints can be case-sensitive).
- **Active beats vault.** The last token applied per type wins at request time — an
  older vault entry never overwrites what is actually applied; the vault is only the
  memory net for provider switches. Every Apply stores its token under its URL; whoever
  deliberately clears a token discards the entry — unless the OTHER type still points to the same endpoint.
- **Unvalidated fiddling is worthless.** On a URL switch (focus loss or preset choice) the
  token field is ALWAYS filled from the vault — or emptied if the vault has nothing. The
  "field untouched" check was over-cautious and wrong on the owner's side; the validation state
  decides, not the touch. The emptied variant drafts `""` so that Apply never writes the
  token of the PREVIOUS provider under the new URL (the original leak).

Backup stays untouched: the vault lives in `polished_recognition_secrets.xml`, which both
rule files exclude — no vault entry reaches the Google Cloud backup or the device transfer.

## 2026-11-22: #75 — the refusal BODY decides; a budget wall is asked exactly ONCE

The only kind of error the device has ever produced is a spending limit that
no retry clears: LiteLLM answers `429` with
`{"type":"budget_exceeded","message":"ExceededBudget: … Spend=5.0006, Budget=5.0"}`,
the #183 matrix reads that as "transient", the runner consumes three attempts
per fragment, #185 tries again on the next Workbench visit — and the
user reads "HTTP 429". 9 of 100 measured request records were exactly that.

- **The body decides, not the status and not the headers.** `ProviderError`
  (`:core`, pure) reads the error envelope defensively (`{"error":{…}}` OR flat,
  `type`/`code` as string OR number, HTML/empty → no provider error), turns
  the provider sentence into ONE line, sends it through `LogRedaction` and
  caps it at 300 characters. `isBudget` applies only to `budget_exceeded`,
  `insufficient_quota`, `quota_exceeded` (case-insensitive, against `type` AND
  `code`). **Headers are diagnostics, never decision:** the school gateway
  (nginx + LiteLLM) may strip or replace `x-ratelimit-*`/`retry-after` —
  we never saw them; the body was always there. A bare `429`, a
  `rate_limit_exceeded` or an unparseable body stays `TRANSIENT`.
- **`SttFailure.BUDGET`** is the fifth class. 4xx with budget body → BUDGET;
  401/403 stay AUTH (the more specific fact, and retry is wrong either way);
  5xx stay with the matrix (a gateway error is a
  gateway error, even if it passes the provider body through).
- **Attempts per class (`SttRequestRunner.attemptsFor`):** TRANSIENT 3
  (`MAX_ATTEMPTS` stays the hard upper bound), BUDGET 1, AUTH 1, TERMINAL 1,
  **PROTOCOL 1 — this replaces #183's "repeats byte-identically exactly once".**
  Rationale: PROTOCOL never occurred in the device logs, and the manual
  Retry STT (#188) covers a one-off. BUDGET 1 is the actual
  correction: a spending limit cannot change between two attempts.
- **One budget request per session:** the #183 AUTH latch is now called
  `FragmentTranscriber.blockedFailure` and covers AUTH + BUDGET. Every later
  fragment is recorded as failed without a request (class stays in the record, the
  composed upload still lands in the journal, PENDING), `resetFailures()`
  deletes the latch — the moment the user has topped up or swapped the token.
  A dictation round of 40 fragments against an empty till therefore costs exactly ONE request.
- **The provider sentence reaches the user:** the exception carries
  `"HTTP 429 — ExceededBudget: … Spend=5.0006, Budget=5.0"` (status/Retry-After
  first, provider sentence appended, only if present), `SttFailureText` maps
  BUDGET to "Provider budget exhausted — top up or switch provider", the IME
  places the hint BEFORE the technical detail text. No new event, no
  new screen.
- **The LLM path is the same path:** both chat calls parse the same
  envelope and throw the same carrier (`SttRequestException`, `failure =
  BUDGET`), message `"LLM post-processing failed: HTTP 429 — …"`. The RAW text
  is stored unchanged (`PipelineOutcome.rawText`) — a failed
  polish never costs the dictation.
- **Diagnostics in the EXISTING containers:** the `stt-latency` record gets
  `headers` (only `retry-after` + `x-ratelimit-*`, lowercased, 64 characters per
  value) and `providerError` (type/code/message) — also on the success path, because
  "how much budget was left at 14:12" can only be answered that way. Both fields
  are `null` and therefore omitted when nothing is there: pre-#75 records keep
  their shape. `session.json` gets per fragment `rateLimit` (httpCode, type,
  message, headers), written where `sttError` is already written — no
  new file, no new stream, retention-gated like everything there.
  **The gate skip line from the issue text** (additionally logging a fragment recorded without a request as a skip record) is NOT built: the fragment
  stands with class and text in the journal and in the bundle, a second record
  would have no reader.
- **No usage UI.** The original idea (Settings panel over
  `x-ratelimit-*`) is dropped: the headers were never the problem, and a
  panel would be a second place for data the diagnostics already has.

## 2026-11-20: #183 — failure class before action; the PROTOCOL retry repeats BYTE-IDENTICALLY

The #116 retry policy only knew "transient" and "everything else" — so a
dead token and a broken 2xx response were the same category. The class is
now determined BEFORE every action (`SttFailureClassifier`, pure) and used by three
places: runner (attempts), journal (reason), UI (action).

- **AUTH stops the SESSION, not just the fragment:** 401/403 set a latch in
  `FragmentTranscriber`; every later fragment is recorded as failed without a request.
  The school gateway incident (five 401s in one session) is
  the proof: hammering on only costs provider quota and time. The latch is
  deleted by `resetFailures()` — exactly the moment the user has changed the token
  and sent again (the token is read live from `SettingsStore` per fragment anyway, so
  "resume after a token change" needs NO new mechanism, only the latch).
- **PROTOCOL repeats byte-identically, without a shape change:** The only
  optional request part is the Whisper prompt, and a prompt problem answers
  with 4xx, not with a broken 2xx. An envelope error comes from
  truncation or a proxy — the retry is the repetition, not a
  different shape. This keeps `Result<SttResponse>` unchanged (no new
  `promptDropped` signal in the transcriber) and is idempotent through #184.
  Deviation from the issue text ("conservative request shape") deliberate and noted here.
- **`Retry-After` is respected by GIVING UP instead of retrying earlier:**
  Whoever demands 60 s and knocks again after 2 s violates exactly the recommendation
  they intend to follow. Therefore: 10 s per wait, 20 s per request — beyond
  that the request fails (TRANSIENT, retryable on the next Send),
  instead of blocking the worker. `Retry-After` can be seconds OR an
  HTTP date (`RetryAfter`, tested with an injectable clock).
- **The class travels along:** `SttRequestException.failure` (default `TERMINAL` —
  an unclassified error is not worth repeating), in the journal as
  `failureClass` + `failureHttpCode`, and through the controller into the IME,
  which translates AUTH/PROTOCOL into a hint (`SttFailureText`) and APPENDS the
  technical detail text instead of replacing it (CONVENTIONS: the user
  must see what is broken).
- **No wire field for the class:** the class travels only in journal/bundle/exception (#224
  reverting even #184's whole `@PartMap` — the wire carries no extra fields at all any more). A
  server that needs an error class from the client does not exist; the journal
  is the place where the class is needed (#185).
- **Redaction instead of dropping the body:** `LogRedaction` (Bearer, `sk-`/`gsk_`
  style keys) runs in `ResponseLoggerInterceptor` BEFORE the log. The body stays
  forensic (10 MB cap unchanged), only credentials are replaced — the
  token character class excludes `"`/`'`, otherwise it would eat the closing
  quote and make the JSON invalid.

## 2026-10-07: Source-language clause carries Whisper language probability; ISO codes mapped via LanguageMapper (#105, CLOSED)
- **Choice**: `SttResponse`/`SttResult` gained `languageProbability: Float?` (Gson `@SerializedName("language_probability")`). The clause has three branches: probability present → `"The Whisper service detected the recognized language as <Name> with a probability of X percent."` (owner wording variant B, `Math.round(prob * 100)`); absent (e.g. GROQ) → the old `"The STT service transcribed audio spoken in <Name>."`; language null/blank/`"unknown"` → clause dropped (unchanged). No confidence threshold, no preferred-language setting — the owner decided the LLM should see the number and judge for itself. New `config/LanguageMapper` (complete 100-entry Whisper `LANGUAGES` table) maps ISO codes (`"de"`) and full names (`"German"`, case-insensitive) to display names with a capitalized-words fallback; both clause branches use it (replacing the private `capitalizeWords`).
- **Reason**: #105 (Spanish misdetected as Icelandic during the #82 verification). Web research established `avg_logprob` is **transcription** confidence (mean log-prob of the segment's tokens, `exp()` ≈ geometric mean; faster-whisper fails segments below −1.0) — **not** language confidence — so it was deliberately NOT used as a language-probability substitute. GROQ returns no `language_probability` (only `language` + segment fields); faster-whisper gateways do. Providers also disagree on the `language` format (GROQ: `"German"`, local faster-whisper: `"de"` — observed on-device as `"as De"` before the mapper).
- **Verification**: `TranscriptionPipelineTest` +2 (name+87 %, ISO-code→German+99 %), `LanguageMapperTest` +7; `./gradlew test` green; **on-device verified** (OnePlus, local LAN server returned `"de"`/0.9995 → clause reads `"as German with a probability of 100 percent"` in `llm-prompt.json`). Commits `beed16d` (+ mapper follow-up), pushed.
- **Out of scope**: the threshold/preferred-language ideas from the #105 body — explicitly deferred by owner decision.

## 2026-10-07: Default system prompt replaced with the owner's crafted version (#112, OPEN)
- **Choice**: `app/src/main/assets/prompts.json` `system` now ships the owner's on-device-crafted prompt (captured from `llm-prompt.json` 2026-10-07 19:44): "smartphone user" framing (typo "smarrphone" corrected), "(whisper)" engine note, "and sparingly" markdown, "Your output may equal the input.", question/exclamation punctuation rule, "one or blank" hallucination tail. `{{source_language_clause}}` / `{{target_language_clause}}` placeholders restored (the log held resolved text). Commit `64f3eec`, pushed.
- **Reason**: Owner request — the crafted prompt becomes the "Restore Default Prompts" baseline.
- **Open**: owner on-device tap of "Restore Default Prompts" to confirm.

## 2026-10-07: Cleartext HTTP allowed for self-hosted LAN endpoints (#114, CLOSED)
- **Choice**: `res/xml/network_security_config.xml` with `<base-config cleartextTrafficPermitted="true"/>`, wired via `android:networkSecurityConfig` in the manifest. Permissive base (not per-domain exceptions) — users point the app at arbitrary self-hosted OpenAI-compatible endpoints (HTTP LAN servers, HTTPS cloud).
- **Reason**: Provider validation against `http://10.8.0.16:11437/v1/` failed with `CLEARTEXT communication ... not permitted by network security policy` (Android 9+ default). Commit `686b653`, pushed.
- **Verification**: STT responses flowed through the LAN server immediately after install (22:44/23:42 logs).

## 2026-05-29: HTTP error detail in token validation
- **Choice**: Parse OpenAI-compatible error body JSON (`error.message`) and display it in `TextInputLayout.error` (e.g. "HTTP 401: Invalid API key")
- **Reason**: Users need actionable information when token validation fails. The generic "Invalid token or no access" gives no clue whether the token, provider URL, or network is wrong.
- **Considered**: Custom error dialog, dedicated error view in layout
- **Tradeoff**: Error messages from providers vary in format — the `error.message` extraction handles OpenAI/GROQ/OpenRouter. Non-standard providers may still show generic message.

## 2026-05-30: Provider settings redesign — visible URL fields + expanded presets
- **Choice**: Add editable API URL fields to both STT and LLM sections, auto-fill from preset map on provider selection, expand LLM presets from 5 to 15 providers
- **Reason**: Users couldn't see what endpoint they connected to. "Custom provider…" silently fell back to OpenAI's URL. OpenRouter and other providers need visible/editable URLs. The preset list was too small.
- **Considered**: URL field for LLM only (decided STT should match), per-provider modal for URL entry (over-engineered)
- **Tradeoff**: More scrollable fields in the layout. URL field is always editable even for known providers — could break known-good configs. Mitigated by auto-fill on provider select.

## 2026-05-30: Split LLM validation — Fetch Models vs Test Token
- **Choice**: Replace single Validate & Fetch with two buttons: [Fetch Models] and [Test Token]. Test Token sends a minimal chat request (max_tokens=1, "ping") with the selected model.
- **Reason**: OpenRouter's /v1/models endpoint is unauthenticated — returns models for any token, even invalid ones. A separate chat call catches 401/403 after models load. Keeps token validation reliable across providers.
- **Considered**: Single button doing both calls sequentially (confusing UX — "which failed?"), skipping token verification entirely (unsafe)
- **Tradeoff**: Two buttons instead of one in LLM section. Test Token requires model selection first. Costs 1 token per test.

## 2026-05-30: Searchable model dropdowns
- **Choice**: Change model AutoCompleteTextView from inputType=none to inputType=text with completionThreshold=1
- **Reason**: OpenRouter offers 600+ models — scrolling is impractical. Built-in ArrayAdapter filtering handles this with zero code changes beyond the XML attribute.
- **Considered**: Custom SearchView + ListView, third-party searchable spinner library
- **Tradeoff**: Slightly different UX from exposed dropdown behavior. Keyboard shows on tap before the dropdown. Built-in behavior is free and proven.
- **Choice**: Upgrade AGP from 8.2.2 to 8.7.3 and Gradle wrapper from 8.2 to 8.9
- **Reason**: Kotlin 2.1.20 generates metadata that R8 bundled with AGP 8.2.2 cannot parse (warning spam in release builds). Per Android docs, Kotlin 2.1 requires AGP ≥ 8.6 and R8 ≥ 8.6.17. AGP 8.7.3 is a stable patch release providing R8 8.7.x compatible with Kotlin 2.1 metadata. Gradle 8.9 is the minimum required by AGP 8.7.x.
- **Considered**: Downgrading Kotlin to 1.9.24 (simpler, zero side effects), upgrading to AGP 9.x (requires JDK 21, more API changes)
- **Tradeoff**: Requires Gradle wrapper upgrade and download of new distribution on first build. JDK 17 stays supported (AGP 9.x would require JDK 21).

## 2026-05-30: Sync Call for model listing (R8 workaround)
- **Choice**: Add non-suspend `listModelsSync` returning `Call<ModelsResponse>` to API services, use `Call.execute()` in `fetchSttModels`/`fetchLlmModels` instead of creating new Retrofit instances with suspend functions
- **Reason**: R8 full mode strips generic type info from the `Continuation<? super Response<ModelsResponse>>` parameter in Kotlin suspend functions. Retrofit's `HttpServiceMethod.parseAnnotations` casts this to `ParameterizedType`, causing `ClassCastException: java.lang.Class cannot be cast to java.lang.reflect.ParameterizedType` in release builds. Using a non-suspend `Call<ModelsResponse>` avoids the `Continuation` type resolution path entirely
- **Considered**: Adding ProGuard keep rules (`-keep class kotlin.coroutines.Continuation`), OkHttp direct call
- **Tradeoff**: `Call.execute()` blocks the thread (fine — already on `Dispatchers.IO`). Slightly more verbose than suspend single-line call. Keeps the shared `OkHttpClient` with connection pooling via `PolishedRecognitionApp.getSttApi/getChatApi`

## 2026-05-30: Sync Call for transcribeAudio/chat (R8 workaround)
- **Choice**: Same sync `Call<T>` pattern extended to `transcribeAudioSync` and `chatSync` in the pipeline
- **Reason**: Same R8 `Continuation<? super Response<T>>` issue affects all Retrofit suspend functions, not just listModels. Release build transcription failed silently.
- **Considered**: ProGuard keep rules (risky, platform-dependent)
- **Tradeoff**: Pipeline code now blocks IO thread with `Call.execute()` — fine since `Dispatchers.IO` is designed for blocking I/O

## 2026-05-30: `BaseAdapter` + `Filterable` for model dropdowns (replaces custom `ArrayAdapter` filter)
- **Choice**: Replaced anonymous `ArrayAdapter` with custom `Filter` in `updateModelDropdown()` with a `ModelFilterAdapter` that extends `BaseAdapter` and implements `Filterable`, directly owning its display list
- **Reason**: `ArrayAdapter.clear()` and `addAll()` silently operate on the internal `mOriginalValues` list (not `mObjects`) when `mOriginalValues` is non-null. The custom `publishResults()` never actually updated the displayed data. Additionally, `setNotifyOnChange(false)` (added to prevent `ConcurrentModificationException`) was never reset to `true`, leaving the adapter in a permanently broken state that caused crashes on Backspace. `BaseAdapter` directly owns its display list — filter results are assigned as a new list copy, avoiding all `ArrayAdapter` internal state corruption.
- **Considered**: Fixing the `ArrayAdapter` approach by directly setting `mObjects` via reflection (fragile), switching back to standard `startsWith` filter (loses `contains` matching)
- **Tradeoff**: `BaseAdapter` requires manual `getView()`, `getCount()`, `getItem()` implementation (~15 extra lines vs. `ArrayAdapter`). Zero reflection, zero side effects.

## 2026-05-30: Error toasts for transcription failures
- **Choice**: Show `Toast.makeText(this, errorMessage, Toast.LENGTH_LONG)` in both `PolishedRecognitionService` and `VoiceRecognitionActivity` error paths (else-branch and catch-branch)
- **Reason**: Users get no feedback when transcription fails — the keyboard just shows an error code or nothing. Detailed error messages (HTTP status, exception text) help users diagnose issues (wrong token, network down, bad model)
- **Considered**: Dialog, snackbar (both require activity context which is unavailable in RecognitionService)
- **Tradeoff**: Toast might show behind keyboard UI. Counter: it's visible in the notification shade and toasts work from Service context

## 2026-06-04: Auto-select default models on fetch
- **Choice**: Add `default_model` to `ProviderPreset` and auto-select it during `SettingsActivity` model fetching if the dropdown is currently empty and the default is in the fetched list.
- **Reason**: Ensures the fastest models (e.g. `whisper-large-v3-turbo` for Groq) are automatically picked.
- **Considered**: Hard-coded UI defaults
- **Tradeoff**: JSON preset config requires one extra property mapping.

## 2026-06-12: Backport zazentimer translate.ts improvements
- **Choice**: Port all improvements from `zazentimer/prisma/translate.ts` to `polished-recognition/translation-engine/translate.ts`
- **Reason**: zazentimer's version had proper session cleanup (`terminateSession` + `try/finally`), DB consistency validation at startup, external JSON for model providers, configurable settled threshold, dynamic `--help`, and `MIN_VOTE_PROFICIENCY` from db.ts. polished-recognition's was a stale fork with hardcoded providers, leaked sessions, and a "ZazenTimer" app_name bug.
- **Considered**: Incrementally fixing each difference (slower, more error-prone)
- **Tradeoff**: Changes also affect `db.ts` and `opencode_client.ts`. `export.ts` and `voting_api.tsx` still need updating (#25 not fully done).

## 2026-06-12: Score-based settlement with configurable threshold
- **Choice**: `getSettledStrings(langId, threshold = SETTLED_SCORE_THRESHOLD)` uses `e.score` instead of `e.modelCount`, filters by `score >= threshold` (default 7)
- **Reason**: A single high-proficiency model (level 5) settles a string only with score >= 7 (requires at least two models). Score rewards both model agreement AND individual quality. `modelCount >= 3` was too coarse.
- **Considered**: Keeping modelCount-based (user wanted score-based per #25)
- **Tradeoff**: Threshold 7 means fewer strings auto-settle. More translation work per language but higher confidence in results.

## 2026-06-12: External JSON for model providers
- **Choice**: `llmmodels_master.json` now contains `{ name, providers[] }` objects. `translate.ts` imports this JSON instead of hardcoding `MODEL_PROVIDERS_RAW`.
- **Reason**: Single source of truth for model→provider mapping. Same JSON file is also used by `seed.ts` to populate the DB. Keeps model config synchronized between translation orchestrator and voting dashboard.
- **Considered**: Keeping hardcoded map (simpler but out of sync with DB)
- **Tradeoff**: JSON import requires Deno `with { type: "json" }` syntax. The JSON must exist at build time.

## 2026-06-16: Complete score-based settlement migration (#25)
- **Choice**: Unified all settlement logic to use proficiency-weighted scores instead of model counts. Added `TRANSLATION_SCORE_THRESHOLD=3` (for export eligibility) alongside existing `SETTLED_SCORE_THRESHOLD=7` (for full settlement). Introduced `byScoreThenCount` helper: sorts by cumulative score DESC first, then modelCount DESC as tiebreaker. Removed `level: { gte: 2 }` filter from `getEvaluation()`, `getTranslation()`, and `getStringSettlement()` DB queries — proficiency filtering now lives exclusively in the `translate.ts` orchestration layer (`MIN_VOTE_PROFICIENCY`).
- **Reason**: The DB layer should return all data; policy decisions about which models qualify belong in the orchestration layer. `byScoreThenCount` (score-first) replaces the old count-first sort because score rewards both agreement AND individual model quality — a single level-5 model agreeing with a level-2 model (score=7) should outrank three level-1 models agreeing (score=3). Zazentimer pioneered this approach; polished-recognition now matches.
- **Considered**: Keeping `level: { gte: 2 }` in DB queries (redundant with `translate.ts` filtering; couples DB layer to proficiency policy). Keeping count-first sort (too coarse — treats all models equally regardless of quality).
- **Tradeoff**: If votes exist from models without proficiency records (edge case), they are silently excluded by the `if (!level) continue` guard in scoring loops.

## 2026-06-16: Pipeline stage callback for status messages (#32)
- **Choice**: Changed `TranscriptionStage` from an enum to a sealed class: `object RequestingStt` (no data) and `data class RequestingLlm(val wordCount: Int)`. Added optional `onStageChange: ((TranscriptionStage) -> Unit)? = null` callback parameter to `TranscriptionPipeline.transcribe()`. The activity passes a callback that updates the bottom `elapsed_text` via `runOnUiThread`.
- **Reason**: The pipeline was a single suspend function with no stage visibility. The UI could only show "Processing…" for the entire duration. Users had no feedback during potentially long STT/LLM calls. The LLM message includes the Whisper transcription word count (e.g., "~ 123 words") so users can gauge expected processing time. Sealed class chosen over enum so `RequestingLlm` can carry the word count computed in the pipeline.
- **Considered**: Splitting `transcribe()` into two public methods called sequentially from the activity (changes the API more drastically; harder to maintain atomic error handling). Using a Flow/Channel (overkill for 2 stage transitions). Using `data object` for `RequestingStt` (not supported by the project's Kotlin version; plain `object` suffices).
- **Tradeoff**: The callback runs on the IO thread (inside `withContext`); the activity must marshal UI updates via `runOnUiThread`. The `null` default ensures existing callers (tests) are unaffected.

## 2026-06-26: Single editable system prompt, automatic user message (#37)
- **Choice**: Collapse three editable prompts (system, user template, translate) to two: a single **System Prompt** that absorbs all behavioral + task instructions, and a renamed **Target Language Prompt**. The user message becomes an automatic, non-editable `{{text}}` carrier (no longer surfaced in the UI). `{{source_language}}` and `{{translate_prompt}}` now resolve into the **system** message instead of the user message.
- **Reason**: The old user template conflated task instructions with data delivery, creating two competing instruction surfaces. Moving all instructions to the system role preserves the system-level precedence/injection-safety boundary (important because arbitrary spoken content flows through) while exposing only one editable instruction field. The transcribed text as a pure user message gives a clean sandbox.
- **Considered**: Option A (eliminate system role, one user message — weakest injection boundary); Option C (keep two fields, just tidy roles — didn't reduce field count).
- **Tradeoff**: The source-language sentence wording lives in code (`TranscriptionPipeline`), not in the editable prompt — users can move/delete the `{{source_language}}` token but not reword its sentence (consistent with how `{{translate_prompt}}` already worked).

## 2026-06-26: Drop source-language sentence when Whisper is unsure (#37)
- **Choice**: `{{source_language}}` resolves to the full sentence `"The STT service transcribed audio spoken in <Name>."` when Whisper returns a language, or to an **empty string** (whole sentence dropped) when `whisper.language` is null/blank or equals `"unknown"` (case-insensitive). `capitalizeWords` only runs when a language is known, so the stray `"unknown"` literal never reaches the prompt anymore.
- **Reason**: Whisper frequently fails to identify the language; the old code then produced *"…transcribed audio spoken in unknown."* — useless noise. Treating `{{source_language}}` as a clause (sentence-or-empty), placed on its own line like `{{translate_prompt}}`, makes removal 100% robust without parsing free-text sentence boundaries in an editable prompt.
- **Considered**: Bare-name substitution + line-based removal (requires the sentence on its own line; breaks if user merges lines); sentence-parse heuristic (fragile).
- **Tradeoff**: `PromptStore.get(KEY_USER)` bypasses SharedPreferences and always returns the asset default (`{{text}}`), so stale stored user-template values from upgraders are ignored — no migration needed.

## 2026-06-27: Rename prompt template variables for clarity (#39)
- **Choice**: Renamed the two system-prompt placeholders to convey their optional/clause behavior: `{{source_language}}` -> `{{optional_source_language_info}}` and `{{translate_prompt}}` -> `{{optional_target_language_wish}}`. Renamed the Target Language Prompt UI identifiers from `translate_prompt` to `target_language_prompt` (string name, two view ids, Kotlin field) to match the field's purpose.
- **Reason**: The old names hid that both resolve to optional, whole-clause-or-empty values dropped when not applicable. The `optional_` prefix makes the drop-on-empty contract visible at the call site and in the editable prompt. The UI ids still carried the legacy `translate_prompt` name even though the field had already been renamed "Target Language Prompt" (#37).
- **Considered**: Also renaming `KEY_TRANSLATE` / JSON key `"translate"` — rejected (changes the SharedPreferences key on existing installs, needs a migration for no functional gain). Copying the placeholder name verbatim into the UI ids (`optional_target_language_wish`) — rejected; the ids describe the editable field, not the system-prompt placeholder, so `target_language_prompt` is semantically correct.
- **Tradeoff**: Historical DECISIONS/HISTORY entries still mention the old placeholder names; left intact as a historical record rather than rewritten.

## 2026-06-27: Fail-fast prompt default loading (#39)
- **Choice**: Removed `PromptStore.loadDefaults`'s hardcoded string fallback. Asset loading (`prompts.json`) now fails fast on a missing/corrupt file (`error("prompts.json parsed to null")` for the null-return case; exceptions propagate) instead of silently substituting stale built-in strings.
- **Reason**: The fallback was a second source of truth that had already drifted from `prompts.json` (stale wording). It also gave incomplete protection: `gson.fromJson` returning `null` slipped past the `catch` and NPE'd later. A single source of truth removes the drift class of bug entirely. The unit test (`PromptStoreTest`) loads the real merged asset via Robolectric, so a malformed `prompts.json` fails `./gradlew test` (and the pre-push hook) before it can ship.
- **Considered**: Keep the fallback but sync it to `prompts.json` — rejected (reintroduces dual-source drift the next time the prompt is edited). Keep it for graceful degradation — rejected (a stale, untested default silently degrading is worse than a loud, debuggable failure).
- **Tradeoff**: A missing/corrupt `prompts.json` now crashes the lazy `PromptStore` construction (first transcription) instead of limping on. Mitigated by the test/pre-push guardrail and by the file being a committed, unfiltered asset.

## 2026-06-27: Rename prompt placeholders to symmetric *_clause (#39, 2nd round)
- **Choice**: Renamed the two system-prompt placeholders to a parallel `*_clause` pattern: `{{optional_source_language_info}}` -> `{{source_language_clause}}` and `{{optional_target_language_wish}}` -> `{{target_language_clause}}`. Renamed internals: `PromptStore.translatePromptTemplate` -> `targetLanguageClauseTemplate`, `TranscriptionPipeline` local `translatePrompt` -> `targetLanguageClause`. Renamed the Target Language Prompt UI identifiers `target_language_prompt` -> `target_language_clause` (string key + value "Target Language Clause", 2 view ids, Kotlin field `targetLanguageClauseField`).
- **Reason**: "clause" directly expresses that both resolve to an optional, whole-clause-or-empty value dropped when not applicable — more intuitive than the earlier `optional_*` prefix. Symmetric `*_clause` naming keeps the two placeholders parallel. The internals and UI ids still carried legacy "translate"/"prompt" wording that no longer matched the field's role.
- **Considered**: Keep the `optional_*` naming from the first #39 round — rejected; "clause" reads better and the user wanted the pair parallel. Rename `KEY_TRANSLATE` / JSON key `"translate"` — rejected again (SharedPreferences key change on existing installs).
- **Tradeoff**: Historical DECISIONS/HISTORY/STATE entries still mention the intermediate `optional_*` (and older `source_language`/`translate_prompt`) names; left intact as a record.

## 2026-06-27: Log exact LLM request as pretty JSON, skip raw mode (#40)
- **Choice**: `PromptLogger` now writes the verbatim `ChatRequest` sent to the LLM, pretty-printed (2-space indent, `GsonBuilder().setPrettyPrinting()`), to `prompt.json` (+ rotating history `prompt_1.json` … `prompt_9.json`, `maxCount` 5 -> 9). The log call moved from before the raw-mode early-return to after the `ChatRequest` is built, so raw mode (which never calls the LLM) produces no log. `PromptLogger.log(content: String)` is now a dumb rotating writer; `TranscriptionPipeline` owns serialization. Legacy `prompt*.md` files are swept on construction.
- **Reason**: The old behavior logged a markdown rendering of the resolved system/user strings even in raw mode (a prompt never sent) — misleading. Logging the actual `ChatRequest` JSON gives an exact, debuggable record of what went to the provider; pretty-printing makes it human-readable.
- **Considered**: Keep logging in raw mode — rejected (it documents a request that never happens). Log compact JSON byte-identical to the wire body — rejected (less readable; the data is identical, only whitespace differs). Reuse Retrofit's converter for serialization — default Gson matches it, so a standalone `GsonBuilder()` is equivalent and simpler.
- **Tradeoff**: The log is no longer byte-identical to the wire body (pretty vs compact); the test guards this by serializing the same captured `ChatRequest` with the same pretty Gson. Rotation `maxCount` 5 -> 9 retains more history.

## 2026-06-27: Log STT + LLM responses verbatim; generalize logger (#41)
- **Choice**: Added a third/fourth log stream via an OkHttp application interceptor (`ResponseLoggerInterceptor`) on the shared client. It captures the raw response body (`peekBody`, 10 MB cap), pretty-prints it (re-parsed via `Gson().fromJson(..., JsonElement)`, all fields preserved; raw fallback if not JSON), and writes to `stt-response.json` (path `audio/transcriptions`) or `llm-response.json` (path `chat/completions`); other paths (e.g. `models`) are ignored. Logs error responses too. Renamed `prompt.json` -> `llm-prompt.json`. Generalized `PromptLogger` -> `RotatingJsonLogger` with `log(baseName, content)`; init also sweeps the renamed `prompt.json`/`prompt_*.json`.
- **Reason**: The response DTOs are partial (`SttResponse` = text+language; `ChatResponse` = choices[].message), so re-serializing them drops `segments`, `usage` (tokens), `finish_reason`, etc. Capturing the raw body is the only way to log responses verbatim. `chat/completions` is used only by real transcription (Test Token / Fetch Models hit `models`), so path routing is pollution-free.
- **Considered**: Re-serialize the parsed DTOs (the "easy" route) — rejected (lossy, not verbatim). Log raw compact bytes — rejected (less readable); pretty re-serialization preserves every field, only whitespace differs. Add MockWebServer for an end-to-end interceptor test — rejected to keep deps minimal; the routing + pretty helpers are pure and unit-tested, integration covered by the on-device check.
- **Tradeoff**: Response logs are pretty, so not byte-exact (whitespace normalized) but field-complete. `peekBody` is capped at 10 MB; a pathological extra-long STT response could truncate. `chain.request()` and OkHttp client are now lazy (reordered so the client can reference the logger).

## 2026-08-30: Default system prompt overhaul — context-first, trailing-hallucination strip, positive output clause (#49)
- **Choice**: Rewrote the default system prompt in `app/src/main/assets/prompts.json`. New order: (1) role+context first ("You post-process voice dictation for a keyboard: … your output is inserted directly into the app's text field"), (2) `{{source_language_clause}}`, (3) concrete cleanup bullets (grammar/spelling/punctuation, fillers/stutters/repetitions, structure+markdown), (4) preserve meaning/wording, (5) ambiguity carve-out ("choose the most plausible intended reading"), (6) don't answer dictation questions, (7) Whisper hallucination clause, (8) "Return only the cleaned-up transcription.", (9) `{{target_language_clause}}`.
- **Hallucination clause**: scoped to **trailing** hallucinations ("Whisper sometimes appends a hallucinated phrase such as 'Thank you.' or 'Thanks for watching.' after trailing silence"). The LLM now strips only the trailing part; empty string **only if the entire transcription** is a hallucination (old behavior nuked everything). "Subtitles by Amara" example dropped — never appears on Whisper (user observation).
- **Output clause**: purely positive ("Return only the cleaned-up transcription.") — the counter-example list ("no introductions, explanations, labels, quotes, or extra commentary") was dropped; the context-first first line already justifies why commentary is unwanted.
- **Reason**: the task context was buried and instructions were abstract; LLMs don't really fix semantic issues in practice, so instructions are now concrete about what cleanup actually does. User-approved via 3 questions: ambiguity clause kept but reworded concretely; strip-trailing-only hallucination handling; positive-only output clause.
- **Considered**: dropping the ambiguity clause entirely (user chose keep+reword); making it an explicit no-semantics prohibition; keeping a quotes ban in the output clause (LLMs sometimes wrap output in quotes — accepted risk).
- **Tradeoff**: devices with a **stored** system prompt override keep the old default until Settings → restore default (system prompt). Placeholders `{{source_language_clause}}`/`{{target_language_clause}}` and the pipeline-injected clauses are unchanged; `PromptStoreTest` + `TranscriptionPipelineTest` assertions updated (`doesNotContain("Amara")` regression guard added).

## 2026-08-30: Model dropdown UX — tap-to-all, noSuggestions, strict+early validation (#50)
- **SUPERSEDED by #215 (2026-12-20): the strict in-list rule is relaxed — typed model names are saved for STT and LLM and only acknowledged with a non-blocking hint toast; the rest (dropdown UX, noSuggestions, early flag) stays valid.**
- **Choice**: (1) `ModelFilterAdapter` holds a single `Filter` + synchronous `showAll()`; both model fields get a click hook (`adapter.showAll(); showDropDown()`) and a Toast when no models are fetched. `threshold=1` stays (search-as-you-type). (2) `stt_model`/`llm_model` → `inputType="text|textNoSuggestions"` + `importantForAutofill="no"`. (3) Focus-loss validation: if a fetched list exists and trimmed text isn't in it → `error` immediately (non-blocking); free text allowed when no list exists; save keeps the strict in-list rule with trimmed text.
- **Reason**: On-device #45 verification found: full list only reachable via clear+space hack (no tap hook; threshold=1 re-filters by current text); typing "." auto-inserted the last active model (IME autocorrect on plain `inputType=text`); invalid field state only flagged at save, blocking it. User-approved: strict list + early flag.
- **Considered**: threshold=Int.MAX_VALUE (kills search); blocking focus on invalid (hostile, traps the empty-list case); permissive free-text save (user chose strict).
- **Tradeoff**: No SettingsActivity unit tests — on-device verification is the real check. The period-insert root cause (IME suggestions) is a hypothesis pending on-device confirmation; `textNoSuggestions` removes the injector class regardless.

## 2026-08-30: Per-provider model cache with 6-week TTL (#50 round 2)
- **Choice**: Model lists cached **per endpoint URL** in `SettingsStore` (`stt_model_lists`/`llm_model_lists` JSON maps: `{url: {timestamp, models[]}}`), with a **6-week TTL** (user-specified): entries older than 42 days are pruned and read as empty — behaving exactly like "no models fetched" (free text allowed, tap shows "No models yet — validate / fetch first"). Fetch/validate writes under the current URL. Legacy `stt_model_list`/`llm_model_list` keys migrate under the saved provider's baseUrl with a fresh timestamp on first read. Save validates against a fresh store read for the current URL (not the adapter).
- **Reason**: Round-1 on-device testing showed a globally-stored list survives provider switches — validation then rejected models valid for the new provider (user's "QN3827B" scenario: every save red-flagged, nothing persisted, restart showed an empty greyed hint). Per-URL keying also makes manual URL edits and "Custom provider…" correct for free. User explicitly chose "cache list per provider, but only 6 week long" over wiping-on-switch and over plain per-provider caching.
- **Considered**: Wiping the list on provider switch (loses useful caches); unbounded per-provider caching (stale lists linger forever); keying by provider displayName (all "Custom provider…" entries would collide).
- **Tradeoff**: Same URL typo variants create separate cache entries; provider-URL changes in preset updates cause a one-time refetch; TTL expiry is silent (the tap-toast is the only discovery affordance).
- **#215 (2026-12-20):** Cache keys are normalised via `SettingsStore.normalizeBaseUrl` (`…/v1` ≡ `…/v1/`), on reading AND writing; the TTL rule stays unchanged. Old entries under raw URLs go cold once (deliberately no migration).

## 2026-08-30: Model dropdown — exact-match→full-list + symmetric blank validation (#50 round 2)
- **PARTIALLY SUPERSEDED by #215 (2026-12-20): the in-list field error (`Select a model from the list`) and the blocking in-list save check are gone; empty remains mandatory (`Select or enter a model`), the rest (exact-match→full-list) stays valid.**
- **Choice**: (1) `performFiltering` returns the **full list when the constraint exactly equals a list entry** (case-insensitive) — because the view's internal focus-triggered filter is async and lands *after* the click handler's `showAll()`, previously shrinking the list to the one matching entry (user: "I only get the model list when I enter a blank entry"). (2) Validation is now symmetric between focus loss and save: blank → "Select or enter a model" (save always blocked — a model is required); non-blank not in the cached list → "Select a model from the list". Hint "Model" → "Select or fetch a model" (greyed hint was mistaken for content).
- **Reason**: Deterministic full-list display without reimplementing the dropdown machinery; consistency (round 1 flagged non-blank invalid at focus loss but ignored blank, while save blocked both — user called out the inconsistency).
- **Considered**: Custom AutoCompleteTextView subclass suppressing the focus filter (more invasive); threshold=MAX + fully manual dropdown management (TextWatcher/suppression edge cases); allowing blank saves (user chose block — transcription would fail at runtime).
- **Tradeoff**: Typing a *complete* exact model ID to search shows all models instead of the single match (harmless — intermediate keystrokes still filter).

## 2026-08-30: Strip reasoning/thinking blocks from LLM content (#47)
- **Choice**: New pure `stripReasoning(content)` in `api/dto/StripReasoning.kt` removes the reasoning-tag pairs (opening tag `think` in angle brackets + closing tag, and the `<reasoning>` pair) case-insensitively; applied inside `ChatResponse.getContent()` (the single choke point covering pipeline + Settings ping).
- **Reason**: Reasoning models (DeepSeek-R1, Qwen3-QwQ) inline CoT in `content`; it was committed verbatim into the user's text field. Always-on, no setting.
- **Considered**: Stripping at call sites (duplicated logic); handling DeepSeek's separate `reasoning_content` field (already ignored — out of scope).
- **Tradeoff**: Unclosed `</think>` strips to end of string (may drop legit trailing text if the provider misbehaves); orphaned closing tags are dropped silently. 11 unit tests in `StripReasoningTest`.

## 2026-08-30: "None (no translation)" renamed to "None (polish only)" / "Polish only" (#48 follow-up)
- **Choice**: `CustomLanguages.NONE_TARGET_LANGUAGE` = "None (polish only)" (Settings dropdown); `VoiceRecognitionActivity.NONE_TARGET_LANGUAGE` = "Polish only" (IME quick-settings spinner + full-screen activity — kept short for the narrow bar). `target_language_hint` string updated.
- **Reason**: User request — "polish only" conveys that no-target-language mode still cleans up the transcription in its original language, unlike the old "no translation" wording.
- **Tradeoff**: None of the labels is ever persisted (`targetLanguage` stores `null` when None is selected in both the Settings save path and the IME spinner path), so the rename is purely cosmetic with zero config migration. Two separate constants exist because the IME bar needs a short label.


**Also stored elsewhere** (ambiguous placement, cross-referenced per #206):
- [audio-pipeline.md](audio-pipeline.md) — "2026-10-08: Parallel chunk uploads rejected by measurement; successor = live fragment transcription (#64 CLOSED, #116)"
- [ime-field.md](ime-field.md) — "2026-06-01: Dynamic language dropdown with persistent custom languages"
- [ime-field.md](ime-field.md) — "2026-08-30: Editable + deletable custom target languages (#48, #53)"
- [ime-field.md](ime-field.md) — "2026-08-31 (round 5): Clause wording hardened + gear divider; user-message purity locked (#56, #57)"
- [audio-pipeline.md](audio-pipeline.md) — "2026-10-08: #115 — stt-text.json evidence log alongside the interceptor's stt-response.json"
