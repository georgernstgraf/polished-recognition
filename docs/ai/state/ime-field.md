---
type: State
title: Project State — IME and the Target Field
description: The keyboard surface, its output control, the palette and the dictation transcript.
tags: [knowledge, state, ime-field]
generated: { by: opencode/knowledge-persistence, at: 2026-12-24T20:48:00Z }
verified: { by: opencode/knowledge-persistence, at: 2026-12-24T20:48:00Z }
sources: ["#334", "#333", "#319", "#318", "#314", "#308", "#304", "#232", "#231", "#229", "#222", "#213"]
status: stable
---

# Project State — IME and the Target Field

## #374 — Persistent dismissible toast bubbles (IME + Activity hosts) (2027-01-02, implemented; owner device check pending)

- **What:** `ui/ToastQueue` (pure in-memory singleton: dedupe of still-pending identical texts, `MAX_PENDING = 8`, oldest dropped on overflow, no "×N", no persistence) and `ui/Toasts` rewritten: `show(context, text)` only queues the text (no `Toast`/`Handler`/re-show chain; `DEFAULT_TARGET_MS`/`SEGMENT_MS`/`RESHOW_LEAD_MS`/`reshows`/`scheduleChain` deleted), `dismiss(id)` removes a bubble everywhere, `attachHost`/`detachHost` keep a host stack (only the top host renders, non-top hosts render empty; a detached host is cleared; pending messages survive detach and appear when another host attaches). `short` and the #88 `hint`/`dismissHint` stay system toasts unchanged. IME side: `ui/ImeToastHost` docks the `ToastColumn` in a `MaxHeightScrollView` as the FIRST child of `ime_root` (`GONE` while empty, fresh `uiContext` theme wrapper), attached in `onCreateInputView` (old host detached first) and `onStartInputView`, detached in `onFinishInputView` and first in `onDestroy`; the `Toasts.cancelAll()` in `onDestroy` is removed; `applyTranscriptMaxHeight` measures the bubble column as a fixed row and caps the column at half the remaining space (N5). The `ToastColumn` cap at 16 and the layout pins of `ImeLandscapeLayoutTest` stay green (`ime_voice_input.xml` untouched). Activity side: `Activity.installToastBubbles()` (shared overlay, see `state/settings.md`).
- **Tests:** `ToastQueueTest` (pure JVM), `ToastColumnTest`, `ToastHostTest` (overlay/insets/detach), `ImeToastHostTest`, `ImeTranscriptTest` (+1: bubble column capped at half the remaining space, measured bubble height subtracted from the transcript cap); `ToastsTest` rewritten; the IME/Activity test classes switched their `Toasts.show` `ShadowToast` assertions to `Toasts.pendingTexts()` and call `Toasts.cancelAll()` per test beside `ShadowToast.reset()`.
- **Docs:** `CONVENTIONS.md` (toast bubbles + colours), `ARCHITECTURE.md` `Toasts` row, `decisions/foundations.md` (2027-01-02 #374), `docs/help.html`, `docs/FEATURES.md`.

## #371 — Preview-only seam markers in the IME dictation transcript (2026-12-31, implemented; owner device check pending)

- **What:** `FragmentTranscriber` gained the defaulted display-only hook `seamMarker` and the guarded `seamMarkerAt(index)` (#205 rule: cancellation rethrown, `Throwable` → `CoreLog.w` + no marker); `displayJoin()` inserts a marker at a fragment's start boundary when the previous fragment transcribed successfully (blank-successful included, N1) and no failure gap precedes it; `pendingMarkerCount()` and `Drained` unchanged; `snapshot()` stays marker-free. `:app` `pipeline/SeamMarkerPolicy` (pure, no Android imports) formats `⌁` bare / `⟿` stitched / `⁀` forced (precedence forced over stitched) + the 0-based index of the following fragment; `VoiceSessionController.buildTranscriber()` wires `seamMarker` only when `settings.seamMarkers` (read once per session). `SettingsStore.seamMarkers` (`debug_seam_markers`, default false, pure getter); `SettingsDraft`/`SettingsValidation` include it; `DebuggingActivity` checkbox `debugging_seam_markers` + hint `debugging_seam_markers_hint` under the retention block; strings explain the three cases, `session.json` mapping/retention, preview-only boundary, `ime_transcript` dependency, stitched ≠ prompt sent, N1. `PolishedVoiceInputIME`/`EditorPort`/`WorkbenchActivity`/`PolishedRecognitionService` untouched; committed text byte-identical on and off, nothing marker-bearing stored.
- **Tests:** `FragmentTranscriberTest` (+6: marker facts/join, no-hook unchanged, gap/pending, throwing hook guard, empty-successful N1, prompts/delivered marker-free), `SeamMarkerPolicyTest` 4, `VoiceSessionControllerTest` (+1: preview `eins zwei ⌁1 und fertig`, Completed byte-identical on/off), `ImeTranscriptTest` (+1: marker tick, `composingWrites == 0`), `SettingsStoreTest` (+2), `SettingsValidationTest` (+3), `DebuggingActivityTest` (+2: checkbox draft-only/effective value, default off/hint/layout order). Forced target classes and full suite/lint/release/doc gates green; no version bump, no release.
- **Docs:** `docs/design/ui/debugging.html` (switch data-id, lede, category description), `docs/design/ui/index.html`, `docs/design/ui/README.md`, `docs/help.html` (Debugging section + bullet, corrected closing hint), `docs/FEATURES.md`; `ARCHITECTURE.md` stale #205 preview section corrected to the display-join/transcript state.

## #334 — IME pause button: calm 30 % disc in IDLE/PAUSED, `ic_resume` removed (2026-12-24, implemented — accepted by the owner on 2026-12-24 and CLOSED)

- **Code commit:** `3c5e3f9` (code + tests + `ic_resume` deletion); docs/mockup/screenshots in the following #334 commits.
- **What:** `PulseAlphaPolicy.CALM = 0.3f` — IDLE/PAUSED pin the inner disc at 30 % (previously `FULL`); `PulseColorPolicy.target(state, calmBase, foregroundBase, pulse)` takes the separate calm base (`colorForeground` via `themeColorStateList(android.R.attr.colorForeground)`, Q2: checked on the SDK, not assumed as `textColorPrimary`) and leaves PROCESSING on `textColorPrimary`/half opacity and RECORDING on `recording_pulse_red` unchanged. `PolishedVoiceInputIME.applyUiState` sets `pr.setImageDrawable(pauseIndicator)` in IDLE instead of `setImageResource(R.drawable.ic_resume)`; `applyAlpha()` configures the drawable in all states (IDLE == PAUSED byte-identical: ring `textColorPrimary` `0xFF`, disc `colorForeground` @ 0.3 = 77/255). `res/drawable/ic_resume.xml` deleted; `ic_pause.xml` remains the XML fallback (`android:src`, `android:tint="?android:attr/textColorPrimary"`); layout comment, `strings.xml` comment and all ↺/`ic_resume` comments in `PolishedVoiceInputIME`, `AutoStartPolicy`, `VoiceSessionController`, tests swept. Content descriptions/click paths unchanged (`ime_new_take_desc`/"New take", `ime_resume_desc`/"Resume").
- **Tests:** `PulseAlphaPolicyTest` (PAUSED/IDLE → `CALM` 0.3, `FULL` 1f), `PulseColorPolicyTest` (4-argument signature: RECORDING red, IDLE/PAUSED `calmBase`, PROCESSING `foregroundBase`), `PauseIndicatorDrawableTest` (PAUSED/IDLE semantics 30 %), `ImeBlinkScopeTest` (PAUSED/restored: `innerColour` = `colorForeground`, `innerAlpha` 0.3, `innerArgb` == `@color/line`; IDLE: `PauseIndicatorDrawable`, identical state to PAUSED, `ime_new_take_desc`, tap counts as start; tint test expects `colorForeground`), `ImeThemeTest` (`Theme_Material_Light` wrapper, guard `colorForeground != textColorPrimary`, ring `textColorPrimary`, disc `colorForeground` @ 0.3), `ImePauseButtonLayoutTest` (comment; XML pins unchanged), `PulseColorPolicyTest` neighbours.
- **Docs/mockup:** `docs/design/ui/ime.html` (`icon.paused::after` `opacity:.3`, captions: paused/IDLE calm 30 % disc in the opaque ring, no resume symbol), `README.md` pulse line added, `docs/FEATURES.md` ll. 103/214 without ↺ glyph (the #334 sentence follows only at issue closure); `CONVENTIONS.md` (icon list, blink rule), `ARCHITECTURE.md` (#304/#334 paragraph, `applyAlpha` colour roles), `decisions/ime-field.md` + `DECISIONS.md`, `pitfalls/ime-field.md` (pulse pin, tint, `colorForeground` role), `HANDOFF`/`STATE`.
- **Verification:** target classes forced green, full suite `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache`, `assembleRelease`, four doc gates, grep gates (`ic_resume`/↺), pre-push; screenshot run `scripts/screenshots.sh --serial emulator-5556 --out docs/img`.
- **Owner check:** light + dark: at idle at `0:00` calm 30 % disc in the fully opaque ring, no ↺; after pause the same calm disc, send active; after resume red pulsing circle; processing pulsing foreground semicircle. **Owner verdict (2026-12-24): "Approved."** — accepted; 7T `f6de166c` reinstalled via Wireless ADB `10.8.0.28:38483` with `installRelease` (Pixel 10a + A03 already), `docs/FEATURES.md` sentence added, `owner-verdict` label removed, issue CLOSED (closing), pipeline state archived. **Pipeline:** question sieve without owner questions (ride-on, 3 planner-decidable), plan review 1/5 approved (5 non-blocking), code review 1/5 approved (4 non-blocking), post-flight forced green (filtered suite), no superseded tickets; no version bump/release.

## #333 — All toasts = Android system toasts, one line role, placeholders (2026-12-24, implemented — accepted by the owner on 2026-12-24 and CLOSED)

- **What:** `ui/ToastStrip.kt` (strip + IME/Workbench hosts) and `ui/ToastStripPolicy.kt` plus tests deleted; `ui/Toasts.kt` is a pure system-toast facade (`show` + re-show chain, `short`, `hint`/`dismissHint`, `cancelAll`, `reshows`; no host registry/no strip branch); host fields/attach/detach/`toastStripText()` in `PolishedVoiceInputIME`/`WorkbenchActivity` removed; the former toast-strip resources from both `colors.xml`, `XmlColorPolicyTest.OWNED_COLOURS = { recording_pulse_red }` (superseded by #333). Q6: `voice_keyboard_hint`, `ime_leftover_discarded`, `config_export_failed`/`config_import_failed` (without cause), `ime_stt_*`, `ime_rescue_saved` and `failureText`/`rescueText` compressed (≤ 2 lines, technical cause only to the log; `ToastTextPolicyTest`, `SttFailureTextTest`/`ImeCompletedHandoverTest` switched); #277 hide condition unchanged.
- **Lines:** `res/color/line.xml` (`?android:attr/colorForeground`, `android:alpha="0.3"`) replaces the five dividers/hairlines including view alpha, `app_button_bg`/`help_chip` strokes and `raw_bar_language` `@null`; `XmlColorPolicyTest` allows the role `@color/line` (no palette entry) and pins the resolution on API 29/34; `WorkbenchThemeTest`/`WorkbenchLayoutPolicyTest`/`AppButtonPolicyTest` updated.
- **Verification:** target classes (`ToastsTest`, `Workbench*Test*`, `Ime*Test*`, `SttFailureTextTest`, `ToastTextPolicyTest`, `XmlColorPolicyTest`, `AppButtonPolicyTest`) green; full suite forced `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` green (1755 tests: app 1359/0/12 skipped, core 341/0, analyzer 55/0; lint "No issues found."), `assembleRelease` warning-free, four doc gates green; grep gates (code + prose) green; `scripts/screenshots_driver.py` py_compile + full emulator run (32 PNGs/16 states, toast gate self-check positive + negative green); pre-push hook active.
- **Review fix B1/B2 (`9bd2a4c`):** `PolishedRecognitionService` blank rescue and error path show the `SttFailureText.resFor` short label and log the technical message (`Log.w`), `cb.error` still maps with the technical message; `ToastTextPolicyTest` enforces ONE 70-character two-line budget for all toast strings and plurals (representative placeholder substitution) including `failureText`/`rescueText` and inline provider toasts as well as the call sites without cause interpolation; further compressed strings (`settings_token_previous_dead`, `settings_token_no_previous`, `settings_save_blocked`, `model_not_in_fetched_list_saved`, `ime_delivery_pending`, `ime_delivery_salvaged`, `ime_mic_blocked`, `ime_leftover_saved`/`discarded`, `no_models_yet`, `recovery_failed`, `recovery_recovered`/`still_pending`, `cancelled_dictation_saved`); N2 gravity KDoc, N5 redundant condition removed, N6 `ime_stt_local_network` "Local network — allow in Providers".
- **Owner verdict/closing (2026-12-24):** "Everything turned out really beautiful. Please close the ticket." — accepted; 7T `f6de166c` installed and checked via SSH/termux-open with APK `/sdcard/Download/polished-333.apk` (build `9bd2a4c`), Pixel 10a `68251JEA307489` + A03 `R7SRB06XF5K` carried `9bd2a4c` via `installRelease`; `owner-verdict` label removed, issue CLOSED (closing), pipeline state archived (orchestrator after this doc push). **Pipeline:** plan explicitly approved by the owner (plan comment `8034970367`); plan review 2/5 approved (R1 3 blocking fixed, 4 non-blocking); code review 2/5 approved (R1 B1/B2 fixed in `9bd2a4c`, B3 orchestrator: `owner-verdict` label + tester checklist comment `8037684706`; R2 6 non-blocking); post-flight forced filtered aggregate verification green (33 tasks executed, BUILD SUCCESSFUL), working tree clean, `origin/main == HEAD == 9bd2a4c`; no version bump/release. **Watch (N4):** pre-existing `VoiceSessionControllerTest` case flaked once under load, no own issue, independent of the diff.


## #319 — ImeThemeTrace cleaned up to the colour roles (2026-12-24, implemented — CLOSED with closing commit)

- **What:** `ImeThemeTrace.log` now writes only `event`, `night`, `density` and the framework colour roles (`colorBackground`, `textColorPrimary`/`Secondary`/`Tertiary`/`PrimaryInverse`, `colorControlNormal`/`Activated`, `colorAccent`, `colorForeground`); the heavy `listDivider` raster diagnostics (`divider`/`sample`/`raster`, bitmap allocations, pixel loops, `"%.1f".format`) and the `base:` comparison against `Theme.DeviceDefault.DayNight` are deleted; `argb()` formats with `String.format(Locale.ROOT, "#%08X", value)`. `PolishedVoiceInputIME.onConfigurationChanged` logs with `uiContext ?: this` (same pattern as `applyAlpha()`), `onCreate` stays on the service context. No behaviour change to the keyboard.
- **Tests:** `ImeThemeTest` — role list without `listDivider=`, negative pins against `listDivider=`/`coverage=`/`intrinsic=`/`base:`, new locale test (`Locale.GERMANY` ⇒ no comma decimal numbers, `finally` restores), new theme source test (`onConfigurationChanged` carries the wrapper values from `uiContext`) plus fallback test without input view.
- **Verification:** target test `ImeThemeTest`, full suite `./gradlew test lintDebug`, `assembleRelease`, four doc gates, pre-push green; no `docs/FEATURES.md` sentence, no version bump/release.
- **Pipeline/closing:** plan review round 1/5 approved (3 non-blocking), code review round 1/5 approved (3 non-blocking), post-flight forced green (1769 tests/0 failures/12 skipped, lint "No issues found.", four doc gates green); commits `53eb4a7`, `e00248c` + closing commit; issue closed with closing commit (autonomously closable), no superseded tickets; no `docs/FEATURES.md` sentence, no version bump/release.

## #318 — Robolectric pins for OxygenOS wrapper and opaque keyboard root (2026-12-23, trivially implemented directly and CLOSED)

- **Pins in `ImeThemeTest.kt`:** the input view carries a fresh `ContextThemeWrapper` (not the service context), resolves `colorBackground`/`textColorPrimary` like `Theme.PolishedRecognition.Plain` and gets a new wrapper object per `onCreateInputView()`; `applyAlpha()` demonstrably uses the `uiContext` (checked against a contrasting wrapper theme, incl. PAUSED `PauseIndicatorDrawable`); both layout roots (`layout/` and `layout-land/`) are statically pinned to `android:id="@+id/ime_root"` and `android:background="?android:attr/colorBackground"`.
- **Verification:** target test `ImeThemeTest` (`--rerun-tasks`) green; full suite `./gradlew test lintDebug --rerun-tasks` green; `assembleRelease` green; pre-push green. Commit `9da385d`; no production/layout change, no `docs/FEATURES.md` sentence, no release. Plan classified `trivial`, hence pipeline bypass and direct implementation; #319 remains independently open.

## #314 — Wave 0/2: the keyboard carries the app theme, system colours instead of palette (2026-12-21, implemented — accepted on device and CLOSED)

- **Wave 0:** `PolishedVoiceInputIME.onCreate` calls `setTheme(R.style.Theme_PolishedRecognition_Plain)` before `super.onCreate()`; `ImeThemeTrace` wrote `theme-colors` (mode, framework roles, then additionally rasterised `listDivider` and `Theme.DeviceDefault.DayNight` base) at start and `onConfigurationChanged`; since #319 only the colour roles. Probe on 7T/A03/Pixel 10a in light + dark (numbers and screenshots in the issue comments). `ImeThemeTest`/`ImeLanguageDropdownTest` cover the setting/the theme row; the #44 black-on-white line is gone.
- **Wave 2:** `ime_voice_input.xml` + `layout-land` without `@color/` references: root `?android:attr/colorBackground` (opaque), texts/icons `?android:attr/textColorPrimary`, LLM checkbox without `buttonTint` (native, owner decision 4). `ime_scrollbar_thumb` = `?android:attr/colorControlNormal` (Q4). `applyAlpha()` reads only `textColorPrimary` from the theme context and `recording_pulse_red` from `R.color`; the redundant `setTextColor`/`imageTintList` lines are deleted, pulse + PAUSED restore remain. The four IME roles (`recording_overlay`, `recording_text_primary`, `recording_icon_tint`, `recording_divider`) are deleted from both `colors.xml`; allow-list only `recording_pulse_red` (the former toast colour is superseded by #333 — system toasts). **7T finding:** OxygenOS keeps the framework attributes of the service theme stale after a live mode switch — `onCreateInputView` therefore inflates with a fresh `ContextThemeWrapper` (`uiContext`), `applyAlpha` uses it; A03/Pixel update themselves. `ImeBlinkScopeTest` switched to theme resolution and native checkbox, `ImePauseButtonLayoutTest` to `?android:attr/textColorPrimary`.
- **Observation outside #314 (Pixel 10a, Android 17):** edge-to-edge pushes the Settings/Advanced title under the status bar — not touched, noted in the issue comment. (Since implemented in #317: [settings.md](settings.md) "#317".)
- **Owner verdict (2026-12-21, OnePlus 7T `f6de166c` + Samsung A03 `R7SRB06XF5K`, light + dark): accepted** — the keyboard carries the app theme, the voice dropdown is readable in both modes, live light/dark switching on the 7T shows no stale theme (fresh `ContextThemeWrapper`), LLM checkbox native, scrollbar thumb visible; checklist incl. live switch fulfilled. Final report 7919907126, `owner-verdict` label removed, issue closed with this commit.

## #308 — IME top row as FlexRow, landscape single row, shared language dropdown, ring fully opaque (2026-12-20, implemented; accepted on the 7T — owner verdict "perfect", closure with this commit)

- **What:** (1) `ime_row_top` is a `ui/FlexRow` (`app:flexWrap="true"`, `space-between`) without dividers; children: `ime_row_head` (wrap_content: `ime_workbench_button` + `ime_stage_text` directly behind it), `ime_rec_timer`, `ime_language_spinner` (`AutoCompleteTextView`), `ime_llm`. `quickSettingsDivider`/`ime_quick_settings_divider` deleted; `ime_stage_text` `wrap_content` instead of `0dp`/weight; `setQuickSettingsVisible` now only hides language/LLM. (2) `layout-land/ime_voice_input.xml` new: the transcript stays at the top, below it ONE `FlexRow` (`app:flexWrap="false"`, `id ime_row_top`) with all nine controls + stage; the five bottom buttons fixed 48×72 dp (no `0dp`/weight), `ime_row_buttons` deliberately absent (`tools:ignore="InconsistentLayout"` on both roots); `applyTranscriptMaxHeight` measures only `ime_row_top` once when `rowButtons` is absent (never 0/uncapped, never twice). (3) IME language field moved to `AutoCompleteTextView` + shared `LanguageDropdownAdapter` (`itemLayoutRes = ime_spinner_dropdown_item.xml` with `language_name`, white/black, without trash can); `focusable=false`+`focusableInTouchMode=false` additionally in code, `threshold=Int.MAX_VALUE`, click→`showDropDown`, `wrap_content` + `minWidth 56dp` + `ellipsize=end`, `@null` background, explicit `recording_text_primary`; selection writes `settings.targetLanguage` (`null` for NONE), `refreshQuickSettings` rebuilds/seeds without opening, `applyAlpha` sets `setTextColor(base)` directly; `silenceLangListener` remains only for the LLM tick box; `ime_spinner_item.xml` and the old spinner listener logic deleted. (4) `PauseIndicatorDrawable.RING_ALPHA = 0xFF` — ring fully opaque; inner-circle pulse/PAUSED/PROCESSING, tint ignorance (B1), 24 dp viewport, stroke 1.6 unchanged.
- **Tests:** new `ImeLandscapeLayoutTest` (`@Config(w892dp-h412dp-land)`: nine ids + stage, exactly one `FlexRow` `flexWrap=false`, no `ime_row_buttons`/divider id, fixed 48×72 dp buttons, transcript at the top, single-row alignment, cap from one measured line), `ImeLanguageDropdownTest` (closed `wrap_content`/56 dp/ellipsis/focus/threshold, opened width via shared policy+seam, `settings.targetLanguage` incl. `null`, service rows black/white, disabled+0.4f when LLM off/own app), `ImeTopRowStateTest` (visibility per state portrait+landscape, `space-between` positions, stage left behind the button, N2 word-delete active); `PauseIndicatorDrawableTest`/`ImeBlinkScopeTest` on `0xFF`; `ImeBlinkScopeTest` language field test on `AutoCompleteTextView`; `LanguageDropdownLayoutTest`/`LanguageDropdownWidthPolicyTest`/`WorkbenchActivityTest` (#308 width); `ImePauseButtonLayoutTest`/`ImeSwitchGlyphTest`/`ImeTranscriptTest`/`ImeLlmTargetTest`/`ImeNoTakeBarTest`/`ImeFullscreenModeTest` green.
- **Docs/mockup:** `docs/design/ui/ime.html` (dividers out, FlexRow `space-between`, stage group left, ring CSS opaque), `CONVENTIONS.md` (IME top row/language field/dropdown width/blink rule), `ARCHITECTURE.md`, `pitfalls/ime-field.md`, `decisions/ime-field.md`/`workbench.md`, `state/ime-field.md`/`workbench.md`, routers. No version bump/release/screenshot run; `docs/FEATURES.md` only at issue closure.
- **Verification:** forced target classes, full suite `./gradlew test`, `lintDebug` ("No issues found."), `assembleRelease`, `check-docs.py`, `check_docs_test.py`, `check-ui-mockup.py`, `check_ui_mockup_test.py`, pre-push green. **Device evidence for the dropdown cause:** A03 (720 px, density 320), popup frame 332 px = text ~278 px + 24-dp row padding + background padding — zero headroom in #303; hence #308 real row measurement + 2-dp margin.
- **Owner verdict (2026-12-20, OnePlus 7T after `install -r`): "perfect".** Portrait without dividers, evenly distributed, language switch clean; IME and Workbench dropdown as wide as "LLM, keep language"; landscape all nine in ONE row, transcript above, easy to tap; ring fully opaque light+dark; PROCESSING only button+stage left behind it, in landscape process sequence in the same row.

## #304 — IME redesign: bar consistently neutral, pause disc in the static ring (2026-12-19, `83f1f53`; owner device check open)

- **What:** new `service/PauseIndicatorDrawable` (24-dp viewport, ring stroke 1.6, static outer ring with 50 % alpha of the foreground colour in #304 — dynamically `Paint.alpha = 0x80`, no new colour role; since #308 fully opaque `RING_ALPHA = 0xFF` — around a filled inner disc; ignores ImageView tint via no-op overrides, paints only its own paints, B1). `PolishedVoiceInputIME.applyUiState` swaps the `ImageButton` in RECORDING/PAUSED/PROCESSING to the drawable (IDLE ↺ remains `ic_resume` with XML `android:tint`; PROCESSING disabled, foreground pulse capped at 0.5); `applyAlpha` rebuilt to the reduced scope: `rowTop`/`rowButtons` alpha 1, all icons/Workbench button on `recording_icon_tint`, timer/stage/checkbox/language/transcript neutral `recording_text_primary`, **`pauseResumeButton` tint no longer written**, inner-circle colour via `PulseColorPolicy.target(state, foreground, pulse)`, inner alpha via `PulseAlphaPolicy.target(state, breathAlpha)` (RECORDING 0.3↔1.0; PROCESSING × 0.5 = 0.15↔0.5; otherwise FULL); ring and inner circle touch without padding (`INNER_RADIUS_DP = RING_RADIUS_DP − RING_STROKE_DP/2`); `applyAlpha()` runs at the end of `applyUiState`, so a restored PAUSED take (setFlashing(false) early return) is configured. Old stacked KDocs above `applyAlpha` replaced (N3). No change to click/long-press hints/content descriptions/`rebindChurn`/`breathStarts`.
- **Tests:** `ImeBlinkScopeTest` new on the new semantics (only inner circle pulses 0.3↔1.0, bar/icons/timer/transcript neutral, pause pins foreground disc alpha 1, PROCESSING pulses foreground with 0.15↔0.5, tint remains foreground in IDLE/RECORDING/PAUSED/PROCESSING, drawable ignores it); `PauseIndicatorDrawableTest` (`RecordingCanvas` drawing instead of `@GraphicsMode(NATIVE)` — the second sandbox mode would lose the fork-wide `CaptureThreadGuard`: ring `#xxyyzz80`, disc red/foreground with alpha, 24-dp intrinsic, stroke 1.6, tint ignorance); `ImePauseButtonLayoutTest` (XML pin id/ImageButton/72dp/weight/scale/ripple/tint/src); `PulseColorPolicyTest`/`PulseAlphaPolicyTest` updated.
- **Docs/mockup:** `CONVENTIONS.md` "The blink rule" (scope #304), `decisions/ime-field.md`, `pitfalls/ime-field.md`, `ARCHITECTURE.md`, `README.md` pulse line, `docs/design/ui/ime.html` (state dictation + paused, bar neutral, pulse/ring CSS). No version bump/no release/no screenshot run; `docs/FEATURES.md` deliberately only at issue closure (Owner Workflow); #156 gets the hint comment for the capture run (F8).
- **Owner check (open, `owner-verdict`):** light + dark; dictation ⇒ bar neutral, penultimate button red pulsing inner circle with ring; pause ⇒ calm foreground disc, no red; PROCESSING ⇒ ring with half-opaque foreground pulse (not clickable); IDLE ↺ visible in light mode; click/long-press unchanged.

## #216 — the IME floor is the window-relative ignoring-visibility nav inset (2026-12-16, implemented; closed on owner instruction, reporter retest pending)

- **What:** `ImeWindowInsets.paddings` takes a fourth source `ignoringVisibilityNav` (default
  `Insets.NONE`), `ImeWindowInsets.apply` reads it via
  `insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())`; per side
  `base + max(navigationBars visible, ignoring-visibility nav, displayCutout)`. No
  resource lower bound, no OEM guards, no SDK gate, still rebuilt from the XML base,
  insets unconsumed. `PolishedVoiceInputIME.applyImeWindowInsets` uses the extended `apply`
  and writes the deduplicated line as
  `insets sdk=… nav=l/r/b ignoreNav=l/r/b cutout=l/r/b base=l/r/b applied=l/r/b`.
  The new draw-hook diagnostic path `logInsetSources()` (from `onInputViewDrawn()`, first draw
  of each show — NOT `onStartInputView`, there `rootWindowInsets` is null before `mWindow.show()`)
  writes `insetSources sdk=… nav=… ignoreNav=… tappable=… mandatoryGestures=… systemGestures=…
  cutout=… rootInsets=<null|nav=…,ignoreNav=…> navHeightRes=<portrait>/<landscape>
  metrics=<skipped|unavailable|nav=…,cutout=…> base=… applied=…`. `currentWindowMetrics`
  (`metrics=`) is read only on demand (listener never fired or `applied.bottom <=
  base.bottom`); `rootWindowInsets` is an additional source, not a second listener. All
  diagnostic-only, `ImeLifecycleTrace` stays 200-line/best-effort.
- **Emulator matrix `Medium_Phone_API_35` (2026-12-16, release APK of this commit, each leg also
  cold start after `am force-stop` with a new pid — `insetSources` from the draw hook with
  **non-null** `rootInsets`):**
  - **Portrait / 3-button:** `insets sdk=35 nav=0/0/126 ignoreNav=0/0/126 cutout=0/0/0
    base=32/32/21 applied=32/32/147`; `insetSources … tappable=0/0/126 mandatoryGestures=0/0/126
    systemGestures=0/0/126 rootInsets=nav=0/0/126,ignoreNav=0/0/126 navHeightRes=126/126
    metrics=skipped base=32/32/21 applied=32/32/147`; screenshot: bottom button row completely
    above the 3-button bar.
  - **Portrait / gestures:** `nav=0/0/63 ignoreNav=0/0/63 applied=32/32/84`; `insetSources …
    tappable=0/0/126 mandatoryGestures=0/0/126 systemGestures=78/78/126 navHeightRes=63/63
    applied=32/32/84`.
  - **Landscape / 3-button:** `nav=0/0/0 ignoreNav=0/0/0 cutout=0/0/0 applied=32/32/21`;
    `insetSources … navHeightRes=126/126 metrics=nav=0/126/0,cutout=136/0/0` (on-demand probe fired,
    because `applied.bottom <= base.bottom`; exactly the display-wide value that is NOT padding input).
  - **Landscape / gestures:** `nav=0/0/63 ignoreNav=0/0/63 applied=32/32/84`; `insetSources …
    navHeightRes=63/63 metrics=nav=0/0/63,cutout=136/0/0`.
  - **API 34 leg (`Medium_Phone_API_34`):** no `insets` line (listener does not fire),
    `applied=32/32/21` = base; `insetSources sdk=34 … nav=0/0/0 ignoreNav=0/0/0
    rootInsets=nav=0/0/126,ignoreNav=0/0/126 metrics=nav=0/0/126,cutout=0/0/0 applied=32/32/21`.
  - **API 29 leg (`Medium_Phone_API_29`):** no `insets` line, `applied=32/32/21` = base;
    `insetSources sdk=29 … ignoreNav=0/0/0 rootInsets=nav=0/0/126,ignoreNav=0/0/126
    navHeightRes=126/126 metrics=unavailable applied=32/32/21` (compat fallback under API 30 is
    not a window-relative nav value, N12).
- **Tests:** `ImeWindowInsetsTest` 11 (new: ignoring-only 126, 63+63→63, landscape zeros→base,
  max-not-sum cutout/nav/ignoring, idempotence); `ImeInputViewInsetsTest` 18 (new:
  `@Config(sdk = [34, 35])` dispatch visible 0 / ignoring 126 raises `paddingBottom`, repetition
  does not grow, landscape zeros leave base, base returns; `@Config(sdk = [35])`
  service wiring `Robolectric.buildService` + `onCreateInputView` + `dispatchApplyWindowInsets`
  checks padding and `insets`/`insetSources` trace). Full suite forced: **1569 tests, 0 failures**
  (app 1190 with 12 skipped, core 324, analyzer 55), `lintDebug` "No issues found.",
  `assembleRelease` warning-free, `check-ui-mockup.py` + `check_ui_mockup_test.py` exit 0. No
  version bump (owner policy).
- **Open:** reporter retest on the Galaxy S23 (`Cheeks2184`) with the CI `build-<run>` APK (issue closed on owner instruction 2026-12-16; reopen on finding):
  `insets`/`insetSources` line from `ime-lifecycle.log`, screenshot with 3-button navigation,
  bottom row completely visible and all five buttons tappable; issue until then `owner-verdict`.

## #290 — Number fields are handed over (2026-12-15, implemented; device check open)

- **What:** New pure policy `FieldTypePolicy.acceptsDictation(inputType)` (class via
  `inputType and TYPE_MASK_CLASS`; `NUMBER|PHONE|DATETIME` ⇒ `false`, `TYPE_NULL`/`0` and
  `TEXT` ⇒ `true`, no package exception). `PolishedVoiceInputIME` remembers `fieldAcceptsDictation`
  in `onStartInput`; a number field posts `switchAwayFromDigitField()` via the
  main looper (one switch per number field; running take → `pauseTake("number-field")`
  without `markTouched()`, target via `currentDefaultImeId → resolveKeyKeyboardTarget →
  switchInputMethod`, no target ⇒ `numberField switch=none` silently, no
  `openKeyboardSettings()`). `AutoStartPolicy.entryAction` gained
  `fieldAcceptsDictation: Boolean = true` and returns `NONE` in every state when `false`;
  `onStartInputView` still returns and logs `dictation=blocked|allowed`.
  `fieldReadable()` reads `editorConnected() && fieldAcceptsDictation` (new seam
  `editorConnected()`) — Send on a number field holds (`heldDelivery held`, no
  `requestHideSelf`), `attemptHeldDelivery` gets `KEEP`. `openKeyboardSettings`,
  `resolveKeyKeyboardTarget` and `currentDefaultImeId` are `internal open` (test seam).
- **Effect:** binding on number/phone/date automatically hands the field over to the typing keyboard
  (one-way, bounce-back on manual switch back is defined); without a target Polished
  stays silent and starts nothing automatically (↺ starts deliberately). `TYPE_NULL` dictates
  unchanged. Own number settings fields also hand over (no package exception, Workbench
  raw field then shows the foreign keyboard until manual switch back). A held
  #207 result does not survive a successful switch — the teardown salvages into the
  clipboard (like the X).
- **Tests:** `FieldTypePolicyTest` (4), `AutoStartPolicyTest` (+4), `ImeNumberFieldSwitchTest`
  (7: target, no target, running take, real order, text field, `TYPE_NULL`, double bind),
  `ImeNumberFieldDeliveryTest` (5: hold, salvage at the text field, `TYPE_NULL` contrast, hold without
  target, teardown salvage with target). Target classes and full suite with `--rerun-tasks`
  forced green.
- **Docs:** `decisions/ime-field.md` (entry + precision notes at #277/#174 +
  "Also stored elsewhere"), `decisions/session-lifecycle.md` (#192 exception + reference),
  `pitfalls/session-lifecycle.md` (rule (e)), `pitfalls/ime-field.md` (reentrancy +
  teardown), `ARCHITECTURE.md`, `CONVENTIONS.md`, `DECISIONS.md`, `DOMAIN.md`,
  `FEATURES.md`, `README.md`, `docs/help.html`, `STATE.md`, `HANDOFF.md`, indexes.
- **Open:** owner device check — (1) phone number field ⇒ Polished gone, text keyboard there,
  no recording/message; (2) way back via a text field with manual switch back ⇒ dictation
  starts; (3) bounce-back in the number field; (4) date/time; (5) own settings number fields
  incl. Workbench follow-up; (6) normal text fields unchanged; (7) `TYPE_NULL` unchanged
  (incl. focus on a number field with keyboard closed — untested); (8) no target ⇒
  silent, take started via ↺ is held on Send, not inserted; (9) running
  take pauses and automatically continues after switching back to a text field of the same app.

## #287 — the short tap in the own Workbench raw field does nothing (2026-12-13, implemented; device check open)

- **What:** The click handler of `ime_workbench_button` returns early when
  `isOwnWorkbenchField()` is true (own `packageName` **and**
  `fieldId == R.id.workbench_raw`, read via `currentFieldId()`): only one
  `ime-lifecycle.log` line (`workbench-tap own-field state=…`), nothing else.
  `EXTRA_RESUME_NOW` is deleted from `WorkbenchActivity` (constant, field
  `handoverResumeNow`, read + `removeExtra` in `readHandoverIntent`, the
  resume branch in `continueTakeIfPending`, both KDocs); the N1 comment in the
  `StateChanged(RECORDING)` branch of the IME newly states the reason for
  `scheduleMicGuard()` (safety net for every RECORDING transition without
  `startIfPermitted()`/`runAutoStart(RESUME)` — today the ▶ button).
- **Effect:** In the own raw field the tap is a real no-op — no pause,
  no segment cut, no `newEntry()`, no resume, no intent, no
  feedback. Every other field (foreign app **and** the Settings text fields of the
  own app) runs the #282 hand-over unchanged; a field with
  `fieldId == 0` likewise (never swallow). Long-press (#286), PROCESSING
  `disabled` and `AutoStartPolicy`/`ImeStartDecision`/`LlmTargetPolicy` remain
  byte-identical.
- **Tests:** `ImeWorkbenchHandoverTest` 11 (7 → 11: the "own field" case
  replaced by three no-op cases RECORDING/IDLE/PAUSED, plus two contrast cases
  `stt_token` and `fieldId == 0`), `WorkbenchHandoverTest` 8 (the
  self-resume case replaced by "the hand-over leaves the take PAUSED and it
  ends as one entry"). Both classes forced with `--rerun-tasks`.
- **Docs:** `decisions/ime-field.md` (#287 entry + superseded note on the
  #282 bullet), `CONVENTIONS.md` (button row), `ARCHITECTURE.md`
  (`PolishedVoiceInputIME` row), `FEATURES.md`, `README.md`,
  `docs/help.html`, `DECISIONS.md`, `STATE.md`, `HANDOFF.md`.
- **Open:** owner device check — (1) dictate in the raw field, tap the button ⇒
  nothing, timer runs; (2) IDLE in the raw field ⇒ nothing; (3) ⏸, then button ⇒
  nothing, ▶ continues; (4) foreign app ⇒ Workbench opens, take continues there,
  one entry; (5) Settings field ⇒ hand-over as before;
  (6) long-press ⇒ only the hint.

## #286 — the long-press of the Workbench button shows the hint, not help (2026-12-13, implemented; device check open)

- **What:** `ImeHintPolicy.hintFor` gained the fifth branch
  `ime_workbench_button -> ime_workbench_hint`; the button now sits in the
  `attachPressHint` list of the IME like the four bottom ones. The
  `setOnLongClickListener` block (HelpActivity start + `pauseTake("gear-help")`)
  is deleted, the `HelpActivity` import with it. New string
  `ime_workbench_hint` = "Workbench — open your dictations" (family
  `ime_*_hint`, no `%`); `ime_workbench_desc` remains the
  contentDescription. Layout comment updated, no attribute change.
- **Effect:** Long-press shows the #88 overlay toast at the top edge and
  consumes; the `OnTouchListener` hides it on lift, the
  single tap continues to open the Workbench. No pausing, no
  state change — a running take keeps running. Help is reachable only via
  Settings → About (`HelpActivity` unchanged, `exported="false"`).
- **Tests:** `ImeHintPolicyTest` 4/4 (mapping + wording pin for the fifth
  hint, the `isNull()` pin of the #107 contract is replaced), `ImeWorkbenchHandoverTest`
  7/7 (the old help case is replaced by "shows the toast, starts nothing"
  plus "long-press during a take does not pause": `state == RECORDING`,
  `started` empty, no `cause=` line). Both classes forced with `--rerun-tasks`.
- **Docs:** `CONVENTIONS.md` (row "IME top-row button"), `DOMAIN.md`
  ("In-app help"), `decisions/ime-field.md` (#286 entry),
  `decisions/foundations.md` (superseded note on the #107 entry),
  `README.md`, `docs/help.html` (sentence + demo button now Workbench),
  `docs/FEATURES.md`, `docs/design/ime-workbench-icon/README.md`.
- **Open:** owner device check (long-press without a take ⇒ only toast; during
  a recording ⇒ timer keeps running, no "Paused", no Help; Settings →
  About → Help opens help).

## #283 — icon round 2: nine workshop variants, the owner chooses C (tray) (2026-12-12, implemented, C active)

- **What:** nine new variants in three families, three **constructions** each
  (not three stroke widths): **F** crossed tools (`f1` hammer +
  wrench 90°, `f2` wrench + pliers 55°, `f3` outline
  1.6), **G** vice (`g1` open from the front, `g2` closed, `g3`
  from the side), **H** workbench from the side (`h1` wide with cross-brace, `h2`
  narrow with lying hammer, `h3` with two drawer fronts). Each
  `variant-*.svg` (source, standalone in the browser) and
  `ic_workbench-variant-*.xml` (drawable) under
  `docs/design/ime-workbench-icon/`.
- **Gallery:** `preview.html` grouped by family (round 1 A–E, round 2
  F/G/H), `comparison-f/-g/-h.png` at 24 dp and 36 dp, light and dark, with
  confusion row. The CSS bug of round 1 (Android `#AARRGGBB` literal
  is read as *transparent* in the browser) is fixed; the old
  `comparison.png` remains unchanged.
- **Choice:** criterion 4 had chosen A — the Workbench *is* the MRU stack
  of dictation pages; tools and furniture say "Werkstatt", not "deine
  Diktate". **The owner preferred C (tray) after the gallery
  (2026-12-12)** — "Ablage der Diktate" instead of "Stapel" — and
  swapped `app/src/main/res/drawable/ic_workbench.xml` (path identical to
  `ic_workbench-variant-c.xml`, `android:tint` added; `assembleRelease` and
  `:app:testDebugUnitTest --rerun-tasks` 1147/0). Strongest newcomers remain
  `f1` and `h1`; readable at 24 dp from round 2: `f1`, `f3`, `h1`, `h3`,
  while `f2` and the whole G family lose their details (`g2` becomes a block
  without visible seam).
- **Checks:** 18 new files well-formed, 24/24 viewport, exactly **one**
  `<path>` per drawable, one fill colour, no `<rect>`/`<ellipse>`, no feature
  under 1.5 units after fit scaling; swap probe 4× `assembleRelease`
  green; `:app:testDebugUnitTest --rerun-tasks` 1147/0 (7 skipped). No
  product code touched. Render tool: `cairosvg` installed to `/tmp`
  (no `rsvg-convert`, no `inkscape`, no `xmllint` on claw; `pip --user`
  fails on PEP 668).
- **Open:** the owner's view of the gallery. The swap remains one `cp` line
  (README, section "Switching a variant").

## #282 — Workbench button instead of gear; the take moves along (2026-12-12, implemented; device verdict 2026-12-13 — 10/11 green, closed; long-press change follows as #286)

- **What:** `ime_settings_button` → `ime_workbench_button` (layout
  `ime_voice_input.xml`, 36 dp, `ic_workbench`, `ime_workbench_desc`); the
  click pauses at RECORDING (`workbench-handover`) and starts
  `WorkbenchActivity` with `EXTRA_CONTINUE_TAKE` (at IDLE without extra, quiescent).
  `VoiceSessionController.retargetPause(pkg)` (PAUSED only, meta-only, no-op in the
  own package) + `WorkbenchActivity.continueTakeIfPending()` (consume extra first,
  then state: PAUSED/RECORDING ⇒ retarget + `newEntry()` +
  optional direct resume; IDLE/PROCESSING ⇒ quiescent). `singleTop` +
  `onNewIntent` (`setIntent`), `scheduleMicGuard()` additionally in the
  `StateChanged(RECORDING)` branch (N1). No `markTouched()` (Z11).
- **Deleted/moved:** `switchInputMethod`/`SettingsActivity` from the
  button path (Settings only Workbench header), `ic_settings` remains as a file
  (unreferenced in the IME), `ime_settings_desc` removed.
- **Icons:** `docs/design/ime-workbench-icon/` — five variants (SVG +
  VectorDrawable), A chosen first and replaced by C on 2026-12-12, README with criteria and `cp` swap; active
  `res/drawable/ic_workbench.xml` (24 dp, one fill colour, tint at the usage site).
- **Tests:** `ImeWorkbenchHandoverTest` (6), `WorkbenchHandoverTest` (8),
  `VoiceSessionControllerTest` +2, id changes in `ImeBlinkScopeTest` /
  `ImeHintPolicyTest`; target classes forced green, full run measured against the
  forced run of 2026-12-12: 1526 tests, 0 failures (app 1147, of which 7
  skipped; core 324; analyzer 55), lint "No issues found", release
  warning-free, swap probe (V12) green.
- **Open:** owner device check (checklist in the plan: quiescent entry, take
  with ~4 s in a foreign field, Send ⇒ one entry, paused take, the tap in the
  own raw field — since #287 it does nothing there —, long-press help, icon in the
  dark bar). Checkpoint 6 (< 7 s) only binding
  after #281. `state/session-lifecycle.md` untouched.

## #277 — Send closes the keyboard; the #177 park is deleted (2026-12-12, `44390ec` — CLOSED, owner verdict on device: "es funktioniert eigentlich alles sehr sehr gut")

- **What:** `handleCompletedSuccess` hides after a clean insert via
  `requestHideSelf(0)` — no `switchInputMethod`, no `windowHide` — when
  `inserted && messages.isEmpty()`. A held result (#207) and every
  rescue (#186) keep the keyboard, because their message lives in the
  former IME toast host in the IME window and dies with it (superseded by #333). New trace line:
  `postSend hide chars=… partial=…` or `postSend keep inserted=… messages=…`.
- **Deleted:** `service/PostSendParkingPolicy` + `PostSendParkingPolicyTest`,
  the IME flag `postSendParked`, the auto-start gate in `requestAutoStart`, the
  `FIELD_CHANGED`/`DISMISSED` cancellation, `applyParkingEvent` and the
  `RebindChurn.UiSignature` entry (the signature has two fields again:
  `state` + `llmForcedOff`).
- **Device finding (2026-12-12, OnePlus 7T, `owner-verdict`):** all checkpoints
  good — Send hides the keyboard immediately, re-entry records fresh
  or resumes, and in **flight mode** the IME stays closed and **no text is
  lost**, even without the rescue-to-Workbench checkbox. New observation: the
  FGS message "Processing voice input…" survives Send — resolved as #280.
- **F5:** if `onStartInputView` decides `NONE` because the microphone permission
  is missing (`IDLE` + `!hasMicPermission()`), the IME shows exactly one message
  (`R.string.ime_mic_blocked`) — the same line as the microphone abort. It
  sits AFTER the outcome switch so a rotation FREEZE does not repeat it; `NONE`
  for another reason (RECORDING/PROCESSING) stays silent.
  No new string resource, no layout change.
- **Tests:** `ImeCompletedHandoverTest` 8→12 (hide pins incl. redelivered,
  F6 resume behind the send hide, F6 counter-check foreign app, F5 message +
  counter-check with permission, rescue keep), `ImeHeldDeliveryTest` 7 (the hold
  never hides, the readable send hides), `ImePauseEntryTest` 17 (rebind without
  dismissal records), `ImeNoTakeBarTest` 3, `RebindChurnTest` 11. Suite green,
  lint clean, release warning-free.
- **Owner check (open, nine points in the issue):** Send ⇒ keyboard away; field tap
  ⇒ immediately records; paused take of the same app ⇒ `RESUME`; foreign app ⇒
  fresh recording; offline/rescue ⇒ keyboard stays + one message;
  Workbench raw field quiet; rotating after Send inserts exactly once;
  accepted re-show (`postSend hide …` + `action=FRESH_START|RESUME` in
  `ime-lifecycle.log`); microphone denied ⇒ empty bar + message.

## #232 — IME redesign: preview at the very top (grow + scroll), only the action bar blinks, colour gradient instead of alpha (2026-12-01, `d9b10e7` — #232 closed; the blink/palette contract has since been built on several times, see #238 and #270)

**Scope superseded 2026-12-19 by #304:** since #304 only the inner circle of the pause button pulses (static ring); the bar stays consistently neutral.

- **What:** three units in one commit. **(a) Layout:** the transcript sits AT THE VERY TOP (above `ime_row_top`, which remains above `ime_row_buttons`; the former toast strip #222 is superseded by #333). **(b) Grow + scroll:** the TextView (no more `maxLines`) lives in `service/MaxHeightScrollView` — the platform `ScrollView` has no `setMaxHeight` (that belongs to `ProgressBar`); cap = half of the remaining space (`ImeTranscriptHeightPolicy`, pure; fixed lines measured on demand — no layout race at first show/restore/rotation); `fadeScrollbars=false` + permanent thumb (`ime_scrollbar_thumb`); auto-scroll to the newest end via a layout-change listener (parameter 5 = the NEW bottom — a `post` reads stale heights, `scrollTo` clamps). **(c) Blink:** only the action bar blinks; config bar + transcript static red in RECORDING, PAUSED pins everything neutral; the night "pink" `#FF8A80` deleted, palette `#D50000` light / `#FF1744` night. **The blink is again an alpha pulse SINCE THE OWNER OBJECTION (2026-12-01, `8835a6f`) (0.3↔1.0, sine #87) — the colour stays static; the #232 colour-wave excursion (`PulseColorPolicy.blink`/`PulseLevelPolicy`) is revoked, the rule is in CONVENTIONS.md ("The blink rule").**
- **Tests:** suite forced green (`test lintDebug --rerun-tasks`), lint 0, release compile warning-free. New: `ImeBlinkScopeTest` (3 — now alpha semantics), `MaxHeightScrollViewTest` (3, synthetic children — Robolectric measures EVERY text equally tall, see `pitfalls/testing.md`), `ImeTranscriptHeightPolicyTest` (3), +4 `ImeTranscriptTest` (order, cap arithmetic via `maxHeightPx`, end scroll via `setMinHeight`, flush clearing), `PulseColorPolicyTest` (static switching decision), `PulseAlphaPolicyTest` (target + sine, restored).
- **Owner check (open, checklist in issue #232):** order; growth to ~half the space; then scrolling; config bar static red, only the 5 buttons blink; at blink trough rich red; pause → completely red-free; field empty until Send; power button during dictation → 30 s → timer continued (mic FGS carries the dictation across standby — no code, deliberate).
- **Release:** installed on the A03 (`R7SRB06XF5K`) ("Installed on 1 device."); **2026-12-01: the first two owner findings implemented (`977f5b0`), release installed in-place on ALL THREE devices** (OnePlus + Pixel + A03). Findings: (1) the transcript carries the NEUTRAL reading colour in EVERY state — "calm" means reading colour, not reading red; only the config bar carries the static red (`applyAlpha` sets `transcriptView` to `base`, pin in `ImeBlinkScopeTest` flipped). (2) the trash empties the transcript IMMEDIATELY — in the flush handler after the #228 repaint explicitly `transcriptView?.text = ""` (user action beats the render throttle); state remains RECORDING, the preview stays visible and empty, the next display tick of the FRESH session fills anew (stale ticks impossible — the worker is stopped+joined in `flush()`). Pin: `the trash empties the transcript immediately - a fresh take starts blank` in `ImeTranscriptTest`; suite forced green, lint 0.

## #231 (wave 3) — the controlled teardown: the composing machinery is removed (2026-11-29, `320694f` — CLOSED, owner device check pending)

- **What:** Epic #227 ("IME contract C — only Send commits"), wave 3 — the pure deletion wave. Deleted with tests: `service/LivePreview.kt` complete (`LivePreview`, `LivePreviewReconcile`, `LivePreviewTerminal`, `StreamOutcome`), `reconcileLivePreviewAtBind` / `attemptRecomposeAtBind` / `abandonLivePreview` plus selection restore, the display-tick composing path, the terminal classification (the three preview toasts `ime_raw_kept`/`ime_polished_copied`/`ime_stream_incomplete` plus strings are gone), `logStreamAppend` (+ `InsertionReason.STREAM`), the `insertion.json` preview fields (`logInsertion` stays), `Event.Completed.streamed/streamOutcome`, `VoiceSessionController.livePreview`, `selectionSnapshot`/`selectionCaptured` and the now-inert `imeLivePreview` settings wrapper (no reader left; the pref key of old instances stays inert, #175).
- **The single delivery path:** Send → field readable ⇒ `insertResultText` (`commitWithSpacing`), field unreadable ⇒ held delivery (#207) — the readability check of the old `UNREADABLE` branch is now the only terminal path and covers every Send. The three `handleCompletedSuccess` suites now pin the readable world (`fieldReadable() = true`), `ImeHeldDeliveryTest` the unreadable one.
- **The transcript survives:** `Event.DisplayChanged` feeds the bar unchanged via the standalone `transcriptEnabled` gate (#230); `ImeTranscriptTest` pins `composingWrites == 0` via the `EditorPort` seam (which stays untouched per the spec keep-list — `setComposingText` has no production caller anymore, the two grep hits in `EditorPort.kt` are KDoc + the uncalled adapter).
- **Tests:** suite forced green (1160 tests, `--rerun-tasks`, 0 failures), `lintDebug` 0; `grep livePreview` in `src/main` → NO MATCHES. `ImeHeldDeliveryTest`'s brittle 3-toast count (reshow-chain timing artefact of the old machinery, HEAD doesn't even prove deterministically) was reduced to the substance (clipboard + newest toast text).
- **Owner check (open):** install release `320694f` on next USB visit (no device was connected). Dictation in Markor → field stays EMPTY, only the bar grows; Send → immediately final in the field; ⌫/trash deletes immediately.

## #230 (wave 2a) — Send is the only commit: `ime_live_preview` default OFF, transcript on its own gate (2026-11-29, `ca635d9` — CLOSED 2026-12-12 in the collective verdict)

- **Behaviour:** a fresh installation NEVER writes into the target field — the composing region (#205) stays closed, Send commits EXACTLY the polished text once via today's fallback path (`before == null` → `commitWithSpacing` → `InsertionSpacingPolicy` → `commitText`). The #229 transcript grows unchanged in the bar: the new controller flag `transcriptEnabled` (`!shared && imeTranscript`, once per session at the `beginRecording` seam) carries its gate, decoupled from `livePreview.enabled`. The Advanced checkbox entry for the field preview is DELETED; the pref key `ime_live_preview` stays inert (#175). The #205 clear/reconcile machinery remained in code (inactive) and was deleted in wave 3 (#231, `320694f`).
- **Tests:** `SettingsStoreTest` (default-OFF pin), `ImeTranscriptTest` +`the transcript survives the live-preview default off` (`composingWrites == 0`, transcript visible), `VoiceSessionControllerSecondaryTest` +`the IME's own session opens the transcript gate with the preview off`; the #205 kill-switch suite remains unchanged green. Suite forced green, `lintDebug` 0.
- **Owner check (open):** dictation in Markor → field stays empty → Send → EXACTLY the polished text sits once in the field.
- **Follow-up:** the transcript kill-switch only takes effect at the next session (read-once); restored takes show no transcript (#229 coupling) — wave 3 (#231) left both behaviours unchanged (read-once reflects the #205-D1 pattern; the restored-take gap is documented).

Moved out of `STATE.md` in #206; sections are verbatim, newest first. The current status line, focus and pending items stay in `STATE.md`.

## #229 — wave 1: the transcript in the keyboard bar (2026-11-29, `57a8484` — CLOSED 2026-12-12 in the collective verdict)

- **What:** Epic #227 ("IME contract C — only Send commits"), wave 1. The
  **transcript** is the growing dictation text in the keyboard bar — it
  **reflects** the take, it does not deliver it: it comes with the recording,
  goes with the keyboard, and leaves nothing in the target field. Only Send commits.
  Wave 1 only ADDS the bar: the composing preview (#205) remains,
  its teardown is wave 2a/W3, and the `imeLivePreview` default is
  not changed here.
- **Layout:** new TextView `dictation_transcript` in `ime_voice_input.xml`,
  between `ime_row_top` and `ime_row_buttons` (no second overlay — the
  bar grows taller as long as a take exists, and collapses at IDLE).
  Default `GONE`, `maxLines=3` + `ellipsize=start` (conservative base height;
  fine-tuning height/scroll later on device with the owner). Text colour
  `@color/recording_text_primary` like all siblings in this layout — the
  `@color/text_*` selectors are not rule-3-conformant as layout reference
  (`text_primary` is a `res/color/` selector without `<color>` entry in the
  palettes, XmlColorPolicyTest rule 3 would go red); no raw colour literals.
  The `ImeWindowInsets` padding logic (#157/#216) continues to affect only `ime_root`.
- **Data source:** the existing `Event.DisplayChanged(text, markers)` tick.
  The IME handler (`handleDisplayChanged`) writes the event text into the
  transcript view (`updateTranscript`) BEFORE the stream guards — the transcript
  therefore also survives a `stream.aborted` (it reflects the take, not
  the field). `<pending>` markers stay visible (display-only).
- **Render throttle:** content updates BYPASS the #118 throttle (like
  `recTick`) — direct `setText` per tick, NOT in the churn-timed
  `applyUiState`. Only the GONE/VISIBLE visibility hangs on `applyUiState`
  (pure function of state + gate + kill-switch, covered by the #118 signature schema).
  `updateTranscript` additionally watches the real controller state: only
  RECORDING/PAUSED write — a trailing PROCESSING drain tick cannot refill the
  hidden view. Hiding CLEARS the text — a fresh take never shows the old text.
- **Visibility matrix:** RECORDING VISIBLE, PAUSED VISIBLE, IDLE GONE,
  PROCESSING GONE (pinned in `ImeTranscriptTest`).
- **Gate (IME-own sessions):** in wave 1 the gate hangs on the session-start flag
  `livePreview.begin(!shared && imeLivePreview)` (`livePreview.enabled`) —
  a keyboard-less `startShared()` caller (RecognitionService, #82) gets
  no transcript. Known wave-1 coupling (deliberate, required by the spec —
  "keep it clean", until wave 3 builds the standalone
  `transcriptEnabled` flag): as long as the field preview was OFF at session start
  (`imeLivePreview` OFF), there is also no transcript; and a
  RESTORED take (process death → `restore()` → `resume()`) never saw a `begin`
  — no transcript for the restored residual recording.
- **Kill-switch:** `SettingsStore.imeTranscript` (key `ime_transcript`, default
  ON), read per tick/repaint; Settings entry in Advanced (checkbox + hint)
  via the `SettingsDraft`/`SettingsValidation` mechanism, analogous to the
  `ime_live_preview` entry. OFF → transcript GONE, only timer. No migration
  of the old `ime_live_preview` key (inert, precedence #175).
- **Pulse:** `applyAlpha` pulls the transcript into the bar's text-colour family
  (`transcriptView?.setTextColor(color)`) — device-tunable.
- **Tests:** new `ImeTranscriptTest.kt` (7 Robolectric tests: routing with
  counting fake editor — text is in the view, NO additional
  `setComposingText` call from this path; visibility matrix with REAL
  controller states via the restore snapshot seam, because `applyUiState` reads
  `controller.state` — a synthetic `StateChanged` cannot draw them; kill-switch OFF;
  shared gate; markers visible; clear on hide) +
  2 `SettingsStoreTest` (default ON, round-trip). Suite 1216 green
  (`--rerun-tasks`), `lintDebug` 0. Release `57a8484` installed on the
  Pixel 10a (`68251JEA307489`); OnePlus (`f6de166c`) and A03
  (`R7SRB06XF5K`) not connected — reinstall on next USB visit.
- **Owner check (in issue #229):** dictate in Markor → field stays
  EMPTY, the transcript grows in the bar; a gap stays visible
  while a fragment is ailing; kill-switch OFF → only timer; rotation →
  transcript stays.

## #228 — the trash immediately shows 0:00 (2026-11-29, `52aba27` — CLOSED 2026-12-12 in the collective verdict)

- **Finding:** after the flush (trash) the timer kept showing the discarded
  duration — additionally frozen in PAUSED, because no tick runs there.
- **Cause:** `controller.flush()` keeps the semantics (RECORDING remains
  RECORDING, PAUSED remains PAUSED), the emitted `StateChanged` therefore carries
  an UNCHANGED UI signature and fell under the #118 render throttle — no
  repaint, the timer showed the old duration.
- **Fix (`52aba27`):** in the flush handler (`PolishedVoiceInputIME.kt` ~390–413)
  after `controller.flush()` invalidate the UI signature
  (`invalidateUiRender()` + `applyUiState()`) — a deliberate user action
  beats the render throttle, the same principle as pause/resume (#218). Both
  states read 0:00 immediately. The flush semantics are unchanged: flush starts
  nothing, changes nothing — the state stays.
- **Tests:** new `ImeFlushTimerTest.kt` (2 Robolectric tests at the
  `ImePauseEntryTest` seam).
- **Owner check (in issue #228):** parked take at 1:23 → trash →
  immediately 0:00; resume counts from 0; running dictation → trash → continues
  from 0:00.

## #219/#222 — owned toast strip in the IME window (2026-11-28, `7bcbcca` + `9bb3cb9`) — superseded by #333

- **The strip is DOCKED (superseded by #333):** `ToastStrip` is the first child of `ime_root` — the
  IME window does the anchoring, NO screen math in the IME (otherwise the strip drifts
  with keyboard height/insets/orientation). It is `GONE` when idle — the layout stays
  byte-identical to pre-#222 as long as no toast is running.
- **`Toasts` registry keyed by calling context:** `show`/`short` render via the host
  of the context (IME strip or Workbench overlay), otherwise platform fallback
  byte-identical (the Settings screens are unchanged). The one-toast-alive invariant
  spans strip and platform — `cancelMessage` also cancels the strip.
- **Attach window (review fix `9bb3cb9`): the host is registered EXACTLY as long as the
  input view is visible** — attach in `onCreateInputView` + per `onStartInputView`,
  detach in `onFinishInputView` and (first) in `onDestroy`; a toast without a visible
  input view goes to the platform fallback (the #207 held-delivery toast would otherwise
  be lost in the invisible strip). A newly created input view orphans the old
  strip tree — the old host is detached first.
- **Colours:** strip `#E6212121`/`#F0F0F3` in BOTH palettes (platform toast look,
  dark pill + light text in light and night; XmlColorPolicy rule), contrast ≥ 9:1.
- **Owner check (part of #219/#222):** toasts appear over the lower half of the
  screen (~60 %), over the keyboard and in the Workbench, not at the bottom
  edge; without a visible keyboard (e.g. toast after field switch) the
  platform toast comes in the usual place.

## #213 — recording red CORRECTED: red TEXT only during dictation, background never (2026-11-26, `63e2a52` — #213 closed, owner verdict was present; **the alpha pulse of the colour is since #232 a gradient between opaque reds — the palette above is replaced**)

- **Owner finding on the first wave:** the statically red `recording_overlay`
  on the layout root stayed on in EVERY state — also paused ("sehr
  unerwünschtes Artefakt"), and together with the row pulse it read
  like a pulsing red background. Misunderstanding in the plan conversation:
  the red belongs to the TEXT, never to the background; "the background is left
  alone".
- **Fix (`63e2a52`):** `recording_overlay`/`recording_text_primary`/
  `recording_icon_tint`/`recording_divider` are reset to the neutral values before
  the red attempt (white bar in light, black in night).
  The TEXT is red throughout the ENTIRE dictation (only the
  alpha keeps pulsing 0.3↔1.0) — owner decision against the
  wave mix (peak neutral, trough red), the lerp mix was dropped.
  `PulseColorPolicy.target(state, base, pulse)` is now a pure
  state switching decision: RECORDING → red, ALL other states →
  neutral base (owner explicitly demanded: "wenn das Pulsieren zu Ende ist,
  ist auch die Schrift nicht mehr rot"). The pin run via
  `setFlashing(false)` → `applyAlpha()` implements this — no more freezing.
- **Pulse red re-tuned for red text on neutral ground:**
  light `#C62828` (strong on white), night `#FF8A80` (light on black) —
  fine-tune on device. `PulseColorPolicyTest` pins: RECORDING → red,
  every other state → base.
- **Owner check (part 2 of #213, corrected):** during dictation black/white
  bar with RED pulsing text; when paused no red remnants anywhere —
  background neutral, text normal.

## #211 — the LLM checkbox shows the effective state (2026-11-26, CLOSED — owner verdict)

- **What:** Owner finding: in the Workbench context the LLM checkbox is correctly
  disabled (#168), but kept showing the **global** state — with the LLM globally
  active it stayed **checked**, although the dictation delivers raw.
  Misleading: the box claims a polish that never happens. The old
  #168 rationale ("unchecked-but-enabled would claim a setting that is still pending")
  no longer applies, because the box is in the own context
  precisely DISABLED — it may honestly show the effective state.
- **Fix (`46761a3`):** `refreshQuickSettings()` sets
  `llmCheckbox?.isChecked = !llmForcedOff && !settings.rawMode` — effectively unchecked in the own
  context, the global state in foreign apps. Write protection is untouched: listener guard (`llmForcedOff`) +
  `silenceLangListener` still prevent any write access to
  `raw_mode`; `updateLanguageEnabled()` does not change its behaviour
  (`llmForcedOff` disables the spinner anyway).
- **Tests:** `ImeLlmTargetTest` — the "shows the global state" pin is
  flipped (own app: `isChecked == false`, disabled, dimmed); new: a
  rebind into a foreign app restores the global state
  (checked, enabled, full alpha). Suite forced green + `lintDebug` 0.
- **Owner check (DONE 2026-11-26):** (1) Workbench with global ON → checkbox grey + OFF,
  dictation raw; (2) foreign app (Markor) → checkbox active + ON, LLM polishes; (3) after
  Workbench dictation back in a foreign app → global setting visible again. Release was
  installed on both devices (OnePlus `f6de166c`, Samsung A032F); owner closed the issue.

## #210 — landscape never goes fullscreen (2026-11-25, implemented — CLOSED 2026-12-12, owner verdict on the 7T: "das mit der rotation passt")

- **What:** Owner findings in landscape: (1) "only the edit field with a stupid
  Done button", (2) the raw field looks **white** in the dark theme. Both the same
  cause: `InputMethodService`'s default `onEvaluateFullscreenMode` returns
  true in landscape ⇒ the platform puts its fullscreen extract editor over
  the app (Done button; OxygenOS renders the extract field light in dark too).
- **Fix (`246a22b`):** `PolishedVoiceInputIME.onEvaluateFullscreenMode()`
  overridden, **unconditional false** — the voice bar remains in every
  orientation a bar above the target field (D10). Never done by configuration:
  the IME is a bar, not a keyboard layout.
- **Tests:** new `ImeFullscreenModeTest` pins false for both orientations
  (a later "fullscreen would be nice in landscape" thought must first argue with
  this test).
- **Owner check (part 2 of #210):** dictate in landscape → the voice bar
  appears, no extract field, no Done button, no white field.
- **Classification:** no new defect — this platform default had been active since
  the IME's creation (#43), it was just never used in landscape.

## #205 — the live preview in the text field (2026-11-25, implemented, device matrix open)

- **Channel:** the dictation grows during transcription via the composing region in the target field (`setComposingText`), one display tick per finished fragment — **no additional STT/LLM request** (D2). The terminal step stays frozen: abort compose → classify → today's path (`commitWithSpacing` → `InsertionSpacingPolicy` → `commitText`).
- **App-wide state (the core invariant):** `VoiceSessionController.livePreview` lives next to the app-wide controller, never on the IME instance. After a rotation the new instance receives `Completed(redelivered=true)` via `attach`; without the shared state it would blindly insert into a field that already holds the raw text — the forbidden duplicate (I5). Events are not repeated, so the new instance reads the state synchronously.
- **Editor seam:** `EditorPort` (`textBefore/textAfter/commit/setComposing/finishComposing/selection/setSelection`) + `InputConnectionEditorPort`. The `insertResultText` override seam remains for the four existing Robolectric classes; the new tests run a `FakeEditor` model that implements `setComposingText` as **replacing** the region (exactly the semantics the policy reasons about).
- **Reconciliation at bind (D3):** `onStartInput` (not `onFinishInput` — that is missing on nav-bar close and `restartInput`). Three window cases: `B` → full P again, `B + K` → only the delta, otherwise abort. **One deliberate deviation from the table in D3:** `B + P` is treated at bind as **committed** K = P (nothing is composed), because the platform commits at every field end; the "composition survived" line applies to the tick on the live connection, where `B + K + sent` allows replacing the region.
- **Terminal cascade (D4):** E (`B` → `CLEARED` → insert Q; `B + P` → `COMMITTED_BY_APP` → nothing + Q to the clipboard + `ime_raw_kept`) → B (verified prefix K, cursor directly behind it → append raw suffix `P without K`, markers stripped, `SUFFIX_APPENDED`) → A (`MISMATCH` → nothing, Q to the clipboard, own wording `ime_stream_incomplete` — `ime_raw_kept` would be a lie). Never delete, never guess a polished suffix.
- **Non-delivering paths (I1):** cancel/X, flush, STT error, parked PAUSED, mic guard clear the composition on the connection that streamed, and restore the selection snapshot (only as long as the before window still matches; otherwise snapshot to the clipboard + `ime_selection_restore_failed`, in the SAME toast as the error reason).
- **Selection snapshot (D6):** `getSelectedText(GET_TEXT_WITH_STYLES)` + range from `getExtractedText`; **B is shortened by the selected text**, because the first compose write replaces the selection — without this shortening the restore guard would never match. No selection (normal case cursor) ⇒ `selectionUnreadable`, streaming continues anyway.
- **Markers:** `FragmentTranscriber.PENDING_MARKER = "<pending>"`, **one per contiguous gap** of finally failed fragments; `displayText()` is the display join, `snapshot()` (the delivery join) stays marker-free (I7).
- **Diagnostics:** `insertion.json` gets per append `reason=STREAM` with `surface/length/sameField/pendingMarkers`, the terminal record `streamed`, `streamOutcome`, `streamAborted`, `reconciled`, `selectionUnreadable`; `ime-lifecycle.log` writes `livePreview ...` lines (tick abort, `reconciled`, `terminal outcome=…`).
- **Kill-switch:** `SettingsStore.imeLivePreview` (`ime_live_preview`, default ON), read at session start; OFF ⇒ zero composing writes, byte-identical to before.
- **Only the own IME session streams:** `beginRecording(shared)` does not even activate `livePreview` for `startShared()` (RecognitionService, #82) — a keyboard-less caller has no own field, its transcript must not grow into the currently focused field.
- **Device finding and fix (OnePlus 7T, 2026-11-25, `8fcc84b`):** the owner dictated into the Workbench field — only the **first** fragment appeared, then the display froze until Send (the polished full-text insert). The cause was the constant 64-character window probe (see PITFALLS `pitfalls/ime-field.md`): the composition (534 characters) outgrew the window, every tick from the second on aborted (`abort tick reason=window provisional=1122`, then `terminal outcome=CLEARED`); `stt-text.json` identified the suspected punctuation/whitespace as a misdiagnosis (`chunkLengths` + join spaces = `textLength`, no drift, `markers=0`). Fix: `LivePreviewReconcile.windowLength`/`windowLengthForBind` + `LivePreviewTerminal.windowLength` dimension the probe from B + K + sent or B + P; `decide`/`classify` find the B boundary by search (context left of B tolerated, right of B only a prefix of P); the abort lines carry `window=<len> tail=<24>`. The selection-restore fingerprint check deliberately keeps the broad 64-window (conservative: restore fails rather → clipboard fallback; an exact length probe would be a false positive on empty B). +5 tests (long composition > 64, context left of B at tick and bind, probe lengths, terminal with long P), suite + `lintDebug` green.
- **Tests:** +17 `ImeLivePreviewTest` (kill-switch, ticks, terminal matrix incl. marker strip, bind matrix, instance death → classification instead of blind insert, error clear + selection restore incl. failure, unreadable field), +18 `LivePreviewPolicyTest` (reconcile/terminal matrix pure), +2 `SettingsStoreTest`, +3 `FragmentTranscriberTest` (display join, one marker per gap, tick callback), +2 `VoiceSessionControllerSecondaryTest` (only the IME-own session activates the state). 1043 → **1085**.
- **Composition loss after unbind — documented + guarded re-compose (#207, workstream 3, 2026-11-25):** after EVERY unbind/rebind mid-take (gear detour, pause rebind burst, keyboard switch) the platform commits the composition (`onFinishInput` → `finishComposingText`, AOSP default); the bind reconcile then found `reconciled committed=934 composed=0` and composed nothing — the provisional text rendered WITHOUT underline until the next fragment arrived (with a paused take: for the whole pause). **That is platform behaviour, not a preview bug** — documented at the reconcile in `PolishedVoiceInputIME`. Owner decision "both": the bind now additionally attempts a **guarded restoration** of the composing region when the stream is active, sits behind the `imeLivePreview` kill-switch, works on the live connection of the OWN field (the field guard at the top of the reconcile) and the field holds exactly B + P committed per window probe. Sequence **read → delete → read-back → compose**, so that a mismatch can never mangle the field: (1) the probe read of the reconcile verifies B + P exactly — the delete therefore targets exclusively our own text; (2) `deleteSurroundingText(P.length)` is a REQUEST; (3) the read-back BEFORE every write goes through the same bind `decide` machinery — only a read-back that shows B intact and EMPTY behind the cursor may write `setComposingText(P)`; (4) every deviation aborts BEFORE the compose write: delete refused (field byte-identical B + P) ⇒ today's behaviour as fallback (committed, no composition, `abort re-compose reason=delete-refused`), delete incomplete/into B/unreadable ⇒ `aborted=true` + `abort re-compose reason=window`, the terminal classifies the real field. Log marker of the successful restoration: `reconciled committed=0 composed=<P> recomposed=true`. Consequence: in raw mode Send takes the CLEARED path after the restoration (field holds our composition) instead of COMMITTED_BY_APP — the clipboard copy twin is gone, the field ends with exactly Q. Tests in `ImeLivePreviewTest`: restore without duplicate, restore grows with the next fragment, delete-refusal fallback, unreadable read-back abort, partial-delete abort; the incident twins (identical/polishing delivery) followed the new bind behaviour.

**#193 shipped 2026-11-24** (lint backlog at zero): the 77 entries of `app/lint-baseline.xml` are worked off and the file is **deleted** — 71 real fixes (`UseKtx` → `prefs.edit { }`, dead resources gone, `importantForAutofill="no"` on the endpoint/token fields, `<plurals>`, legacy launcher PNGs deleted instead of repixelled, `mipmap-anydpi-v26` → `mipmap-anydpi`, `<monochrome>` layer) and 6 documented exceptions (`ClickableViewAccessibility`, `MissingPermission`, `InflateParams`, `SetJavaScriptEnabled` inline; `InsecureBaseConfiguration`, `Overdraw` as commented ignores — the permissive cleartext is a documented decision, the overlay is 90 % opaque **by design** under an activity theme three screens share). `warningsAsErrors = true`; `XmlColorPolicyTest` rule 6 is inverted — a re-appearing baseline now fails the suite. Decomposed into #194 (Kotlin), #195 (resources/layouts), #196 (icons/config), #197 (the cut-over), all closed (2026-11-24, parent closed after the children).

**#198 / #199 shipped 2026-11-24** (two test-suite defects the gates exposed, both real): #198 — the app's JVM-global crash handler ends in `System.exit(2)`, so one uncaught throwable on a background thread killed the whole test fork silently; the throwable was real (`PCM range […] beyond buffer (0B)`: `flush()` truncated the spool under the reading fragment worker). Fix: worker stopped+joined before truncation, no throwable escapes the worker/capture thread, a capture failure parks PAUSED instead of crashing, the handler logs before exiting, `CaptureThreadGuard` in the live-take tests. #199 — `VoiceSessionControllerTest > flush in PROCESSING is a no-op` flaked under load because the live-vs-batch path depends on a fragment having been committed; it now drives the case from a restored snapshot. **#200 is closed (2026-11-24)**: the cause was not a deferred `apply()` but the app's startup maintenance thread reading `evidenceRetentionSeconds`, whose getter materialised the debug default `2592000` into the prefs — the getter is now a pure read (see the #200 section).

## #174/#175 — the keyboard handover (2026-11-19, shipped)

- **#174 (`b0ab577`) — Send keeps the voice keyboard.** The `Completed`-success branch inserts and nothing else. Hiding belongs to the platform (nav-bar down arrow / Back); because the *default* IME is untouched, the next focus opens Polished again. Only `switchInputMethod` ever changed the default IME (`requestHideSelf` never did), so the whole handover was one `switchInputMethod` call that is now gone.
- **#175 (`20f7141`) — the exit decides, not a setting.** `switchBackAfterSend` deleted from `SettingsStore` (+key), the Settings checkbox + hint, both strings, `SettingsActivity` load/save, and its two `SettingsStoreTest` cases. No migration: the stale key is inert. X keeps #155's behaviour (pause → resolve typing keyboard → switch, settings screen when nothing resolves); the gear keeps #72's (typing keyboard + Settings) and is now documented in the help page as the deliberate exception.
- **Testability seam:** `PolishedVoiceInputIME` is `open`; the success path is `internal fun handleCompletedSuccess(text, event)` with `internal open fun insertResultText(text)` as the single insertion point. `ImeCompletedHandoverTest` subclasses the service and pins one insert / zero switches / zero hides for the live and the `pendingResult` path.
- **Workbench boundary (#166 clarified on the owner's wording):** the Workbench is a text manager, the IME stays keyboard input. Entering it with another keyboard active starts nothing by design — the user dictates with that keyboard's mic key, which invokes our delegated `RecognitionService` (API 31+, `values-v31/bools.xml`) into the focused field, forced raw (#168), polished afterwards by Auto LLM (#171). Rejected as unnecessary: a `privateImeOptions` protocol, an Activity-hosted recording bar, an automatic `showInputMethodPicker()`.
- **Confirmed, no code change:** exactly one insertion, with the finished (already polished) text — #116 option C. No fragment-by-fragment insertion exists, so there is no "replace raw with polished" step to build.
- **Verification:** `test` + `lintDebug` + `assembleRelease` green (15 m); pre-push hit the known `VoiceSessionControllerTest \`flush in PROCESSING is a no-op\`` flake once (IDLE-wait timeout, `time=17.2s`, evidence kept under `/tmp/georg-issues/flake/`), green immediately on re-run. No version bump.

## #157 — IME bottom row under the navigation bar (2026-11-13, fixed, verified on emulators)

- **The report is real, but only from Android 15.** Field report: 3-button navigation, the voice keyboard's bottom row (X / ⌫ / 🗑 / ⏸ / ➤) drawn under the system buttons. Verified on AVDs with the same release build: **API 35 → reproduced** (IME window `[0,2058][1080,2400]`, nav bar `[0,2274][1080,2400]`, screenshot shows the nav icons on top of the row), **API 31 → clean** (content ends above the nav bar; the platform inset the IME content itself). The owner's opo is **Android 12 / API 31 with 3-button navigation active** (`navigation_mode=0`), so a month of daily use could neither show nor rule out the defect — the edge-to-edge enforcement starts at API 35 with `targetSdk ≥ 35`.
- **Fix:** `service/ImeWindowInsets` (pure padding arithmetic: XML base + `max(navigationBars, displayCutout)` per side) applied by a `ViewCompat.setOnApplyWindowInsetsListener` on `ime_root` in `onCreateInputView`. No SDK gate — measured: on API 31 the view never receives an inset dispatch (the platform consumes it at the decor), so the same rule is inert there. A deduplicated trace line records the values (`insets sdk=… nav=… base=… applied=…`) in `ime-lifecycle.log`; on API 35 it read `nav=0/0/126 base=32/32/21 applied=32/32/147`.
- **Tests:** `ImeWindowInsetsTest` (6, pure arithmetic incl. max-not-sum and idempotence) + `ImeInputViewInsetsTest` (5, Robolectric on the real layout incl. repeated-dispatch and hide-restores-base).

## #158 — UI contrast gate COMPLETE (2026-11-14; #161–#164 shipped)

- **The palette (#161, `2b5aa1c` + `48f8291`).** The audit walks every screen × light/dark under `Theme.Material`/`Theme.Material.Light` (the OEM shape: attributes that resolve to selectors) — Settings, CrashDialog (dialog decor), SettingsHint (dialog), IME (manual inflate) and MicrophonePermission (no content view → zero rows, documented). Test sources live in `ui/contrast/` (`Contrast`, `ViewColors`, `ContrastAudit`, `ContrastMatrix`, `ContrastGate`, `AuditFormat`), driven by `ThemeContrastAuditTest` (light) and `ThemeContrastAuditNightTest` (`@Config(qualifiers="night")`); the table lands in `app/build/contrast-report.txt`. **Measured baseline: 16 light failures** — `textColorSecondary` `#70777C` on `#F0F0F3` = 4.00:1 (13 rows), `colorAccent` as text on the About chip 3.99:1, disabled text `#42000000` = 1.88:1. **Fix (owner decision):** the app theme declares `android:textColorPrimary/Secondary/Tertiary` → `res/color/text_{primary,secondary,tertiary}.xml` selectors over `values`/`values-night` pairs — light `#212121`/`#4A4A4A`/`#666666`/`#808080` = 14.2/7.8/5.05/3.47 on `#F0F0F3`, night `#FFFFFF`/`#C0C0C0`/`#A0A0A0`/`#8A8A8A` = 17.1/9.4/6.6/5.0 on `#191C1E` (the fourth value of each pair is `text_disabled`). The `_enabled` suffix is mandatory — `res/color/text_primary.xml` and `<color name="text_primary">` are the same resource id.
- **The gate (#161).** 4.5 normal / 3.0 large / 3.0 disabled. The **app theme** must have zero violations (we own that palette); the **OEM runs are measured but not gated** (a foreign skin's palette is not ours) — they assert the mechanic plus "no invisible text" only. `ThemeMechanicTest` guards the 9 `?android:attr/…` declarations in 3 layouts, `TextPaletteContrastTest` the palette pairs. Revert-proof: the old `TypedValue.data` form goes red with `SettingsActivity [night/app] slice_seconds '21' fg=#00000073 bg=#FF191C1E ratio=1.00 < 3.0 (alpha=0 of 255)`.
- **Known limitation:** 34 `UNMEASURED` rows, all `android.widget.Button` (the 9-patch/ripple background exposes no colour in Robolectric). Only `Button` may be unmeasured; any other unresolved background is a failure. Button text is covered by the render test.
- **Pixel proof (#162, `fa65986`):** `RenderSmokeTest` under `@GraphicsMode(NATIVE)`, fixed 1080×2400, opt-in via `-Pcontrast.render=true` (build-file `systemProperty` + `Assume`). Pixel minima 5.05/6.55 reproduce the #161 view-tree ratios; 5 consecutive runs byte-identical; 8.3 s inside the suite (budget < 10 s). 10 of 53 Settings boxes sit below the fold — reported, not gated.
- **Static gate (#163, `f35c573`):** `app/lint.xml` + `app/lint-baseline.xml` (91 entries: 2 pre-existing errors — `MissingPermission` `AudioRecorder.kt:51`, `StringFormatInvalid` `strings.xml:23` — and 88 warnings); `lintDebug` runs in `build.yml` **and** in `scripts/pre-push` (21.5 s warm, 53.6 s cold). `XmlColorPolicyTest` (9 tests) is the effective contrast gate: no raw colour literals in `res/layout`+`res/xml` (allow-list `ime_spinner_dropdown_item.xml`, #44), no bare `?attr/`, `@color/` refs exist in both modes, palette parity both ways, `recording_*` ≥ 4.5 per mode, and the baseline may never contain a contrast issue. **`TextContrast` does not exist in lint 32.1.1 (AGP 9.1.1)** — the declaration in `lint.xml` is inert and documented as such. **Amended 2026-11-22 (#187):** the baseline is **77 entries** (1 error + 76 warnings) — `StringFormatInvalid` (fixed via `formatted="false"`) and the three update-notice checks (now ignored in `lint.xml`) are gone. **Superseded 2026-11-24 (#193):** the baseline is deleted and lint runs with `warningsAsErrors = true` at zero findings; the only remaining exceptions are four inline `@Suppress` annotations and two commented `lint.xml` ignores, and `XmlColorPolicyTest` rule 6 now asserts the baseline file does NOT exist.
- **Device proof (#164, `7df59dd`):** `scripts/contrast-audit.sh` + `scripts/contrast_audit.py` measure the actual pixels. opo `f6de166c`: 5 rows at 4.00:1 → after `installRelease` light 5.05 / night 6.55, fail 0. A03 `R7SRB06XF5K`: 7 failures at 3.28:1 → 0 failures, light 5.60 / dark 6.86 (its window background is `#FCFCFC`/`#171717`, not the AOSP pair). It resolves no theme attributes, so it is the only check that can catch an OEM skin.
- **Review cleanup (`e567174`):** test code deduplicated (one `ContrastGate`/`AuditFormat` shared by both audit tests), the failure message completed (foreground, background, ratio, alpha), locale pinned.

## #158 — UI contrast gate (2026-11-13, epic; #159/#160 shipped)

- **#160 (bug, closed, `3a79c66`):** the Advanced slice/search fields were invisible in system dark mode. `SettingsActivity.themeColor()` returned `TypedValue.data`; an OEM night skin points `textColorPrimary/Tertiary` at `@color` selectors, so `data` was a resource id read as ARGB (alpha 0x01). New `ui/ThemeColors.kt` resolves theme attributes as `ColorStateList`; the locked display takes the **enabled** variant (disabled alpha on tertiary measured 2.12:1). Measured on the OnePlus: dark auto-on 5.41:1, dark editable 15.06:1, light auto-on 4.00:1. `ThemeColorResolutionTest` runs the real screen under `Theme.Material`/`Theme.Material.Light` (both selector-based = the OEM shape); red without the fix, green with it. PITFALLS entry written.
- **#159 (docs, closed, `82550a0`):** `docs/ai/` is a conformant OKF v0.2 bundle — frontmatter on all 8 concept files, `index.md` (`okf_version: "0.2"`), `log.md`; README and AGENTS.md bootstrap start at the index.
- **[SUPERSEDED 2026-11-14 — all four shipped, see the section above.]** ~~#161 (WCAG audit, all screens × light/dark), #162 (render smoke test), #163 (static lint/parity gate), #164 (device contrast script).~~

## #154/#155 — IME output control rework (2026-11-12, `dfdc37d` + `c925c4d`)

- **#154 — the UI speaks LLM:** the IME checkbox reads **LLM** and is inverted (checked = the LLM polishes, unchecked = plain transcription); the domain flag is unchanged (`SettingsStore.rawMode`, preference key `raw_mode`, `PipelineOutcome.rawMode`, bundle `provider.rawMode`/`llm.rawMode`, analyzer DTOs) — the inversion lives at exactly two IME call sites (`isChecked = !settings.rawMode`, `settings.rawMode = !isChecked`) plus `updateLanguageEnabled()` (spinner enabled only while the LLM is on). The **Settings raw-mode checkbox is gone** (layout block, string, `rawModeCheckbox` field/load/save) — the bar toggle is the single place and persists immediately. Both language lists share one constant: `CustomLanguages.NONE_TARGET_LANGUAGE = "LLM, keep language"`, re-exported by `LanguageOptions` (the old split "Polish only" / "None (polish only)" existed only for the narrow bar). UI ids/strings: `ime_llm`, `quick_llm`.
- **#155 — the X is the keyboard switch:** the top-row `ime_switch_keyboard_button` is removed (36 dp + 8 dp margin go to the spinner, which has `layout_weight="1"`); the bottom-row X (`ime_switch_button`, strings `ime_switch_keyboard_desc`/`ime_switch_hint`) pauses a running take and calls `switchInputMethod(target)` — always, NOT gated by `switchBackAfterSend`; no target or an ineffective switch opens the system keyboard settings. **The X no longer cancels** — discarding is the trash button's job; the #134 salvage (PAUSED + different field/app → `cancel()` + clipboard + fresh take) and the `onDestroy` IDLE cancel are untouched.
- **Root cause of the reported "after X comes Polished again":** `requestHideSelf(0)` only hides the input view, it does not change the default IME; only `switchInputMethod(target)` does. `PostSendSwitchPolicy` ran exclusively on the `Completed`-success path and was never wired to the X. Recorded in PITFALLS.
- **Verification:** 549 tests green (`:app` 338, `:core` 171, `:analyzer` 40), `assembleRelease` green (R8 + lintVital), pre-push hook green on both pushes.
- **Open (owner):** on-device check — X → next field tap opens the typing keyboard; returning to the same field resumes the paused dictation; a different app salvages via #134 and starts fresh; X stays disabled in PROCESSING. Screenshot refresh: `docs/img/ime-recording.png` (still shows `Raw` + the top-row button) and `docs/img/settings.png` (still shows the removed checkbox). Dead resource: `res/drawable/ic_keyboard.xml` is now unreferenced.

## #133 — what shipped (`07d3006`, 2026-10-13)

- **Behaviour:** a successful send no longer leaves the voice keyboard as the default IME — the IME resolves the last-used typing keyboard (the same target the keyboard-switch button resolves) and `switchInputMethod`s to it, then hides. Default ON (owner decision, deviating from the issue's opt-in/OFF proposal), toggleable in Settings → Processing ("Switch back to typing keyboard after send").
- **Decision points:** new `service/PostSendSwitchPolicy` (`SWITCH`/`HIDE_ONLY`); null target (Polished is the only enabled IME) = silent hide — NOT the settings screen the manual button falls back to (owner decision). Fires ONLY in the `Completed` success branch (which precedes the controller's `IDLE` transition); cancel/pipeline-failure keep the voice keyboard; a failed switch degrades to the plain hide.
- `SettingsStore.switchBackAfterSend` (key `switch_back_after_send`, default `true`); no SettingsStore constructor default needed (unlike `audioEvidence` — not build-type dependent).
- Tests: +3 policy, +2 store → suite **479 green**; `assembleRelease` green. The #133 pre-push run hit the unidentified flake ONCE (green on immediate re-run — see PITFALLS; evidence lost to the re-run, capture-before-rerun rule stands).


**Also stored elsewhere** (ambiguous placement, cross-referenced per #206):
- [session-lifecycle.md](session-lifecycle.md) — „#177 — the IME parks after a send (2026-11-20, shipped)"
