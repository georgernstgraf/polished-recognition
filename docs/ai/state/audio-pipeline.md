---
type: State
title: Project State — Audio Pipeline
description: Capture and spooling, slicing and seams, compression, audio evidence and the forensic bundle.
tags: [knowledge, state, audio-pipeline]
generated: { by: opencode/knowledge-persistence, at: 2026-12-23T09:55:53Z }
verified: { by: opencode/knowledge-persistence, at: 2026-12-23T09:55:53Z }
sources: ["#327", "#315"]
status: stable
---

# Project State — Audio Pipeline

Moved out of `STATE.md` in #206; sections are verbatim, newest first. The current status line, focus and pending items stay in `STATE.md`.

## #129 FINAL — silence-quality parameters measured and shipped (2026-12-30, IMPLEMENTED; issue OPEN, `owner-verdict` device check pending)

- **What shipped:** `FragmentPreparer.DEFAULT_AXIS_K = 0.75` and `DEFAULT_QUALITY_MIN = 20.0` (axisC 100.0 and marginKMs 150 confirmed; slice 21 s / search 30 % unchanged), KDoc + knowledge updated; `docs/FEATURES.md` untouched (no user-visible change), no version bump.
- **Measurement (`analyzer qrecompute`, run `qrecompute-20261230` on `opo-2026-11`):** 537 measured seams across 381 sessions (380 reconstructed, 1 discarded) — 307 anchored (186 WAV exact, deviation 0.0 on M/min/max/X/Q and cut; 121 OGG within the named Opus tolerance M/max/X ≤ 15 %, min ≤ 50 %, Q ≤ 25 % + 1.0), 228 unanchored (kept with recorded Q), 2 no-audio. Cut position frame-exact throughout the anchored set; 93 of 307 anchored seams move their cut offset under k=0.75 (median −10 ms, range −4010…+460 ms); 0 forced→found switches. WAV sessions calibrate the exact tolerance (186 seams, zero deviation); OGG tolerance is sized from measured Opus variance (two encodings of the same pre-roll: frame-RMS median 4.7 %, p90 26.9 %).
- **Bracket:** damaged seams (from `replay --ab` A/B: composed ≠ bare, 6 seams) at k=0.75: `fee73c14:3` 13.13, `329d82b3:1` 9.79, `180fbdb5:2` 10.07; unanchored OGG seams `84d7244a:2` Q̂ 12.50, `4eeb1da8:2` Q̂ 19.94, `4eeb1da8:4` Q̂ 15.65 (recorded 6.05/9.65/7.58 × r_max 2.07; band Q ≥ 1, n=307, median 1.01, p99 1.43, r_max set by `20261110-1449-d81f9a5f:2` 39.87→82.34). Lower bound 19.94 → chosen `qualityMin = 20.0`; cost bound 7.51 (overlap; coverage wins). Corpus stitch share (recorded Q lower bound): 10 → 2.1 %, 20 → 7.8 %, 40 → 12.9 %, 80 → 25.4 %, 160 → 60.7 %.
- **Analyzer:** `qrecompute` command (`--corpus`, `--run-id`, `--session`, `--out`, `--damage-from`; own flag validation, purely acoustic, no network) + tests (`QRecomputeCommandTest` 7, incl. OGG accept/reject; `ReconstructCommandTest` composed-OGG head regression); `reconstructBundle` measures the composed OGG head (`decoded − span`) instead of cutting the truncated `preRollMs`; `CompareCommand` reads `RunCommand.Knobs.production().asMap()`.
- **Evidence chain:** staged sweeps (clean corpus, axisK 0.75 adoptable, qualityMin undecidable) → `scan` natural finds (11 stitched, Q < 10) → counter-check + deterministic `replay --ab` (41/41, 6 damaged seams all Q ≤ 9.97) → `qrecompute` at the recorded windows. Proposal posted as an English comment on #129.
- **Follow-up:** owner-gated `bist-01` issue (recordings in `corpora/bist-01/raw/` → `./build.sh` → `analyzer run` sweeps; not a sub-issue of #130).
- **Tests:** `QRecomputeCommandTest` new (7: WAV exact anchor, OGG tolerance accepted, OGG beyond tolerance unanchored with recorded Q kept, bracket highest-damaged/coverage-over-cost, band r_max excludes forced + Q≥1 fallback, narrow band at 20 seams, unknown flag rejection); `ReconstructCommandTest` +1 composed-OGG head regression. Full forced suite + lint + four doc gates green in the pre-push hook.
- **Closing rule:** #129 stays OPEN with `owner-verdict` + tester checklist (device check non-blocking); when #129 closes (owner or janitor after 30 days), close epic #130 right after with a referencing comment.

## #327 — Audio focus: ducking option in the Advanced Settings (2026-12-23, IMPLEMENTED; 2026-12-23 ACCEPTED by the owner and CLOSED)

- **Owner verdict (2026-12-23): "das Leisermachen während des Diktates funktioniert sehr gut" — accepted** — `owner-verdict` label removed, issue closed with this commit, pipeline state archived; the `docs/FEATURES.md` sentence was already there with the implementation.
- **Commits:** `fa58641` (feature + tests), `53bf7ac` (docs), `b48f54a` (screenshots), `a680290` (code review fix: reload pin of the checkbox load path + `runCatching` around `duck()`). Verification: forced target classes + `test --rerun-tasks` (1751 tests, 0 failures, 12 skipped), `lintDebug` "No issues found.", `assembleRelease` warning-free, four doc/mockup gates, `screenshots.sh` (30 PNGs), pre-push green, post-flight `--rerun-tasks` green. Reviews: plan 2 rounds (1 blocker: wrong screenshot claim), code 2 rounds (1 blocker: unpinned checkbox load path).
- **Devices:** build `a680290` (1.7.4/10704) in place on Pixel 10a `68251JEA307489`, OnePlus 7T `f6de166c` (wireless adb `10.8.0.28:43265`) and S5 `d890cc9e`; A03 `R7SRB06XF5K` was not attached.
- **What:** new Boolean `SettingsStore.audioFocusDuck` (key `audio_focus_duck`, default `false` = hard pause #315; `true` = `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`), pure read (#200), settings draft/validation (`SettingsDraft.audioFocusDuck`, `SettingsValidation.audioFocusDuck`), Advanced checkbox `audio_focus_duck` + hint + `SettingsDivider` after `cross_app_keep`; strings `audio_focus_duck`/`audio_focus_duck_hint`.
- **Wiring:** `CaptureAudioFocus(context, duck: () -> Boolean = { false })` resolves the gain from `duck()` on every `acquire()` (no live switch mid-take, pause→resume reads anew); `VoiceSessionController` default `CaptureAudioFocus(context, duck = { settings.audioFocusDuck })` — applies to all controller captures (IME, `startShared`, Workbench). `AudioFocus` interface unchanged; `release()` releases the same request object; listener/idempotency byte-identical.
- **ConfigTransfer:** no `EXCLUDED_KEYS` entry — the key travels along automatically with the prefs dump.
- **Tests:** `CaptureAudioFocusTest` (MAY_DUCK + default GAIN_TRANSIENT), `SettingsStoreTest` (default pure read + save/load), `AdvancedActivityTest` (checkbox default off, draft/apply), `SettingsValidationTest` (effective value + draft-isEmpty), `VoiceSessionControllerTest` (wiring test without fake: store → `duck()` → platform request via `ShadowAudioManager`).
- **Docs:** `docs/FEATURES.md` sentence; `ARCHITECTURE.md` line; `decisions/audio-pipeline.md`; `state/settings.md`. Screenshots via `scripts/screenshots.sh --out docs/img` as a set refresh (the unscrolled Advanced shot does not show the new checkbox; scrolled config section remains #324).

## #315 — Audio focus pauses foreign audio during capture (2026-12-21, IMPLEMENTED; 2026-12-23 ACCEPTED by the owner and CLOSED)

- **What:** `audio/CaptureAudioFocus.kt` (`AudioFocus` seam + platform implementation, `AudioFocusRequest` with `AUDIOFOCUS_GAIN_TRANSIENT`, `USAGE_MEDIA`/`CONTENT_TYPE_SPEECH`, idempotent `acquire()`/`release()`, best-effort logging) hangs on `VoiceSessionController` (constructor parameter `audioFocus: AudioFocus = CaptureAudioFocus(context)`).
- **Lifecycle:** `acquire()` in `beginRecording` and `resume` only when `recorder.isCapturing()`; `release()` in `pause`, `stopAndTranscribe` (PROCESSING transition), `cancel`, `releaseToRecovery`; `flush()` in RECORDING and `restore()` (target PAUSED) leave the focus alone; focus loss does not end the capture. Applies to all controller captures (also `startShared`), no settings switch, no manifest permission. **Supersession (2026-12-23, #327):** "no settings switch" no longer holds — since #327 optional switch `audio_focus_duck` (default OFF); the #315 behaviour (hard pause) stays default.
- **Part B discarded:** telephone call of both parties / Settings checkbox / `CAPTURE_AUDIO_OUTPUT` rejected by the owner on 2026-12-21 (platform restriction from API 29) — not built.
- **Tests:** `VoiceSessionControllerTest` + `VoiceSessionControllerSecondaryTest` with `FakeAudioFocus` (acquire/release per path, refused init holds no focus, capture failure releases) + `CaptureAudioFocusTest` (Robolectric: attributes, gain, same request object, idempotency). Commits `b86ed37`, `04ac899`; full suite 1719/0 (12 skipped), `lintDebug` "No issues found.", `assembleRelease` warning-free, post-flight `test --rerun-tasks` green; release installed on Pixel 10a `68251JEA307489` + A03 `R7SRB06XF5K`.
- **Close-out (2026-12-23):** owner verdict "pause-audio is already implemented"; `docs/FEATURES.md` sentence added, `owner-verdict` label removed, #315 and the parent issue #313 closed. The new owner requirement (ducking option in the Advanced Settings) runs as its own issue. Detail: [decisions/audio-pipeline.md](../decisions/audio-pipeline.md).

## #123 — Loop guard at the forced break (2026-11-20, shipped)

- **What:** `LoopGuard.collapse()` (`:core`, on `LoopMask.loopSpans`) replaces every repetition loop with its first period; called in `FragmentTranscriber` **before** the store and **only** when `fragment.seamForced` — there the decoder gets pre-roll + prompt, so that is where the loop arises and travels.
- **Why so small:** loops in everyday use are rare (~6 % seam undershoot, two in a row ~0.4 %); deliberately no setting, no own log stream, no policy matrix. `sttRaw` vs. `sttTrimmed` in `session.json` proves every shortening.
- **Tests:** `LoopGuardTest` (8) plus 2 gate tests in `FragmentTranscriberTest` (loop behind a forced break → next prompt and join clean; silence-aligned → unchanged). `:core` 171 → 181.

## #124 — slice geometry (2026-11-12, `68aaa04`)
- **Measured basis:** 380 retained sessions / 917 fragments / 787 timed requests pulled from the opo (`analyzer pull` into `corpora/opo-2026-11/`, local-only). Body fragments 15.0–19.6 s (median 17.7) at a nominal 10 s — the `search = max(2 s, S)` + late-half rule was producing 1.5–2× the nominal size. 61 % of dictations never committed a live fragment.
- **Cost model (Theil–Sen, per provider):** `a` = 0.76 s (gregor/ogg), 0.55 s (groq/wav); `b` = 2.57 %/s, 1.95 %/s; local encode 7.9 %/s (OGG) vs 0.1 %/s (WAV); stop→raw median 1.65 s (p90 3.13), RTF median 0.07. The model reproduces the measured gregor status quo at slice 20 s (predicted 2.00 s, observed 1.98 s).
- **Geometry:** slice = fragment MAXIMUM; search window = last `p` % of it; `cut ∈ [sliceEnd − window, sliceEnd]`; `SearchSpan` deleted. Migration: legacy `fragment_seconds_override` × 2, and the old (S, late half) geometry is exactly slice 2S with p = 25 %.
- **Sizer:** fixed budget 2.0 s, `chooseSlice` = largest slice fitting it, floor `8 s/(1−p)` wins over the budget, encode rate from the profile, **pure read** (no anchor, no write-back). Picks 20 s (gregor/ogg) / 67 s (gregor/wav) / 137 s (GROQ).
- **Adaptive window %:** forced-cut rate > 2 % → +5, < 0.5 % → −5, bounds 10–60, bootstrap 30, window re-anchored per step (`seamsTotalAtStep`/`seamsForcedAtStep`).
- **New profile fields:** `encodeMsTotal`/`encodeAudioMsTotal` (+ `encodeRate()`), `searchPercent`, `seamsTotal`/`seamsForced` (+ the step anchors). `lastAppliedSeconds` and `setSttProfileAppliedSeconds` are GONE; **no version bump** — the existing samples survive.
- **New preparer hooks:** `onSeamCut(forced)` and `onFragmentEncoded(audioMs, encodeMs)`; the controller wires both per session from `settings.sttProvider` + the compress flag.
- **Settings:** new "Advanced / seldom needed" section — `slice_auto` + `slice_seconds` (5–180 s), `search_auto` + `search_percent` (10–60 %), `compress_audio` relabelled **"Slow connection: upload OGG/Opus"**, and the line-wrap block (global + per-app) moved there. Auto = checkbox on → field locked, grey, showing the RESOLVED value; unchecking hands that value over as the start. Grey values re-resolve when the Slow-connection box flips (format is part of the profile key).
- **Stage line (#116):** `RequestingSttFragment(audioSeconds)` replaces `RequestingSttProgress(pendingSeconds)`; emitted at request start; string `STT · %1$ds audio`. The backlog figure is gone from the UI (it stays in `pendingAudioSeconds()` for evidence).
- **Analyzer:** `--slice-seconds`/`--search-percent`; the run default moves to 14.7–21 s fragments, so **the #129 baseline must be re-run** (published runs stay valid as model v1).


## #149 — what shipped (2026-10-15, `40aee05`)

- **`:analyzer` `reconstruct` command** (`bundle/ReconstructCommand.kt`): `analyzer reconstruct --corpus NAME [--session ID-SUBSTR] [--dry-run]` — for every post-#142 bundle in `<corpus>/bundles/`: iterate fragments in index order, cut `preRollMs × 32` bytes off each composed `upload_*`'s head, tile the pieces into `wavs/<sessionId>.wav` (16 kHz mono s16le) + a manifest entry (class `reconstructed`, sha256, seconds — idempotent per path) so `analyzer run` consumes it like any corpus WAV. `--dry-run` validates and reports without writing.
- **Strict gate (owner decision):** a bundle with ANY incomplete audio — `sttError`, missing upload file, missing/inverted boundaries, gap/overlap between consecutive boundaries, or a piece deviating > ±3 ms from its boundary span — is DISCARDED WHOLE (reported, never partially reconstructed). The ±3 ms tolerance is precision, not sloppiness: `startMs`/`endMs` are PCM-bytes/32 truncated (±1 ms per edge) and `preRollMs` is `AudioDuration.estimateMs` ms-truncated (±1 ms).
- **Pre-roll cut keys on the upload NAME:** `upload_*` = composed (pre-roll in the head) → cut; `frag_*` = degraded bare fallback → copied whole with a note, even though `preRollMs` is recorded (composeUpload's degradation path keeps the fragment's own name — cutting there would eat real fragment audio).
- **Mixed-bundle reality supported:** format detection PER FRAGMENT from the `uploadFile` extension — never from `provider.compressAudio` (a session-start snapshot, legitimately wrong in the two designed mixed cases; see PITFALLS). WAV pieces pure-Kotlin (:core WavReader/WavWriter); OGG pieces via host **ffmpeg** (`-f s16le -ar 16000 -ac 1`, documented host dependency; present on think + CI runners). compressAudio mismatches are advisory notes, not verdicts.
- **Tests:** 12 new (`ReconstructCommandTest`) — synthetic bundles built with the REAL `:core` SessionBundle + composeUpload semantics: byte-exact WAV round-trip, OGG/mixed (OGG prefix + WAV tail) round-trip via real ffmpeg (assumption-guarded), degraded-bare no-cut, discard matrix (sttError / missing upload / gap / lying pre-roll), legacy skip, manifest idempotency, dry-run, session filter, compressAudio cross-check. End-to-end CLI smoke on a synthetic corpus verified the written WAV (10.000 s exact) + manifest.
- **Typical pipeline:** `pull` → `reconstruct` → `run` (the #129 fragment-size sweep). analyzer/README.md documents the command.

## #148 — what shipped (2026-10-15, `04903e5`)

- **`:core` `SessionBundle.FragmentRecord`:** + `sttSentAt` / `sttReceivedAt` (epoch ms wall-clock of the SUCCESSFUL attempt — the bracket includes `SttRequestRunner.run`'s internal retry loop: the request duration as the app saw it) + `uploadBytes` (the composed upload's size — keeps bundles self-contained when `uploads/` ages out).
- **`FragmentTranscriber.process`:** each `sttRunner.run` attempt is bracketed; the 400-retry (prompt fallback) RESETS both timestamps so the failed attempt's latency never contaminates the recorded pair. *(Superseded by #346: the timestamps now come from `RunResult` and are the successful attempt's window alone.)* Failure branch records `uploadBytes` + `sttError` but NO timing (minimal shape per the issue). `uploadBytes` is captured at composition time — the composed upload is deleted in the finally-block BEFORE the outcome fold (a `length()` read there would record 0).
- **Analyzer:** `FragmentDto` mirrors all three fields (round-trip-guarded by `SessionBundleRoundTripTest`); new helpers `BundleIo.requestMs` / `realTimeFactor` (request vs audio duration, `RTF < 1` = faster than realtime); `report` gains `reqs` / `req(s)` / `RTF` / `up(kB)` columns + a "timing (#148)" summary line (slowest request, worst RTF); legacy bundles parse and contribute no timed request. New `ReportCommandTest` (timed + legacy session). analyzer/README.md documents the columns.
- **Serves:** the owner's server-timing use case on the 6-month-retained opo bundles (network latency vs transcription speed per request), alongside #129's seam analysis from the same bundles.
## #129 first real-dictation scan (2026-10-15, on think)

- The A03 (`R7SRB06XF5K`, attached on think) carries **3 retained dictations from 2026-10-14** in the PRE-#142 format (`session.wav` + `fragments/`, no `session.json`) — created before the v1.4.1 in-place install and preserved by it. Corpus `corpora/a03-evidence-2026-10/` (bundle + wav kinds), run-id `a03-reanalysis-20261015`, production knobs, gregor reference in ≤300-s slices.
- Result: **zero real seam duplication** (`overlap=0` across 47 seams); 6/34 splitFlag heuristics on the 12.8-min session (documented false-positive-prone, no overlap backing); that session's gregor REFERENCE looped 40× (refLoops=40 vs joinLoops=0) — the loop-mask held the diff (`missing=275` instead of an explosion; #122 discipline proven on live data). Session 3 (5.2 min) has a REAL concentrated diff: fragment 4 missing 46 tokens, fragment 12 missing 25 (echo=0, not seam-related — Whisper derailment class, flagged for manual review; a #123 data point).
- **No qualityMin conclusion** — no real sick seams in this sample. The decisive source is the OnePlus (post-#142 session.json with per-seam Q, days of daily dictations, 30-d retention): once attached on think → `analyzer pull` → `scan`.
- **PullCommand hardened en route (`2f70422`):** (a) waitFor-before-read pipe deadlock — every output > ~64 KB (i.e. every session.wav) burned the 60-s timeout; output now drains on a background thread before `waitFor`; (b) directory entries were catted as files because `adb exec-out` does not propagate remote exit codes — `ls -1p` dir detection + one-level tree walk now handles both bundle formats (post-#142 `uploads/`+`session.json` AND pre-#142 `session.wav`+`fragments/`). 4 regression tests in `PullProcessTest`; 527 tests green.

## Epic #141 — #142 shipped (`e150a74`, 2026-10-14)

- **The bundle:** `files/audio/<sessionId>/` = `uploads/` + `session.json` ONLY. `SessionBundle` (pure JVM, Gson, fragments as a sorted JSON ARRAY via a serialization DTO): per-fragment boundaries + START-seam decision/quality block (mirrors the prepare contract), uploadFile/preRollMs/sttRaw/sttTrimmed/echoTokens/prompt/sttError; session-level provider info, the LLM block (via the pipeline's `var onOutcome` hook — no signature change, no mock churn), and the delivery outcome (`inserted` | `error`).
- **Retention:** `SettingsStore.evidenceRetentionSeconds` (0 = off; legacy `audio_evidence` migrates ON → 30 d), `EvidenceRetention` log-stops 1 h → 50 years + labels, SeekBar + live label in Settings; `AudioEvidenceStore` age-eviction (#132 prefix, mtime fallback) + invisible 512-MB storage valve (oldest-first, newest survives) + app-start `evict()`; defaults: release 0, debug/harness 30 d. `LOG_ROTATION_DEPTH` unified at 32.
- **Bonus fix:** bare fragment uploads (no pre-roll) are retained NOW — the pre-#142 code skipped the evidence copy whenever the upload WAS the fragment file (WAV mode lost its audio evidence entirely).
- Tests 485 green (SessionBundleTest, the eviction matrix, the migrations, slider mapping; the ring-buffer tests replaced). Next: #144 (the PC analyzer — #129's offline analysis path).
## #135/#136 — what shipped (`c5f2046` + `2c362db`, 2026-10-13)

- **The crash:** A03 (release), ~24-min dictation → `OutOfMemoryError` (46,438,416-B allocation) in `AudioRecorder.copyPcmRange` → `BAOS.toByteArray` on the live fragment-worker thread → process death, dictation lost. Root cause: the ranged read copied the WHOLE session buffer per fragment (+#135: `stopPreservingBuffer` stacked TWO full copies at stop, `snapshotPcm` a third).
- **Stage 1 (`c5f2046`):** in-RAM block chain + `WavWriter.writeHeader` (stop WAV assembled with one copy). **Stage 2 (`2c362db`, owner directive):** recorder file-backed (`cacheDir/recording.pcm` spool, one RAF + lock) — `copyPcmRange` = seek+read, `PcmSource` contract unchanged (`FragmentPreparer` untouched), `stopSessionWavFile(): File` streams the WAV, snapshot = disk copy, restore = RENAME onto the spool. Controller threads `File` through runTranscription/prepareAudioFiles/retainAudioEvidence; legacy WavChunker branch materializes bytes only for empty recordings; stop WAV deleted after retention/cancel.
- **Result:** session RAM O(1) — dictation length no longer heap-bounded; evidence fidelity unchanged. Suite + pre-push green; `assembleRelease` + `compileHarnessKotlin` green; deployed to both devices 2026-10-13 23:48.

## #132 — what shipped (`a431a03`, 2026-10-12)

- **Retention capacity is a BUILD-TYPE property:** `AUDIO_EVIDENCE_MAX_SESSIONS` (int) / `AUDIO_EVIDENCE_MAX_BYTES` (long) buildConfigFields — release 3 / 50 MB (the #127 defaults, byte-identical behaviour), debug+harness **99 / 1 GB**; `PolishedRecognitionApp` passes them into `AudioEvidenceStore` (whose own defaults stay as fallback). Rationale: problematic stitches are rare; the owner dictates in daily life and analyses days later, so the corpus must bridge multi-day gaps. The 1-GB byte cap still binds before the session cap on long dictations (by design — storage notary).
- **Timestamped session IDs:** top-level `internal fun newSessionId(now: Date = Date())` in `VoiceSessionController.kt` → `yyyyMMdd-HHmm-<8hex>` LOCAL time + 8-hex uuid suffix (unique within the minute, one path/JSON-safe token); both creation sites use it. Retained evidence dirs are recognisable by dictation date/time at a glance — and harness-run sessions from different runs are distinguishable without log correlation.
- ~~`sessionId` in EVERY `stt-shadow` row~~ — SUPERSEDED (#143): the shadow streams are REMOVED; session correlation now lives in `session.json` (#142).
- **`LOG_ROTATION_DEPTH`:** release 9, debug/harness 99 rows per stream (#132) — [ACTIVE until #142] the build-type distinction loses its role with the forensic bundle; the plan is a unified small depth.
- **`pull_retained.sh --last N`:** device-side `ls -t` selection of the N newest sessions (full listing still shown); safe routine pulls once 99 sessions can accumulate.
- Tests: +1 (`newSessionId` format/prefix), shadow test extended (`sessionId` assertion) — suite green incl. pre-push; `compileHarnessKotlin` + `assembleRelease` green. **Deployed:** harness APK in place on both devices (A03 `R7SRB06XF5K` 15:52, OnePlus `f6de166c` 15:53), provider configs preserved (same applicationId + signing key).

## #129 research run — results (2026-10-12)

- **Winners (`samples/results/winners.txt`):** `axisK = 0.75` (adoptable — moves the axis above the fricative band, strictly safer at zero cost on clean audio; provisional was 0.65), `qualityMin = 40.0` (NOT adoptable as a decision — on clean audio any threshold ≥ the Q floor scores identically; the knob only has meaning where seams are sick), `axisC = 100.0` / `marginKMs = 150` / `searchSpan = lateHalf` (provisional defaults confirmed; flat curves — stability knobs as predicted from the #122 null pattern).
- **Evidence chain:** probe arm green 16 s end-to-end; 222 CSV rows (`tools/seam-study/quality_results.csv`, derived, git-ignored); per-seam Q evidence complete on ≤60-s subset samples; 0 seam overlap / 0 word splits / 0 trim-fp across all arms; `phone_radio_30s` unreliable at every level (hard class, not a knob effect).
- **Runner fixes during bring-up:** health check accepts 401/403 as reachable (`b04cbf3` — the auth token lives on the phone); `samples/results/` + derived CSV git-ignored (`2216942`, `e1c1c36`).
- **Owner dependency (the epic's critical path):** bist-class dictations on EITHER device (both run the harness build with retention ON — sessions auto-land in `files/audio/`, the ring buffer keeps 99/1 GB since #132, so multi-day gaps no longer lose evidence; pull with `pull_retained.sh [--last N]`): German sentences with word-final /st/ + pause near a ~10–20-s boundary ("…informiert **bist**" ⏸ "Jedenfalls…", plus ist/kannst/musst/erst). THEN: `--full-factorial` (3×3 axisK×qualityMin on the full corpus) → parameter proposal.

## #128 — what shipped (`c4c14ab`)

- `SeamPolicy.Q_GATE` (controller default; ALL/FORCED_ONLY/OFF frozen A/B arms; harness `policy` extra accepts `qgate`). Boundary: STRICT `Q < qualityMin` (Q == min → bare); null Q (legacy manifests, fixed cuts) stitches; forced cuts (Q = 0) always stitch.
- `FragmentPreparer.Entry.seamQ` (manifest-round-tripped; Gson omits nulls → legacy manifests parse); `seamStitchedAt` = THE decision (pre-roll composition, 5-arg hook / `Committed.stitched`, `prepare.json`'s now-real `stitched`).
- `FragmentTranscriber` dropped its own `SeamPolicy` — prompt iff `CommittedFragment.stitched` (+ `!promptDisabled`); trim unchanged (keys on the pre-roll file). Pre-roll/prompt/trim can never disagree.
- **Superseded in part by #350:** prompt iff `CommittedFragment.stitched` and not `ladderKnowledge.promptRefused(config.baseUrl, config.model)` — `promptDisabled` is gone; the learned prompt refusal is shared from the runner's knowledge. **Superseded in part by #355:** the prompt gate is `sttRunner.startingShape(config.baseUrl, config.model).prompt` (learned → shipped default → richest) and the transcriber no longer holds a `ladderKnowledge` parameter.
- `VoiceSessionController.fragmentQualityMin` (PROVISIONAL 10.0 = `FragmentPreparer.DEFAULT_QUALITY_MIN`; #126 fixtures bracket it: solid Q ≈ 40 bare, whisper Q ≈ 2.26 stitch; #129 measures the real value).
- Tests +8 → **473 green** (5 skipped integration as always); fixture numbers pre-verified against the #126 Python mirror (`/tmp/opencode/sq-mirror/predict_128.py`). Pre-push suite ran clean first try (2048m heap since #131 — no flake).

## #126 — what shipped (`7ff3800`)

- `audio/SilenceQuality` + `SearchSpan` (pure JVM): per-fragment M/P5-floor/max over the high-passed search span (`PcmConditioner.highPassOnly` — the one-pole extracted, normalization-free), axis `X = k·M + c`, deficit curve, candidates, Q, margin-clamped area-centroid cut; no candidate → forced quietest-frame cut (Q = 0). `candidateFound ⇔ Q > 0` is the interim `silenceAligned` mapping (#128 replaces it with `qualityMin`).
- [SUPERSEDED by #124: the search span is the slice's last `p` %, not a fixed late half.] `FragmentPreparer`: default search span = LATE half (owner decision); the decision always waits for the full window; `energyFallbackEnabled` inert; `prepare.json` carries the contract block `{M, min, max, X, Q, centroidMs, stitched:false}` instead of `silenceAligned`.
- `VoiceSessionController` plumbs `fragmentAxisK`/`fragmentAxisC`/`fragmentMarginKMs` — PROVISIONAL defaults 0.65 / 100.0 / 150 ms; #129's research pass determines the real values (no Settings UI). [SUPERSEDED: `fragmentSearchSpan` no longer exists — #124 replaced it with the search-window percentage.]
- Tests +14/−11 → **465 green** (5 skipped integration tests, as always); all fixture expectations pre-verified against an exact Python mirror of the metric (`/tmp/opencode/sq-mirror/`).
- Whisper-regime finding: a 6-dB band at whisper level is NOT the forced path with these provisionals (the axis threads/overshoots the band → one shallow candidate, Q ≈ 2.3 — the issue's "Q-gate arms stitching" case); the forced path needs a tight band with `M ≥ c/(1−k) ≈ 286`. Both regimes unit-tested; #129 measures the real boundary.

## #127 — what shipped

- `pipeline/AudioEvidenceStore` (pure JVM, injectable dir + clock): copy-only retention of `session.wav` + `fragments/` + `uploads/` into `<externalFilesDir>/audio/<sessionId>/`, ring buffer ≤ 3 sessions / ≤ 50 MB (newest session always survives), tmp+rename writes, never throws.
- Capture points: controller `retainAudioEvidence()` after `runTranscription` before `clearPrepared()` (success AND failure); `FragmentTranscriber` upload `finally` before `delete()`. `cancel()`/`flush()` = deliberate discard, no retention.
- Gate: `audio_evidence` toggle (`SettingsStore.audioEvidenceDefault` ← `BuildConfig.AUDIO_EVIDENCE_DEFAULT`: false release / true debug+harness); privacy hint in Settings; harness wires the store + gate too.
- Tests +18 → suite 462 green (now 465 after #126).

## #124/#125 — what shipped (`3647554`)

- [SUPERSEDED by #124 — `resolvedSearchBytes()` no longer exists; see `resolvedSliceBytes()`/`resolvedSearchWindowBytes()`.] ~~`VoiceSessionController.resolvedSearchBytes()`: with a `fragmentSizeProvider` wired (production), `search = max(fragmentSearchBytes, resolvedFragmentBytes())` → fragment spans `[S, 2S]`; explicit injected values keep their exact semantics (`0` = legacy fixed cuts); the harness dropped its provider wiring so its explicit `searchSeconds` stays authoritative.
- [SUPERSEDED by #124: there is no `SilenceCutter` and no `[1.5S, 2S]` span any more.] `SilenceCutter.quietestFrameCut()` + `FragmentPreparer.energyFallbackEnabled` (default true): on a silence-free FULL window, cut at the minimum-energy 10-ms frame center in the late half `[1.5S, 2S]`, tagged FORCED (`FORCED_ONLY` still applies pre-roll + prompt). Harness knob `--ez energyFallback`.
- ~~`BuildConfig.SHADOW_STT` / `FULL_CONTEXT_AT_STOP`~~ — REMOVED in #143 (the fields, the wiring, the streams; `SttEndpointPolicy` was already deleted in #125).
- Tests +8 (444 green); `assembleRelease` + `compileHarnessKotlin` green.

## Energy-fallback extrapolation check (harness A/B, OnePlus → gregor)

Frozen config (frag=10, search=10=S, forced, wav, raw, shadow reference), 8 runs all green, loop-masked:

| arm | frags | forced seams | err/100w |
|---|---|---|---|
| search = 2 s (study config) | 68 | 3 | 6.2 |
| search = S = 10 s (shipped) | 52 | 0 | 4.1 |

The adaptive search eliminates forced seams on Tier-1 classes; the energy fallback NEVER fired there (both arms byte-identical — every 10-s window contains a qualifying pause). The fallback's regime is continuous/background-noise audio, where the shadow reference is itself unreliable — it stays validated at the unit-invariant level. Runs + analysis: `/tmp/opencode/seam-run/results/EF_*`, runner `run_energyfallback.sh`.

