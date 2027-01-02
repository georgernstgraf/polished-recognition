# Persistence Log

## 2027-01-02 — #374 IMPLEMENTED, reviewed, release installed (owner device check pending)

- Pipeline bookkeeping (orchestrator): triage plan adopted from the marker comment (label `open questions` → answered owner round: F2 bottom placement, F4 #373 unchanged, ride-on); plan comment updated in place (REST id 8297528448; the GraphQL node id `IC_…` 404s on the PATCH — the numeric database id is required); label flipped to `ready to ride on`. Plan review APPROVED round 2/5 (round 1: B1 `:app:test` rejects `--tests` → filtered runs via `:app:testDebugUnitTest` per `pitfalls/testing.md`, B2 per-test `Toasts.cancelAll()` queue isolation + re-pinned `shownToastCount()==0` guards). Code review APPROVED round 2/5 (round 1: B1 vacuous `ToastHostTest` insets/detach cases, B2 untested N5 cap arithmetic, B3 wrong report counts — fix `f415aad4`; corrected: 46 changed test files, 45 with `Toasts.cancelAll()`).
- Worker commits: `f32cf373` (toast bubbles + hosts + tests), `e5fa132b` (docs/knowledge), `f415aad4` (review fixes). Verification: forced filtered `:app:testDebugUnitTest --tests "*Toast*" --tests "*Ime*"` green, full forced `./gradlew test lintDebug` green (2393 tests), `assembleRelease` warning-free, four docs gates green, pre-push active.
- Orchestrator post-flight: forced filtered aggregate green against pushed `f415aad4` (34/34 executed); `ANDROID_SERIAL=d890cc9e ./gradlew installRelease` → "Installed on 1 device." (SM-G900F klte, Android 10, minSdk floor — only attached known serial); `owner-verdict` label + tester checklist comment on the ticket; pipeline state `closing`, archive waits for the owner device check (per plan §8).
- Docs: [HANDOFF.md](HANDOFF.md) and [STATE.md](STATE.md) #374 entries → review results + install + closing position; the [FEATURES.md](../FEATURES.md) sentence drops its "owner device check pending" clause at the closing commit (N4); frontmatter bumps.

## 2027-01-01 — #343 CLOSED (owner device check passed; loopback-server knowledge recovered)

- Owner verdict on the Pixel 10a `68251JEA307489`: all four tester-checklist checkpoints passed — public provider + airplane mode ⇒ immediate `OFFLINE` with zero uploads (VPN on and off), loopback `http://127.0.0.1:8178/v1/` with VPN + airplane delivers as usual (#337 unchanged), airplane off ⇒ online as before with automatic healing of the offline-saved dictations. `owner-verdict` removed, issue closed, pipeline state archived.
- Device knowledge recovered ([pitfalls/device-lab.md](pitfalls/device-lab.md), 2027-01-01 entry): the loopback STT server is a Termux whisper.cpp build (`~/whisper.cpp`, model `ggml-base-q5_1`), nothing auto-starts it (the boot script starts sshd only), it was down after a reboot, and adb cannot reach into Termux (RUN_COMMAND permission refused for the shell, protected BOOT_COMPLETED, user build) — restart/control by typing into the Termux session (`input text` with `%s` spaces + `input keyevent 66`, Ctrl+C via `input keycombination 113 31`), verify via `adb forward` + curl (404 on `/v1/models` = expected stock answer).
- Owner observation diagnosed mid-check: the Providers "Test STT" button (#357) is disabled while a voice session is active (gate needs `IDLE`) with NO feedback for that case — the hint covers missing fields only; "Validate & Fetch Models" has no such gate, hence felt alive next to the dead one. UX-gap candidate against #357, NOT filed (owner approval pending; recorded in the close notes `/tmp/opencode-georg/close-notes-343.txt`).
- Docs: [state/session-lifecycle.md](state/session-lifecycle.md) "#343" heading + close bullet, [HANDOFF.md](HANDOFF.md) and [STATE.md](STATE.md) #343 entries → CLOSED, [pitfalls/device-lab.md](pitfalls/device-lab.md) new Termux entry (device-lab counter 31→32, pitfalls total 324→325), [FEATURES.md](../FEATURES.md) #343 sentence, frontmatter bumps.

## 2027-01-01 — #371 CLOSED (owner device check passed)

- Owner confirmed the preview-only seam markers work ("funktioniert!") on Pixel 10a `68251JEA307489` and OnePlus 7T `f6de166c`; fresh in-place `installRelease` of the pushed HEAD `349df3a` on both devices right before the check.
- Pipeline bookkeeping: plan review approved in round 2 (round 1: 2 blocking — ime-field theme/#205 guard, REQUIRED device-install step — both fixed); code review approved in round 2 (round 1 blocking: unpinned `!inGap` gap-guard → pinned by `349df3a` with a mutation check; N1–N3 folded). Labels `owner-verdict` + `ready to ride on` removed, issue closed, pipeline state archived.
- Small open thread (non-blocking): glyph rendering on the klte (Android 10) — device was not attached during install; check on the next install.

## 2026-12-31 — #371 IMPLEMENTED and verified (worker; preview-only seam markers)

- **Code:** `:core` `FragmentTranscriber` defaulted display-only `seamMarker` hook + guarded `seamMarkerAt(index)` (#205 rule), `displayJoin()` markers only between consecutive successful fragments (empty-successful N1, no gap marker, `pendingMarkerCount`/`Drained`/`snapshot` unchanged); `:app` `pipeline/SeamMarkerPolicy` (pure: `⌁`/`⟿`/`⁀`, precedence forced over stitched, glyph + 0-based index of the following fragment); `VoiceSessionController.buildTranscriber()` wires the hook only with `settings.seamMarkers`; `SettingsStore.seamMarkers` (`debug_seam_markers`, default false, pure getter); `SettingsDraft`/`SettingsValidation`; `DebuggingActivity` `CheckBox` `debugging_seam_markers` + hint under the retention block (draft only); `activity_debugging.xml`, `strings.xml` (three-case hint, `settings_category_debugging_desc` extended). `PolishedVoiceInputIME`/`EditorPort`/`WorkbenchActivity`/`PolishedRecognitionService` untouched; committed text byte-identical on/off.
- **Tests:** `FragmentTranscriberTest` +6, `SeamMarkerPolicyTest` 4, `VoiceSessionControllerTest` +1, `ImeTranscriptTest` +1, `SettingsStoreTest` +2, `SettingsValidationTest` +3, `DebuggingActivityTest` +2; targeted forced classes green; full forced `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` green (50 tasks executed; 2316 tests: `:core` 513, `:app` 1605 with 12 skipped, `:analyzer` 198; 0 failures; lint "No issues found."), `./gradlew assembleRelease --rerun-tasks --no-build-cache --no-configuration-cache` warning-free (47 tasks executed), four doc gates green (ui-mockup 97 data-ids in 4 files, 0 errors).
- **Docs:** `docs/design/ui/debugging.html` (data-id `debugging_seam_markers`/`debugging_seam_markers_hint`, lede, category desc), `docs/design/ui/index.html`, `docs/design/ui/README.md`, `docs/help.html` (Debugging paragraph, three-case bullet, corrected closing hint), `docs/FEATURES.md` sentence; `ARCHITECTURE.md` observed-drift fix (stale #205 `LivePreview`/composing section replaced by the display-join/transcript state).
- **Knowledge:** [state/ime-field.md](state/ime-field.md) "#371", [state/settings.md](state/settings.md) "#371", [decisions/ime-field.md](decisions/ime-field.md) + [decisions/foundations.md](decisions/foundations.md) entries, `DECISIONS.md` router + newest line, `decisions/index.md` counters (29→30, 59→60), `state/index.md` counters (30→31, 17→18), `docs/ai/index.md` counters (decisions 321→323, state 177→179), [pitfalls/ime-field.md](pitfalls/ime-field.md) #205 guard extended to the seam hook, `HANDOFF.md`, `STATE.md`, this log.
- **Device install:** after each push `adb devices` + `installRelease` on every attached known serial (Pixel 10a `68251JEA307489`, OnePlus 7T `f6de166c`); A03/klte not attached.
- **Open:** owner device check (preview markers on/off, byte-identical committed text, glyph rendering on klte and Pixel 10a); no version bump, no release, issue left open for the orchestrator.

## 2026-12-30 — #372 CLOSED (ticket status axis applied to the open tickets)

- **Action:** one repository-wide `issue-status.py sync` (opencode-helpers#184) over the ten open tickets, dry run first — #129, #343, #345 and #356 moved to `In review` (implemented, `owner-verdict`), #130 (epic, `open questions`) to `Backlog`; the unlabelled tickets and #372 stayed where they were. Read back twice (script `show`, raw REST): `10 open, 0 would move`.
- **Convention:** [CONVENTIONS.md](CONVENTIONS.md) "Owner Workflow" — the status is the second axis next to the labels; the issue skills maintain it, nobody sets it by hand.
- **From now on:** GitHub's own close sets the status (`gh issue close` → `Done`), a reopen resets to `Backlog`, and the daily triage guard catches drift once it runs the pulled opencode-helpers guard.

## 2026-12-30 — #356 ORCHESTRATION CLOSE-OUT (S1–S6 done; epic OPEN with `owner-verdict`, awaits owner wiring)

- **Code:** review fix-up `f858d45` — truthful `Args` KDoc in `Main.kt` (unknown flags are accepted silently everywhere except `qrecompute`; the removed claim came from the interleaved #129 KDoc rewrite) and the dead `== "not checked (http 401)"` branch dropped from `DriftDiff.isCredentialFailureCell` (superseded by the `startsWith` check; behaviour-identical, forced `:analyzer:test` green, pre-push suite green).
- **Issues:** sub-issues #363–#368 created and linked under the epic via the Sub-Issues API, all six CLOSED (S1 drift+engine, S2 group+catalog+null-key parity fix, S5 generators with byte-identical re-pins, S3 matrix, S4 limits, S6 self-test + Python retirement); #356 label `open questions`→`in progress`→`owner-verdict`; aggregate two-axis review comment (spec-conformant; non-blocking refactor notes) + owner wiring checklist posted on the epic.
- **Docs:** [STATE.md](STATE.md) status paragraph + `#356` pending line corrected (epic open with `owner-verdict`, owner actions named); [HANDOFF.md](HANDOFF.md) new dated entry for the #356 orchestration close-out and the parked/open-questions phrase in the #345 run history updated.

## 2026-12-30 — #129 FINAL (implemented, verified; issue OPEN with `owner-verdict` device check)

- **Code:** `analyzer/.../bundle/QRecomputeCommand.kt` (`qrecompute`: window anchor over the #124 geometry, named tolerances — WAV exact, OGG M/max/X ≤ 15 %, min ≤ 50 %, Q ≤ 25 % + 1.0 — pre-filter slack = named M tolerance + 10 % one-frame margin after review B2, per-seam deviations, k=0.65/0.75 sweep, cut-offset delta and forced switches, the k-consistent `qualityMin` bracket with Q̂ fallback, own flag validation, `results/<run-id>/qrecompute.json`); `ReconstructCommand.reconstructBundle` measures the composed-OGG head by correlation against the tail of the previously aligned piece with a validated peak (tail-aware length fallback `decoded − span − bare tail padding`, review B1) and normalizes codec pieces to their boundary span (tail padding trimmed, ≤ 10 ms Opus link end-trim restored); `Main` dispatch/usage; `CompareCommand` reads `RunCommand.Knobs.production().asMap()`; `FragmentPreparer.DEFAULT_AXIS_K = 0.75`, `DEFAULT_QUALITY_MIN = 20.0` (+ KDoc final); `VoiceSessionController`/`ScanCommand`/`RunCommand` KDoc.
- **Tests:** `QRecomputeCommandTest` 8 new (WAV exact anchor, OGG within tolerance, OGG M 10–15 % off accepted, OGG beyond tolerance unanchored with recorded Q kept, bracket highest-damaged + coverage-over-cost, band r_max excludes forced + Q≥1 fallback, narrow band at 20 seams, unknown flag rejection); `ReconstructCommandTest` composed-OGG head unit test with a 15-ms tail plus the tailed composed-OGG regression asserting alignment within 2 ms. Full forced `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` + four doc gates green in the pre-push hook.
- **Measurement (local, `opo-2026-11`, run `qrecompute-20261230b` after the B1/B2 fixes):** 537 measured seams, 380/381 sessions reconstructed, 363 anchored (186 WAV exact with 0.0 deviation, 177 OGG in tolerance; OGG devM max 14.9 %), 172 unanchored (127 OGG, 45 WAV), 2 no-audio; 118 of 363 anchored seams move their cut offset under k=0.75 (median −10 ms, range −4010…+3260 ms); damaged seams at k=0.75: 13.13 / 9.79 / 10.05 (anchored), Q̂ 12.45 (band Q ≥ 1 n=363, r_max 2.06 set by `20261016-0836-fee73c14:1`), 13.58 (band [Q/2; 2·Q] n=20, r_max 1.41 set by `20261102-1300-4459448f:1`), 15.59 (band Q ≥ 1); lower bound 15.59 → chosen `qualityMin = 20.0`; cost bound 7.51; stitch share (recorded Q lower bound) 10→3.9 %, 20→9.5 %, 40→14.5 %, 80→26.8 %, 160→61.5 %.
- **Docs/issues:** English proposal comment + tester checklist on #129, `owner-verdict` label (issue stays OPEN); `bist-01` follow-up issue created (owner-gated, not a sub-issue of #130); `analyzer/README.md` (`qrecompute`, reconstruct head note, defaults), `CONVENTIONS.md`, `ARCHITECTURE.md`, `DOMAIN.md`, `STATE.md`, `HANDOFF.md`, `decisions/audio-pipeline.md`, `state/audio-pipeline.md`, `docs/IDEAS.md` (idea 1 ticked).
- **No change:** version/tag/release, `docs/FEATURES.md`, UI/screenshots, `HISTORY.md`, `corpora/` (git-ignored).
- **Next:** the non-blocking owner device check on #129; close epic #130 right after #129 closes (referencing comment).

## 2026-12-30 — #362 CLOSED (closing): file-explorer button shipped after the positive 7T probe

- **Probe (13:42–13:48 CET, adb on elite, orchestrator):** the #360 decision-7 build rule fired — on the OnePlus 7T the VIEW intent `content://com.android.externalstorage.documents/document/primary%3AAndroid%2Fdata%2Fcom.georgernstgraf.polishedrecognition%2Ffiles%2Faudio` + `vnd.android.document/directory` opens the app's real `audio` folder, lists session folders, opens one and shows `session.json` content (Google's Files app, `com.google.android.documentsui/com.android.documentsui.files.FilesActivity`); the Pixel 10a (GrapheneOS) opened "Downloads" instead — measured destination, cause an assumption (its `com.android.documentsui/.files.FilesActivity`); A03 not attached. 11 local PNGs under `/tmp/opencode-georg/issue-362-probe/`, no log file, nothing attached publicly.
- **Plan review 2/5 approved:** round 1 blocking B1 (package visibility: without a `<queries>` intent entry `resolveActivity` is null after a restart — the button would have been invisible exactly on the positive reference phone; measured via `run-as` control) and B2 (measured/assumption separation); fixed with Step 0 manifest entry + `SessionFilesQueryTest` SAX pin, measured/probe-target wording everywhere.
- **Code review 2/5 approved:** round 1 blocking B1 (stale #360-P2 layout header comment) fixed in `f6563b4` with three non-blocking hardenings (SAX manifest pin instead of regex, pure `buildSessionFilesIntent` with null-path tests, `openFailed` persistence over retention flips).
- **Commits:** `5d77e68` (button + `<queries>` + tests), `8791efc` (docs + knowledge), `f6563b4` (review fixes) + this closing knowledge commit. Verification: worker full forced suite 2097 tests / 0 failures / lint "No issues found."; orchestrator post-flight forced filtered aggregate (SessionFilesQueryTest + DebuggingActivityTest + AppButtonPolicyTest) green in 1 m, 34 tasks executed; release installed on Pixel (`14:57:45`, `15:16:32`) and 7T (`14:57:55`, `15:16:36`), A03 not attached.
- **Update:** [HANDOFF.md](HANDOFF.md) (#362 → CLOSED/closing + owner-verdict), [STATE.md](STATE.md) (same), [pitfalls/testing.md](pitfalls/testing.md) (addendum: the two guard-`AssertionError` lines can appear inside green runs — check the build result, not the stderr noise), [log.md](log.md) (this entry) — frontmatter bumped.
- **No change:** index counters, [HISTORY.md](HISTORY.md).

## 2026-12-30 — #362 Debugging file explorer button (implemented, verified; closing step is the orchestrator's)

- **Code:** manifest `<queries>` gains the VIEW / `vnd.android.document/directory` `<intent>` (API 30+ package visibility, measured on the 7T; pinned by the new `SessionFilesQueryTest`), string `debugging_open_session_files` ("Open session files in a file manager"), `AppButton` `debugging_open_session_files` before the path fallback in the explorer slot, `DebuggingActivity` slot states mutually exclusive (retention off → hint; on + resolves → button; on + unresolvable or `openFailed` → path text), `sessionFilesIntent()` (DocumentsUI directory URI for `files/audio`, `null` on the `filesDir` fallback, no grant flags, no package pin), `directoryResolvable()` behind `testDirectoryResolvable`, click catching only `ActivityNotFoundException` (`Log.w(TAG, …)`, `openFailed` for the visit), companion `TAG`. `AppButtonPolicyTest` counts 25/22 → 26/23.
- **Tests:** `DebuggingActivityTest` 34 → 40 (existing slot tests pin the seam `{ false }`; order/ids pin button before path, P2 absence pin removed; resolving → button, unresolvable → path, click starts the intent without grant flags, launch failure → path via `shadowOf(app).checkActivities(true)`, retention off → hint and back, resolving-seam nothing-written), `SessionFilesQueryTest` 2.
- **Docs:** `docs/design/ui/debugging.html` (button `data-id`, path `data-id` removed from the mockup, note/lede with the probed result), `docs/design/ui/index.html`, `docs/design/ui/README.md`, `docs/help.html` (retention bullet, Debugging paragraph, closing hint), `docs/FEATURES.md` (#362 sentence top, #360 sentence reduced in place, #348 untouched).
- **Verification:** targeted forced classes green; full forced `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` green (50 tasks executed; **2097 tests, 0 failures, 0 errors, 12 skipped** — `:core` 485, `:app` 1555, `:analyzer` 57 — lint "No issues found."); `./gradlew assembleRelease --rerun-tasks --no-build-cache --no-configuration-cache` warning-free (47 tasks executed, 0 `w:` lines); four docs gates green (ui-mockup 95 data-ids in 4 files, 0 errors). Devices installed after push (see report).
- **Update:** [HANDOFF.md](HANDOFF.md), [STATE.md](STATE.md), [state/settings.md](state/settings.md) ("#362"), [decisions/foundations.md](decisions/foundations.md) (2026-12-30 #362, supersedes the #360 Android-11+ clause), [DECISIONS.md](DECISIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [pitfalls/device-lab.md](pitfalls/device-lab.md), [pitfalls/workbench.md](pitfalls/workbench.md), [pitfalls/testing.md](pitfalls/testing.md), counters (`decisions/index.md`, `state/index.md`, `pitfalls/index.md`, [index.md](index.md)), [log.md](log.md) (this entry).
- **No change:** version/tag/release, screenshots/`docs/img/`, [HISTORY.md](HISTORY.md), epic #345.

## 2026-12-30 — #361 CLOSED (closing; trivial bypass): rotation-depth sweep at logger creation

- **Trivial bypass:** the planner classified the ticket `trivial` (one production file + one test class, one verification cycle), so the pipeline ended in favor of a direct in-session change under `issue-workflow` — no plan comment, no delegated worker/reviewer. The two planner questions were settled from the issue text itself (no owner round): Q1 generic sweep without a stream allowlist (the non-goal covers the within-depth files of retired streams), Q2 numeric suffix parsing (leading zeros numeric, overflow ⇒ above depth, empty prefix/uppercase stay). Recorded in [decisions/foundations.md](decisions/foundations.md) (2026-12-30 #361).
- **Code (`67ae36d`):** `RotatingJsonLogger.sweepOrphanRotationFiles()` in the `init` block — deletes every `<stream>_<i>.json` with index > depth, best-effort, never throws; rotation, depth and record format unchanged. `RotatingJsonLoggerTest` 7 → 13 (depth-32 acceptance mirror, small-depth sweep, retired stream, other-shape guard, numeric/overflow parsing, rotation after the sweep).
- **Verification:** forced `RotatingJsonLoggerTest` green; full suite + lint + docs gates green in the pre-push hook, counted from the result XMLs: 2089 tests, 0 failures, 0 errors, 12 skipped (`:core` 485, `:app` 1547, `:analyzer` 57), lint "No issues found."; release installed on 7T (`13:00:53`) and Pixel 10a (`13:00:43`), A03 not attached; takes effect at the next app start. No version bump, no release.
- **Update:** [HANDOFF.md](HANDOFF.md) (#361 closing entry), [STATE.md](STATE.md) (#361 line), [decisions/foundations.md](decisions/foundations.md) (#361 entry), [ARCHITECTURE.md](ARCHITECTURE.md) (`:core` pipeline list annotated), [log.md](log.md) (this entry) — frontmatter bumped.
- **No change:** public docs, screenshots, index counters, [HISTORY.md](HISTORY.md).

## 2026-12-30 — #360 CLOSED (closing): code review approved in round 3, post-flight green on the pushed state, knowledge totals corrected

- **Review rounds (fix commits `c980efc`, `8a5456c`, `686408d`):** round 1 blocking B1 (a recycled row kept the horizontal scroll offset of its previous line — `log_line_scroller` in the holder, `scrollTo(0, 0)` on every bind, new Robolectric reuse test) and B2 (the public docs claimed a probe result that never ran — reworded to the P2 truth: the device test could not run on 2026-12-30); round 2 blocking B3 (`#362` had been written into the visible text of `docs/help.html` and the mockup note — public-docs rule: no ticket references in user-visible docs; removed, `docs/FEATURES.md` keeps it by convention); non-blocking folded along (page-scroll hand-off documented as an unverified mechanism, dead helper removed, test strength tightened, `LogTimeline` counts only readable records, unreadable-record test added, knowledge totals and frontmatter times corrected). Round 3 approved.
- **Verification (orchestrator post-flight on the pushed `686408d`):** forced filtered aggregate (`LogTimelineTest` + `DebuggingActivityTest`, `--rerun-tasks --no-build-cache --no-configuration-cache`) green in 1 m, 36 tasks executed; full forced `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` green in 3 m 38 s, 50 tasks executed — **2083 tests, 0 failures, 0 errors, 12 skipped** (`:core` 479, `:app` 1547, `:analyzer` 57), lint "No issues found."; working tree clean, `HEAD == origin/main == 686408d`, release installed on both attached serials (7T `12:32:05`, Pixel `12:31:57`, A03 not attached).
- **Update:** [HANDOFF.md](HANDOFF.md) (#360 entry → CLOSED/closing with the review round and the final SHAs), [STATE.md](STATE.md) (#360 → CLOSED/closing, `owner-verdict`, totals 16/34), [state/settings.md](state/settings.md) (#360 section: fix round 2, unreadable-record test, formula qualified), [ARCHITECTURE.md](ARCHITECTURE.md) (`LogTimeline` row: unreadable records qualified to "among the newest 500"), [log.md](log.md) (this entry) — `generated`/`verified` bumped to this run.
- **No change:** app code, strings, layouts, public docs, index counters, [HISTORY.md](HISTORY.md).

## 2026-12-30 — #360 Debugging Logs: aggregated log lines, session-folder path (implemented, verified; P2: no explorer button)

- **Code (`bd73373`):** new pure `:core` `pipeline/LogTimeline` (json record per file with write time, rotation-free stream and compact JSON, `.log` lines with the epoch-ms token stripped, deterministic newest-first order, cap 500 + omitted count, 1 MB bounds, 20,000-character cut; never writes or creates). `PolishedRecognitionApp.logDir` is the ONE log-folder path shared with `jsonLogger` (no `mkdirs`). The Debugging screen reads it in the background on every `onCreate` (cancelled on destroy), shows the rows in a platform `ListView` (`LogLinesListView` hands the drag back to the page `ScrollView` at the list edge; `LogLinesAdapter`; `item_log_line.xml`: fixed left time+stream, horizontal monospace line). Old viewer, `EvidenceLogs` and `EvidenceLogsTest` deleted. Explorer slot under the slider: folder path text while retention is on, moved retention-off hint while off. **P2:** pre-check at 10:55 CET found no operable phone (7T and Pixel locked/dozing, A03 not attached) → probe not run, no button scope, standalone follow-up **#362**, all three phones "not tested".
- **Tests:** `LogTimelineTest` 15, `DebuggingActivityTest` 32, `EvidenceLogsTest` 11 deleted.
- **Verification:** targeted green; full forced `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` green (`2080 tests (`:core` 478, `:app` 1545 with 12 skipped, `:analyzer` 57), no failure, lint "No issues found."`), `assembleRelease` warning-free, four docs gates green; no version bump/release.
- **Update:** [HANDOFF.md](HANDOFF.md), [STATE.md](STATE.md), [state/settings.md](state/settings.md), [decisions/foundations.md](decisions/foundations.md), [DECISIONS.md](DECISIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [pitfalls/testing.md](pitfalls/testing.md), [pitfalls/device-lab.md](pitfalls/device-lab.md), counters (`decisions/index.md`, `state/index.md`, [index.md](index.md)), [docs/FEATURES.md](../FEATURES.md), `docs/help.html`, `docs/design/ui/debugging.html`, `docs/design/ui/index.html`, `docs/design/ui/README.md`.
- **No change:** version/tag/release, screenshots/`docs/img/`, [HISTORY.md](HISTORY.md).

## 2026-12-30 — #353 tester item corrected for the shipped defaults of #355 (drift fix)

- **Observation (owner question during the device check of #345, 2026-12-30):** the tester item of #353 promised "Switching response format…" on any `json`-only model. Since #355 a `json`-only model with a shipped default starts at `json`; the first request succeeds and no step runs. Every `json`-only model of the fingerprint of 2026-12-29 has a shipped default.
- **Update:** [HANDOFF.md](HANDOFF.md) (#353 entry, tester clause; `generated` and `verified`), [state/stt-providers.md](state/stt-providers.md) (#355 section, one bullet on the device-check consequence; `generated`), [log.md](log.md) (this entry).
- **Also corrected outside the repository:** the tester item in the closing comment of #353, and items 2 and 8 plus the first precondition bullet of the collected checklist comment on #345 (which now lists the ten OpenRouter models that ship with the default `json`).
- **No change:** code, tests, [STATE.md](STATE.md), [index.md](index.md), [HISTORY.md](HISTORY.md).

## 2026-12-30 — #358 Debugging panel: learned STT parameters and last test result (implemented, verified, closed)

- **Code (`e9588552`; review follow-ups `de9f3b40`, `3ddbaf0f`):** second read-only panel in the Debugging screen, between the panel for fragment size and search window and the evidence slider. It shows what the app knows about the active STT endpoint and model: the learned request shape (response format and prompt refusal, or that nothing is learned), the shipped default when the app has one for this pair (the line is omitted otherwise) and the result of the last endpoint test (#357) of exactly this pair with its local date and time to the minute — path, latency and returned fields; a failed test shows "Last test failed:" with the failure text; for another pair the panel says that there is no test result yet. The pure `ui/SttParametersReport` assembles the lines and the rendering of the provider screen is reused; the panel has no input and no reset button and writes nothing; learning and storage are unchanged.
- **Tests:** new `SttParametersReportTest` (13); `DebuggingActivityTest` 29 (checked against the test files at this write-back).
- **Verification:** code review round 1 approved; the orchestrator's forced `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` run on the pushed state `3ddbaf0f` (contains the final state of the ticket and of the whole run of #345) green — 2073 tests (`:core` 474, `:app` 1542, `:analyzer` 57), no failure, lint "No issues found."; four docs gates green at this write-back; tester checklist (two items) in the closing comment and one `docs/FEATURES.md` sentence (written by the worker); no version bump/release.
- **Epic #345, final state in the same commit:** [HANDOFF.md](HANDOFF.md) #345 entry (run complete: twelve tickets implemented, verified and closed; #356 stays parked; next step is the owner's device check; the open points for the owner as bullets; the resume instruction is gone; the code facts name the "Test STT" button of #357 and the panel of #358); [STATE.md](STATE.md) (status line; pending list with the open items of the epic — the device check of #345, the parked #356 and the follow-ups outside the run including the flaky-test issue #359); [index.md](index.md) (the totals are the sums of the per-theme counters again: decisions 307 → 308, pitfalls 307 → 321, state 171 → 172; the workers had already raised the theme counters: `decisions/foundations.md` 26, `decisions/stt-providers.md` 44, `state/settings.md` 15); [DECISIONS.md](DECISIONS.md) (router line for the #357 decision, which the worker had not added).
- **Update:** [HANDOFF.md](HANDOFF.md) (#358 entry), [STATE.md](STATE.md) (status line, pending list, `sources`, "Shipped work by area" for Settings 13 → 15), [log.md](log.md) (this entry).
- **Written earlier by the worker (`5f2b6476`, `3ddbaf0f`):** [state/settings.md](state/settings.md), [decisions/foundations.md](decisions/foundations.md), [DECISIONS.md](DECISIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [decisions/index.md](decisions/index.md), [state/index.md](state/index.md), [index.md](index.md), [FEATURES.md](../FEATURES.md), `docs/help.html`, `docs/design/ui/debugging.html`, `docs/design/ui/index.html`, `docs/design/ui/README.md`.
- **No change:** version/tag/release, screenshots/`docs/img/`, [HISTORY.md](HISTORY.md).

## 2026-12-30 — #357 Test 2: Test STT button and result in the provider settings (implemented, verified, closed)

- **Code (`e8eb0ff1`; review follow-ups `f16dbd89`, `49fa5b3a`, `262e6064`):** button "Test STT" below the validation button in the STT section of the provider settings. It is enabled only when the STT URL, token and model are entered (a hint names the missing fields) and no dictation session is active; the screen observes the session state while it is resumed, so the button reacts at once when a dictation starts or ends. The button runs the endpoint test of #354 (`SttEndpointTestOrchestrator`) off the main thread through the app helper `pipeline/EndpointTestRunner`, with the values currently entered; a progress text replaces the old result while the test runs. The result shows the status and the request path (for example `verbose_json OK`, or `verbose_json refused, json OK, remembered`; "remembered" only after a refusal), the latency, the returned fields and the transcript of the probe; on failure the classified message of the IME and the stored error text on a second line. The result is stored per endpoint and model under `stt_endpoint_test_results` before it is rendered; it survives leaving the screen, travels with config export and backup and feeds the Debugging panel of #358. The pure `ui/EndpointTestReport` words the lines. The follow-ups: runner cleanup (leftover run directories are cleared when the runner is created), an accessibility live region on the result area, test hardening, a corrected sentence in the help manual, and `ProvidersActivityTest` 36.
- **Known limit (by decision):** after a reload of the model list the learned shape of an endpoint is cleared, but the stored test result stays, including the word "remembered"; the next dictation learns the shape again.
- **Tests:** new `ui/EndpointTestReportTest` (8); `ProvidersActivityTest` 36, `SettingsStoreTest` 90, `ConfigTransferTest` 8 (checked against the test files at this write-back).
- **Verification:** code review round 2 approved (round 1 had one blocking item, a false sentence in the help manual about what a test saves); the orchestrator's forced `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` run on the pushed state `3ddbaf0f` (contains the final state of the ticket) green — 2073 tests (`:core` 474, `:app` 1542, `:analyzer` 57), no failure, lint "No issues found."; four docs gates green at this write-back; tester checklist (four items) in the closing comment and one `docs/FEATURES.md` sentence (written by the worker); no version bump/release.
- **Update:** [HANDOFF.md](HANDOFF.md) (#357 entry), [STATE.md](STATE.md) (status line, pending list, `sources`), [log.md](log.md) (this entry).
- **Written earlier by the worker (`9f167d94`, `49fa5b3a`):** [state/settings.md](state/settings.md), [decisions/stt-providers.md](decisions/stt-providers.md), [decisions/index.md](decisions/index.md), [state/index.md](state/index.md), [FEATURES.md](../FEATURES.md), `docs/help.html`, `docs/design/ui/providers.html` (new), `docs/design/ui/index.html`, `docs/design/ui/README.md`.
- **No change:** version/tag/release, screenshots/`docs/img/`, [HISTORY.md](HISTORY.md).

## 2026-12-30 — #354 Test 1: endpoint test orchestrator in `:core` (implemented, verified, closed)

- **Code (`06380657`; review follow-up `aaf77f78`):** `SttEndpointTestOrchestrator` in `:core` finds the best request shape for one endpoint and model through the app's own request path (`SttRequestRunner`; no second path): it starts at the richest shape (`verbose_json` with a prompt) with OGG, repeats a refused rung once before it counts, follows the decision logic of the ladder (`SttLadderPolicy`) and runs once more with WAV when every rung is refused. A rung counts as refused only on an HTTP 400 of the class TERMINAL; every other failure ends the test with the classified message and leaves the learned shape untouched. A success replaces the learned shape for both dimensions; the test never feeds the latency profile and writes no evidence records. The result record states per dimension (`response_format_json`, `param_prompt`, `format_ogg`) accepted, refused or not tested, plus the response fields the app can see, the latency of the successful request and the time (schema in [state/stt-providers.md](state/stt-providers.md)). `SttRequestRunner.run` gains the optional parameter `pinnedShape` (exactly that shape, no ladder step, no knowledge write). The build of `:core` packages the committed audio probe (`scripts/stt-probe/audio/`) as a resource; `SttProbeAudio` reads it through the class loader. The follow-up rejects probe files with a wrong file extension before any request and adds a test for the abort row.
- **Tests:** `SttEndpointTestOrchestratorTest` 12, `SttProbeAudioTest` 1, `SttEndpointTestProfileTest` 3, `SttRequestRunnerTest` 91, `SttLadderPolicyTest` 49 (counts checked against the test files at this write-back).
- **Verification:** code review round 1 approved; the orchestrator's forced `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` run on the pushed state `b037e37d` (contains the final state of the ticket) green — 2019 tests (`:core` 474, `:app` 1488, `:analyzer` 57), no failure, lint "No issues found."; four docs gates green at this write-back; no tester checklist and no `docs/FEATURES.md` sentence (no user-visible change; the button is #357); no version bump/release.
- **Correction at this write-back:** [ARCHITECTURE.md](ARCHITECTURE.md) and [CONVENTIONS.md](CONVENTIONS.md) (`SttRequestRunner.run`: the `onStep` parameter of #353 was still called the "last" parameter; `pinnedShape` follows it since #354); [STATE.md](STATE.md) ("Shipped work by area": `state/foundations.md` has two sections, not one).
- **Update:** [HANDOFF.md](HANDOFF.md) (#354 entry), [STATE.md](STATE.md) (status line, pending list, `sources`), [log.md](log.md) (this entry).
- **Written earlier by the worker (`b2516701`, `b037e37d`):** [state/stt-providers.md](state/stt-providers.md), [decisions/stt-providers.md](decisions/stt-providers.md), [DECISIONS.md](DECISIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [CONVENTIONS.md](CONVENTIONS.md), [decisions/index.md](decisions/index.md), [state/index.md](state/index.md).
- **No change:** [FEATURES.md](../FEATURES.md), version/tag/release, screenshots/`docs/img/`, [HISTORY.md](HISTORY.md).

## 2026-12-30 — #353 Ladder 3: ladder steps in the IME and the bottom-rung hint (implemented, verified, closed)

- **Code (`7baf1b93`; review follow-ups `4546d337`, `c85666d6`):** `SttRequestRunner.run` reports each step of the ladder through its `onStep` callback (`Step(from, to, httpCode)`; it fires only when the ladder steps down and the next attempt is really sent). `FragmentTranscriber` forwards the step through `onLadderStep` and closes with `null` when the request ends; `VoiceSessionController` emits `Event.LadderStep` and `Event.LadderStepEnded`; the IME shows "Switching response format…" or "Retrying without prompt…" in its stage text while a step runs, returns to the previous status when the request ends or the session becomes idle, and — since the follow-up — ignores a late step event while the session is idle; the recognition service ignores both events. A TERMINAL failure at the bottom rung (the failed request already had the shape `json` without a prompt) gets "Check your STT settings" on a second line of the failure text of the IME. The decisions of the ladder are unchanged.
- **Known limits of the hint:** the rule is shape-based — a 404 answer on an endpoint whose starting shape is already `json` without a prompt shows the hint too, a 404 on the richest shape shows the plain error (the ladder steps down only after a 400); fragment 0 never carries a prompt, so on a model with a `json` starting format it is at the bottom rung from its first request; in raw mode the rescue toast carries neither the error text nor the hint.
- **Tests of the ticket:** core `SttRequestRunnerTest` 87, `FragmentTranscriberTest` 59; app `ImeLadderStepTest` 6, `SttFailureTextTest` 11, `ToastTextPolicyTest` 9, `VoiceSessionControllerTest` 81 (checked against the test files and the last test reports at this write-back; the runner test has 91 tests at `b037e37d`, after #354).
- **Verification:** code review round 1 approved; the follow-up (late step in idle, one KDoc citation, a more precise known limit in the knowledge file); the orchestrator's forced `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` run on the pushed state `b037e37d` (contains the final state of the ticket) green — 2019 tests (`:core` 474, `:app` 1488, `:analyzer` 57), no failure, lint "No issues found."; four docs gates green at this write-back; tester checklist (two items, each with its precondition) in the closing comment and one `docs/FEATURES.md` sentence (written by the worker); no version bump/release.
- **Correction at this write-back:** [decisions/index.md](decisions/index.md) and [state/index.md](state/index.md) (the counters of the two `stt-providers` theme files did not include the #353 entry and section: 42 → 43 and 18 → 19); [STATE.md](STATE.md) ("Shipped work by area": `state/stt-providers.md` has 19 sections, not 16).
- **Update:** [HANDOFF.md](HANDOFF.md) (#353 entry), [STATE.md](STATE.md) (status line, pending list, `sources`), [log.md](log.md) (this entry).
- **Written earlier by the worker (`6af0591c`, `c85666d6`):** [state/stt-providers.md](state/stt-providers.md), [decisions/stt-providers.md](decisions/stt-providers.md), [decisions/ime-field.md](decisions/ime-field.md) (pointer and #308 amendment), [DECISIONS.md](DECISIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [CONVENTIONS.md](CONVENTIONS.md), [FEATURES.md](../FEATURES.md), `docs/help.html`, `docs/design/ui/ime.html`.
- **No change:** version/tag/release, screenshots/`docs/img/`, [HISTORY.md](HISTORY.md).

## 2026-12-30 — #355 Defaults 2: the app starts from shipped STT defaults (implemented, verified, closed)

- **Code (`af20918c`; review follow-ups `83f4d235`, `b96b42d2`):** one pure function `SttLadderPolicy.startingShape(known, shipped)` decides the starting shape of a request for both dimensions — per dimension learned shape → shipped default (`SttDefaults`, the packaged `stt-defaults.json` with the 50 entries of #352, read through the class loader; a missing or malformed file and any other `formatVersion` than 1 give no defaults) → richest shape (`verbose_json` with a prompt). `SttRequestRunner.startingShape(baseUrl, model)` exposes it; `run` starts from that shape and sends no prompt when the shape refuses it; `FragmentTranscriber` and `JournalReplay` ask the runner for the prompt and drop their `ladderKnowledge` parameters. The base-URL normalization moved unchanged into `:core` `config/BaseUrls` (`SettingsStore` delegates). After a model-list refresh cleared the learned knowledge, the shipped default applies again. Fix round B1: `ReplayCommand` (analyzer) asks for the starting shape before it sends a prompted arm and records an arm that is not sent as a failed attempt with its own reason (`prompt not sent: refused by the learned or shipped starting shape`), so no un-prompted transcript is attributed to a prompted arm; the report counts these arms separately.
- **Known limit:** a default that is too conservative is not corrected on the device, because the ladder only steps down; the weekly sweep detects the change and a new app version corrects the default.
- **Tests of the ticket:** core `SttDefaultsTest` 7, `BaseUrlsTest` 2, `SttLadderPolicyTest` 48, `SttRequestRunnerTest` 87; app `SttLadderPersistenceTest` 10; analyzer `ReplayCommandTest` 9 (checked against the test files at this write-back; the policy test has 49 and the runner test 91 tests at `b037e37d`, after #354).
- **Verification:** code review round 2 approved (round 1 had one blocking item, the analyzer replay guard); the orchestrator's forced `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` run on the pushed state `b037e37d` (contains the final state of the ticket) green — 2019 tests (`:core` 474, `:app` 1488, `:analyzer` 57), no failure, lint "No issues found."; four docs gates green at this write-back; tester checklist (one item) in the closing comment and one `docs/FEATURES.md` sentence (written by the worker); no version bump/release.
- **Correction at this write-back:** [index.md](index.md) (the two hand-maintained totals are the sums of the per-theme counters in [decisions/index.md](decisions/index.md) and [state/index.md](state/index.md) again: 295 → 306 decisions entries, 149 → 170 state sections); [HANDOFF.md](HANDOFF.md) #345 entry ("Code facts the plan rests on" still described the state of #350 — the learned format as the start and the callers' `promptRefused` read; rewritten for #355, with the #353 step callback and the #354 pinned shape).
- **Update:** [HANDOFF.md](HANDOFF.md) (#355 entry; resume instruction and code facts of the #345 entry), [STATE.md](STATE.md) (status line, pending list, `sources`), [log.md](log.md) (this entry).
- **Written earlier by the worker (`3289672b`, `6a09820e`, `b96b42d2`):** [state/stt-providers.md](state/stt-providers.md), [decisions/stt-providers.md](decisions/stt-providers.md), [decisions/audio-pipeline.md](decisions/audio-pipeline.md) and [state/audio-pipeline.md](state/audio-pipeline.md) (supersession pointers), [pitfalls/stt-providers.md](pitfalls/stt-providers.md), [DECISIONS.md](DECISIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [CONVENTIONS.md](CONVENTIONS.md), [decisions/index.md](decisions/index.md), [state/index.md](state/index.md), [index.md](index.md), [FEATURES.md](../FEATURES.md).
- **No change:** version/tag/release, screenshots/`docs/img/`, [HISTORY.md](HISTORY.md).

## 2026-12-30 — #351 Debugging panel: fragment size and search window with their measured basis (implemented, verified, closed)

- **Code (`8d591bb`; review follow-ups `32a72bf`, `83ded95`):** read-only panel in the Debugging screen under the heading "Automatic fragment size and search window", before the evidence slider. It shows the active STT endpoint, model and encoding; per setting the mode (automatic or manual), the value the automatic mode resolves to and the measured basis — for the fragment size the number of samples, the note that the automatic mode starts after 12 samples, the fitted latency line `t(S) = a + b*S` and the encode rate; for the search window the percentage and the seam counters since the last step. The note is chosen by cause (no measurements, not enough samples yet, enough samples without a usable latency line, ready); the sample count stays visible in every state; without a configured STT provider the panel shows one hint line. `SttFragmentSizer.resolve()` returns one snapshot (`SizerSnapshot`) with everything the panel shows; `sliceSeconds()` and `searchPercent()` keep their behavior exactly and share one private helper when they persist a due step; the pure `ui/AutoSizingReport` maps the snapshot; the panel has no input and writes no setting.
- **Tests:** new `AutoSizingReportTest` (6); `DebuggingActivityTest` 18, `SettingsStoreTest` 85, `SttLatencyProfileTest` 9.
- **Verification:** code review round 1 approved; follow-up round (KDoc for the shared due-step helper and the legacy override read, an exact text assertion, a consistent UI sketch, the start-value clause in the help, a corrected test count); the orchestrator's forced `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` run on the pushed state `83ded95` (final state of the ticket) green — 1943 tests (`:core` 419, `:app` 1468, `:analyzer` 56), no failure, lint "No issues found."; four docs gates green at this write-back; tester checklist in the closing comment and one `docs/FEATURES.md` sentence (written by the worker); no version bump/release.
- **Correction at this write-back:** [ARCHITECTURE.md](ARCHITECTURE.md), [decisions/foundations.md](decisions/foundations.md) and [state/settings.md](state/settings.md) — `resolve()` was described as side-effect-free; the code KDoc since `32a72bf` names the one write on the way (the store's existing one-time migration of the pre-#124 slice-override key on its first read), and the three places now say so; [state/index.md](state/index.md) and [STATE.md](STATE.md) (section count of `state/settings.md` 12 → 13); [state/settings.md](state/settings.md) frontmatter timestamps (the worker had written `2026-12-30T12:00:00Z`, a time in the future).
- **Update:** [HANDOFF.md](HANDOFF.md) (#351 entry; resume instruction and code facts of the #345 entry), [STATE.md](STATE.md) (status line, pending list, `sources`), [log.md](log.md) (this entry).
- **Written earlier by the worker (`92a83b7`, `83ded95`):** [state/settings.md](state/settings.md), [decisions/foundations.md](decisions/foundations.md), [DECISIONS.md](DECISIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [decisions/index.md](decisions/index.md), [FEATURES.md](../FEATURES.md), `docs/help.html`, `docs/design/ui/debugging.html`.
- **No change:** version/tag/release, screenshots/`docs/img/`, [HISTORY.md](HISTORY.md).

## 2026-12-30 — #350 Ladder 2: one decision logic, wording-independent triggers, learn on success, persisted knowledge (implemented, verified, closed)

- **Code (`6d8f05c`; review follow-up `45fa216`):** `SttLadderPolicy.next(shape, httpCode, failure)` in `:core` is the ONE decision of the fallback ladder — pure, no IO; its input is the shape the failed request carried (`SttRequestShape`: format, with or without prompt) and the failure. Only an HTTP 400 classified `TERMINAL` steps down: format rung first (`verbose_json` → `json`, prompt kept), then the prompt rung (prompt dropped once); everything else gives no rung. No error-body wording is inspected any more; `ResponseFormatPolicy` and `ResponseFormatKnowledge` are deleted. The runner starts from the learned format and writes knowledge only on the 2xx-with-transcript branch, only for the dimension of the rung whose request succeeded. `SttLadderKnowledge` (format and prompt per base URL and model) is the runner's public `ladderKnowledge`; `FragmentTranscriber` and `JournalReplay` default to it and gate the prompt on `promptRefused(baseUrl, model)` — no session flags. `SettingsStore` persists the knowledge under `stt_ladder_knowledge` (old key `stt_response_format_json` removed on the first write; cleared per endpoint by a successful model-list refresh); the follow-up `45fa216` accepts a stored format on read only when it is `verbose_json` or `json`.
- **Behavior differences:** a 400 on `verbose_json` now always tries `json`, also when the body does not mention the format; a prompt refusal on `verbose_json` takes the format rung first (three requests in that chain, then the refused prompt is learned); a chain that ends in failure learns nothing, so the next fragment tries the prompt once more. Note for the owner (not changed in the ticket): each fragment reads and parses the stored knowledge on the main thread — a tiny cost for a few entries; a small cache in the store would remove it.
- **Tests:** `SttLadderPolicyTest` 41, `SttRequestRunnerTest` 71, `FragmentTranscriberTest` 55, `JournalReplayTest` 14, `SttLadderPersistenceTest` 6 (counts after the follow-up, checked against the test files at this write-back).
- **Verification:** code review round 1 approved; the orchestrator's forced `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` run on the pushed state `83ded95` (contains the final state of the ticket) green — 1943 tests (`:core` 419, `:app` 1468, `:analyzer` 56), no failure, lint "No issues found."; four docs gates green at this write-back; tester checklist in the closing comment and one `docs/FEATURES.md` sentence (written by the worker); no version bump/release.
- **Correction at this write-back:** [state/stt-providers.md](state/stt-providers.md) ("#350" section: test counts and suite sizes after the follow-up `45fa216` added, the validation of the learned format on read; `sources`), [decisions/stt-providers.md](decisions/stt-providers.md) ("#350" entry: validation of the learned format on read; `sources`), [ARCHITECTURE.md](ARCHITECTURE.md) (`SttRequestRunner` row: the run starts from the learned format — was not stated), [state/index.md](state/index.md) and [decisions/index.md](decisions/index.md) (the counters of the two `stt-providers` theme files did not include the #350 section and entry: 15 → 16 and 39 → 40), [HANDOFF.md](HANDOFF.md) "#345" entry (the sentence "Code facts the plan rests on (current state)" still described the keyword trigger and the callers' `promptRefused` read of #346 — rewritten for #350).
- **Update:** [HANDOFF.md](HANDOFF.md) (#350 entry; resume instruction and code facts of the #345 entry), [STATE.md](STATE.md) (status line, pending list, `sources`), [log.md](log.md) (this entry).
- **Written earlier by the worker (`ad154d0`, `6209929`):** [state/stt-providers.md](state/stt-providers.md), [decisions/stt-providers.md](decisions/stt-providers.md), [decisions/audio-pipeline.md](decisions/audio-pipeline.md), [state/audio-pipeline.md](state/audio-pipeline.md), [pitfalls/stt-providers.md](pitfalls/stt-providers.md), [DECISIONS.md](DECISIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [CONVENTIONS.md](CONVENTIONS.md), [FEATURES.md](../FEATURES.md).
- **No change:** version/tag/release, screenshots/`docs/img/`, [HISTORY.md](HISTORY.md).

## 2026-12-30 — #352 Defaults 1: shipped STT defaults generated from the fingerprint (implemented, verified, closed)

- **Code (`0369b41`; review follow-up `8c82b58`):** new offline harness subcommand `defaults` (`scripts/stt-probe/probe_stt.py`) derives `core/src/main/resources/com/georgernstgraf/polishedrecognition/stt-defaults.json` from the committed fingerprint `scripts/stt-probe/fingerprint.tsv`, deterministically; `--date` is required (a missing or malformed date, a missing baseline and an unknown provider exit with code 2). Shape: `formatVersion` 1 and `entries`, keyed by normalized base URL, then model, with `responseFormat` (`verbose_json`, or `json` where the endpoint refused `verbose_json`), `prompt` and `fingerprintDate` (2026-12-29). 50 entries: 41 OpenRouter, 7 opencode, 2 groq — 38 with `verbose_json` and an accepted prompt, 11 with `json` and an accepted prompt, 1 with `verbose_json` and a refused prompt; no entry for models ending in `:batch` and for the probe model of the harness. The app does not read the file yet (#355 does).
- **Verification:** code review round 1 approved; the follow-up `8c82b58` ties the probe-model constant to the committed fingerprint in the self-test; `py_compile` and the offline `--self-test` re-run green at this write-back (120 checks, among them the byte-identical reproduction of the committed file from the committed fingerprint); the orchestrator's forced full test/lint run on the pushed state `83ded95` is green (no app code changed); four docs gates green; no tester checklist and no `docs/FEATURES.md` sentence (no user-visible change); no device install, no version bump/release.
- **Correction at this write-back:** [state/stt-providers.md](state/stt-providers.md) ("#352" section: the self-test has 120 checks after the follow-up, not 119; `sources`), [decisions/stt-providers.md](decisions/stt-providers.md) (`sources`).
- **Update:** [HANDOFF.md](HANDOFF.md) (#352 entry; resume instruction of the #345 entry), [STATE.md](STATE.md) (status line, pending list, `sources`), [log.md](log.md) (this entry).
- **Written earlier by the worker (`0369b41`):** [state/stt-providers.md](state/stt-providers.md), [decisions/stt-providers.md](decisions/stt-providers.md), [DECISIONS.md](DECISIONS.md), [state/index.md](state/index.md), [decisions/index.md](decisions/index.md), `scripts/stt-probe/README.md`.
- **No change:** app code, version/tag/release, screenshots/`docs/img/`, [FEATURES.md](../FEATURES.md), [HISTORY.md](HISTORY.md).

## 2026-12-29 — #348 Debugging screen: split from Advanced, evidence slider, log viewer (implemented, verified, closed)

- **Code (`52395ee`, `fecf328`; review follow-ups `c3bdf3e`, `5542a26`):** fifth Settings overview entry "Debugging" (`ui/DebuggingActivity`, plain `Activity`); the audio-evidence retention slider moved verbatim from Advanced (view id and behavior unchanged; config export and import stay in Advanced); read-only log viewer over the evidence root of `AudioEvidenceStore` (`rootDir` public) through the new pure `:core` `pipeline/EvidenceLogs` — text files only, the walk never enters the directories that hold only audio, sort by session age, then by the modification time cached in the entry, then by path, at most 32 KB from the end of a file; a retention-off hint instead of a list; never turns retention on, writes no setting, shares nothing. Help section "Settings & debugging" in `docs/help.html` and the UI sketch `docs/design/ui/debugging.html`.
- **Tests:** new `EvidenceLogsTest` (11) and `DebuggingActivityTest` (11; three tests move the slider on the launched screen — the blocking item of review round 1); suites after the follow-up (forced run): `:app` 1444, `:core` 371, `:analyzer` 56, lint "No issues found."
- **Verification:** code review round 2 approved; the push of `0369b41` (final state of the ticket) ran the complete `./gradlew test lintDebug` in the pre-push hook (`BUILD SUCCESSFUL`); four docs gates green at this write-back; tester checklist in the closing comment and one `docs/FEATURES.md` sentence (added at this write-back — none had been written); no version bump/release; screenshots of the Debugging screen and the refreshed Advanced shot come from the next screenshot refresh (AFK decision #348.4).
- **Correction at this write-back:** [CONVENTIONS.md](CONVENTIONS.md) ("The screen owns its insets": seven Settings/Help screens, five category screens, six scrollable screens), [ARCHITECTURE.md](ARCHITECTURE.md) (`EvidenceLogs` row: the walk never enters the audio-only directories; the modification time is cached in the entry), [state/index.md](state/index.md) and [STATE.md](STATE.md) (section counts of the state theme files).
- **Update:** [HANDOFF.md](HANDOFF.md) (#348 entry; code facts and resume instruction of the #345 entry), [STATE.md](STATE.md) (status line, pending list, `sources`), [FEATURES.md](../FEATURES.md) (#348 sentence), [log.md](log.md) (this entry).
- **Written earlier by the worker (`6cfb309`, `69697ea`):** [state/settings.md](state/settings.md), [decisions/foundations.md](decisions/foundations.md), [DECISIONS.md](DECISIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), `docs/help.html`, `docs/design/ui/debugging.html`.
- **No change:** version/tag/release, screenshots/`docs/img/`, [HISTORY.md](HISTORY.md).

## 2026-12-29 — #349 Honest SttResponse fields, :batch models dropped from the STT model list (implemented, verified, closed)

- **Code (`fe6e4c9`, `5d20ed2`):** `SttResponse` declares only `text` and `language` — `languageProbability` is gone from the DTO, the evidence records (`stt-fragment.json`, `stt-text.json`) and the source-language clause (older records still read; `scripts/mock_stt_llm.py` no longer sends the field; measured data untouched); none of the 47 measured models returned the field. `SttModelListPolicy.isSyncUsable` drops every model id ending in `:batch` as a pure suffix rule on every host, at fetch (`selectModels`) and at the cached read (`SettingsStore.getSttModels`) — an existing installation needs no new fetch; such models answered 404 on every synchronous request in the measurements.
- **Tests:** new `SttResponseJsonTest` (2); `SttModelListPolicyTest` 15, `SettingsStoreTest` 79, `ProvidersActivityTest` 20.
- **Verification:** code review round 2 approved (round 1: one blocking item, a stale sentence in the knowledge files, fixed in the docs-only commit `e1c5993`); suites at `055aa7e` (forced run): `:core` 368, `:app` 1441, `:analyzer` 56, lint "No issues found."; the push of `0369b41` (final state of the ticket) ran the complete `./gradlew test lintDebug` in the pre-push hook (`BUILD SUCCESSFUL`); four docs gates green at this write-back; tester checklist in the closing comment and one `docs/FEATURES.md` sentence (written by the worker); no version bump/release.
- **Correction at this write-back:** [state/stt-providers.md](state/stt-providers.md) (`sources`; bitrate wording of the audio probe in the "#347" section), [decisions/stt-providers.md](decisions/stt-providers.md) (`sources`), [ARCHITECTURE.md](ARCHITECTURE.md) (bitrate wording of the audio probe).
- **Update:** [HANDOFF.md](HANDOFF.md) (#349 entry; resume instruction of the #345 entry), [STATE.md](STATE.md) (status line, pending list, `sources`), [log.md](log.md) (this entry).
- **Written earlier by the worker (`055aa7e`, `e1c5993`):** [FEATURES.md](../FEATURES.md), [ARCHITECTURE.md](ARCHITECTURE.md), [CONVENTIONS.md](CONVENTIONS.md), [DOMAIN.md](DOMAIN.md), [DECISIONS.md](DECISIONS.md), [state/stt-providers.md](state/stt-providers.md), [decisions/stt-providers.md](decisions/stt-providers.md), [pitfalls/stt-providers.md](pitfalls/stt-providers.md).
- **No change:** app code, version/tag/release, screenshots/`docs/img/`, [HISTORY.md](HISTORY.md).

## 2026-12-29 — #346 Ladder 1: prompt retry moved into SttRequestRunner (implemented, verified, closed)

- **Code (`cb2e0c6`):** `SttRequestRunner.run` returns `Result<RunResult>` (`response`, `promptRefused`, `sentAtMs`, `receivedAtMs`); the prompt rung (HTTP 400 on a prompted request → the same fragment once more without the prompt; the format rung keeps precedence; inside the shared `MAX_ATTEMPTS = 3`) moved from `FragmentTranscriber`/`JournalReplay` into the runner; `SttRequestException.promptRefused` for a failure after the rung; the callers only read the flag for their session `promptDisabled`; `TranscriptionPipeline`, `RunCommand` and `ReplayCommand` use the new result type; `ReplayCommand` keeps a refused prompted arm a failed attempt ("prompt refused by provider (HTTP 400)").
- **Known differences (each pinned by a test):** the prompt retry shares the attempts budget of the run (no prompt-less request after a refusal on the last attempt; fewer attempts after a refusal followed by retryable failures); the latency pair of a fragment is the successful attempt's window alone after every retry kind (500, format, prompt); `ReplayCommand` sends one prompt-less request more before its guard records the failure.
- **Tests:** `SttRequestRunnerTest` 47 → 59, `FragmentTranscriberTest` 52 → 53, `JournalReplayTest` 12 → 13, `ReplayCommandTest` 7 → 8 (review follow-up `9bd88be`: the replay guard assertion can now fail, plus a pin for a 400 with an unrelated body).
- **Verification:** code review round 2 approved (round 1: one blocking item, a vacuous test assertion); forced `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` green on the pushed state `055aa7e` (1865 tests, 0 failed, lint "No issues found."); four docs gates green; no tester checklist and no `docs/FEATURES.md` sentence (no user-visible change); no version bump/release.
- **Update:** [HANDOFF.md](HANDOFF.md) (#346 entry, resume instruction of #345), [STATE.md](STATE.md) (status line, pending list, `sources`), [log.md](log.md) (this entry).
- **Written earlier by the worker (`620a0d4`, `83a31ed`):** [state/stt-providers.md](state/stt-providers.md), [decisions/stt-providers.md](decisions/stt-providers.md), [DECISIONS.md](DECISIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [CONVENTIONS.md](CONVENTIONS.md), [pitfalls/stt-providers.md](pitfalls/stt-providers.md), superseded notes in [decisions/audio-pipeline.md](decisions/audio-pipeline.md), [state/audio-pipeline.md](state/audio-pipeline.md) and [state/workbench.md](state/workbench.md).
- **No change:** version/tag/release, screenshots/`docs/img/`, [FEATURES.md](../FEATURES.md), [HISTORY.md](HISTORY.md).

## 2026-12-29 — #347 Sweep 1: audio probe, provider fingerprint, confirm before report (implemented, verified, closed)

- **Code (`9aa918a`, `178c0eb`):** audio probe `scripts/stt-probe/audio/probe.wav` (PCM 16 kHz, mono, 16-bit, 12.37 s) and `probe.ogg` (Opus, nominal 24 kbps), generated with `espeak-ng -s 115` and `ffmpeg`; committed baseline `scripts/stt-probe/fingerprint.tsv` (832 lines: header plus 831 keys, 224 app-relevant; status, classification, error class, sorted response fields — no timestamp, latency or cost); `fingerprint` subcommand of `scripts/stt-probe/probe_stt.py` — `--from-csv` derives the baseline offline, `--diff` measures the baseline keys live with the committed probe, remeasures every changed cell once and reports only a confirmed change (exit 0 no change, exit 1 confirmed change with the issue body on stdout, exit 2 infrastructure problem incl. empty scope, budget stop, unstable remeasurement and credential failure on a previously working endpoint); per-run cap (default 0.20 USD; `--out` required). Follow-up `178c0eb`: 3 s slice for the unknown-model cell, cost charge on a 200 answer, exit 2 for an empty scope.
- **Smoke run:** `groq` with `whisper-large-v3-turbo`, cap $0.05 (the paid request block the epic's AFK contract allows) — exit 0, 19 cells compared, 0 transient, cost $0.00746683; the baseline was not changed.
- **Limits:** a fresh output directory has no price catalog (OpenRouter cells need the free `catalog` snapshot in the same directory first; providers without a price source such as `opencode` cannot be measured under a small cap); the baseline rows were measured with 3 s clips and the diff sends the 12.4 s probe, so a stable difference on a first run can be a probe effect (attributed in the report; the baseline stays until the drift is resolved); scheduling and issue creation are #356 (not in this run).
- **Verification:** code review round 1 approved, follow-up round for six non-blocking notes done; `py_compile`, offline `--self-test` (88 checks), `--from-csv` byte-identical to `fingerprint.tsv`, secret grep 0 hits, four docs gates green; forced full test/lint run on the pushed state `055aa7e` green; no app code, no device install, no tester checklist and no `docs/FEATURES.md` sentence (no user-visible change); no version bump/release.
- **Update:** [HANDOFF.md](HANDOFF.md) (#347 entry, resume instruction of #345), [STATE.md](STATE.md) (status line, pending list, `sources`), [log.md](log.md) (this entry).
- **Written earlier by the worker (`7144152`, `215d0dc`):** [state/stt-providers.md](state/stt-providers.md), [decisions/stt-providers.md](decisions/stt-providers.md), [DECISIONS.md](DECISIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [pitfalls/stt-providers.md](pitfalls/stt-providers.md), [state/index.md](state/index.md), [decisions/index.md](decisions/index.md), [pitfalls/index.md](pitfalls/index.md), `scripts/stt-probe/README.md`.
- **No change:** app code, version/tag/release, screenshots/`docs/img/`, [FEATURES.md](../FEATURES.md), [HISTORY.md](HISTORY.md).

## 2026-12-28 — #337 Endpoint-aware online gate for loopback/LAN STT and local `whisper-server` measurements (closed)

- **Close:** owner device check 2026-12-28 21:15–21:20 in airplane mode (Wi-Fi/BT off) with loopback STT `http://127.0.0.1:8178/v1/`, model `whisper-3`, raw mode, `compress_audio` false: session `20261228-2115-e2cfd3e6` (9339 ms audio, `elapsedMs` 10774) and session `20261228-2116-b95be72b` (10459 ms audio, `elapsedMs` 10119) — both HTTP 200 `verbose_json`, loopback offline end-to-end verified. Owner verdict "you did a great job, all of you!" — accepted.
- **Counter-probe observation:** Groq in airplane mode (session `20261228-2118-097faf5c`) was attempted because the always-on OpenVPN `tun1` (network 101) stayed the validated default network; DNS `UnknownHostException` x3, `TRANSIENT`, rescued — pre-existing #186 always-on-VPN edge case, follow-up candidate. With airplane off (21:20:16) Groq returned 200 (2152 ms for a 5.8 s fragment).
- **Measurements:** appended to issue comment `8155426715`; logs `/tmp/opencode-georg/issue-337/logs-final/logs`, sessions `/tmp/opencode-georg/issue-337/sessions-final`.
- **Pipeline:** plan comment `8154280424` (N1–N6), plan review round 1 approved, code review round 2 approved (B1 fixed), post-flight forced full suite + lint green by the orchestrator; commits `5a51671` (code+tests) and `df62e90` (docs).
- **Update:** [FEATURES.md](../FEATURES.md) (#337 sentence), [HANDOFF.md](HANDOFF.md), [STATE.md](STATE.md), [state/stt-providers.md](state/stt-providers.md), [decisions/session-lifecycle.md](decisions/session-lifecycle.md), [log.md](log.md) (this entry). Orchestrator removes `owner-verdict`, closes #337 and archives pipeline state after this commit.
- **No change:** code/version/tag/release, screenshots/`docs/img/`, [HISTORY.md](HISTORY.md), architecture/conventions/pitfalls.

## 2026-12-28 — #338 Endpoints without `/models`: HTTP_ANSWERED, model-list hint instead of token error (implemented, verified, closed)

- **Code (`24b598b`):** `SavedTokenGuard.Outcome` sealed (`VERIFIED`/`AUTH_REJECTED`/`HTTP_ANSWERED(status)`/`UNREACHABLE`), `classifyStatus` (2xx → VERIFIED, 401/403 → AUTH_REJECTED, `<=0` → UNREACHABLE, rest → HTTP_ANSWERED), `messageFor` → `settings_token_http_unverified` ("%1$s token not verified (HTTP %2$d) — saved"), `logVerdict` stable outcome names + additive `httpStatus`; `HttpTokenProbe.classifyListingWithoutModel` (401/403 → AUTH_REJECTED, else HTTP_ANSWERED); `SttModelListPolicy.FetchResult` (`Success`/`ListingUnavailable`/`Failure`), `isListingUnavailable` (404/405), `classifyFailure`; `ProvidersActivity` STT (after STT-only OpenRouter fallback) and LLM 404/405 clear the token-field error, write no cache, keep the typed model, show `model_list_unavailable` ("Model list unavailable (HTTP %1$d) — type the model"); `ModelFetcher` test seam; strings `settings_token_http_unverified`, `model_list_unavailable`.
- **Tests:** `SavedTokenGuardTest`, `SettingsActivityTest`, `SttModelListPolicyTest`, `ProvidersActivityTest`, `ToastTextPolicyTest` (70-character budget, `resolved()` handles `%2$d`).
- **Verification:** targeted classes green (30/11/19/7/13 tests), forced full suite + lint green (1799 tests, 0 failures, 12 skipped, lint "No issues found."), `assembleRelease` warning-free, four docs gates green, grep gates, pre-push green; post-flight forced filtered verification green (5 classes, 33 tasks executed); no version bump/release/screenshots.
- **Docs (`330d30c`):** [STATE.md](STATE.md), [HANDOFF.md](HANDOFF.md), [state/stt-providers.md](state/stt-providers.md), [decisions/stt-providers.md](decisions/stt-providers.md), [DECISIONS.md](DECISIONS.md), [pitfalls/stt-providers.md](pitfalls/stt-providers.md), [CONVENTIONS.md](CONVENTIONS.md), [state/index.md](state/index.md), [log.md](log.md) (this entry).
- **Pipeline:** plan comment `IC_kwDOSrQfzc8AAAAB423-vA` (triage plan, owner F1 variant A / F2 toast ride-on), plan review 1/5 approved (4 non-blocking N1–N4), code review 1/5 approved (4 non-blocking), autonomous close, state archived. Reviewer ran on `cortecs/glm-5.4` substitute (pinned `opencode-go/glm-5.4` key expired, owner-approved).
- **Devices:** after push `installRelease` on Pixel 10a `68251JEA307489` and OnePlus 7T `f6de166c` (A03 `R7SRB06XF5K` not attached).
- **No change:** version/tag/release, screenshots/`docs/img/`.

## 2026-12-28 — #341 Make a failed dictation save visible (implemented, verified, closed)

- **Code (`38d6bcb`):** `DictationStore` last constructor parameter `onWriteFailed: (Dictation) -> Unit = {}` called once in `write()`'s `catch` after `Log.w`/`temp.delete()` (guarded, rename fallback silent) + `appendVerified(raw): Dictation?`; string `dictation_save_failed` "Could not save the dictation" (28 chars); `WorkbenchActivity` per-visit toast deferred one main-loop turn, manual restore suppresses the generic toast; IME `SAVE_TEXT_AND_CANCEL` read-back with `dictation_save_failed` instead of `ime_leftover_saved` on a failed write.
- **Tests:** `DictationStoreTest` +5 (54), `WorkbenchActivityTest` +5 (104, incl. polish/copy path pins and manual-restore regression), `ToastTextPolicyTest` 7 (budget, no-cause, source pins).
- **Verification:** target classes, full suite + lint forced green (49 tasks executed, lint "No issues found."), `assembleRelease` warning-free, four docs gates green, pre-push green; no version bump/release/screenshots, `docs/FEATURES.md` only at close.
- **Update:** [STATE.md](STATE.md), [HANDOFF.md](HANDOFF.md), [state/workbench.md](state/workbench.md), [decisions/workbench.md](decisions/workbench.md), [DECISIONS.md](DECISIONS.md), [pitfalls/workbench.md](pitfalls/workbench.md), [state/index.md](state/index.md), [decisions/index.md](decisions/index.md), [log.md](log.md) (this entry).
- **Close:** `docs/FEATURES.md` sentence added; issue closed autonomously after green post-flight; pipeline state archived.
- **No change:** version/tag/release, screenshots/`docs/img/`.

## 2026-12-27 — #342 Repo-wide English conventions + reporter-verdict workflow (implemented, verified, closing)

- **Language rule:** `AGENTS.md` and [CONVENTIONS.md](CONVENTIONS.md) ("Language") declare English for all durable artifacts; exceptions `docs/marketing/**`, `docs/ai/HISTORY.md`, `docs/ai/log.md` (new log entries English). `reporter-verdict` convention added to `CONVENTIONS.md` ("Owner Workflow") and `AGENTS.md` (`54f3fbe`).
- **Translation (prose only):** entry docs, theme bundles B1–B8, remaining docs/design mockups, doc-gate scripts incl. output messages + pinned assertions (N1); commits `27a5a65`, `d59614a`, `f1ed10a`, `a36578f`, `be37ed9`, `d186a71`, `fd5535a`, `b67746e`, `fcc2b73`, `bb8ec25`, `a130ea4`; exceptions and data quotes untouched; sweep only reviewed false positives.
- **GitHub/workflow:** label `reporter-verdict` created (`d4c5f9`); #339 reopened, labelled and given an English reporter checklist comment for @pmchloekingscxh; `docs/ai/` #339 state flipped to open (`a3afb8f`); `opencode-helpers` `1e31204` + review fix `f3ea0b9` pushed before the reopen (N2).
- **Verification:** forced full suite + lint green (49 tasks executed, lint "No issues found."), `assembleRelease` warning-free, four doc gates green, opencode-helpers `Ran 264 tests ... OK`; no version bump/release/screenshots; no known adb serial attached (N4).
- **Update:** [STATE.md](STATE.md) (status line, focus, pending #342), [HANDOFF.md](HANDOFF.md) (#342 paragraph), [state/foundations.md](state/foundations.md) (#342 section), [state/index.md](state/index.md), [index.md](index.md), [log.md](log.md) (this entry).
- **No change:** code/version/tag/release, screenshots/`docs/img/`, [FEATURES.md](../FEATURES.md), [HISTORY.md](HISTORY.md).

## 2026-12-24 — Patch-Release 1.8.1 (10801) ausgeliefert (#335)

- **Bump/Tag:** Bump-Commit `9569968` (`chore: bump version to 1.8.1 (10801) (#335)`; version 1.8.1/10801 + Whatsnew 434 Zeichen), `GIT_HASH`-Pin `546cc68` (Fallback `9569968`), annotierter Tag `v1.8.1` auf `9569968`, `main` + Tag gepusht.
- **CI:** `build.yml` `51666101749` grün auf `546cc68`; `release.yml` `51666124094` grün (Play Alpha `Validating tracks: 'alpha'` + `Successfully committed 05500232602041865982`); `fdroid-apk.yml` `51666124382` grün (0 `##[warning]`-Zeilen); GitHub-Release `v1.8.1` (not draft) AAB 2,060,745 B + APK 2,728,941 B.
- **Devices:** Pixel 10a `68251JEA307489` + A03 `R7SRB06XF5K` auf `1.8.1`/`10801` (`installRelease`, dumpsys versionName `1.8.1`); 7T `f6de166c` per Wireless-ADB `10.8.0.28:38089` mit `installRelease` nachinstalliert (versionName `1.8.1`).
- **F-Droid:** API meldet `suggestedVersionCode 10701` (1.7.1); Pickup von 1.7.2–1.8.1 ausstehend.
- **Update:** [state/build-release.md](state/build-release.md) („v1.8.1 release"), [STATE.md](STATE.md) (Statuszeile + Pending #335), [HANDOFF.md](HANDOFF.md) (#335-Paragraph), [log.md](log.md) (dieser Eintrag); Issue #335 geschlossen.
- **No change:** Code, Screenshots, [docs/FEATURES.md](../FEATURES.md), History/Konzepte.

## 2026-12-24 — #334 Owner nimmt ab („Approved."), Issue geschlossen (closing)

- **Owner-Verdikt (2026-12-24):** #334 ist abgenommen; 7T `f6de166c` per Wireless-ADB `10.8.0.28:38483` mit `installRelease` nachinstalliert (Pixel 10a `68251JEA307489` + A03 `R7SRB06XF5K` trugen den Build bereits); `owner-verdict`-Label entfernt, Issue GESCHLOSSEN (closing), Pipeline-State archiviert (Orchestrator nach diesem Doku-Push). Kein Version-Bump/Release.
- **Verifikation:** Post-Flight des Orchestrators erzwungen grün (gefilterte Suite aller berührten Testklassen), vier Doku-Gates grün, `git status` clean; pre-push grün.
- **Update:** [HANDOFF.md](HANDOFF.md) (#334-Paragraph: Owner-Verdikt, 7T-Install, FEATURES-Satz, Label/Close/Archiv), [STATE.md](STATE.md) (Statuszeile #334 GESCHLOSSEN, Pending #334 `[x]`), [state/ime-field.md](state/ime-field.md) (#334: Owner-Verdikt/Pipeline/Closing), [FEATURES.md](../FEATURES.md) (#334-Satz), [log.md](log.md) (dieser Eintrag).
- **No change:** Code, Version/Tag/Release, Screenshots/`docs/img/`, [HISTORY.md](HISTORY.md), Architektur/Entscheidungs-Konzepte; die Orchestrator-Aktionen (Label entfernen, Issue schließen, Pipeline-State archivieren) laufen nach diesem Push.

## 2026-12-24 — #333 Owner nimmt ab („Everything turned out really beautiful. Please close the ticket."), Issue geschlossen (closing)

- **Owner-Verdikt (2026-12-24):** #333 ist abgenommen; der Owner prüfte den `9bd2a4c`-Build auf der OnePlus 7T `f6de166c` (per SSH/termux-open, APK nach `/sdcard/Download/polished-333.apk` gestreamt); Pixel 10a `68251JEA307489` und A03 `R7SRB06XF5K` trugen `9bd2a4c` via `installRelease`. `owner-verdict`-Label entfernt, Issue GESCHLOSSEN (closing), Pipeline-State archiviert (Orchestrator nach diesem Doku-Push). Kein Version-Bump/Release.
- **Verifikation:** vier Doku-Gates (`check-docs.py` 0 Fehler, `check_docs_test.py` 27/27, `check-ui-mockup.py` 0 Fehler, `check_ui_mockup_test.py` 6/6) grün; pre-push grün; Working Tree clean, `origin/main == HEAD` nach diesem Commit; `docs/FEATURES.md`-Satz bereits vorhanden.
- **Update:** [HANDOFF.md](HANDOFF.md) (#333-Paragraph: Owner-Verdikt, 7T-/Pixel-/A03-Install, Label/Close/Archiv, N4-Watch bleibt), [STATE.md](STATE.md) (Statuszeile #333 GESCHLOSSEN, Pending #333 `[x]`, Watch N4 bleibt), [state/workbench.md](state/workbench.md) und [state/ime-field.md](state/ime-field.md) (#333: Owner-Verdikt/Closing, kein „Owner-Verdict offen" mehr), [log.md](log.md) (dieser Eintrag).
- **No change:** Code, Version/Tag/Release, Screenshots/`docs/img/`, `docs/FEATURES.md`, [HISTORY.md](HISTORY.md), Architektur/Entscheidungs-Konzepte; die Orchestrator-Aktionen (Label entfernen, Issue schließen, Pipeline-State archivieren) laufen nach diesem Push.

## 2026-12-24 — #333 Code-Review-Runde 1 behoben + finale Wissenspersistenz (Issue offen, Owner-Gerätecheck)

- **Review-Fix `9bd2a4c`:** `WorkbenchActivity`-Recovery-Toast kurzes Label `recovery_failed` („Re-run failed"), `failure.message` nur `Log.w`; `PolishedRecognitionService`-Blank-Rescue/Fehler zeigen `SttFailureText.resFor`-Kurzlabel und loggen die technische Meldung (`cb.error` mappt weiter mit ihr); `ToastTextPolicyTest` erzwingt EIN 70-Zeichen-Budget für alle Toast-Strings/Plurale inkl. `failureText`/`rescueText` und Inline-Provider-Toasts + Call-Site-Pins ohne Ursachen-Interpolation; weitere komprimierte Strings (`settings_token_previous_dead`, `settings_token_no_previous`, `settings_save_blocked`, `model_not_in_fetched_list_saved`, `ime_delivery_pending`, `ime_delivery_salvaged`, `ime_mic_blocked`, `ime_leftover_saved`/`discarded`, `no_models_yet`, `recovery_failed`, `recovery_recovered`/`still_pending`, `cancelled_dictation_saved`); N1 `CONVENTIONS.md` AppButton-Rand `@color/line`, N2 `Toasts`-Gravity-KDoc, N3 Platzhalter-Kommentare, N5 Aufräumungen, N6 `ime_stt_local_network` Handlungszeile. N4 bewusst nicht angefasst (vorbestehender Flake).
- **Verifikation:** Zielklassen (`ToastTextPolicyTest`, `WorkbenchActivityTest`, `SttFailureTextTest`, `PolishedRecognitionServiceTest`, `ImePauseEntryTest`, `ImeHeldDeliveryTest`, `ImeNumberFieldDeliveryTest`, `SavedTokenGuardTest`, `SettingsActivityTest`) grün; erzwungene volle Suite `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` grün (1755 Tests: app 1359/0/12 skipped, core 341/0, analyzer 55/0; Lint „No issues found."); `assembleRelease` warnungsfrei; vier Doku-Gates (`check-docs.py`, `check_docs_test.py`, `check-ui-mockup.py`, `check_ui_mockup_test.py`) je Exit 0; pre-push grün; Release auf Pixel 10a `68251JEA307489` und A03 `R7SRB06XF5K` installiert („Installed on 1 device.", 7T `f6de166c` nicht angeschlossen); Working Tree clean, `origin/main == HEAD == 9bd2a4c`.
- **Pipeline:** Plan explizit vom Owner freigegeben (Plan-Kommentar `8034970367`); Plan-Review 2/5 approved (R1 3 blocking: Toast-Truncation, Screenshot-Treiber-Wartezeiten, Prosa-Sweep — gefixt, dann approved; 4 non-blocking ergänzt); Code-Review 2/5 approved (R1 3 blocking: B1 Ursachen in Toasts, B2 Zwei-Zeilen-Budget, B3 Label/Checkliste — B1/B2 in `9bd2a4c`, B3 Orchestrator `owner-verdict`-Label + Tester-Checkliste Kommentar `8037684706`; R2 approved, 6 non-blocking); Post-Flight erzwungene gefilterte Aggregat-Verifikation durch den Orchestrator grün (33 Tasks executed, BUILD SUCCESSFUL); Closing-Bedingung: Owner-Gerätecheck (`owner-verdict`, User-Aktion), Issue bleibt OFFEN; kein Version-Bump/Release, `docs/FEATURES.md`-Satz ergänzt.
- **Update:** [HANDOFF.md](HANDOFF.md) (#333-Paragraph: Commits `38fe761`, `310541c`, `7dd4c5e`, `b395eab`, `d8b047b`, `9bd2a4c` + Pipeline/Closing-Bedingung/Watch N4), [STATE.md](STATE.md) (Statuszeile + Pending #333 + Watch N4), [state/workbench.md](state/workbench.md) (#333: Review-Fix B1, Pipeline/Offen), [state/ime-field.md](state/ime-field.md) (#333: Review-Fix B1/B2, Pipeline/Offen), [log.md](log.md) (dieser Eintrag); `CONVENTIONS.md` N1 bereits in `9bd2a4c`.
- **Watch (N4):** vorbestehender `VoiceSessionControllerTest` „focus is released when the recording transitions to PROCESSING" flakte einmal unter Last (erster erzwungener Lauf), Einzel-Rerun + zweiter Volllauf grün; unabhängig vom #333-Diff, kein neues Issue angelegt — bei Wiederholung prüfen.
- **No change:** Version/Tag/Release, `docs/FEATURES.md` (Satz bereits vorhanden), Screenshots, `docs/img/`, `roadmap`/Architecture/Decisions-Konzepte, `HISTORY.md`; Issue wird nicht geschlossen (Orchestrator).

## 2026-12-24 — #333 Linien, Toasts und Platzhalter vereinheitlicht (Pre-Close-Persistenz)

- **Umsetzung:** Commits `38fe761` (Workbench-Platzhalter „Enter Text here." / „No polished text available", Ids/Hint unverändert, Help/Mockup/Tests), `310541c` (eine Linien-Rolle `res/color/line.xml` = `?android:attr/colorForeground` mit `android:alpha="0.3"`; `SettingsDivider`, Workbench-Divider/Hairlines, `app_button_bg`, `help_chip`; `raw_bar_language` `@null`; `XmlColorPolicyTest` erlaubt `@color/line` und pinnt API 29/34; `WorkbenchThemeTest`/`WorkbenchLayoutPolicyTest`/`AppButtonPolicyTest`), `7dd4c5e` (`ToastStrip`/`ToastStripPolicy` + Tests gelöscht, `Toasts` reine System-Toast-Fassade, Host-Felder/`toastStripText` aus IME/Workbench entfernt, `toast_strip_*` aus beiden `colors.xml`, `OWNED_COLOURS = { recording_pulse_red }`; Q6-komprimierte Texte `voice_keyboard_hint`, `ime_leftover_discarded`, `config_*_failed` ohne Cause, `ime_stt_*`, `ime_rescue_saved`, `failureText`/`rescueText` (Kurzlabel + technische Ursache nur ins Log), `ToastTextPolicyTest`, `SttFailureTextTest`/`ImeCompletedHandoverTest` umgestellt; #277-Hide-Bedingung unverändert), Doku-/Screenshots-/Treiber-Commit (FEATURES-Satz + Korrekturen Z. 14/210-211, design/ui/README, ARCHITECTURE, CONVENTIONS Z. 80/84/195, DECISIONS #333, foundations/ime-field/session-lifecycle/state/pitfalls-Ablösevermerke, HISTORY-Eintrag; `scripts/screenshots_driver.py` konservative Toast-Wartezeiten 3.2 s/3.2 s/7.5 s + `wait_toast_gone()`/`assert_no_toast()`-Gate im `capture()` mit Emulator-Selbstprobe; `docs/img/` 32 PNGs/16 Zustände + 8 dunkle `phoneScreenshots/`).
- **Verifikation:** Zielklassen grün; volle Suite `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` grün (1755 Tests: app 1359/0/12 skipped, core 341/0, analyzer 55/0; Lint „No issues found."); `assembleRelease` warnungsfrei; `check-docs.py`, `check_docs_test.py`, `check-ui-mockup.py`, `check_ui_mockup_test.py` je Exit 0; Grep-Gate Code (`ToastStrip|ToastStripPolicy|toast_strip|toastStrip` in `app/src`/`scripts`) 0 Treffer, Prosa-Gate nur historische/abgelöste Zeilen; `python3 -m py_compile scripts/screenshots_driver.py`; Emulator-Lauf `scripts/screenshots.sh --serial emulator-5556 --out docs/img` Exit 0 (Gate-Selbstprobe positiv/negativ, 32 PNGs 1080×2400 + Manifest, 8 dunkle Store-Shots byte-identisch, Sichtprüfung ohne Toast); pre-push-Hook aktiv.
- **Update:** [state/ime-field.md](state/ime-field.md) (#333-Abschnitt), [state/workbench.md](state/workbench.md) (#333-Abschnitt), [STATE.md](STATE.md) (Statuszeile + Pending #333), [HANDOFF.md](HANDOFF.md) (#333-Eintrag), [decisions/foundations.md](decisions/foundations.md) (#333-Entscheidung), [decisions/ime-field.md](decisions/ime-field.md), [decisions/session-lifecycle.md](decisions/session-lifecycle.md), [decisions/index.md](decisions/index.md), [state/index.md](state/index.md), [index.md](index.md) (Zähler: decisions 294, state 147; foundations 23, ime-field 29, workbench 40), [HISTORY.md](HISTORY.md) (abgelöste #219/#222/#314-Q2-Entscheide), [CONVENTIONS.md](CONVENTIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [DECISIONS.md](DECISIONS.md), [pitfalls/ime-field.md](pitfalls/ime-field.md), [pitfalls/workbench.md](pitfalls/workbench.md) („None Yet"-Historie mit #333-Ablösehinweis), [state/build-release.md](state/build-release.md) (historische Toast-Strip-Zeilen markiert), [design/ui/README.md](../design/ui/README.md), [FEATURES.md](../FEATURES.md) (#333-Satz, Korrektur Z. 14, Z. 219-Satz entfernt).
- **No change:** Version/Tag/Release, [DOMAIN.md](DOMAIN.md), [PITFALLS.md](PITFALLS.md), [README.md](../../README.md), `docs/index.html`, `docs/help.html` (außer Platzhaltertexten in Commit `38fe761`), `docs/design/ui/workbench.html`/`.sketch` (Platzhaltertexte in `38fe761`), Seed/Skill; kein `owner-verdict` gesetzt, Issue nicht geschlossen (Orchestrator).

## 2026-12-24 — #319 ImeThemeTrace aufgeräumt, Issue geschlossen (closing)

- **Pipeline/Closing:** Frage-Sieb ohne Owner-Fragen (Ride-on — F1–F3 planner-decidable mit Antwortvorschlag), Plan-Review Runde 1/5 approved (3 non-blocking), Code-Review Runde 1/5 approved (3 non-blocking), Post-Flight erzwungen grün (1769 Tests/0 Fehler/12 skipped, Lint „No issues found.", vier Doku-Gates grün). Commits `53eb4a7` (Code+Tests), `e00248c` (Doku), Closing-Commit; Issue mit diesem Commit geschlossen (autonom schließbar), Pipeline-State archiviert; keine superseded Tickets.
- **Update** [state/ime-field.md](state/ime-field.md) — #319-Abschnitt um Pipeline/Closing ergänzt; [STATE.md](STATE.md) — Statuszeile auf GESCHLOSSEN (closing), Pending-Eintrag #319 abgehakt, Shipped-work-Zähler an [state/index.md](state/index.md) angeglichen (ime-field 28, build-release 26); [HANDOFF.md](HANDOFF.md) — #319-Eintrag auf GESCHLOSSEN (closing).
- **No change**: `docs/FEATURES.md`, Version/Tag/Release, Screenshots, `owner-verdict`, [index.md](index.md), [state/index.md](state/index.md), [ARCHITECTURE.md](ARCHITECTURE.md), [DECISIONS.md](DECISIONS.md), [PITFALLS.md](PITFALLS.md), [DOMAIN.md](DOMAIN.md), [HISTORY.md](HISTORY.md).

## 2026-12-24 — #319 ImeThemeTrace aufgeräumt (Pre-Close-Persistenz)

- **Umsetzung:** `service/ImeThemeTrace.kt` auf Modus + die neun Farbrollen reduziert: `divider`/`sample`/`raster` gelöscht (keine Bitmap-Allokation mehr), `listDivider=`-Feld und `base:`-Block (Welle-0-Sonde gegen `Theme.DeviceDefault.DayNight`) entfernt, Imports bereinigt (inkl. des sonst ungenutzten `android.view.ContextThemeWrapper`-Imports), `argb()` via `String.format(Locale.ROOT, "#%08X", value)`, KDoc auf Modus + Farbrollen eingedampft. `PolishedVoiceInputIME.onConfigurationChanged` loggt `uiContext ?: this` (Muster `applyAlpha`), `onCreate` bleibt beim Service-Kontext. `ImeThemeTest` um Negativ-Pins, Locale-Test (`Locale.GERMANY`, `finally` restauriert) und Theme-Quell-Test (Wrapper-`Theme_Material` + Fallback ohne Input-View) erweitert. Keine Verhaltensänderung an der Tastatur.
- **Verifikation:** Zieltest `ImeThemeTest` (`--rerun-tasks`), `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache`, `assembleRelease`, vier Doku-Gates (`check-docs.py`, `check_docs_test.py`, `check-ui-mockup.py`, `check_ui_mockup_test.py`) und pre-push grün.
- **Update** [state/ime-field.md](state/ime-field.md) — neuer Abschnitt `#319`, #314-Welle-0-Bullet auf den Trace-Stand korrigiert; [state/index.md](state/index.md) (ime-field 27 → 28 sections); [index.md](index.md) (state 144 → 145 sections); [STATE.md](STATE.md) — Statuszeile + Pending-Eintrag `#319`; [HANDOFF.md](HANDOFF.md) — neuer Tageseintrag.
- **No change**: `docs/FEATURES.md` (nicht user-visible), Version/Tag/Release, `owner-verdict`, Screenshots, [ARCHITECTURE.md](ARCHITECTURE.md), [DECISIONS.md](DECISIONS.md), [PITFALLS.md](PITFALLS.md), [DOMAIN.md](DOMAIN.md), [HISTORY.md](HISTORY.md), `decisions/ime-field.md`/`pitfalls/ime-field.md` (Messbefund bleibt gültig).

## 2026-12-24 — #329 Owner nimmt ab („Passt, ich habe es mir gerade angeschaut, das ist abgenommen."), Issue geschlossen (closing)

- **Owner-Verdikt (2026-12-24):** #329 ist am OnePlus 7T (Wireless-ADB `10.8.0.28:38921`, Release 1.8.0/10800, `lastUpdateTime` 2026-12-24 12:18:27) abgenommen; `owner-verdict`-Label entfernt, Issue mit diesem Commit geschlossen (closing), Pipeline-State archiviert. Pipeline: Ride-on (leeres Frage-Sieb), Plan-Review Runde 1/5 approved (4 non-blocking), Code-Review Runde 3/5 approved (B1 Tablet-Nachweis per DecorView-Hash-Neuerstellung), Post-Flight erzwungen grün (1766 Tests/0 Fehler, Lint sauber, Doku-Gates grün).
- **Update** [state/settings.md](state/settings.md) — Abschnitt `#329`: Owner-Verdikt, Pipeline-Ergebnis, Schließung; [STATE.md](STATE.md) — Statuszeile, Pending-Eintrag #329 auf GESCHLOSSEN (`[x]`) und Device Notes (Pixel 10a, A03, OnePlus 7T 1.8.0/10800); [HANDOFF.md](HANDOFF.md) — #329-Paragraph auf ABGENOMMEN/GESCHLOSSEN und Closing-Details.
- **No change**: Code, `docs/FEATURES.md` (Satz bereits mit der Umsetzung ergänzt), Version, Screenshots, [index.md](index.md), [state/index.md](state/index.md), [ARCHITECTURE.md](ARCHITECTURE.md), [DECISIONS.md](DECISIONS.md), [PITFALLS.md](PITFALLS.md), [HISTORY.md](HISTORY.md), die Theme-Konzepte außer state/settings — keine neuen Konzepte oder Strukturänderungen, Zähler unverändert (settings 10 sections).

## 2026-12-23 — #318 Robolectric-Pins für OxygenOS-Theme-Wrapper und opake Tastaturwurzel, Issue geschlossen (closing)

- **Umsetzung:** `ImeThemeTest` um drei Pins erweitert: frischer `ContextThemeWrapper` pro `onCreateInputView()` (nicht der Service-Kontext), `applyAlpha()` liest den Vordergrund aus `uiContext` (PAUSED-`PauseIndicatorDrawable` gegen kontrastierendes Wrapper-Theme), statischer Pin auf `?android:attr/colorBackground` und `ime_root` in beiden Layouts (`layout/` + `layout-land/`). Commit `9da385d`; Plan klassifizierte `trivial`, Pipeline-Bypass, direkte Umsetzung. #319 bleibt eigenständig offen.
- **Verifikation:** Zieltest `ImeThemeTest` (`--rerun-tasks`) grün; volle Suite `./gradlew test lintDebug --rerun-tasks` grün; `assembleRelease` grün; pre-push grün (Doku-/Mockup-Gates grün).
- **Update** [state/ime-field.md](state/ime-field.md) — Abschnitt `#318`; [STATE.md](STATE.md) — Statuszeile + Pending-Eintrag `#318`; [state/index.md](state/index.md) (ime-field 27 sections); [index.md](index.md) (state 144 sections).
- **No change**: Code außer `ImeThemeTest.kt`, Layouts, Version, `docs/FEATURES.md`, [HANDOFF.md](HANDOFF.md), [ARCHITECTURE.md](ARCHITECTURE.md), [DECISIONS.md](DECISIONS.md), [PITFALLS.md](PITFALLS.md), [HISTORY.md](HISTORY.md) — keine neuen Konzepte oder Strukturänderungen.

## 2026-12-23 — #324 Owner bestätigt Play-Console-Upload (auf Google Play „in review"), Issue geschlossen (closing)

- **Owner-Bestätigung (2026-12-23):** die 8 dunklen `phoneScreenshots/` (`1-ime-recording`, `2-workbench`, `3-workbench-recovery`, `4-settings`, `5-settings-prompts`, `6-settings-advanced-config`, `7-settings-output`, `8-workbench-raw-open`) sind in die Play Console hochgeladen und stehen auf Google Play **„in review"**; kein offener Upload mehr, kein `owner-verdict`-Label, Issue mit diesem Commit geschlossen (closing; Schließung macht der Orchestrator).
- **Update** [state/build-release.md](state/build-release.md) — Abschnitt `#324`: Upload-Bestätigung („in review") + Closing, Owner-Asides-Status und v1.8.0-Scope-Zeile nachgezogen; [STATE.md](STATE.md) — Statuszeile und Pending-Eintrag #324 auf BESTÄTIGT/GESCHLOSSEN (closing); [HANDOFF.md](HANDOFF.md) — #324-Paragraph auf Owner-Upload bestätigt/„in review"/geschlossen gesetzt, offene Owner-Upload-Aufgabe entfernt.
- **No change**: Code, Screenshots, fastlane, Version, FEATURES.md, [index.md](index.md), [state/index.md](state/index.md), [ARCHITECTURE.md](ARCHITECTURE.md), [decisions/build-release.md](decisions/build-release.md), die übrigen Konzepte — keine neuen Konzepte oder Strukturänderungen, Zähler unverändert (build-release 26 sections).

## 2026-12-23 — #331 Minor-Release 1.8.0 (10800) ausgeliefert, Pre-Close-Persistenz

- **Release:** Bump `84d5ce2` (`versionCode 10800`/`versionName 1.8.0` + Whatsnew 478 Zeichen), static `GIT_HASH`-Pin `7730813` (Fallback `84d5ce2`), annotierter Tag `v1.8.0` auf `84d5ce2`, `main` + Tag gepusht (pre-push grün); Minor statt Patch wegen #327 (neue user-facing Ducking-Option, Default OFF = Pause). Scope seit v1.7.4: #327, #322, #324 (Doku/Screenshots, Upload noch offen), #328 (geschlossen), #248/#315/#326 (Doku/Verifikation). CI: `build.yml` `51432311012` grün auf `7730813`; `release.yml` `51433757564` (Job `158933140259`, 452 Log-Zeilen) grün — `Validating tracks: 'alpha'`, `Successfully committed 02065511347221192112`, 0 `##[warning]`; `fdroid-apk.yml` `51433757499` (368 Zeilen) grün, 0 Warnungen; GitHub-Release `v1.8.0` (not draft) mit AAB 2,066,695 B + APK 2,737,469 B.
- **Geräte:** `adb devices` zeigte Pixel 10a `68251JEA307489` und `d890cc9e`; `ANDROID_SERIAL=68251JEA307489 ./gradlew installRelease` → „Installed on 1 device.", BUILD SUCCESSFUL; `d890cc9e` blieb unangetastet.
- **Update** [state/build-release.md](state/build-release.md) — Abschnitt „v1.8.0 release"; [HANDOFF.md](HANDOFF.md) — 1.8.0-Release-Paragraph oben, #324 bleibt offen (Owner-Upload Play Console); [STATE.md](STATE.md) — Statuszeile, Pending-Eintrag #331, Device-Notes Pixel 10a auf 1.8.0/10800; [state/index.md](state/index.md) — build-release 26 sections.
- **No change**: [index.md](index.md), [ARCHITECTURE.md](ARCHITECTURE.md), [DECISIONS.md](DECISIONS.md), [PITFALLS.md](PITFALLS.md), [DOMAIN.md](DOMAIN.md), [HISTORY.md](HISTORY.md), die Theme-Konzepte außer state/build-release — keine neuen Konzepte oder Strukturänderungen.

## 2026-12-23 — #324 Closing-Vorbereitung: Owner-Asides, Review-Follow-ups (N3/N4), offene Owner-Upload-Aufgabe

- **Owner-Asides/Status:** Plan-Review auf Owner-Aside übersprungen (Plan-Kommentar `8006402865`), F6-Antwort Option 1 = 8-Shot-Reihenfolge („Eigener Vorschlag 8er"), „Ride on — to the end"; **Issue #324 bleibt OFFEN bis zum Play-Console-Upload der 8 `phoneScreenshots/` durch den Owner + Rückmeldung** (Schließbedingung = Owner-Aktion; nicht schließen, Pipeline nicht archivieren); Foldable-Set #328 bereits hochgeladen/geschlossen. Commits `0b473a5` + `2e287cb`; Code-Review Runde 1 approved (0 blocking, 5 non-blocking), unabhängige Post-Flight-Verifikation grün (`check-docs.py` 32 Einträge/0 Fehler, `check_docs_test.py` 27/27, `check-ui-mockup.py` 0 Fehler, `check_ui_mockup_test.py` 6/6, erzwungen `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` `BUILD SUCCESSFUL` 49/49 executed, Emulator/QEMU aufgeräumt, Working Tree clean, `origin/main == HEAD`).
- **Update** [CONVENTIONS.md](CONVENTIONS.md) — Owner-Projektrichtlinie (2026-12-23, persistent): `fastlane/metadata/android/en-US/images/phoneScreenshots/` stets 8 dunkle Shots mit möglichst breiter Funktionsabdeckung; [HANDOFF.md](HANDOFF.md) — #324-Paragraph mit offener Owner-Upload-Aufgabe/Schließbedingung; [STATE.md](STATE.md) — Statuszeile + offener Pending-Eintrag #324; [state/build-release.md](state/build-release.md) — #324-Abschnitt um Commits/Review/Post-Flight/Owner-Asides ergänzt, „(ab #324 ersetzt)" auf dem #156-5-Shot-Eintrag (N4); [decisions/build-release.md](decisions/build-release.md) — Owner-Richtlinie dauerhaft formuliert, „(ab #324 ersetzt)" auf dem #156-5-Shot-Eintrag (N4).
- **No change**: [index.md](index.md), [DECISIONS.md](DECISIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [PITFALLS.md](PITFALLS.md), [DOMAIN.md](DOMAIN.md), [HISTORY.md](HISTORY.md) und die übrigen Theme-Konzepte — keine neuen Konzepte oder Strukturänderungen, Zähler unverändert.

## 2026-12-23 — #328 Owner bestätigt Play-Console-Upload (Abschnitt „Foldables"), Issue geschlossen (closing)

- **Owner-Bestätigung (2026-12-23):** die drei Foldable-Shots sind in der Play Console im Abschnitt „Foldables" hochgeladen; kein offener Upload mehr, kein `owner-verdict`-Label, Issue mit diesem Commit geschlossen (closing; Schließung macht der Orchestrator).
- **Update** [state/build-release.md](state/build-release.md) — Abschnitt `#328`: Upload in der Foldable-Sektion der Play Console bestätigt, Issue geschlossen; [STATE.md](STATE.md) — Statuszeile und Pending-Eintrag #328 auf GESCHLOSSEN (closing); [HANDOFF.md](HANDOFF.md) — #328-Paragraph auf Owner-Upload bestätigt/geschlossen, „Nächste Session"-Zeile ohne #328.
- **No change**: Code, Screenshots, fastlane, Version, FEATURES.md, [index.md](index.md), [ARCHITECTURE.md](ARCHITECTURE.md), die übrigen Konzepte — keine neuen Konzepte oder Strukturänderungen.

## 2026-12-23 — #328 Foldable-Screenshot-Set (`--profile foldable`) umgesetzt, Console-Upload offen (Owner)

- **Umsetzung:** `scripts/screenshots.sh` neues `--profile phone|foldable` (AVD `Foldable_API_37`, Auto-Anlage nur Default-Name, `adb emu fold/unfold`, `wm size` 1840×1840/2208×1656/1080×1728, Cleanup-Resets, exakt-3-PNG-Verifikation mit Slot-Grenzen, Temp-Dir je Ziel bleibt); `scripts/screenshots_driver.py` `--resolution WxH` (Default 1080x2400), `IME_BUTTONS` entfernt (ID-Tap per `uiautomator dump --windows`), Multi-Display-`screencap -d`, Scroll-Fallback (`find_node_scrolled`), `mCurImeId=`/`mCurMethodId=`.
- **Artefakte:** 3 dunkle PNGs in `fastlane/metadata/android/en-US/images/foldableScreenshots/` (`1-foldable-1x1-ime-recording.png` 1840×1840, `2-foldable-4x3-workbench.png` 2208×1656, `3-foldable-10x16-settings.png` 1080×1728); Temp-Dirs `/tmp/foldable-shots-1x1.ptmQ6Q`, `/tmp/foldable-shots-4x3.HZ8Ieo`, `/tmp/foldable-shots-10x16.U81uT1`; `docs/img/` und `phoneScreenshots/` unberührt.
- **Verifikation:** Foldable-Lauf Exit 0; Phone-Regression 30 PNGs 1080×2400 + `manifest.json`; Doku-Gates + UI-Mockup + `./gradlew test lintDebug --rerun-tasks` grün; pre-push grün.
- **Update** [state/build-release.md](state/build-release.md) („#328"), [decisions/build-release.md](decisions/build-release.md), [DECISIONS.md](DECISIONS.md), [STATE.md](STATE.md), [HANDOFF.md](HANDOFF.md), [CONVENTIONS.md](CONVENTIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [pitfalls/build-release.md](pitfalls/build-release.md), [pitfalls/device-lab.md](pitfalls/device-lab.md), `.opencode/skills/public-docs/SKILL.md`; Zähler in [index.md](index.md), [state/index.md](state/index.md), [decisions/index.md](decisions/index.md), [pitfalls/index.md](pitfalls/index.md) (build-release 25/68/87, device-lab 30, Summen 293 decisions / 307 pitfalls / 143 state).
- **Offen:** Owner-Upload der 3 PNGs in den Foldable-Slots der Play Console + Bestätigung; kein `owner-verdict`-Label, kein Version-Bump, kein Release, kein `docs/FEATURES.md`-Satz.

## 2026-12-23 — #248 Closing-Persistenz (Play Adaptive Quality Tier 3 verifiziert, Follow-ups #328/#329/#330, Issue closing)

- **Closing (Pre-Close-Pattern):** Plan-Schließbedingung `autonom schließbar` erfüllt — Arbeit vollständig, Verifikation grün, keine Sub-Issues, keine Owner-Asides während der Pipeline; kein Code, kein Version-Bump, kein Release, kein `docs/FEATURES.md`-Satz (#248 wird mit diesem Commit geschlossen, die Issue-Lifecycle-Aktion macht der Orchestrator).
- **Update** [STATE.md](STATE.md) — Statuszeile: #248 verifiziert/persistiert/closing (`autonom schließbar`) mit Emulator-Belegen und Follow-ups; Pending-Eintrag #248 auf `[x]` ABGESCHLOSSEN (closing), #328/#329/#330 bleiben offen; Shipped-work-Zähler auf Ist-Stand (24/26/19/16/39/10/1/7).
- **Update** [DECISIONS.md](DECISIONS.md) — #248-Zeile im Abschnitt „Newest decisions" ergänzt (Build/Release-Router-Pflicht, Code-Review N5 nachgeholt).
- **Update** [HANDOFF.md](HANDOFF.md) — #248-Paragraph und die beiden „Was bleibt"-Stellen auf verifiziert/geschlossen (closing) umgestellt; offene Aufgaben bleiben nur #328/#329/#330 und die übrigen Watch-/Verdict-Punkte.
- **Update** [decisions/index.md](decisions/index.md) — Ist-Zählerstände nachgezogen (build-release 67, ime-field 58, session-lifecycle 32, stt-providers 37, workbench 40); [state/index.md](state/index.md) — build-release 24, ime-field 26, workbench 39; [index.md](index.md) — Bündel-Summen 292 decisions / 142 state.
- **No change**: [ARCHITECTURE.md](ARCHITECTURE.md), [CONVENTIONS.md](CONVENTIONS.md), [PITFALLS.md](PITFALLS.md), [DOMAIN.md](DOMAIN.md), [HISTORY.md](HISTORY.md) und die Theme-Konzepte außer den in `8e07111`/`b3d1738` bereits gepflegten (state/build-release, decisions/build-release) — keine neuen Konzepte oder Strukturänderungen.

## 2026-12-23 — #327 Owner-Verdikt „das Leisermachen während des Diktates funktioniert sehr gut": abgenommen und geschlossen

- **Owner-Verdikt (2026-12-23):** Ducking funktioniert am Gerät sehr gut; `owner-verdict`-Label entfernt, Issue mit diesem Commit geschlossen; Pipeline-State archiviert. Build `a680290` (1.7.4/10704) in place auf Pixel 10a, OnePlus 7T (wireless adb) und S5.
- **Update** [state/audio-pipeline.md](state/audio-pipeline.md) — Abschnitt `#327` auf abgenommen/geschlossen gesetzt (Verdikt, Commits, Geräte); [state/settings.md](state/settings.md) — Abschnitt `#327` auf abgenommen/geschlossen; [STATE.md](STATE.md) — Statuszeile, Verdikt-Queue und Pending-Eintrag #327; [HANDOFF.md](HANDOFF.md) — #327-Paragraph, veralteten #315-Offen-Hinweis aus dem #325-Paragraphen entfernt; [pitfalls/device-lab.md](pitfalls/device-lab.md) — Remote-Install über wireless adb am 7T + Termux-Grenzen.
- **No change**: [index.md](index.md), [ARCHITECTURE.md](ARCHITECTURE.md), die übrigen Konzepte — keine neuen Konzepte oder Strukturänderungen.

## 2026-12-23 — #322 Owner-Verdikt „fine": abgenommen und geschlossen

- **Owner-Verdikt (2026-12-23, „fine"):** die Geräte-Checkliste am Issue ist durch; `owner-verdict`-Label entfernt, Issue mit diesem Commit geschlossen; Pipeline-State archiviert.
- **Update** [state/settings.md](state/settings.md) — Abschnitt `#322` auf abgenommen/geschlossen gesetzt; [STATE.md](STATE.md) — Statuszeile, Verdikt-Queue und Pending-Eintrag nachgezogen; [HANDOFF.md](HANDOFF.md) — #322-Paragraph auf abgenommen/geschlossen gesetzt.
- **No change**: [index.md](index.md), [ARCHITECTURE.md](ARCHITECTURE.md), die übrigen Konzepte — keine neuen Konzepte oder Strukturänderungen.

## 2026-12-23 — #322 Hinweis-Abstände in Output Control und Advanced

- **Umsetzung:** `app_wrap_hint` `layout_marginTop="4dp"` (8dp gesamt unter dem 4dp-`marginBottom` des Forget-Wrappers), `wrap_width_hint` `layout_marginBottom="8dp"`, `config_hint` in Advanced `layout_marginTop="4dp"` (8dp gesamt unter `config_import`); `AppButtonPolicyTest` um den Output-Control-Pin erweitert und den Advanced-Pin auf 8dp vor dem Hint umbenannt; `docs/img/` per `scripts/screenshots.sh --out docs/img` neu gezogen.
- **Update** [state/settings.md](state/settings.md) — Abschnitt „#322"; [CONVENTIONS.md](CONVENTIONS.md) — AppButton-Bullet (Pins: Hint-Abstände); [FEATURES.md](../FEATURES.md) — #314-Satz um die 8dp-Hinweisabstände verlängert; [STATE.md](STATE.md) — Statuszeile + Pending-Eintrag #322; [HANDOFF.md](HANDOFF.md) — #322-Paragraph mit Tester-Checkliste; [state/index.md](state/index.md) — 9 sections.
- **No change**: [index.md](index.md), [ARCHITECTURE.md](ARCHITECTURE.md), die übrigen Konzepte — keine neuen Konzepte oder Strukturänderungen.

## 2026-12-23 — Patch-Release 1.7.4/10704 ausgeliefert (#325)

- **Release:** Bump `b5e6ba6` (`versionCode 10704`/`versionName 1.7.4` + Whatsnew 394 Zeichen), Pin `7edcdf1`, Tag `v1.7.4` auf dem Bump; `build.yml` `51197447903` grün, `release.yml` `51198880207` grün (Play Alpha `Successfully committed 12514311846422005327`, `Validating tracks`, 0 Warnungen), `fdroid-apk.yml` `51198880249` grün; GitHub-Release `v1.7.4` (latest) AAB 2.065.132 B + APK 2.734.401 B.
- **Geräte:** Pixel 10a `68251JEA307489`, A03 `R7SRB06XF5K`, OnePlus 7T `f6de166c` alle in place auf 1.7.4/10704 (dumpsys). **F-Droid:** API am 2026-12-23 noch 1.6.2 (10602).
- **Update** [state/build-release.md](state/build-release.md) — Abschnitt „v1.7.4 release"; [STATE.md](STATE.md) — Statuszeile + Pending-Eintrag #325; [HANDOFF.md](HANDOFF.md) — Release-Paragraph; Release-Issue #325 geschlossen.
- **No change**: [index.md](index.md), [ARCHITECTURE.md](ARCHITECTURE.md), die übrigen Konzepte — keine neuen Konzepte oder Strukturänderungen.

## 2026-12-23 — #317 Owner-Verdikt „pass": abgenommen und geschlossen

- **Owner-Verdikt (2026-12-23, „pass"):** die Geräte-Checkliste am Issue (Pixel-10a-Titel-Check hell+dunkel inkl. Help, Tastatur-Check der vier Eingabe-Screens auf Pixel/A03/7T, A03/7T-Gegencheck „wie heute / wie Workbench") ist durch; `docs/FEATURES.md`-Satz ergänzt, `owner-verdict`-Label entfernt, Issue mit diesem Commit geschlossen; Pipeline-State archiviert.
- **Update** [FEATURES.md](../FEATURES.md) — Satz zu #317 oben eingefügt; [state/settings.md](state/settings.md) — Abschnitt `#317` auf abgenommen/geschlossen gesetzt; [STATE.md](STATE.md) — Statuszeile, Verdikt-Queue und Pending-Eintrag nachgezogen; [HANDOFF.md](HANDOFF.md) — #317-Paragraph auf abgenommen/geschlossen gesetzt.
- **No change**: [index.md](index.md), [ARCHITECTURE.md](ARCHITECTURE.md), die übrigen Konzepte — keine neuen Konzepte oder Strukturänderungen.

## 2026-12-22 — #317 Code-Review Runde 1: B1/B2 behoben (FrameLayout-Insets-Root um die ScrollView)

- **Review-Befund (blocking):** B1 — das `revealFocused`-Hilfsmittel rechnete mit falschem Viewport (`visibleTop = scrollY` statt `scrollY + paddingTop`, `visibleBottom = scrollY + height − paddingTop − paddingBottom`) und war ungetestet; B2 — padding-bewusste Arithmetik lief nur bei Insets-Dispatch, der Caret-Pfad beim Tippen (`TextView.bringPointIntoView` → `ScrollView`-Bring-into-view, `computeScrollDeltaToGetChildRectOnScreen` ohne Padding) blieb blind → in den wachsenden mehrzeiligen Prompt-Feldern verschwand der Caret unter der Tastatur (Regression auf A03/7T).
- **Fix (Commit `2b8fefa`):** R2-N1-bevorzugte Struktur — die fünf scrollbaren Screens haben einen gepolsterten `FrameLayout`-Root (`*_root`), die `ScrollView` liegt `match_parent` darin und schrumpft auf den echten Viewport; Fokus- und Caret-Bring-into-view rechnen gegen die richtige Höhe. `ActivityInsets.revealFocused` und der falsche KDoc/Pitfall-Text sind ersatzlos gelöscht; Extension heißt `Activity.applyActivityInsets` (N2, kein Namenskonflikt mit `WorkbenchActivity.applyEdgeToEdgeInsets`). Layout-Lint `MergeRootFrame`/`UselessParent` an den fünf Roots mit Grund `tools:ignore` unterdrückt (der Root existiert genau für das Laufzeit-Insets-Padding); `HelpActivity` bleibt direkt auf `help_webview` (WebView respektiert Padding).
- **Tests:** `ActivityInsetsTest` 6 (Idempotenz-Pure-Test durch Boden-Negativfall „Nav > IME" ersetzt, N1; neuer Robolectric-Test: gepolsterter `FrameLayout`-Root → `ScrollView` schrumpft auf `height − paddingTop − paddingBottom`, `requestChildRectangleOnScreen` scrollt ein Feld aus dem IME-Bereich exakt auf die Tastaturkante); `SettingsInsetsTest` 12 (SDK 34/35) prüft zusätzlich die FrameLayout→ScrollView-Struktur und die vier Dispatch-Schritte.
- **A03-Probe (Android 13, B2):** Prompts → `system_prompt`, Tastatur offen, im Text 12 Zeilenumbrüche + Text getippt: Caret (`zzline-end`) bleibt sichtbar direkt über der Polished-IME (Keyboard-Frame `[0,1244][720,1600]`, Feld-Viewport `[32,48][688,1244]`), kein Verdecken; Settings-Draft danach per `am force-stop` verworfen (nichts persistiert).
- **Verifikation:** Zielklassen `--rerun-tasks` grün (6 + 12), volle Suite `--rerun-tasks` grün (1743 Tests, 0 Fehler, 12 skipped), `lintDebug` „No issues found.", `assembleRelease` warnungsfrei, Doku-/Mockup-Gates grün, pre-push grün; CI `build.yml` `51189041996` (2b8fefa) grün. Screenshots neu gezogen (Commit `83c0963`, 30 PNGs + `manifest.json` 30 Einträge, Settings/Prompts/Help weiterhin korrekt). Release auf den angeschlossenen Geräten: Pixel 10a `68251JEA307489`, A03 `R7SRB06XF5K` und OnePlus 7T `f6de166c` (beim finalen Install angeschlossen, alle drei `Installed on 1 device.`). N3 entfällt (Hilfsmittel gelöscht).
- **Update** [CONVENTIONS.md](CONVENTIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [DECISIONS.md](DECISIONS.md), [decisions/foundations.md](decisions/foundations.md), [pitfalls/foundations.md](pitfalls/foundations.md), [state/settings.md](state/settings.md), [STATE.md](STATE.md), [HANDOFF.md](HANDOFF.md) — Endmechanismus (FrameLayout-Root + ScrollView `match_parent`, `applyActivityInsets`), Testzahlen 6/12/1743, A03-Caret-Probe.

## 2026-12-22 — #317 Edge-to-Edge-Insets für die sechs Settings-/Help-Screens, Screenshots neu gezogen

- **Umsetzung** (Commit `87f6ee5`): neuer gemeinsamer `ui/ActivityInsets` (Workbench-Muster #169: `WindowCompat.setDecorFitsSystemWindows(window, false)`, Root-Padding aus der XML-Basis, `systemBars`/`displayCutout`/`ime` pro Seite `max`, kein SDK-Gate) + Extension `Activity.applyEdgeToEdgeInsets(root, onInsetsApplied)`; sechs Activities verdrahtet (`SettingsActivity`, `ProvidersActivity`, `PromptsActivity`, `OutputControlActivity`, `AdvancedActivity`, `HelpActivity`), Root-IDs in den fünf ScrollView-Layouts (`settings_root`, `advanced_root`, `output_control_root`, `prompts_root`, `providers_root`), Help auf `help_webview`; die vier Eingabe-Screens rufen im `onInsetsApplied`-Hook `ActivityInsets.revealFocused` (padding-bewusste Arithmetik, R2-N1: `ScrollView`-Bring-into-view ignoriert Padding). Workbench/`WorkbenchInsets`/Manifest unverändert; die drei transparenten Hilfs-Activities ohne Insets. Tests: `ui/ActivityInsetsTest` 5, `ui/SettingsInsetsTest` 12 (SDK 34/35).
- **Screenshots** (Commit `3dd80ae`): `bash scripts/screenshots.sh --out docs/img` — 30 PNGs (15 Zustände × hell/dunkel) + `manifest.json` (30 Einträge, byte-gleich neu geschrieben); Settings (Übersicht + vier Kategorien) und Help zeigen Titel/Inhalt unter der Statusleiste; Fastlane-Shots unberührt, #324 nicht angefasst.
- **Verifikation:** Zielklassen und volle Suite `--rerun-tasks` grün (1742 Tests, 0 Fehler, 12 skipped), `lintDebug` „No issues found.", `assembleRelease` warnungsfrei, Doku-/Mockup-Gates grün (0 Fehler, 27/27, 6/6), pre-push grün; CI `build.yml` für `87f6ee5` im ersten Anlauf rot an einem unabhängigen Flake (`VoiceSessionControllerTest` „focus is released when the recording transitions to PROCESSING", Zustand noch nicht PROCESSING), Rerun grün; `3dd80ae`-Lauf grün. AVD-Spotcheck `Medium_Phone_API_29`/`_API_30`: Settings/Advanced/Help Titel unter der Statusleiste, kein Doppelabstand, Statusleiste opak wie Workbench. Release auf Pixel 10a `68251JEA307489` und A03 `R7SRB06XF5K` installiert (OnePlus 7T `f6de166c` nicht angeschlossen); Tastatur-Fokus-Sonde auf A03 (Android 13): `llm_model` (unten) verschob sich beim IME-Öffnen von `[32,1158][688,1221]` auf `[32,1089][688,1152]` = sichtbarer Boden (`1600 − 48 − 400`), also über der Tastatur.
- **Update** [CONVENTIONS.md](CONVENTIONS.md) — Activity-Insets-Vertrag (`ActivityInsets`, Workbench-Satz unverändert); [ARCHITECTURE.md](ARCHITECTURE.md) — Settings-/Subscreen-Zeilen + neue `HelpActivity`-Zeile, Screenshot-Datum `2026-12-22 in #317`; [decisions/foundations.md](decisions/foundations.md) + [DECISIONS.md](DECISIONS.md) — #317-Eintrag; [pitfalls/foundations.md](pitfalls/foundations.md) — Edge-to-Edge-/ScrollView-/Fokus-Fallstrick; [state/settings.md](state/settings.md) — Abschnitt `#317`; [state/ime-field.md](state/ime-field.md) — Querverweis an der Pixel-Beobachtung; [state/index.md](state/index.md) 8 sections, [decisions/index.md](decisions/index.md) 21 entries, [pitfalls/index.md](pitfalls/index.md) 15 entries; [STATE.md](STATE.md) + [HANDOFF.md](HANDOFF.md) — #317 umgesetzt, Owner-Gerätecheck offen (`owner-verdict`).
- **Offen:** Pixel-10a-Check (hell + dunkel, Porträt + Landscape, inkl. Help), Tastatur-Check der vier Eingabe-Screens auf Pixel 10a + A03 + 7T (hell + dunkel), A03/7T-Gegencheck „wie heute / wie Workbench"; danach `docs/FEATURES.md`-Satz, `owner-verdict` entfernen, schließen. Kein Version-Bump/Release.

## 2026-12-22 — #323 Veraltete Farb-/Theme-Aussagen in KDoc und docs/ai nachgezogen

- **Update** [CONVENTIONS.md](CONVENTIONS.md) — Alpha-Schwelle ≥ 0x80 für den IME-Scrollbalken-Daumen im Q4-Kontext ergänzt (A03 `#CC8F8F8F`/0xCC, 7T/Pixel deckend).
- **Update** [decisions/ime-field.md](decisions/ime-field.md) — Q4-Zeile an [decisions/foundations.md](decisions/foundations.md) angeglichen (7T/Pixel deckend, A03 0xCC ≥ 0x80).
- **Update** [pitfalls/ime-field.md](pitfalls/ime-field.md) — `RAW_LITERAL_ALLOWED` enthält `ic_launcher_foreground.xml` + `ic_notification_mic.xml` (nicht leer); Zeilenverweis `ImeToastStripHost` auf `ui/ToastStrip.kt:174-190` korrigiert.
- **Update** [state/workbench.md](state/workbench.md) — Id `workbench_bar_top_line` → `raw_bar_top_line`.
- **Update** [STATE.md](STATE.md) + [HANDOFF.md](HANDOFF.md) — #323 closing/geschlossen, Commit `dbee26c`, Verifikation und Geräte-Install (Pixel 10a, A03; 7T nicht angeschlossen).
- **Umsetzung:** KDoc-/XML-/Doku-Korrekturen in `PolishedVoiceInputIME.kt`, `LanguageDropdownAdapter.kt`, `ToastStrip.kt`, `ime_scrollbar_thumb.xml` (Commit `dbee26c`); erzwungener Lauf `./gradlew test lintDebug --rerun-tasks` grün (1329 Tests, 0 Fehler, 12 skipped, Lint sauber), Doku-Gates grün, pre-push grün; kein Version-Bump/Release/FEATURES-Satz.
- **No change**: [index.md](index.md), [ARCHITECTURE.md](ARCHITECTURE.md), [DOMAIN.md](DOMAIN.md) — keine neuen Konzepte oder Strukturänderungen.

## 2026-12-21 — #316 Play-Console-Warnung als wrong-repo geklärt, Guard-Test ergänzt und geschlossen

- **Befund:** Play-Console-Warnung zu `setStatusBarColor`/`setNavigationBarColor` nennt Release `3020300 (3.2.3)` = `georgernstgraf/zazentimer` (Material 1.13.0, `enableEdgeToEdge()`), nicht `polished-recognition` (`10703`/`1.7.3`, Material-frei seit #61); Quelltext- und Dex-Scan 0 Treffer. Folge-Issue `georgernstgraf/zazentimer#295` angelegt.
- **Umsetzung:** neuer statischer `ui/EdgeToEdgeApiPolicyTest.kt` (6 Tests, Probes je Regel), Commit `ce87213`; `test lintDebug assembleRelease` erzwungen grün (app 1329/0, 12 skipped), Lint „No issues found.", Dex-Scan 0, Doku-Gates grün; kein Produktionscode/Version-Bump/Release/FEATURES-Satz.
- **Update** [pitfalls/build-release.md](pitfalls/build-release.md) — Pitfall zur Release-Namen-Zuordnung einer Play-Warnung; [state/build-release.md](state/build-release.md) — Abschnitt `#316` mit Beleg und Verifikation; [STATE.md](STATE.md) — Status #316 closing; [pitfalls/index.md](pitfalls/index.md) 86 entries, [state/index.md](state/index.md) 21 sections, [index.md](index.md) 305 pitfalls/127 sections.

## 2026-12-21 — #315 Audio-Fokus (Teil A von #313) umgesetzt, Owner-Gerätecheck offen

- **Update** [state/audio-pipeline.md](state/audio-pipeline.md) — #315: Audio-Fokus-Lebenszyklus am `VoiceSessionController`, Tests, Commits `b86ed37`/`04ac899`, Gerätecheck offen; Teil B verworfen.
- **Update** [decisions/audio-pipeline.md](decisions/audio-pipeline.md) — Entscheid Audio-Fokus (`AUDIOFOCUS_GAIN_TRANSIENT`, nur RECORDING, alle Controller-Aufnahmen, kein Schalter) + Owner-Verdikt „Teil B verworfen".
- **Update** [ARCHITECTURE.md](ARCHITECTURE.md) — `CaptureAudioFocus`-Rolle + Acquire im IME-Pfad; [CONVENTIONS.md](CONVENTIONS.md) — `audio/`-Layout um `CaptureAudioFocus` ergänzt; [STATE.md](STATE.md) + [HANDOFF.md](HANDOFF.md) — #315 Owner-Gerätecheck offen (`owner-verdict`); [state/index.md](state/index.md) 15 sections, [decisions/index.md](decisions/index.md) 31 entries.

## 2026-12-21 — #314 abgenommen und geschlossen (Wissenspersistenz vor dem Close)

- **Owner-Verdikt:** 2026-12-21 OnePlus 7T `f6de166c` + Samsung A03 `R7SRB06XF5K`, hell + dunkel — **abgenommen** (inkl. Live-Hell/Dunkel-Wechsel am 7T und Button-Review). Issue mit diesem Commit geschlossen, `owner-verdict`-Label entfernt; Plan-Kommentare 7902517214 (Wellen, §11/§12 optionale Hinweise) und 7917713929 (Folgeplan + Review-Hinweise), Schlussbericht 7919907126.
- **Follow-up umgesetzt und reviewed (`c0fd8d5`):** AppButton-Zweig A (`minWidth/minHeight=0dp` + 12dp Padding rundum, `app_button_bg` unverändert), vier Settings-Kategorie-Buttons auf `style="@style/AppButton"`, Kategorie-Beschreibungen `layout_marginTop=4dp` (N2, mit dem Build abgenommen — 4dp bleibt), Advanced `config_export` 8dp / `config_import` 4dp, Output-Control-Preset-Reihe 8dp `layout_marginStart`.
- **Geräte:** alle drei Geräte tragen den Follow-up-Build aus Quellcommit `c0fd8d5` — OnePlus 7T `f6de166c` SHA-256 `08f90da4…` (`lastUpdateTime` 2026-12-21 17:08:14), Samsung A03 `R7SRB06XF5K` `0f3c89ac…` (17:57:31), Pixel 10a `68251JEA307489` `0f3c89ac…` (17:57:37); die APK-Hashes sind build-spezifisch (7T-Rebuild `08f90da4…` vs. A03/Pixel-Rebuild `0f3c89ac…`, gleicher Quellcommit `c0fd8d5`).
- **Update** [HANDOFF.md](HANDOFF.md), [STATE.md](STATE.md) — #314 abgenommen/geschlossen (closing), Follow-up-Entscheidungen, Gerätestand aller drei Geräte.
- **Update** [state/settings.md](state/settings.md) — Owner-Abnahme 2026-12-21, #314 geschlossen; 4dp-Beschreibungsabstand nicht mehr vorläufig. [state/ime-field.md](state/ime-field.md) — Owner-Abnahme (inkl. Live-Wechsel am 7T), #314 geschlossen. [state/workbench.md](state/workbench.md) — Owner-Abnahme (Trennlinien, Share-Platzhalter, Preset-Abstände), #314 geschlossen.
- **Update** [decisions/foundations.md](decisions/foundations.md) — Button-Feinschliff-Entscheid Zweig A (Plattform-Minima 0dp, 12dp Padding, 4dp N2, Advanced-/Preset-Abstände) + Owner-Abnahme; [decisions/ime-field.md](decisions/ime-field.md) — Owner-Abnahme, `sources` um #314 ergänzt.
- **Update** [CONVENTIONS.md](CONVENTIONS.md) — AppButton-4dp-Vorläufigkeit → abgenommen; Owner-Workflow-Bullet „Endplanungsstand vor der Umsetzung“.
- **Update** [AGENTS.md](../../AGENTS.md) — Geräte-Install: Pixel 10a `68251JEA307489` in die bekannte Serial-Liste aufgenommen und Install auf alle angeschlossenen bekannten Geräte (Owner-Aside #314); Endplanungsstand-Bullet. **Drift** [state/stt-providers.md](state/stt-providers.md) — Pixel-Skip-Hinweis auf die heutige AGENTS.md-Aufnahme und den nachinstallierten Follow-up-Build korrigiert.
- **Drift (okf-check):** die 2026-12-21-Einträge #312 und #314 (Wellen 0–2) standen am Dateiende unter älteren Tagen und ließen `okf-check` mit „log.md dates are not newest-first“ scheitern; beide Blöcke an den Kopf der Datumsgruppe verschoben.

## 2026-12-21 — #312 Patch-Release 1.7.3 (10703) ausgeliefert

Bump `808ee4e`, Pin `fdc7531`, Tag `v1.7.3`; build.yml `50722565740`, release.yml `50723430813` (Play Alpha `Successfully committed 17741777125648208600`), fdroid-apk.yml `50723430821` grün; #310-Tag-Watch eingelöst (nur `[DEP0040]`/`[DEP0169]` im Play-Upload, kein `'track'`, neue Majors in beiden Logs); GitHub-Release AAB 2.059.050 B + APK 2.724.380 B; drei Geräte in place auf 1.7.3/10703; F-Droid noch 1.6.2 (10602). Details: HANDOFF.md, STATE.md, state/build-release.md.

## 2026-12-21 — #314 System-Theme statt eigener Palette (Wellen 0–2)

- **Update**: `CONVENTIONS.md` — Abschnitt „Contrast gates" durch „Farben gehören dem Betriebssystem" ersetzt (Ein-Zeilen-Regel, Allow-Liste, Tastatur-Theme, Regelwerk 1–7, Icon-Tint-Regel, Q1/Q4/Q2); UI-Patterns/Blink/Workbench/Hilfe/UnusedResources nachgezogen.
- **Update**: `decisions/foundations.md` (neuer Eintrag „Farben gehören dem Betriebssystem", löst Textpalette/3,0:1/ruhige Kontrolllinie/warme Palette ab), `decisions/ime-field.md` („Die Tastatur trägt das App-Theme", Welle-0-Befund, OxygenOS-Stale-Theme, löst Tag/Nacht-Palette/Dropdown-Farben ab).
- **Update**: `pitfalls/ime-field.md` (#44-Dropdown-Ursache neu gefasst: fehlendes IME-Theme, `setTheme` vor `super.onCreate`; neue OxygenOS-Stale-Theme-Falle mit frischem `ContextThemeWrapper`; Icon-Tint-Bullets auf `#FF000000` + Theme-Tint gezogen), `ARCHITECTURE.md` (IME-/Workbench-/Theme-Rollen), `STATE.md`, `state/ime-field.md`, `state/workbench.md`, `state/settings.md`, `HANDOFF.md`, `docs/FEATURES.md`-Satz.
- **Doku/Mockup**: `docs/design/ui/ime.html`, `workbench.html`, `workbench.css.sketch`, `README.md` (gelöschte Rollen → Theme-Rollen), `docs/help.html` (transparente Seitenfläche im App-Kontext). Welle-0-Sonde auf 7T/A03/Pixel 10a dokumentiert in den Issue-Kommentaren 7903990098, 7905761966, 7906093538.
- **Follow-up (Button-Feinschliff, 2026-12-21, Plan `plan-314-buttons.md`, Owner-Entscheid Zweig A):** vier Settings-Kategorie-Buttons auf `style="@style/AppButton"` + Beschreibungen `layout_marginTop="4dp"` (vorläufig, 4 vs. 8dp am Gerät); `AppButton` `minWidth/minHeight=0dp` + 12dp Padding allseitig + `includeFontPadding=false` (`app_button_bg` unverändert, kein `<inset>`); `activity_advanced.xml` `config_export` 8dp / `config_import` 4dp; `activity_output_control.xml` Preset-Reihe 8dp `layout_marginStart` auf `wrap_120`/`wrap_200`/`wrap_off`; neuer `ui/AppButtonPolicyTest.kt`; `CONVENTIONS.md`, `state/settings.md`, `state/workbench.md`, `STATE.md`, `HANDOFF.md`, `state/index.md` (N4: 7 sections), `docs/FEATURES.md`-Halbsatz, Screenshots `docs/img/` neu.

## 2026-12-21 — #310 CI-Action-Versionen auf Node 24

- **Workflow-Commit `6090031`:** 15 `uses:` auf minimale Node-24-Majors (`checkout@v5`, `setup-java@v5`, `setup-gradle@v5`, `cache@v5`, `upload-artifact@v6`, `action-gh-release@v3`, `upload-google-play@v1` mit `tracks: alpha`), `fetch-depth: 0` in `build.yml`/`release.yml`, `FORCE_JAVASCRIPT_ACTIONS_TO_NODE24` entfernt.
- **Verifikation:** `build.yml` Run `50719775374`/Job `156509096953` grün, `release.yml`-Dry-Run `50720068766`/Job `156510006349` grün — beide per REST-Job-Log (nicht leer), Warnungs-Grep 0 Treffer, Release-Liste vor/nach identisch; `fdroid-apk.yml` statisch + Watch `v*`-Tag; Geräte-Install in place. Kein Version-Bump/Release/FEATURES-Satz.
- **Update** [state/build-release.md](state/build-release.md) — neuer Abschnitt `#310`.
- **Update** [decisions/build-release.md](decisions/build-release.md) + [DECISIONS.md](DECISIONS.md) — Eintrag 2026-12-21.
- **Update** [pitfalls/build-release.md](pitfalls/build-release.md) — Versions-/`fetch-depth`-Nachzug + zwei neue Einträge (REST-Job-Log B2, Play-Upload-Restzeilen/`tracks` B1).
- **Update** [CONVENTIONS.md](CONVENTIONS.md) — Action-Policy als Kriterium (`runs.using: node24`, warnungsfreies Run-Log bis Play-Ausnahme).
- **Update** [ARCHITECTURE.md](ARCHITECTURE.md) — `action-gh-release@v3`, `tracks: alpha`, Action-Versionen im CI-Abschnitt.
- **Update** [HANDOFF.md](HANDOFF.md) + [STATE.md](STATE.md) — Status, Tag-Watch, Owner-Kandidatenhinweis.
- **Update** [index.md](index.md), [decisions/index.md](decisions/index.md), [state/index.md](state/index.md), [pitfalls/index.md](pitfalls/index.md) — Zähler.

## 2026-12-21 — #215 Follow-up closed

- **Owner verdict / closure:** 2026-12-21 — reopened #215 follow-up (OpenRouter `response_format` `verbose_json` → `json` fallback, persisted capability) closed on owner instruction; commits `3957cc0` + `4740828`; tests 1703/0, lint clean, release build clean, docs gates green, post-flight `test lintDebug --rerun-tasks` green; release installed on OnePlus 7T `f6de166c` (`lastUpdateTime=2026-12-21 02:18:34`) and A03 `R7SRB06XF5K` (`02:18:56`); tester checklist posted, `owner-verdict` removed.
- **Update** [STATE.md](STATE.md)/[HANDOFF.md](HANDOFF.md) — #215 follow-up closing/closed, device notes.
- **Update** [state/stt-providers.md](state/stt-providers.md) — follow-up marked closed, device facts.

## 2026-12-21 — #215 owner verdict and close

- **Owner verdict:** 2026-12-21 — #215 closed on owner instruction with a friendly closing comment to reporter `@Cheeks2184`; commits `bd400c1` (OpenRouter transcription fetch, typed model names, normalized base URL) + `ea981fe` (OpenRouter STT preset), tests/lint/release green (1626 tests, 0 failures), release installed on the OnePlus 7T.
- **Update** [STATE.md](STATE.md)/[HANDOFF.md](HANDOFF.md) — #215 closing/closed, pending list and open-verdict queue updated.
- **Update** [state/stt-providers.md](state/stt-providers.md) — #215 marked shipped/closed.
- **Update** [FEATURES.md](../FEATURES.md) — user-visible #215 entry (OpenRouter STT preset, transcription model fetch, typed model names with hint, automatic trailing slash).

## 2026-12-20 — #311 Patch release 1.7.2 (10702)

- **Release:** bump `966d497` (versionCode 10702 / versionName 1.7.2 + whatsnew-en-GB 193 chars), static GIT_HASH pin `a393269`, tag `v1.7.2` on the bump; main + tag pushed. Local forced `test lintDebug assembleRelease` (7m9s) and pre-push gates green.
- **CI:** build.yml `50622386234` green on `a393269`; release.yml `50623311750` green with Play Alpha `Successfully committed 08628938301725892795`; fdroid-apk.yml `50623311720` green; GitHub release `v1.7.2` (AAB 2,052,761 B + APK 2,711,844 B).
- **Devices:** Pixel 10a, A03 and OnePlus 7T all installed in place on 1.7.2/10702 (dumpsys verified). F-Droid API still suggests 10602 (1.6.2); 1.7.0/1.7.1/1.7.2 pickup pending (~3–5 days).
- **Update** [state/build-release.md](state/build-release.md) — v1.7.2 release section (bump, CI, devices, F-Droid watch); sections 19, [state/index.md](state/index.md).
- **Update** [STATE.md](STATE.md)/[HANDOFF.md](HANDOFF.md) — status, pending #311 done, F-Droid watch and device notes (all three on 1.7.2).

## 2026-12-20 — #308 Owner verdict and close

- **Owner verdict:** 2026-12-20 on the OnePlus 7T (`f6de166c`, release 1.7.1 installed with `install -r`): „perfect“. #308 closes with this commit.
- **Update** [STATE.md](STATE.md)/[HANDOFF.md](HANDOFF.md) — #308 owner-accepted and closing; pending/verdict queue updated.
- **Update** [state/ime-field.md](state/ime-field.md)/[state/workbench.md](state/workbench.md) — #308 owner verdict recorded.
- **Update** [FEATURES.md](../FEATURES.md) — user-visible #308 entry.

## 2026-12-20 — #308 IME upper row flex spacing, landscape one line, dropdown width, opaque pause ring

- **Code:** `PauseIndicatorDrawable.RING_ALPHA = 0xFF` (ring opaque; inner pulse/PAUSED/PROCESSING/tint-ignore unchanged). New shared `ui/LanguageDropdownLayout` (real row layout measured with `UNSPECIFIED` + 2-dp safety margin, background padding helper, `dropDownWidthPx`); `WorkbenchActivity` paint probe + local constants deleted, seam delegates to the helper. IME: `ime_row_top` = `ui/FlexRow` (no divider strokes, wrap-content `ime_row_head` with Workbench button + stage text), `ime_stage_text` wrap_content; `layout-land/ime_voice_input.xml` with ONE `FlexRow` (`flexWrap=false`, nine controls + stage), bottom buttons fixed 48×72 dp, `ime_row_buttons` absent (lint `InconsistentLayout` suppressed at both roots), `applyTranscriptMaxHeight` measures the single row once; language field = `AutoCompleteTextView` + shared `LanguageDropdownAdapter` over `ime_spinner_dropdown_item.xml` (`language_name` id, black/white, no trash), selection writes `settings.targetLanguage` (null for NONE); `ime_spinner_item.xml` and the Spinner listener removed; `silenceLangListener` only for the LLM checkbox.
- **Empirical cause (A03, 720 px, density 320, v1.7.1):** popup frame 332 px = rendered "LLM, keep language" (~278 px) + 24-dp label padding + background padding — zero slack; hence the #308 real-row measurement + margin.
- **Tests:** new `ImeLandscapeLayoutTest`, `ImeLanguageDropdownTest`, `ImeTopRowStateTest`, `LanguageDropdownLayoutTest`; updated `PauseIndicatorDrawableTest`/`ImeBlinkScopeTest` (`0xFF`), `LanguageDropdownWidthPolicyTest`, `WorkbenchActivityTest`; targeted classes + full suite + `lintDebug` + `assembleRelease` + the four docs/mockup gates green.
- **Update** [state/ime-field.md](state/ime-field.md)/[state/workbench.md](state/workbench.md) — #308 sections; theme counters ime-field 25, workbench 38; [state/index.md](state/index.md), [index.md](index.md) 259/302/125.
- **Update** [CONVENTIONS.md](CONVENTIONS.md)/[ARCHITECTURE.md](ARCHITECTURE.md)/[pitfalls/ime-field.md](pitfalls/ime-field.md) — IME top-row contract (#308), dropdown measurement rule, IME service-context row colours, zero-slack pitfall, missing-`ime_row_buttons` note; pitfalls ime-field 65.
- **Update** [decisions/ime-field.md](decisions/ime-field.md)/[decisions/workbench.md](decisions/workbench.md)/[DECISIONS.md](DECISIONS.md) — #308 entries + #304 annotation (ring opaque); decisions ime-field 55, workbench 33.
- **Update** [STATE.md](STATE.md)/[HANDOFF.md](HANDOFF.md) — status, pending #308 `owner-verdict`, sources. No version bump/release/screenshot run; `docs/FEATURES.md` left to issue close (Owner Workflow).
- **Update** `docs/design/ui/ime.html` — divider data-ids removed, FlexRow `space-between` + left-packed stage, ring CSS opaque.

## 2026-12-19 — #307 Patch release 1.7.1 (10701)

- **Release:** bump `865fabc` (versionCode 10701 / versionName 1.7.1 + whatsnew-en-GB 440 chars), static GIT_HASH pin `991ca09`, tag `v1.7.1` on the bump; main + tag pushed. Local `test lintDebug assembleRelease` and pre-push gates green.
- **CI:** build.yml `50548019981` green 10m8s; release.yml `50548020043` green with Play Alpha `Successfully committed 10640693184894375311`; fdroid-apk.yml `50548020020` green; GitHub release `v1.7.1` (AAB 2,049,228 B + APK 2,709,016 B).
- **Devices:** Pixel 10a, A03 and OnePlus 7T all installed in place on 1.7.1/10701 (dumpsys verified). F-Droid API still suggests 10602 (1.6.2); 1.7.0/1.7.1 pickup pending (~3–5 days).
- **Update** [state/build-release.md](state/build-release.md) — v1.7.1 release section (bump, CI, devices, F-Droid watch); sections 17, [state/index.md](state/index.md).
- **Update** [STATE.md](STATE.md)/[HANDOFF.md](HANDOFF.md) — status, pending #307 done, F-Droid watch and device notes (all three on 1.7.1).

## 2026-12-19 — #304 IME redesign: neutral bar, pulse only in the pause indicator's inner disc

- **Code:** new `PauseIndicatorDrawable` (24-dp viewport, static ring at 50 % foreground derived with `Paint.alpha = 0x80`, inner disc red/alpha pulse in RECORDING, foreground disc in PAUSED, ignores ImageView tint B1); `PolishedVoiceInputIME.applyUiState` swaps the drawable in RECORDING/PAUSED (IDLE/PROCESSING glyphs unchanged), `applyAlpha` reduced to the indicator (bar neutral, `rowTop`/`rowButtons` alpha 1, no button tint write, `applyAlpha()` at end of `applyUiState` for restored PAUSED); stale stacked KDocs replaced (N3).
- **Tests:** `ImeBlinkScopeTest` rewritten, `PauseIndicatorDrawableTest` (`RecordingCanvas` draw pins instead of `@GraphicsMode(NATIVE)` — a second Robolectric sandbox mode would lose the fork-wide CaptureThreadGuard; tint pins, F7 geometry), `ImePauseButtonLayoutTest` (XML pin), `PulseColorPolicyTest`/`PulseAlphaPolicyTest` updated.
- **Update** [state/ime-field.md](state/ime-field.md) — #304 section (F1–F8, verification, open owner check); section count 22.
- **Update** [CONVENTIONS.md](CONVENTIONS.md)/[ARCHITECTURE.md](ARCHITECTURE.md)/[pitfalls/ime-field.md](pitfalls/ime-field.md) — blink rule scope (#304 supersedes the #232 action-row scope), IME component note, tint-ignore + alpha-pin pitfalls; pitfall count 64.
- **Update** [decisions/ime-field.md](decisions/ime-field.md)/[DECISIONS.md](DECISIONS.md) — #304 entry + scope note on #232; [decisions/index.md](decisions/index.md) 54, [index.md](index.md) 257/301/97.
- **Update** [STATE.md](STATE.md)/[HANDOFF.md](HANDOFF.md) — #304 implemented + `owner-verdict` pending, sources, verdict queue.
- **Update** `docs/design/ui/ime.html`/`README.md` — neutral bar, pulsing ring indicator (Diktat + Pausiert cells), README pulse line.
- **Verifikation:** forced target classes, full suite, `lintDebug`, `assembleRelease`, four docs/mockup gates — see commit/pre-push. No version bump/release/screenshot run; `docs/FEATURES.md` deliberately left to issue close (Owner Workflow); #156 comment left for the later capture run (F8).

## 2026-12-19 — #305 Summary survives edits; re-polish in one LLM request

- **Code:** `DictationStore.updateRaw`/`updatePolished` behalten `summary` + `summaryLanguage` (nur `applyPolish` ersetzt/löscht; F2); `TranscriptionPipeline.PolishResult` + `polishWithSummary` (ein kombinierter Request mit sprachneutralem JSON-Contract, strikter Parser mit Unescaped-Newline-Normalisierung und N3-Blank-Antwort, exakt ein Fallback `polish`+`summarize` nur bei unparsebarer 2xx-Antwort, kein Fallback bei HTTP-/Gate-Fehlern F5, leerer Summary-Prompt = Plain-Polish + `summary = null`); `WorkbenchActivity`: `storedSummaryFor` + `summaryRunner` gelöscht, ein `polishRunner` liefert `PolishResult`, `polish()` schreibt einmal `applyPolish`. `finishTranscription` unverändert.
- **Update** [state/workbench.md](state/workbench.md) — #305-Abschnitt (A/B/F1–F5, Tests, Verifikation, offener Owner-Gerätecheck); #303/#302 auf abgenommen/geschlossen (N2); Abschnittszähler 32.
- **Update** [CONVENTIONS.md](CONVENTIONS.md)/[DOMAIN.md](DOMAIN.md)/[ARCHITECTURE.md](ARCHITECTURE.md) — #302-Q6-Summary-Regel amended (#305: keine Reuse, Edits behalten Summary, kombinierter Request/Fallback, N3), Summary-Zeile, `TranscriptionPipeline`-`PolishResult`/`polishWithSummary`, `WorkbenchActivity`-Seam, `PromptStore`-KDoc.
- **Update** [decisions/workbench.md](decisions/workbench.md)/[DECISIONS.md](DECISIONS.md) — #305-Eintrag (F1–F5, N1/N3) + Superseded-Notizen an #302 Q6 und #271; [decisions/index.md](decisions/index.md) 32, [index.md](index.md) 256/95→96.
- **Update** [STATE.md](STATE.md)/[HANDOFF.md](HANDOFF.md) — #305-Status/Pending/Offen, #303/#302 abgenommen/geschlossen, Verdict-Queue und Pending-Zeilen geradegerückt (N2).
- **Update** `docs/help.html` — Polish-Zeile (Summary bleibt), Summary-Absatz (jedes ✦ frisch, Edits/Promote/Sprachwechsel behalten sie, leerer Prompt schaltet ab).
- **Verifikation:** erzwungene Zielklassen (DictationStore/WorkbenchActivity/WorkbenchShare/TranscriptionPipeline), volle Suite `./gradlew test --rerun-tasks`, `lintDebug`, `assembleRelease`, vier Doku-Gates — siehe Commit/pre-push. Kein Version-Bump/Release/Screenshot-Lauf; `docs/FEATURES.md` bewusst nicht (Owner Workflow).

## 2026-12-19 — #303 Workbench-Verfeinerungen

- **Update** [state/workbench.md](state/workbench.md) — #303-Abschnitt (Porträt-Zweizeiligkeit/`raw_bar_row_line`, Dropdown-Breite/Policy/Seam/`items()`, Preview-Tipp ohne Tastatur, Chevron-only 32 dp `fitCenter`, Scrollbar `bothCollapsed`); Abschnittszähler auf 31.
- **Update** [CONVENTIONS.md](CONVENTIONS.md)/[ARCHITECTURE.md](ARCHITECTURE.md) — Leisten-Vollbreiten-Kind/Porträt-Regel, Dropdown-Breite inkl. Popup-Padding, Preview-Tipp ohne `requestKeyboard`, Chevron-only, Scrollbar-Regel.
- **Update** [decisions/workbench.md](decisions/workbench.md)/[DECISIONS.md](DECISIONS.md)/[STATE.md](STATE.md)/[HANDOFF.md](HANDOFF.md) — #303-Entscheidungen Q1–Q5, Status, offener gemeinsamer Gerätecheck (#303-Build); #298-Stand geradegerückt (geschlossen).
- **Update** [pitfalls/workbench.md](pitfalls/workbench.md) — Vollbreiten-Kind in `FlexRow`, `centerInside` skaliert nicht hoch, Popup-Background-Padding, `requestFocus`-Annahme.
- **Update** `docs/help.html`/`docs/design/ui/workbench.html`/`docs/design/ui/README.md` — Porträt-Zweizeiligkeit, Chevron-only, Preview-Tipp ohne Tastatur, Scrollbar-Regel, Dropdown-Breite, `raw_bar_row_line` im Abbild.

## 2026-12-19 — #302 Workbench-Verfeinerungen

- **Update** [state/workbench.md](state/workbench.md) — #302-Abschnitt (eine obere Leiste, Theme-Grund, Preview-Policy, Promote-Icon, Long-Press-Only, sprachunabhängige Summary, Copy/Share, rotierender Stern); Superseded-Notizen #279/#271/#295/#296.
- **Update** [CONVENTIONS.md](CONVENTIONS.md)/[ARCHITECTURE.md](ARCHITECTURE.md)/[DOMAIN.md](DOMAIN.md) — Workbench-Leiste, Preview-Policy, Summary-Regel, Copy/Share-Textentscheidung, Icons/Promote, Long-Press.
- **Update** [decisions/workbench.md](decisions/workbench.md)/[DECISIONS.md](DECISIONS.md)/[STATE.md](STATE.md)/[HANDOFF.md](HANDOFF.md) — #302-Entscheid Q1–Q12, Status, offener Gerätecheck, N1-Ausnahme.
- **Update** `docs/help.html`/`docs/FEATURES.md`/`docs/design/ui/workbench.html`/`docs/design/ui/README.md`/`.opencode/skills/public-docs/SKILL.md` — eine Leiste, Long-Press-Politur, kein Mistkübel, Summary/Copy/Share, Theme-Grund, tote Ids entfernt.
- **Update** [pitfalls/workbench.md](pitfalls/workbench.md) — #302-Nachtrag zur opaken Maske (eine obere Leiste, `?android:attr/colorBackground`, `assertWorkbenchMask`; `@color/surface` nur noch historisch) — Observed-Drift-Korrektur aus dem Code-Review.

## 2026-12-18 (#298 — Public-Docs-Skill, Screenshot-Automatisierung, statisches Doku-Gate)

- **Issue:** #298 (Unter-Issues #299/#300/#301, Commits `26418d2`/`3246551`/`6182700`/`6122445`/`984be38`/`51d37d5`) — Knowledge-Persistenz nach Umsetzung und Emulator-Verifikation; Issue bleibt offen (Owner-Abnahme/Closing beim Orchestrator).
- **Update** [CONVENTIONS.md](CONVENTIONS.md) — Public-Docs-Skill-Pointer, `StageHelpAssets` (nur `help.html` + `mastodon-demo.gif`), Screenshot-Automatisierung/Manifest, statisches Doku-Gate; **Drift korrigiert:** pre-push-Beschreibung auf die tatsächlichen Kommandos (`./gradlew test lintDebug` + `check-docs`/`check_docs_test`/`check-ui-mockup`/`check_ui_mockup_test`).
- **Update** [ARCHITECTURE.md](ARCHITECTURE.md) — GitHub-Pages-/Public-Docs-Sektion korrigiert und um Source-Matrix (Skill `public-docs`) sowie Script-Tabelle (`screenshots.sh`/Driver/Mock, `check-docs.py`, `check-ui-mockup.py`) erweitert.
- **Update** [DECISIONS.md](DECISIONS.md) + [decisions/build-release.md](decisions/build-release.md) + [decisions/index.md](decisions/index.md) — #298-Entscheidung (Skill/Screenshots/Gate, Owner-Entscheidungen), Zähler 63.
- **Update** [PITFALLS.md-Router unverändert] + [pitfalls/device-lab.md](pitfalls/device-lab.md) — Emulator-Audio (HDA statt virtio-snd, gRPC `injectAudio`, kein `adb root`, Provider-Feld-Verifikation/`hhttp://`). [pitfalls/build-release.md](pitfalls/build-release.md) — Logs nicht im Output-Dir, Checker-Manifest-Zustände, Legacy-Screenshot-Stand (#156) ersetzt die alte #154-Notiz; [pitfalls/index.md](pitfalls/index.md) Zähler 83/29.
- **Update** [state/build-release.md](state/build-release.md) + [state/index.md](state/index.md) + [STATE.md](STATE.md) + [HANDOFF.md](HANDOFF.md) — #298-Abschnitt, Status/Pending (Owner-Abnahme offen, #156 offen), Zähler 10/12.
- **Update** [index.md](index.md) — Theme-Zähler 255/300/95.
- **Update** [FEATURES.md](../FEATURES.md) — nutzersichtbarer Satz zu geprüfter Ein-Hilfe-Doku und reproduzierbarem Hell/Dunkel-Screenshot-Satz.
- **Update (Owner-Aside nachgereicht)** [STATE.md](STATE.md)/[HANDOFF.md](HANDOFF.md)/[state/build-release.md](state/build-release.md)/[decisions/build-release.md](decisions/build-release.md)/`STATE.md` #156-Zeile — erste Anwendung des `public-docs`-Skills (Screenshots/Manual/Sketches, z. B. #156) wartet auf die Erledigung der verbleibenden kleinen Workbench-Items; jetzt nicht ausführen.
- **Verifikation:** Skill-Skripte und Doku-Gate am Repo geprüft; `okf-check --root docs/ai` grün (siehe Commit).

## 2026-12-17 (#223 — Owner-Verdikt nachgereicht, Issue geschlossen)

- **Issue:** #223 (Import/Export Plaintext Config, `b6f5872`) auf Owner-Anweisung
  geschlossen — der Geräte-Check auf dem Alpha-Build ist passiert (der Alpha-Kanal war
  das Verifikationsvehikel #234; ausgeliefert in v1.6.0/10600 auf Play Alpha + F-Droid,
  2026-12-03). Close-Kommentar mit Verdikt und Commit-Verweis.
- **Update** [state/settings.md](state/settings.md) — #223-Überschrift + Owner-Check-Bullet
  auf „passed 2026-12-17, closed"; Quellen unverändert.
- **Update** [FEATURES.md](../FEATURES.md) — nachgetragener nutzersichtbarer Satz zum
  Config-Export/Import (fehlte seit der Umsetzung 2026-11-28).

## 2026-12-17 (#296 — Release 1.7.0/10700 ausgeliefert; CI-Test-Leak-Fix)

- **Release:** Bump `72f139c` (1.7.0/10700, Whatsnew 490 Zeichen), Tag `v1.7.0` auf dem Bump, static `GIT_HASH`-Pin `04f08c7`. `release.yml` `50026091136` grün (Play Alpha `Successfully committed 15504467083853329372`, GitHub-Release `v1.7.0` mit AAB 2.128.428 B + APK 2.800.950 B); `fdroid-apk.yml` `50026091126` grün.
- **CI-Test-Leak:** `50026074528` rot mit 164 Fehlschlägen („No space left on device"), Ursache war der neue #296-Test `VoiceSessionControllerTest > sessionCallerPackage is reset in beginRecording` ohne `cancel()` im `finally`; der Live-`AudioRecord` füllte das `PrivateTmp`-tmpfs des Runners und war auch der Grund für den OOM-Kill des Runner-Dienstes am 10:01 (Service am 17:24 neu gestartet). Fix `e229f2a`; Repro unter 2-GB-tmpfs (Suite grün, max. transient ~2 GB), `build.yml` `50106326770` grün in 7m44s.
- **Geräte:** Pixel 10a `68251JEA307489` und A03 `R7SRB06XF5K` auf `1.7.0`/`10700` in place installiert und per dumpsys verifiziert; 7T `f6de166c` nicht angeschlossen.
- **Update** [state/build-release.md](state/build-release.md)/[STATE.md](STATE.md)/[HANDOFF.md](HANDOFF.md)/[pitfalls/testing.md](pitfalls/testing.md) — v1.7.0-Abschnitt, Status/Pending/Device-Notes, Leak-Fallstrick.
- **F-Droid:** Seite am 2026-12-17 noch auf **1.6.2 (10602)** (added 2026-12-16); 1.7.0 (10700) Pickup erwartet ~3–5 Tage nach dem Tag (~2026-12-20/21).

## 2026-12-17 (#296 — Owner-Verdikt OK: #296 und #295 geschlossen; Minor-Release 1.7.0 vorbereitet)
- **Issue:** #296 abgenommen (Owner-Verdikt OK am Gerät) und geschlossen; `owner-verdict`-Label bleibt als Protokoll. #295 auf Owner-Anweisung als durch #296 abgedeckt geschlossen (formaler Sub-Issue-Link zu #296 gelöst, Close-Kommentar `superseded by #296`).
- **Update** [STATE.md](STATE.md)/[HANDOFF.md](HANDOFF.md)/[state/workbench.md](state/workbench.md) — #296 und #295 auf abgenommen/geschlossen.
- **Release:** Minor-Release 1.7.0/10700 vorbereitet.


## 2026-12-17 (#296 — Workbench-Feinschliff + Line-Wrap an der Auslieferungsgrenze)
- **Code:** flaches Share-Paar in beiden Leisten, `workbench_bar_share.xml`/`DividedRow`/`RowDividerPainter` gelöscht, `SharePair` 24-dp-`DrawableWrapper`, `FlexRow` ohne Striche, Spinner nach ✦; `TranscriptionPipeline` ungebrochen ohne `callerPackage`, `VoiceSessionController.sessionCallerPackage`/`wrapForDelivery`, `WorkbenchActivity.deliver`/`sharePayload` wrappen global genau einmal.
- **Update** [state/workbench.md](state/workbench.md) + [STATE.md](STATE.md) + [HANDOFF.md](HANDOFF.md) — #296-Abschnitt, Pending mit owner-verdict, Workbench-Zähler 30.
- **Update** [CONVENTIONS.md](CONVENTIONS.md)/[ARCHITECTURE.md](ARCHITECTURE.md)/[DOMAIN.md](DOMAIN.md) + [decisions/workbench.md](decisions/workbench.md) + [decisions/ime-field.md](decisions/ime-field.md) (Amendments #100/#81) + [DECISIONS.md](DECISIONS.md) — Wrap-Grenze, Q2, Leisten/Share/FlexRow.
- **Update** [FEATURES.md](../FEATURES.md) + [docs/help.html](../help.html) + `docs/design/ui/*` (Spinner-Position, Trennstriche raus).
- **Verifikation:** s. HANDOFF/#296-Abschnitt; Mockup-Check 52 data-ids/122 Layout-Ids, 0 Fehler.

## 2026-12-17 (#295 — Workbench-Design umgesetzt: Ein-Pillen-Raw, Seitenfarbe, Option A, Icons, Raw-Löschen, Tabellen-Icon)
- **Update** [STATE.md](STATE.md) — Statuskette + Pending #295 (Owner-Gerätecheck offen); Workbench-Abschnittszähler 29.
- **Update** [state/workbench.md](state/workbench.md) — #295-Abschnitt (Leisten/FlexRow/RowDividerPainter, Farben, Icons, raw_bar_trash, Design/Doku, offener Owner-Check); `sources` um #295; [state/index.md](state/index.md) 29 sections.
- **Update** [HANDOFF.md](HANDOFF.md) — #295-Kopfeintrag mit Umsetzung und offenem `owner-verdict`.
- **Update** [CONVENTIONS.md](CONVENTIONS.md) — WorkbenchIconButton 1.2× + Long-Press-Ausnahme `raw_bar_trash`; IME-Icons (`ic_delete_outline`/`ic_send`), Tabellen-Icon aktiv; Raw-/Polished-Leisten, Share-Pair, FlexRow/FlexRowPolicy/RowDividerPainter, Surface-Maske, #295-Icons.
- **Update** [ARCHITECTURE.md](ARCHITECTURE.md) — WorkbenchActivity-Zeile auf Ein-Pillen-Raw/FlexRow/Surface-Maske/Option A/FlexRowPolicy, Share-Pair flach vs. Modul, `DictationStore.delete`.
- **Update** [DECISIONS.md](DECISIONS.md) + [decisions/workbench.md](decisions/workbench.md) — #295-Eintrag; Superseded-Hinweise an #270/#291/#265; [decisions/index.md](decisions/index.md) 29, [index.md](index.md) 254 decisions.
- **Update** [FEATURES.md](../FEATURES.md) + [docs/help.html](../help.html) — nutzersichtbare Sätze zur neuen Leiste/Icons/`raw_bar_trash` (Touch-and-hold), Polished-Bar-Beschreibung ohne Grün.
- **Update** [pitfalls/workbench.md](pitfalls/workbench.md) — Pillen-Maskierungs-/Kontrast-Fallstricke auf `surface`-Maske umgeschrieben, FlexRow-Lehre ergänzt.
- **Code-Review B1 (behoben):** `item_manage_language.xml:delete_button` tintet `ic_delete_outline` jetzt mit `?android:attr/textColorPrimary` (das gemeinsame Icon hat keinen eigenen Tint mehr); `DeleteIconTintPolicyTest` pinnt alle Nutzungsstellen, CONVENTIONS/decisions/state nachgezogen.
- **Update (Design):** `docs/design/ui/workbench.css.sketch`/`workbench.html.sketch`/`workbench.html`/`index.html`/`ime.html`/`README.md`; `docs/design/ime-workbench-icon/README.md` + `table.svg`/`ic_workbench-variant-table.xml`.
- **Verifikation:** Ziel-Tests `:app:testDebugUnitTest --rerun-tasks` 209/0; volle Suite `./gradlew test --rerun-tasks` 1592 Tests / 0 Fehler (app 1213/12 übersprungen, core 324, analyzer 55); `lintDebug` „No issues found."; `assembleRelease` warnungsfrei; `check-ui-mockup.py` 0 Fehler (52 data-ids, 123 Layout-Ids); `check_ui_mockup_test.py` 6/6.

## 2026-12-17 (#292 — workbench.css.sketch auf reines CSS umgestellt)
- **Update** [CONVENTIONS.md](CONVENTIONS.md) — Workbench-Design-Bullet: css.sketch ist reine CSS-Regeln (Selektoren auf den Elementen der html.sketch), kein HTML-Baum; Zustandsabhängiges nie im Element-Block.
- **Update** [docs/design/ui/README.md](../design/ui/README.md) — Rollentabelle + Skizzen-Konvention (reines CSS, Selektor `#id`/`.class`/Tag).
- **Update (nicht Wissen)** — `workbench.css.sketch`: HTML-Baum mit Inline-Styles in Element-Regeln übersetzt, Texte entfernt, gemergte `raw_bar_one_pill` abgebildet (`raw_bar_head`/`raw_bar_actions`-Selektoren weg).
- **Verifikation:** `git diff --check`; kein App-Code berührt.

## 2026-12-16, 17:05 (#216 — Owner-Anweisung: Issue geschlossen)
- **Update** [STATE.md](STATE.md) — Statuskette: #216 GESCHLOSSEN auf Owner-Anweisung (Fix `54b7613`, Reporter-Retest ausstehend, bei Befund wieder auf); Verdikt-Queue um #216 reduziert.
- **Update** [HANDOFF.md](HANDOFF.md) — #216-Eintrag auf GESCHLOSSEN gestellt.
- **Update** [state/ime-field.md](state/ime-field.md) — #216-Überschrift + Offen-Bullet: geschlossen auf Owner-Anweisung, Reporter-Retest ausstehend.
- **Issue:** #216 geschlossen (Close-Kommentar mit `54b7613`, Reporter-Kontakt 7776075066 bleibt offen); Pipeline-Run archiviert.

## 2026-12-16, 16:40 (#216 — Pipeline: Fix gepusht, Reporter-Kontakt eröffnet)
- **Update** [STATE.md](STATE.md)/[HANDOFF.md](HANDOFF.md)/[decisions, pitfalls, state/ime-field.md](state/ime-field.md)/[pitfalls/device-lab.md](pitfalls/device-lab.md) — durch den Worker-Commit `54b7613` (Code + Doku-Sweep + N7-Drift-Fixes: #288/#287/#286 und #235 geschlossen, Pixel 10a Android 17/SDK 37, A03 Android 13/SDK 33).
- **Orchestrator-Schritte (kein Code):** Plan-Kommentar 7772970503 gepostet und nach Runde 1 in-place aktualisiert (Plan-Review 2/5 Runden bis APPROVED, Code-Review 1/5 Runden APPROVED — Reviewer-Wechsel zu `opencode-go/glm-5.4` nach Quota-Austritt des zai-coding-plan-Kontos, Frontmatter `ff3748e`); Reporter-Kommentar an `Cheeks2184` gepostet (7776075066: `insets`-Zeile + Screenshot + Retest mit CI-`build-<run>`, Diagnosekraft je Fehlermodus); `owner-verdict`-Label gesetzt; Release-APK installiert auf `68251JEA307489` + `R7SRB06XF5K`.
- **Post-flight:** gezwungene gefilterte Suite (`*ImeWindowInsetsTest`, `*ImeInputViewInsetsTest`, 33 Tasks executed) + beide Mockup-Checks grün gegen `54b7613`; kein unpushed Zustand, keine Emulator-Restprozesse.
- **Issue:** #216 bleibt offen bis zum Reporter-Verdikt (Muster #165; 30-Tage-Janitor) — Pipeline-Status `closing`, kein Close, kein Archiv.

## 2026-12-16, 13:40 (#291 — Owner-Verdikt, Issue geschlossen)
- **Update** [STATE.md](STATE.md) — Statuskette: #291 ABGENOMMEN (A032F + 7T) und geschlossen; Verdikt-Queue um #291 reduziert (#288-Verweis: Naht-Leiste mitabgenommen).
- **Update** [HANDOFF.md](HANDOFF.md) — #291-Eintrag auf ABGENOMMEN/GESCHLOSSEN gestellt, „Offen:"-Klausel zum Verdikt umgeschrieben.
- **Update** [state/workbench.md](state/workbench.md) — #291-Überschrift + Owner-Check-Bullet auf abgenommen; Issue-Close-Kommentar mit Verdikt + `08f8bd1` gepostet.
- **Issue:** #291 geschlossen (`owner-verdict`-Label bleibt als Protokoll).

## 2026-12-16, 13:05 (#291 — Pipeline-Abschluss: Knowledge-Persistenz vor dem Owner-Gerätecheck)
- **Update** [CONVENTIONS.md](CONVENTIONS.md) — **beobachtete Drift korrigiert:** der Owner-Sketch-Bullet nannte `workbench-overview.sketch`; die Datei existiert nicht mehr — `32f7b54` (#288, dreiteiliges Design) hat sie bewusst gelöscht, die Struktur lebt im Skizzen-Paar + abgeleitetem Abbild. Verweis berichtigt (geprüft: `ls docs/design/ui/`, `git log --diff-filter=D`).
- **Update** [state/workbench.md](state/workbench.md) — #291-Eintrag um die vier non-blocking Säuberungskandidaten aus Code-Review Runde 1 ergänzt (toter `bottomEdgeOccupiedPx`-Helfer, Zwei-Kopien-Kommentare, Testnamen, fehlender `bottomOccupied = 0`-Diskriminierungstest); `sources` um #291.
- **Keine Änderung:** STATE.md/HANDOFF.md (Worker-Persistenz aus `08f8bd1` ist aktuell: #291 UMGESETZT, Gerätecheck offen), decisions/, log-Archiv.
- **Verifikation:** okf-check grün; forced Workbench-Testsuite + Mockup-Check gegen `08f8bd1` grün; Release-APK auf SM-A032F installiert.

## 2026-12-13, 22:06 (#288 — zwei Owner-Skizzen + abgeleitetes Abbild: workbench.html.sketch · workbench.css.sketch · workbench.html)
- **Update** [CONVENTIONS.md](CONVENTIONS.md) — der Design-Dateien-Bullet in endgültiger Form: dreiteilig (Struktur-Sketch, CSS-Sketch, abgeleitetes Abbild), Konventionen allein im design-ui-README; zwei Lehren festgehalten (wirksame Wahrheit = XML + Kotlin; Zustandsabhängiges nie inline).
- **Update** [decisions/workbench.md](decisions/workbench.md) — der #288-Herkunftssatz nennt das Skizzen-Paar und das abgeleitete Abbild.
- **Update** [STATE.md](STATE.md) — Statuszeile auf den Dreiklang.
- **Beobachtete Drift, korrigiert:** `index.html` und `ime.html` trugen für `textColorSecondary` die Werte `#5C5C5C`/`#B8B2A8`; die Rolle ist `text_secondary_enabled` `#4A4A4A` (hell) / `#C0C0C0` (`values-night/`). Vier Werte an Ort und Stelle berichtigt.
- **Update (nicht Wissen)** — `workbench.css.sketch` (Layout/Farbe: `:root`, Zustandsregeln, `style` je Element), `workbench.html` (aus den Skizzen abgeleitet, `data-id` je Block, `var(--…)`), design-ui-`README.md` (Tabellen Farbe ↔ Rolle, CSS ↔ Android), `index.html` (Legende ohne W-Nummern, Fußnoten), Layout-Kommentare + Checker-Docstring + Test-Kommentar auf die neuen Dateinamen.
- **Verifikation:** `workbench.html` im Headless-Chrome gerendert (Normalseite plus vier Zustands-Varianten nur zur Ansicht in `/tmp`); `check-ui-mockup.py` 55 data-ids, 0 Fehler; `check_ui_mockup_test.py` 6/6.

## 2026-12-13, 21:16 (#288 — workbench-overview.sketch: sprechende Tags, Georg-Skizze gelöscht)
- **Update** [CONVENTIONS.md](CONVENTIONS.md) — Strukturdokument-Bullet auf `.sketch` amendiert: sprechende Tags wie im kanonischen Abbild, KEIN CSS, KEINE Kommentare (KISS); die Konvention lebt allein in `docs/design/ui/README.md`; `workbench-georg.html` gelöscht.
- **Update** [decisions/workbench.md](decisions/workbench.md) — der #288-Herkunftssatz vermerkt Löschen/Ersetzen der beiden Skizzen-Dateien (2026-12-13, `workbench-overview.sketch`).
- **Update** [STATE.md](STATE.md) — Statuszeile auf `.sketch` + Georg-Löschung.
- **Update (nicht Wissen)** — `workbench-overview.sketch` (Endung + reiner Baum ohne Kommentare, `git mv`/`git rm`), `docs/design/ui/README.md` (Konventions-Absatz), `docs/design/ui/index.html` (Fußnote), `scripts/check-ui-mockup.py` (Docstring) + `check_ui_mockup_test.py` (Echtbaum-Test: nichts bleibt außerhalb der Galerie), Layout-Kommentare (`activity_workbench.xml`, `workbench_bar_middle.xml`) auf den neuen Pfad.
- **Verifikation:** id/class-Werte gegen `res/layout/` (nur `head`/`button`/`none` sind Stil-Klassen des Vokabulars); `check-ui-mockup.py` Exit 0; `check_ui_mockup_test.py` 6/6.

## 2026-12-13, 21:05 (#288 — workbench-overview.html als Strukturdokument)
- **Neu** [CONVENTIONS.md](CONVENTIONS.md) — neuer Bullet in der design-ui-Regel: `workbench-overview.html` ist das STRUKTURDOKUMENT des Owners (kein CSS, Baum = `activity_workbench.xml`, `id` = einmalige android:id, `class` = Include-Kopie nach Modul-Regel #250/#251 oder Owner-Anmerkung; nicht in der Galerie, `workbench.html` bleibt das id-geprüfte Aussehen).
- **Update** [STATE.md](STATE.md) — Statuszeile: die Skizze ist am 2026-12-13 als Strukturdokument neu geschrieben (`70e3d81`); `owner-verdict`-Stand von #288/#287/#286 unangetastet.
- **Code:** `docs/design/ui/workbench-overview.html` neu geschrieben (Commit `70e3d81`): reines Markup, 40 id/class-Werte, alle gegen `res/layout/` verifiziert (0 fehlend); Skizzenstatus laut design-ui-README unverändert.
- **Keine Änderung:** HANDOFF.md (keine offenen Tasks aus dieser Session), decisions/ (Konvention lebt in CONVENTIONS.md, keine Duplizierung), state/workbench.md (Dok-Änderung, kein Shipped-Work-Absatz).

## 2026-12-12 (#279 — der untere Vorschau-Deckel ist der freie Platz bis zur Pille)
- **Neu** [decisions/workbench.md](decisions/workbench.md) — Eintrag #279 oben (eine Formel für beide Symptome: freier Platz bis zur Pille, Boden zwei Zeilen, nur beide-zugeklappt, Oberrand in PAGE-Koordinaten = Fixpunkt, nie 0) + Inline-Amendments im #270-Befund-11-Entscheid (Kopfvermerk, „eine Regel", „Innen scrollbar", die Fenster-Klausel) und in Sandwich-Regel 7.
- **Update** [DECISIONS.md](DECISIONS.md) — #279-Bullet über #271 unter „Newest decisions".
- **Update** [CONVENTIONS.md](CONVENTIONS.md) — der Vorschau-Bullet: Deckel gilt für die OBERE Vorschau, die untere plant im zugeklappten Zustand gegen den freien Platz (`bottomPreviewCapPx`, `MIN_PREVIEW_LINES`, `pageTopOf`, nie 0).
- **Update** [ARCHITECTURE.md](ARCHITECTURE.md) — `WorkbenchActivity`-Zelle: „ONE rule for BOTH fields" → Raw sieben Zeilen, unten der freie Platz bis zur Pille (#279).
- **Neu** [state/workbench.md](state/workbench.md) — Abschnitt „#279" mit Arithmetik, Gate, Tests, Verifikation und der offenen Geräteabnahme; `sources` um #271/#279 ergänzt.
- **Update** [STATE.md](STATE.md) — Statuszeile, Current Focus und Pending (#279, `owner-verdict`).
- **Neu** [pitfalls/workbench.md](pitfalls/workbench.md) — Fixpunkt-Lehre (Oberrand statt eigener Höhe), der section-relative `top` einer Vorschau (PAGE-Koordinaten!) und `MaxHeightScrollView` liest 0 als UNGEDECKELT; dazu die Zuweisungsregel mit `requestLayout`.
- **Update** [HISTORY.md](HISTORY.md) — Superseded-Eintrag für die #270-Klausel „der Cap kennt kein Fenster" (nur diese Klausel; „beide gleich, sieben Zeilen" bleibt für Raw).
- **Update** [FEATURES.md](../FEATURES.md) — ein nutzersichtbarer Satz an der Spitze.
- **Code:** `WorkbenchPreviewPolicy` (+ `MIN_PREVIEW_LINES`, `availableHeightPx`, `bottomPreviewCapPx`, `minPreviewPx`), `WorkbenchActivity.applyPreviewHeights` + `setPreviewCap` + `content`, Sektions-Listener, Layout-Kommentar; Tests `WorkbenchPreviewPolicyTest` (5) und `WorkbenchRawContractTest` (umgeschrieben + 4 neu). Commit `de084b6`.
- **Verifikation:** Fokusklassen 45/0; volle app-Suite `--no-build-cache` 1134/0; `lintDebug` „No issues found"; `assembleRelease` warnungsfrei.

## 2026-12-11, 16:13 (#247 — Welle C: SDK-Aufräumen, targetSdk 37 überall, FEATURES-Reihenfolge, N16)
- **Update** [STATE.md](STATE.md) — Statuszeile/Focus/Pending auf „#247 abgeschlossen" (die drei Wellen #245/#246/#247 sind durch); Pending trägt `[x] #246` + `[x] #247`, die F-Droid-Kette 1.6.1→1.6.2, die Device-Notes belegen 1.6.2 auf Pixel 10a (`lastUpdateTime=2026-12-11 10:27:38`) und S5 (`lastUpdateTime=2026-12-11 10:27:46`), OnePlus/A03 als „nicht angeschlossen, kein 1.6.2-Beleg".
- **Update** [HANDOFF.md](HANDOFF.md) — neuer Kopfblock: #247 durch, alle drei Wellen aus #243 abgeschlossen; „Was bleibt" auf Watch #248 zusammengezogen.
- **Update** [CONVENTIONS.md](CONVENTIONS.md)/[AGENTS.md](../../AGENTS.md) — `compileSdk`/`targetSdk` 37 überall (CONVENTIONS mit Suppress-Flag-Halbsatz, AGENTS Tech-Stack-Zeile).
- **Update** [DECISIONS.md](DECISIONS.md) — #245-Bullet unter „Newest decisions" (direkt unter #246), nur Router-Pointer.
- **Update** [FEATURES.md](../FEATURES.md) (Reihenfolge) — der #246-Satz wörtlich unverändert an die Spitze über den #245-Satz (Regel „neuestes oben"); kein Satz umformuliert.
- **Update** [pitfalls/foundations.md](pitfalls/foundations.md) (B3-Lehre) — ein SDK-gegateter Settings-Getter korrumpiert den gespeicherten Wert über `SettingsValidation.apply()`; Raw- vs. Effective-Wert trennen plus SDK-Roundtrip-Test.
- **Update** [pitfalls/build-release.md](pitfalls/build-release.md) — #234-Eintrag als „Eingelöst am 2026-12-11 (#246)" markiert (Ignore + Kommentar in `cf77813` entfernt).
- **Update** [index.md](index.md) — Slug-Satz präzisiert (`settings` nur in `state/`), Entry-Zahlen unangetastet.
- **Nachtrag:** die #246-Doku-Runde vom 2026-12-11 10:13 hatte KEINEN log-Eintrag; er wird mit diesem Run nachgetragen (Bump `979b3db`, OldTargetApi-Einlösung `cf77813`, FEATURES-Satz am Dateiende).
- **N16:** der #243-Plan-Kommentar 7530707901 trägt den korrigierten N3-Bullet („Verstoß gegen Vorbedingung 4 (PCM-Ausbeute)" statt „kein Vorbedingungs-Verstoß").

## 2026-12-11, 02:35 (#245 — minSdk 29 als 1.6.1/10601 ausgeliefert)
- **Release:** `minSdk` 29, Bump `bc0b0c5` (10601/1.6.1, Whatsnew 193 Zeichen), Pin `465cdf1`, Tag `v1.6.1` separat gepusht; Alpha-Upload + F-Droid-APK über die Workflows.
- **Guard:** FGS-Mikrofon-Typ ist API 30 → `SDK_INT >= 30`-Weiche (Typ) / `0` darunter an IME + RecognitionService; Lint-Inventar genau zwei `InlinedApi`, keine Baseline.
- **Evidenz:** Emulator-Matrix 13 Punkte ohne Regressionsbefund; OGG-Produktion **nicht** auf dem Emulator (Goldfish ohne registrierten Opus-Encoder → WAV-Fallback trotz vier Vorbedingungen), **ja** auf dem S5 (klte/LOS 17.1): vier Fragmente `mode:"ogg"`, `mediaType:"audio/ogg"`, `OggS`. Owner-Entscheid „erst echte API-29-Hardware" damit eingelöst.
- **Update** [decisions/build-release.md](decisions/build-release.md) (2026-12-11), [state/build-release.md](state/build-release.md) („#245"), [pitfalls/ime-field.md](pitfalls/ime-field.md) (FGS-Typ-Guard-Lehre), [STATE.md](STATE.md), [HANDOFF.md](HANDOFF.md), [FEATURES.md](../FEATURES.md).

## 2026-12-11, 01:40 (#272 — Owner-Entscheid: kein HeliBoard auf dem S5)
- **Update** [pitfalls/device-lab.md](pitfalls/device-lab.md) + [STATE.md](STATE.md) — der „HeliBoard neu installieren"-Hinweis ist erledigt: Owner-Entscheid 2026-12-11, das Stock-AOSP-Latin-IME genügt für die IME-Switch-Tests auf dem S5; keine Neuinstallation.

## 2026-12-11, 01:12 (#272 — S5-Testgerät auf Android 10 herabgesetzt)
- **Gerät (`d890cc9e`, klte):** Clean Flash LineageOS 17.1 `20210418` (letzter offizieller klte-Nightly) + MindTheGapps 10.0.0 **arm** (msm8974 ist 32-bit) über das Lineage-Recovery; Factory Reset data+cache+system; Stock-Baseband `G900FXXU1CQK3`/Bootloader `CRA2` unangetastet. App v1.6.0/10600 (minSdk 29, Working-Tree-Build der #245-Welle) installiert, Polished-IME enabled+set, SharedPreferences (Groq-Provider, Prompts, known_apps) via adb root restored.
- **Update** [pitfalls/device-lab.md](pitfalls/device-lab.md) — vier neue Fallstricke (klte-Flash-Mechanik: kein TWRP, Sideload-Cutout bei ~47 % kosmetisch, MTG-Signatur-Accept-Dialog, kein `sendevent`-Injection; MTP-only-Enumeration nach Fresh Flash) + S5-Eintrag auf Android-10-Stand (Shell-Befugnisse re-verifiziert, `query-services`-Baseline = nur Googles Service wie auf 11); die 18.1-Angabe und der „HeliBoard IS installed"-Eintrag korrigiert (HeliBoard wurde mit /data gewischt).
- **Update** [STATE.md](STATE.md) — Device Notes: S5-Bullet (Android-10-Floor-Gerät für die #245-Welle, HeliBoard-Neuinstall-Hinweis).

## 2026-12-10, 22:35 (#270 — Session-Übergang: 12 Befunde drin, Owner-Zwischensignal gut, 2 neue kommen)
- **Update** [HANDOFF.md](HANDOFF.md) — Session-Übergang an die Spitze: der Owner bringt ZWEI neue Befunde in die nächste Session (Empfangs-Prozedur: Duplicate-Check gegen #270 und die Befunde 1–12, als Befund 13/14 oder eigenes Ticket); Owner-Zwischensignal „wow das passt jetzt sehr super" (nach dem Befund-12-Install `c8440fc` auf allen drei Geräten) als positives Zwischenurteil festgehalten — `owner-verdict` bleibt; Befund-Zählung korrigiert (12, nicht 11).
- **Update** [STATE.md](STATE.md) — Statuszeile/Focus/Pending auf den 12-Befunde-Stand + Zwischensignal + die zwei angekündigten Befunde.

## 2026-12-10, späte Nacht (#270 — Befund 12 umgesetzt: das Band-Clipping fliegt, die opaken Pillen sind die Maske)
- **Code (EIN Commit):** das Band-Clipping KOMPLETT stillgelegt (Owner-Entscheid B, Abend): `StableScrollView.setContentBand` + `bandTop`/`bandBottom` + der draw-Clip gelöscht (die Klasse ist wieder der reine #240-Verweigerer), `StickyBars.topBand`/`bottomBand` samt KDoc gelöscht (Pinning `topTranslation`/`bottomTranslation`, `elevation = 1f`, unangetastet), `applyStickyBars` ohne Band-Arithmetik; Tests: der Befund-9-Pin „the band clip is drawn in content coordinates - the scroll shifts it" (mit Bitmap/Canvas/RectF-Imports) und die vier `StickyBarsTest`-Band-Tests samt Helfern gestrichen. Diagnose: Owner-Screenshot 21:49 am opo — Text rendert (Befund-9-Fix wirksam), aber ALLE VIER Klebeleisten fehlen im tiefen Scroll; das Band ist der Platz zwischen den Leisten, der Clip malte seine eigenen Ränder fort.
- **Update** [pitfalls/workbench.md](pitfalls/workbench.md) — der „Fenster"-Fallstrick trägt die Maske jetzt als NUR den opaken Vorkomposit (Band-Clip-Zweig (2) stillgelegt); die Content-Space-Lektion ist verallgemeinert in einen eigenen plattform-unabhängigen Bullet (Canvas eines Kinder-draws ist im Inhaltskoordinatenraum — View-Space-Clips funktionieren nur bei scrollY = 0).
- **Update** [decisions/workbench.md](decisions/workbench.md) — „Befunde 9+11" und der 7+8-Nachtrag tragen RETIRED-Markierungen (Koordinatenraum-Diagnose bleibt als Fundgeschichte); neuer Eintrag „Befund 12" (Band raus, Pillen sind die Maske, 100 % opak, kein 99-%-Experiment).
- **Update** [ARCHITECTURE.md](ARCHITECTURE.md) — Workbench-Zeile: `topBand/bottomBand` + `setContentBand` sind weg, die opaque pill ist die EINE Maske. help.html: kein Band-Satz vorhanden (nichts zu ändern); CONVENTIONS.md: keine Band-Nennung.
- **Update** [state/workbench.md](state/workbench.md) — 7+8-Nachtrag als RETIRED markiert, Befund-9-Nachtrag um Pin-Verlust-Vermerk, neuer Befund-12-Nachtrag.
- **Update** [STATE.md](STATE.md) — Statuszeile/Focus/Pending auf ALLE 11 Befunde; [HANDOFF.md](HANDOFF.md) — Befund 12 GEFIXT, Befund 9 bleibt als Fundgeschichte, Watch-Item Phantom-Leerzeichen unangetastet.
- **Tests:** Suite erzwungen frisch (`--no-build-cache`, gelöschte Result-Verzeichnisse): BUILD SUCCESSFUL, 0 Failures, Lint 0.

## 2026-12-10, späte Nacht (#270 — Befunde 9+11 umgesetzt: Band-Clip im Content-Space, der Vorschau-Vertrag)
- **Code** (Zwei Commits): `854ac0e` — Befund 9, der Band-Clip wird in CONTENT-Koordinaten gezeichnet (`bandTop + scrollY`; live am opo diagnostiziert: scrollY 5891, Band 270..1146, Viewport∩Clip im falschen Space = leer → Voll-Schwarz inkl. der gepinnten Leisten), `WorkbenchBand`-Diagnose-Logs gestrichen, Content-Space-Pin in `WorkbenchStickyBarsTest` (Recording-Canvas). Zweiter Commit — Befund 11, der Owner-Vorschau-Vertrag: `WorkbenchPreviewPolicy` (EINE Regel: `PREVIEW_MAX_LINES=7`, `capPx` = 7 × Zeilenhöhe + vertikales Padding), Polished-Vorschau in eigenem `workbench_polished_preview_scroll` (das #232-`MaxHeightScrollView`-Muster, `fadeScrollbars="false"`), `maxLines`/`ellipsize` gelöscht, Cap-Zuweisung über `applyPreviewHeights` (keine Fenster-Arithmetik mehr), Scroll-Position lebt EINEN Seitenbesuch (`render()`-Besuchs-Schlüssel; der #244-Zuklapp-`scrollTo` ist tot).
- **Code gelöscht:** `WorkbenchRawHeights` + `WorkbenchRawHeightsTest` (die ½/Fenster-Geometrie von #244 ist begraben).
- **Update** [decisions/workbench.md](decisions/workbench.md) — neuer Eintrag „Befunde 9+11"; Sandwich-Regel 7 inline revidiert (beide Felder eine Regel, 7 Zeilen, bleibender Daumen, Position einen Besuch).
- **Update** [HISTORY.md](HISTORY.md) — die #244/#260-Vorschau-Caps verbatim archiviert (SUPERSEDED-Eintrag).
- **Update** [CONVENTIONS.md](CONVENTIONS.md) — Vorschau-Regel auf den geteilten Cap umgeschrieben; [ARCHITECTURE.md](ARCHITECTURE.md) — Workbench-Zeile (Cap-Policy, Polished-Scroller, Besuchs-Schlüssel, #257-Flächenliste).
- **Update** [help.html](../help.html) — Vorschau-Satz auf den 7-Zeilen-Vertrag (Daumen als Versprechen, Position pro Besuch).
- **Update** [pitfalls/](pitfalls/) — keine neuen Einträge nötig (die Textmessungs-Regel deckte den Fall bereits; der Band-Clip ist ein Bugfix, kein Fallstrick).
- **Update** [state/workbench.md](state/workbench.md) — #270-Abschnitt um die Nachträge Befund 9 + Befund 11.
- **Update** [STATE.md](STATE.md) — Statuszeile/Focus/Pending: alle 10 Befunde drin, Owner-Verdikt ausstehend; [HANDOFF.md](HANDOFF.md) — Befunde 9+11 auf „erledigt", Watch-Item Phantom-Leerzeichen (uncharakterisiert) eingetragen.
- **Tests:** Suite erzwungen frisch (Result-Verzeichnisse gelöscht, `--no-build-cache`): 1398 Tests, 0 Failures (app 1027/12 opt-in-Skips, core 316, analyzer 55), Lint 0. `WorkbenchLayoutPolicyTest`/`WorkbenchRawContractTest`/`WorkbenchActivityTest` Pins auf den neuen Vertrag umgeschrieben, `WorkbenchPreviewPolicyTest` neu (der EINE Cap-Pin).

## 2026-12-10, 23:20 (#270 — Befund 10 umgesetzt: Teilen-Chip gelöscht)
- **Update** [decisions/workbench.md](decisions/workbench.md) — #264-Nachtrag: Direkt-Knopf versteckt sich nie (Dummy) und der Chip ist gelöscht (Spaltenbreiten-Oval); abgelöste Klauseln vermerkt.
- **Update** [pitfalls/workbench.md](pitfalls/workbench.md) — neuer Fallstrick: Background-Disc auf Spaltenknopf folgt der Spaltenbreite → Oval; der #264-Skalierungs-Fallstrick trägt den Supersede-Verweis (Zähler 295 → 296, workbench 5 → 6).
- **Update** [state/workbench.md](state/workbench.md) — #270-Abschnitt um Befund-10-Nachtrag.
- **Update** [ARCHITECTURE.md](ARCHITECTURE.md), [CONVENTIONS.md](CONVENTIONS.md) — Chip-Ausnahme zurückgenommen: Direkt-Slot sitzt direkt auf dem Pillen-Grün (kein background, kein foreground-Ripple).
- **Update** [STATE.md](STATE.md) — Statuszeile/Focus/Pending auf die laufende Feedback-Runde (9 von 10 Befunden drin, Befund 9 aktiv).
- **Update** [HANDOFF.md](HANDOFF.md) — Befund 10 auf „GEFIXT"; Repo-State korrigiert (7+8 sind committed `ee88b4d`), nächste Schritte gestrafft.
- **Code** (eigener Commit): `workbench_bar_share.xml` ohne background/foreground/scaleX/Y, `app_icon_chip.xml` + `logo_chip` (beide Paletten) gelöscht, `ThemeColors.kt`-KDoc, `SurfacePaletteContrastTest` + `WorkbenchLayoutPolicyTest` Pins umgedreht.

## 2026-12-10, 22:35 (#270 — Feedback-Runde läuft: Befunde 1–10, 7+8 umgesetzt, 9 aktiv im Debugging, 10 beschrieben)
- **Update** [decisions/workbench.md](decisions/workbench.md) — Entscheid 2026-12-10 (#270): EINE blassgrüne Pille für alle 4 Leisten (`pill_accent` = App-Icon-Grün, `pill_content` gepinnt, `neutral_pill`/`accent_red`/`accent_on_red` gelöscht), Teilen-Dummy (Slot nie weg, Paar immer 2 Spalten), ✦ auf 180° (Regeln 3/4/12/13 inline revidiert), Glyph-Skala 1,2×, explizit regular (Spinner-Label + Raw-Feld); Nachtrag: Vorkomposit OPAK (Befund 7) + Scroll-Band (Befund 8).
- **Update** [pitfalls/workbench.md](pitfalls/workbench.md) — zwei neue Fallstricke: Grund-Änderung → darauf sitzende Rollen neu messen (logo_chip 1,16:1 auf Grün, Chip hell `#F6F1E6`); transluzenter Grund auf Z-gehobener Klebefläche ist ein Fenster → Vorkomposit opak + Band-Clip (`StickyBars.topBand/bottomBand` → `StableScrollView.setContentBand`).
- **Update** [state/workbench.md](state/workbench.md) — Abschnitt „#270" (Umsetzung, Kontrast, Tests, Install auf OnePlus + A03) + Nachtrag Befunde 7/8.
- **Update** [ARCHITECTURE.md](ARCHITECTURE.md) — Workbench-Zeile: eine Pille, Dummy-Slot nie weg, Paar immer 2 Spalten, opake Maskierung + Band-Clip.
- **Update** [HANDOFF.md](HANDOFF.md) — Befund-Status 7 (gefixt), 8 (gefixt, im Verdacht), 9 (BLACK SCREEN auf ◀ — Aktiv-Debugging, Instrumentierung `WorkbenchBand`, konkrete next steps), 10 (Chip-Disc raus — klar beschrieben); Repo-State: Befund-7/8-Umsetzung UNCOMMITTED, Persistenz-Pass teilweise.
- **Offen:** STATE.md, HISTORY.md, index-Zähler, log.md-Abschluss, okf-check; FEATURES-Satz beim Issue-Schluss; Diagnose-Logs (`WorkbenchBand`) streichen oder entscheiden.
- **Kontext:** Session hart am Kontextlimit — der Owner startet `/new`; dieser Handoff trägt den ganzen offenen Pfad.

## 2026-12-10, 20:40 (#268 — Wellen-Ende: Handoff für die Feedback-Session)
- **Update** [HANDOFF.md](HANDOFF.md) — Release `a9ef9ec` auf allen drei Geräten (OnePlus 08:39 nachgereicht); die Verdikt-Checkliste der Welle mit allen Sammelpunkten (270°-Chevron, „one word", Cursor-Sprung, Caret-Tipp, A03-Umbruch, Pixel-Launch) als offene Aufgabe für die NEUE Feedback-Session.
- **Update** [STATE.md](STATE.md) — Stand auf den Wellen-Ende gebracht: alle drei Geräte aktuell, Abnahme in neuer Session, SDK-Wellen warten dahinter.

## 2026-12-10, Abend (#268 — Sandwich 20/20: Abschluss; die #249-Welle ist fertig)

* **Update**: [state/workbench.md](state/workbench.md) — neuer Abschnitt „#268": die Doku-Arbeit (help/FEATURES/CONVENTIONS/ThemeColors), die abgelösten Verträge, ConfigTransfer-Nachweis, die erzwungene Gesamtprüfung (1394 Tests, 0 Failures, Lint 0) und die Zeilenbilanz.
* **Update**: [decisions/workbench.md](decisions/workbench.md) — Entscheid „2026-12-09: Sandwich" mit den 14 Owner-Regeln, den drei abgelösten Entscheidungen (#239-Vertrag, #244-Leisten-Regel + Deckel, #240 „Seite bewegt sich nicht") und dem Bauprinzip.
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — EIN ✦ (Raw-Leiste) statt „zwei Polier-Knöpfe" mit alten IDs, die Pille als die eine Zeilenfläche (+ App-Chip-Ausnahme), der Umbruch-`fixedPx` zählt den Wrap-Spinner aus dem Layout, die Polished-Vorschau sind drei Zeilen (#260).
* **Update**: [DECISIONS.md](DECISIONS.md) — „Newest decisions" um die Welle 2026-12-09/10 ergänzt, #239/#240 als abgelöst markiert, „the ten newest" → „the newest".
* **Update**: [HANDOFF.md](HANDOFF.md), [STATE.md](STATE.md) — geschlossener Stand: Welle fertig, #250 abgenommen, #251–#268 + #242 `owner-verdict` und Release auf allen drei Geräten; nächster Schritt ist die Owner-Abnahme, dann die SDK-Wellen.
* **Update**: [index.md](index.md), [decisions/index.md](decisions/index.md), [pitfalls/index.md](pitfalls/index.md), [state/index.md](state/index.md) — Zähler neu gerechnet (249 Entscheidungen, 294 Pitfalls, 92 State-Abschnitte; Rule: `## `-Überschriften bzw. Top-Level-`- `-Einträge vor dem „Also stored elsewhere"-Block).
* **Update (nicht Wissen)**: `docs/help.html` Workbench-Abschnitt neu, `docs/FEATURES.md` Welle zu einem Stand-Absatz re-fasst, `ThemeColors.kt`-KDoc (`surface_card` = Pillen-Ton).
* **Nachtrag (Review-Runde)**: `WrapWidthPresets.fieldText` → `String.format(Locale.ROOT, …)`, `workbench_raw` → `android:background="@null"` (Plattform-`editTextBackground` nachgewiesen), Spinner-Zitate „rule 11" → „rule 3", Layout-Kommentare (#259/#264) und die Verteilungs-Sätze in help/FEATURES auf #265 gebracht; CONVENTIONS-Tint-Regel und der `@null`-Satz nachgezogen.
* **Kontext**: Pipeline-Run (issue-pipeline) #268, Worker-Tasks 1–8 + 10; die unabhängige Code-Schau (task 9) läuft beim Orchestrator. der Release dieses Commits auf A03 + Pixel installiert („Installed on 1 device."), OnePlus nicht an USB.

## 2026-12-08, spät (#243 GESCHLOSSEN — SDK-Evaluation, Wellen #245/#246/#247 + #248 ausgerufen)

* **Update**: [decisions/build-release.md](decisions/build-release.md) — Entscheid 2026-12-08: Bumps getrennt (minSdk-Patch zuerst), Emulator als Verifikationsfahrzeug (Agent installiert Images/AVDs), compress_audio unverändert auf Android 10 (Hide/Gate supersedet), OldTargetApi-Einlösung in #246, Play-Deklaration 25.08.2027.
* **Update**: [state/build-release.md](state/build-release.md) — neuer Abschnitt „#243": korrigierte Prämissen (OGG/Encoder seit 29, isBlank seit 33), Welle-B-Kernposten ACCESS_LOCAL_NETWORK, die vier bis #245 falschen „API 30"-Stellen, Wellenüberblick.
* **Update**: [STATE.md](STATE.md) — Statuszeile (#243 CLOSED, Wellen ausgerufen, Start nach #242), Current Focus, Pending (+Wellen, +#248-Watch), Device Notes (Pixel 10a 2026-12-08 per USB, Android 16 = Regression-Fahrzeug).
* **Update**: [HANDOFF.md](HANDOFF.md) — #243-Block mit Wellen-Verweisen und der „API 30"-Lesefalle vorne.
* **Kontext**: Pipeline-Run (issue-pipeline): Plan-Review 3 Runden, Code-Review 3 Runden — beide `approved`; 6 Blocking-Items insgesamt (die letzten zwei trafen den Orchestrator selbst: doppelposteter Plan-Kommentar + stale kanonischer Plan). Deliverable = Evaluationsbericht (Issue-Kommentar 7531993674); kein Code, Repo unverändert `d295ba1`; erzwungene Gesamtsuite grün (49/49) beim Close. #243 autonom geschlossen (Sub-Issue-Check: 0 zum Close-Zeitpunkt); danach #245/#246/#247 als Sub-Issues formal verlinkt + #248 (N14b-Seitenfund: Play Large-Screen Stufe 3) angelegt. En-route-Fix in opencode-helpers (716713f, #149): opencode v2.4.6 skippt Agent-Dateien mit doppelten YAML-Schlüsseln im Frontmatter — Agent-Dateien werden nicht gewatcht, erst ein Service-Restart lädt sie neu.

## 2026-12-08, Abend (#244 GESCHLOSSEN — Owner-Verdikti „it is done", Build auf allen drei Geräten)

* **Update**: [state/workbench.md](state/workbench.md) — #244-Install-Stand finalisiert (alle drei Geräte, Verdikti empfangen, Restpunkt notiert).
* **Update**: [HANDOFF.md](HANDOFF.md) — der #244-Block ist erledigt und wanderte nach HISTORY.md; #235-Headline auf den geschlossenen Stand.
* **Update**: [STATE.md](STATE.md) — Statuszeile, Verdikti-Queue (ohne #244), Current Focus, Pending auf den geschlossenen Stand; #242 ist der nächste Schritt.
* **Update**: [HISTORY.md](HISTORY.md) — der abgeschlossene #244-HANDOFF-Eintrag (append-only).
* **Update**: [FEATURES.md](../FEATURES.md) — ein nutzersichtbarer Satz zu #244 (Fixes, Preview/None Yet, Share mit Last-App-Icon, Tastatur-Floor).
* **Kontext**: Issue #244 mit Owner-Verdikti geschlossen (Sub-Issue-Check: 0 offen); der Owner installierte das Build selbst auf alle drei Geräte.

## 2026-12-08 (#244 — Workbench-Korrekturen ausgeliefert: drei Wellen + Code-Review + Floor)

* **Update**: [state/workbench.md](state/workbench.md) — #244-Abschnitt erweitert: Review-Welle (Cold-Start-Share-Icon + `appIconLoader`-Seam, der echte Sticky-Bar-Cap-Bug aus der unabhängigen Arithmetik, getrennte Share-Flags, Gatter-Läufe Exit 0 beide Modi auf dem OnePlus), Floor (`21f8781`, Owner-Entscheidung 30 %), Guard-Parsing-Fix (`b993aee`), Install-Stand (Pixel Floor-Build; A03 + OnePlus pending ohne Take in Flight).
* **Update**: [decisions/workbench.md](decisions/workbench.md) — #244-Entscheid +3: der Floor als blanket rule (22-px-Tastatur-Schrumpffi → 30 % Floor, Voice-Bar-Regime unverändert), GitHub nur Share-Empfänger (Owner-Klärung — kein PAT/API-Client, Last-App-Icon-Regel).
* **Update**: [pitfalls/device-lab.md](pitfalls/device-lab.md) — ESC schließt Gboard auf dem OnePlus-ROM nicht (`input keyevent 4` nach dem ESC; A03 genügt ESC).
* **Update**: [HANDOFF.md](HANDOFF.md), [STATE.md](STATE.md) — #244-Block oben (implementiert, `owner-verdict` zu setzen, Install-Stand, non-blocking Restpunkt Share-Glyphe-Pin); Current Focus/Pending umgestellt.
* **Kontext**: Pipeline-Run (issue-pipeline): Plan-Review 7 Runden (Owner autorisierte die Erweiterung), Code-Review 2 Runden — beide `approved`; 10 Commits `9888fc9`→`b993aee`, alle issue-verknüpft und gepusht; erzwungene Gesamtsuite durch den Orchestrator nach dem Review. Owner-Entscheidungen unterwegs: A03 = Dev-Phone, Workbench-Ring fleet-weite wertlos (Audits dürfen den FIFO verdrängen), 5 Runden pro Loop in der Pipeline (opencode-helpers#148).

## 2026-12-03, Abend (#239/#240/#238 — C-Welle + warme Palette ausgeliefert; Bildlese-Transparenz)

* **Update**: [state/workbench.md](state/workbench.md) — #235-Abschnitt auf den ausgelieferten Stand: #239/#240 (`2632ccc`, `owner-verdict`), #238 (`a57a8cd`, `owner-verdict` — Palette-Rollen, Karten-Pieces, rote Pillen, Nacht-#D32F2F-Entscheidung mit Gate-Begründung), #242 als nächster Schritt; Bildlese-Regel festgehalten.
* **Update**: [HANDOFF.md](HANDOFF.md), [STATE.md](STATE.md) — Current Focus: beide Wellen SHIPPED und auf dem A03, Owner-Verdikti offen, #242 next; Pending entsprechend umgestellt (inkl. Palette-Ausbreitung als eigener Punkt).
* **Kontext**: Commits: `2632ccc` (RAW-Vertrag + CONVENTIONS-Geometrie-Fix, #239/#240), `a57a8cd` (warme Palette, #238). Die #237-Transparenz-Korrektur (GLM-Flash ohne Bild-Input; Dossier war Kontext-Rekonstruktion; die Owner-Wahl trägt, weil er selbst sah) steht als Issue-Kommentar. Issues jetzt `owner-verdict`: #238, #239, #240.

## 2026-12-03 (#235 — Design-Verfahren: „warm" gewählt; C-Welle in Arbeit; IDEAS-Dokument)

* **Update**: [decisions/workbench.md](decisions/workbench.md) — neue Entscheidung 2026-12-03 (#235): das Design-Verfahren (Screenshots → Seedream/Qwen/Flux-Matrix → Flash-Dossier → Owner-Wahl „warm"), der RAW-Feld-Vertrag #239/#240 (amendiert #189s Zuklapp-Vorschau: ~5 Zeilen, scrollbar, nicht editierbar), die Polier-Zeile #242 (Wrap-Spinner an die Settings gekoppelt + ✦ 90° CW = aufsteigendes Raumschiff) und die Sequenz-Regel für Wellen auf denselben Dateien.
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — neue Sektion „Agent Tooling & Modell-Regel": keine US-Modelle für Agent-Arbeit in diesem Repo, Flash für mechanische Subagenten, Bildgenerierung über die OpenRouter-Subscription (Seedream/Qwen/Flux).
* **Update**: [pitfalls/device-lab.md](pitfalls/device-lab.md) — neuer Fallstrick: `adb shell input text` auf dem A03 (NPE bei Nicht-ASCII; `%s` wird nicht dekodiert; robust: Wort-für-Wort + KEYCODE_SPACE; DEL-Schleife; WAKEUP+82; Activity-Pfad `.ui.WorkbenchActivity`).
* **Update**: [state/workbench.md](state/workbench.md) — neuer #235-Abschnitt (Issue-Stand: #236/#237/#241 CLOSED, #238/#239/#240/#242 OFFEN; Wellen-Sequenz; A03-Hygiene); `sources` erweitert.
* **Update**: [HANDOFF.md](HANDOFF.md), [STATE.md](STATE.md) — #235-Verfahren als Top-Eintrag + Current Focus auf die Redesign-Wellen umgestellt („warm" gewählt, Reihenfolge C → warm → Spinner/Icon); Pending um die drei offenen Wellen ergänzt.
* **Update**: [DECISIONS.md](DECISIONS.md) (3 Router-Zeilen), [decisions/index.md](decisions/index.md) (11 → 12), [pitfalls/index.md](pitfalls/index.md) (24 → 25), [state/index.md](state/index.md) (11 → 12 sections), [index.md](index.md) (decisions 231 → 232, pitfalls 296 → 297, state 73 → 74).
* **Kontext**: Commits dieser Session: `535b6ef` (Baseline-Screenshots, #236), `d43e49d` (docs/IDEAS.md, #241), `e15e1ba` (Design-Mockups als Recherche, #237). Issues geschlossen: #236, #237, #241.

## 2026-12-03 (#234 — Release v1.6.0: Play Alpha + F-Droid; OldTargetApi-Drift; Release-Entscheidungen)

* **Update**: [state/build-release.md](state/build-release.md) — neuer Abschnitt „v1.6.0 release — what shipped": Bump `361778a`/`ccde5f3`, Tag auf dem Bump-Commit, Scope vs v1.5.1 (211 Commits), CI-Runs mit verifiziertem Play-Upload, alle drei Geräte in-place, ~80 Ship Notices, F-Droid-Pickup-Watch.
* **Update**: [decisions/build-release.md](decisions/build-release.md) — neue Entscheidung 2026-12-03 (#234): Release trotz 13 offener Verdikte (Alpha = Verifikationsvehikel), #215/#216 mitshipped (1.6.x-Kandidaten), UI-Redesign in PATCH-Versionen + #156 defer, `OldTargetApi` → `severity="ignore"` (targetSdk-Bump bleibt manuell).
* **Update**: [pitfalls/build-release.md](pitfalls/build-release.md) — neuer Fallstrick: `OldTargetApi` schlägt NUR in CI zu (CI-SDK kennt API > 36, Host endet bei android-36) — build.yml rot seit 2026-12-01 unbemerkt; Regel: rote CI + grüne lokale Suite → Umgebungs-Notices suchen; Release-Checklisten sollen build.yml aktiv prüfen.
* **Update**: [HANDOFF.md](HANDOFF.md), [STATE.md](STATE.md) — #234 als neuer Top-Eintrag (CLOSED, Watch: F-Droid ~2026-12-06); Statuszeile auf v1.6.0 umgestellt; Current Focus: Verdikt-Queue verifiziert gegen die Alpha, Redesign → 1.6.x; Device Notes: alle drei Geräte auf 1.6.0/10600.
* **Update**: [decisions/index.md](decisions/index.md) (56 → 57), [pitfalls/index.md](pitfalls/index.md) (72 → 73), [state/index.md](state/index.md) (7 → 8 sections), [index.md](index.md) (decisions 230 → 231, pitfalls 295 → 296, state 72 → 73).
* **Update (not knowledge)**: `docs/FEATURES.md` — ein Nutzersatz (#234: v1.6.0 auf Play Alpha + F-Droid).

## 2026-12-01 (#233 — der untouched Zombie wird nie gesichert: Kombikriterium + 3-s-Floor, `db2e420`)

* **Update**: [decisions/session-lifecycle.md](decisions/session-lifecycle.md) — neue Entscheidung 2026-12-01 (#233): Owner-Grundsatz (untouched = nie securing-worthy, in BEIDEN Keep-Konfigurationen) + Owner-Kriteriumswahl (Kandidat 3: `!touched && Dauer < Floor`); der Floor 3 s statt der 2-s-Issue-Empfehlung (der gemessene A03-Zombie hatte 2320 ms); die Mechanik (`touched` im Snapshot, pre-#233 default `true`; `CANCEL_UNTOUCHED` VOR dem Keep-Short-Circuit); die verworfenen Kandidaten 1/2; der dokumentierte Residual Risk (≥ 3 s Raumschall-Take wird weiterhin gesichert — Silence-Check bewusst Out-of-Scope).
* **Update**: [state/session-lifecycle.md](state/session-lifecycle.md) — neuer #233-Abschnitt (Befund, Regel, Tests, Release auf dem A03, Owner-Check, offener Diagnose-Nebenfaden: Sofort-Pause nach Send klären); `sources` um #233 ergänzt.
* **Update**: [ARCHITECTURE.md](ARCHITECTURE.md) — `ImeLeftoverPolicy`-Zeile um `CANCEL_UNTOUCHED` + `touched`/`pausedDurationMs`/Floor ergänzt.
* **Update**: [DECISIONS.md](DECISIONS.md) (Router-Zeile), [decisions/index.md](decisions/index.md) (30 → 31), [state/index.md](state/index.md) (12 → 13), [index.md](index.md) (decisions 229 → 230, state 71 → 72).
* **Update**: [HANDOFF.md](HANDOFF.md), [STATE.md](STATE.md) — #233 als neuer Top-Eintrag (OPEN, `owner-verdict`, Release auf dem A03); Statuszeile + Device-Note (A03 trägt `db2e420` in place; das Zombie-Messgerät).
* **Update (not knowledge)**: `docs/FEATURES.md` — ein Nutzersatz (#233: eine unbenutzte Aufnahme wird beim App-Wechsel lautlos verworfen und landet nie in der Workbench).

## 2026-12-01 (#232, Runde 3 — die Blink-Designentscheidung: ALPHA ausschließlich, kräftiges Rot bleibt, `8835a6f`)

* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — neue Sektion „The blink rule" (Owner-Designentscheidung): der Blink lebt AUSSCHLIESSLICH im Alpha (Farbe statisch, nur die Aktionsleiste pulsiert 0,3↔1,0); NIE eine Farbwelle als Ersatz; das Pulse-Rot bleibt kräftig (`#D50000`/`#FF1744`); Scope (nur Aktionsleiste blinkt, Mitschrift neutral, Mistkübel leert).
* **Update**: [decisions/ime-field.md](decisions/ime-field.md) — neue Entscheidung 2026-12-01 (Runde 3): der Farbwellen-Exkurs revoked, `PulseAlphaPolicy` 1:1 zurück (gescoped auf die Aktionsleiste), `PulseColorPolicy` wieder die reine Schaltentscheidung, Wellen-Farben gelöscht; zwei getrennte Owner-Entscheidungen dokumentiert (Mechanik = Alpha, Farbe = kräftiges Rot); Hell-Tiefpunkt-Mischung als Tradeoff (Stellhebel `BREATH_FLOOR`).
* **Update**: [state/ime-field.md](state/ime-field.md), [HANDOFF.md](HANDOFF.md) — die #232-Einträge auf den Alpha-Ist-Stand korrigiert (Farbwellen-Formulierungen ersetzt, Tests/Release aktualisiert).
* **Update**: [PulseColorPolicyTest/ImeBlinkScopeTest] Pins auf Alpha-Semantik gedreht (Code, nicht Knowledge — im `8835a6f`-Commit).

## 2026-12-01 (#232 — IME-Redesign: Vorschau oben, Farwellen-Blink, `d9b10e7`)

* **Update**: [decisions/ime-field.md](decisions/ime-field.md) — neue Entscheidung 2026-12-01 (#232): Layout-Neuordnung (Vorschau ganz oben), Wachsen-und-Scrollen (MaxHeightScrollView, on-demand-Zeilenmessung, Layout-Change-Listener als deterministischer Auto-Scroll-Haken), Blink-Umfang (nur die Aktionsleiste; Config-Leiste + Mitschrift statisch rot; PAUSED neutral) und der Farbverlauf zwischen deckenden Rots (`#D50000`/`#7F0808` hell, `#FF1744`/`#B71C1C` nacht, `#FF8A80` gelöscht); Neutral-Trennstriche (Rosa-Haarlinie vermieden) + best-effort-Spinf-Farbe als Tradeoffs.
* **Update**: [state/ime-field.md](state/ime-field.md) — neuer #232-Abschnitt (Tests, Release auf dem A03, Owner-Check-Verweis); der #213-Abschnitt trägt den Superseded-Verweis auf den Farbverlauf; `sources` um #232/#213 ergänzt. **Nachgetragen 2026-12-01:** die ersten zwei Owner-Befunde (Mitschrift neutral statt rot; Mistkübel entleert die Mitschrift sofort, `977f5b0`) + Release auf allen drei Geräten.
* **Update**: [pitfalls/testing.md](pitfalls/testing.md) — neuer Pitfall: Robolectric (Legacy-Graphics) misst JEDEN Text gleich hoch — Layout-Pins über `setMinHeight`/synthetische Kinder treiben, nicht über Textlänge; kein `setMaxHeight` auf der Plattform-`ScrollView` (Kind ungebindet messen, sich selbst clampen); `OnLayoutChangeListener`-Parameter 5 = NEUES Bottom.
* **Update**: [DECISIONS.md](DECISIONS.md) (Router-Zeile), [decisions/index.md](decisions/index.md) (46 → 47), [pitfalls/index.md](pitfalls/index.md) (testing 31 → 32), [state/index.md](state/index.md) (ime-field 15 → 16).
* **Update**: [HANDOFF.md](HANDOFF.md), [STATE.md](STATE.md) — #232 als neuer Top-Eintrag (OPEN, `owner-verdict`, Release auf dem A03); Statuszeile + Focus + Device-Notes (A03 trägt `d9b10e7` in place).
* **Update (not knowledge)**: `docs/FEATURES.md` — ein Nutzersatz (#232: die Vorschau wächst oben bis zur halben freien Höhe und scrollt dann; nur die Buttons unten blinken rot).

## 2026-11-29 (#231 — Welle 3 des Epics #227: der kontrollierte Rückbau, `320694f`)

* **Update**: [decisions/ime-field.md](decisions/ime-field.md) — neue Entscheidung 2026-11-29 (#231, Welle 3): die gelöschten Einheiten im Detail, der eine Lieferweg (lesbar ⇒ `insertResultText`, unlesbar ⇒ Held Delivery #207 — deckt jetzt jeden Send), die Zeitfenster-Begründung + AOSP-Belege (IME-seitiges `closeConnection()` ist ein No-Op; der Teardown-Commit läuft client-seitig über `finishComposingText`; kein Flag existiert — Plattform-Philosophie), der geschützte `EditorPort`-Seam.
* **Deprecation**: zwei #205-Maschinerie-Pitfalls („Fensterprobe dimensionieren", „B um die Selektion kürzen") sind supersedet und nach [HISTORY.md](HISTORY.md) verlagert; ein Einzeiler-Pointer bleibt für die Fensterprobe in `pitfalls/ime-field.md`; der #230-Wortskaliert-Pitfall trägt den #231-Verweis (Maschinerie gelöscht).
* **Update**: [pitfalls/ime-field.md](pitfalls/ime-field.md), [HISTORY.md](HISTORY.md) — wie oben (61 → 59 aktive Entries).
* **Update**: [DOMAIN.md](DOMAIN.md) — neuer Vokabular-Block „The dictation display (IME side, epic #227)": Mitschrift / Take / Send / ⌫-trash / Journal-Workbench.
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — neue Sektion „The field contract": der Send/⌫-Symmetrie-Satz (Owner-Wording, verbatim zu halten) + Sprachregel (Plattform-Mechanik spricht Englisch).
* **Update**: [state/ime-field.md](state/ime-field.md) — neuer #231-Abschnitt (Löschliste, eine Lieferweg, Mitschrift-Überleben, Tests/Greps, Owner-Check); der #230-Abschnitts-Verweis „Welle 3 löscht" auf den Ist-Stand korrigiert; `sources` um #231 ergänzt.
* **Update**: [DECISIONS.md](DECISIONS.md) (Router), [decisions/index.md](decisions/index.md), [pitfalls/index.md](pitfalls/index.md), [state/index.md](state/index.md), [index.md](index.md) — Router-Zeile + Counts (decisions 227 → 228, pitfalls 296 → 294, state 69 → 70).
* **Update**: [HANDOFF.md](HANDOFF.md), [STATE.md](HANDOFF.md, STATE.md) — #231 als neuer Top-Eintrag (CLOSED, Geräte-Install + Owner-Check pending: kein Gerät an USB); Statuszeile: Epic #227 code-complete; #205/#207 als obsolet geschlossen vermerkt.
* **Update (not knowledge)**: `docs/FEATURES.md` — ein Nutzersatz (#231: das Feld wird nur noch von Send/⌫ angetastet, die Vorschau-Maschinerie ist weg).

## 2026-11-29 (#230 — Welle 2 des Epics #227: Vertrag C Default OFF + stiller Park, `ca635d9`)

* **Update**: [decisions/ime-field.md](decisions/ime-field.md) — neue Entscheidung 2026-11-29 (#230, Welle 2a): `ime_live_preview` Default OFF (Send ist der einzige Commit), Checkbox-Eintrag gelöscht (Pref-Key inert, #175), Mitschrift am eigenen `transcriptEnabled`-Gate (Read-once pro Session, entkoppelt von `livePreview.enabled`); AOSP-Wortskalierung als Begründung.
* **Update**: [decisions/session-lifecycle.md](decisions/session-lifecycle.md) — neue Entscheidung 2026-11-29 (#230, Welle 2b): der stille Park — PAUSED hält kein FGS mehr (beide Handler + `onDestroy`), #218-Notification gelöscht, bewusste #83-Abweichung (Snapshot + Journal + `restore()` sind der Vertrag).
* **Deprecation**: der #218-Entry („Pause korrigiert nur die Notification, nie das FGS", 2026-11-28) ist supersedet und nach [HISTORY.md](HISTORY.md) verlagert; ein Einzeiler-Pointer bleibt in `decisions/session-lifecycle.md`, der Router `DECISIONS.md` verlor die #218-Zeile.
* **Update**: [pitfalls/ime-field.md](pitfalls/ime-field.md) — neuer Pitfall: „Composing ist wortskaliert — die Dehnung erzeugte die ganze Reconcile-Maschinerie."
* **Update**: [state/ime-field.md](state/ime-field.md), [state/session-lifecycle.md](state/session-lifecycle.md) — je ein #230-Abschnitt (2a bzw. 2b) mit Tests, Geräte-Install und Owner-Checks; `sources` um #230 ergänzt (#218 aus session-lifecycle-`sources` entfernt).
* **Update**: [HANDOFF.md](HANDOFF.md), [STATE.md](STATE.md) — #230 als neuer Top-Eintrag (Owner-Check a/b/c, Geräte-Install: Pixel 10a installiert, OnePlus + A03 nicht angeschlossen); Current Focus: Welle 2 implementiert; der gelöste Follow-up-Kandidat (`else -> Unit`) ist aus HANDOFF raus; die #218-Owner-Checks sind im HANDOFF-Entry als supersedet vermerkt; der erledigte Automation-Retarget-Punkt ist aus STATE-Pending raus.
* **Update (not knowledge)**: `docs/FEATURES.md` — zwei Nutzersätze (2a: Send committet, das Feld bleibt bis dahin leer; 2b: Pause lässt die Statusleiste schweigen) und der überholte #218-Satz (Pausen-Icon in der Statusleiste) entfernt.

## 2026-11-29 (#229 — Welle 1 des Epics #227: die Mitschrift in der Tastaturleiste, 57a8484)

* **Update**: [state/ime-field.md](state/ime-field.md) — neuer #229-Abschnitt (Layout `dictation_transcript` zwischen den Reihen, Datenquelle `Event.DisplayChanged` vor den Stream-Guards, Content an der #118-Drossel vorbei, Sichtbarkeitsmatrix, Gate am `livePreview.begin(!shared && …)`-Seam mit den dokumentierten Welle-1-Kopplungen, Kill-Switch `ime_transcript`, Tests, Geräte-Install); `sources` um #229 ergänzt.
* **Update**: [HANDOFF.md](HANDOFF.md), [STATE.md](STATE.md) — #229 als neuer Top-Eintrag (Owner-Check, Geräte-Install: Pixel 10a installiert, OnePlus + A03 nicht angeschlossen); Current Focus: Welle 1 implementiert.
* **Update**: [index.md](index.md), [state/index.md](state/index.md) — Counts neu gezählt (state 66 → 67, ime-field 12 → 13).
* **Update (not knowledge)**: `FEATURES.md` (repo root) — ein Nutzersatz (#229: die Mitschrift wächst in der Leiste, das Feld bleibt bis Send unberührt).

## 2026-11-29 (#228 — Welle 0 des Epics #227: der Mistkübel zeigt sofort 0:00, 52aba27)

* **Update**: [state/ime-field.md](state/ime-field.md) — neuer #228-Abschnitt (Befund: Timer zeigte die weggeworfene Dauer, im PAUSED eingefroren; Ursache: `flush()` erhält den State, die unveränderte Ui-Signatur fiel unter die #118-Drossel; Fix `52aba27`: `invalidateUiRender()` + `applyUiState()` im Flush-Handler — Nutzeraktion schlägt die Drossel, Prinzip wie Pause/Resume #218; `ImeFlushTimerTest.kt`, Owner-Check); `sources` um #228 ergänzt.
* **Update**: [HANDOFF.md](HANDOFF.md) — #228 als neuer Top-Eintrag mit Owner-Check und Geräte-Install-Vermerk (Pixel 10a installiert, OnePlus + A03 nicht angeschlossen); Follow-up-Notiz: redundantens `else -> Unit` an `PolishedVoiceInputIME.kt:1128` (Release-Kompiler-Warnung, pre-existing, gehört zu keinem Issue, nicht fixen).
* **Update**: [STATE.md](STATE.md) — Statuszeile führt #228 (Geräte-Install-Vermerk, Reinstall-Pending); Current Focus: Epic #227 als aktiv vermerkt (Drift-Korrektur — die Zeile behauptete „No epic is active"), Owner-verdict-Queue um #228/#226/#225 ergänzt.
* **Update (not knowledge)**: `FEATURES.md` (repo root) — ein Nutzersatz (#228: Mistkübel zeigt nach dem Druck sofort 0:00, auch bei geparktem Take).
* **Update**: [index.md](index.md), [state/index.md](state/index.md) — Counts neu gezählt (state 65 → 66, ime-field 11 → 12).

## 2026-11-29 (#226 — Leftovers never announce themselves: Banner gelöscht, lautlose Recovery ab Prozessstart, bd63136)

* **Update**: [decisions/session-lifecycle.md](decisions/session-lifecycle.md) — neue Entscheidung 2026-11-29 (#226): Banner gelöscht (supersede #188-D6/#191-Banner-Klausel), Prozessstart-Trigger, stummer Auto-Pfad (`Outcome.manual`), `ReplayBlocked` → `markReplayFailure` → When-line bevorzugt `lastReplayFailure`.
* **Update**: [decisions/workbench.md](decisions/workbench.md) — die #191-Banner-Klausel um den SUPERSEDED-Hinweis ergänzt; Verweis auf die #226-Entscheidung in session-lifecycle.
* **Update**: [state/session-lifecycle.md](state/session-lifecycle.md), [state/workbench.md](state/workbench.md) — neue #226-Abschnitte (Pixel-Diagnose: drei INTERRUPTED-Sessions, blockierter #225-Lauf, ehrliche When-line); `sources` um #226 ergänzt.
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — die „Banner is the only entry point"-Regel ersetzt durch „Leftovers never announce themselves" (#226: stille Seiten, stummer Auto-Pfad, drei Trigger, `lastReplayFailure`).
* **Update**: [ARCHITECTURE.md](ARCHITECTURE.md) — `WorkbenchPage(s)`-Zeile (newestLeftoverIndex tot), `WorkbenchActivity`-Zeile (#226: Banner gelöscht, stiller Auto-Pfad), `PolishedRecognitionApp`-Zeile (Prozessstart-Trigger).
* **Update**: [HANDOFF.md](HANDOFF.md), [STATE.md](STATE.md) — #226 als neuer Top-Eintrag; A03-USB-Ausfall vermerkt.
* **Update**: [DECISIONS.md](DECISIONS.md), [decisions/index.md](decisions/index.md) — neuer Eintrag, Counts (28 → 29).
* **Update (not knowledge)**: `FEATURES.md` (repo root) — der #226-Nutzersatz ersetzt den #225-Satz.

## 2026-11-29 (#225 — A fixed cause heals its own residue: Auto-Retry als Ausschlussliste, 525779c)

* **Update**: [decisions/session-lifecycle.md](decisions/session-lifecycle.md) — neue Entscheidung 2026-11-29 (#225): `autoRetryable` als Ausschlussliste (AUTH/BUDGET/COMPLETED draußen, PROTOCOL/TERMINAL einmal pro Prozess drin), das Owner-Prinzip „kein bleibender Störzustand durch ein unvollständiges Diktat", die unberührte 1:1-Retry-Regel (4xx nie wiederholen); der #185-Eintrag (d) um den SUPERSEDED-Hinweis zur Auto-Retry-Scope ergänzt.
* **Update**: [state/session-lifecycle.md](state/session-lifecycle.md) — neuer #225-Abschnitt (Gegenbeispiel 09:25/09:53, Fix 525779c, unveränderte `attemptsFor`, Dok-Updates, Verifikation, Owner-Check); `sources` um #225 ergänzt.
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — die explizite 4xx-Prinzip-Sentence oben in „STT failure classes"; die Recovery-Regel auf „Auto-retry what may heal (exclusion list, #225)" umgeschrieben. (Bereits im Code-Commit 525779c.)
* **Update**: [HANDOFF.md](HANDOFF.md) — #225 als neuer Top-Eintrag mit Owner-Check.
* **Update**: [STATE.md](STATE.md) — Statuszeile führt #225, Current Focus um #225 ergänzt.
* **Update (not knowledge)**: `FEATURES.md` (repo root) — ein Nutzersatz (#225, im Code-Commit).
* **Update**: [DECISIONS.md](DECISIONS.md), [decisions/index.md](decisions/index.md) — neuer Eintrag, Count 27 → 28.

## 2026-11-29 (#224 — Groq-Regression: die Wire-Identitätsfelder sind weg, die Kopplung bleibt lokal, 6fb6e87)

* **Update**: [decisions/stt-providers.md](decisions/stt-providers.md) — neue Entscheidung 2026-11-29 (#224): Request↔Fragment-Kopplung ist LOKAL, die Leitung trägt keine Identität; #184s Entscheidung (gleicher Eintrag) nach [HISTORY.md](HISTORY.md) verschoben; der #183-Eintragaires `@PartMap`-Verweis korrigiert.
* **Update**: [state/stt-providers.md](state/stt-providers.md) — neuer #224-Abschnitt (Vorfall, Wurzel, Fix 6fb6e87, Prinzip, bewusst aufgegebenes serverseitiges Dedupe, Owner-Check); der #184-Abschnitt nach [HISTORY.md](HISTORY.md) verschoben.
* **Update**: [pitfalls/stt-providers.md](pitfalls/stt-providers.md) — neuer Bullet: „unknown fields are ignored" ist eine Annahme, Groq 400t unbekannte multipart-Felder; die Leitung bekommt nur dokumentierte Felder.
* **Update**: [HISTORY.md](HISTORY.md) — zwei SUPERSEDED-Einträge (decisions + state #184) mit Grund #224.
* **Update**: [HANDOFF.md](HANDOFF.md) — #224 als neuer Top-Eintrag mit Owner-Check; Rest unverändert.
* **Update**: [STATE.md](STATE.md) — Statuszeile führt #224, Current Focus um #224 ergänzt.
* **Update**: [index.md](index.md), [pitfalls/index.md](pitfalls/index.md) — Counts neu gezählt (294 → 295).

## 2026-11-28 (#223 — Import/Export Plaintext Config, b6f5872)

* **Update**: [state/settings.md](state/settings.md) — neuer #223-Abschnitt (ConfigTransfer v1 JSON, drei Prefs-Dateien, replace-all atomar, excluded device-learned data, beide SAF-Flows mit Warn-Dialogen, Verifikationsstand, Owner-Check); `sources` um #223 ergänzt.
* **Update**: [pitfalls/foundations.md](pitfalls/foundations.md) — neuer Bullet: literales `*/*` in einem KDoc-Blockkommentar terminiert den Kommentar auch in Backticks (zwei Compile-Zyklen in #223).
* **Update**: [pitfalls/device-lab.md](pitfalls/device-lab.md) — zwei neue Bullets: Pixel 10a/GrapheneOS blockiert USB-Daten bei gesperrtem Bildschirm (adb verschwindet nach Reboot), und die offene App-DNS-Diagnose hinter dem OpenVPN-Split-Tunnel (Shell löst auf, Apps nicht; „Block connections without VPN" als Hauptverdächtiger; murl-unbound-Experiment reverted).
* **Update**: [HANDOFF.md](HANDOFF.md) — #223 als neuer Top-Eintrag mit Owner-Check; Rest unverändert.
* **Update**: [STATE.md](STATE.md) — Statuszeile führt #223, Settings-Count 5 → 6, Device Notes um den Pixel 10a ergänzt, A03-Zeile aktualisiert.
* **Update**: [index.md](index.md), [state/index.md](state/index.md), [pitfalls/index.md](pitfalls/index.md) — Counts neu gezählt.

## 2026-11-28 (#219 — Cross-App-Leftovers automatisch: Keep-Checkbox, Zombie-Pruning, owned Toast-Strip)

* **Update**: [decisions/session-lifecycle.md](decisions/session-lifecycle.md) — Entscheidung 2026-11-28: die `cross_app_keep`-Checkbox entscheidet über die Sicherung fremd-app-Leftovers (EIN Toast mit App-Namen vs. pre-#217-Discard mit Benennungs-Toast), Zombie-Löschung Owner-gesegnet, Hint bleibt zweiwegig, Toast-Dauer 5,5 s bleibt; Preparer-Idle-Poll dokumentiert, nicht gefixt.
* **Update**: [state/session-lifecycle.md](state/session-lifecycle.md) — neuer #219-Abschnitt (`keepInWorkbench`-Parameter, Einstellung VOR dem Cancel, Zombie-Pruning in `scanLeftovers`, reason-aware Hint, Review-/Test-Stand, die drei Owner-Checks).
* **Update**: [state/settings.md](state/settings.md) — neuer #219-Abschnitt: `cross_app_keep` (AdvancedActivity, Draft/Apply) + `SettingsStore.appDisplayName` als App-Label-Resolver; `sources` um #219 ergänzt.
* **Update**: [state/workbench.md](state/workbench.md) — neuer #219-Welle-Abschnitt: Zombie-Pruning im Scan, reason-aware Hint, der `WorkbenchToastStripHost`-Overlay (ANCHOR_FRACTION 0.6).
* **Update**: [state/ime-field.md](state/ime-field.md) — neuer #219/#222-Abschnitt: `ToastStrip` als gedocktes erstes Kind von `ime_root`, `Toasts`-Registry keyed by Context, Attach-Fenster (sichtbare Input-View) aus dem review-fix `9bb3cb9`, Strip-Farben in beiden Paletten.
* **Update**: [pitfalls/testing.md](pitfalls/testing.md) — neuer Bullet: ein isoliert 3/3 roter Test ist KEIN Flake (Rennen innerhalb des synchronen Releases; Hebel = #186-Gate-Seam; Sub-Agenten-„bekannter Flake"-Abtut-Bericht ist ein Verifikations-Gate-Verstoß).
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — neue bindende Sektion „Owner Workflow" (Beobachtungen → Issues ohne Ticket-Nummern im Chat, Tester-Checklisten mit Erwartung, `docs/FEATURES.md` wächst automatisch, `owner-verdict`-Label + wöchentliche Auto-Close-Automation).
* **Update**: [HANDOFF.md](HANDOFF.md) — überschrieben: #219 als neuer Top-Eintrag (+ #222), #218/#217/#214/#153 verdichtet mit Owner-Checks erhalten, #207/#210/#205 verdichtet (alle owner-verdict OPEN), offen bleiben #156, der #118-Churn-Check und der neue Automation-Retarget-Task; geschlossene Blöcke (#213/#212/#211/#209/#208/#189/#201/#204/#193/#198–#200/#192/#191/#118/#152, Checklisten-Items) nach HISTORY verlagert.
* **Update**: [STATE.md](STATE.md) — überschrieben: Statuszeile führt #219, Shipped-Links mit neuen Counts, Pending gesäubert (#142/#138/#120/#123/Residuenzeile/F-Droid-Watch geprüft und entfernt), Device Notes auf den 2026-11-28-Doppel-Install aktualisiert.
* **Update**: [ARCHITECTURE.md](ARCHITECTURE.md) — `ImeLeftoverPolicy`-Zeile um `keepInWorkbench`/`cross_app_keep` ergänzt, neue `Toasts`/`ToastStrip`/`ToastStripPolicy`-Zeile.
* **Update**: [DECISIONS.md](DECISIONS.md) — die „ten newest" auf #219/#218/#217/#214/… aufgefrischt (die Liste war seit #205 stehen geblieben).
* **Update**: [AGENTS.md](../../AGENTS.md) — neuer Owner-Workflow-Block (Englisch, Kurzfassung, Details in CONVENTIONS.md).
* **Creation**: [docs/FEATURES.md](../../docs/FEATURES.md) — „Was funktioniert" (Intro + vier nutzersichtbare Sätze, neueste zuerst).
* **Deprecation → HISTORY.md**: die abgeschlossenen HANDOFF-Blöcke und die geprüften STATE-Pending-Items (siehe oben).
* **Update**: [index.md](index.md), [decisions/index.md](decisions/index.md), [state/index.md](state/index.md), [pitfalls/index.md](pitfalls/index.md) — Counts neu gezählt.

## 2026-11-28 (#218 — PAUSED-Notification mit Pause-Icon)

* **Update**: [state/session-lifecycle.md](state/session-lifecycle.md) — neuer #218-Abschnitt (Screenshot-Befund, PAUSED fiel in `else -> Unit`, #118-Zeitstempel-Quirk, Icon-Parameter in beiden Services, offener Owner-Check).
* **Update**: [decisions/session-lifecycle.md](decisions/session-lifecycle.md) — Entscheidung 2026-11-28: Pause korrigiert nur die Anzeige, das FGS bleibt (harte #83-Randbedingung); Pause/Resume als echter Textwechsel liefert ehrliche Churn-Zeitstempel.
* **Update**: [HANDOFF.md](HANDOFF.md) — #218 als neuer Top-Eintrag (offen bis zum Owner-Gerätecheck).
* **Update**: [STATE.md](STATE.md) — Statuszeile um #218 ergänzt.
* **No change**: [pitfalls/](pitfalls/index.md) (die #83-Randbedingung war schon korrekt dokumentiert und wurde nicht angetastet), [CONVENTIONS.md](CONVENTIONS.md), [DOMAIN.md](DOMAIN.md), [ARCHITECTURE.md](ARCHITECTURE.md), [state/ime-field.md](state/ime-field.md), [state/workbench.md](state/workbench.md), [index.md](index.md), [state/index.md](state/index.md), [decisions/index.md](decisions/index.md), [HISTORY.md](HISTORY.md).

## 2026-11-27 (#217 — Cross-App-Release an die Werkstatt + Tastatur-Glyph)

* **Update**: [decisions/session-lifecycle.md](decisions/session-lifecycle.md) — Entscheidung 2026-11-27: der Cross-App-Einstieg sichert den Take statt zu stallen (`ImeLeftoverPolicy`-Matrix, `releaseToRecovery` mit Tail-Flush + Backlog-Journaling, Out-of-band-Kick, Duplikat-frei-Konstruktion, Glyphen-Tausch); revidiert #113s „in-flight not counted" für diesen Pfad.
* **Update**: [pitfalls/session-lifecycle.md](pitfalls/session-lifecycle.md) — neuer Bullet: der Kept-Guard ist jetzt der Fallback (Journal-Schreibfehler), das Release der Normalpfad; Glyph-Fehllesbarkeit (Close neben Mistkübel) als echtes Pitfall dokumentiert.
* **Update**: [state/session-lifecycle.md](state/session-lifecycle.md) — neuer #217-Abschnitt (Befund, Regel, Toast/Kick, Tests, offener Owner-Check).
* **Update**: [ARCHITECTURE.md](ARCHITECTURE.md) — `AutoStartPolicy`-Zeile aktualisiert (FRESH_START → ImeLeftoverPolicy) + neue `ImeLeftoverPolicy`-Zeile.
* **Update**: [HANDOFF.md](HANDOFF.md) — #217 als neuer Top-Eintrag (offen bis zum Owner-Gerätecheck; Checkliste a/b/c).
* **Update**: [STATE.md](STATE.md) — Statuszeile um #217 ergänzt.
* **No change**: [state/ime-field.md](state/ime-field.md), [state/workbench.md](state/workbench.md), [decisions/](decisions/index.md), [CONVENTIONS.md](CONVENTIONS.md), [DOMAIN.md](DOMAIN.md), [index.md](index.md), [state/index.md](state/index.md), [HISTORY.md](HISTORY.md).

## 2026-11-26 (#214-Nachtrag — Token-Tresor pro Provider-URL)

* **Update**: [state/settings.md](state/settings.md) — neuer Abschnitt: der geteilte Token-Tresor (`canonicalUrl → token`) im Secrets-File, `canonicalProviderUrl` (Slash/Groß-klein), Auflöseordnung (aktiv schlägt Tresor), Owner-Regel (unvalidiertes Fummelei ist wertlos, URL-Wechsel füllt IMMER aus dem Tresor), Tests.
* **Update**: [decisions/stt-providers.md](decisions/stt-providers.md) — Entscheidung 2026-11-26: drei Regeln des Tresors (pro URL, aktiv schlägt Tresor, Validierungszustand statt Berührung).
* **Update**: [HANDOFF.md](HANDOFF.md) — #214-Nachtrag als neuer Top-Eintrag (offen bis zum Owner-Check; #214 wurde wieder geöffnet).
* **Update**: [STATE.md](STATE.md) — Statuszeile um den #214-Nachtrag ergänzt.
* **No change**: [state/stt-providers.md](state/stt-providers.md), [pitfalls/](pitfalls/index.md), [CONVENTIONS.md](CONVENTIONS.md), [DOMAIN.md](DOMAIN.md), [ARCHITECTURE.md](ARCHITECTURE.md), [index.md](index.md), [state/index.md](state/index.md), [decisions/index.md](decisions/index.md), [HISTORY.md](HISTORY.md).

## 2026-11-26 (#214 — Feldfehler löschen sich beim Editieren selbst, #5-Vertrag restauriert)

* **Update**: [state/settings.md](state/settings.md) — neuer #214-Abschnitt: Gerätestfund (rote Kugel trotz korrektem Token), Ursache (die `75fd935`-Fehlerlösche-Hälfte starb im #212-Umbau — KDoc behauptete sie weiter), Fix (`draftWatcher(field, write)` räumt bei nicht-stummen Textwechseln den Fehler weg), Tests, Close.
* **No change**: [state/stt-providers.md](state/stt-providers.md), [decisions/](decisions/index.md), [pitfalls/](pitfalls/index.md), [CONVENTIONS.md](CONVENTIONS.md), [DOMAIN.md](DOMAIN.md), [ARCHITECTURE.md](ARCHITECTURE.md), [index.md](index.md), [state/index.md](state/index.md), [HISTORY.md](HISTORY.md).

## 2026-11-26 (#153 — Session-Header-Welle: x-opencode-session, NUR für den Go-Endpunkt)

* **Update**: [state/settings.md](state/settings.md) — #153-Abschnitt um die Session-Header-Welle ergänzt; **Drift korrigiert**: die Web-Doku-Aussage „Header nicht mehr nötig" war falsch (Gerät: HTTP 400) — der Header wird jetzt exklusiv für Go-URLs (`opencode.ai` + `/inference/go/`) gesendet, Owner-Anforderung.
* **Update**: [state/stt-providers.md](state/stt-providers.md) — Header-Anforderung als Gerätebefund im #153-Abschnitt nachgetragen („Not verified"-Bullet präzisiert).
* **Update**: [HANDOFF.md](HANDOFF.md) — #153-Block auf den Session-Header-Stand korrigiert.
* **No change**: [decisions/](decisions/index.md), [pitfalls/](pitfalls/index.md), [CONVENTIONS.md](CONVENTIONS.md), [DOMAIN.md](DOMAIN.md), [ARCHITECTURE.md](ARCHITECTURE.md), [index.md](index.md), [state/index.md](state/index.md), [HISTORY.md](HISTORY.md).

## 2026-11-26 (#153 — Preset-Welle: OpenCode Console + Go als LLM-Presets)

* **Update**: [state/settings.md](state/settings.md) — #153-Abschnitt um die Preset-Welle ergänzt: „OpenCode" (`…/inference/openai/v1/`) + „OpenCode Go" (`…/inference/go/openai/v1/`), Default `glm-5.3-flash`, Recherche-Fund (Vokabel pro Modell, `#variant` = Reasoning-Effort in OpenCodes Config), Caveats (Go-Free-403, `x-opencode-session` nicht gesendet), Preset-Owner-Check.
* **No change**: [state/stt-providers.md](state/stt-providers.md), [decisions/](decisions/index.md), [pitfalls/](pitfalls/index.md), [CONVENTIONS.md](CONVENTIONS.md), [DOMAIN.md](DOMAIN.md), [ARCHITECTURE.md](ARCHITECTURE.md), [index.md](index.md), [state/index.md](state/index.md), [HISTORY.md](HISTORY.md).

## 2026-11-26 (#153 — Reasoning-Efforts des LLM-Modells als Einstellung)

* **Creation**: [state/settings.md](state/settings.md) — neuer #153-Abschnitt: konditioneller Reasoning-Spinner in der LLM-Sektion (nur bei kommunizierten `capabilities.reasoning.effort`-Levels), keine synthetische „Default"-Option (Owner-Wunsch), Spinner unselektiert = nichts senden, Invarianten über `updateReasoningRow()`, Draft/Apply-Fäden + Normalisierung im Apply.
* **Update**: [state/stt-providers.md](state/stt-providers.md) — neuer #153-Abschnitt auf der Wire-Seite: `reasoning_effort`-Member nur bei gesetztem Wert, `ModelEntry.capabilities` additiv, Capability-Cache, Scope-Guard (nur LLM-Pfad), offene End-to-End-Verifikation dokumentiert.
* **Update**: [HANDOFF.md](HANDOFF.md) — #153-Block oben (implementiert, offen bis Owner-Gerätecheck); der abgeschlossene #213-Block auf seinen Close verdichtet.
* **Update**: [STATE.md](STATE.md) — Statuszeile führt #153, #213 auf Close verdichtet.
* **No change**: [decisions/](decisions/index.md), [pitfalls/](pitfalls/index.md), [CONVENTIONS.md](CONVENTIONS.md), [DOMAIN.md](DOMAIN.md), [ARCHITECTURE.md](ARCHITECTURE.md), [index.md](index.md), [state/index.md](state/index.md), [HISTORY.md](HISTORY.md).

## 2026-11-26 (#213 — Icon-Welle: rahmenlose größere Workbench-Icons, Tooltips, Header space-around)

* **Update**: [state/workbench.md](state/workbench.md) — neuer #213-Icon-Welle-Abschnitt: `WorkbenchIconButton` (borderless, 48dp, 1.5×) für alle Workbench-Icon-Buttons, Polish icon-only + Icon-Dim statt „Polishing…", native Tooltips, Header-Gewichts-Slots; Test-Umbau dokumentiert.
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — AppButton-Regel um die WorkbenchIconButton-Regel ergänzt (borderless + Tooltip + 48dp/1,5×, In-flight auf Alpha); Inset-Absatz differenziert: `selectableItemBackgroundBorderless` ist erlaubt, plain `selectableItemBackground` bleibt verboten (#173).
* **Update**: [HANDOFF.md](HANDOFF.md) — #213-Block um die Icon-Welle erweitert (Punkt 5 + zusätzliche Owner-Checks).
* **Update**: [STATE.md](STATE.md) — Statuszeile um die Icon-Welle (`b5cefbd`) erweitert.
* **No change**: [decisions/](decisions/index.md), [pitfalls/](pitfalls/index.md), [DOMAIN.md](DOMAIN.md), [ARCHITECTURE.md](ARCHITECTURE.md), [index.md](index.md), [state/index.md](state/index.md), [HISTORY.md](HISTORY.md).

## 2026-11-26 (#213 — Korrektur-Welle: rote SCHRIFT statt Hintergrund, Cursor-Fix, Button-Padding)

* **Update**: [state/ime-field.md](state/ime-field.md) — #213-Abschnitt neu geschrieben: Hintergrund nie rot (statischer roter Balken war das Artefakt), Schrift durchgehend rot nur im RECORDING, PulseColorPolicy als reine Zustands-Schaltentscheidung.
* **Update**: [state/workbench.md](state/workbench.md) — #213-Korrekturabschnitt: Cursor-Fix (`writeRaw`, kein redundantes setText) und Button-Padding-Fix (4dp uniform + includeFontPadding=false + ic_polish 16dp).
* **Update**: [HANDOFF.md](HANDOFF.md) — #213-Block auf Korrekturstand (beide Geräte installiert).
* **Update**: [STATE.md](STATE.md) — Statuszeile auf Korrekturstand.
* **No change**: [decisions/](decisions/index.md), [pitfalls/](pitfalls/index.md), [CONVENTIONS.md](CONVENTIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [index.md](index.md), [HISTORY.md](HISTORY.md).

## 2026-11-26 (#213 — rotes IME + Workbench-Polished-Zone + AppButton implementiert)

* **Update**: [state/workbench.md](state/workbench.md) — neuer #213-Abschnitt: Summary-Zeile trägt trash · promote · copy (eine Zeile weniger), unten nur Copy, AppButton-Regel, Test-Pins.
* **Update**: [state/ime-field.md](state/ime-field.md) — neuer #213-Abschnitt: Recording-Rot als konstanter Grund, `PulseColorPolicy` (Alpha+Rot-Puls des Vordergrunds), Weiß-Vordergrund in beiden Modi.
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — neue UI-Regel „AppButton": alle Text-Buttons tragen `@style/AppButton` (`app_button_bg`), ImageButtons ausgenommen, Polish text-then-icon.
* **Update**: [HANDOFF.md](HANDOFF.md) — #213-Block oben (implementiert, offen bis Owner-Gerätechecks; vier Checks).
* **Update**: [STATE.md](STATE.md) — Statuszeile führt #213.
* **Update**: [index.md](index.md) + [state/index.md](state/index.md) — Section-Counts (Workbench 7, IME 8, State 48).
* **No change**: [decisions/](decisions/index.md), [pitfalls/](pitfalls/index.md), [DOMAIN.md](DOMAIN.md), [ARCHITECTURE.md](ARCHITECTURE.md), [HISTORY.md](HISTORY.md).

## 2026-11-26 (#212 — geschlossen: Owner-Urteil auf dem Gerät + Polish-Welle)

* **Update**: [state/settings.md](state/settings.md) — #212-Abschnitt auf CLOSED gesetzt; Polish-Welle dokumentiert (H1-Titel + LLM-Control-Überschrift `3c24afc`, 13 Divider `5f63b29`, About-Tausch `81992d2`, Kontrast-Tausch `96cc343`: Divider in `text_secondary`, `colorControlNormal` → `control_quiet` ~20 %).
* **Update**: [HANDOFF.md](HANDOFF.md) — #212-Block auf CLOSED umgeschrieben (Kommit-Liste, Hinweis auf Samsung-Nachhol-Install, #156-Auswirkung).
* **Update**: [STATE.md](STATE.md) — Statuszeile: #212 geschlossen; #138 versehentlich entfernt und sofort wiederhergestellt (offen bleibt offen).
* **No change**: [decisions/](decisions/index.md), [pitfalls/](pitfalls/index.md), [CONVENTIONS.md](CONVENTIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [index.md](index.md), [HISTORY.md](HISTORY.md).

## 2026-11-26 (#212 — Settings-Übersicht + vier Kategorien-Screens implementiert)

* **Creation**: [state/settings.md](state/settings.md) — neues State-Theme `settings` mit dem #212-Abschnitt (Übersicht, vier Screens, Draft/Apply, Back-Mechanik, Draft-Randfälle, Tests).
* **Update**: [state/index.md](state/index.md) und [index.md](index.md) — Theme `settings` ergänzt (8 Themes, 46 State-Sections).
* **Update**: [HANDOFF.md](HANDOFF.md) — #212-Block oben (implementiert, offen bis Owner-Gerätechecks; fünf Checks).
* **Update**: [STATE.md](STATE.md) — Statuszeile führt #212; Pending-Liste um den #212-Gerätecheck ergänzt.
* **Update**: [ARCHITECTURE.md](ARCHITECTURE.md) — `SettingsActivity`-Zeile auf die Übersicht umgeschrieben; neue Zeilen für die vier Category-Screens und `SettingsDraft`/`SettingsValidation` (Drift aus #45/#169-Text korrigiert).
* **No change**: [decisions/](decisions/index.md), [pitfalls/](pitfalls/index.md), [CONVENTIONS.md](CONVENTIONS.md), [DOMAIN.md](DOMAIN.md), [HISTORY.md](HISTORY.md).

## 2026-11-26 (#209 — geschlossen: Owner-Urteil auf dem Gerät, 32dp)

* **Update**: [HANDOFF.md](HANDOFF.md) — #209-Block auf „CLOSED (Owner-Urteil)" umgeschrieben; #210 bleibt der oberste offene Block.
* **Update**: [STATE.md](STATE.md) — Statuszeile: #209 geschlossen.
* **Update**: [state/workbench.md](state/workbench.md) — #209-Abschnitt auf CLOSED gesetzt, Owner-Urteil vermerkt.
* **No change**: [decisions/](decisions/), [pitfalls/](pitfalls/), [CONVENTIONS.md](CONVENTIONS.md), [index.md](index.md), [HISTORY.md](HISTORY.md).

## 2026-11-26 (#209 — zweite Stufe: Chevrons 24dp → 32dp)

* **Update**: [state/workbench.md](state/workbench.md) — #209-Abschnitt: Owner-Wunsch „eine Stufe größer", `1d9b1b4` (32dp), Pin auf `>= 32dp`, nächste Stufe 40dp+.
* **Update**: [HANDOFF.md](HANDOFF.md) — #209-Block auf 32dp umgeschrieben.
* **Update**: [STATE.md](STATE.md) — Statuszeile.
* **No change**: [decisions/](decisions/), [pitfalls/](pitfalls/), [CONVENTIONS.md](CONVENTIONS.md), [index.md](index.md), [HISTORY.md](HISTORY.md).

## 2026-11-26 (#209 — Chevron-Drawable-Follow-up: 22sp-Glyph → 24dp-ImageView)

* **Update**: [state/workbench.md](state/workbench.md) — der #209-Abschnitt erzählt den Bogen: erster Fix (22sp, `4bd3f19`), Owner-Zwischenurteil, zweiter Fix (`f2847f5`: 24dp `ic_chevron_down` + Rotation statt Glyphen), neuer Test-Pin.
* **Update**: [HANDOFF.md](HANDOFF.md) — #209-Block umgeschrieben (Drawable-Follow-up, offen bis Owner-Blick; „noch zu kleiner ⇒ Größen-Bump, keine Glyphen-Rückkehr").
* **Update**: [STATE.md](STATE.md) — Statuszeile: #211 geschlossen, #209-Follow-up offen, #210 folgt.
* **No change**: [decisions/workbench.md](decisions/workbench.md) (keine Design-Entscheidung — der dokumentierte „proper drawable, not a bigger font"-Pfad wurde ausgeführt), [pitfalls/](pitfalls/), [CONVENTIONS.md](CONVENTIONS.md), [index.md](index.md), [HISTORY.md](HISTORY.md).

## 2026-11-26 (#211 — geschlossen: Owner-Urteil auf dem Gerät)

* **Update**: [HANDOFF.md](HANDOFF.md) — #211-Block auf „CLOSED (Owner-Urteil)" umgeschrieben; #210 bleibt der oberste offene Block.
* **Update**: [STATE.md](STATE.md) — Statuszeile: #211 geschlossen; der Release-Install-Vermerk ist erledigt (beide Geräte).
* **Update**: [state/ime-field.md](state/ime-field.md) — #211-Abschnitt auf CLOSED gesetzt, Owner-Check als erledigt vermerkt.
* **No change**: [decisions/](decisions/), [CONVENTIONS.md](CONVENTIONS.md) (tragen die #211-Regel bereits vollständig), [pitfalls/](pitfalls/), [index.md](index.md), [HISTORY.md](HISTORY.md).

## 2026-11-26 (#211 — LLM-Checkbox zeigt den effektiven Zustand)

* **Update**: [state/ime-field.md](state/ime-field.md) — neuer #211-Abschnitt: Owner-Befund (angehakte, deaktivierte Box behauptet eine Politur, die nie passiert), Fix (`46761a3`: `!llmForcedOff && !settings.rawMode`), gedrehter Test-Pin + Rebind-Test, Owner-Check.
* **Update**: [decisions/workbench.md](decisions/workbench.md) — der #168-Display-Satz („shows the still-global state, 'off' would be a lie") als durch #211 superseded markiert; die Regel „nie `raw_mode` schreiben" bleibt unverändert.
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — der Conventions-Satz zur Toggle-Darstellung auf den effektiven Zustand umgeschrieben (#211).
* **Update**: [HANDOFF.md](HANDOFF.md) — #211-Block oben, offen bis Owner-Blick; Vermerk: kein Gerät angeschlossen, Release noch nicht installiert.
* **Update**: [STATE.md](STATE.md) — Statuszeile: #211 implementiert/offen, Release-Install ausstehend.
* **No change**: [pitfalls/](pitfalls/) (kein neuer Fallstrick — die alte #168-Begründung war ein Design-Irrtum, kein Werkzeug-Fehlverhalten), [index.md](index.md), [HISTORY.md](HISTORY.md) (die Supersession lebt als Anmerkung im decisions-Eintrag, der Eintrag selbst bleibt gültig).

## 2026-11-25 (#210 — Rotation erhält die Seite; Landscape nie fullscreen)

* **Update**: [state/workbench.md](state/workbench.md) — neuer #210-Abschnitt: Ursache (Instanzfelder ohne `onSaveInstanceState`, Compose-Fallback, `pendingTarget = NEW`), Fix (Restore + `pendingReloadSelection` + Attach-Self-Heal nach `reload()`), Tests, Owner-Check.
* **Update**: [state/ime-field.md](state/ime-field.md) — neuer #210-Abschnitt: das Landscape-Fullscreen-Default des `InputMethodService` (Extract-Editor = „weißes Feld + Done"), Override auf false, kein neuer Defect.
* **Update**: [pitfalls/ime-field.md](pitfalls/ime-field.md) — permanenter Constraint-Eintrag: ererbte `onEvaluate*`-Defaults sind Verdächtige, wenn Verhalten nur in einer Orientierung wechselt.
* **Update**: [HANDOFF.md](HANDOFF.md) — #210-Block oben, offen bis Owner-Gerätechecks.
* **Update**: [STATE.md](STATE.md) — Statuszeile: #210 implementiert/offen, #209/#207 folgen.
* **No change**: [decisions/](decisions/) (keine Design-Entscheidung — Verhalten nach bestehender Regel; die `onEvaluateFullscreenMode=false`-Konstante ist im state/pitfalls-Abschnitt vollständig erklärt), [index.md](index.md), [HISTORY.md](HISTORY.md), [PITFALLS.md](PITFALLS.md).

## 2026-11-25 (#209 — Collapse-Chevrons auf 22sp)

* **Update**: [state/workbench.md](state/workbench.md) — neuer #209-Abschnitt (14sp-Glyphen lasen sich als Deko; 22sp + Policy-Pin).
* **Update**: [HANDOFF.md](HANDOFF.md) — #209-Block oben (offen bis der Owner die Größe auf dem Gerät beurteilt).
* **No change**: [decisions/workbench.md](decisions/workbench.md) (keine Entscheidung — reiner Größen-Fix), [STATE.md](STATE.md) (Statuszeile bleibt bei #207 als nächstem offenem Owner-Block; #209 ist eine reine Optik-Prüfung), [index.md](index.md), [PITFALLS.md](PITFALLS.md), [HISTORY.md](HISTORY.md).

## 2026-11-25 (#208 — geschlossen: Owner-Urteil „functionality is good")

* **Update**: [HANDOFF.md](HANDOFF.md) — #208-Block auf „CLOSED (Owner-Urteil)" umgeschrieben; #207 bleibt der oberste offene Block.
* **Update**: [STATE.md](STATE.md) — Statuszeile: #208 geschlossen; #207 rückt zum offenen Thread Nr. 1.
* **Update**: [state/workbench.md](state/workbench.md) — #208-Abschnitt auf CLOSED gesetzt.
* **No change**: [decisions/workbench.md](decisions/workbench.md) (der Eintrag trägt den Bogen bereits vollständig), [index.md](index.md), [PITFALLS.md](PITFALLS.md), [HISTORY.md](HISTORY.md).

## 2026-11-25 (#208 — Owner-Korrektur: MRU-Ring restauriert, nur ＋ erzeugt)

* **Update**: [decisions/workbench.md](decisions/workbench.md) — der #208-Top-Eintrag erzählt den ganzen Bogen: Promote-als-Zug BLEIBT, die Creation-Order-Entscheidung wurde am selben Tag RETRACTED (Owner: „edit SHALL promote to youngest"), der MRU-Ring ist restauriert (`11e5b56`), und die geklärte Invariante „nur ＋ erzeugt ein Diktat" ist notiert; die Superseded-Zeiger an #173/#188 sind zurückgenommen (#173-MRU wieder gültig, mit Re-Affirmation).
* **Update**: [state/workbench.md](state/workbench.md) — der #208-Absatz beschreibt den Zwischenstand und die Rücknahme; Owner-Check präzisiert (Sprung ans Ringende OHNE neuen Eintrag).
* **Update**: [HANDOFF.md](HANDOFF.md) — #208-Block umgeschrieben (a7c7d89 + 11e5b56, Invariante, Owner-Check).
* **Update**: [STATE.md](STATE.md) — Statuszeile: MRU restauriert, Invariante gepinnt, offen bis Owner-Check.
* **No change**: [index.md](index.md), [PITFALLS.md](PITFALLS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [HISTORY.md](HISTORY.md) — keine neuen Konzepte, keine Strukturänderung; der Creation-Order-Irrtum lebt als retracted-Erzählung im Entscheidungs-Eintrag, nicht als historischer Sonderfall.

## 2026-11-25 (#208 — Promote als Zug, Creation-Order-Ring)

* **Update**: [decisions/workbench.md](decisions/workbench.md) — neuer Top-Eintrag: Promote leert den Polished-Slot (Zug statt Kopie, strikter No-op bei `raw == polished`) und der Ring ist Creation-Order (`createdAtMs` für Anzeige und Eviction, ein Touch reordert nie, `updatedAtMs` entfernt); die #178- und #173-Bullets („Polished-Text bleibt stehen", „Ordering is last-touched") und der #188-Ordner-Bullet tragen Superseded-Zeiger.
* **Update**: [state/workbench.md](state/workbench.md) — neuer Abschnitt: #208 shipped (`a7c7d89`), 766 `:app`-Tests grün, Release auf dem OnePlus; Owner-Check notiert.
* **Update**: [HANDOFF.md](HANDOFF.md) — #208-Block oben (implementiert, offen bis Owner-Gerätecheck); #207-Block bleibt darunter.
* **Update**: [STATE.md](STATE.md) — Statuszeile: #208 shipped, offen bis Owner-Check; #207 darunter unverändert.
* **No change**: [index.md](index.md), [PITFALLS.md](PITFALLS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [HISTORY.md](HISTORY.md) — keine neuen Konzepte, keine Strukturänderung, keine zu verschiebenden Einträge (die Superseded-Zeiger bleiben als Verweis in den Verbatim-Entscheidungen).

## 2026-11-25 (#207 — vier Wellen gelandet, Review, Fix)

* **Update**: [state/session-lifecycle.md](state/session-lifecycle.md) — neuer Abschnitt: UNREADABLE-Delivery wird GEHALTEN (`HeldDeliveryPolicy` KEEP/DELIVER/SALVAGE, Resume-Tap/Bind-Zustellung, Fremdfeld → Clipboard-Salvage, onDestroy-Letztrettung); die stillen Drops von 19:10:55/19:11:31 sind gefixt; bewusst IDLE-strenger als der Work order.
* **Update**: [HANDOFF.md](HANDOFF.md) — #207-Block auf „implementiert, offen bis Owner-Gerätechecks" umgeschrieben (5 Commits, Suite-Entwicklung 737→763, Review-Befunde, offene Gerätematrix); alter Plan-Block entfernt.
* **Update**: [STATE.md](STATE.md) — Statuszeile: #207 implementiert, offen bis Owner-Checks.

## 2026-11-25 (#207 — Issue angelegt, Pitfall Ring-Rotation)

* **Creation**: [Issue #207](https://github.com/georgernstgraf/polished-recognition/issues/207) — Owner-Gerätebefunde (OnePlus, 2026-11-25 Abend): Send liefert den polierten Text nach Mid-Take-Rebind nur in die Zwischenablage (Terminal `SUFFIX_APPENDED`, `committed=934 composed=0`), zwei geparkte UNREADABLE-Sends ohne Liefer-Nachweis, Underline-Verlust nach Unbind (dokumentieren + bewachter Re-Compose), Toast-Dauern zentral verlängern. Vier Bausteine, ein Issue (Owner-Entscheidung); Device-Matrix-Kommentar an #205.
* **Update**: [pitfalls/device-lab.md](pitfalls/device-lab.md) — neuer Eintrag: rotierende Log-Ring-Dateien sind NICHT die Call-Liste der Session (Ringtiefe spannt Tage; 33 `llm-response`-Dateien ≠ 33 LLM-Calls von Take C — exakt EIN Call, verifiziert über `created`); plus `adb pull` erhält keine Device-mtimes.
* **Update**: [HANDOFF.md](HANDOFF.md) — #207-Block oben; der #205-Block bleibt unverändert darunter.
* **Update**: [STATE.md](STATE.md) — Statuszeile auf 2026-11-25 mit #207 als offenem Thread.

## 2026-11-25 (#205 — GIT_HASH/VERSION_DISPLAY statisch, Push-Install im Sekundenbereich)

* **Update**: [decisions/build-release.md](decisions/build-release.md) — Owner-Entscheidung 2026-11-25: der Build-Hash kommt aus Gradle-Properties (release.yml übergibt die echten Werte), lokale Builds nutzen statische Release-Defaults; die `ValueSource`-Klassen sind gelöscht. Grund: ein per Commit einzigartiger BuildConfig-Inhalt erzwang den R8-Rebuild bei jedem Push-Install (54 s → 9 s, gemessen).

## 2026-11-25 (#205 — Gerätebefund: das Fensterproblem der Live-Vorschau)

* **Update**: [pitfalls/ime-field.md](pitfalls/ime-field.md) — neuer Eintrag: die Fensterprobe muss so groß sein wie der Text, den sie verifiziert (konstantes 64-Zeichen-Fenster frierte die Live-Vorschau nach dem ersten Fragment ein); Regel „Probe-Länge aus dem erwarteten Inhalt, B-Grenze tolerant suchen" + die neue Abort-Signatur.
* **Update**: [state/ime-field.md](state/ime-field.md) — der #205-Abschnitt bekam den Gerätebefund + Fix (`8fcc84b`): dynamische Probe-Längen, toleranter Boundary-Vergleich, Restore-Fingerprint bewusst breit, +5 Tests.
* **Update**: [STATE.md](STATE.md) — die #205-Statuszeile trägt den Befund und den Fix; die Gerätematrix (Item 11) bleibt offen, muss jetzt aber sichtbares Fragment-für-Fragment-Wachstum zeigen.
* **Update**: [HANDOFF.md](HANDOFF.md) — der #205-Block verweist auf den gefixten Freeze und die neue Abort-Zeilen-Signatur für künftige Diagnosen.
* **No change**: [index.md](index.md), [PITFALLS.md](PITFALLS.md), [DECISIONS.md](DECISIONS.md), [HISTORY.md](HISTORY.md) — keine neuen Konzepte, keine entlassenen Einträge.

## 2026-11-25 (#206 — Bootstrap und Index zeigen auf die Themen-Bundles)

* **Update**: [index.md](index.md) — neue Sektion **Theme Bundles** mit den drei Verzeichnissen und den Abschnittszahlen; `DECISIONS.md`/`PITFALLS.md` sind als Router beschrieben, `STATE.md` als Statuszeile + Themenliste.
* **Update**: `AGENTS.md` (Repo-Wurzel) — Bootstrap-Liste und der Knowledge-Persistence-Abschnitt nennen die Router-Regel, die gemeinsamen Slugs und wohin ein neuer Eintrag geht.
* **Update**: `knowledge-persistence` (opencode-helpers, `ae9e602`) — neuer Absatz **Theme bundles (project repos)**: die Kategoriedatei bleibt Router, Einträge gehen in die Themendatei, `index.md` bekommt eine Zeile, Cross-Reference statt doppeltem Body, Splits werden als byte-identische Multiset-Verschiebung geprüft.
* **No change**: [HISTORY.md](HISTORY.md), [CONVENTIONS.md](CONVENTIONS.md), [DOMAIN.md](DOMAIN.md), [ARCHITECTURE.md](ARCHITECTURE.md) — kein neuer Domänenbegriff, keine Strukturaussage über die App geändert.

## 2026-11-25 (#206 — der Projektstatus wird thematisch aufgeteilt)

* **Creation**: [state/](state/index.md) — sieben Themenkonzepte (`foundations`, `build-release`, `ime-field`, `session-lifecycle`, `audio-pipeline`, `stt-providers`, `workbench`); alle 45 Per-Issue-Abschnitte byte-identisch verschoben (Multiset geprüft), Reihenfolge bleibt „neueste zuerst".
* **Update**: [STATE.md](STATE.md) — behält Statuszeile, `Current Focus`, `Pending` und `Device Notes` (die drei bleiben verbatim) und bekommt eine Themenliste mit Abschnittszahl; 110 KB → 8 KB. Ein „siehe den Abschnitt unten" zeigt jetzt in die Themenliste.
* **No change**: [DECISIONS.md](DECISIONS.md), [PITFALLS.md](PITFALLS.md), [HISTORY.md](HISTORY.md), [index.md](index.md) — der Status selbst ist unverändert, nur sein Ort; der Index folgt im selben Issue.

## 2026-11-25 (#206 — die Fallstricke werden thematisch aufgeteilt)

* **Creation**: [pitfalls/](pitfalls/index.md) — zehn Themenkonzepte (`foundations`, `build-release`, `ime-field`, `session-lifecycle`, `audio-pipeline`, `stt-providers`, `workbench`, `recognition-service`, `testing`, `device-lab`); alle 273 Bullets byte-identisch verschoben, Multiset geprüft. 15 Einträge tragen einen **Also stored elsewhere**-Zeiger; die Regel „Harness-Fakten gehören nach `testing`/`build-release`, nie in das Produktionsthema" steht im Kopf des Routers.
* **Update**: [PITFALLS.md](PITFALLS.md) — jetzt ein Router (Intro, Zuordnungsregel, Themen-Tabelle); der 160-KB-Stapel liegt in den Themendateien. Enthält weiterhin den neuen Build-Cache-Eintrag vom selben Tag, der beim Aufteilen mitgewandert ist.
* **No change**: [DECISIONS.md](DECISIONS.md), [STATE.md](STATE.md), [HISTORY.md](HISTORY.md), [index.md](index.md) — keine Fallstricke nach HISTORY entlassen (die „OBSOLET"/durchgestrichenen Einträge bleiben als Kontext stehen), Index folgt im selben Issue.

## 2026-11-25 (#206 — der Entscheidungs-Bestand wird thematisch aufgeteilt)

* **Creation**: [decisions/](decisions/index.md) — acht Themenkonzepte `foundations`, `build-release`, `ime-field`, `session-lifecycle`, `audio-pipeline`, `stt-providers`, `workbench`, `recognition-service`; alle 220 Einträge sind byte-identisch verschoben (Multiset-Prüfung), jeder Block genau einmal. Sieben Einträge tragen einen **Also stored elsewhere**-Zeiger auf das zweite plausibele Themenkonzept (kein doppelter Body).
* **Update**: [DECISIONS.md](DECISIONS.md) — ist jetzt ein Router statt eines 380-KB-Archivs: Routing-Tabelle (Thema → wofür), die zehn neuesten Entscheidungen mit Link, und die Regel, dass neue Einträge direkt in die Themendatei gehen und `decisions/index.md` eine Zeile bekommt.
* **Deprecation**: die zwei vollständig superseded Einträge (`2026-06-03 CI-only signing`, `2026-06-09 signingConfigs.release entfernt`) sind nach [HISTORY.md](HISTORY.md) gewandert — Bullets verbatim, `Origin` zeigt auf `decisions/build-release.md`, im Themenkonzept bleibt der Ein-Zeilen-Stub. Die übrigen „superseded"-Markierungen waren entweder schon Stubs (#113/#179/#185), betrafen nur einen Teil des Eintrags (#188/#189) oder tragen keine Markierung (#105) und bleiben deshalb stehen.
* **No change**: [index.md](index.md) (folgt im selben Issue mit PITFALLS/STATE), [STATE.md](STATE.md), [PITFALLS.md](PITFALLS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [CONVENTIONS.md](CONVENTIONS.md), [DOMAIN.md](DOMAIN.md) — kein neuer Domänenbegriff, keine Strukturaussage geändert.

## 2026-11-25 (#205 — die Live-Vorschau im Textfeld)

* **Update**: [STATE.md](STATE.md) — Statuszeile (1083 Tests) + Abschnitt `#205 — die Live-Vorschau im Textfeld`: app-weiter Zustand, Editor-Naht, Reconciliation beim Bind, Terminal-Kaskade, nicht-liefernde Pfade, Selection-Snapshot inkl. B-Kürzung, Marker, Diagnose, Kill-Switch, Testbilanz, inkl. der Regel „nur die IME-eigene Session streamt“.
* **Update**: [DECISIONS.md](DECISIONS.md) — neuer Eintrag `#205 — die Live-Vorschau ist implementiert (eine Abweichung von der Entscheidungstabelle)`: `B + P` beim Bind = committetes K = P (statt Resend), B-Kürzung um die Selektion, Tick-Abbruch vs. Terminal-Klassifikation. Der Entscheidungs-Eintrag vom selben Tag bleibt als D1–D6 stehen.
* **Update**: [ARCHITECTURE.md](ARCHITECTURE.md) — zwei Komponenten-Zeilen (`LivePreview`/`LivePreviewReconcile`/`LivePreviewTerminal`, `EditorPort`/`InputConnectionEditorPort`), `ImeLifecycleTrace` um die `livePreview`-Zeilen ergänzt, neuer Datenfluss-Abschnitt `Live preview in the field (#205)`.
* **Update**: [PITFALLS.md](PITFALLS.md) — drei Einträge: `setComposingText` ersetzt die Region (Duplikat bei Resend nach Client-Commit), B muss um die Selektion gekürzt werden, ein Display-Callback darf nie zur Fragment-Failure werden.
* **Update**: [HANDOFF.md](HANDOFF.md) — #205 als implementiert/green vermerkt, neuer Owner-Gerätematrix-Punkt 11, `#190` aus den offenen Punkten entfernt.
* **No change**: [index.md](index.md), [DOMAIN.md](DOMAIN.md), [CONVENTIONS.md](CONVENTIONS.md), [HISTORY.md](HISTORY.md) — keine neuen/entfernten Konzeptdateien, kein neuer Domänenbegriff außerhalb des STATE-Abschnitts, keine superseded Einträge (der #205-Entwurf wurde ersetzt, nicht widerrufen).

## 2026-11-24 (#200 — der Settings-Getter schreibt nicht mehr beim Lesen)
* **Update**: [STATE.md](STATE.md) — Statuszeile (Tests, #200 zu) + Abschnitt `#200 — ein Settings-Getter darf nicht schreiben: der Flake hatte einen Thread`: falsche QueuedWork-Hypothese, die Messung (TempDirectory pro Testmethode, leerer Shadow, echte `SharedPreferencesImpl`), der Startup-Thread als Schreiber, der reine Lese-Getter, die zwei Regressionstests, die Doku-Korrekturen.
* **Update**: [PITFALLS.md](PITFALLS.md) — der #200-Eintrag ersetzt die falsche `apply()`-Hypothese; der „known flake"-Eintrag aus #178 ist als aufgelöst markiert; die #142-Lehre „Prefs leaken zwischen Testmethoden" ist korrigiert (kein Platten-Leak, sondern ein gleichzeitiger Schreiber); der #150-Eintrag verweist nicht mehr auf materialisierende Getter.
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — neue Regel: ein `SettingsStore`-Getter ist ein reiner Lesevorgang, nur einmalige Legacy-Migrationen persistieren.
* **Update**: [DECISIONS.md](DECISIONS.md) — Eintrag `#200 — der Retention-Default wird nicht mehr beim Lesen persistiert`: Entscheidung, Begründung (Fremd-Thread liest), gewollte Nebenwirkung (injizierter Default ≠ 30 Tage), Diagnose-Korrektur, Verification.
* **Update**: [HANDOFF.md](HANDOFF.md) — #200 als geschlossen vermerkt, der „Not scheduled"-Eintrag entfernt.
* **No change**: [ARCHITECTURE.md](ARCHITECTURE.md), [DOMAIN.md](DOMAIN.md), [index.md](index.md) — keine neue/entfernte Komponente, kein neuer Begriff, kein neues Konzeptfile.

## 2026-11-24 (#193 — the lint baseline is gone; #198/#199 test defects)
* **Update**: [STATE.md](STATE.md) — status line (1033 tests, no baseline, `warningsAsErrors`, #193/#198/#199 shipped, #200 open), a `#193` paragraph (71 fixes + 6 documented exceptions) and a `#198`/`#199` paragraph; the old "baseline accepted" notes marked obsolete/superseded.
* **Update**: [HANDOFF.md](HANDOFF.md) — new top sections for #193 and #198/#199, #200 as the one known red-spot in the push gate, #156 amended with the two Workbench shots and the #189 sequencing, the lint burn-down bullet removed (done).
* **Update**: [DECISIONS.md](DECISIONS.md) — 2026-11-24 entries: the backlog at zero with six documented exceptions and the inverted `XmlColorPolicyTest` rule 6; a capture/worker throwable parks PAUSED instead of killing the process.
* **Update**: [PITFALLS.md](PITFALLS.md) — four new entries: `exit value 2` is the app's crash handler (not the heap), `flush()` must not truncate the spool under the worker, a Robolectric test must not rely on the shadow `AudioRecord` having written, `SharedPreferences.apply()` is really deferred in Robolectric (#200); the baseline entries marked obsolete.
* **No change**: [ARCHITECTURE.md](ARCHITECTURE.md) — resources and build config only, no new module or entry point. [CONVENTIONS.md](CONVENTIONS.md), [DOMAIN.md](DOMAIN.md), [index.md](index.md) — no new vocabulary or concept file.
## 2026-11-22
* **Update**: [STATE.md](STATE.md) — status line + the #187 section extended: AAPT literal-`%` strings declare `formatted="false"`, the two unseen warnings fixed, update notices ignored instead of baselined, baseline 91 → 77, the `lintVitalRelease` notes accepted and documented; the #163 gate line carries the amendment.
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — "Compiler warnings (#187)" became "Build-output warnings (#187)" (read the build log, literal `%` → `formatted="false"`, `Locale.ROOT` prefill, ignored update notices, `checkReleaseBuilds` stays default, test-only warnings outside the claim).
* **Update**: [DECISIONS.md](DECISIONS.md) — 2026-11-22 entry: the release-build output is a gate, update notices are never baselined, the vital-baseline notes are accepted (owner decision).
* **Update**: [PITFALLS.md](PITFALLS.md) — three entries: `lintVitalRelease` is fatal-only so a global baseline always looks stale there; a literal `%` in `strings.xml` is a format specifier; a baselined "newer version" notice stops matching on its own.
* **Update**: [HANDOFF.md](HANDOFF.md) — #187 reopened and closed again; the baseline burn-down recorded as not scheduled.
* **No change**: [index.md](index.md) — no new concept file.

## 2026-11-22 (#188 — incomplete dictations in the Workbench ring)
* **Update**: [STATE.md](STATE.md) — status line (962 tests, #152 at 4/5 with #186 as the only open child) + a `#188` section: merged ring, the read-only leftover page, the when-line, the four actions on the page, the retired screen, the count+jump banner, the string/help drift fixed en route.
* **Update**: [HANDOFF.md](HANDOFF.md) — #188 checked off (5 of 5 done), the owner device check for the merged ring (banner jump, editable-again Raw, a delivery on a leftover page).
* **Update**: [ARCHITECTURE.md](ARCHITECTURE.md) — the recovery-screen row is gone; new `WorkbenchPage`/`WorkbenchPages`, `WorkbenchStamp` and `RecoveryRestore`/`RecoveryShare` rows; the `WorkbenchActivity` row carries the merged ring.
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — "Recovery / pending transcriptions" became "Incomplete dictations"; a new "The merged ring (#188)" section (one ring, two page kinds; the two truths; a leftover page cannot take focus; the tiered stamp; restore/share contracts).
* **Update**: [DOMAIN.md](DOMAIN.md) — "incomplete dictation" is THE term ("pending transcription" retired), plus `leftover page`, `Retry STT`, `when-line`.
* **Update**: [DECISIONS.md](DECISIONS.md) — 2026-11-22 entry: merged view without a schema change, chronological ordering by last change, a read-only leftover page, retiring the screen into the page.
* **Update**: [PITFALLS.md](PITFALLS.md) — three entries: a page without text must not be focusable; the coordinator's single `onFinished` slot; three `DictationStore` instances with a per-instance lock.
* **Update**: `docs/help.html` — the "Pending transcriptions" section became "Unfinished dictations": the page, Retry STT, the banner jump, and the never-aged-away rule.
* **No change**: [index.md](index.md) — no new or removed concept file.

## 2026-11-21
* **Update**: [STATE.md](STATE.md) — new `#185` section (journal session marker, recovery scan, `JournalReplay`, auto-recovery on Workbench entry, the recovery screen, share) + refreshed status line (902 tests, no version bump).
* **Update**: [HANDOFF.md](HANDOFF.md) — #185 done (4/5 of #152), #186 is next, plus an owner device check for the recovery paths.
* **Update**: [ARCHITECTURE.md](ARCHITECTURE.md) — `EchoTrim` + `JournalReplay` rows, the `FragmentJournal` session states, the recovery-screen row, and the Workbench banner.
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — new "Recovery / pending transcriptions (#185)" section (journal is the only source, marker states, record-before-delete, replay the gaps, yield to the live path, store-before-delete, `RecoveryActions` enablement).
* **Update**: [DOMAIN.md](DOMAIN.md) — "Recovery (leftovers)" vocabulary table (pending transcription, finished/completed, dismissed, re-run, restore, yield).
* **Update**: [DECISIONS.md](DECISIONS.md) — 2026-11-21 entry: the bundle marker as the session state, no separate audit file, gap-only replay, auto-retry policy + once-per-process guard, WAV reconstruct only for sharing.
* **Update**: `docs/help.html` — a "Pending transcriptions" section plus the #178 drift fix (Polished is read-only, the button is "Polish").

## 2026-11-20 (#184 — idempotent fragment uploads)
* **Update**: [STATE.md](STATE.md) — status line (806 tests, 2/5 #152 children) + a `#184 — idempotent fragment uploads` section: the one-`@PartMap` shape, empty map = unchanged wire, retry identity, the client-side `putIfAbsent` second line, the Retrofit wildcard pitfall, the `session.json` deviation.
* **Update**: [DECISIONS.md](DECISIONS.md) — entry `#184 — Identität als EIN @PartMap, leerer Map = unverändertes Wire-Format`: one map instead of three parts (future fields cost no signature churn), all-or-nothing identity, 0-based `fragment_index` vs 1-based log `chunk`, client-side guarantee, no duplicated bundle fields.
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — API Patterns: multipart extras only through the `@PartMap`, `@JvmSuppressWildcards` mandatory, empty map = unchanged wire; plus the matching PITFALLS note about Retrofit's lazy validation.
* **Update**: [PITFALLS.md](PITFALLS.md) — two entries: Retrofit rejecting a Kotlin `Map` parameter only at the first real call (and why a mocked interface proves nothing), and MockK recording defaulted `@Part` params as `null` instead of `any()`.
* **Update**: [ARCHITECTURE.md](ARCHITECTURE.md) — `SttRequestRunner` row: the #184 identity fields, the 0-based index, and the empty-map compatibility contract.
* **Update**: [HANDOFF.md](HANDOFF.md) — #184 checked off (2/5), #183 promoted to next with the `isTransientHttp` seam named.
* **No change**: [index.md](index.md) — no new or removed concept file.

## 2026-11-20 (#182 — durable fragment journal)
* **Update**: [STATE.md](STATE.md) — status line rewritten (802 tests, 1.5.1/10501, no version bump) and a new `#182 — durable fragment journal` section: layout, composed-upload choice, transcriber/controller wiring, the delete-in-`discardFragmentSession` lifecycle, the 256-MB cap without an age rule, the backup exclusions, the deliberate scanner cut, and the `SessionDirTime` extraction.
* **Update**: [DECISIONS.md](DECISIONS.md) — entry `#182 — Das Journal hält den KOMPONIERTEN Upload, nicht das nackte Fragment`: composed upload (byte-identical retry for #184, ~2 % overhead), journal ≠ evidence store, the fragment root stays in `cacheDir`, no age cap, no scanner in #182, `SessionDirTime` extracted.
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — one bullet in "Configuration" for the journal: `filesDir/journal/<sessionId>/`, always on, atomic writes, audio before record, `PENDING`/`DONE`/`NEEDS_MANUAL`, deleted in `discardFragmentSession()`, 256-MB prune rule, backup exclusion.
* **Update**: [PITFALLS.md](PITFALLS.md) — new top entry `cacheDir/fragments/<sessionId>/ is a CACHE, not durability`: recovery features must read the journal, which must never be gated by a setting nor moved into the preparer's pruned working set.
* **Update**: [ARCHITECTURE.md](ARCHITECTURE.md) — `FragmentJournal` row in the components table + `FragmentJournal`/`SessionDirTime` in the `:core` pipeline list.
* **Update**: [HANDOFF.md](HANDOFF.md) — #182 checked off (1/5), #184 promoted to next with its `@PartMap`/mock-churn note, the scanner explicitly assigned to #185, a new owner device check for the force-stop acceptance.
* **No change**: [index.md](index.md) — no new or removed concept file.

## 2026-11-20 (#177/#178 — IME park state, Workbench redesign)
* **Update**: [STATE.md](STATE.md) — status line rewritten for 1.5.1/10501, 767 tests, no version bump; two new sections `#177 — the IME parks after a send` (parking policy, suppressed auto-start, field identity, the instance-state limit, tests) and `#178 — the Workbench redesign` (store actions, drawables, icon header + three zones, the one-entry ring regression fixed in `1cf992c`).
* **Update**: [DECISIONS.md](DECISIONS.md) — two entries: `#174/#177 — Post-Send ist ein UI-Parkzustand, kein Controller-State` (why PAUSED was rejected, what the parked bar renders, the tradeoff) and `#178 — Die Workbench hat zwei Polish-Sites und ein read-only Polished-Feld` (two buttons/one language, read-only polished, store-based promote/clear, `WorkbenchActions`, the ring asymmetry).
* **Deprecation**: three superseded statements moved to [HISTORY.md](HISTORY.md) — #173 decision 1 (focus in Polished ⇒ `POLISHED_EDIT`), #173 decision 8 (content-sized accordions with chevron and preview), #176's "Re-polish is the only polish site"; each leaves a one-line pointer in [DECISIONS.md](DECISIONS.md).
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — Workbench section: two dictation targets, permanently visible fields with a read-only `TextView` Polished field, `WorkbenchActions` as the only enablement source, two polish buttons sharing one per-visit language, no background on action rows/icon buttons, tint from the layout (drawable keeps `fillColor #FF000000`).
* **Update**: [PITFALLS.md](PITFALLS.md) — three entries: `claw`'s 1.9-GB `/tmp` tmpfs and the live-`AudioRecord` Robolectric test (disk quota → executor exit 2 with 0 recorded failures), `:app:cleanTest`/`--rerun` being no-ops under Gradle 9.5 + configuration cache, and the known gate flakes (`SettingsStoreTest` retention default, `VoiceSessionControllerTest` IDLE/PROCESSING).
* **Update**: [HANDOFF.md](HANDOFF.md) — reduced to open tasks: the parked-bar owner check, the two unlabeled icon buttons, and #156 (stale screenshots).
* **Update**: [ARCHITECTURE.md](ARCHITECTURE.md) — `WorkbenchActivity` row (icon header, three zones, read-only polished, `WorkbenchActions`, store-based promote/clear), the IME success path (no switch/hide, parked bar since #177), `SettingsStore` no longer lists `switchBackAfterSend`.
* **Update**: [DOMAIN.md](DOMAIN.md) — Raw/Polished row (read-only polished), one Polish row replacing the duplicated Re-polish rows, new Promote/Clear row.
* **No change**: [index.md](index.md) — no new or removed concept file; every pointer still describes the bundle.
* **Update (not knowledge)**: none — this run touched `docs/ai/` only.

## 2026-11-20
* **Update**: [STATE.md](STATE.md) — status line + `#176 — the Workbench polishes only when asked` section: what was removed, what invariants remain, the test rename, verification.
* **Update**: [HANDOFF.md](HANDOFF.md) — new top entry for #176 with the open button-layout question and the owner device check.
* **Update**: [DECISIONS.md](DECISIONS.md) — #176 entry, superseding the Auto-LLM clauses of #171 (D8) and #173 (decision 9); the page/accordion/MRU model of #173 is unaffected.
* **Update**: [ARCHITECTURE.md](ARCHITECTURE.md) — the `WorkbenchActivity` row no longer lists an Auto LLM checkbox and names re-polish as the only polish trigger.
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — the "only polish site" bullet drops the Auto-LLM exception and states that nothing polishes automatically.
* **Update**: [DOMAIN.md](DOMAIN.md) — the `Auto LLM` vocabulary row becomes `Re-polish` (the single explicit polish action).
* **Update (not knowledge)**: `docs/help.html` — the Auto LLM bullet replaced by the explicit Re-polish description.

## 2026-11-19
* **Update**: [STATE.md](STATE.md) — status line + a `#174/#175 — the keyboard handover` section: Send inserts and nothing else (no switch, no hide, `PostSendSwitchPolicy` deleted), `switchBackAfterSend` removed end to end, the `open`/`internal` test seam, the settled Workbench/IME boundary, the #116 option-C confirmation, and the flake note.
* **Update**: [HANDOFF.md](HANDOFF.md) — new top entry for #174 (`b0ab577`) + #175 (`20f7141`) with the contract table and the owner spot check (think + OPO).
* **Update**: [DECISIONS.md](DECISIONS.md) — two entries: #174 (Send behaves like a normal keyboard, why the policy object died instead of inverting, hiding is the platform's contract, the testability seam) and #175 (the exit decides the keyboard, no prefs migration, the #166 boundary clarified, #116 option C confirmed).
* **Update**: [PITFALLS.md](PITFALLS.md) — the "single insertion site" entry now names `handleCompletedSuccess`/`insertResultText`; the `requestHideSelf` entry drops the "correct in the post-send path" clause; the #138 teardown entry marks the switch as removed in #174 while keeping the consume-once guard for rotation/process death/a later X.
* **Update**: [ARCHITECTURE.md](ARCHITECTURE.md) — the `PostSendSwitchPolicy` row removed, the `SwitchTargetPolicy` row notes the post-send path no longer uses it.
* **Update (not knowledge)**: `README.md` + `docs/help.html` — the user-facing contract (Send keeps the keyboard; the gear exception; the Workbench dictation route via the keyboard's mic).
* **Update**: [STATE.md](STATE.md) — status line for 2026-11-19 (#165 fixed on `main` `4955ccc`, 422 `:app` tests green, no version bump) plus a `#165 — auto-start recorded silence on a cold start` section: the emulator repro (denial lines, the `show_ime_with_hard_keyboard` precondition, the auxiliary-IME flow), the fix layering, the after-trace, the tests, and what stays unverified (S24, Android 12/13).
* **Update**: [HANDOFF.md](HANDOFF.md) — new top entry (2026-11-19) for the shipped fix and three open tasks (19: reporter confirmation blocks the close; 20: optional `PolishedRecognitionService` guard reuse; plus the existing owner items renumbered around them).
* **Update**: [PITFALLS.md](PITFALLS.md) — one entry: "input view started" is not "window visible" — the mic FGS loses its while-in-use type when started before the first draw (AOSP line numbers for `onWindowShown`/`isInputViewShown`, the `AutoStartTiming` gate, `MicAccessPolicy`, and the emulator recipe).
* **Update**: [DECISIONS.md](DECISIONS.md) — the #165 decisions: the first draw is the gate (not a platform callback), warm windows keep the old behaviour, the 1500 ms timeout drops only a window that is not showing, layer 2 aborts without retry, no version bump.
* **No change**: [index.md](index.md), [ARCHITECTURE.md](ARCHITECTURE.md), [CONVENTIONS.md](CONVENTIONS.md), [DOMAIN.md](DOMAIN.md), [HISTORY.md](HISTORY.md) — no new concept file, no structural change, no superseded entry.
* **Update (same run)**: [#165](https://github.com/georgernstgraf/polished-recognition/issues/165) closed 2026-11-19 on the owner's instruction — [HANDOFF.md](HANDOFF.md) task 19 and the top entry now record the closed state plus the reopen-on-recurrence route; [STATE.md](STATE.md) carries the same note.
* **Update (same run)**: [HANDOFF.md](HANDOFF.md) task 20 now carries the #166 cross-reference — the optional `MicAccessPolicy` guard for the bound `RecognitionService` is moot if the editor-mode epic retires that service (a "one surface only" answer there would also close the deferred `RECOGNIZE_SPEECH` activity route #110).
* **Creation**: `dictation/` (`Dictation`, `DictationStore`) — one JSON file per Workbench dictation under `filesDir/dictations/`, temp file + rename, strictly increasing `createdAtMs`, FIFO cap from the settings; `delivery/ClipboardDelivery` (sensitive on API 33+, empty no-op); `ui/WorkbenchActivity` + `layout/activity_workbench.xml`, `ui/FifoNavigation`, `ui/WorkbenchInsets`; `service/LlmTargetPolicy` (#167–#171).
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — new "Workbench" section (launcher single-entry rule, dictations are files not prefs, target decided at recording start, clipboard only via `ClipboardDelivery`, LLM forced off without writing `raw_mode`, the Workbench is the only polish site, own insets + contrast matrix); the raw-label rule (`UI never shows raw`) is explicitly amended (#169).
* **Update**: [PITFALLS.md](PITFALLS.md) — four entries: `:app:test` does not accept `--tests` (use `:app:testDebugUnitTest`), relaxed MockK mocks do not store property values, `applyUiState` re-enables quick settings so a per-target disable must live in `setQuickSettingsEnabled`, and `AutoCompleteTextView` is not an `AdapterView` (#168, #171).
* **Update**: [DECISIONS.md](DECISIONS.md) — the 2026-11-19 #166 entry: FIFO is a directory, target decided at recording start, session-scoped forced raw, the Workbench as the only polish site, delivery asymmetry vs #138, launcher move, own insets, the three explicit document amendments.
* **Update**: [DOMAIN.md](DOMAIN.md) — statelessness scoped to the service/pipeline (the app is stateful by design) plus the Workbench vocabulary (dictation, delivery, re-polish, Auto LLM) shared with `diktatwerkstatt`.
* **Update**: [ARCHITECTURE.md](ARCHITECTURE.md) — Workbench row in the UI table, the entry-point paragraph now names `WorkbenchActivity` as the only `MAIN`/`LAUNCHER`, the overview distinguishes the dictation surface from the editing surface.
* **Update**: [STATE.md](STATE.md) and [HANDOFF.md](HANDOFF.md) — epic #166 complete (six sub-issues, five commits), 712 tests green, the API-35 AVD smoke test, the owner device check as the open item; task 20 keeps the `MicAccessPolicy` follow-up (the epic kept the bound service).
* **Update**: `AGENTS.md` (repo root) — the false "AppCompat + Material" tech-stack line is corrected (platform Views only since #61), and storage now names the dictation files (#166, observed drift).
* **No change**: [index.md](index.md) — no new concept file; the existing pointers still describe the bundle.

## 2026-11-14
* **Update**: [STATE.md](STATE.md) — status line for 2026-11-14 (epic #158 complete, 392 `:app` / 171 `:core` / 55 `:analyzer` tests, `lintDebug` green, both devices carry the palette) plus a `#158 — UI contrast gate COMPLETE` section (the 16-failure baseline, the palette pairs, the gate asymmetry, the render/static/device proofs); the old "four open sub-issues" line is marked superseded (#158, #161–#164).
* **Update**: [HANDOFF.md](HANDOFF.md) — new top entry (2026-11-14): the epic summary, the six commits, the device state (opo + A03 on the palette build, in place, config preserved), the four open items (no version bump, below-the-fold pixel gap, `UNMEASURED` button class, inert `TextContrast`) and the observed `SettingsStoreTest` retention flake; open task 12 (#158) marked done, "Last cleared" moved to 2026-11-14 (#158).
* **Update**: [PITFALLS.md](PITFALLS.md) — six new entries: `?android:attr/windowBackground` can be a drawable (`getColorStateList` throws; fall back to `?android:attr/colorBackground`), `View.draw(Canvas)` does not apply the view's own alpha, Robolectric's default density is mdpi, the platform `textColor*` are translucent and fail WCAG in light mode, `TextContrast` is not a lint check in AGP 9.1.1, and `uiautomator dump` prunes off-screen `ScrollView` children (#161–#164).
* **Update**: [CONVENTIONS.md](CONVENTIONS.md) — new "Contrast gates" section: the device script (thresholds incl. the large-text rule, measurement rules, exit codes, never fake a mode, unlock requirement, one screenful), the opt-in render test's promotion and flake criteria, and the shared `ui/contrast/` test-helper package (#161–#164).
* **Update**: [DECISIONS.md](DECISIONS.md) — the owner decisions of 2026-11-13/14: the app owns the text palette (own selectors, OEM-proof), OEM-theme runs measured but not gated, disabled text must reach 3.0, the inert `TextContrast` declaration stays, the render test stays opt-in, no version bump (#161–#164).
* **No change**: [index.md](index.md) — no new concept file; the existing pointers still describe the bundle (#158).

## 2026-11-13
* **Creation**: [index.md](index.md) — bundle entry point with `okf_version: "0.2"` (#159).
* **Creation**: [log.md](log.md) — this per-run persistence log (#159).
* **Migration**: Added the OKF v0.2 frontmatter envelope (`type`, `title`, `description`, `tags`, `generated`, `status`, and `verified` where the content was re-checked against the codebase) to [HANDOFF.md](HANDOFF.md), [STATE.md](STATE.md), [DECISIONS.md](DECISIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [CONVENTIONS.md](CONVENTIONS.md), [PITFALLS.md](PITFALLS.md), [DOMAIN.md](DOMAIN.md) and [HISTORY.md](HISTORY.md). Bodies unchanged (#159).
* **Update**: README entry point now points at `docs/ai/index.md`; `AGENTS.md` bootstrap starts at the index (#159).
* **Update**: Added one entry to [PITFALLS.md](PITFALLS.md) — theme attributes must never be taken as an `Int` (`TypedValue.data` is a resource id for selector/OEM night themes), a read-only display needs the enabled variant, and a contrast test is only meaningful under a selector-based theme (#160).
* **Update**: Regenerated [STATE.md](STATE.md) (status line + a `#158` section) and added open task 12 to [HANDOFF.md](HANDOFF.md) — the UI-contrast epic #158 with its four remaining sub-issues (#161–#164); #159 and #160 closed (#158, #159, #160).
* **Update**: Added two entries to [PITFALLS.md](PITFALLS.md) — the IME window is edge-to-edge from API 35 (up to API 34 the platform insets the IME content itself, so the same listener is inert there; rebuild padding from the XML base, `max` not sum), and the emulator recipe that produced the evidence (3-button nav via `cmd overlay enable-exclusive`, the API-31 SystemUI ANR, the `ime enable` retry). [DECISIONS.md](DECISIONS.md) records the "no SDK gate" decision; [STATE.md](STATE.md) has the `#157` section, [HANDOFF.md](HANDOFF.md) the run entry (#157).
