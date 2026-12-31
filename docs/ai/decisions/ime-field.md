---
type: Decisions
title: Decisions — IME and the Target Field
description: The keyboard surface: its bar, icons and pulse, keyboard switching, the composing region, insertion, spacing and line wrap.
tags: [knowledge, decisions, ime-field]
generated: { by: opencode/knowledge-persistence, at: 2026-12-24T18:00:00Z }
verified: { by: opencode/knowledge-persistence, at: 2026-12-24T18:00:00Z }
sources: ["#334", "#323", "#314", "#308", "#304", "#232", "#231", "#230", "#229", "#353"]
status: stable
---

# Decisions — IME and the Target Field

Moved out of `DECISIONS.md` in #206; entries are verbatim. New decisions in this area are appended here.

*For #333 (all toasts = Android system toasts, one line role, new placeholders) see [foundations.md](foundations.md).*

## 2026-12-31: #371 — Preview-only seam markers in the IME dictation transcript

- **Choice**: owner re-scoping (F4, verbatim „Ich will die Glyphen NUR im IME-preview Fenster!"): the markers appear exclusively in the IME preview transcript (`R.id.dictation_transcript`, the #229 Mitschrift in the keyboard bar) and never in the committed text; the committed text stays byte-identical with the switch on and off, and Workbench/bound service/clipboard/`session.json` never see a marker. `FragmentTranscriber.displayJoin()` gained a defaulted display-only hook `seamMarker: ((index, stitched, seamForced) -> String?)? = null`, called through the guarded `seamMarkerAt(index)` (cancellation rethrown, `Throwable` → `CoreLog.w` + no marker — the #205 rule; a throwing hook never fails the fragment or loses the tick). A marker sits at a fragment's start boundary only when the previous fragment transcribed successfully (a blank successful neighbour still leaves the next fragment's marker — N1) and no failure gap sits directly before it (`<pending>` owns the gap); never before index 0 or after the last piece; it does not count in `pendingMarkerCount()` and `Drained` is unchanged. `:app` `SeamMarkerPolicy` is a pure object (no Android imports, no seam logic of its own) with the owner-confirmed glyphs `⌁` bare seam / `⟿` stitched seam / `⁀` forced cut, precedence `⁀` over `⟿`, glyph + 0-based index of the FOLLOWING fragment (`fragments[index]` in `session.json`).
- **Reason**: owner re-scoping of 2026-12-31 (the issue title stays); the transcript in the bar is the only display surface left since #231, and reading along during dictation becomes proofreading against `session.json`. The three cases are distinct: `⌁` = good pause (no safety net), `⟿` = shallow/quiet pause, stitched (pre-roll + prompt attempt + echo trim — usually the seam to check), `⁀` = no pause found, forced cut at the quietest moment, always stitched too (forced ⇒ stitched, stitched ⇏ forced); "stitched" does not mean a prompt was sent (provider refusal).
- **Tradeoff**: the switch needs the transcript option on (`ime_transcript`; hint only, no auto-enable); markers appear only during RECORDING/PAUSED ticks and only with `transcriptEnabled`, never after Send; the switch is read once per session at transcriber build (pattern `transcriptEnabled`); glyph rendering (N2) is checked in the owner device check on klte/Android 10 and the Pixel 10a.
- **Verification**: `FragmentTranscriberTest` (marker join + facts, no-hook unchanged, gap/pending, throwing hook guard, empty-successful N1, prompts/delivered text marker-free), `SeamMarkerPolicyTest` 4, `VoiceSessionControllerTest` (switch on → preview carries `⌁1`, `Event.Completed` byte-identical on/off, no glyph), `ImeTranscriptTest` (marker tick visible, `composingWrites == 0`), `SettingsStoreTest`/`SettingsValidationTest`/`DebuggingActivityTest`; full suite/lint/release/doc gates green; no version bump/release.

## 2026-12-24: #334 — IME pause button: calm 30 % disc in IDLE/PAUSED, `ic_resume` deleted

- **Choice**: The inner disc of `PauseIndicatorDrawable` gets 30 % opacity ([PulseAlphaPolicy.CALM]) in the calm states (IDLE, PAUSED) in the exact role of the #333 line: `colorForeground` of the theme context (`themeColorStateList(android.R.attr.colorForeground).defaultColor`), not assumed equal to `textColorPrimary` (Q2 checked on the SDK: DeviceDefault aliases both, `Theme.Material` separates them — the test wrapper theme is therefore `Theme_Material_Light`, whose `colorForeground` is black and `textColorPrimary` is 87 % black; the guard `colorForeground != textColorPrimary` makes the pin non-vacuous). The ring stays fully opaque in `textColorPrimary` (`PauseIndicatorDrawable.RING_ALPHA = 0xFF`). IDLE draws the same drawable as PAUSED (byte-identical ring/disc colour and alpha); `ic_resume.xml` is deleted, `ic_pause.xml` stays as XML fallback (`android:src`, tint). `PulseColorPolicy.target(state, calmBase, foregroundBase, pulse)`: RECORDING → red, IDLE/PAUSED → `calmBase`, PROCESSING → `foregroundBase` (unchanged). Content descriptions/click paths (`ime_new_take_desc`/"New take", `ime_resume_desc`/"Resume") unchanged.
- **Reason**: Owner aside/Q1/Q2 (#334): the full 100 % disc inside the opaque ring "screamed" at the owner; desired is exactly the #333 line role at 30 % only for the inner disc, the ring stays opaque like the other IME icons. The flourish (circle with arrow, `ic_resume`) in the IDLE state disappears; IDLE looks like PAUSED.
- **Tradeoff**: OEM skins can override `colorForeground` and `textColorPrimary` independently; the design stays exactly `colorForeground` @ 30 % (= `@color/line`), the ring `textColorPrimary`. `XmlColorPolicyTest` rule 6 forbids `R.color.line` in Kotlin — the colour is resolved via `themeColorStateList`, the 30 % live in `PulseAlphaPolicy.CALM`; the allowlist stays untouched.
- **Verification**: Target classes `PulseAlphaPolicyTest`, `PulseColorPolicyTest`, `PauseIndicatorDrawableTest`, `ImeBlinkScopeTest`, `ImeThemeTest`, `ImePauseButtonLayoutTest` forced green (IDLE/PAUSED inner alpha 0.3/77, `innerArgb` == `@color/line`, IDLE drawable == PAUSED drawable, `Theme_Material_Light` guard); full suite/lint/release, four doc gates, grep gates (no `ic_resume`/↺ anymore), screenshot run, pre-push.
- **Owner check (open, `owner-verdict`)**: light + dark: idle at `0:00` calm 30 % disc inside the fully opaque ring, no ↺; after pause the same calm disc, Send active; after resume red pulsing circle; processing pulsing foreground half-circle.

## 2026-12-20: #308 — IME top row as FlexRow, single-row landscape bar, shared language dropdown, fully opaque ring

- **Choice**: four points from the issue, Workbench as model. **(1) Top row:** `ime_row_top` is a `ui/FlexRow` (`app:flexWrap="true"`, `space-between`); both vertical dividers (the anonymous one after the Workbench button and `ime_quick_settings_divider` including field/`findViewById`/set-visibility line) are deleted. Children: a `wrap_content` container `ime_row_head` (Workbench button + `ime_stage_text`), `ime_rec_timer`, `ime_language_spinner` (`AutoCompleteTextView`), `ime_llm`. The head keeps the stage text in PROCESSING on the left behind the button — `FlexRowPolicy.positions` would otherwise place two visible children at the row ends; in IDLE/RECORDING/PAUSED (head = button only, timer visible with `0:00`/time, language, LLM, stage GONE — since #353 the stage text also becomes visible in any state while a STT ladder step is active and shows that step in place of the status text) `space-between` distributes the four visible children. `ime_stage_text` is `wrap_content` (no longer `0dp`/weight — FlexRow measures `0dp` as 0). **(2) Landscape (owner Q1):** new `layout-land/ime_voice_input.xml` with ONE `FlexRow` (`app:flexWrap="false"`, `id ime_row_top`) over the unchanged transcript; all nine controls plus stage are descendants of this row, the five bottom buttons carry fixed 48×72 dp instead of `0dp`/weight, `ime_row_buttons` does not exist (lint `InconsistentLayout` at both roots via `tools:ignore` with rationale). `applyTranscriptMaxHeight` measures the one row once (a missing `rowButtons` is the single-row structure, not an abort; never 0/uncapped, never double). **(3) Language:** the IME now uses the same `AutoCompleteTextView` + shared `LanguageDropdownAdapter` as the Workbench (id `ime_language_spinner` kept; `focusable=false`+`focusableInTouchMode=false` in code AND XML, `clickable`, `cursorVisible=false`, `threshold=Int.MAX_VALUE`, click→`showDropDown`, `wrap_content` + `minWidth 56dp` + `ellipsize=end`, `@null` background, explicit `@color/recording_text_primary`); adapter layout is `itemLayoutRes = ime_spinner_dropdown_item.xml` (white/black, `language_name` id, no trash) — the Workbench keeps `item_language_dropdown.xml`; `ime_spinner_item.xml` is deleted. Selection still writes `settings.targetLanguage` (`null` for `NONE_TARGET_LANGUAGE`), `refreshQuickSettings` rebuilds/seeds without a dropdown, `updateLanguageEnabled`/`setQuickSettingsEnabled`/`setQuickSettingsVisible` unchanged, `applyAlpha` sets `languageSpinner?.setTextColor(base)` directly; `silenceLangListener` stays only for the LLM checkbox. **(4) Ring:** `PauseIndicatorDrawable.RING_ALPHA = 0xFF` — the outer ring is fully opaque like the other symbols; inner disc pulse (RECORDING red 0.3↔1.0; PAUSED calm; PROCESSING ×0.5), tint ignorance (B1), 24 dp viewport and stroke 1.6 unchanged. No version bump/release/screenshot run; `docs/FEATURES.md` only on issue closure.
- **Reason**: Owner request (#308) with the Workbench as binding pattern (#295/#296/#303): dividers out, `FlexRow` distribution, language field as wide as the selection, landscape "as if flex-wrap were removed", ring fully opaque like the neighbouring symbols.
- **Tradeoff**: The Workbench AutoCompleteTextView underline/arrow is dropped in the IME (`@null`), as already in the `ime.html` mockup without a divider; the language field has no own dropdown affordance besides the tap (Workbench pattern). `AutoCompleteTextView` in the IME service context must be checked on the real device (fallback: width adapter on the spinner mechanism, per plan risk); the service colours are explicitly pinned. The stage text sits in an additional wrap-content container (N1 alternative to a FlexRow `start-packed` mode, which in landscape PROCESSING would also have packed the five buttons on the left).
- **Verification**: `ImeLandscapeLayoutTest` (`@Config(w892dp-h412dp-land)`: nine ids + stage resolvable, exactly ONE `FlexRow` with `flexWrap=false`, no `ime_row_buttons`/divider id, fixed button sizes, transcript above, single-row alignment, cap from ONE measured row, not 0, not double), `ImeLanguageDropdownTest` (closed `wrap_content`/56 dp/ellipsis/focus/threshold, opened width via shared policy+seam, selection writes `settings.targetLanguage` incl. `null` for NONE, service rows black on white, disabled+alpha 0.4 with LLM off/own app), `ImeTopRowStateTest` (IDLE/RECORDING/PAUSED vs. PROCESSING, portrait `space-between` positions + stage left behind the button, landscape single-row PROCESSING with five buttons, N2: delete word active), `PauseIndicatorDrawableTest`/`ImeBlinkScopeTest` (`0xFF`), `ImePauseButtonLayoutTest`/`ImeSwitchGlyphTest` (portrait XML), `ImeTranscriptTest` (portrait cap, transcript on top), `LanguageDropdownLayoutTest` (real row measurement + margin), `LanguageDropdownWidthPolicyTest`, `WorkbenchActivityTest`, full suite, `lintDebug`, `assembleRelease`, four doc/mockup gates — see state/ime-field and state/workbench.
- **Owner check (open, `owner-verdict`):** portrait: top row without dividers, button/timer/language/LLM evenly distributed, language switch short ↔ "LLM, keep language" clean; IME and Workbench dropdown as wide as the longest entry without wrapping; landscape: all nine elements in ONE row, transcript unchanged above, easy to tap; pause ring fully opaque light+dark, inner disc pulse unchanged; PROCESSING: only button + stage left behind it (no overlap), timer/language/LLM gone, in landscape progress sequence in the same row.

## 2026-12-19: #304 — IME redesign: the bar stays neutral throughout, only the inner circle of the pause button pulses

- **Choice**: the owner demanded the IME redesign: the keyboard bar stays **in the foreground colour (neutral) throughout** — during dictation the whole action bar no longer pulses, and timer, language, LLM checkbox, stage text like the other icons never turn red again. A running dictation is now shown **only by the penultimate button** (`ime_pause_resume_button`): a new `service/PauseIndicatorDrawable` draws in the 24 dp viewport (like the neighbouring icons via `scaleX/Y=1.5`, ring stroke 1.6 as in #95, F7) a **static concentric outer ring** (50 % alpha of the foreground colour in #304 — derived dynamically in the drawable, `Paint.color = foreground`, `Paint.alpha = 0x80`, F2 "#xxyyzz80", **no new colour role**; the palette stays resource-first; **since #308 fully opaque `RING_ALPHA = 0xFF`**) around a **filled inner circle disc**. RECORDING: inner disc `recording_pulse_red` (#D50000 light / #FF1744 night) with the exact previous alpha pulse (`PulseAlphaPolicy.blinkAlpha`, `BREATH_FLOOR=0.3f`, `BREATH_CEIL=1f`, `BREATH_CYCLE_MS=1333L`, linear phase animator 0..2π, infinite RESTART, F6 — no colour/scale wave, #232 alpha rule); the ring stays static. PAUSED: calm circle disc in the foreground colour (`recording_icon_tint`/`recording_text_primary`, light black, night white, F1), alpha = 1, no arrow/line symbol, no red. F3: IDLE (`ic_resume`/↺ + `ime_new_take_desc`) stays on the vector glyph. F4 (owner follow-up 2026-12-19): PROCESSING no longer shows the disabled `ic_pause`, but the drawable disabled with `ime_pause_desc`; the foreground inner circle pulses again at half opacity (breath × 0.5, `PulseAlphaPolicy.PROCESSING_CEIL`, `setFlashing` runs in RECORDING and PROCESSING). Ring and inner circle touch without padding (`INNER_RADIUS_DP = RING_RADIUS_DP − RING_STROKE_DP/2`; owner correction). F5: no element of `ime_row_top` and no other bottom icon turns red; `rowTop.alpha = rowButtons.alpha = 1f`; the tint block no longer writes `pauseResumeButton`. **B1 (tint, option a):** `android:tint="@color/recording_icon_tint"` stays in the XML (the glyphs are `#FFFFFF` and would otherwise be invisible in light mode, PITFALL `pitfalls/ime-field.md`); the custom drawable ignores the ImageView tint (`setTintList`/`setTint`/`setColorFilter` as no-ops) and paints only its own paint colours. Click/long-press-hint/content-description semantics unchanged; `ImageButton` stays (all `findViewById<ImageButton>` tests still compile). The stacked outdated KDoc blocks above `applyAlpha` are replaced (N3); `applyUiState` calls `applyAlpha()` at the end of every render signature change, so that a restored PAUSED take (where `setFlashing(false)` returns early) also gets the drawable configured.
- **Reason**: Owner design specification; the blink stays alpha-only (#232), but its scope shrinks to the inner circle. The ring is derived instead of duplicated as a colour role, so that it follows every palette change; the XML tint rule stays for the light-mode reason (B1).
- **Tradeoff**: the ring at 50 % alpha can look weak on the overlay depending on the theme (device check; lever at the drawable, not at the mechanism; **since #308 set to fully opaque `0xFF`**). F8: #304 touches no images; #156 stays open and picks up the new IME look in the capture run (note comment under #156). No version bump/release/screenshot run.
- **Verification**: target classes forced green (`ImeBlinkScopeTest`, `PulseAlphaPolicyTest`, `PulseColorPolicyTest`, `PauseIndicatorDrawableTest`, `ImePauseButtonLayoutTest`, `ImePauseEntryTest`, `ImeNoTakeBarTest`, `ImeTranscriptTest`); full suite/lint/release/doc-mockup gates after the rebuild — see state/ime-field; `PauseIndicatorDrawableTest` draws into a `RecordingCanvas` (N2 variant without `@GraphicsMode(NATIVE)` — a second Robolectric sandbox mode would lose the fork-wide `CaptureThreadGuard`) and pins ring `#xxyyzz80`, disc `#xxyyzz`/red, 24 dp viewport, stroke 1.6 and tint ignorance.
- **Owner check (open, `owner-verdict`):** light + dark; dictation ⇒ bar neutral, penultimate button red pulsing inner circle with ring; pause ⇒ calm circle disc, no red; PROCESSING ⇒ ring with half-opaque foreground pulse (not clickable); IDLE ↺ visible in light mode; click/long-press unchanged.

## 2026-12-16: #216 — the IME bottom is the window-relative ignoring-visibility nav inset

- **What the reporter reported:** Samsung Galaxy S23, current One UI (Android 15+), 3-button navigation,
  Polished as HeliBoard voice input: the bottom button row (X / delete word / trash / pause / send)
  lies partly under Samsung's navigation bar (keyboard-switch, hide, home and recents buttons
  overlap it); gesture navigation makes the buttons tappable. This is the same symptom class as #157.
  The reporter's guess (not verifiable on a lab device — the S23 is his device):
  the inset reaching the IME content is zero or smaller than the bar that One UI draws with the
  keyboard shown. **Pattern #165:** fix + diagnosis now, reporter retest on the S23
  with the CI `build-<run>` release APK (no version bump), issue stays open until the reporter verdict
  with `owner-verdict` (30-day janitor, `CONVENTIONS.md:363–367`).
- **Decision:** The padding rule is `base + max(navigationBars(), getInsetsIgnoringVisibility(
  navigationBars()), displayCutout())` per side. The bottom comes from the same dispatch as the
  visible inset, but with `getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())` —
  window-relative: AOSP computes it from the same source frame as the visible inset and skips
  only the visibility check (`InsetsState.java:128, 145–159`, `relativeFrameMax = window frame,
  ignoreVisibility = true`). Portrait 3-button 126 (no-op against the visible 126), gestures 63,
  landscape 3-button or "window already sits above the bar" 0. No `config_navBarInteractionMode` /
  portrait / `config_navBarCanMove` guard, no `getIdentifier` reflection in the padding, no SDK gate
  (the #157 rule "no gate" holds; below API 30 the compat fallback is however NO
  window-relative nav value, see #157 entry — the new cases are limited to `@Config(sdk = [34, 35])`).
- **Rejected alternatives (diagnosis-only, never padding inputs):**
  - **Resource lower bound (`navigation_bar_height`/`_landscape`) + OEM guards:** leaves 48 dp
    dead space when an OEM places the window over the bar and dispatches zeros; needs
    OEM reflection that no measurement covers.
  - **`mandatorySystemGestures`:** measured in gesture mode 84 px > nav 63 px — would add 21 px dead space.
  - **`tappableElement`:** would grow beyond the gesture inset.
  - **`currentWindowMetrics.windowInsets`:** display-wide (the inset a MATCH_PARENT window would have)
    — landscape: cutout left 136 / nav right 126 against dispatched zeros → `max` would
    double-pad the sides. Read in the diagnosis path only on demand, when the listener never fired or
    contributed no bottom (synchronous WMS binder call on the cold-start main thread, #165: 1.1 s until
    first draw — N5), never as a padding source.
- **Diagnosis (no new log stream):** the deduplicated `insets` line additionally carries
  `ignoreNav=l/r/b` (`insets sdk=… nav=… ignoreNav=… cutout=… base=… applied=…`). On the first draw per
  show `onInputViewDrawn()` writes (not `onStartInputView`: there `rootWindowInsets` is null because
  `mWindow.show()` runs only afterwards — the repo rule `PolishedVoiceInputIME.kt:312–316`) an
  `insetSources` line with all candidates: dispatched `navigationBars`, `ignoreNav`, `tappableElement`,
  `mandatorySystemGestures`, `systemGestures`, `displayCutout`, `rootWindowInsets` (`ViewCompat.getRootWindowInsets`,
  same controller value as the dispatch, `InsetsController.java:935–946`; no second listener),
  the resolved `navigation_bar_height`/`_landscape` values and the final `applied` paddings + base.
  `ImeLifecycleTrace` stays best-effort, 200-line cap.
- **Deliberate risks / open:** (N8) `ignoring-visibility` covers only "source reported as invisible,
  frame clips the window" — not "same frame, but too small" and not "no dispatch at all";
  the S23 trace (`insetSources`) shows this. If One UI's keyboard bar is taller than the platform nav inset,
  the value stays too small (public finding: HeliBoard #1519, Galaxy S23+, One UI 7, 156 px instead of
  AOSP 126) — a follow-up fix would need a measured, guarded value, not guessed now. Immersive
  mode on API ≥ 35: `getInsetsIgnoringVisibility` reports the bar even when hidden → dead bottom
  accepted and documented in `pitfalls/ime-field.md`.
- **Tests:** `ImeWindowInsetsTest` (+5: ignoring-only 126, gestures 63+63→63, landscape zeros→base,
  max-not-sum over cutout/nav/ignoring, idempotency; 11 total); `ImeInputViewInsetsTest` (+4
  `@Config(sdk = [34, 35])`: dispatch with visible 0 / ignoring 126 lifts `paddingBottom`, repeated
  dispatch does not grow, landscape zeros leave base, base returns; +1 `@Config(sdk = [35])`
  service wiring `Robolectric.buildService` + `onCreateInputView` + `dispatchApplyWindowInsets`
  checks padding and trace; 18 total with SDK leg). API 29/34 legs stay green.
- **No version bump** (owner policy, `decisions/session-lifecycle.md:687`,
  `decisions/ime-field.md:533`); #216 is a 1.6.x candidate (`decisions/build-release.md:48/:68`).

## 2026-12-15: #290 — the field bind hands off digit fields (number/phone/date)

- **Decision (owner, 2026-12-15):** When the voice keyboard is bound to a field that
  accepts only digits (`EditorInfo.inputType` = `TYPE_CLASS_NUMBER`, `TYPE_CLASS_PHONE` or
  `TYPE_CLASS_DATETIME`, classified via `TYPE_MASK_CLASS`), it hands the field
  **automatically** to the last typing keyboard via `switchInputMethod` (`FieldTypePolicy`,
  posted from `onStartInput` via the main looper, one switch per digit field). Mechanism
  like the X, but silent and without deliberate bar contact (no `markTouched()`): a
  running take is paused with `cause=number-field`, not cancelled. **One-way** — the
  way back is manual via a text field; whoever switches back to Polished in a digit field
  is immediately handed off again (the **bounce** is the defined effect).
- **No package exception:** the own numeric settings fields (`wrap_width`,
  `app_wrap_width`, `slice_seconds`, `search_percent`, `workbench_fifo_size`) hand off too; afterwards
  the foreign keyboard stays the default, also in the Workbench raw field, until manually
  switched back.
- **No target ⇒ silent:** without a typing keyboard Polished stays, but does not start:
  `AutoStartPolicy.entryAction` takes `fieldAcceptsDictation` (default `true`) and returns
  `NONE` in every state; no `openKeyboardSettings()` (the X may, the automation
  may not), no toast, no time window, no second flag. `TYPE_NULL`/`0` stays dictatable.
- **Silent loss prevented (B1):** `fieldReadable()` now reads
  `editorConnected() && fieldAcceptsDictation` — a digit field is **not** readable for delivery
  because the field's `NumberKeyListener` filters letters out of `commitText`. A Send on a digit field
  therefore holds (`holdUnreadableDelivery`, no
  `requestHideSelf`), and `attemptHeldDelivery` gets `readable = false` ⇒ `KEEP`. A
  successful switch destroys the instance; its `onDestroy` salvages a held
  #207 result into the clipboard (as with the X; an app-scoped held store is deliberately
  not part of this issue).
- **Boundary:** This reverses the #174/#277 line **for the field bind** — there it was about
  the post-send/return path (hide instead of switch, no automatic switch-back).
  `DOMAIN.md` ("automatic switch-back … impossible and unwanted") stays true:
  switching away on digit fields is not switching back. The #277 statement "Das X bleibt der
  einzige Weg zur Tipp-Tastatur" and the #174 line "Leaving the voice keyboard is the X's
  job" apply only to the manual/post-send path now (see the clarification notes there).
- **Trace:** `onStartInputView` carries `dictation=blocked|allowed`; per digit field one line
  `numberField switch=<targetId|none> paused=<bool>` in `ime-lifecycle.log`.
- **Pins:** `FieldTypePolicyTest`, `AutoStartPolicyTest` (#290 cases),
  `ImeNumberFieldSwitchTest`, `ImeNumberFieldDeliveryTest`.

## 2026-12-13: #287 — the short tap in the own Workbench raw field does nothing

- **Decision (owner, 2026-12-13):** If the voice keyboard is already bound to the
  **raw field of the own Workbench**, the short tap on
  `ime_workbench_button` does **nothing at all** — no `pauseTake`, no
  segment split, no `newEntry()`, no `resume()`, no feedback. The
  tap only ran through the #282 hand-over cycle (Z10) there without the
  user seeing any of it: he was already where the button wants to go. This
  revises the #282 design decision Z10.
- **Condition (field-exact, not package-wide):** `packageName == packageName`
  **and** `fieldId == R.id.workbench_raw`, checked via
  `currentFieldId()` (EditorInfo first, `boundField` as fallback).
  `EditorInfo.fieldId` is the `View.getId()` of the edited view, so the
  raw field reports its resource id. A field without an id (`fieldId == 0`)
  is **never** our field — an unassignable tap is never
  swallowed. The settings text fields of the own app stay hand-over: there
  the Workbench is not in front, the tap has a target.
- **What goes away:** `EXTRA_RESUME_NOW` is **deleted** (constant, field,
  read/`removeExtra`, resume branch, KDocs) — it existed only for "no bind
  follows", and exactly that case is now the short circuit. Thus the
  Workbench path for own and foreign field is identical: the **bind** resumes
  (`AutoStartPolicy`, PAUSED + same target ⇒ `RESUME`). Precedent: the
  #277 park was also deleted, not preserved.
- **What stays:** the foreign-app hand-over (`pauseTake("workbench-handover")` →
  `EXTRA_CONTINUE_TAKE` → `retargetPause` → continuation via bind), the
  #286 long-press hint, the `disabled` state in PROCESSING, no
  `markTouched()` (Z11 — the hand-over moves the take, it does not end it), and
  `AutoStartPolicy`/`ImeStartDecision`/`LlmTargetPolicy` unchanged.
- **Visibility:** only one `ime-lifecycle.log` line
  (`workbench-tap own-field state=…`, proves the branch on the device), deliberately
  **no** toast/hint — a message for the expected case would be noise.
- **Pins:** `ImeWorkbenchHandoverTest` (11) covers RECORDING / IDLE / PAUSED in the
  own raw field as a no-op (no intent, no `cause=`, state and
  pause target unchanged) plus two contrast cases (own package + `stt_token`
  ⇒ hand-over; own package + `fieldId == 0` ⇒ hand-over);
  `WorkbenchHandoverTest` (8) pins that the hand-over leaves the take **PAUSED**
  and it nevertheless ends as **one** entry.

## 2026-12-13: #286 — the long-press of the Workbench button shows the hint; the #107 contract is dissolved for this button

- **Decision (owner, device verdict on #282):** The top IME button
  (`ime_workbench_button`) on long-press shows **only** the #88 hint toast
  (`ime_workbench_hint` = "Workbench — open your dictations") — exactly like the
  keyboard button and the three other bottom buttons. This is the
  owner correction on the single rejected point of the #282 verdict (10/11
  green): the long-press opened the full help (`HelpActivity`) and paused
  a running take in the process (`pauseTake("gear-help")`); both go away.
- **Mechanism:** `ImeHintPolicy.hintFor` got the fifth branch
  (`ime_workbench_button -> ime_workbench_hint`), the button is in the
  `attachPressHint` list (long-click shows the toast and consumes, the
  `OnTouchListener` hides it on lift, single tap stays
  byte-identical). No `markTouched()`, no state change — the take continues
  unchanged through the long-press.
- **The #107 contract is thus lifted for this button, not for the
  help:** `HelpActivity` stays untouched and `exported="false"`; the
  only remaining entry is the help chip in Settings → About
  (`SettingsActivity.setupAboutSection`). See the superseded note in
  [foundations.md](foundations.md). Do not renegotiate: the owner explicitly
  rejected the IME entry ("do not re-open").
- **Pins:** `ImeHintPolicyTest` pins mapping **and** wording of the new hint
  (the `isNull()` pin of the #107 contract is replaced, not deleted);
  `ImeWorkbenchHandoverTest` pins "long-press shows the toast and starts
  nothing" as well as "long-press during a take does not pause"
  (`state == RECORDING`, no `cause=` line, `started` empty).

## 2026-12-12: #283 — the workshop families arise, the owner chooses C (Ablage)

- **Decision (agent according to the #282 criteria, occasion = owner wish for
  a real choice):** The owner wanted **three constructions** per idea instead of three
  stroke widths of the same shape — the round-1 variants A–E were too
  uniform for him (five paper metaphors). Delivered are nine variants in three
  families: F crossed tools, G vice, H workbench from the side.
  According to the criteria, A (stack of notes) initially stayed active, because none of the nine
  met criterion 4: the Workbench *is* the MRU stack of dictation pages,
  tools and furniture name the workshop, not the content. **The owner
  nevertheless chose C (Ablage) after the gallery (2026-12-12)** — "Ablage
  der Diktate" instead of "Stapel" — and swapped the active drawable. Owner choice
  beats the criteria; it is the proof that the gallery is the right
  decision surface.
- **Threshold for a switch, permanent:** a variant must at 24 dp be a
  clean single-colour silhouette with at most a touch of inner drawing
  and must not be confusable with send, pause, trash, backspace, keyboard X, old gear
  and share. The metaphor is **the owner's affair**: the
  criteria provide a recommendation, but "Ablage" (C) and "Stapel" (A) are
  both honest — the owner decides after the gallery, not the agent.
- **Consequence:** The set lives as a gallery (`preview.html`, one comparison bar per family), not as a debate — every future variant is placed there at
  24 dp against the confusion row, and the owner swaps via a
  `cp` line instead of a discussion.

## 2026-12-12: #282 — the Workbench button replaces the gear; a take switches app via pause target

- **Decision (owner, Q1 = A):** The top IME button (the old gear slot)
  opens the Workbench, not Settings. If a take is running, it is **taken over**,
  not saved and restarted: the IME pauses it (`workbench-handover`),
  `VoiceSessionController.retargetPause(packageName)` re-points the **pause target**
  to the own app (meta-only, no second spool copy, no event), and
  the next bind to the Workbench raw field continues via `AutoStartPolicy`
  (`PAUSED` + same target ⇒ `RESUME`). One take, one entry.
- **Change of meaning of `pausePackage`:** from "the app that was being dictated into"
  it becomes, in the hand-over case, "the app the take is now being dictated into" — honest,
  because the Workbench raw field is the new target. Consequence (deliberate, listed in the plan
  as a risk): a take parked this way would continue in EVERY field of the own
  app, because `AutoStartPolicy` looks only at the package; the window
  is small because the hand-over continues immediately.
- **`EXTRA_RESUME_NOW` only in the own field:** If the IME is already bound to our
  field, no bind follows anymore — then the Workbench resumes itself.
  In the foreign-field case the **bind** continues; a premature `resume()` would hit
  `ImeStartDecision.CANCEL` (`RECORDING/PROCESSING` on another field).
  **Superseded by #287 (2026-12-13):** in the own raw field there is no
  hand-over anymore — the tap does nothing; `EXTRA_RESUME_NOW` is deleted.
- **IDLE opens resting (Q9), long-press stays help (Q3), PROCESSING disabled
  (Q8).** The Workbench consumes the extra FIRST and then checks the
  live state (B1) — a take ended between tap and `onResume` leaves the
  page resting. No `markTouched()` (Z11): the hand-over does not end the take,
  it moves it.
- **Settings access:** only via Workbench header now (and Settings → About → Help);
  `SettingsActivity` stays `exported="false"`. The hand-over path never reaches
  `ImeLeftoverPolicy` — even a < 7 s take is not discarded (#281).
- **Icon:** four fill variants of one family + one outline variant, chosen by the agent
  (variant A, stack of notes — the Workbench IS the MRU stack); all in
  `docs/design/ime-workbench-icon/`, swap via documented `cp`. No
  image-model run (Q6, costs rejected).

## 2026-12-12: #277 — Send closes the keyboard (hide, no IME switch); the #177 park falls

- **Decision (owner):** after a successful Send **the voice keyboard closes**
  — it is out of the way instead of staying like a typing keyboard. Mechanism is
  the one from #133: **`requestHideSelf(0)`** at the end of the success path,
  **no** `switchInputMethod`, **no** `hideWindow()`. Only hiding, never switching:
  the `default_input_method` stays Polished (#155, `pitfalls/ime-field.md`),
  the next field tap opens it again. The X remains the only **manual** way to the typing keyboard
  (#175 stays in force). **[Clarified 2026-12-15 by #290: the bind to a digit
  field also hands off automatically to the typing keyboard — for the field bind, not for the
  post-send path.]**
- **Unconditional, no setting (owner):** a preference that only undoes the
  decided contract is the trap that #175 already disposed of once.
- **The #177 post-send park falls completely** — `PostSendParkingPolicy`, the
  IME flag `postSendParked`, the `RebindChurn.UiSignature` entry, the
  auto-start gate in `requestAutoStart`, the field-switch/dismiss cancellation
  and `PostSendParkingPolicyTest`. With the hide the park has no purpose
  anymore: there is no standing keyboard that could show a parked bar.
  The empty bar (Send dead, ↺ "New take", timer `0:00`, no
  stage text) stays unchanged — it is simply "no take" now.
- **Re-entry (F6, owner: "wir nehmen gleich wieder auf (evtl. resume
  wenn noch begonnenes da ist)")** — the next bind picks up:
  `IDLE` + permission ⇒ `FRESH_START` (fresh recording, no ↺ tap);
  `PAUSED` **of the same** app ⇒ `RESUME` (audio continues, no time limit);
  `PAUSED` of a **foreign** app ⇒ leftover policy (#217/#233) and a
  fresh recording. That is the unchanged `AutoStartPolicy`; #277 removes
  only the gate in front of it.
- **The two exceptions (rescue/hold):** a **held** result (#207,
  field unreadable) and a **rescue** (#186, partial or empty) do **not** close the
  keyboard — the #277 condition stays unchanged in #333 (no
  behaviour change; messages are Android system toasts since #333 and
  survive a hide, a later simplification would be its own follow-up;
  the earlier own toast bar is superseded by #333). The error path also never
  hides.
- **F5 — the empty bar explains itself:** if `onStartInputView` decides
  `NONE`, **because** the microphone permission is missing (`IDLE` +
  `!hasMicPermission()`), the IME shows **one** message
  (`R.string.ime_mic_blocked`) — the same line as the microphone abort. For
  `NONE` for another reason (RECORDING/PROCESSING) it stays silent. No new
  string resource, no layout intervention.
- **Diagnosis:** the new trace line `postSend hide chars=… partial=…` or
  `postSend keep inserted=… messages=…`; on the device one then reads
  `onStartInputView … action=FRESH_START|RESUME`.
- **NO version bump (owner policy).**

## 2026-12-01: #232 — the owner's blink design decision: ALPHA, exclusively — and the strong red stays

- **Choice**: (`8835a6f`) the owner stated the design decision explicitly: "Bis dato wurde das Blinken ausschließlich durch die Veränderung von Alpha-Werten erzeugt. Das ist eine Designentscheidung, die muss festgehalten und befolgt werden." The #232 colour-wave excursion (mixing two opaque reds) is REVOKED — `PulseAlphaPolicy` (with `target()`: RECORDING → breath alpha, otherwise FULL) and the alpha pulse 0.3↔1.0 are back 1:1, scoped to the action bar; `PulseColorPolicy` is again the pure state-switch decision (static red in RECORDING); the wave colours (`recording_pulse_red_bright`/`_dark`) are deleted, the palette again carries ONE `recording_pulse_red` — light `#D50000`, night `#FF1744` (owner: "Solange das kräftige Rot bleibt, bin ich glücklich"). The rule is in CONVENTIONS.md ("The blink rule").
- **Reason**: on the device the colour gradient was unreadable as "nicht einmal die unterste Leiste blinkt" — the alpha pulse produces the visible brightness change, the colour stays static. Two separate design decisions of the owner that must NOT be mixed: (1) mechanism = alpha; (2) colour = strong red (the night `#FF8A80` WAS the "pink").
- **Tradeoff**: in LIGHT mode the alpha trough (0.3) mixes the red over the white bar into pale red — that is the price of the alpha mechanism; check on device, the lever for it is `BREATH_FLOOR` (never the mechanism).
- **Verification**: suite forced green (`test lintDebug --rerun-tasks`), lint 0, release compile warning-free; release `8835a6f` installed on the A03 (`R7SRB06XF5K`); OnePlus + Pixel pending (no longer on USB). Pins: `ImeBlinkScopeTest` (alpha pulse: trough 0.3/colour static, config bar calm, transcript neutral, pause pins everything), `PulseAlphaPolicyTest` (target + sine, restored), `PulseColorPolicyTest` (static switch decision, wave tests deleted).
- **Scope superseded 2026-12-19 by #304:** the mechanism (alpha sine, strong red) stays; the scope is now only the inner circle of the pause button (static ring, bar neutral throughout) — see #304 entry above.

## 2026-12-01: #232 — IME redesign: the preview at the very top (grow + scroll), only the action bar blinks — and the blink is a colour gradient, not alpha

- **Choice**: (`d9b10e7`) three units in one commit. **(a) Layout:** the transcript (`dictation_transcript`) sits AT THE VERY TOP in the bar — above the config bar (`ime_row_top`), which stays above the action bar; the toast strip (#222) stays the temporary first child (superseded by #333). **(b) Grow + scroll:** the TextView loses `maxLines`/`ellipsize` and sits in the new `service/MaxHeightScrollView` (the platform `ScrollView` has NO `setMaxHeight` — that belongs to `ProgressBar`); the cap = **half of the remaining available screen space** (`ImeTranscriptHeightPolicy.maxHeight(displayHeight, fixedRows)`, pure), the fixed rows are **measured on demand** (intrinsic heights — no race with the first layout pass on first show/restore/rotation), `fadeScrollbars=false` + permanent thumb drawable (`ime_scrollbar_thumb`), auto-scroll to the newest end via a **layout-change listener** on the TextView (deterministic after the growth layout — a `post` can read stale heights; `scrollTo` clamps). **(c) Blink scope:** ONLY the action bar blinks; config bar and transcript are static red in RECORDING, full opacity; PAUSED pins EVERYTHING neutral (#213 continuation, owner decision). **The blink mechanism itself is again the alpha pulse since the owner objection (2026-12-01, `8835a6f`)** — see the decision entry above; the colour-wave part of this entry is replaced. Palette: light `#D50000`, night `#FF1744`; the night "pink" `#FF8A80` is DELETED.
- **Reason**: owner findings after the first live experience with the #229 transcript: (1) the preview belongs at the top and should grow along, with a scrollbar when space runs out; (2) the config bar should stay calm like the preview — only the action buttons blink; (3) the blinking red presented itself on the device as "grausliches Rosa" — two sources, both dead: the night pulse red WAS `#FF8A80`, and the alpha blink mixed the light red at alpha 0.3 over the white bar into pink. Opaque colour gradients make pink structurally impossible.
- **Tradeoff**: the dividers stay neutral (a 30 % alpha red over white WOULD be the pink hairline the owner hates). The spinner text colour toggle is best-effort (an adapter rebind loses the colour until the next breath frame). Robolectric cannot measure real text heights (see `pitfalls/testing.md`) — the scroll clamp pins drive synthetic children with fixed `onMeasure` height, the cap arithmetic pin reads `maxHeightPx` directly.
- **Verification**: suite forced green (`test lintDebug --rerun-tasks`, 0 failures), lint 0, release compile warning-free; release installed on the A03 (`R7SRB06XF5K`) ("Installed on 1 device."). New pins: `ImeBlinkScopeTest` (3: colour wave without transparency, config bar calm, pause pins neutral), `MaxHeightScrollViewTest` (3: clamp keeps the child unbound), `ImeTranscriptHeightPolicyTest` (3), +3 `ImeTranscriptTest` (order on top, cap arithmetic, end scroll), `PulseColorPolicyTest` +4 (wave between the reds, never a transparency mix), `PulseLevelPolicyTest` (blinkAlpha inherited).
- **Owner check (open, list in the issue)**: order on top; growth to ~half free space; then scrolling with visible bar and end auto-scroll; config bar static red, only the 5 buttons blink; even at the blink trough full red (night as day); pause → completely red-free; field stays empty until Send; power button during dictation → 30 s → timer kept running, intermediate texts there (the mic FGS carries the dictation through standby — deliberately NO code).

## 2026-11-29: #231 — Contract C, wave 3: the controlled teardown — the composing machinery is removed

- **Choice**: the controlled teardown of the composing machinery, deleted together with tests (`320694f`): `service/LivePreview.kt` complete (`LivePreview`, `LivePreviewReconcile`, `LivePreviewTerminal`, `StreamOutcome`), `reconcileLivePreviewAtBind` / `attemptRecomposeAtBind` / `abandonLivePreview` including selection restore for preview (B/K fingerprint logic), the display-tick composing path (`handleDisplayChanged` now only writes the #229 transcript), the terminal classification including the `insertResultText` branch (the `COMMITTED_BY_APP`/`SUFFIX_APPENDED`/`MISMATCH` toasts `ime_raw_kept`/`ime_polished_copied`/`ime_stream_incomplete` and the strings are gone), `logStreamAppend` (+ `InsertionReason.STREAM`), the `insertion.json` preview fields (`streamed`, `streamOutcome`, `streamAborted`, `reconciled`, `selectionUnreadable`) — `logInsertion` itself and the other fields stay —, the `Event.Completed` fields `streamed`/`streamOutcome`, `VoiceSessionController.livePreview` (field + `begin`/`onFragments`/`end`), `selectionSnapshot`/`selectionCaptured`, the now-inert `SettingsStore.imeLivePreview` wrapper including key constant (no reader anymore; the stored pref key stays inert — precedent #175). Tests: `ImeLivePreviewTest`, `LivePreviewPolicyTest` deleted; the three `handleCompletedSuccess` suites (`ImeCompletedHandoverTest`, `ImePauseEntryTest`, `ImeNoTakeBarTest`) now pin `fieldReadable() == true` (the readable world), `ImeHeldDeliveryTest` pins the unreadable world — the readability gate is now the ONE terminal path: **Send → field readable ⇒ `insertResultText` (`commitWithSpacing`), field unreadable ⇒ held delivery (#207)** — the held-delivery protection now applies to every Send, not only preview sessions. `EditorPort`/`InputConnectionEditorPort` stay untouched per the stay list (test seam; `ImeTranscriptTest` pins `composingWrites == 0` via the port — `setComposingText` has no production caller anymore). The transcript (#229) stays untouched: `Event.DisplayChanged` still feeds the bar via the independent `transcriptEnabled` gate (#230).
- **Reason**: the end state of epic #227. The time-window reasoning (#230) carries the teardown: the composing region is **word-scaled** (lifetime of the currently formulated word), the #205 window kept it open 3–4 orders of magnitude longer than designed. The AOSP evidence makes the teardown final: IME-side `closeConnection()` is a **no-op** — the IME cannot prevent composition at field end; the teardown commit runs **client-side** via `finishComposingText` (AOSP default on every `onFinishInput`); and **no flag exists** that could turn this behaviour off — platform philosophy, not a bug. A machinery that keeps a seconds channel open for minutes and must defend against a non-disableable platform commit is structurally wrong at the field — the display-only surface is the #229 transcript in the bar.
- **Tradeoff**: the readability check now covers every Send (also the old `DISABLED` path without field check) — an unreadable field holds the result instead of silently discarding it, i.e. for the tests the readable world had to be pinned explicitly (`fieldReadable() = true` in three suites). The inert `ime_live_preview` pref of old instances stays in SharedPreferences without effect (#175 precedent). The brittle 3-toast count in `ImeHeldDeliveryTest` (it encoded the reshow chain timing artefact of the old machinery) was reduced to the substance: clipboard + newest toast text — no exact scheduler count anymore.
- **Verification**: suite forced green (`:app:test :core:test --rerun-tasks`, 1160 tests, 0 failures), `lintDebug` green; `grep -rn "livePreview" app/src/main core/src/main` → NO MATCHES; `grep -rn "setComposingText" app/src/main core/src/main` → exactly 2 hits in `EditorPort.kt` (the protected seam, no caller); release `320694f` pushed, device install pending (no device on USB).
- **Owner check (open)**: dictation in Markor → the field stays EMPTY, only the transcript in the bar grows; Send → the text lands immediately final in the field; ⌫/trash delete immediately.

## 2026-11-29: #230 — Contract C, wave 2: Send is the only commit (`ime_live_preview` default OFF), the transcript gets its own gate

- **Choice**: (a) `SettingsStore.imeLivePreview` falls back to **default OFF** — a fresh installation NEVER writes into the composing region; the terminal path is byte-identical to the world before #205 (`before == null` → fallback → `commitWithSpacing` → `InsertionSpacingPolicy` → `commitText`). The Advanced checkbox entry for the field preview is DELETED (replaced by the transcript toggle `ime_transcript` from #229); the pref key `ime_live_preview` stays inertly (#175 precedent, no migration) — only an old install with a stale pref can still turn the preview on. The clear/reconcile machinery (#205: `abandonLivePreview`, `reconcileLivePreviewAtBind`, `attemptRecomposeAtBind`) stays in the code, but never runs with OFF — deleting it is wave 3. (b) **The transcript is decoupled**: the controller holds the new field `transcriptEnabled` (`!shared && settings.imeTranscript`, read at the same session-start seam as `livePreview.begin(...)`), and both transcript gates in the IME (`updateTranscript`, `applyUiState` visibility) hang on it instead of `livePreview.enabled`. Thus the transcript (default `ime_transcript` = ON) survives the preview's default change; the kill switch is read once per session like #205 D1 (no longer per tick).
- **Reason**: The owner decision on epic #227: the composing region is **word-scaled** (seconds lifetime), our #205 window kept it open for minutes — 3–4 orders of magnitude beyond the design point. Wave 2 silently switches it off, wave 3 removes it. The AOSP contract remains the rationale: composing is for the currently formulated word, not for a growing dictation; the #229 transcript in the bar is the display-only replacement surface, the Send commit flow (#207 held delivery) stays unchanged.
- **Tradeoff**: The transcript kill switch takes effect only with the NEXT session (read-once instead of read-per-tick semantics) — deliberate, mirrors the #205 D1 pattern. A restored take still shows no transcript (#229 coupling, wave 3 decides the end behaviour). The ⌫ collision disappears automatically (deleteSurroundingText hits only real text).
- **Verification**: suite forced green (`:app:test :core:test --rerun-tasks`, 903 `:app` tests), `lintDebug` green, release on the Pixel 10a (`68251JEA307489`); OnePlus + A03 not connected — reinstall pending. Pins: `imeLivePreview defaults to off - Send is the only commit`, `the transcript survives the live-preview default off` (transcript grows, `composingWrites == 0`), `the IME's own session opens the transcript gate with the preview off` (controller level).
- **Owner check (open)**: dictation in Markor → field stays empty → Send → EXACTLY the polished text lies once in the field.

## 2026-11-25: #205 — the live preview is implemented (one deviation from the decision table)

The owner decisions D1–D6 stand unchanged; they are implemented in
`service/LivePreview.kt` (app-wide state + the pure policy objects),
`service/EditorPort.kt` (the editor seam) and the IME. One spot of the
D3 table was **not unambiguous** and was resolved in favour of invariant 5
("never a duplicate"):

- **Decision: on bind, `B + P` means "committed prefix K = P", not
  "composition survived".** `setComposingText` **replaces** the
  composing region; if `B + P` are in the field and P is already committed, sending P again
  would duplicate the field. The platform commits at every
  field end (`onFinishInput` → `finishComposingText`), so K = P is the
  normal case of a rebind (D3 says this itself). The table row
  "`B + P` ⇒ resend" applies to the **tick on the live connection**, where
  `B + K + sent` allows replacing the region; on bind it is never
  executed. Consequence: a dictation that survives a rotation ends raw
  complete (`SUFFIX_APPENDED` or `COMMITTED_BY_APP`) with Q in the
  clipboard — exactly the owner sentence "roh oder poliert, egal; vollständig
  ist die Anforderung".
- **Decision: trim B by the selection on the first append.** The first
  compose write replaces the selection; without the trim B would contain
  the selected text and the restore guard (`window == B`) could never match after
  clearing the composition.
- **Decision: a tick with an unreadable window only aborts the DISPLAY**
  (`streamAborted`); delivery is decided by the terminal step. An
  unreadable field at the terminal is `MISMATCH` (insert nothing, Q into
  clipboard), a never-written field `UNREADABLE` (today's path).

## 2026-11-25: #205 — the live preview is decided (replaces #190)

#190 was closed as *superseded*; all owner decisions are in
#205 as D1–D6. What changed compared to the #190 draft:

- **Display tick instead of "cadence"**: one jump per finished fragment. No
  additional STT/LLM requests, no second display cadence, no shortened
  production slice, no streaming STT. Measured 20 s (gregor/ogg), 137 s
  (GROQ); bootstrap 21 s, lower bound `8 s/(1−p)` ≈ 11 s. A dictation shorter than
  one slice shows nothing — accepted.
- **Rotation = nav bar closing**: one mechanism. The platform commits at
  field end (`onFinishInput` → `finishComposingText`), so K is the
  normal case. Reconciliation on bind against the window probe (`B+P` / only `B` /
  `B+K`); **verified** resumption is allowed — the earlier
  invariant 4 ("never compose again") applies only unverified now.
- **Streaming state app-wide** (next to the controller): after an
  IME instance death, `Completed(redelivered = true)` arrives at an instance without
  memory; instance-bound state would turn the blind insert into a
  K field into the forbidden duplicate (invariant 5).
- **Terminal cascade E → B → A** for `0 < K < P`: continue display, otherwise
  append raw suffix (cursor verification, marker stripped), otherwise nothing +
  clipboard. Never delete; **invariant 2** is narrowed to the streaming path
  (deletion only as an explicit user action).
- **Invariant 1** applies "on the connection that streamed"; **I6** no
  additional costs; **I7** marker and intermediate text are never delivery text.
- **New seam `EditorPort`**: there is no fake `InputConnection`, and
  `insertResultText` sits above the commit — without this seam the
  composing side is not testable.
- Material: `docs/design/190-live-vorschau-begriffe.pdf` (9 pages, `a9ef070`);
  to be extended with the cadence section and these decisions.

## 2026-11-22/23: #190 — the intermediate display runs via the composing region, the end state stays #116 option C

The dictation should grow in the target field while transcribing — and after Send
the field should look like today. Both together are only a display question:
`setComposingText` (previously nowhere in the repo) is the only channel the
IME owns that is not input from the client. The change of direction against
#116 option C is deliberate — but only for the DISPLAY; the end state stays
option C. Six points (Q1–Q6) the owner decided individually on 2026-11-23.

- **Composing instead of commit — never a rewrite, and always ONE region.**
  `setComposingText` REPLACES the composing region; there is no "append to
  composition". Thus a single region carries the whole intermediate text, and every
  fragment append sends it completely anew (a few KB IPC, irrelevant). The
  event therefore carries the joined, echo-trimmed snapshot (`snapshot()`),
  no delta — otherwise seam duplicates would be on screen that the end text
  does not have. On Send the region is DISCARDED (`setComposingText("", 1)`),
  afterwards today's path runs unchanged: `commitWithSpacing(polished)` →
  `InsertionSpacingPolicy` → `commitText`. `deleteSurroundingText` on
  committed text stays forbidden — that was the actual #116 rock
  (selection state, auto-edits, foreign compose regions).
- **The terminal path is frozen.** Every result that inserts nothing today
  clears the composing region and inserts nothing: X/cancel
  (#113 salvage stays clipboard), **flush (#86)** (whose audio is deliberately
  discarded — the intermediate display must disappear with it), STT error,
  parked PAUSED, AUTH/BUDGET/OFFLINE latch. #118 phase B stays untouched:
  streaming cannot change what lands.
- **Selection at session start (#190/Q1):** snapshot via
  `getSelectedText(GET_TEXT_WITH_STYLES)` + range, BEFORE the first append.
  Non-null ⇒ on every non-delivering outcome write it back
  (`setComposingText(snapshot)` → `finishComposingText()` → `setSelection`) —
  a committed edit plus re-selection (TextWatcher, undo, Markor dirty;
  styles only as far as the editor accepts spanned commits). Restore only if
  the before window still matches, otherwise snapshot into the clipboard +
  `ime_selection_restore_failed`. **`null` ⇒ stream anyway**, without snapshot,
  without restore, without toast (`selectionUnreadable`): the API cannot distinguish "no selection"
  from "I'm not saying", and the owner prefers the display over the data.
  "Nothing is committed and replaced later" thus applies only to the SEND path now;
  a cancel is deliberately lossy in such apps.
- **Guard = before window (#190/Q3).** `getTextBeforeCursor(n)` over the whole
  intermediate text is not implementable (costs, Capps, `null`) — compared
  is a ~64-character window against the before window remembered at the first append
  plus tail of the intermediate text. The FIRST failure only stops
  appending (`streamAborted`), it does NOT decide delivery; authority
  is the terminal check after discarding (window must be exactly the
  before window again — comparing against the before window instead of against
  "our text" prevents the false positive when the dictation ends with the same
  words that stand before it). If the field is unreadable from the start, nothing is
  streamed at all (today's path, blind commit) — never write into a field
  that one cannot read.
- **Three terminal outcomes (#190/Q4), not two.** (a) Window = before window ⇒
  insert polished text via today's path (`CLEARED`). (b) The field ends
  with our intermediate text ⇒ the client kept it as committed text —
  rotation/rebind, focus loss (committing a composition is the
  platform contract, not an app error) or an editor that treats `setComposingText` like
  `commitText`. Then insert NOTHING, polished text into the
  clipboard and toast `ime_raw_kept` ("Raw text kept — polished version
  copied"): the text is there, only raw — the owner rule "roh oder poliert, egal"
  is met, no duplicate (`COMMITTED_BY_APP`). (c) Everything else ⇒ insert
  nothing, clipboard + `ime_polished_copied` (`MISMATCH`). The
  #118 taxonomy (`LIVE`/`REDELIVERED`/`RAW_RESCUE_PARTIAL`) stays untouched;
  the terminal record additively gets `streamed`/`streamOutcome`.
- **`<pending>` for a finally failed fragment (#190/Q5).** A
  fragment failure is NOT session-fatal (only AUTH/BUDGET/OFFLINE latch),
  later fragments transcribe on — the hole thus arises already during
  recording, not only at the drain. Display: one `<pending>` per
  contiguous gap, **only in the display join** (never in `Drained.text`, never in the
  delivered text); with `COMMITTED_BY_APP` it stays as an honest trace in the field.
  If the IME process dies, the intermediate text stays in the client — accepted,
  not a bug (better than an empty field; the audio is in the #152 journal).
- **Rotation does not re-establish a composition — and the client may keep the text.**
  The span dies with the input view; a rebuild would be a
  second truth about text that nobody committed. The client can save and
  restore the field including our intermediate text (platform, not an
  error) — then it lands as committed raw text in the field, the terminal check
  recognises (b) and puts the polished version into the clipboard. Granted:
  a rotation dictation thus ends raw in the field instead of polished like today; that is
  NOT repaired by deleting the restored text.
- **Kill switch (#190/Q6):** settings toggle "Live preview in the text field"
  (`SettingsStore.imeLivePreview`, key `ime_live_preview`, default ON), read
  at session start. OFF ⇒ zero composing writes, byte-identical to today.
  That is the only way out for a client that commits the intermediate text immediately
  (otherwise the polished text lands only in the clipboard) — deliberately
  NO package blacklist, no heuristic, no compatibility mode.
- **The owner accepted the side effects:** in a plain `EditText`
  (Markor, settings fields) the intermediate text is presumably underlined,
  `TextWatcher` fire per fragment (drafts, Markor dirty), app autocomplete and
  spell check see composing words, and an app Send in the middle of a dictation can send the
  raw intermediate text. "Exactly like today" applies to **field content and
  cursor after Send**, not to the event history of the app.
- **Rejected:** a pure bar preview without field write access (the
  risk-free counter-model — the wish is to see the app fill up); any
  sentence-wise or per-fragment polishing (#116 decision: ONE full-context pass);
  partial results on the `RecognitionService` surface (Gboard mic, API 31+ —
  own surface, own issue; `partialResults` is unused today); any
  per-app workaround (package blacklist via `EditorInfo.packageName` would be
  technically possible and is rejected).
- **Decided, not built:** the implementation stands behind #188, #191, #156 and
  the open owner device checks. One issue, not an epic — the scope that would have made it a
  "big rock" is explicitly gone.

## 2026-11-19: #175 — the exit decides the keyboard; `switchBackAfterSend` is gone; the Workbench/IME boundary clarified

**[superseded by #277 — only the SEND half: Send closes the keyboard
now via `requestHideSelf(0)`. The X/gear contract and the rationale against
the setting stay in force.]**

- **The contract (owner decision):** **Send** ⇒ Polished stays the default IME
  (#174 delivers the mechanism). **X** ⇒ the previous typing keyboard comes
  back, exactly as before (#155): pause a running take, resolve the last-used
  keyboard with `SwitchTargetPolicy`, `switchInputMethod`; no target or an
  ineffective switch ⇒ `openKeyboardSettings()`. **Gear** ⇒ typing keyboard +
  Settings, unchanged and deliberate (2026-09-07 #72): Settings' EditTexts
  cannot be filled by a voice IME, and no app can switch itself back
  afterwards with public APIs.
- **Why the setting died instead of being kept as an override:** with Send
  never switching, `switchBackAfterSend` had exactly one remaining effect —
  resurrecting the behaviour #174 removes. A preference that can only undo a
  decided contract is a trap for the next reader.
- **No prefs migration.** The key simply stops being read; a stale
  `switch_back_after_send` boolean in SharedPreferences is inert. (Removing it
  would need a write on every startup for a value nothing consumes.)
- **Removed:** `SettingsStore.switchBackAfterSend` + its key, the Settings
  checkbox and its hint (`activity_settings.xml`), both strings, the load/save
  pair in `SettingsActivity`, and the two `SettingsStoreTest` cases.
  `README.md` and `docs/help.html` now state the contract; the help gains a
  "Send and the keyboard" section and names the gear exception explicitly.
- **#166 boundary clarified on the owner's wording** — "die Workbench ist
  einfach ein Textmanager, die IME bleibt eine Tastatureingabe, und die
  scheinbare Verletzung ist keine": nothing forces the IME into the
  Workbench. Entering the Workbench while another keyboard is active starts
  no dictation — by design. The user dictates with that keyboard's mic key,
  which calls our delegated `RecognitionService` (enabled from API 31,
  `values-v31/bools.xml`) into the focused field; `callerPackage` still forces
  raw inside our own app (#168), and since #176 nothing polishes a Workbench
  dictation automatically — it stays raw until a polish button is tapped
  (#178). No
  `privateImeOptions` protocol, no Activity-hosted recording bar — both were
  evaluated and rejected as unnecessary machinery.
- **Also confirmed (no code change):** the IME inserts exactly ONCE, with the
  finished (already polished) text — #116 option C, recorded 2026-10-07. There
  is no fragment-by-fragment insertion into the field and therefore no
  "replace the raw text with the polished text" step to build; the fragment
  progress is visible only in the stage line.
- **NO version bump (owner policy).**

## 2026-11-19: #174 — Send behaves like a normal keyboard: the voice keyboard stays, nothing switches, nothing hides

**[superseded by #277: Send closes the keyboard (`requestHideSelf(0)`),
without switching the IME. "Nothing hides" no longer applies; "nothing switches"
remains.]**

Owner report: "eine normale Tastatur wird ausgeblendet, wenn ich im
Navigationsmenü die Pfeiltaste nach unten drücke … unsere Tastatur sollte
genauso arbeiten." **This entry supersedes #133's automatic post-send switch
and the `requestHideSelf(0)` that closed that path.**

- **What happens on a successful send:** the finished (already polished, #116
  option C) text is committed ONCE via `insertResultText` → `commitWithSpacing`,
  the app-usage learning runs, and that is all. No `switchInputMethod`, no
  `requestHideSelf(0)`, no policy object.
- **Why the policy is gone rather than inverted:** the old
  `PostSendSwitchPolicy.decide(autoSwitch, target)` existed only to choose
  between SWITCH and HIDE_ONLY. With both arms removed there is no decision
  left; a policy object that always returns the same answer is noise.
- **Hiding is the platform's contract.** The navigation-bar down arrow / Back
  dismisses the input view; because the *default* IME was never touched, the
  next focus opens Polished again. That is exactly the typing-keyboard
  behaviour the owner asked for, and it makes the "always Polished next after
  Send" rule (#175) true by construction. Only `switchInputMethod` changes the
  default IME; `requestHideSelf` never did (PITFALLS, #155).
- **Leaving the voice keyboard is the X's job** (#155, contract in #175):
  pause a running take, resolve the last-used typing keyboard, switch. The
  gear keeps its documented switch (DECISIONS 2026-09-07 #72): Settings'
  EditTexts cannot be filled by a voice IME, and an automatic return is
  impossible with public APIs. **[Clarified 2026-12-15 by #290: since #290
  the bind to a digit field (number/phone/date) also hands off automatically to the
  typing keyboard — the sentence means the post-send/return path and the manual
  path, not the field bind.]**
- **Testability change:** the class is `open` and the success path is
  `internal fun handleCompletedSuccess(text, event)` with the single insertion
  point factored out as `internal open fun insertResultText(text)`.
  `ImeCompletedHandoverTest` (Robolectric) subclasses the service, records
  `switchInputMethod`/`requestHideSelf`/`insertResultText`, and pins: one
  insert, zero switches, zero hides — for the live and the redelivered
  (`pendingResult`) path alike. The seam exists for the recording subclass
  only; there is no production caller besides `onEvent`.
- **Unchanged on purpose:** the failure path (toast + PAUSED parking, the
  keyboard stays), rotation/`onFinishInputView` pause, the `onDestroy` state
  matrix, and #138's consume-once guard — that guard protects every *other*
  teardown (rotation, process death, a later X), not just the removed switch.
- **NO version bump (owner policy).**

## 2026-11-13/14: #161–#164 — the app owns its text palette, and only our own palette is gated

> **Superseded by #314 (2026-12-21, "Farben gehören dem Betriebssystem"):** the own
> text palette, the selectors and the WCAG gates are deleted; the keyboard carries the
> app theme and inherits the system colours. See the #314 entry below and
> `decisions/foundations.md`.

- **The app theme declares its own `textColorPrimary/Secondary/Tertiary` (owner decision).** The audit measured the shipped palette at 16 light-mode failures (secondary `#70777C` on `#F0F0F3` = 4.00:1 in 13 rows, accent-as-text 3.99:1, disabled 1.88:1). Inheriting the platform's translucent greys means every OEM night skin decides our legibility — and #160 proved an OEM skin can even point those attributes at selectors. So the theme owns the palette through `res/color/text_{primary,secondary,tertiary}.xml` selectors over `values`/`values-night` colour pairs (light `#212121`/`#4A4A4A`/`#666666`, night `#FFFFFF`/`#C0C0C0`/`#A0A0A0`), opaque by construction. The alternative — patching individual screens — was rejected: it fixes the 16 rows and leaves the mechanism.
- **The `_enabled` suffix is a hard naming rule, not taste.** `res/color/text_primary.xml` and `<color name="text_primary">` are the SAME resource id, so the enabled colour is `text_primary_enabled` and the disabled one `text_disabled`. Renaming either back collides at build time.
- **Disabled text must reach 3.0:1, hence own disabled entries (owner decision).** The platform's 26 % black measured 1.88:1 on the "Forget" button. WCAG exempts disabled controls, but an unreadable button is a defect regardless — so each selector carries an explicit `state_enabled="false"` entry (`#808080` light / `#8A8A8A` night = 3.47 / 5.0) and the gate enforces 3.0 there.
- **OEM-theme runs are measured but NOT gated (owner decision).** The audit runs every screen under `Theme.Material`/`Theme.Material.Light` (the selector-based OEM shape) because that is where #160's class of bug lives, but a foreign skin's palette is not ours: those runs assert the mechanic (the walk matched, no invisible text) and print the ratios for triage, while the zero-violation gate applies to the app theme only. Gating a foreign palette would produce red builds we cannot fix.
- **Thresholds: 4.5 normal / 3.0 large / 3.0 disabled, and "large" means bounds AND measured glyph height ≥ 18 sp.** Nothing in this app qualifies as large, so the effective floor is 4.5 for all enabled text — the large rule exists so the gate cannot be softened later by relabelling a row.
- **`TextContrast` stays declared in `lint.xml` although it does not exist in lint 32.1.1 (AGP 9.1.1).** Verified by jar inspection and empirically. Removing the declaration would hide the intent; keeping it silently does nothing. Decision: keep it, document it as inert in the file and in CONVENTIONS/PITFALLS, and treat `XmlColorPolicyTest` as the effective gate. The lint baseline (91 entries: 2 pre-existing errors, 88 warnings) is accepted as-is — it must never gain a contrast issue.
- **The render test is opt-in, not part of the required suite.** It costs > 10 s and depends on Robolectric `NATIVE` graphics internals; promotion needs 10 identical consecutive runs, two green CI weeks and < 10 s inside the suite, and any non-reproducible verdict reverts it (criteria in CONVENTIONS).
- **NO version bump for #161–#164 (owner policy).** The palette is user-visible but rides the next release with its own bump; shipping a build for it alone would burn a version number for a change no store listing mentions.

## 2026-11-13: #157 — the IME pads itself away from the navigation bar, unconditionally

- **The problem only exists from API 35, and it is a platform change, not an app setting.** Same build, same 3-button navigation, two AVDs: API 31 keeps the IME content above the nav bar (the platform applies the inset to the IME window's content), API 35 lays the IME window out edge-to-edge (`[0,2058][1080,2400]` against a nav bar at `[0,2274][1080,2400]`). So the "targetSdk 36 ⇒ edge-to-edge" explanation in the report was right about the trigger and wrong about the mechanism (it is not the Activity enforcement; the IME window itself stopped insetting its content).
- **No SDK gate.** The alternative — `if (SDK_INT >= 35)` — would encode a guess. Measured instead: on API 31 the root view never receives an inset dispatch (the platform consumes it at the decor; the trace line never appears), so the same listener is inert there. A gate would only protect against double padding that provably does not happen, and would hide the mechanism from the next reader. If a future OEM reports the opposite (31 with a dispatch), the trace line will show it immediately.
- **Padding is recomputed from the XML base, never appended.** Insets are dispatched repeatedly (show, rebind after rotation, split-screen); appending to `root.paddingBottom` grows the keyboard on every event. The listener therefore carries the base paddings captured at inflation.
- **`max`, not sum, per side.** In landscape the 3-button navigation bar sits inside the cutout region; summing both would over-pad the bottom row sideways.
- **The insets stay unconsumed** (the listener returns them): the IME window itself is still placed by the platform from them.
- **Amended 2026-12-16 by #216:** the padding source grew a fourth candidate — the window-relative
  `getInsetsIgnoringVisibility(navigationBars())` merged per side with `navigationBars()` and
  `displayCutout()` via `max` (OEM case: One UI dispatches zero or a too-small visible inset). The
  #157 rules stand unchanged: no SDK gate, rebuild from the XML base, `max` not sum, insets
  unconsumed. The no-gate reasoning holds only down to API 30 for the new candidate — below API 30
  `getInsetsIgnoringVisibility` has no window-relative nav value (compat fallback, N12); the new
  dispatch cases are pinned at `@Config(sdk = [34, 35])`. See the 2026-12-16 entry.

## 2026-11-12: #155 — the IME loses its top-row keyboard button; the X hands the field back to the typing keyboard
- **Trigger (owner request):** the keyboard-switch button at the far left of the top row was redundant next to the bottom row, and the language spinner (`layout_weight="1"`) was cramped. The button is **removed without replacement**: the spinner grows into the freed 36 dp + 8 dp margin automatically.
- **The X inherits the switch:** `ime_cancel_button` → `ime_switch_button` (icon and geometry unchanged), handler = the removed button's body verbatim — pause a running take, `resolveKeyKeyboardTarget(selfId)`, `switchInputMethod(target)`; no target or an ineffective switch → `openKeyboardSettings()`.
- **The X no longer cancels:** `controller.cancel()` and `requestHideSelf(0)` are gone from it. Discarding is the trash button's job (`flush()` — clears audio + timer, stays in the keyboard). Consequence, accepted: throwing a take away and leaving costs two taps (trash, then X), and the #113 clipboard salvage on an *explicit* cancel is no longer reachable from the bar (it still fires on app/field change and on the `onDestroy` IDLE cancel).
- **The X always switches — NOT gated by `switchBackAfterSend`:** that setting governs only the automatic post-send switch (`PostSendSwitchPolicy`). Gating the X as well would leave no manual way out of the voice keyboard once the second switch control is gone.
- **#134 salvage untouched:** `onStartInputView`/`AutoStartPolicy` (PAUSED + different field/app → `cancel()` + #113 salvage + fresh recording) and the `onDestroy` IDLE cancel remain the only discard-on-context-change path. The pause the X performs is exactly what makes the same-field return resume the dictation.
- **Renames:** `ime_cancel`/`ime_cancel_desc`/`ime_cancel_hint` deleted; `ime_switch_keyboard_desc` ("Switch keyboard") and `ime_switch_hint` ("Keyboard — back to your text keyboard") now belong to the X, and `ImeHintPolicy` maps `ime_switch_button` → `ime_switch_hint`. `docs/help.html`'s interactive demo follows (top row without the switch key, X labelled "Keyboard").
- **Rejected alternative — gate the X by `switchBackAfterSend`:** consistent-looking, but with the top-row button gone it would strand users in the voice keyboard whenever the setting is off; the setting is about *automatic* behaviour, the X is the explicit gesture.
- **Out of scope (deliberate):** no version bump, no `docs/marketing/*` edits, no pipeline/session behaviour change.

## 2026-11-12: #154 — UI speaks LLM (inverted IME toggle), Settings raw-mode checkbox removed, one language entry "LLM, keep language"
- **Trigger (owner request):** the label "RAW" described the *implementation*, not the *choice*. Users do not think "skip the LLM", they think "do I want the polish?". So the bar checkbox now reads **LLM** and means what it says: checked = the LLM polishes (and translates when a target language is set), unchecked = plain transcription.
- **UI-only inversion (binding):** `SettingsStore.rawMode`, the preference key `raw_mode`, `PipelineOutcome.rawMode`, `SessionBundle` (`provider.rawMode`/`llm.rawMode`) and the analyzer DTOs are UNCHANGED. The inversion lives at exactly two call sites in the IME — `llmCheckbox.isChecked = !settings.rawMode` and `settings.rawMode = !isChecked` — plus `updateLanguageEnabled()` (spinner enabled only while the LLM is on). Consequence: no preference migration, no forensic-format break, and existing bundles keep their meaning.
- **Settings checkbox removed:** `raw_mode` (CheckBox + string + `rawModeCheckbox` field/load/save in `SettingsActivity`) is gone — the IME toggle is the single place, and it already persists immediately, so the state survives restarts. The Settings screen keeps the target-language dropdown.
- **Language entry unified:** both language constants are `"LLM, keep language"`, one source (`CustomLanguages.NONE_TARGET_LANGUAGE`, re-exported by `LanguageOptions`). The old split ("Polish only" for the narrow IME bar, "None (polish only)" for Settings) existed only because the IME bar is narrow; the new label is equally long, so two variants would only invite drift.
- **Rejected alternative — rename + migrate the stored setting** (e.g. `llm_mode`, default true, one-shot migration of `raw_mode`): it touches three persisted/forensic surfaces for zero user-visible gain, can silently flip the behaviour of existing installs if the migration misses, and would desynchronise the analyzer's existing bundles. Renaming the *UI* names only (`ime_llm`, `quick_llm`) keeps the vocabulary honest where users see it.
- **Out of scope (deliberate):** no version bump (rides the next release), no marketing-post edits (`docs/marketing/*` are version-free), no pipeline behaviour change.

## 2026-10-13: #133 shipped — auto-switch back to the typing keyboard after a successful send (default ON, silent-hide fallback)
- **Two owner decisions deviate from the issue body:** (a) the new `switchBackAfterSend` setting defaults to **ON** (the body proposed opt-in/OFF to preserve existing behaviour — the owner explicitly wants the new behaviour as the default; existing users get it on upgrade since a missing prefs key reads `true`); (b) the "no typing keyboard available" fallback is a **silent hide**, NOT an auto-open of the system keyboard settings — with the feature default ON, auto-opening settings after every dictation would be intrusive for users who have only Polished enabled. The MANUAL keyboard-switch button keeps its settings-screen fallback unchanged.
- **Shape:** pure `service/PostSendSwitchPolicy.decide(autoSwitch, target)` → `SWITCH` / `HIDE_ONLY` (enum, matching the `ImeStartDecision` object+enum style; no sealed hierarchy needed since the caller already holds the resolved target string). The target comes from the EXISTING `resolveKeyKeyboardTarget()` / `SwitchTargetPolicy` — no duplicated history parsing.
- **Firing point:** in the IME's `Event.Completed` SUCCESS branch only, between `commitWithSpacing(text)` and `requestHideSelf(0)`. Ordering fact verified in `VoiceSessionController`: `Completed` is emitted BEFORE the `IDLE` transition on success (and the recording is already stopped at send), so the switch only ever fires on a finished, successfully inserted session — the issue's "switch only after IDLE with inserted text" edge case is satisfied without extra plumbing. Cancel and pipeline-failure paths stay on the voice keyboard for retry; a failed `switchInputMethod` degrades to the plain hide (no loops, no settings detour).
- **Delegated RecognitionService route needs NO guard:** `PolishedRecognitionService` never calls `switchInputMethod` at all (the calling keyboard owns insertion and re-shows itself), so the auto-switch is a no-op there by construction.
- **Tests:** +3 (`PostSendSwitchPolicyTest`: on+target → SWITCH, off → HIDE_ONLY, null target → HIDE_ONLY) +2 (`SettingsStoreTest`: default-true, round-trip) → suite **479 green**; `assembleRelease` green.

## 2026-10-05: The voice-input notification uses a custom widened mic vector (#109)
- **Choice**: The ongoing voice-input notification uses a custom 24dp vector `app/src/main/res/drawable/ic_notification_mic.xml` (variant **B**) as its small icon instead of the platform bitmap `android.R.drawable.ic_btn_speak_now` — in **both** notification paths: `PolishedVoiceInputIME` (channel `voice_recognition_ime`, id 1002) and `PolishedRecognitionService` (channel `voice_recognition_service`, id 1003). Variant B reconstructs the AOSP silhouette (studio/condenser mic: capsule + yoke arms + stem + elliptical foot) with the capsule widened ~20 %; bolder alternatives **C** (~+38 %) and **D** (~+51 %) are kept as drop-in vectors in `docs/design/notification-icon/`.
- **Reason**: The platform icon is a **bitmap** (`drawable-*dpi/ic_btn_speak_now.png`), not a vector, whose capsule is only ~5.5 units wide in a 24-unit box and reads too narrow in the status bar. The notification is ours, so its icon is fully under our design control. (The green mic/dot shown next to it on Android 12+ is the SystemUI privacy indicator and is **not** customisable.)
- **Trade-off**: Android renders notification small icons as a **monochrome (alpha) silhouette** — the system tints it, so only shape/size is ours, not colour. Android `VectorDrawable` has **no `<ellipse>`/`<rect>`** — the elliptical foot is a `<path>` (`a rx,ry 0 1 0 …`). Variant B is the owner's pick; C/D ship only as design references (not wired into the APK).
- **Out of scope**: the notification channel name/description and the notification texts; requesting `POST_NOTIFICATIONS` (Android 13+ still hides the notification; only the system privacy indicator remains).
- **Verification**: `./gradlew test` + `./gradlew assembleRelease` (+ `lintVitalRelease`) green; the on-device visual check (owner, Android 12 OnePlus) is **pending**.

## 2026-10-03: Line-wrap breaks at hyphens, URL-safe and orphan-free (#103)
- **Choice**: `LineWrapPolicy` splits a word after `-`, `–` (U+2013) or `—` (U+2014) as an additional break opportunity, keeping the dash at the end of the line; the break point is chosen classically greedily (last dash that fits). A fragment shorter than `MIN_DASH_FRAGMENT = 4` on **either** side of a dash is merged with its neighbour, so no orphan fragment (`a-` / `-a`) ends up alone on a line (short fragments merge forward, a short tail backward). URL-like whitespace tokens (`^[A-Za-z][A-Za-z0-9+.-]*://` or `^www\.`, case-insensitive) are never split. U+2011 (non-breaking hyphen) is not a break point. Words without dashes and `width <= 0` are byte-for-byte unchanged; no new setting.
- **Reason**: A long compound (e.g. `Datenschutz-Grundverordnung`) previously occupied a single over-long line because a word was never hard-split. Breaking at existing hyphens fills the configured width without touching ordinary words. The symmetric minimum prevents ugly one- or two-char orphans, and the URL guard preserves the long-standing "long tokens survive intact" property (copy-paste/clickability).
- **Considered**: Minimal variant (split only words longer than the width, move shorter ones whole to the next line) — rejected by the owner in favour of classic greedy, which fills lines better; left-only minimum — rejected in favour of the symmetric rule; splitting URLs — rejected (breaks links); separate on/off setting — rejected as unnecessary since the change is purely additive (only breaks text that already overflowed).
- **Also**: en/em dash were explicitly included in the break set (owner choice); U+2011 stays excluded.
- **Tests**: `LineWrapPolicyTest` +9 (hyphen, hyphen after a preceding word, en/em dash, URL, U+2011, leading-fragment merge, trailing-fragment merge, dash-free regression, `width == 0`). `./gradlew test` green.

## 2026-09-28: Per-app line-wrap width with learned apps (#100)

> **Amended by #296 (2026-12-17):** the wrap no longer happens in `TranscriptionPipeline` with a `callerPackage` parameter; `VoiceSessionController` wraps at the delivery boundary with `settings.wrapWidthFor(sessionCallerPackage)` and leaves the app's own package unwrapped (Q2: own settings text fields included). Workbench Copy/Share apply the global width once; the stored/displayed Workbench text stays unbroken.
- **Choice**: The global `wrapWidth` stays the default; an optional per-app override (`KnownApp(label, lastSeenMs, wrapWidth: Int?)`, `null` = global, `0` = off, `>= 20` = width) is applied. Validation unified to `0 or >= SettingsStore.MIN_WRAP_WIDTH (20)` for both. Resolution happens in `TranscriptionPipeline` via `settingsStore.wrapWidthFor(callerPackage)`; the caller package is captured from `EditorInfo.packageName` (IME) and `RecognitionService.Callback.getCallingUid()` → `PackageManager.getPackagesForUid` (bound service, framework captures the client uid on the binder thread — works on API 29+). Both entry points learn the dictation target only on successful insertion/delivery; own package and blank are ignored.
- **Storage**: A **separate** SharedPreferences file `known_apps` (candidate Option A), so the frequent learner writes and the OS backup stay isolated from `polished_recognition_settings`. Included in Google Auto Backup by default (`allowBackup=true`, no rules) — learned apps/overrides survive a device change. `SettingsStore` keeps an in-memory cache (lazily loaded) so the throttle check is O(1) and no JSON/IO runs on the insertion hot path.
- **Async writes**: All `known_apps` persistence runs on an injectable single-thread daemon executor; failures only `Log.w`. The learner task is **only enqueued when the last dictation in that app is older than 24 h** (or the app is new) — no thread on the common path. Tests inject a direct executor.
- **Settings UI**: Output Control gains a "Line wrap per app" section — dropdown of learned apps (recently-used first) + value field (empty = global) + forget button; empty-state hint. No installed-app scan, no `<queries>`, no new permission.
- **Considered**: app-type categories (rejected — not reliably detectable on Android); `QUERY_ALL_PACKAGES`/installed-app picker (rejected — Play friction, user only wants learned apps); writing on every dictation (rejected — read-modify-write churn); `Binder.getCallingUid()` at dispatch (rejected — `onStartListening` runs on the main thread after the binder identity is lost; `Callback.getCallingUid()` carries it correctly).
- **Tradeoff**: The learned list is re-learned on a fresh install if the user disables OS backup; persisted `lastSeen` ordering is coarse (up to 24 h stale between writes; refined for the running process by #102's in-memory MRU). API tokens remaining in Auto Backup is tracked separately (#101).

## 2026-09-24: Redundant IME timer/spinner divider removed (#97)
- **Choice**: `ime_rec_timer_divider` deleted from `ime_voice_input.xml` and `PolishedVoiceInputIME` (property, `findViewById`, three visibility writes in `updateRecTimer`). `ime_quick_settings_divider` remains the single separator before the language spinner. Commit `0a91a8e`.
- **Reason**: #88 (`9939418`) moved the spinner behind the timer, leaving `ime_rec_timer_divider` (added in #71 to separate the timer from the then-right Raw checkbox) directly beside `ime_quick_settings_divider` — two bars + 16dp gap between timer and spinner during RECORDING/PAUSED.
- **Tradeoff**: None; pure deletion. Verified `./gradlew test` green.

## 2026-09-24: IME bottom-row icons unified — 24dp / 1.6 stroke, line backspace cross, full-height cancel (#95)
- **Choice**: All five bottom-row ImageButtons render 24dp-intrinsic vectors (`scaleX/Y=1.5` → 36dp): `ic_close`/`ic_pause`/`ic_resume`/`ic_send` bumped 18dp→24dp; `ic_pause` bars stretched to y3–21; `ic_close` `strokeWidth` 2→1.6 and its X stretched to full height (y3–21, like trash/pause/send); `ic_backspace` inner X redrawn as two line strokes (was a stroked closed polygon → hollow/"outlined" look), outline+X both 1.6; `ic_delete_outline` lid redrawn as a single 1.6 rim line + handle (was a 2-unit band whose lower edge merged with the can top → visibly thick).
- **Reason**: Owner visual review — cancel/pause/send looked optically smaller than backspace/trash (intrinsic 18dp vs 24dp); backspace X looked outlined; trash rim a touch too thick; pause not full height.
- **Tradeoff**: `ic_backspace` wrapped in `<group android:scaleX/Y="0.9333">` with `strokeWidth 1.714` (net screen stroke 1.6) to shrink it ~5% **and** move the right edge off x=24, where the 1.6 stroke was half-clipped by the viewport (only 0.8 visible). All four small drawables are IME-only (`VoiceRecognitionActivity` removed in #61); `ic_delete_outline` stays shared with the Settings language rows. Commits `0882890` + `15fea5b`, owner feel-check "wunderbar".

## 2026-09-20: #84 + #88 closed (feel-checks passed); spacing watch verified; social preview built (#74)
- **Choice**: Owner passed both feel-checks — #84 (airplane-mode retry) and #88 (long-press hints) closed as completed, both shipped in v1.3.0. Insertion-spacing rules (#66/#73) verified working nicely in daily use — watch stays passive (refine only on new reports). Social preview: `docs/img/social-preview.png` (1280×640, PIL/Noto, icon + tagline + pipeline strip + phone crop) ready for owner upload in GitHub settings; repo text suggestions delivered (description/homepage/topics).
- **Reason**: Closes the v1.3.0 verification loop; everything implemented this cycle is now either closed or in release watch.

## 2026-09-19: Long-press overlay hint Toast, two broken attempts removed (#88, OPEN)
- **Choice**: `service/ImeHintPolicy` maps the 4 lower-row buttons to fixed detailed hints (new `ime_cancel_hint`/`ime_flush_hint`/`ime_mic_send_hint`/`ime_pause_resume_hint`; top row has none). The IME shows the hint as a `Toast` at the top of the screen on long-press (consumed, no tap) and cancels it on finger lift — visible only while pressed, never under the thumb, never touching IME layout. Touch listener returns false so single taps are byte-for-byte the old path.
- **Reason**: Two failed attempts per owner: (1) `android:tooltipText` pops up under the thumb — unreadable; (2) press-hold text in the stage line shifts the bar mid-tap (release lands off-button, single taps die) and forces itself into the IME layout.
- **Tradeoff**: A held press past the Toast duration (~3.5 s) outlives the popup until release re-shows nothing — accepted, holding help that long is not a real flow. `ImeHintPolicyTest` locks mapping + wording. Follow-up `6614ec1`: mic-icon remnants removed (send icon + `ime_send_desc` in all 4 states, `ime_send_button` rename, dead `ime_record`/`ime_stop`/`ime_mic_desc` + `ic_mic.xml` deleted, sweep verified clean), send-only `ime_send_hint`, single reused Toast (consecutive-press fix). Deliberately kept: `AudioRecorder`/mic FGS/`RECORD_AUDIO` (capture path) + notification mic icon (accurate while recording). On-device feel-check pending.

## 2026-09-19: Volume-independent sine blink during recording, RMS chain deleted (#87, CLOSED)
- **Choice**: RECORDING pulse is a pure sine blink — linear 0..2π phase `ValueAnimator` (1333 ms exact = 2000/1.5, RESTART, `LinearInterpolator`) driving the pure `PulseAlphaPolicy.blinkAlpha(phase, floor, ceil)` → 0.3↔1.0 (floor 0.3, ceil 1.0 per owner; ceil extended to full 1 on explicit confirmation). The sine eases in/out at the extrema with no keyframes and no dwell. `PulseAlphaPolicy.target(state, breathAlpha)` is single-value; non-RECORDING states stay pinned to full opacity (#77 rule unchanged). Deleted: `RmsAlphaMapper` + test, `Event.RmsChanged`/`SpeechBegin`, `AudioRecorderListener`, per-buffer `computePcmRms` + its 6 regression tests; `AudioRecorder.start()/resume()` take no listener and the capture thread only appends PCM.
- **Reason**: Owner request — remove the volume-dependent blinking, don't go as low as the 0.15 floor, ~1.5× faster. The RMS chain's only consumer was the pulse (`SpeechBegin` was already a no-op in the IME), so full removal leaves no dead audio-thread work (no per-buffer sqrt, no EMA).
- **Tradeoff**: Recording loudness no longer influences the UI at all (silence and speech look identical); the deleted sign-correction/noise-gate knowledge moves to HISTORY.md for any future audio-coupled UI. 5 new sine-mapping tests; suite 244→235, green + `assembleRelease` green. On-device feel-check PASSED by owner 2026-09-19 — issue closed.

## 2026-09-17: REC time counter in IME bar, divider-framed right of language dropdown (#71)
- **Choice**: New `ime_rec_timer` TextView (monospace, 13sp) + `ime_rec_timer_divider` in `ime_voice_input.xml`, placed between the language spinner and the Raw checkbox (Raw stays at the right edge); pure `service/RecTimeFormatter` (`recording()` → "REC m:ss", `paused()` → frozen "m:ss"); 1 s main-handler tick in `PolishedVoiceInputIME.updateRecTimer()` fed by `VoiceSessionController.recordedDurationMs()` (active mic time only, pauses excluded). PAUSED shows option (a) from the ticket (frozen, no REC prefix); notification unchanged (IME bar only).
- **Reason**: Owner request — deterministic recording indicator alongside the pulse; adaptive noise floor stays dropped per the earlier #71 decision.
- **Tradeoff**: Tick granularity is 1 s (no sub-second display); format string lives in code, not in `strings.xml` (single testable source).

## 2026-09-16: Configurable output line-wrap, 0 to disable, default 80 (#81)

> **Amended by #296 (2026-12-17):** the wrap moved from `TranscriptionPipeline` to the delivery boundary (`VoiceSessionController`); the Workbench's own text is stored/displayed unwrapped, while Copy/Share apply the global width once to the payload.
- **Choice**: `SettingsStore.wrapWidth` (Int, default 80, `0` = disabled) + pure `pipeline/LineWrapPolicy` greedy word-wrap applied to the final text in `TranscriptionPipeline` (both raw and LLM paths, before `InsertionSpacingPolicy` padding in the IME). Settings UI: numeric `EditText` (`inputType="number"`) + quick-set buttons 80/120/200/0-off + validation (0 or ≥10).
- **Reason**: Owner request — on-demand wrapping at 80/90/200 chars, fully disableable via 0, default 80.
- **Tradeoff**: Wrapping runs before spacing padding, so the trailing space from `InsertionSpacingPolicy` can push a line 1 char over width — accepted (padding correctness beats exact width). Long single words are never hard-split (URLs survive).

## 2026-09-13: IME pulse applies only while RECORDING; all other states full opacity (#77)
- **Choice**: Extract `service/PulseAlphaPolicy.target(state, breathAlpha, voiceAlpha)` — returns `maxOf(breathAlpha, voiceAlpha)` only in `RECORDING`, else `1f`. `PolishedVoiceInputIME.applyAlpha()` delegates to it.
- **Reason**: Pausing during the breathing cycle's deep/dwell phase cancelled the animator but left the last animated `breathAlpha` (floor 0.15) applied; since `RmsChanged` is only honored in `RECORDING`, nothing ever lifted it and the IME froze near-invisible in `PAUSED`. The pulse is a *live-recording* indicator, so it has no meaning outside `RECORDING` — full contrast everywhere else (also fixes stale dimming inherited by `IDLE`/`PROCESSING`).
- **Considered**: PAUSED-only override (rejected — leaves `PROCESSING`/`IDLE` able to inherit stale values); resetting `breathAlpha`/`voiceAlpha` on pause (works but implicit and untestable).
- **Tradeoff**: One new policy object + test file; `IDLE` rows now render at `1.0` (previously sat at the leftover `BREATH_CEIL = 0.9`).

## 2026-05-30: `ValueAnimator` blink with ease-in-out
- **Choice**: Replace Coroutine-based blink with `ValueAnimator.ofFloat(0.3f, 1.0f)` using `AccelerateDecelerateInterpolator`, `INFINITE` repeat, `REVERSE` mode
- **Reason**: CSS-like "ease-in-out" smooth pulse instead of abrupt alpha steps. `ValueAnimator` is Android-native and doesn't need a coroutine scope
- **Considered**: `ObjectAnimator` (less control over repeat/reverse), keeping coroutine approach with smoother steps (more code)
- **Tradeoff**: Removed `Job`, `delay`, `isActive` imports. Animator lifecycle tied to manual start/cancel

## 2026-05-30: Blink animation on status text instead of mic button
- **Choice**: `ValueAnimator` on `statusText.alpha` instead of `micButton.alpha`
- **Reason**: Three-button layout removed the large mic button. Blinking "Recording…" text at 28sp provides the visual feedback that recording is active, matching iOS voice memos UX pattern
- **Considered**: Adding a separate indicator dot (extra layout element)
- **Tradeoff**: Status text loses blink during pause — user sees static "Paused" text. Clear enough for the paused state distinction.

## 2026-06-01: Dynamic language dropdown with persistent custom languages
- **Choice**: Replace fixed language list from `LanguageMapper.supportedLanguages` with a dynamic `LanguageDropdownAdapter` combining "None (no translation)" + "English" (always present) + `settings.customLanguages` (user-entered, persisted as JSON array in SharedPreferences). Delete via "Manage saved languages" dialog with trash icon per row
- **Reason**: Users want to type any language name and have it persist across sessions. A static list of 29 languages forces users to type the same language every time. AutoCompleteTextView dropdown items cannot contain focusable children (ImageButton steals touch → row not selectable), so deletion is handled in a separate dialog, not inline in the dropdown
- **Considered**: Swipe-to-delete in dropdown (conflicts with ListView scrolling), long-press popup via reflection (fragile), trash icon in dropdown (not selectable), long-press via OnTouchListener (unreliable with ListView touch dispatch)
- **Tradeoff**: Two-step delete (Manage dialog → tap trash). Delete happens immediately without confirmation. A Toast confirms removal.

## 2026-08-22: Auxiliary voice IME + remove bound RecognitionService (MR !40029, @bhavyashah04122005)
- **Choice**: Added an auxiliary `InputMethodService` (`PolishedVoiceInputIME`, `isAuxiliary="true"`, `imeSubtypeMode="voice"`, `res/xml/voice_method.xml`) so the app appears natively in HeliBoard/Fossify/OpenBoard's voice-typing picker — and **removed** the bound `PolishedRecognitionService` (and its `Settings.Secure.putString("voice_recognition_service", …)` "Set as Voice Input" button), which silently `SecurityException`d on OEM ROMs. `VoiceRecognitionActivity` (the `RECOGNIZE_SPEECH` intent path, full UI with pause/resume + quick language/raw) is **kept** as the rich surface and the AnySoftKeyboard fallback.
- **Reason**: `@bhavyashah04122005`'s on-device report on MR !40029 (tested Samsung One UI 8.5/Android 16) showed the `RecognitionService` path is broken-by-design on OEM ROMs (hidden `VOICE_INPUT_SETTINGS`, `Settings.Secure` blocked without root/ADB) and that modern open keyboards query auxiliary voice IMEs, not bound `RecognitionService`s. Validated against `woheller69/whisperIME(+)` (canonical pattern). F-Droid maintainer `linsui` endorsed: "I thought this should be implemented."
- **De-duplication**: extracted `VoiceSessionController` (owns `AudioRecorder` + drives `TranscriptionPipeline`; emits `StateChanged`/`StageChanged`/`Completed` on the Main thread) so the activity and the IME share one record→transcribe flow instead of two/three copies.
- **Keep vs replace**: kept the activity (richer UI) and only added the IME — diverging from the comment's "replaced" wording. Removed the bound service entirely (user-approved): the only loss is the stock-Pixel system-voice-picker entry, marginal since the app requires a cooperating keyboard regardless.
- **Tradeoff**: IME permission-from-service needs a `PermissionTrampolineActivity` trampoline (named `MicrophonePermissionActivity` until #246) (`InputMethodService` can't request runtime perms directly). Recording inside an IME uses a `FOREGROUND_SERVICE_TYPE_MICROPHONE` notification via `ServiceCompat.startForeground`. `INSTALLATION.md` rewritten: dropped the ADB `voice_recognition_service` block and the AnySoftKeyboard-as-required step; AnySoftKeyboard demoted to optional (intent path still works).

## 2026-08-22: Compact IME bar over delegate-to-activity + on-device findings
- **Choice**: The `PolishedVoiceInputIME` shows its **own compact inline bar** (mic/status/quick-settings/gear) rather than delegating to the full-screen `VoiceRecognitionActivity`. After on-device testing (Oplus/OnePlus phone, v1.2.0), the user confirmed the compact bar is acceptable **if** it gains pause/resume + quick language/raw + a settings gear — so the bar is enriched in place (issue #44), not replaced by the activity.
- **Controller deadlock fix**: `VoiceSessionController.stopAndTranscribe` now resets `state = IDLE` and emits `StateChanged(IDLE)` after `Completed`. Without this, the IME's mic button saw `PROCESSING` on the 2nd dictation → deadlock (the `when(state)` only handles IDLE/RECORDING). Harmless to the activity (it finishes on Completed).
- **CrashDialog Copy-to-Clipboard**: `CrashDialogActivity` now uses a custom `dialog_crash.xml` with two buttons — **Copy to Clipboard** (left, copies type+message+stacktrace via `ClipboardManager`, toast "Copied", dialog stays open) and **Close App** (right, `finishAffinity`+`exitProcess`). Replaced the single-positive-button `AlertDialog`. Motivated by the IME crash-loop where the on-screen stacktrace was visible but not copyable.
- **On-device findings (Oplus)**: (1) the IME crash was `?attr/selectableItemBackgroundBorderless` (Material theme attr) in the service context → fixed `@null` (PITFALL). (2) HeliBoard's mic uses `voice_recognition_service`, not the auxiliary IME — so removing the bound service (#43) broke HeliBoard's mic→Polished (a possible follow-up is to re-add the service additively; the user later decided to defer all UI work to fresh agents). (3) `adb ime`/`settings secure`/`pm grant` all blocked from shell on this ROM — UI-only. (4) The compact-bar language `Spinner` dropdown is unreadable (dark-on-dark) in the service context — needs custom explicit-color item layouts (issue #44).
- **Deferred to fresh agents**: the compact-bar redesign (issue #44) and the Settings theme-free rewrite (issue #45) are NOT implemented in this session — the user chose to hand them to new agents with a clean context window. This commit only persists the findings + the already-done fixes (crash fix, controller deadlock fix, CrashDialog Copy button, v1.2.0 bar baseline).

## 2026-08-30: IME gear + notification open a hint dialog, not Settings (#51) [superseded for the gear 2026-09-07 by #72]
- Moved to HISTORY.md — the notification `contentIntent` still launches `SettingsHintActivity` (unchanged); the gear now opens real Settings via keyboard switch (see the 2026-09-07 #72 decision).

## 2026-08-30: Editable + deletable custom target languages (#48, #53)
- **Choice**: (1) Rename: pencil icon per row in the manage-languages dialog → rename dialog (`CustomLanguages.validateRename`: blank → error; existing name incl. built-ins, case-insensitive → error; case-only rename of same entry allowed) — rename replaces in place and re-points `targetLanguage` if it was selected. (2) Delete: clickable **non-focusable** (`focusable="false"` + `focusableInTouchMode="false"`) trash `ImageButton` directly in the target-language dropdown rows for custom entries (`item_language_dropdown.xml` now a LinearLayout row); built-ins (None/English) get no icon. Shared `deleteCustomLanguage()` persists immediately, resets selection when the deleted entry was active, rebuilds the adapter.
- **Reason**: Old Material UI (#14-era) had edit-selected + append-on-save + per-entry trash icons; the #45 theme-free rewrite lost edit + in-dropdown delete. Append-on-save already survived in `saveAndClose()`.
- **Considered**: Long-press-to-delete in the dropdown — not implementable (no `setOnItemLongClickListener` on `AutoCompleteTextView`); visual-only icon + dialog-only delete — rejected (clickable non-focusable child is framework-sound: `AbsListView` only blocks rows with `hasFocusable()` descendants).
- **Tradeoff**: Supersedes the 2026-06-01 "two-step delete via Manage dialog" decision (that decision was driven by the old focusable-child pitfall interpretation). On-device verification of icon-tap vs row-tap still pending.

## 2026-08-30: Long-press inline edit + always-open manage dialog (#48 round 2)
- **Choice**: (1) Long-press on the target-language field enters inline edit mode (field becomes focusable, `text|textNoSuggestions`, cursor + IME shown); commit via IME Done or focus loss. Commit semantics (`CustomLanguages.commitEdit`): blank → revert to previous value; matches existing entry (built-ins incl., case-insensitive) → select it; new name → **append to `customLanguages` + select + Toast**, no Save needed. Short tap keeps opening the dropdown (tap-to-open selector untouched). (2) The manage-languages dialog now always opens; when the list is empty it shows a hint message instead of the early-return toast that left the user with no input surface.
- **Reason**: User report (#48 reopened): "Manage saved languages" yielded only a toast on first use — there was no input surface at all. User-specified interaction model: short tap = open dropdown, **holding the selected value = make it editable** (old Material behavior, edits saved directly to the list).
- **Considered**: Add-input inside the manage dialog (rejected — user specified long-press-on-field as the add/edit gesture); immediate-append on plain field edit without long-press (rejected — would conflict with tap-to-open selector semantics); inline rename of the selected entry (rejected — rename stays in the manage dialog pencil, inline edit is add/select per #53's "appended to the list").
- **Tradeoff**: While in edit mode, tapping the field still opens the dropdown (matches old Material); focus-loss commit can fire when the user taps Save — harmless (commit then save, both persist). Case-only edit of the selected custom entry resolves to the canonical existing entry (case rename stays a dialog operation). On-device verification pending (device disconnected this round).

## 2026-08-31: Two-line IME with flash pulse + inline stage display (#57)
- **Choice**: IME bar reduced from three rows to two. Row 1: gear (far left) + language spinner | divider | Raw checkbox + a `ime_stage_text` TextView (`GONE` by default). Row 2: cancel | pause/resume | mic/send (unchanged). The standalone status line (and its `ime_status_*` strings) is removed.
- **Flash feedback**: superseded the same day — see "Voice-reactive RMS-driven pulse (#57 round 2)". Initially a fixed-cycle `ValueAnimator` on root alpha (1.0 ↔ 0.7, 500 ms).
- **Paused signal**: pause/resume button scales up to 1.3× (150ms `ViewPropertyAnimator`) in PAUSED, back to 1.0 otherwise — no text indicator.
- **Processing feedback — zero toasts**: on PROCESSING the quick settings (spinner/divider/Raw) become `GONE` and `ime_stage_text` becomes visible in their place, updated by the existing `Event.StageChanged` callback ("Transcribing (STT)…" / "Polishing (LLM)…"). Because Raw mode makes the pipeline single-stage (`TranscriptionPipeline.kt` early-returns before the LLM call), the inline text automatically shows only one stage in Raw mode — fixed two toasts would have misstated the stage count. Success = transcript committed + IME hides; failure = existing error toast; foreground notification remains the fallback when the IME is hidden.
- **Reason**: user change request — remove the "Recording…"/"Paused" text line, move the gear to the left of row 1, and signal recording by flashing the whole bar. The inline-stage idea was the user's own suggestion (re-use row 1's space during processing).
- **Considered**: toast feedback (rejected — user chose inline stage text over one/two toasts); background-color animation between two explicit colors (rejected — root alpha is simpler and theme-safe); stage text as a separate always-visible row (rejected — that's the three-line layout being removed).
- **Tradeoff**: PAUSED is only signaled by the enlarged resume icon (no text); PROCESSING only by disabled buttons + stage text. The animator holds the root view — cancelled in `onDestroy()` (input view recreation creates a fresh one). View alpha dims children too, which matches "the entire IME flashes".

## 2026-08-31 (round 2): Voice-reactive RMS-driven pulse (#57) [partially superseded by round 3]
- **Choice**: The fixed-cycle flash is replaced by a microphone-loudness-driven pulse. `Event.RmsChanged` (raw 16-bit RMS per ~40–80 ms buffer, emitted continuously while RECORDING, previously ignored) feeds `RmsAlphaMapper` (pure object, unit-tested): EMA smoothing (weight 0.3), log-scaled normalization against `RMS_CEILING = 2500`, mapped to root alpha `0.5 + 0.5·level` (floor 0.5 = deep gray on silence, 1.0 = full contrast on loud speech). The IME chases the target with `View.animate()`: slow dive / quick rise, deadband skip; `View.animate()` reuses the per-view animator and starts from the current value, so frequent RMS events chase smoothly without flicker.
- **Reason**: User feedback: the fixed pulse was "too frantic" and felt like superficial tinkering; wanted solid visual feedback. Voice-reactive gives cause-and-effect.
- **Outcome / superseded in part**: on device the bar sat at ~0.8–0.95 the whole recording — a live mic never reads RMS 0 (ambient noise ~50–200), so the log map from zero parked everything near the top; the 0.5 floor was mathematically unreachable. Fixed in round 3 (noise gate + breathing baseline); see PITFALLS.

## 2026-08-31 (round 3): Hybrid pulse — breathing baseline + gated RMS boost (#57)
- **Choice**: While RECORDING the displayed alpha is `max(breathAlpha, voiceAlpha)`. (1) **Breathing baseline**: repeating `ValueAnimator` on a `breathAlpha` field, `BREATH_CEIL 0.9 ↔ BREATH_FLOOR 0.6`, 1000 ms per direction (2 s cycle), ease-in-out — the bar gently breathes during silence instead of sitting static. (2) **Voice layer**: `RmsAlphaMapper` now gates ambient noise (`NOISE_FLOOR = 200f`, aligned with `AudioRecorder`'s speech-begin threshold) before log-normalizing to `RMS_CEILING = 2500`, so silence → exactly 0.5 and speech (400–2000+) → 0.84–1.0. `applyTargetAlpha()` chases `max(breath, voice)` via `View.animate()` (rise 150 ms / dive 600 ms, deadband 0.015 — smaller since breathing needs continuous updates). Both animators reset/cancelled on non-RECORDING states and in `onDestroy`. Throttled `Log.d("PolishedRMS")` diagnostics (every 10th event) for logcat calibration of `RMS_CEILING`; to be removed after calibration.
- **Reason**: On-device round-2 failure (bar stuck near full contrast — see round-2 outcome) plus user request for "flashing *additional* to the loudness feedback". User picked the breathing band 0.6 ↔ 0.9 from three options.
- **Considered**: Deeper breathing 0.5 ↔ 0.95 (rejected — speech indistinguishable at breathing peaks); subtler 0.7 ↔ 0.9 (rejected — user wanted visible idle motion); adaptive noise floor (deferred — static 200 gate first, logcat data decides).
- **Tradeoff**: Breathing dominates silence entirely (voice floor 0.5 < breath floor 0.6); speech is distinguishable from all but the breathing peak. Two animators coordinate via the `max()` composition, not the view — the breathing animator never touches the view directly. Tuning knobs: `RMS_CEILING` (mic sensitivity), `NOISE_FLOOR` (room noise), breath band + periods.

## 2026-08-31 (round 4): RMS NaN root cause + single-animator pulse + quick settings during recording (#57, #56)
- **Choice**: (1) Fixed `AudioRecorder.computeRms` — 16-bit LE samples were assembled unsigned (0..65535); squares of values > 46340 overflowed `Int` → negative sum → `sqrt(negative) = NaN` for any normal speech. Now sign-corrected (`sample ≥ 32768 → sample − 65536`) + `Long` accumulation, extracted as testable `computePcmRms` with 7 regression tests. (2) IME pulse is now **single-owner**: the breathing `ValueAnimator` writes `root.alpha = maxOf(breathAlpha, voiceAlpha)` directly every frame; RMS events only update the `voiceAlpha` field; `!rms.isFinite()` guard; the deadband/`View.animate()` chase was removed (its restart math crawled on descents even with finite values). (3) #56: quick settings (spinner + Raw) are now **enabled during RECORDING** (were alpha-0.4-disabled); PROCESSING stays locked.
- **Reason**: Round-3 on-device evidence — `logcat PolishedRMS` showed `rms=NaN` on nearly every event while `breathAlpha` oscillated; `maxOf(breath, NaN) = NaN` froze the view alpha. The NaN generator predated #57 (latent since AudioRecorder was written — RMS was never consumed before). The user's "hunt for a bigger issue" instinct was correct. The chase-architecture removal was second-order hardening. Enabling quick settings during recording implements #56's main request (toggle RAW mid-recording); the pipeline reads settings at transcription time so changes take effect.
- **Language evidence (NO prompt changes — user decision)**: all 10 logged `llm-prompt.json` files contained the target-language clause (selection persistence is fine; no spinner clobbering). Compliance was intermittent (7/10 correct: Japanese/English/Persian/Urdu/one Polish; 3 failures all German-source dictations → German out). A directive *spoken inside the dictation* always worked. Deferred: directive-in-user-message mitigation (known strong lever), model A/B via Settings.
- **Tradeoff**: Commit hygiene note — the #56 one-liner landed inside the #57 commit `8d56d20` (same file as the pulse fix; splitting would have required force-push). Breathing + voice still compose via `max()`, so at breathing peaks speech is momentarily indistinguishable. RMS calibration via logcat still pending a live dictation.

## 2026-08-31 (round 5): Clause wording hardened + gear divider; user-message purity locked (#56, #57)
- **Choice**: (1) Default Target Language Clause reworded — "Please produce the output in {{target_language}}." → "IMPORTANT: Write your output in {{target_language}}, regardless of the language of the transcription." (resolves into the system prompt's last line via `{{target_language_clause}}`; position unchanged). (2) IME row 1: vertical divider between gear and language spinner (mirrors the spinner|Raw divider). (3) RMS diagnostics kept temporarily (owner decision).
- **Reason**: Log evidence: clause present in 10/10 prompts but compliance flaky (7/10; failures clustered German-source → German out); owner observed gpt-oss-120b never makes these mistakes → model-capability-dependent; owner chose wording hardening (option C) over user-message injection (A) or prompt-restructuring (B).
- **Locked design principle**: the LLM user message stays **exactly the freshly transcribed text** (`{{text}}`) — clean split of duties, owner-affirmed. User-message injection is permanently rejected as a language-compliance lever.
- **Tradeoff**: C is the weakest of the three levers (wording only, same position) — if flakiness persists, remaining levers are model A/B via Settings (strongest evidence: gpt-oss-120b) and, last, position changes within the system prompt. A stored clause/system-prompt override shadows the new default (restore-defaults path documented on #56).

## 2026-08-31: Verification-round fixes — hint task affinity, rows-only pulse, explicit label select, theme-aware IME icons (#59, #48/#53)
- **Choice**: (1) `SettingsHintActivity` gets `android:taskAffinity=""` — after OK the user returns to the previous app instead of the stale Settings task. (2) The IME pulse animates only the two foreground rows (`ime_row_top`/`ime_row_buttons` alpha), not the root view — root background static. (3) The Settings target-language dropdown commits selection via an explicit label click listener (`settings.targetLanguage` + `setText(item, false)` + `dismissDropDown()`), not the popup ListView's internal item click. (4) IME cancel/pause/send icons get `android:tint="@color/recording_icon_tint"` at the usage site (drawables untouched — `VoiceRecognitionActivity` reuses them on colored buttons).
- **Reason**: (1) NEW_TASK attached the hint to the app task whose root was a still-alive SettingsActivity → finishing the dialog dumped the user INTO Settings mid-dictation (the circular trap the hint warns about). (2) Root-alpha pulse looked like a pulsing background in light mode but invisible in dark (white-on-dark vs black-on-dark) — owner chose "pulse icons only". (3) On-device: label taps on custom rows (visible trash) were swallowed by the popup ListView; built-ins worked — owner-verified twice. (4) Bottom icons were hardcoded white → invisible on light-mode overlay.
- **Considered**: (1) owner's original proposal: gear short-tap no-op + long-press tooltip (rejected — kills in-IME discoverability, the rationale for keeping the gear in #51); removing the gear. (2) pulsing a foreground-only overlay drawable.
- **Tradeoff**: (1) one extra task for the hint (invisible — `excludeFromRecents`). (2) pulse no longer dims the bar background. (3) selection bypasses `AutoCompleteTextView`'s internal replaceText path — duplicated commit logic lives in the adapter. (4) none.

## 2026-09-07: Keyboard-switch button redesign — history-resolved target + settings fallback (#65)
- **Choice**: The switch button means *"give me a keyboard with keys"*. Tap: pause if RECORDING → resolve the target ourselves via `SwitchTargetPolicy`: parse `input_methods_subtype_history` (most-recent-first), pick the first entry that is enabled, has keys (non-auxiliary subtypes, or an IME with zero subtypes), and isn't Polished → `switchInputMethod(target)`. No such keyboard → open `Settings.ACTION_INPUT_METHOD_SETTINGS` (the enable-keyboards screen). Safety net: fresh `default_input_method` read (direct provider query, bypassing the in-process Settings cache) before/after the switch — unchanged → open the settings screen. The picker fallback (`showInputMethodPicker`) is gone.
- **Reason**: On-device smoke test proved `switchToPreviousInputMethod()` unusable as the decision point: it resolves "last" from the subtype history whose head reverts to Polished after **every** settings touch (IME enable/disable, even via adb) → self-targeted silent no-op switch → returns `true` → any `on false` fallback is dead code (IMMS logs "Illegal subtype state: old subtype = null" because our IME never sets a current subtype). And `showInputMethodPicker()` was useless in the fallback state anyway (lists enabled IMEs = Polished itself). Owner spec: "entweder zurückspringen auf das letzte Keyboard mit Tasten; wenn das ich selber bin, soll die Tastatur-Systemeinstellungen aufgehen — der User will eine Tastentastatur, und wenn keine in der History ist, muss er in den Aktivieren-Schirm".
- **Considered**: Keep system resolution + post-check only (insufficient — the self-target trap fires in the common case, right after any settings change); read-only `enabledInputMethodList` check without history (misses "last used" semantics when several keyboards are enabled); hidden-key reads are accepted (history + `default_input_method` as string literals — reads of Settings.Secure are unrestricted; only the post-check needs a fresh provider query).
- **Tradeoff**: Relies on two hidden Settings.Secure keys (`input_methods_subtype_history`, `default_input_method`) — stable platform surface since API ~11, but undocumented. Enabled-but-never-used keyboards are not in the history → button opens the settings screen (owner-approved). 160 unit tests green; verified on S5 (settings fallback + direct switch) and installed on both test devices (S5, OnePlus 7T).

## 2026-09-07: Pulse dives to alpha 0.15 with 15% floor dwell (#69)
- **Choice**: Both pulse floors 0.45 → **0.15**: `RmsAlphaMapper.ALPHA_FLOOR` (voice layer) and `BREATH_FLOOR` (breathing layer) — lowered together because the displayed alpha is `max(breath, voice)`; a lone breath floor below the voice floor would just clamp flat at 0.45. `startBreathing()` reworked from `ofFloat(CEIL, FLOOR)` + REVERSE (1 s halves) to a **keyframe cycle** (2000 ms, infinite): fall 42.5% → **dwell 15% of the cycle at the floor** (300 ms) → rise 42.5%, `AccelerateDecelerateInterpolator` retained. Test speech thresholds re-based on the 0.15 floor (400→≥0.7, 800→≥0.8, 2000→≥0.95).
- **Reason**: Owner: "das Pulsieren geht nicht tief genug in den low-contrast Bereich hinein". Two causes: (1) floors at 0.45 too shallow; (2) perceptual — the old animator *touched* the floor only momentarily (ease-in-out, zero dwell time), so even the existing depth was barely visible. Owner confirmed the 0.15 depth is safe because speech lifts `voiceAlpha` to 0.8+ instantly via EMA — the deep range exists only during silence, by design.
- **Considered**: Keeping `ALPHA_FLOOR` at 0.45 (rejected — would mute the new depth); adaptive noise floor for the known gate-clamp problem (deferred again, see Tradeoff); alpha 0.30/0.35 (owner explicitly picked 0.15).
- **Tradeoff**: Static `NOISE_FLOOR = 200` gate stays: in a louder room (ambient RMS 250–600) `voiceAlpha` parks at 0.58–0.81 and the 0.15 depth is unreachable — the round-3 deferred "adaptive noise floor" is the prepared lever if device testing shows this. At 0.15 the rows are ~85% transparent (near-invisible) at the floor dwell — owner-accepted. Implemented via `PropertyValuesHolder.ofKeyframe` + `getAnimatedValue("breathAlpha")` (ValueAnimator has no direct keyframe overload). Verified: tests green, assembleRelease green, installed on OnePlus (S5 not connected — on-device feel check pending).

## 2026-09-07: Prominent Gboard-hardcoded-mic warning + EN-only docs (#70)
- **Choice**: README gets a **prominent callout directly under the intro** ("Gboard will never use this.") plus a sharpened "Works everywhere" bullet (delegation mechanism = system voice-input service + explicit Gboard exception) and a Troubleshooting bullet. INSTALLATION.md de-Germanized (whole German section removed — **all docs EN-only**, owner decision); keyboard recommendations per owner: **AOSP keyboard (LineageOS)** added first ("cool"), **HeliBoard marked "(F-Droid only)"**, **AnySoftKeyboard dropped** ("very old") — the `RECOGNIZE_SPEECH` intent support itself stays (app capability), only the stale example was neutralized. Samsung Keyboard hardcoding also noted.
- **Reason**: Owner: "im README möchte ich prominent sehen, dass das Mikro von Gboard NIE ein externes voice-IME nutzt". Verified via FUTO Voice Input README ("Incompatible keyboards: Gboard — hardcoded to use Google's voice input, does not support third-party options"; Samsung Keyboard likewise; delegating: HeliBoard, FlorisBoard, AnySoftKeyboard, Unexpected Keyboard, AOSP/LineageOS). README previously claimed delegation with no exception; INSTALLATION.md had it only buried in Troubleshooting.
- **Considered**: German variant of the new note (rejected — owner: "alles EN-only", extends to removing the INSTALLATION.md German section); FlorisBoard/Unexpected Keyboard in the README list (kept out — owner only endorsed AOSP/HeliBoard/Fossify/OpenBoard).
- **Tradeoff**: README gains one callout block (visual weight above the hero screenshots); INSTALLATION.md loses its German audience — deliberate owner call. Issue #70 closed same-session (commit `4c70c45`).

## 2026-09-07: Whitespace padding around committed text (#66)
- **Choice**: `InsertionSpacingPolicy` (pure object, unit-tested) pads the transcription before `commitText`: a **leading space** when the cursor sits at field start (`before` null/empty) or after non-whitespace (letters, punctuation `.,?;)`), a **trailing space** when no whitespace follows (`after` null/empty = field end). The IME reads the one-char neighbors via `getTextBeforeCursor(1,0)`/`getTextAfterCursor(1,0)` in the new `commitWithSpacing()` and applies the policy before committing.
- **Reason**: Issue #66: text inserted right after sentence punctuation glued onto the sentence ("bar.foo" instead of "bar. foo"); owner requested symmetric trailing padding ("am Ende … wenn danach kein Leerzeichen vorhanden ist"). Owner-confirmed rules: any whitespace counts (newline/tab/NBSP suppress padding); `null` neighbors (some apps don't support the text read) count as "no whitespace" → space still added — a missing separator is worse than a doubled one; whitespace already inside the transcription itself suppresses padding (no doubling).
- **Considered**: New issue for the extended scope (rejected — open #66 already covered the leading-space-before-punctuation core, extension documented in its implementation comment); restricting to real U+0020 neighbors (rejected — a newline before the insertion point would then get an extra space).
- **Tradeoff**: Padding operates on 1-char windows only (a multi-space run is fine — first char decides); NBSP needed an explicit union with `Character.isSpaceChar` because `isWhitespace()` misses it (see PITFALLS). Feel-check on device: **passed 2026-09-07** — rules are now the owner-verified baseline in `DOMAIN.md` ("evolving — refine from longer use"); issue #66 closed.

## 2026-09-07: Gear opens Settings via keyboard switch (#72) — supersedes the #51 gear-hint
- **Choice**: The IME gear no longer shows the "open from launcher" hint. Tap: pause if RECORDING → resolve the target key keyboard via the same `SwitchTargetPolicy` logic as the switch button (extracted into shared private `resolveKeyKeyboardTarget(selfId)` in `PolishedVoiceInputIME`) → **null** → open `Settings.ACTION_INPUT_METHOD_SETTINGS` (Polished settings NOT opened — nothing to type on) → otherwise `startActivity(SettingsActivity, FLAG_ACTIVITY_NEW_TASK or FLAG_ACTIVITY_CLEAR_TOP)` **before** `switchInputMethod(target)` (launch-first: the switch destroys the IME service, #65 pitfall; `CLEAR_TOP` prevents Back from landing on a stale launcher-Settings instance, #59 pitfall).
- **Reason**: #51's hint existed only because the voice IME made Settings' EditTexts untypable; #65's verified switch mechanism removes that blocker — switch to the text keyboard first, then Settings is fully editable. Owner decisions: **return path = nothing automatic** (no picker, no WRITE_SECURE_SETTINGS — user returns manually via nav-bar switcher/globe key; a fully automatic return is impossible without WRITE_SECURE_SETTINGS because only the *current* IME can `switchInputMethod` and the Polished IME service is destroyed by the outbound switch); settings closed other than back/save (home swipe, recents) → do nothing.
- **Considered**: IME picker on back/save (rejected — extra tap, owner wants nothing automatic); auto-return via adb-granted `WRITE_SECURE_SETTINGS` + `Settings.Secure.putString` on `default_input_method` (rejected — one-time per-device setup, Oplus blocked adb settings-writes); opening Polished settings without switching when no key keyboard exists (rejected — untypable fields).
- **Tradeoff**: Returning to Polished after settings is manual (2 steps via keyboard switcher); a paused dictation survives the whole detour app-scoped and auto-resumes on Polished's re-entry (#65 mechanics). `SettingsHintActivity` + hint strings stay for the mic-notification `contentIntent`. Owner smoke test on the OnePlus 2026-09-07: **PASS** (switch+settings+edit+back+auto-resume+notification-hint); "no key keyboard" fallback not exercisable there (identical to the verified switch-button path), S5 not retested — owner-accepted. Issue #72 closed.

## 2026-09-07: No leading blank at genuine field start (#73) — refines the #66 spacing rule
- **Choice**: `InsertionSpacingPolicy` splits the leading-space condition that #66 shared between field start and unreadable neighbors: `before` == **empty string** (genuine field start, position 0) → **no** leading blank; `before` == **null** (app does not support `getTextBeforeCursor`) → conservative leading blank stays. Trailing rule unchanged (field-end trailing space stays, `after` null/empty → space).
- **Reason**: Owner report after #72: dictating at position 0 in Markor inserted one leading blank too many — an empty field should not get an indent. `getTextBeforeCursor(1,0)` returns `""` at position 0, and the old `before.isNullOrEmpty()` branch treated it like "no whitespace present". Owner explicitly chose to keep the blank for the null case (#66 rationale: a missing separator mid-text is worse than a doubled space).
- **Considered**: Dropping the leading blank for null too (rejected — apps without text read would glue dictation onto the previous word); test-first-in-Markor-before-deciding-null (rejected — owner decided upfront).
- **Tradeoff**: An app that returns `""` for unreadable neighbors (instead of null) would now lose the leading blank mid-text — unknown such app; the 1-char read is the standard InputConnection contract. Policy + 19 tests updated together; DOMAIN.md rule text updated. Owner feel-check (Markor on OnePlus): **passed 2026-09-07** — field start clean, mid-text separators intact, trailing preserved. Issue #73 closed.

## 2026-09-20: IME UI batch — 1.5x lower row, no REC prefix, delete-word button, outline trash, no pause-enlarge (#90, OPEN)
- **Choice**: Lower-row buttons 48dp→72dp + `scaleX/Y=1.5` on all five (layout bounds unchanged); new `ime_delete_word_button` (⌫ `ic_backspace`) directly left of the trash — tap deletes trailing-ws + last token via pure `service/DeleteWordPolicy` (same whitespace predicate as `InsertionSpacingPolicy`), long-press clears the whole field (select-all + empty commit in batch edit, 9999-char surrounding-text fallback when no extracted text); always enabled in every state; no press-hint (long-press taken, locked by test). Flush uses new stroke-based `ic_delete_outline` (solid `ic_delete` untouched — shared with Settings dialogs). `setPausedEnlarged()` deleted entirely. `RecTimeFormatter.recording()` returns plain `m:ss`.
- **Reason**: Owner UI requests; pulse already signals recording (REC redundant); trash solid too dominant; pause-enlarge broke button equality.
- **Tradeoff**: 1.5x via view scale (not larger vectors) — ripple scales too, accepted. 261 tests green (8 new), `assembleRelease` green. Open: owner on-device visual feel-check.

## 2026-09-20: #90 follow-up — outline backspace + Settings trash, solid ic_delete deleted
- **Choice**: `ic_backspace` redrawn as stroke-based outline (same 1.6dp round stroke pattern as `ic_delete_outline`); both Settings trash usages (`item_manage_language.xml`, `item_language_dropdown.xml`) switched to `ic_delete_outline`; now-unreferenced solid `ic_delete.xml` deleted.
- **Reason**: Owner follow-up — backspace solid was as dominant as the trash had been; Settings trash cans match the IME flush icon now.
- **Tradeoff**: None — colors/tints unchanged, only fill→stroke. 261 green + `assembleRelease` green. Still open: owner visual feel-check before `finish` #90.

## 2026-10-09: Settings-detour IME restore evaluated and rejected — manual return stands (#72)
- **Choice**: No code change. An automatic "switch back to Polished on Settings exit" was evaluated and rejected: (a) it is impossible with public APIs — only the currently bound IME may switch (IMMS token check); after the gear-tap `switchInputMethod(target)` Polished is unbound, so neither the IME instance nor `SettingsActivity` holds a token (`InputMethodManager.setInputMethod` / `switchToLastInputMethod` all require the CURRENT IME's token); (b) the semi-automatic `showInputMethodPicker()` on Settings exit was explicitly rejected by the owner — it would add an extra click, exactly what he does not want.
- **Reason**: Owner report of the practical flow: after Save/Back from Settings he lands in the dictation target app with HeliBoard (the key keyboard Polished switched to) still active — and HeliBoard's mic key re-invokes Polished via the auxiliary voice subtype (#46), where `ImeStartDecision` auto-resumes the paused app-scoped session (#83). The manual return is therefore a single, familiar tap, not friction worth an API workaround.
- **Tradeoff**: The #72 decision ("return to Polished is manual — nothing automatic") is reaffirmed. Framing (owner): this is an **Android-infrastructure limitation**, not a product preference — our decisions (manual return, no picker) are deliberate choices WITHIN what Android enables, not concessions. Revisit only if the platform ever exposes a public switch-back API.


**Also stored elsewhere** (ambiguous placement, cross-referenced per #206):
- [session-lifecycle.md](session-lifecycle.md) — the #192 rule "the same target app ALWAYS continues" has its first exception since #290: on a digit field `AutoStartPolicy` returns `NONE`, the take stays PAUSED and is continued on the next text field
- [session-lifecycle.md](session-lifecycle.md) — "2026-11-20: #174/#177 — Post-Send ist ein UI-Parkzustand, kein Controller-State"
- [session-lifecycle.md](session-lifecycle.md) — „2026-11-19: #165 — the auto-start waits for the first IME frame, and a blocked mic aborts the take"
- [session-lifecycle.md](session-lifecycle.md) — „2026-10-10: #118 Phase A shipped — insertion breadcrumb + tagged deliveries (`99b2e46`)"
- [audio-pipeline.md](audio-pipeline.md) — „2026-10-08: #116 Phase 1 shipped — no IME field rewrite (Option C), dedicated latency stream, failure-cache retry semantics"
- [workbench.md](workbench.md) — „2026-09-30: Dictation target recorded at dictation start (#102 amendment)"
- [audio-pipeline.md](audio-pipeline.md) — „2026-09-01: Compression stage feedback in the IME bar (#60)"
- [stt-providers.md](stt-providers.md) — "2026-12-30: #353 — ladder steps in the IME, bottom-rung hint" (the IME side of the ladder step display in `ime_stage_text` and the bottom-rung hint in `failureText`, amending the stage visibility rule of #308)

## 2026-12-21: #314 — The keyboard carries the app theme

- **Wave-0 probe (7T, A03, Pixel 10a; light + dark):** A service without its own theme
  got the framework default without day/night switching on the device — the cause of the
  unreadable IME dropdown (`pitfalls/ime-field.md`, #44). With
  `setTheme(R.style.Theme_PolishedRecognition_Plain)` as the **first** statement in
  `onCreate` **before** `super.onCreate()` (afterwards `InputMethodService.setTheme()`
  throws `IllegalStateException`, SDK source API 36 l. 1769–1774; `selectSystemTheme` keeps a
  set theme) the dropdown is readable in both modes: light `#212121` on `#F0F0F3`
  (14.16:1), dark `#FFFFFF` on `#191C1E` (17.13:1) on the 7T; A03/Pixel analogous.
- **Keyboard layout and code:** root `?android:attr/colorBackground` (opaque, owner decision
  2), text and icon tints `?android:attr/textColorPrimary`, LLM checkbox loses
  `buttonTint` (native, decision 4), scrollbar thumb `?android:attr/colorControlNormal`
  (Q4: on all three devices alpha ≥ 0x80 — A03 `#CC8F8F8F`/0xCC, 7T/Pixel opaque;
  distinguishable and visibly weaker than the foreground), `applyAlpha()` reads only
  `textColorPrimary` from the theme context
  and `recording_pulse_red` from `R.color` — the redundant `setTextColor`/`imageTintList`
  lines are gone. The four old IME roles (`recording_overlay`, `recording_text_primary`,
  `recording_icon_tint`, `recording_divider`) are deleted; the #44 dropdown row carries
  theme text colour without its own background.
- **Live mode switch (7T finding):** On OxygenOS, with a live IME service
  (`onConfigurationChanged`, same PID) the framework attributes of the theme object stay
  in the old mode (colorBackground/colorForeground/colorAccent/listDivider stale),
  while A03 and Pixel update them. Therefore the input view is inflated per
  `onCreateInputView` with a fresh `ContextThemeWrapper(this,
  R.style.Theme_PolishedRecognition_Plain)` (`uiContext`) and `applyAlpha()`
  reads via this context; thus the owner checklist item "light/dark in the open
  keyboard switcher without restart" also holds on the 7T.
- **Q1/Q2/Q4:** Q1 = `colorForeground` + view alpha 0.3 for `SettingsDivider` and the
  Workbench hairlines (`listDivider` brings 18 dp insets on A03 and is with
  12 % alpha practically invisible on 7T/Pixel; since #333 the one role `res/color/line.xml`);
  Q2 = "stay" of the dark toast pill — superseded by #333 (all toasts are
  Android system toasts); Q4 = `colorControlNormal`. The decisions are in the
  issue comment on the probe.
- **Superseded:** the own day/night palette of 2026-06-16
  (`recording_overlay`/`recording_text_primary`/`recording_icon_tint`/`recording_divider`),
  the explicit dropdown colours (black on white) and the #44 pitfall in its old
  form.
- **Owner acceptance (2026-12-21, OnePlus 7T `f6de166c` + Samsung A03 `R7SRB06XF5K`, light +
  dark):** accepted — including live light/dark switch on the 7T (no stale theme);
  final report 7919907126, issue closed with the knowledge commit.
