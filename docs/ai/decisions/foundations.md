---
type: Decisions
title: Decisions — Foundations
description: Stack, framework and platform choices the whole app rests on: manual DI, SharedPreferences storage, plain platform Views, the app shell and the test infrastructure.
tags: [knowledge, decisions, foundations]
generated: { by: opencode/knowledge-persistence, at: 2026-12-30T14:00:00Z }
verified: { by: opencode/knowledge-persistence, at: 2026-12-30T14:00:00Z }
status: stable
---

# Decisions — Foundations

Moved out of `DECISIONS.md` in #206; entries are verbatim. New decisions in this area are appended here.

## 2027-01-02: #374 — Persistent dismissible toast bubbles; `Toasts.show` owned, `short`/`hint` stay system toasts

- **Choice**: `Toasts.show(context, text)` no longer builds a `Toast`/`Handler`/re-show chain — it adds the text to `ui/ToastQueue` (pure in-memory singleton, main-thread only, no SharedPreferences/file; an identical still-pending text is deduplicated keeping its place, `MAX_PENDING = 8` drops the oldest, no "×N" counter). A host stack renders the shared queue: only the most recently attached `ToastHost` renders, non-top hosts render empty, `dismiss(id)` removes the bubble everywhere, `detachHost` removes a host anywhere in the stack, and a message raised with no host waits in the queue for the next host attach (no system-toast fallback). Hosts: `ImeToastHost` (first child of `ime_root` in a `MaxHeightScrollView`, `GONE` while empty, built with the fresh `uiContext`, attached in `onCreateInputView`/`onStartInputView`, detached in `onFinishInputView`/`onDestroy`; the old `Toasts.cancelAll()` in IME `onDestroy` is removed) and the shared Activity overlay `Activity.installToastBubbles()` (last child of `android.R.id.content`, bottom-centre with 8dp margins — owner F2, growing upward; own `systemBars|displayCutout|ime` insets listener; attached/detached with the window; written in all eight full-screen Activities that call `show` or can). `ToastColumn` + `item_toast_bubble.xml` (message `TextView` + a real `Button` `style="@style/AppButton"` with the new string `toast_dismiss` = "OK", owner Q5) + `toast_bubble_bg.xml` (theme roles only). `short` (single `LENGTH_SHORT`) and the #88 `hint`/`dismissHint` keep their system-toast mechanics unchanged; the #333 two-line text budget binds them, no longer the app-drawn bubbles. `ToastTextPolicyTest` KDoc updated only.
- **Reason**: owner decisions of 2027-01-02 (F2 placement, F4 #373 unchanged/independent — #374 only makes the existing `workbench_audio_failed` toast persistent; Q1 dedupe/`MAX_PENDING = 8`, Q3 top-host rendering/shared queue, Q5 "OK" = `toast_dismiss`). Supersedes the #333 Q1 clause "all toasts are Android system toasts" for `show` only.
- **Tradeoff**: no timer/auto-hide and no disk persistence — process death loses pending bubbles (issue non-goal); the `short`/`hint` split stays two mechanisms on purpose. The bubble column is capped and scrollable (N5, half of the remaining IME space / half the display height in an Activity) so a full queue scrolls instead of pushing the bar out.
- **Tests**: new `ToastQueueTest` (pure), `ToastColumnTest`, `ToastHostTest` (overlay/insets), `ImeToastHostTest`; `ToastsTest` rewritten; ~130 `ShadowToast` lines across 12 test files switched to `Toasts.pendingTexts()` (the 8 `shownToastCount() == 0` guards on `show` paths re-pin an empty queue); every test class that can reach a `show` path calls `Toasts.cancelAll()` per test beside `ShadowToast.reset()` / in `@Before`.

## 2026-12-31: #371 — Debugging seam-markers switch follows the draft/apply model; preview-only boundary

- **Choice**: new boolean setting `debug_seam_markers` (`SettingsStore.seamMarkers`, snake_case, default false, pure getter — #200), setter only through `SettingsValidation.apply` via `SettingsDraft.seamMarkers` (isEmpty/clear extended); not in `ConfigTransfer.EXCLUDED_KEYS` → travels with export/import/backup. The Debugging screen adds a platform `CheckBox` `debugging_seam_markers` + hint `debugging_seam_markers_hint` under the retention block (after `audio_evidence_hint`, before the Logs divider), loaded in `reloadFromStore()` behind `silenceDraftWatchers`, listener writes only the draft; opening the screen still writes nothing; KDoc corrected from "writes nothing at all" to "edited via the settings draft, persisted only on the Settings back-exit". Hint and `docs/help.html` teach the three glyph cases distinguishably, the index mapping to `session.json` (`fragments[index]`, `stitched`/`seamForced`), the retention condition, the preview-only byte-identical boundary, the `ime_transcript` dependency, the "stitched ≠ a prompt was sent" nuance and the N1 empty-fragment exception; public docs carry no ticket number.
- **Reason**: owner decisions F3/F4/F5 and the 2026-12-31 follow-up ("forced and stitched always come together" corrected to "forced ⇒ stitched, stitched ⇏ forced"); every Settings edit belongs in the draft/apply model (#212), and the Debugging screen persists only on the Settings back-exit even though it now changes one setting.
- **Tradeoff**: the hint is long (three cases + boundaries), deliberately so — the Debugging screen is the place the owner asked for; no own colours (theme attributes, `XmlColorPolicyTest`), no new `AppButton` (`AppButtonPolicyTest` counts unchanged).

## 2026-12-30: #362 — Debugging file-explorer button, B1 scope with a resolution seam and `<queries>`

Owner-accepted probe result: the directory VIEW intent on the
`com.android.externalstorage.documents` content URI
`primary:Android/data/com.georgernstgraf.polishedrecognition/files/audio` with
MIME `vnd.android.document/directory` opened the real `audio` folder on the
OnePlus 7T (handler
`com.google.android.documentsui/com.android.documentsui.files.FilesActivity`),
session folders listed and `session.json` opens; on the Pixel 10a
(GrapheneOS, handler `com.android.documentsui/.files.FilesActivity`) the adb
probe's measured target is "Downloads" — the cause is an **assumption**, not
measured, and **not an Android-11+ rule** (the 7T runs Android 12 and shows
the folder); the built button's behaviour is unmeasured until the owner's
device check (#360 decision 7), the A03 not attached and not tested. Scope B1
(D1–D4): one `AppButton` `debugging_open_session_files` ("Open session files
in a file manager") in the explorer slot, started as
`Intent(ACTION_VIEW).setDataAndType(DocumentsContract.buildDocumentUri(
"com.android.externalstorage.documents",
"primary:Android/data/$packageName/files/${root.name}"),
"vnd.android.document/directory")` — **no grant flags**, no `ClipData`, no
share, no `file://` URI, no `FileProvider`, no package pin, no allow/deny
list. The builder returns `null` when the evidence root is not the external
app folder (`filesDir` fallback of `audioEvidenceStore`, N2) → path text. The
only guard is `packageManager.resolveActivity(intent, 0) != null` at render
time, behind the internal companion seam
`testDirectoryResolvable: ((Intent) -> Boolean)?` (null in production) +
`TAG = "DebuggingActivity"`. The manifest `<queries>` gains the VIEW /
`vnd.android.document/directory` `<intent>`: without it `resolveActivity`
finds no handler in a fresh process on API 30+ (measured on the 7T with
`run-as` under a foreign app UID: "No activity found"; DocumentsUI was
visible only through a runtime "queryable via interaction" entry;
`forceQueryable` does not list it there) — B1 of the plan review; pinned by
`SessionFilesQueryTest`. Mutually exclusive slot states: retention off → hint
only; retention on + resolves → button only; retention on + nothing resolves
(or launch failed) → path text only. Click catches `ActivityNotFoundException`
only, logs `Log.w(TAG, …)`, sets `openFailed` so `refreshExplorerSlot` shows
the path text for the rest of the visit; no crash, no preference write, no
folder/file created; moving the slider inside the on-range does not re-resolve
(`lastRetentionOn` gate unchanged). The Pixel limit is named generically in
`docs/help.html` and recorded in `pitfalls/device-lab.md`. **Supersedes** the
#360 clause "Android 11+ is expected to hide `Android/data` from file
managers anyway": the 7T probe on Android 12 contradicts it.

## 2026-12-30: #361 — rotation-depth sweep at logger creation, generic without a stream allowlist

- The logger deletes every `<stream>_<i>.json` whose index `i` lies above its own `maxCount` once, in the `init` block (`sweepOrphanRotationFiles`). The rule is **generic in the stream name** — retired streams (for example `stt-shadow`, removed in #143) lose only their files above the depth, never the rotation window itself. This resolves the tension between the issue's goal ("every `<stream>_<i>.json` above the depth") and its non-goal ("the last rotation files of retired streams stay"): the non-goal covers the within-depth files, which the sweep keeps.
- Suffix parsing is numeric: leading zeros count numerically (`x_033.json` = 33, deleted at depth 32); a pure digit suffix too large for a `Long` counts as above the depth and is deleted; anything else (non-numeric suffix, uppercase extension, empty stream prefix) stays untouched.
- Best-effort by contract: the sweep never throws and never breaks logging; `log()` behavior, depth and record format are unchanged.

## 2026-12-30: #360 — Debugging Logs show aggregated log lines; session files via path text (P2)

The Logs section of the Debugging screen shows the app's real log as lines
instead of the evidence root's `*.json` session files (owner decision on #360).
New pure `:core` `pipeline/LogTimeline` reads the log folder
(`PolishedRecognitionApp.logDir`, `<externalFilesDir>/logs`, also used by
`jsonLogger`) read-only: `*.json` records become one line each (time = file
write time; stream = base name without rotation index; text = JSON
re-serialized compact, raw with collapsed whitespace when invalid; >1 MB =
one placeholder naming its size), `*.log` trace lines become one line each
(leading epoch-ms token + one separating space stripped, otherwise file write
time and whole trimmed line; blank lines skipped; >1 MB file ignored
entirely). Order time desc → stream asc → text asc; at most 500 lines (only
the newest 500 record files are read); `omittedCount` in the result drives
the omitted-lines note; line text cut at 20,000 characters with a marker.
The screen reads in the background on every `onCreate`
(`CoroutineScope(SupervisorJob() + Dispatchers.Main)` + `Dispatchers.IO`),
never writes, never creates the folder, and never depends on the retention
slider; rows are a platform recycling `ListView` subclass
(`LogLinesListView` hands a vertical drag at its end back to the page
`ScrollView`), fixed left cell time+stream, sideways-scrolling monospace line.
`pipeline/EvidenceLogs` and its test are deleted (supersedes the #348 viewer).
**Session files:** the explorer slot under the retention slider shows the
folder path as text while effective retention is on, the moved
`debugging_log_retention_off` hint while it is off; **no explorer button**
(P2: at implementation time 2026-12-30 10:55 CET no owner phone was operable
— 7T and Pixel locked/dozing, A03 not attached — the probe did not run and
the button scope is standalone follow-up ticket #362; body reference to #360
only, no sub-issue link). Android 11+ is expected to hide `Android/data`
from file managers anyway. *(Superseded 2026-12-30 by #362: the 7T probe on Android 12 opened the folder — the expectation does not hold; the built button and its path fallback replace the P2 path-only slot.)* The epic #345 stance of #348 stays: the epic's
tester items 13–14 are corrected in place on its checklist thread, body,
label and sub-issue table untouched.

## 2026-12-30: #358 — Debugging learned-STT-parameters panel is a thin read-only report

AFK-run decision under epic #345. The Debugging screen gets a second read-only
panel between the geometry panel and the audio-evidence block, ending in its
own `SettingsDivider`: what the app knows about the ACTIVE STT endpoint and
model — the learned request shape (response format and prompt refusal, per
dimension, `null` = not learned), the shipped default when
`SttDefaults.defaultFor` yields one (line omitted otherwise, AFK decision 3)
and the last endpoint test result (#357) for exactly this normalized endpoint
and model (AFK decision 2). A pure `ui/SttParametersReport` (pattern
`AutoSizingReport`, no Android types) maps one read each of
`SettingsStore.sttProvider` + `normalizeBaseUrl`, `known(endpoint, model)`,
`defaultFor(endpoint, model)` and `endpointTestResult(endpoint, model)`;
`timeLabel(testedAtMs, zone, locale)` formats `yyyy-MM-dd HH:mm` (AFK decision
6) and `defaultDisplay(format, promptRefused)` words the shipped default
(one-dimension defaults show only that dimension). Rendering reuses
`EndpointTestReport.path/latency/fields/failureName`, `SttFailureText.resFor`
and the `test_stt_latency`/`test_stt_fields` strings (AFK decision 4); a
failure record shows the time (`Last test failed:`) and the failure label only
(with `R.string.ime_error` spelled out when the provider screen falls back to
it), latency and fields hidden (AFK decision 5); the transcript is not shown.
Plain platform `TextView`s, theme attributes only, no input, no listener, no
reset button, no draft or store write; no change to learning, storage or the
endpoint test. `docs/design/ui/debugging.html` carries every new `data-id`.

## 2026-12-30: #351 — Debugging geometry panel reads one side-effect-free sizer snapshot

AFK-run decision under epic #345. The Debugging screen gets a read-only panel
for the two automatic values (fragment size / slice and search window %) with
their measured basis: the active `SttProviderProfile` key (normalised STT
endpoint, model, encoding), per setting the mode (auto or manual), the value
auto resolves to now (also under a manual override), and the basis (samples,
the fit `t(S) = a + b·S`, encode rate, search percentage, seam counters since
the last step). **`SttFragmentSizer` gets one
`resolve(): SizerSnapshot`** (one store read: provider, media type, profile,
fit, effective encode rate + measured flag, overrides, seam window,
current/due/automatic search percentage, automatic slice) that is
side-effect-free except for the store's existing one-time migration of the
pre-#124 slice-override key on its first read, plus `mediaType()`
as the single source of `"audio/ogg"`/`"audio/wav"`; the panel calls only
`resolve()` and writes nothing. **`sliceSeconds()` and `searchPercent()` keep
today's behavior exactly** (`searchPercent()` the persisting entry; both share
one private helper with today's write condition: no stored search override,
provider/profile exists, 12+ seams in the window, `next != current`);
`SttLatencyProfile.fit`, `chooseSlice`, `nextSearchPercent`, constants and
persisted data are unchanged. A thin pure `ui/AutoSizingReport` maps the one
snapshot (states `NO_MEASUREMENTS`/`PARTIAL`/`NO_USABLE_LINE`/`READY`,
bootstrap fallbacks and "(bootstrap)" marker, `encodeRateDisplay` ratio × 100
one decimal `Locale.ROOT`) and computes nothing of its own. Layout: plain
platform `TextView`s under the Debugging heading before the evidence slider,
ending in a `SettingsDivider`, theme attributes only, no inputs/listeners.
`docs/design/ui/debugging.html` carries every new `data-id`.

## 2026-12-29: #348 — Debugging screen split from Advanced; read-only evidence log viewer

AFK-run decision under epic #345. Settings gets a **fifth category screen,
Debugging** (`ui/DebuggingActivity`, plain `Activity`, `exported="false"`),
opened from the overview; the Advanced entry's label is renamed from
"Advanced / Debugging" to **"Advanced"** (view id `category_advanced`
unchanged) and its description drops "audio evidence" because a second
"Debugging" entry now exists. The audio-evidence retention slider (label,
`SeekBar`, value label, hint; view ids unchanged, #212 pattern) moves verbatim
from `activity_advanced.xml` to `activity_debugging.xml`; config export/import
stays in Advanced. **The log viewer is read-only by contract:** it reads only
the evidence root of `AudioEvidenceStore` (now a public `val rootDir`), never
`files/logs`; a pure `:core` `pipeline/EvidenceLogs` allow-lists text
extensions (`json`/`log`/`txt`, case-insensitive), lists recursively but never
enters an `uploads/` directory (audio only), takes the session age from
`SessionDirTime.of` and caches each file's mtime in the entry (sort age →
cached file mtime → relative path descending), and reads at most 32 KB from the END
via `seek` only after a canonical-path containment check — audio files and
paths outside the root are never listed or opened. The viewer's retention
hint follows the EFFECTIVE draft value
(`SettingsValidation.evidenceRetentionPosition`); while retention is off the
hint shows instead of the list, even if leftover files exist; the screen
writes nothing, never calls `evict()`/`mkdirs()`, never touches the retention
preference and shares nothing (no chooser/clipboard/FileProvider). No auto-
selection on a cold open; a selected file survives recreation
(`onSaveInstanceState`) and is re-shown after a list rebuild only when still
listed. The slider edits stay in `SettingsDraft` (store written only by the
Settings back-exit); the viewer rebuilds on an effective on/off flip and on
drag end, not per drag tick.

**Superseded in part by #360:** the log viewer (`EvidenceLogs`) was replaced by aggregated log lines (`LogTimeline`) and the session-folder path in the explorer slot (P2, follow-up #362).

## 2026-12-24: #333 — All toasts are Android system toasts; one line role; new Workbench placeholders

Owner decisions Q1/Q3/Q4/Q5/Q6 (2026-12-24). **(Q1) All toasts in the app are
Android system toasts** — the former custom toast bar including its IME/Workbench hosts,
its colours, tests and policy is deleted (superseded by #333); `Toasts` is a
pure system-toast facade (`show` with a re-show chain up to `DEFAULT_TARGET_MS`, `short`,
`hint`/`dismissHint`, `cancelAll`, `reshows`, one-toast-alive invariant). **(Q3) One
line role:** `res/color/line.xml` (`?android:attr/colorForeground`, `android:alpha="0.3"`)
for `SettingsDivider`, Workbench dividers/hairlines, the `AppButton` and Help pill border
(without extra view alpha; Help stays a pill, AppButton keeps 6dp/ripple).
**(Q4)** `raw_bar_language` gets `android:background="@null"`; Settings underlines
remain. **(Q5)** Placeholders: Raw "Enter Text here.", Polished "No polished text
available", the hint in the open Raw field stays "Raw", view ids unchanged. **(Q6)** All
long toast texts are compressed so that Android 12+ (2-line limit) truncates nothing;
the technical cause goes to the log only, a short error-class label stays visible
(`ToastTextPolicyTest`; `CONVENTIONS.md` line 84 adjusted). The #277 hide condition
(`inserted && messages.isEmpty()`) remains unchanged. Platform limits: system toasts
are OS UI (no border/button look), `setGravity` is a no-op from targetSdk 30, on
Android 12+ max. two lines + app icon.

## 2026-12-24: #329 — Scroll state via view ids and WebView saved state, no `configChanges`

Tier 3 (Play Adaptive Quality, Config_Changes from April 2027) requires that
UI state survives rotation/fold/resize. Two gaps (finding from #248):
the five settings `<ScrollView>`s had no `android:id` (Android saves
view state only for views with an id), and the `HelpActivity` WebView reloaded on every
recreation, without saved state. Decision: the five ScrollViews get their
own ids (`settings_scroll`, `providers_scroll`, `prompts_scroll`,
`output_control_scroll`, `advanced_scroll`) — the platform view state saves
the scrollY, **no `android:configChanges`** in the manifest (the screens are
still recreated; insets/theme/layout build fresh). `HelpActivity` uses
`WebView.saveState` in `onSaveInstanceState` and `restoreState` in `onCreate`,
controlled by the pure `ui/HelpStatePolicy.shouldRestore(hasSavedState,
savedNight, currentNight)`: only when the night mode is unchanged; a live
day/night switch loads fresh with a new `?theme=` (no stale theme page),
a `null` restore falls back to `loadUrl` (uniformly across the bundle,
even after process death). The JS `window.scrollTo` fallback is only plan B,
in case the emulator shows that `restoreState` does not restore the scroll
(it did). Pins: `ui/ScrollStateRestoreTest` (5 activities + SAX id pin),
`ui/HelpStatePolicyTest`, `ui/HelpActivityStateTest` (Robolectric 4.14.1
`ShadowWebView` shadows `saveState`/`restoreState` only for history, not
scroll — the real scroll restore is emulator-verified).

## 2026-12-22: #317 — Activity edge-to-edge on all API levels via a shared `ActivityInsets` helper

On Android 15+ (targetSdk 37) the platform lays the Settings activities
edge-to-edge up to under the status bar; titles collided with the clock and
status icons (observed on the Pixel 10a). Decision: the six
settings-adjacent screens (`SettingsActivity`, `ProvidersActivity`,
`PromptsActivity`, `OutputControlActivity`, `AdvancedActivity`,
`HelpActivity`) adopt the #169 Workbench pattern via a new
shared pure helper `ui/ActivityInsets` (plus extension
`Activity.applyActivityInsets(root, onInsetsApplied)`):
`WindowCompat.setDecorFitsSystemWindows(window, false)`, root padding from the
XML base, `systemBars`/`displayCutout`/`ime` per side `max` (IME includes
the bottom), no SDK gate. `WorkbenchActivity`/`WorkbenchInsets` stay
untouched; merging the two small pure objects is a
separate clean-up round. The three transparent helper activities stay without
insets handling. On API 29–34 the screens thereby also become
edge-to-edge; the theme sets no bar colours, the bars stay opaque like the
Workbench ("like today / like the Workbench", not transparency). The padded
root of the five scrollable screens is a `FrameLayout` (`*_root`), the
`ScrollView` sits `match_parent` inside: it shrinks to the real
viewport, so the platform bring-into-view (focus and caret when typing
in growing multi-line fields) keeps the keyboard properly clear. Padding
directly on the `ScrollView` would be blind, because
`computeScrollDeltaToGetChildRectOnScreen` computes with `getHeight()` without padding
and the caret path while typing runs without insets dispatch (review
round 1, B1/B2). `ActivityInsets.revealFocused` from the first draft is
deleted without replacement. `docs/help.html` stays untouched in content (only
root padding on the WebView); the `docs/img/` screenshots are re-shot in-issue,
Fastlane shots stay excluded, #324 remains its own issue.
- **Verification:** `ActivityInsetsTest` 6 (incl. viewport/bring-into-view test
  on the padded `FrameLayout` root), `SettingsInsetsTest` 12 (SDK 34/35),
  full suite 1743 tests / 0 failures (12 skipped), `lintDebug` "No issues
  found.", `assembleRelease` warning-free, doc/mockup gates green,
  screenshot run 30 PNGs + `manifest.json`, AVD spot-check API 29/30,
  A03 caret probe (multi-line `system_prompt`, typing at the end with the keyboard
  open: caret stays visible), release on the attached devices.
  Owner check (Pixel 10a incl. Help, keyboard check Pixel/A03/7T,
  A03/7T counter-check) still pending (`owner-verdict`).

## 2026-11-24: #200 — the retention default is no longer persisted on read

`SettingsStore.evidenceRetentionSeconds` previously also wrote a value into the
prefs when **only the default was resolved** (no key, no legacy toggle):
`prefs.edit { putLong(…, 2592000) }`. This write-on-read was the cause of the
`SettingsStoreTest` flake (`expected: 0 but was : 2592000`, 2× in ~21 runs).

- **Decision: resolving the default = a pure read.** If the key is missing and
  the legacy toggle is missing, the getter returns `evidenceRetentionDefaultSeconds`,
  without writing. Only the one-time legacy migration (`audio_evidence` →
  30 days / 0) still persists — it is an explicit, one-time operation.
- **Why.** The getter is read by threads that do not own the setting:
  `AudioEvidenceStore.evict()` runs in the MIN_PRIORITY startup thread of
  `PolishedRecognitionApp` and reads the retention first. A write
  there is a hidden side effect at a place where nobody expects a
  change — and in tests a race against `clear()`.
- **Side effect, intended.** An injected default ≠ 30 days is now
  actually honoured (previously it was normalised to 30 days and persisted).
  Nothing changes visibly for the user: the Settings page still writes the value
  explicitly on save (`SettingsActivity`), and all readers see
  the same number as before.
- **Diagnosis correction.** The #200 hypothesis "a late `apply()` lands in the
  next test" was wrong: Robolectric 4.14.1 creates its own
  `TempDirectory` per test method and uses the real `SharedPreferencesImpl` (the shadow is
  empty). Only a **concurrent** writer into the same
  in-memory map becomes visible. The startup thread is now named `app-startup-maintenance`
  (`STARTUP_MAINTENANCE_THREAD_NAME`) and is joined by the test, so the cause
  can be named in future in a `jstack`/test instead of being guessed.
- **Verification:** two new regression tests (`reading the default does not
  persist it (#200)` in both default variants) were red before the fix and are
  green afterwards; `SettingsStoreTest` 30× in a row, full `:app:test`,
  `lintDebug`, `assembleRelease`, pre-push. No version bump.

## 2026-10-05: In-app help is one self-contained HTML page, bundled offline (#107)
- **Choice**: The help lives in a single, self-contained `docs/help.html` (inline CSS + JS + inline-SVG icons, no external/CDN deps except the shared `marketing/mastodon-demo.gif`). The **project site** serves it as the "Help" tab, and the **app** bundles the same file and shows it in a new `HelpActivity` (`WebView`, `javaScriptEnabled = true`, only local assets). The Gradle task `stageHelpAssets` copies `docs/help.html` + its images into the APK assets (Variant API `addGeneratedSourceDirectory`), so the text is authored once. Entry points: a "Help" chip left of the About heading, and a **long-press on the IME gear**.
- **Reason**: The help is interactive (a tap-vs-press-and-hold keyboard demo), which Markdown expresses only awkwardly — and the site injects rendered Markdown via `innerHTML`, where `<script>` tags never execute. A real HTML page is the natural medium, removes the `marked` dependency on the app side, and works fully offline in the WebView.
- **Trade-offs**: The help is a standalone page (not a Markdown-rendered tab); authoring prose in HTML is more verbose than Markdown. The gear's long-press no longer shows the #88 press-hold hint — it opens Help instead (`ImeHintPolicy` + test updated, `ime_settings_hint` removed); the other five buttons keep their hints. The delete-word button remains the only other gesture-taken button (hold = clear field).
- **Also**: `INSTALLATION.md` gained a dedicated **ADB Commands** section (settings launch, voice-input set/verify, mic grant, log pull); the scattered ADB blocks in §3/§5 were reduced to references. README's stale "English & German" claim corrected.
- **Superseded in part (2026-12-13, #286)**: the **IME entry point is gone** — the top-row Workbench button (`ime_workbench_button`, the gear's successor since #282) shows its #88 hint on long-press instead of opening Help, and never paused the take for it. `HelpActivity`, the bundled page, `stageHelpAssets` and the **Help chip in Settings → About** remain exactly as decided here; that chip is the single entry point now. Details: [ime-field.md](ime-field.md) ("#286").

## 2026-09-21: Settings grouped by content — Output / Provider / Prompts (#92)
- **Choice**: `activity_settings.xml` reordered into three frequency-ordered groups: **Output Control** (RAW → target language → wrap width → compress_audio, owner-confirmed placement) → **Provider Control** (STT block first, then LLM, pipeline-flow order) → **Prompts** (system + target-language-clause editors + new read-only Source Language Clause note) → unchanged footer (IME setup, save, About). `processing_section` string retitled to "Output Control"; new `provider_control_section` + `source_language_clause_title/info` strings. No Kotlin change — all 34 view IDs preserved verbatim, save/load/validation untouched.
- **Reason**: Owner request — most-changed items at top; tokens together; prompts last with the immutable clause (`{{source_language_clause}}`, dropped on null/blank/`"unknown"`) documented in-UI since it is the only non-configurable prompt part.
- **Tradeoff**: `stt_section`/`llm_section` headers kept as sub-headers under Provider Control (two header levels, same 18sp style). `target_language_clause` bottom margin 8dp→16dp to separate it from the new note. Tests + `assembleRelease` green (`28d3821`). Verified on-device 2026-09-21 (`installRelease` on OnePlus 7T + 4 screenshots: Output → Provider/STT → LLM/Prompts → clause note/footer, all as planned).

## 2026-05-29: No Hilt (manual DI)
- **Choice**: Manual dependency injection via `PolishedRecognitionApp` Application class
- **Reason**: `RecognitionService` cannot be `@AndroidEntryPoint`. Hilt with RecognitionService requires complex workarounds. The app has ~5 singletons — manual wiring is ~30 lines vs. KSP compilation overhead.
- **Considered**: Hilt with custom EntryPoint, Koin (lighter DI)
- **Tradeoff**: No compile-time DI validation. Manual wiring is acceptable at this scale.

## 2026-05-29: No Room (SharedPreferences only)
- **Choice**: SharedPreferences for all persistent config
- **Reason**: RecognitionService doesn't store transcriptions — it captures audio, returns text, and forgets. Provider configs and prompts are small key-value pairs. Room requires entities, DAOs, migrations, KSP — overkill.
- **Considered**: Room, DataStore
- **Tradeoff**: No type-safe queries, no migrations, no large data support. Fine for <10 config keys.

## 2026-05-29: Provider-agnostic API layer
- **Choice**: Two generic Retrofit interfaces (`OpenAiSttApiService`, `OpenAiChatApiService`) parametrized by dynamic baseUrl
- **Reason**: GROQ, OpenAI, OpenRouter, ZAI, Ollama, LM Studio all speak identical OpenAI API contracts. 2 interfaces replace 4+ provider-specific ones. Adding a new provider requires zero code changes — just an entry in `provider_presets.json`.
- **Considered**: Per-provider Retrofit interfaces (like aitranscribe-android), abstract provider interface
- **Tradeoff**: Slight overhead of Retrofit instance caching per baseUrl. Negligible for Keyboard use case (1-2 providers at a time).

## 2026-05-29: No Compose (XML-based Settings UI)
- **Choice**: AppCompat + Material with XML-based `activity_settings.xml`
- **Reason**: One settings screen (provider configs + prompts). Compose would add ~2MB and 6+ dependencies (BOM, ui, material3, activity-compose, navigation, tooling). XML Views are built into Android with zero dependencies.
- **Considered**: Jetpack Compose (consistent with aitranscribe-android)
- **Tradeoff**: Less modern UI. No animation. No recomposition. Perfectly adequate for a configuration screen.

## 2026-05-29: Test Infrastructure — JUnit 4 + MockK + Truth + Robolectric
- **Choice**: JUnit 4 (not JUnit 5), MockK 1.14.4 for mocking, Google Truth 1.4.4 for assertions, Robolectric 4.14.1 for Android-aware unit tests, coroutines-test for pipeline tests
- **Reason**: Aligned with zazentimer's proven test stack. JUnit 4 is simpler than JUnit Platform setup in Gradle. MockK handles suspend functions cleanly with `coEvery`. Robolectric enables testing SharedPreferences and assets without a device. Truth produces readable assertion failures.
- **Considered**: JUnit Jupiter (like aitranscribe-android), Mockito, Kotest
- **Tradeoff**: No parameterized tests (JUnit 4 limitation). No test fixtures plugin yet. Counter: test set is small (7 files, 57 cases).

## 2026-05-29: Real API Integration Tests with GROQ
- **Choice**: Separate `GroqApiIntegrationTest` class that calls GROQ Whisper STT and LLM APIs with real credentials from `.env`
- **Reason**: Token validation, model listing, and end-to-end STT+LLM pipeline are only fully testable against the real API. Tests are skippable when `.env` is missing (CI-safe) via `assumeTrue`.
- **Considered**: Mock-only testing, WireMock with recorded responses
- **Tradeoff**: Requires valid GROQ API token to run. Tests are slow (network latency). Counter: only 5 integration tests; all 48 unit tests pass without network.

## 2026-09-01: Remove VoiceRecognitionActivity + drop Material AND appcompat (#61) — supersedes 2026-05-30 "alternate entry point"
- **Choice**: Deleted `VoiceRecognitionActivity` + `activity_voice_input.xml` + its manifest block (`RECOGNIZE_SPEECH` intent filter). Relocated its `NONE_TARGET_LANGUAGE` ("Polish only") + `buildLanguageList` to new `config/LanguageOptions` (distinct from `CustomLanguages.NONE_TARGET_LANGUAGE` = "None (polish only)" — kept separate, short string for the narrow IME bar). Dropped **both** `com.google.android.material` and `androidx.appcompat` dependencies (+ proguard keep rules + `DynamicColors`); `MicrophonePermissionActivity` → plain `Activity` with `onRequestPermissionsResult`; theme family reduced to `Theme.PolishedRecognition.Plain` (→ `Theme.DeviceDefault.DayNight`) with `.Transparent` variant; deleted Material3 base theme, `bg_quick_settings_pill`, `recording_text_secondary`, `recording_text_hint` (both light + night).
- **Reason**: Both real integrations bypass the activity (AnySoftKeyboard uses the auxiliary voice IME; HeliBoard mic uses the bound service — #62). No user-reachable path opens it; it was the only Material consumer left. AppCompat audit showed only `MicrophonePermissionActivity` extended `AppCompatActivity` and no layout used appcompat widgets, so both libs went in one sweep (owner-approved).
- **Tradeoff**: Third-party `RecognizerIntent.ACTION_RECOGNIZE_SPEECH` callers now get `ActivityNotFoundException` (accepted, none known). The #60 adb overlay test harness is gone — future STT verification goes through the IME path.

## 2026-05-30: `by lazy` for Activity view fields
- **Choice**: All `lateinit var` view properties in `SettingsActivity` and `VoiceRecognitionActivity` replaced with `val by lazy { findViewById(...) }`
- **Reason**: R8 full mode inlines private methods (`bindViews`, `loadSettings`) into `onCreate()` and reorders instructions. `findViewById` assignments happen AFTER first property access, causing `lateinit property has not been initialized` crash in release builds. `by lazy` initializes on first access, immune to instruction reordering
- **Considered**: Disabling R8 optimization entirely, moving `findViewById` into `onCreate` directly (R8 still reorders within the method)
- **Tradeoff**: `by lazy` has minor thread-safety overhead (`LazyThreadSafetyMode.SYNCHRONIZED`). All view access is on main thread so overhead is negligible

## 2026-05-30: Info dialog on recording screen (separated from settings action)
- **Choice**: Added an info icon (i) button left of the settings gear on the recording overlay. Tapping it shows an AlertDialog (OK only) with consolidated setup guide: Gboard warning, AnySoftKeyboard recommendation, ADB commands, manual setup steps, and mention of the Settings "Set as Voice Input" button
- **Reason**: Separates informational content (setup guide) from actionable intent (setting the service). The recording screen is the natural place for "how do I set this up" help
- **Considered**: Keeping help text in the Settings button dialog (confusing — settings button now opens Settings), help icon on Settings page (no room, recording screen is the entry point)
- **Tradeoff**: Two icons in the top-right corner. Info icon uses a custom VectorDrawable (OEMs don't have a standard white info icon)

## 2026-05-30: AppCompatActivity required for MaterialButton backgroundTint
- **Choice**: `VoiceRecognitionActivity` changed from `Activity` to `AppCompatActivity`
- **Reason**: Plain `Activity` does not resolve MaterialComponents `<Button>` decorations — `app:backgroundTint` is silently ignored. `AppCompatActivity` enables the MaterialComponents `AppCompatViewInflater` which inflates `<Button>` as `MaterialButton` and respects `app:backgroundTint`, `app:icon`, `app:iconSize`, `app:cornerRadius`
- **Considered**: Using `android:backgroundTint` instead (also ignored by platform Button), setting background drawables manually (fragile)
- **Tradeoff**: Slightly larger APK from AppCompat dependency. Already present via SettingsActivity

## 2026-05-30: Circular icon-only MaterialButton with space-around layout
- **Choice**: Three 56dp circular `MaterialButton` with centered 32dp icons, arranged via four equal-weight spacer Views (CSS `space-around`). `app:iconPadding="0dp"` ensures icons are perfectly centered within the circle
- **Reason**: Three colored circles with clear icons provide instant visual recognition on a fast-interaction overlay. The space-around layout evenly distributes the buttons across the screen width regardless of device size
- **Considered**: Text labels, horizontal gravity=center (crowded), OutlinedButton style (low contrast on dark overlay)
- **Tradeoff**: Icon-only means users must learn the meaning of each icon. Mitigated by consistent Material Design icon language (X=cancel, ‖=pause, ↻=resume, ✈=send)

## 2026-06-01: Shortened info dialog with clickable README link
- **Choice**: Replaced verbose setup guide (Gboard warning, AnySoftKeyboard recommendation, ADB commands) with a ~200‑character message stating that prompts are in English, the target language should be typed in English, plus a clickable README link. The link uses `Html.fromHtml()` + `LinkMovementMethod` on the AlertDialog's message TextView
- **Reason**: Users found the original dialog too verbose. The setup steps belong in the README, not in an in-app dialog. The English‑language note is directly relevant to issue #14's target language feature
- **Considered**: Keeping full text (too long), removing the dialog entirely (loses helpful context)
- **Tradeoff**: Users who don't visit the README miss the setup guide. Mitigated by the README link being prominently displayed

## 2026-06-06: Global UncaughtExceptionHandler with pop-up dialog
- **Choice**: Register `Thread.setDefaultUncaughtExceptionHandler` in `PolishedRecognitionApp.onCreate()` that extracts `exceptionType`, `exceptionMessage`, and full stack trace, then launches `CrashDialogActivity` (in separate `:crash` process) displaying an `AlertDialog` with these details. Process is killed via `Process.killProcess()` after the intent is sent.
- **Reason**: Unknown fatal crashes (e.g. free-text model search on Android 11, issue #8) leave the user with no feedback. A pop-up showing the exception type and stack trace helps users report actionable bug reports.
- **Considered**: Toast-only (cleared too fast, not inspectable), log-only (invisible to users), wrapping individual call sites (misses unexpected crashes elsewhere)
- **Tradeoff**: The `:crash` process adds ~1MB to the process count. Stack traces can be long — the dialog is scrollable. `System.exit(2)` ensures clean termination after the dialog is shown.

## 2026-06-16: DayNight-aware recording screen (#32)
- **Choice**: Created `values/colors.xml` (light) and `values-night/colors.xml` (dark) with 7 theme-aware color resources (`recording_overlay`, `recording_text_primary`, `recording_text_secondary`, `recording_text_hint`, `recording_divider`, `recording_pill_bg`, `recording_icon_tint`). Replaced all hardcoded color literals in `activity_voice_input.xml` and `bg_quick_settings_pill.xml`.
- **Reason**: The recording screen hardcoded `#E6000000` background and white text/icons. The theme inherits `Theme.Material3.DayNight`, so Settings correctly follows system light/dark — but the recording screen ignored it entirely. Users in light mode saw a jarring dark overlay.
- **Considered**: Using Material theme attributes (`?attr/colorBackground` etc.) — too generic for a translucent overlay that needs specific opacity values different from the standard surface colors.
- **Tradeoff**: Button action colors (red/blue/yellow/green) stay hardcoded — they are semantic action colors that work on both light and dark backgrounds.

## 2026-08-23: Settings + CrashDialog theme-free (plain Views) (#45)
- **Choice**: `SettingsActivity` + `CrashDialogActivity` moved off Material/AppCompat onto plain platform Views under a new `Theme.PolishedRecognition.Plain` → `@android:style/Theme.DeviceDefault.DayNight` (+ `windowNoTitle`/`windowActionBar=false`; `.Transparent` variant for crash). All 10 `TextInputLayout`+`TextInputEditText`/`AutoCompleteTextView` → plain `EditText`/`AutoCompleteTextView`; `MaterialCheckBox`→`CheckBox`; 6× `Widget.Material3.Button.*` → plain `Button` (secondary = `Widget.DeviceDefault.Button.Borderless`); `?attr/textAppearance*` → explicit `textSize`/`textStyle` + `?android:attr/textColor*` (platform, DayNight-safe). Both Activities: `AppCompatActivity`→`Activity`; `androidx.appcompat.app.AlertDialog`→`android.app.AlertDialog`. The Material `material` dependency **stays** in `build.gradle.kts` — `VoiceRecognitionActivity` + `MicrophonePermissionActivity` still use Material (`MaterialButton` per the 2026-05-30 decision) and are out of scope.
- **Token reveal**: kept a manual eye `ImageButton` per token `EditText` (Material's `password_toggle` end-icon is gone). `togglePassword()` flips `PasswordTransformationMethod` + swaps `ic_eye`↔`ic_eye_off` (two new VectorDrawables).
- **Errors**: `setError(msg)` on the `EditText`/`AutoCompleteTextView` (popup + red icon) replaces `TextInputLayout.error`; dropped Material `helperText` (success already Toasts). TextWatchers clear `error = null` on edit.
- **Provider dropdowns (`inputType=none`)**: Material's exposed-dropdown arrow + tap hook is gone, so Kotlin wires `setOnClickListener { showDropDown() }` + `threshold = Int.MAX_VALUE` (PITFALLS #37). Same hook applied to the target-language dropdown for tap-to-open parity.
- **Reason**: the user wanted Settings "so schlicht wie möglich" (as plain as possible), matching the IME's theme-free approach. Unlike the IME (where the service context lacks Material and theme-free was *required*), Settings is an Activity with a working Material theme — this is **purely aesthetic**, accepted consciously.
- **Considered**: `Theme.DeviceDefault.Light.NoActionBar` (issue's literal text) — rejected because it loses dark mode (the issue's own "DayNight still works" note contradicts `Light`); `Theme.DeviceDefault.DayNight` exists in API 36 and preserves the existing DayNight behavior. Manual error `TextView` per field — rejected (4 extra views in an already-long layout; `setError()` popup is acceptable). Drop the token eye toggle — rejected (user wanted to keep it). `setError()` + a dedicated error `TextView` — rejected (overkill).
- **Tradeoff**: `setError()` popup is less prominent than Material's below-field red text — accepted per user choice. Provider dropdown lost the Material dropdown-arrow indicator (tap still opens via the hook). `helperText = "Token valid"` green confirmation is gone — only Toasts now. Crash dialog buttons lose the Material `OutlinedButton`/filled distinction — both are plain `Button`s (Copy = `Borderless`, Close = default). On-device verify still pending at commit time.

## 2026-11-14: #101 — API tokens never leave the device; the rest of the configuration still does

- **Choice**: (a) **Tokens are EXCLUDED from OS backup** (owner decision 2026-11-14). Backup exclusion works per FILE, so the tokens move into their own preferences file `polished_recognition_secrets` (`SettingsStore.SECRETS_PREFS_NAME`) while EVERYTHING else stays in `polished_recognition_settings` — a device change restores endpoints, models, prompts, language and learned apps; only the credentials are re-entered. (b) **Both mechanisms are wired**: `android:fullBackupContent="@xml/backup_rules"` (API ≤ 30) and `android:dataExtractionRules="@xml/data_extraction_rules"` (API 31+), each excluding `polished_recognition_secrets.xml` — cloud backup AND device-to-device transfer, because "token leaves the device" is the hazard, not "token leaves via Google". (c) **The split is done on the JSON tree, not via `data class copy()`** — see the pitfall below.
- **Reason**: the app ships `allowBackup="true"` with no rules, so the single settings file (tokens included) went to the user's Google account daily and came back on a new phone. Privacy vs convenience is not a binary here: the restorable half is genuinely useful, the credential is not.
- **Migration**: a pre-#101 install still carries the token INSIDE `stt_provider`/`llm_provider`. Every read migrates it into the secret file and rewrites the stored JSON with `apiToken = ""` (`readProvider`), so the backed-up copy is scrubbed on first use — before the next nightly backup. The secret file wins over a stale embedded token.
- **Tradeoff**: after a device change the user must paste the token once. Accepted (owner). An empty token removes the secret key instead of storing a blank one, so "token cleared" and "never set" stay indistinguishable — the same semantics the JSON had.
- **Verification**: `SettingsStoreSecretsTest` (7 Robolectric tests: split, read-back, blank-token removal, provider clearing, legacy migration + scrub, secret-wins-over-stale) and `BackupRulesTest` (4 static tests pinning manifest + both rule files + the constant together, `XmlColorPolicyTest` style). 403 `:app` tests green, `lintDebug` green, `assembleRelease` green. Commit for #101.
- **Pitfall recorded**: `JsonParser().parse(...)` — this project's Gson is **2.8.5** (pulled in by `converter-gson:2.9.0`), so `JsonParser.parseString` (2.8.6+) does NOT exist. And a legacy provider JSON without an `id` member deserializes to a **null `id` field** (Gson bypasses Kotlin defaults), which makes `copy()` throw `NullPointerException: parameter id` — hence the JSON-level implementation.

## 2026-12-21: #314 — Colours belong to the operating system

- **Decision (owner decisions 2026-12-21):** *The app knows the operating
  system's colour names, but no colour values.* (1) Readability is inherited, not guaranteed —
  the app is as readable as the system settings; the mandatory WCAG gates of its own
  palette are dropped. (2) The keyboard is plain in foreground and background colour,
  the background **opaque** in `?android:attr/colorBackground` (nothing shows through).
  (3) The recording red stays (`recording_pulse_red`, light `#D50000` / night `#FF1744`);
  the blink stays an alpha wave. (4) The LLM checkbox in the keyboard is **native**:
  no own `buttonTint` — checked system accent, unchecked quiet control colour,
  label in the foreground colour.
- **Allow-list:** since #333 only `recording_pulse_red` (fade-out via system toasts and the
  theme-derived line role `res/color/line.xml`; the earlier Q2 colour is superseded
  by #333) are own colours; everything else comes from `?android:attr/…` of
  `Theme.DeviceDefault.DayNight`. `Theme.PolishedRecognition.Plain` sets only
  `windowNoTitle`/`windowActionBar`.
- **Superseded:** the own text palette including selectors and the 3.0:1 rule for disabled
  text (`decisions/ime-field.md` 2026-11-13/14 `#161–#164`), the quiet control line
  (`control_quiet`), the warm surface palette `#238`/`#212` (`surface`, `surface_card`,
  `card_outline`), the 4.5/3.0 contrast gates of the mandatory suite (`TextPaletteContrastTest`,
  `SurfacePaletteContrastTest` deleted; `ThemeContrastAudit*` still print, `ContrastGate`
  checks mechanics only) and the `#302 Q4` roles (the Workbench mask stays `?android:attr/colorBackground`,
  the colour roles are gone).
- **Q1 (divider lines, after the wave-0 protocol; #333: one role `res/color/line.xml` with
  `colorForeground` + 30 % alpha, view alpha dropped):** `SettingsDivider`,
  Workbench hairlines and button/Help borders share this role. `?android:attr/listDivider`
  is not used:
  A03 brings 18-dp insets per side (breaks geometry), 7T/Pixel only 12 % alpha (effectively
  1.11–1.15:1, practically invisible).
- **Q4 (scrollbar thumb):** `?android:attr/colorControlNormal`; on A03 (`#CC8F8F8F`,
  alpha 0xCC), 7T (`#FF40484D`/`#FFC0C7CD`) and Pixel (`#FF58404D`/`#FFDEBECD`) opaque
  (threshold alpha ≥ 0x80), distinguishable and visibly weaker than the foreground.
  "Always visible / no fade" remains.
- **Rule set:** `XmlColorPolicyTest` rules 1–7 (no literal, only `?android:attr/`,
  allow-list, parity, theme neutrality statically + at runtime day/night, Kotlin scan,
  no lint baseline) and the generalised icon-tint rule (`DeleteIconTintPolicyTest`);
  details in `CONVENTIONS.md` ("Colours belong to the operating system").
- **Device evidence (7T `f6de166c`, A03 `R7SRB06XF5K`, Pixel 10a `68251JEA307489`, each light +
  dark):** `theme-colors` trace of both modes; `setTheme` before `super.onCreate` makes the
  IME dropdown readable in both modes (previously the #44 black-on-white crutch). Important
  OEM finding: on OxygenOS the framework attributes
  of the IME `Theme` object stay stale after a live mode switch, while A03/Pixel update them — therefore
  the IME inflates its input view with a fresh `ContextThemeWrapper` and calls `applyAlpha`
  through that context. Details: `decisions/ime-field.md`, `pitfalls/ime-field.md`,
  `state/ime-field.md`.
- **Button polish follow-up (owner decision branch A, plan comment 7917713929,
  implemented `c0fd8d5`):** the four Settings category buttons (`category_providers`,
  `category_prompts`, `category_output`, `category_advanced`) carry `style="@style/AppButton"`;
  `AppButton` overrides the platform minima (`minWidth`/`minHeight = 0dp`, which
  `Widget.Material.Button` set with 88dp/48dp) and sets uniform 12dp padding all round
  (`includeFontPadding=false`, `app_button_bg.xml` unchanged; touch target ~38–40dp deliberately
  below 48dp, owner decision); category descriptions `layout_marginTop=4dp` (N2, accepted with
  the build); `activity_advanced.xml` `config_export` 8dp / `config_import` 4dp;
  output-control preset row (`wrap_120`/`wrap_200`/`wrap_off`) 8dp `layout_marginStart`;
  `ui/AppButtonPolicyTest.kt` pins everything.
- **Owner acceptance (2026-12-21, OnePlus 7T `f6de166c` + Samsung A03 `R7SRB06XF5K`, light +
  dark):** accepted — including live light/dark switch on the 7T and button review
  (4dp stays); final report 7919907126, issue closed with the knowledge commit.
