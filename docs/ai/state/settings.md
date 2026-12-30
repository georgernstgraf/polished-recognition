---
type: State
title: Project State — Settings
description: The settings overview, its five category screens and the draft/apply save model.
tags: [knowledge, state, settings]
generated: { by: opencode/knowledge-persistence, at: 2026-12-30T11:43:00Z }
sources: ["#360", "#358", "#357", "#351", "#348", "#329", "#327", "#322", "#317", "#314", "#223", "#219", "#212", "#153", "#214", "#215"]
verified: { by: opencode/knowledge-persistence, at: 2026-12-30T11:43:00Z }
status: stable
---

# Project State — Settings

The settings surface as its own theme since #212 (the overview + the five category
screens). Sections are verbatim, newest first.

## #360 — Debugging screen: aggregated log lines and session-folder path (2026-12-30, implemented; P2 branch: no explorer button)

- **What:** the Logs section of `ui/DebuggingActivity.kt` (`activity_debugging.xml`) no longer lists the evidence root's `session.json` files. It shows the app's log as lines, read on a background thread on every `onCreate` (never cached), newest first, at most 500 with an omitted-lines note, independent of the retention slider. Clear-order in the retention block: `evidence_retention_slider` → `evidence_retention_label` → explorer slot (`debugging_session_files_path` while the effective retention is on — P2, no explorer button — or the moved `debugging_log_retention_off` hint while it is off) → `audio_evidence_hint` → `SettingsDivider` → Logs section (`debugging_log_note`, `debugging_log_lines`). New strings: `debugging_session_files_path` ("Session files: %1$s", absolute path of `AudioEvidenceStore.rootDir`), `debugging_log_loading`, `debugging_log_empty` ("The log is empty."), plural `debugging_log_omitted`; `settings_category_debugging_desc` says "log lines"; `debugging_log_truncated`/old `debugging_log_empty` text deleted; no `debugging_open_session_files` string, no `Button`, no click/intent code (P2).
- **Reader:** new pure `:core` `pipeline/LogTimeline` (pattern `AudioEvidenceStore`/`EvidenceLogs`, never throws, never creates the folder): `Line(timeMs, stream, text)`, `Result(lines, omittedCount)`, `read(logDir)`. `*.json` (one folder level): one line per file, time = `lastModified()`, stream = base name without extension and trailing `_<digits>` rotation index, text = `JsonParser().parse(raw).toString()` compact (Gson 2.8.5; invalid JSON → raw with whitespace runs collapsed and trimmed), >1 MB → placeholder `[log record too large: <n> bytes]` (not read, counts 1). `*.log`: one line per non-blank line, leading all-digit epoch-ms token + one separating space stripped (no token → file mtime and whole trimmed line), stream = base name, >1 MB ignored entirely (counts 0). Sort `timeMs` desc → `stream` asc → `text` asc; cap 500; only the newest 500 `*.json` files (by cached `lastModified()` desc, name tie-break) are read; unreadable records among the newest 500 are dropped on both sides (no line, no count) — an unreadable record older than the newest 500 is never read and counts as omitted; `omittedCount = (allJsonFiles − unreadableJson) + allLogLines(non-ignored) − emitted`; per-line text cut at 20,000 chars with ` … [<n> characters cut]`. `EvidenceLogs` and `EvidenceLogsTest` deleted.
- **Screen:** `PolishedRecognitionApp.logDir` (one lazy `File(getExternalFilesDir(null) ?: filesDir, "logs")`, side-effect free), `jsonLogger` uses it; `DebuggingActivity` never touches `jsonLogger`. `LogLinesAdapter` (recycling `BaseAdapter` + ViewHolder, local `MM-dd HH:mm:ss` via `DateTimeFormatter` with `ZoneId.systemDefault()`, `Locale.ROOT`), `LogLinesListView` (platform `ListView` subclass calling `parent.requestDisallowInterceptTouchEvent(false)` on a vertical drag when `!canScrollList(±1)`), `item_log_line.xml` (fixed 96 dp left cell `log_line_time`/`log_line_stream`, right `HorizontalScrollView` with mono `log_line_text` `singleLine`/`scrollHorizontally`, row not clickable/focusable). List height = `displayMetrics.heightPixels / 2` in `onCreate`; loading via `CoroutineScope(SupervisorJob() + Dispatchers.Main)` + `withContext(Dispatchers.IO)`, cancelled in `onDestroy`; note = loading / empty / omitted / `GONE`. Slider move never re-reads; nothing written (no pref, no folder/file).
- **Device pre-check (2026-12-30 10:55 CET):** `f6de166c` attached `deviceLocked=1`, `mWakefulness=Dozing`; `68251JEA307489` attached `deviceLocked=1`, `mWakefulness=Dozing`; `R7SRB06XF5K` not attached → **P2**: no operable owner phone, probe **not run**, path text shipped, all three phones "not tested"; standalone follow-up ticket **#362** for the file-explorer button (body reference #360 only, no sub-issue link, not linked to #345).
- **Tests:** new `core/.../LogTimelineTest` 16 (missing folder not created, json rotation-free stream, compact JSON, raw fallback, log token strip, blank lines, subdirs/extensions ignored, tie order, 500 cap + omitted, unread old record counts omitted, >1 MB json placeholder, >1 MB log ignored, 20k cut marker, read-only, no trailing newline, unreadable record dropped without a line and without counting as omitted); `DebuggingActivityTest` 34 (old viewer tests replaced: explorer slot flips hint/path, drag draft-only, retention-off hint + lines still shown, loading note right after `create()`, missing folder empty note not created, seeded rows newest first with time/stream/text, >500 omitted note, slider does not re-read with the note staying GONE, every creation re-reads, nothing written across all three pref files and no folder created (the pref XML files on disk compared byte-for-byte), layout order/ids pin, no button id, row layout pin, recycled row resets its sideways scroll; geometry/STT panel tests unchanged).
- **Docs:** `docs/design/ui/debugging.html` (explorer slot order, path `data-id`, moved retention-off, Logs note/lines sample rows, old viewer data-ids removed, lede/category desc), `docs/design/ui/index.html` tile, `docs/design/ui/README.md` row, `docs/help.html` (Debugging paragraph, retention bullet slot, Logs bullet rewritten, closing hint), `docs/FEATURES.md` sentence, `decisions/foundations.md` + router + counters, `ARCHITECTURE.md`, pitfalls (testing: bounded looper pump for background load; device-lab: pre-check command/result and #362), `HANDOFF.md`, `STATE.md`, `log.md`.
- **Verification:** targeted runs green (`LogTimelineTest` 16, `DebuggingActivityTest` 34, policy tests incl. `XmlColorPolicyTest` 14, `AppButtonPolicyTest` 7, `ScrollStateRestoreTest` 4, `SettingsInsetsTest` 14, `SettingsActivityTest` 12); full forced `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` green (2082 tests: `:core` 478, `:app` 1547 with 12 skipped, `:analyzer` 57; no failure; lint "No issues found."), `./gradlew assembleRelease` warning-free, four docs gates green (ui-mockup 95 data-ids in 4 files, 0 errors). No version bump, no release. **Code-review fix round 1:** B1 recycled rows reset `scrollX` (`log_line_scroller` in the holder, `scrollTo(0, 0)` in `getView`, new Robolectric test); B2 the public docs no longer claim a probe result (P2: device test on 2026-12-30 could not run, follow-up #362); N1 the page-scroll hand-off is documented as an unverified mechanism (framework source expects `AbsListView` to hand unconsumed deltas to a nested-scrolling parent); N2 dead `seedFile` helper removed, `ContrastMatrix` comment updated; N3 loading-note, note-GONE, on-disk pref files and test title tightened; N4 `LogTimeline` counts only readable records, merged candidate types, dropped the `lastModified` try/catch; N5 knowledge wording and frontmatter times corrected. **Code-review fix round 2 (`686408d`, review approved in round 3):** B3 the ticket number `#362` removed from the visible text of `docs/help.html` and the mockup note (public-docs rule: no ticket references in user-visible docs; `docs/FEATURES.md` keeps it by convention); N1 the omitted formula docs name the unreadable-record subtraction and a `LogTimelineTest` pins the unreadable-record branch (16 tests); N2 the retention seeding in the nothing-written test writes synchronously (`commit()`) so the on-disk pref snapshot is deterministic. The orchestrator's post-flight on the pushed `686408d`: forced filtered aggregate (`LogTimelineTest` + `DebuggingActivityTest`, `--rerun-tasks --no-build-cache --no-configuration-cache`) green in 1 m (36 tasks executed), and the full forced suite green (see the closing log entry for the final totals).

## #358 — Debugging panel: learned STT parameters and last test result (2026-12-30, implemented)

- **What:** read-only panel in `ui/DebuggingActivity.kt` (`activity_debugging.xml`) between the #351 geometry panel and the audio-evidence block, ending with its own `SettingsDivider`: heading `debugging_stt_section` ("Learned STT parameters and last test result"), no-provider hint `debugging_stt_no_provider` (reuses `debugging_geometry_no_provider`, rows hidden), key line `debugging_stt_key` (`STT endpoint: %1$s · Model: %2$s`), learned rows `debugging_stt_learned_format` (`Response format: %1$s (learned)` / `Response format: not learned`) and `debugging_stt_learned_prompt` (`Prompt: refused (learned)` / `Prompt: accepted (learned)` / `Prompt: not learned`; `null` never reads as learned, `false` differs from `null`), shipped-default row `debugging_stt_default` (`Shipped default: %1$s`, `gone` when the lookup yields nothing — missing/malformed/wrong-version file or unknown pair, AFK decision 3), no-result hint `debugging_stt_test_none`, and the result rows `debugging_stt_test_time`, `debugging_stt_test_path`, `debugging_stt_test_latency` (reuses `test_stt_latency`), `debugging_stt_test_fields` (reuses `test_stt_fields`). Plain platform `TextView`s, theme attributes only; no input, no listener, no reset button, no draft or store write.
- **Report:** new pure `ui/SttParametersReport` (pattern `AutoSizingReport`, no Android types): `build(settings, sttDefaults = SttDefaults.shipped)` reads the active provider (`settings.sttProvider`), normalizes the endpoint (`SettingsStore.normalizeBaseUrl`), then one read each of `settings.known(endpoint, model)` (#355), `sttDefaults.defaultFor(endpoint, model)` (#355) and `settings.endpointTestResult(endpoint, model)` (#357); unconfigured provider returns an empty report and reads none of them. `defaultDisplay(format, promptRefused)` formats the shipped default (both dimensions `verbose_json, prompt accepted`; a one-dimension default shows only that dimension — review note 4); `timeLabel(testedAtMs, zone, locale = Locale.ROOT)` formats `yyyy-MM-dd HH:mm` (AFK decision 6).
- **Rendering:** `refreshSttPanel()` mirrors `refreshGeometryPanel()` and runs from `reloadFromStore()` after it. Success result: `Last test: <time>`, `Path: <EndpointTestReport.path>` (`Path: %1$s`), `Latency: <EndpointTestReport.latency>` and `Fields: <EndpointTestReport.fields>` when present; the transcript is not shown. Failure record (AFK decision 5): `Last test failed: <time>` plus the failure label in the path row (`Failure: %1$s`) from `SttFailureText.resFor(EndpointTestReport.failureName(result))`, falling back to `R.string.ime_error` ("Transcription failed") when the provider screen falls back to its generic label (review note 3); latency and fields hidden. Only the active `(normalized endpoint, model)` pair's result is shown (AFK decision 2).
- **Tests:** new `ui/SttParametersReportTest` 13 (no provider, nothing learned, learned shape, partial learning per dimension, synthetic default for normalized pair, one-dimension defaults + `defaultDisplay`, defaults absent via `SttDefaults(emptyMap())`/`fromJson(null)`/unknown shipped pair, shipped groq `whisper-large-v3` default `verbose_json, prompt accepted`, trailing-slash normalization hitting knowledge/default/result, success result + time label with injected zone/locale, failure record, another model's result not returned, read-only pin `prefs().all`); `ui/DebuggingActivityTest` 29 (+11: no-provider hint and hidden rows, nothing learned + no result, learned shape + shipped default (`Shipped default: verbose_json, prompt accepted`), accepted prompt as learned, default gone for unknown pair, success result rendering with time/path/latency/fields, success record without latency/fields hiding both rows, failure record time + failure name with latency/fields hidden, generic label for an unknown failure name, read-only pin with seeded profile key, static layout id pin; review note N1 added the accepted-prompt and no-latency/fields branches). Existing `EndpointTestReportTest` 8 unchanged.
- **Docs:** `docs/design/ui/debugging.html` (`data-id` blocks for the visible panel rows between geometry and slider, lede), `docs/design/ui/README.md` row, `docs/design/ui/index.html` tile description, `docs/help.html` ("Settings & debugging" paragraph + new bullet; closing hint "the panels change no setting" in review note N3), `docs/FEATURES.md` sentence, `decisions/foundations.md` entry + router (`decisions/index.md` 25 → 26, `docs/ai/index.md` 306 → 307 and state 170 → 171), `ARCHITECTURE.md` category-screens row. `HANDOFF.md`, `STATE.md`, `log.md` untouched (closing step writes them); `settings_category_debugging_desc` unchanged (AFK decision 7).
- **Verification:** targeted forced run green (`SttParametersReportTest` 13, `DebuggingActivityTest` 29, `EndpointTestReportTest` 8); full forced `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` green (`:core` 474, `:app` 1542 with 12 skipped, 0 failures, `:analyzer` 57; lint "No issues found."); `./gradlew assembleRelease --rerun-tasks --no-build-cache --no-configuration-cache` warning-free; four docs gates green (ui-mockup 96 data-ids in 4 files, 0 errors). No `adb`/device step in the worker (orchestrator-owned).

## #357 — Test STT button and stored result in Providers & Tokens (2026-12-30, implemented)

- **What:** the STT section of `ui/ProvidersActivity.kt` (`activity_providers.xml`) gains directly below `validate_stt`: `test_stt` (plain `Button`, `@style/AppButton`, text `test_stt` "Test STT"), `test_stt_hint` (small `TextView`, `?android:attr/textColorSecondary`, `test_stt_hint_missing` "Enter the STT URL, token and model to test the endpoint.") and `test_stt_result` (`TextView`, `?android:attr/textColorSecondary`, `android:accessibilityLiveRegion="polite"` so TalkBack announces a new result). The button is enabled only when the STT URL, token and model fields are non-blank, no dictation session is active (session state anything other than `IDLE`, AFK decision 4) and no test runs; the hint shows only when one of the three fields is missing (AFK decision 10). `updateTestSttButtonState()` runs at the end of `loadFields()`, from the STT text watchers, after programmatic URL/model/token writes (preset click, model fetch success, URL focus-loss refill), in `onResume()`, on `Event.StateChanged` and after a test; the click handler guards again. A secondary listener on `app.voiceSessionController` is added in `onResume()` and removed in `onPause()` (B2, AFK decision 11).
- **Run and render:** `testSttProvider()` runs the `:core` #354 `SttEndpointTestOrchestrator` through the new app `pipeline/EndpointTestRunner` (materialises `SttProbeAudio.wavBytes()`/`oggBytes()` into `cacheDir/stt-endpoint-test/run-<uuid>/probe.{wav,ogg}`, runs under `withContext(Dispatchers.IO)`, deletes the run directory in `finally`; each run its own directory, review note 2; creating the runner clears leftover run directories of an interrupted process once) with `app.endpointTestOrchestrator` wired in `PolishedRecognitionApp` from the shared `canReach`/`isOnline` gate lambdas (lifted to properties) and `ladderKnowledge = settingsStore`. The config uses the values currently in the fields (AFK decision 9) after `ensureLocalNetworkAccess` (LAN grant #246). While a run is underway `testRunning` replaces the old result with `test_stt_progress` ("Testing STT endpoint…", AFK decision 5), disables the button and suppresses `renderStoredResult()` so an edit during the run cannot show an old pair's result (N2). The result is stored BEFORE rendering via `SettingsStore.rememberEndpointTestResult(config.baseUrl, config.model, result)`; rendering goes through `renderStoredResult()`, which reads `endpointTestResult(url, model)` for the fields' current pair and leaves the area empty when none is stored (AFK decision 8); an absent pair is shown only when returned to. Result lines: path (pure `ui/EndpointTestReport.path`, `remembered` only when the path contains a refusal, AFK decision 3), `Latency: …`, `Fields: …`, `Transcript: …`; on failure the classified IME label (`SttFailureText.resFor(failure) ?: R.string.ime_error`, `failureName` guarded by `runCatching` `valueOf`) plus the stored `errorMessage` on a second line (AFK decision 6); an unexpected exception shows `ime_error` plus the exception message. A failure record never has a path line and never carries `remembered` (N1). Test seam `ProvidersActivity.testEndpointTest` in `internal companion`, reset in `@After`.
- **Storage:** `SettingsStore` gains the key `stt_endpoint_test_results` in `SETTINGS_PREFS_NAME` (`Map<normalizedBaseUrl, Map<modelId, SttEndpointTestResult>>`, the `:core` record directly; nullable fields omitted) and `@Synchronized` `endpointTestResult(baseUrl, model)` (pure read; missing/corrupt/wrong types/unknown `cells` value read as `null`) and `rememberEndpointTestResult(baseUrl, model, result)` (one write replacing that pair, blank URL ignored). No change to `setSttModels`: a model-list refresh never deletes the stored result (AFK decision 2); the key travels with config export/backup like `stt_ladder_knowledge` (AFK decision 1, no `ConfigTransfer` change).
- **Tests:** new `ui/EndpointTestReportTest` 8 (rung 1 / rung 2 / rung 3 / OGG-refused WAV-OK wording, `remembered` rule, failure has no path and never `remembered`, latency/fields/transcript helpers, absent values null, unknown failure name null); `SettingsStoreTest` 90 (+5: round-trip per endpoint and model with ladder untouched, URL normalization, replace keeps others, corrupt JSON/wrong types/unknown cells read null, blank URL ignored + model-list refresh keeps result); `ConfigTransferTest` 8 (+1: `stt_endpoint_test_results` exported and round-tripped like `stt_ladder_knowledge`); `ProvidersActivityTest` 35 (+15: missing URL/token/model disabled with hint and no call, preset switch without a vault token refreshes to disabled + hint, recording and paused dictation disabled without hint, both-direction transition while resumed, progress text + field edit during run shows no stale result, success/fallback/failure rendering, stored result survives leaving the screen, three end-to-end tests against a fake local `HttpServer` through the real runner — success, `verbose_json`→`json` fallback in three requests with `remembered` and json learned shape, 401 AUTH failure leaving the learned shape untouched; fake-server request counter volatile).
- **Docs:** `docs/help.html` (Test STT under Providers & Tokens in Settings), `docs/FEATURES.md` sentence, new `docs/design/ui/providers.html` mockup tile in the gallery and `docs/design/ui/README.md` row; decisions entry in `decisions/stt-providers.md`.
- **Verification:** targeted forced app run green (`EndpointTestReportTest` 8, `ProvidersActivityTest` 35, `SettingsStoreTest` 90, `ConfigTransferTest` 8); full forced `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` green (`:core` 474, `:app` 1517/12 skipped/0 failures, `:analyzer` 57; lint "No issues found."); `./gradlew assembleRelease` warning-free; four docs gates green (ui-mockup 87 data-ids in 4 files, 0 errors). No `adb`/device step here (the epic-run orchestrator owns it). **Code-review fix round 1:** B1 help wording corrected (the entered URL/token/model follow draft/apply, the test result and learned shape are kept right away), N1 added, N2 volatile server counter, N3 leftover probe directories cleared on runner creation, N4 accessibility live region on the result area.
- **N5 effect (AFK decision 12):** decisions 2 and 3 together leave a stored result line containing `remembered` after a model-list reload — the reload clears the learned shape (`setSttModels` → `clearSttLadderKnowledge`), while the stored test result stays. Not changed; the owner can overturn decision 2 or 3 (overturning means deleting the stored test result of an endpoint together with its learned shape at close).

## #351 — Debugging panel: automatic fragment size and search window with their measured basis (2026-12-30, implemented)

- **What:** read-only panel in `ui/DebuggingActivity.kt` (`activity_debugging.xml`) directly under the "Debugging" heading, before the audio-evidence block, ending with a `SettingsDivider`: section heading `debugging_geometry_section` ("Automatic fragment size and search window"); key line `debugging_geometry_key` (normalised endpoint · model · encoding = the `SttProviderProfile` key); no-provider hint `debugging_geometry_no_provider` with the basis rows hidden; cause note `debugging_geometry_note` chosen by cause (`NO_MEASUREMENTS` / `PARTIAL` / `NO_USABLE_LINE`), sample count visible in EVERY state (`debugging_geometry_samples`), the 12-sample gate passed as `SttLatencyProfile.MIN_SAMPLES` in `<plurals>` resources; slice block (`debugging_geometry_slice_mode`, `debugging_geometry_slice_auto`, bootstrap marked "(bootstrap)"); fit line `debugging_geometry_fit` (`Locale.ROOT`, `t(S) = a + b·S s / s`); encode rate `debugging_geometry_encode_rate` (ratio × 100, one decimal, unit `%/s`, " (default)" when unmeasured); search block (`debugging_geometry_search_mode`, `debugging_geometry_search_auto`, `debugging_geometry_search_basis` "Search window in effect"); seam window `debugging_geometry_seams` (`seamsTotal − seamsTotalAtStep`, `seamsForced − seamsForcedAtStep`, step threshold `MIN_SEAM_SAMPLES`). Plain platform `TextView`s, theme attributes only; mode rule = manual iff the stored override is non-null (`SettingsValidation.sliceAuto`/`searchAuto`); no input, no listener, no draft or store write.
- **Sizer accessors:** `SttFragmentSizer` gains `mediaType()` (single source of `"audio/ogg"`/`"audio/wav"`) and the ONE side-effect-free `resolve(): SizerSnapshot` (one store read: provider, mediaType, profile, fit, effective encode rate + measured flag, overrides, seam window, current/due/automatic search percentage, automatic slice — the due step is returned, not persisted; the only write on the way is the store's pre-existing one-time migration of the legacy key `fragment_seconds_override` when `SettingsStore.sliceSecondsOverride` is read for the first time on a pre-#124 installation, as the review follow-up `32a72bf` documents in the KDoc). `sliceSeconds()` and `searchPercent()` keep today's behavior exactly; both persist a due step through one shared private helper with today's condition (no stored search override, provider/profile exists, 12+ seams in the window, `next != current`); override thresholds unchanged (`>= 1f`, `> 0`). The #351 review note 1 kept the write of `sliceSeconds()` (amended AFK decision 6).
- **Report:** new pure `ui/AutoSizingReport` maps ONE `resolve()` snapshot — `BasisState` (`NO_MEASUREMENTS`/`PARTIAL`/`NO_USABLE_LINE`/`READY`), manual/auto/effective values, fit, encode rate, seam window, `encodeRateDisplay` (0.079 → `7.9`) — computes no fit/slice/percentage/seam window and writes nothing.
- **Tests:** `SettingsStoreTest` +4 (manual search override keeps the slice at 45 % and persists nothing; `sliceSeconds()` alone anchors the due step at 35 % with `seamsTotalAtStep` = 12; `resolve()` returns due step/window without writing and `searchPercent()` anchors as before; slice override + no-provider snapshot); new `ui/AutoSizingReportTest` (6: no measurements, partial + gate wording, no usable line, auto ready with fit and encode-rate display `7.9 %/s`, manual overrides + normalised key + unconfigured, read-only pin `prefs().all` unchanged with a due step); `DebuggingActivityTest` +7 (no-measurements texts and key line, partial/no-fit notes, auto-ready fit/values, manual + auto values, provider-less hides basis, due-step open writes no preference key and shows 35 %, static layout id pin). Existing `SttLatencyProfileTest`/`SettingsStoreTest` sizer tests untouched.
- **Docs:** `docs/design/ui/debugging.html` (new `data-id` blocks for the panel blocks, lede and description; one consistent ready-state example with the mode row bold and the auto row plain), `docs/design/ui/index.html` tile, `docs/design/ui/README.md` row, `docs/help.html` ("Settings & debugging" lead, new bullet, hint), `docs/FEATURES.md` sentence, `settings_category_debugging_desc`; `decisions/foundations.md` + router/`decisions/index.md` count (24 → 25), `ARCHITECTURE.md` category-screens row. No change to measurement, fit or auto-sizing; no version bump, no `adb`/device step in the worker.

## #348 — Debugging screen: split from Advanced, evidence slider, log viewer (2026-12-29, implemented)

- **What:** the fifth category screen `ui/DebuggingActivity.kt` (`activity_debugging.xml`, plain `Activity`, `exported="false"`, `Theme.PolishedRecognition.Plain`, root `debugging_root` / `ScrollView` `debugging_scroll`, `applyActivityInsets`) opened from the overview button `category_debugging` ("Debugging", description `settings_category_debugging_desc` "Session audio retention and the log viewer"). The overview's Advanced description `marginBottom` is 12dp (was 16dp); only the new last description carries the 16dp divider gap. The Advanced label is renamed `settings_category_advanced` "Advanced / Debugging" → "Advanced" (view id `category_advanced` unchanged, the Advanced screen heading follows the same string) and `settings_category_advanced_desc` drops "audio evidence"; no locale-specific string resource exists (`values/strings.xml` is the only string file).
- **Moved block (#212 pattern):** the audio-evidence label, `evidence_retention_slider`, `evidence_retention_label` and `audio_evidence_hint` moved verbatim from `activity_advanced.xml` to `activity_debugging.xml` (ids and texts unchanged); Advanced keeps one `SettingsDivider` before the Config heading and `AdvancedActivity` lost the slider fields/listener/loader plus the `EvidenceRetention`, `SeekBar` and `TextView` imports.
- **Log viewer:** pure `:core` `pipeline/EvidenceLogs` — allow-list `json`/`log`/`txt` (case-insensitive), recursive but the walk does not enter `uploads/` directories (audio only), relative paths with `/`, session age via `SessionDirTime.of` for a file below a top-level session dir (own cached `lastModified` otherwise), total sort age → cached file mtime (stored in the `Entry`, never re-read by the comparator) → relative path descending; `readTail` returns at most 32 KB from the END via `seek`, refuses non-text extensions and paths outside the canonical root (audio never listed or opened), never throws, never creates/writes/evicts. `AudioEvidenceStore.rootDir` is public `val` since #348. The screen shows `debugging_log_retention_off` while the EFFECTIVE retention (`SettingsValidation.evidenceRetentionPosition(draft, settings)`) is off — no rows even with files on disk, never turns retention on, writes no prefs, `evict()` or `mkdirs()`. With retention on it lists clickable `TextView` rows (theme colour via `themeColorStateList`), reads the selected file's tail into the read-only monospace `debugging_log_content` with `debugging_log_truncated` visible only when cut, and `debugging_log_empty` on an empty root. Slider edits land in `SettingsDraft.evidenceRetentionPosition` (store written only by the Settings back-exit); the viewer rebuilds only on an effective on/off flip and on drag end, and re-shows `selectedPath`, which survives recreation (`KEY_SELECTED` saved in `onSaveInstanceState`). No auto-selection on a cold open, no share/chooser/clipboard/FileProvider/permission.
- **Superseded in part by #360:** the log viewer (`EvidenceLogs`, `debugging_log_list`/`debugging_log_content`/`debugging_log_truncated`/`debugging_log_empty`, `selectedPath`, `KEY_SELECTED`) is deleted; the Logs section now shows aggregated log lines via `LogTimeline` and the explorer slot under the slider shows the session-folder path (P2: no button, follow-up #362).
- **Tests:** new `core/.../EvidenceLogsTest` (11: text-only listing, upload directories not walked, missing root not created, session-name ordering with equal mtimes, session name beating a newer-named older-mtime dir, bare-UUID dir mtime fallback, root-level own mtime + file time/path tie-break, small/large tail, missing-file tail null, audio/outside refusal); new `ui/DebuggingActivityTest` (11: persisted position 4 "1 day" + draft-only edit, slider ON→OFF→ON flip shows the hint/empties list and restores the row, the same round trip keeps the selected file shown, a drag ending inside "on" rebuilds the list for a file seeded after launch and keeps the selected file, debug default position 9 "1 month", explicit off via `SettingsDraft.evidenceRetentionPosition = 0` with no prefs key written, listing newest first + tap, large tail, recreation, empty root, static layout pin). `AdvancedActivityTest` slider test removed; `SettingsActivityTest` five categories + label pin + `DebuggingActivity` in the no-save list; `ScrollStateRestoreTest` (sixth screen), `SettingsInsetsTest` (seventh activity), `AppButtonPolicyTest` (five categories/descriptions, AppButton vacuum 22), `ContrastMatrix` (`SCREEN_DEBUGGING`) updated.
- **Docs:** `docs/help.html` new section `#settings` and TOC entry "Settings &amp; debugging"; new `docs/design/ui/debugging.html` mockup entered as a third gallery tile with a `README.md` file row; no `docs/img/` change (screenshots of Debugging and the refreshed Advanced shot come from the next screenshot refresh).
- **Verification:** `:core` `EvidenceLogsTest` green; `:app` touched classes green; forced full `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` green (lint "No issues found."), `assembleRelease` warning-free, four docs gates green.

## #329 — Scroll state of the settings screens and the Help WebView survives rotation/fold/resize (2026-12-24, implemented — ACCEPTED and CLOSED by the owner on 2026-12-24)

- **Owner verdict (2026-12-24, OnePlus 7T via Wireless ADB `10.8.0.28:38921`, Release 1.8.0/10800): „Passt, ich habe es mir gerade angeschaut, das ist abgenommen."** — `owner-verdict` label removed, issue closed with this commit (closing), pipeline state archived; pipeline: ride-on (empty question sieve), plan review round 1/5 approved (4 non-blocking), code review round 3/5 approved, post-flight forced green; release installed after push on Pixel 10a, A03 and 7T.
- **What:** the five `<ScrollView>`s in `activity_settings.xml`, `activity_providers.xml`, `activity_prompts.xml`, `activity_output_control.xml`, `activity_advanced.xml` carry their own ids (`settings_scroll`, `providers_scroll`, `prompts_scroll`, `output_control_scroll`, `advanced_scroll`) — the platform view state (ScrollY) is thereby saved/restored across recreation; no `android:configChanges`. `HelpActivity` saves the WebView state via `WebView.saveState` in `onSaveInstanceState` (`KEY_WEB_VIEW_STATE`, `KEY_NIGHT`) and decides in `ui/HelpStatePolicy.shouldRestore(hasSavedState, savedNight, currentNight)` (pure): `restoreState` only with an existing state and unchanged night mode; `restoreState == null` or theme change → fresh `loadUrl(…?theme=…)` (F1–F6).
- **Tests:** `ui/ScrollStateRestoreTest` (4: scroll round-trip across all five activities with synthetic content height, cold start at 0, static SAX pin of the ScrollView ids as direct `*_root` children, `help_webview` id), `ui/HelpStatePolicyTest` (4, truth table), `ui/HelpActivityStateTest` (4, Robolectric bundle wiring incl. sentinel history for restore vs. `loadUrl` and theme change; `ShadowWebView` shadows `saveState`/`restoreState` only for the history, no scroll).
- **Verification:** `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` green (1766 tests, 12 skipped, 0 failures; Lint "No issues found."), `./gradlew assembleRelease` warning-free, doc gates green. Emulator `Foldable_API_37` (API 37): all five settings screens + Help WebView scroll-preserving across fold/unfold (`adb emu fold`/`unfold`) and resize (`wm size 1600x1600` → `wm size reset`), not at the top of the page; Workbench raw text `Hello foldable state` preserved (the solid Foldable evidence is fold/unfold and resize until reset, not square rotation). Emulator `Tablet_API_37` (API 37, 2560×1600; run log `/tmp/opencode-georg/run-329-tablet-recreate.log`, metric DecorView identity hash from `dumpsys activity top`): (a) all five settings screens in identical geometry `wm size 1600x800` (there every page has a scroll range; in natural 2560×1600 Providers/Output Control fit entirely, in 1600×2560 all five) recreated twice each via `cmd uimode night yes` → `no` — the hash changes in every step (e.g. Settings `28e6438→959f63→d0f9c55`, Providers `962b68f→861122e→7a085a4`, Prompts `b50cc16→ad6786c→df7f431`, Output Control `5e7ccb8→da55e44→d7fba56`, Advanced `9db05b8→a2f91b3→6f18873`), the anchor bounds remain exactly identical (Settings `about_info` `(24,643,1568,720)`, Providers `llm_model` `(32,634,1568,725)`, Prompts `restore_defaults` `(592,607,1008,688)`, Output Control `app_wrap_forget` `(32,538,160,619)`, Advanced `config_import` `(32,530,1568,611)`) and are offset from the top of the page (scrolled). (b) Help in natural format 2560×1600 ↔ 1600×2560: DecorView hash changes on every rotation (`be45da6→774ac31→46b0268`), WebView `window.scrollY` stays exactly preserved (`1189→1189` and `3463→3463` respectively) mid-document (visible heading "Reading, writing, delivering" y=588→695, afterwards "Understanding the keyboard" y=785→493; the page title lies outside the viewport in each case, y negative); Workbench raw text `Hello tablet state` preserved across natural rotation (`f2a8bfc→a36ba0a→fc439f4`). Square rotation (`user_rotation 0→1→0` at `wm size 1600x1600`) and resize between overrides (`1400x1400`↔`1600x1600`) do not recreate the activity on API 37 and are no restore proof (see `pitfalls/device-lab.md`). F1 fallback (JS `window.scrollTo`) not needed — `restoreState` restores the scroll position.
- **Docs:** `docs/FEATURES.md` sentence, `ARCHITECTURE.md` (settings/help rows), `decisions/foundations.md` + router, `pitfalls/testing.md`, `pitfalls/device-lab.md`; `docs/help.html`/`docs/img/`/Fastlane untouched; no version bump/release.

## #327 — Audio focus ducking option in Advanced (2026-12-23, implemented — ACCEPTED and CLOSED by the owner on 2026-12-23)

- **Owner verdict (2026-12-23): „das Leisermachen während des Diktates funktioniert sehr gut" — accepted** — `owner-verdict` label removed, issue closed with this commit; build `a680290` installed in place on Pixel 10a, OnePlus 7T and S5 (A03 not connected).
- **What:** checkbox `audio_focus_duck` ("Duck other apps' audio instead of pausing it") + explanation hint `audio_focus_duck_hint` + `SettingsDivider` in `activity_advanced.xml` after `cross_app_keep`, before the audio evidence slider; native `CheckBox`, only `?android:attr/…` colours. Draft `SettingsDraft.audioFocusDuck` (in `isEmpty`/`clear()`), effective value `SettingsValidation.audioFocusDuck`, `apply()` writes `SettingsStore.audioFocusDuck` (key `audio_focus_duck`, default `false` = hard pause #315; `true` = `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`).
- **Tests:** `AdvancedActivityTest` (checkbox default off, draft without store write, apply persists), `SettingsValidationTest` (effective value, draft-isEmpty), `SettingsStoreTest` (default pure read, save/load).
- **Docs/screenshots:** `docs/FEATURES.md` sentence; `ARCHITECTURE.md` row `CaptureAudioFocus`; `decisions/audio-pipeline.md`; `docs/img/` via `scripts/screenshots.sh --out docs/img` as a set refresh (the unscrolled Advanced shot does not show the checkbox; #324 stays open); `docs/help.html` untouched.

## #322 — Hint spacings in Output Control and Advanced (2026-12-23, implemented — ACCEPTED and CLOSED by the owner on 2026-12-23)

- **Owner verdict (2026-12-23): „fine" — accepted** — the device checklist on the issue (8dp below the Forget frame, 8dp below the line-wrap hint, 8dp below the Import-config frame, light + dark) is done; `owner-verdict` label removed, issue closed with this commit.
- **Recommended follow-up (no issue opened):** `docs/img/` refined by the three hint spacings; a screenshot run after the next UI batch refreshes the set anyway.

- **Owner decision (2026-12-23):** the spacing below `app_wrap_forget` was already 4dp in the code (wrapper `LinearLayout` `layout_marginBottom="4dp"`); chosen was **Q1 = A** — `app_wrap_hint` additionally gets `layout_marginTop="4dp"` (8dp total). Owner addition: `wrap_width_hint` gets `layout_marginBottom="8dp"` (previously 4dp). **A1 = yes:** the identical hint in Advanced (`config_hint`, below `config_import` with 4dp `marginBottom`) also gets `layout_marginTop="4dp"` (8dp total).
- **Changes:** `activity_output_control.xml` (`wrap_width_hint` marginBottom 8dp, `app_wrap_hint` marginTop 4dp), `activity_advanced.xml` (`config_hint` marginTop 4dp); `AppButtonPolicyTest` pins both (Advanced pin renamed to 8dp before the hint; new test `Output Control hints carry the 8dp spacing (#322)`).
- **Docs/screenshots:** `docs/img/` pulled anew via `scripts/screenshots.sh --out docs/img`, `docs/FEATURES.md` (#314 sentence extended by the 8dp hint spacings), `CONVENTIONS.md` AppButton bullet, `HANDOFF.md`.

## #317 — Settings/subscreen/Help titles lie under the status bar (2026-12-22, implemented — ACCEPTED and CLOSED by the owner on 2026-12-23)

- **Fix:** new shared pure helper `ui/ActivityInsets` (Workbench pattern #169) for the six screens: `WindowCompat.setDecorFitsSystemWindows(window, false)` + root padding from the XML base, `systemBars`/`displayCutout`/`ime` per side `max` (IME includes the bottom), no SDK gate; extension `Activity.applyActivityInsets(root, onInsetsApplied)` in the same file. Root ids in the five scrollable layouts (`settings_root`, `advanced_root`, `output_control_root`, `prompts_root`, `providers_root`) sit on a `FrameLayout`, the `ScrollView` sits `match_parent` inside it — it shrinks to the real viewport so that focus and caret bring-into-view (typing in growing multi-line prompt fields) keep the keyboard clear (review round 1 B1/B2; padding directly on the ScrollView would be invisible to `computeScrollDeltaToGetChildRectOnScreen`); `HelpActivity` uses `help_webview` directly (background stays `Color.TRANSPARENT`, `docs/help.html` untouched). `WorkbenchActivity`/`WorkbenchInsets`/`WorkbenchInsetsTest` and the manifest stay unchanged; the three transparent helper activities stay without inset handling.
- **Tests:** `ui/ActivityInsetsTest` (6: base + systemBars, IME beats nav, max instead of sum, nav > IME at the bottom, `apply` padding, viewport/`requestChildRectangleOnScreen` test on the padded `FrameLayout` root), `ui/SettingsInsetsTest` (12 via `@Config(sdk = [34, 35])`: all six activities, root structure, dispatch systemBars → systemBars+IME → without IME (bottom back to 48) → idempotent).
- **Screenshots:** `docs/img/` pulled anew in-issue (15 states × light/dark = 30 PNGs + `manifest.json`); Fastlane shots untouched, #324 not touched.
- **Verification:** target classes, full suite, `lintDebug` "No issues found.", `assembleRelease`, doc/mockup gates, AVD spot check API 29/30, release on the connected devices.
- **Owner verdict (2026-12-23, „pass"): accepted** — the device checklist on the issue (Pixel-10a title check incl. Help, keyboard check of the four input screens on Pixel/A03/7T, A03/7T counter-check „wie heute / wie Workbench") is done; `docs/FEATURES.md` sentence added, `owner-verdict` label removed, closed with the knowledge commit.

## #314 — Settings inherit the system colours, help page transparent (2026-12-21, implemented — accepted on device and CLOSED)

- `Theme.PolishedRecognition.Plain` now only sets `windowNoTitle`/`windowActionBar`; the `res/color/text_*` selectors and `control_quiet` are deleted, settings font/controls/checkboxes follow `Theme.DeviceDefault.DayNight` (tags + night, OEM + custom theme). `SettingsDivider` = `?android:attr/colorForeground` @ 0.3 (Q1). `help_chip` stroke = `?android:attr/textColorSecondary`; `ic_edit` is `#FF000000` with `android:tint="?android:attr/textColorPrimary"` on `edit_button` (fixes the white pencil on a light row).
- `HelpActivity` sets the WebView background to `Color.TRANSPARENT`; `docs/help.html` sets the page surface transparent with `?theme=` (`html.app`), text/cards remain the web island with its own light/dark CSS palette (website without `?theme` keeps `--bg`). Only stage 1 (F2), no CSS system-colour bridge.
- `ThemeColors.kt`: `Color.GRAY` fallback replaced by fail-fast, KDoc rewritten. `AdvancedActivity` path checked (`ThemeColorResolutionTest` green). `TextPaletteContrastTest`/`SurfacePaletteContrastTest` deleted; `ContrastGate` owes only mechanics, `ThemeContrastAudit*` still print.
- **Button fine-tuning (follow-up 2026-12-21, after owner device check):** the four settings category buttons (`category_providers`, `category_prompts`, `category_output`, `category_advanced`) carry `style="@style/AppButton"` (same calm frame as `set_recognition_service`, 21 AppButton buttons in total); their description `TextView`s have `layout_marginTop="4dp"` (N2 — accepted with the owner device check, 4dp stays; `AppButtonPolicyTest` pin accordingly). `AppButton` (`themes.xml`): `minWidth=0dp` + `minHeight=0dp`, `paddingStart/End/Top/Bottom=12dp`, `includeFontPadding=false`, `app_button_bg.xml` unchanged (no `<inset>`; branch A, touch target ~38–40dp deliberately <48dp). `activity_advanced.xml`: `config_export` `layout_marginBottom="8dp"`, `config_import` `layout_marginBottom="4dp"`, `config_hint` unchanged. `activity_output_control.xml`: preset row with 8dp `layout_marginStart` on `wrap_120`/`wrap_200`/`wrap_off`, `wrap_80` without margin. New static test `ui/AppButtonPolicyTest.kt`; `docs/img/` screenshots pulled anew.
- **Owner verdict (2026-12-21, OnePlus 7T `f6de166c` + Samsung A03 `R7SRB06XF5K`, light + dark): accepted** — the four category buttons in the `AppButton` frame, the branch-A frame (12dp all around, `minWidth/minHeight=0dp`), the 4dp description spacings and the Advanced/preset spacings (8dp/4dp, 8dp `marginStart`) fit. Final report 7919907126, `owner-verdict` label removed, issue closed with this commit.

## #223 — import/export plaintext config (2026-11-28, implemented; owner device check passed 2026-12-17, closed)

- **Commit `b6f5872`:** Settings → Advanced gains a "Config backup / migration" section
  with two actions. **Export:** warning dialog (API keys in plaintext) → SAF
  `ACTION_CREATE_DOCUMENT`, suggested name `PLAINTEXT-KEYS-DELETE-AFTER-USE-polished-config.json`.
  **Import:** SAF `ACTION_OPEN_DOCUMENT` → validate → explicit replace-all confirmation
  → apply → `SettingsDraft.clear()` + screen reload.
- **`config/ConfigTransfer.kt` (new):** versioned (v1) JSON, type-tagged dump of the
  three config prefs files (`polished_recognition_settings`, `_secrets`, `_prompts`),
  plaintext tokens included; import validates + decodes EVERYTHING before touching a
  file (atomic on malformed input) and uses `commit()` (not `apply()`) for crash safety.
- **Excluded as device-learned data** (documented in code): `known_apps`,
  `opencode_session_id`, `stt_profiles`/`stt_profiles_version`. Model-list caches ARE
  included (imported provider validation works immediately). The `stt_profiles`
  learned-measurement keys are still wiped by a replace-all import (they re-learn).
- **Supporting changes:** `SettingsStore.SETTINGS_PREFS_NAME` and `PromptStore.PREFS_NAME`
  made public (needed by ConfigTransfer); strings + two count plurals
  (`config_exported_settings`/`config_imported_settings`); classic
  `startActivityForResult` (no androidx in this app); `reloadFromStore()` extracted
  from `AdvancedActivity.onCreate`.
- **Verification:** tests 1245 → 1255 forced full-suite (`ConfigTransferTest` 7 new,
  `AdvancedActivityTest` +3), `:app:lintRelease` pass (warningsAsErrors),
  `installRelease` on BOTH devices 2026-11-28 (Pixel 10a `68251JEA307489`, A03 `R7SRB06XF5K`).
- **Owner check (passed 2026-12-17):** the alpha channel was the verification vehicle
  (#234) — the feature rode in v1.6.0 (10600) on Play Alpha + F-Droid (2026-12-03);
  the owner's device check on the alpha build passed and the issue was closed on his
  instruction („das kann man einfach zumachen"), reopenable.

## #219 — `cross_app_keep` (2026-11-28, implemented)

- **The checkbox:** Boolean "Keep dictations discarded by an app switch in the
  Workbench", key `cross_app_keep`, default ON, in `AdvancedActivity` (the Advanced/
  debugging section), draft/apply like `imeLivePreview`.
- **The app-label resolver:** `SettingsStore.appDisplayName(pkg, fallback)` —
  known-apps label (#100) → PackageManager label → package name; a `null` package
  (unreadable pre-#192 snapshot) returns the fallback `ime_leftover_unknown_app`.
  Pure read (#200): the in-memory cache answers, nothing is persisted.
- Details on behaviour: [decisions/session-lifecycle.md](../decisions/session-lifecycle.md)
  + [state/session-lifecycle.md](session-lifecycle.md) (#219).

## #214 addendum — token vault per provider URL (2026-11-26, implemented; owner device check passed 2026-12-13, closed)

- **Owner's practice problem:** he switches provider URLs constantly (presets, experiments); the
  #101 model keeps ONE token per provider TYPE (`stt_token`/`llm_token`), so every URL change
  applied the PREVIOUS provider's token under the new URL — retyping each time.
- **Vault (`59ee546`):** one shared JSON map `canonicalUrl → token` inside
  `polished_recognition_secrets.xml` (STT + LLM types together — same endpoint = same credential).
  The #101 backup exclusions already cover that FILE, so no vault entry can reach the Google cloud
  backup or device transfer; `BackupRulesTest` needed no change.
- **Canonical key:** `SettingsStore.canonicalProviderUrl` — trim, scheme+host lowercased, trailing
  slashes stripped; the PATH stays verbatim (self-hosted endpoints can be case-sensitive).
  `…/v1` ≡ `…/v1/`.
- **Resolution order:** the per-type active token (last applied) still wins at request time — an
  older vault entry never overrides what was actually applied; the vault is the switch memory.
  Every apply files its token under its URL (cap 20, oldest dropped). Deliberately clearing a
  token drops the vault entry unless the OTHER type still points at the same endpoint. Pre-#214
  installs seed the vault from the token in effect on the first read.
- **UI rule (owner's explicit correction — the "untouched field" guard was over-cautious):** an
  UNVALIDATED token fiddled into the field is worthless. A URL change (focus loss or preset
  selection) ALWAYS refills the token field from the vault for the new endpoint — or empties it;
  the emptied case drafts `""` so the apply cannot fall back to the previous provider's token (the
  original leak). No validated-flag bookkeeping in the draft — the vault-write rides the normal
  apply path.
- **Tests:** +11 (`SettingsStoreSecretsTest` +6: canonicalization, per-URL round trip, vault in the
  secrets file only, legacy seeding, shared-endpoint clear; `ProvidersActivityTest` +2: refill on
  focus loss incl. trailing-slash return, preset refill). 843 `:app` tests forced green, lint 0,
  release on BOTH devices. Owner check: preset away and back — the token returns without retyping.

## #214 — editing a field clears its own stale error (2026-11-26, shipped)

- **Device finding (owner, while testing #153):** a correctly entered token still wore the red
  error ball; only leaving and re-entering Settings removed it.
- **Root cause:** commit `75fd935` (May 2026, „fix: clear token error on text change (#5)") had
  TextWatchers clear the token fields' errors on every text change. The #212 move consolidated
  all six watchers into `draftWatcher` — whose KDoc still claimed „clears the field error … (the
  #45 contract)" — but the body only wrote the draft. Android never auto-clears `setError`, so a
  stale failure message stuck while the user corrected the field; only the success paths
  (`error = null` after a successful fetch/test) or a screen rebuild removed it.
- **Fix (`0bef6f0`):** `draftWatcher(field, write)` clears `field.error = null` on every
  non-silenced text change BEFORE writing the draft — all six fields (2× token, 2× URL, 2×
  model dropdown) obey the documented contract again. Silenced programmatic loads (`loadFields`,
  fetch auto-fill) touch neither draft nor error. The model-dropdown errors are re-set by
  `validateModelField` on focus loss when still invalid.
- **Tests:** `ProvidersActivityTest` +3 — editing the token clears its stale error, OTHER fields'
  errors survive a sibling's edit, the silenced load clears nothing. Suite + lint green; release
  installed on BOTH devices; #214 closed the same day.

## #153 — reasoning-effort spinner, only when the provider speaks (2026-11-26, implemented; owner device check passed 2026-12-13, closed)

- **Shape:** the LLM section of `ProvidersActivity` gains ONE conditional row behind the model dropdown
  (`llm_reasoning_effort`, `AutoCompleteTextView`, `inputType=none` + tap-to-open like the provider
  dropdowns, GONE by default). It exists **only** when the selected model's fetched capability list
  advertises effort levels (`capabilities.reasoning.effort` — observed verbatim on the opencode-go
  endpoint); a provider without the extension leaves the surface exactly as it was. No synthetic
  "default" entry, no app-side vocabulary: the spinner starts UNSELECTED and nothing is sent until
  the user picks — the provider's own default stays intact. Owner's explicit wish ("Default (nichts
  senden)" was rejected).
- **Wire:** `ModelEntry.capabilities.reasoning { supported, effort }` (nullable, additive, Gson
  tolerates the standard `/models` body); `ChatRequest.reasoningEffort`
  (`@SerializedName("reasoning_effort")`) — `null` serializes to NO member. All three LLM build
  sites pass the config's value through (`finishTranscription`, `polish`, the Providers token test).
  `LlmProviderConfig.reasoningEffort: String? = null` persists in the provider JSON.
- **Cache:** `CachedModels` gains `reasoningEfforts: Map<String, List<String>>?` (nullable — a
  pre-#153 cache JSON has no member and Gson bypasses Kotlin defaults, readers normalize via
  `orEmpty()`); `SettingsStore.setLlmModels(baseUrl, models, reasoningEfforts = emptyMap())` +
  `getLlmReasoningEfforts(baseUrl)` with the SAME TTL/prune behavior as `getLlmModels`.
- **Draft/apply:** `SettingsDraft.llmReasoningEffort` (in `isEmpty` + `clear()`); a pending level
  ALONE makes the draft non-empty (the provider entry is rewritten). `SettingsValidation.apply`
  normalizes defensively: the effort survives only when the configured model's cached list still
  advertises it — a stale value becomes `null` (nothing sent). No new check name.
- **Invariants (UI-enforced, `updateReasoningRow()`):** no levels → row GONE + pending choice
  dropped; model edit re-evaluates (`draftWatcher` on `llm_model`); URL/provider change reloads
  (`reloadModelDropdown` for the LLM dropdown); fetch success always re-evaluates (the model text
  may be unchanged while the capability cache is not); a stored choice survives a re-render only
  while the current model lists it.
- **Tests:** `ChatRequestJsonTest` (:core, new — effort member sent/omitted, capability parse +
  capability-less body), `SettingsStoreTest` +5 (roundtrip, default null, per-URL/model map, empty
  map on capability-less cache, TTL expiry), `TranscriptionPipelineTest` +3 (request carries /
  omits the effort, polish carries it), `ProvidersActivityTest` +4 (row hidden, exact levels +
  unselected, draft-only write, model switch clears), `SettingsValidationTest` +3 (isEmpty, persist,
  stale normalize). Full suite + `lintDebug` green (forced). Release installed on BOTH devices.
- **Preset wave (`0b03719`):** two LLM presets in `provider_presets.json` — **"OpenCode"**
  (`https://opencode.ai/inference/openai/v1/`, the Console pay-as-you-go endpoint) and
  **"OpenCode Go"** (`https://opencode.ai/inference/go/openai/v1/`), both `default_model
  glm-5.3-flash` (the owner's own agent model, 0-day retention). Researched 2026-11-26: the level
  vocabulary is per model across the whole catalog; OpenCode's own config syntax `opencode-go/
  glm-5.3-flash#high` confirms the `#variant` IS the reasoning effort. `ProviderPresetLoaderTest`
  pins both base URLs.
- **Session-header wave (`d39a853`) — OWNER DEVICE FINDING, docs drift corrected:** the Go
  endpoint answered **HTTP 400** "Request is missing x-opencode-session and cannot be routed
  efficiently" on the first Fetch Models with a real key — the web docs' "no longer necessary"
  note covers ANOTHER client's native header, not this one. Fix: `OpenCodeSessionInterceptor`
  (app `api/`) adds the stable per-install `x-opencode-session` UUID
  (`SettingsStore.opencodeSessionId`, created once, persisted) **exclusively to Go-URLs**
  (owner requirement: host `opencode.ai` AND path prefix `/inference/go/`) — the Console
  endpoint, other opencode.ai paths, every foreign host and the whole STT path stay
  byte-identical. Only `getChatApi` uses the derived `chatOkHttpClient`.
  `OpenCodeSessionInterceptorTest` pins: Go URL carries the header, Console URL on the same
  host does NOT, foreign host untouched, stale header overwritten. Suite + lint green;
  release installed on BOTH devices.
- **Owner check:** open a Provider setup whose LLM endpoint is opencode-go → Fetch Models → pick a
  reasoning model (e.g. `glm-5.3`): the spinner must appear with exactly `low / high / max`, stay
  empty until touched, and the polish must still work; the STT section must be unchanged. Preset
  path: pick the "OpenCode Go" preset → URL + default model land in the fields → Fetch Models —
  **which must now succeed past the HTTP 400.**


## #212 — Settings becomes an overview with four category screens (2026-11-26, CLOSED — owner verdict passed on the device)

- **Shape:** `SettingsActivity` is the OVERVIEW — target-language spinner (+ long-press
  add/edit + `manage_custom_languages` dialog, unchanged and WRITE-THROUGH, the IME
  spinner shares the field) on top, then four category buttons in the owner-agreed order
  (1 Providers & Tokens, 2 Manage Prompts, 3 Output Control, 4 Advanced / Debugging),
  `set_recognition_service` + About at the bottom, **no Save buttons anywhere**.
- **New screens** (plain activities, `Theme.PolishedRecognition.Plain`, `exported="false"`):
  `ui/ProvidersActivity.kt` (STT + LLM provider config incl. model selection, presets,
  validate/fetch/test, eye toggles — live behaviors verbatim), `ui/PromptsActivity.kt`
  (system prompt + target-language clause, resets stay immediate and clear their draft
  entry), `ui/OutputControlActivity.kt` (wrap width + presets + per-app section),
  `ui/AdvancedActivity.kt` (slice/search auto+lock, FIFO, OGG compression, live-preview
  kill switch, evidence-retention slider). Layouts `activity_{providers,prompts,
  output_control,advanced}.xml`; the old sections moved verbatim with the same view ids.
- **Save model:** `ui/SettingsDraft.kt` (process-wide singleton, pending edits only,
  unset = stored value) + `ui/SettingsValidation.kt` (the old `saveAndClose()` checks
  extracted verbatim — same 9 check names, same order — plus `apply()`). Sub-screen Back
  writes ONLY the draft (no toast, no prefs). Back on the overview = leaving Settings:
  validate → success applies the draft, toast "Settings saved", finish; failure toasts
  the first failed check (`settings-save-aborted` log line per failed check), finishes
  anyway, and the failing entries keep their stored value while everything else applies.
- **Back mechanics:** both platform paths route into `SettingsActivity.handleBackExit()`
  (API ≥ 33 `OnBackInvokedDispatcher` callback + classic `onBackPressed()` override,
  `backExitHandled` guard makes double delivery a no-op; the manifest does NOT set
  `enableOnBackInvokedCallback`, so the classic path is the live one — inline
  `@Suppress("GestureBackNavigation")` with the reason documented).
- **Draft edge cases (deliberate, tested):** empty draft → "Settings saved" WITHOUT
  validation (backing out of untouched Settings must not abort on an unconfigured
  provider); `apply()` writes a provider entry only when the draft holds a pending
  provider change (an empty draft never materialises an empty config over `null`);
  unchecking slice/search auto keeps the resolved value in the draft so back-exit
  validates the displayed value, not an empty manual field; per-app width raw edits
  survive sub-screen hops (`pendingAppWrap` redisplayed).
- **#215 addendum (2026-12-20) — model names + normalised URL:** at most **seven**
  checks can still block the save (the in-list checks for STT/LLM are no longer aborts;
  `nonBlockingModelHints` returns `stt-model-not-in-list`/`llm-model-not-in-list` as a
  hint). `handleBackExit` has a third exit: blocking errors (`settings_save_blocked`,
  priority) → hint toast `model_not_in_fetched_list_saved` (save is still applied
  anyway) → "Settings saved"; an empty draft still shows "Settings saved". `apply`
  persists the `baseUrl` normalised via `SettingsStore.normalizeBaseUrl`;
  `SavedTokenGuard.attempts` ties the provider write only to `_EMPTY` now.
- **Polish wave after the first device verdicts (4 commits, all owner-approved):**
  `3c24afc` — H1 screen title "Polished Recognition Settings" + the language-section
  heading became **LLM Control** (the reused `processing_section` string said
  "Output Control" since before #212; the string was retired, the Output Control
  button/screen keeps its name — different content); `5f63b29` — 13 × 1dp
  `@style/SettingsDivider` (16dp breathing room) between configuration items across all
  five screens; `81992d2` — the About row swapped (title left, Help chip right, weighted
  `Space` = space-between); `96cc343` — the contrast EXCHANGE the owner asked for:
  dividers lead in `@color/text_secondary` (light 7.8:1 / night 9.4:1), while
  `colorControlNormal` → `@color/control_quiet` (~20 % opacity light `#33000000` /
  night `#33FFFFFF`) steps ALL unselected control lines (EditText + spinner underlines)
  back app-wide. The focused line keeps `colorControlActivated` (accent).
- **Tests:** 805 `:app` (was 771) — new `SettingsValidationTest` (check-name contract ×
  9, draft-isEmpty, apply-skips-invalid, token/secret separation), per-screen Robolectric
  tests (`ProvidersActivityTest` 5, `PromptsActivityTest` 4, `OutputControlActivityTest`
  6, `AdvancedActivityTest` 5), `SettingsActivityTest` rewritten for the overview (7);
  `ModelFilterAdapter` extracted (`ui/ModelFilterAdapter.kt`); the four screens joined
  `ui/contrast/ContrastMatrix.kt` (all four passed light/night). `SettingsStore` keys,
  IME and Workbench untouched; no migration.
- **Owner verdicts (2026-11-26):** overview + heading + dividers „sehr gut eingebaut";
  About swap + quiet underlines „passst". Known and accepted: `colorControlNormal` is
  app-wide — Workbench EditText underlines and empty checkbox outlines are quieter too.
  The final state (`96cc343`) is installed on the OnePlus (`f6de166c`); the Samsung
  A032F dropped off `adb` before the last push and gets it at the next `installRelease`.
  #156 note: the settings screenshots are stale across the whole surface now.
