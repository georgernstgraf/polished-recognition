---
type: Decisions
title: Decisions — Workbench
description: The Workbench pages, the entry model, the polish sites, the unfinished-dictation ring and its actions.
tags: [knowledge, decisions, workbench]
generated: { by: opencode/knowledge-persistence, at: 2026-12-20T09:45:00Z }
status: stable
---

# Decisions — Workbench

Moved out of `DECISIONS.md` in #206; entries are verbatim. New decisions in this area are appended here.

## 2027-01-02: #375 fix round 1 — owner overrides Q2 (ring cap counts stored dictations ONLY) + tap the status block

- **Choice**: (a) **Q2 is OVERRIDDEN BY THE OWNER** (device check 2027-01-02): unhealed leftovers do NOT count toward the ring cap any more — only stored dictations count and get evicted. `WorkbenchFifo.plan(dictations, cap)` lost the `leftovers` parameter and `Eviction` lost `sessionIds`; `WorkbenchFifoEnforcer(store, cap, now)` lost the journal read, the unhealed filter, the `excluded` lambda and the `sessionIds`/`markDismissed` loop. `REASON_FIFO_EVICTED` stays in `FragmentJournal` as the persisted tombstone vocabulary (no `RecoveryReason` mapping exists; no production writer remains). The journal's 256 MiB `prune` is the leftovers' only automatic bound. (b) **Owner request**: tapping the unfinished-leftover status block triggers a heal try-round — `workbench_leftover_status` is clickable/focusable with `?android:attr/selectableItemBackgroundBorderless` (the #213 icon-button ripple; plain `selectableItemBackground` is the #173 night-theme warning), the listener is set in `bindLeftoverStatus` (unfinished only) and calls `app.wakeRecovery("leftover-tap")`; the in-flight wake is skipped by the honest branch; no new string.
- **Reason**: the owner's offline-test leftovers consumed his `workbenchFifoSize = 5` and the FIFO evicted the oldest one (`fifo evict leftover 20270102-0517-91c55c73 cap=5`; audio deleted, tombstone kept) — NOT wanted. And he wants a tap on the status block to force a try-round.
- **Tradeoff**: leftovers stay until healed, restored or dismissed (the ring may show more pages than the cap — accepted); N1's FIFO race became moot through the dictations-only cap.
- **Verification**: `WorkbenchFifoTest` (rewritten, pure dictations), `WorkbenchFifoEnforcerTest` (rewritten), `SettingsValidationTest` (shrink evicts dictations only), `WorkbenchActivityTest` (+ tap wakes `leftover-tap`, completed leftover has no listener), `WorkbenchLayoutPolicyTest` (clickable + borderless ripple); full suite + lint + cold release audit green.

## 2027-01-01: #375 — the leftover page's status block replaces the three buttons; the ring cap counts unhealed leftovers (Q2 superseded 2027-01-02, see above)

- **Choice**: (a) **Unfinished leftover page**: NO buttons at all; a status block `workbench_leftover_status` (`workbench_leftover_status_title` "Not yet healed", `workbench_leftover_status_body` "Not transcribed yet, last try: %1$s, problem: %2$s. Upon healing, the dictation will get put onto the ring.", `workbench_leftover_not_tried` "not tried yet") — plain platform `TextView`s, no own colour, no surface. Last try = the tiered `WorkbenchStamp` of `SessionSummary.lastReplayAttemptAtMs` (`markReplayAttempt` before every replay), problem = the existing `reasonLabel`. Pure composition in `ui/LeftoverStatus`. (b) **When-line** keeps started time + `workbench_leftover_detail` with TWO placeholders (`%1$d s · %2$d fragment[·s]`); the reason appears once, as `problem:` in the status block (Q1). (c) **Completed leftover** (Q5): status block GONE, action row with ONLY Restore text, reworded `workbench_leftover_hint_completed`. **Damaged page** (#339): unchanged; its dismiss button id becomes `workbench_dismiss_damaged`. (d) **Deleted**: `workbench_retry_stt`/`workbench_share_audio`/`workbench_dismiss_leftover` (views + strings), `recovery/RecoveryShare`, `recovery/RecoveryAudio`, both tests, the `.recovery` FileProvider + `res/xml/recovery_paths.xml`, the manual-recovery strings (Q4; `recovery_cancel` stays for the damaged dialog). (e) **Ring cap** (Q2): `ui/WorkbenchFifo.plan` + `dictation/WorkbenchFifoEnforcer` — stored dictations AND unhealed leftovers, one comparator (`WorkbenchPages`), `coerceAtLeast(1)`, evicting a dictation via `DictationStore.deleteById` and a leftover via `markDismissed(sid, REASON_FIFO_EVICTED = "fifo_evicted")` (tombstone first, Q3); completed leftovers add 0; `excluded()` spares the live dictation's session and a recovery run's candidates (`activeRunSessionIds()`); append call sites pass `prune = false` and run `enforce(1)`/`enforce(0)` around the write (`PolishedRecognitionApp.storeDictation`/`storeDictationVerified`, the activity's `appendDictation`); enforce also on Workbench entry/`refreshPages` and on a Settings FIFO shrink.
- **Reason**: the owner's issue #375 — a leftover must not present manual actions for work the app can do itself, and it must not stick forever; the cap has to be able to remove an unhealed leftover, or the ring fills with dead pages.
- **Tradeoff**: completed leftovers never count (the ring can show more than the cap). Eviction of a leftover is silent apart from the tombstone (the page simply disappears).
- **Verification**: `:core` `FragmentJournalTest` (+4), `:app` `RecoveryCoordinatorTest` (rewritten), `RecoveryPacingTest` (new), `RecoveryReasonTest`, `RecoveryActionsTest`, `WorkbenchFifoTest` (new), `WorkbenchFifoEnforcerTest` (new), `WorkbenchActivityTest`, `WorkbenchLayoutPolicyTest`, `AppButtonPolicyTest`, `ToastTextPolicyTest`, `BackgroundRecoveryTriggerTest` (rewritten), IME/service trigger pins; full suite + lint + cold release audit green.

## 2026-12-31: #370 — Workbench ＋ long-press: picked audio file → STT-only Raw of a new dictation, streaming O(1) memory

Plan decisions F1–F8 from the triage round (2026-12-31), implemented as approved:

- **F1 — Landing:** the transcript becomes the **Raw of a new stored dictation**; a typed compose slot is materialised first (`newEntry()` form); a shown stored page is never edited. Clipboard silent delivery only while the Workbench is visible (`onTranscriptArrived` NEW branch).
- **F2 — Formats:** a canonical WAV validated header-only (`WavReader.readHeader`, 44 bytes) is only re-chunked; everything else (incl. OGG — **no pass-through**) is decoded by the platform codec to real 16-bit mono WAV at the source sample rate (no resampling); chunks are always named `.wav`.
- **F3 — Size/duration:** the bound is the decoded PCM: chunks are produced **lazily, one at a time**, uploaded and deleted right after (`FileAudioChunkStream` + `PcmAudioSource` pull seam; a chunk file is created on its first PCM byte, so an exact multiple has no empty trailing chunk); one generous `FileAudioChunkPolicy.MAX_DECODED_SECONDS = 3 h` cap (short toast, nothing stored); the copy cap `MAX_SOURCE_BYTES = 2 GiB` only guards the copy. Chunk limits come from `WavChunker.MAX_CHUNK_BYTES`/`MAX_CHUNK_SECONDS` via `FileAudioChunkPolicy`.
- **F4 — STT only:** chunks go through `TranscriptionPipeline.sttRequestRunner.run(...)` per chunk with `chunk`/`chunkCount` (chunkCount from the source estimate, null when unknown); never `transcribe`/`finishTranscription`; no LLM pass, no `forceRawMode`, no polished text/summary. Joined per `runStt` (non-blank chunks joined with `" "`, trimmed).
- **F5 — Concurrency:** refuse while `controller.state != IDLE`, a file job runs or `recoveryCoordinator.isRunning()` (busy toast); one file job at a time. Reverse direction: `ChunkYieldGate` before each chunk upload waits while a dictation or recovery run is active.
- **F6 — Scope:** app-scoped `FileTranscriptionCoordinator` in `PolishedRecognitionApp` beside `RecoveryCoordinator`; survives rotation and Back, **not** process death (no foreground service in v1); temp dirs under `cacheDir/file-transcribe-*` are swept at the start of the next job.
- **F7 — Feedback:** #302 in-flight idiom on `workbench_new` (alpha 0.4 + endless rotation), start/end toasts, no status line; **＋ stays enabled for tap** (`newEntry()`); a second long-press is refused by the busy guard.
- **F8 — Tooltip:** runtime `workbench_new_tooltip` ("Touch and hold to transcribe an audio file"); `contentDescription` stays `workbench_new`; the consuming long-click suppressing the platform tooltip is an unverified platform assumption, so `docs/help.html` documents the long-press explicitly.
- **Review B1 — blank transcript is no dictation:** a blank joined transcript stores nothing (`Outcome.NoSpeech`, short toast), temp cleaned, in-flight state reset; a missing STT provider is refused before the picker, re-checked in `onActivityResult` and in `coordinator.start` (`StartResult.NoProvider`).
- **Review N1 — write ownership:** the outcome is delivered once; a visible Workbench listener claims it (`true`) and appends via `appendVerified` + `reload` + silent clipboard + end toast; without a visible listener the coordinator appends via `appendVerified` itself so the dictation appears at the top of the ring next time.
- **Review B2 — docs only:** `docs/design/ui/*` untouched (no new view id, no bar text; `workbench.html` is derived from the sketches); `docs/help.html` + `docs/FEATURES.md` updated, `./gradlew stageHelpAssets` as the bundling check.
- **Tests:** `:core` `FileAudioChunkPolicyTest` 15, `WavReaderTest` +3, `PcmMixdownTest` 4; `:app` `PickedAudioSourceTest` 5, `WavPcmAudioSourceTest` 4, `FileTranscriptionCoordinatorTest` 10, `ChunkYieldGateTest` 4, `WorkbenchActivityTest` +10, `ToastTextPolicyTest` extended.
- **Open:** owner device check (`owner-verdict` planned by the orchestrator): real picker, real codec formats, long-file chunking/flat memory, rotation/Back, guards, no-speech file, missing provider.

## 2026-12-28: #341 — A failed dictation write becomes visible; return semantics stay unchanged

Owner decisions Q1–Q3 (2026-12-28) from the approved plan:

- **Store listener instead of return-type change (Q3):** `DictationStore` gets a last constructor parameter with a default, `onWriteFailed: (Dictation) -> Unit = {}`; default stays no-op for the app-wide store (background recovery silent, #226) and the Settings store. `write()`'s `catch` keeps `Log.w(TAG, "write failed for ${dictation.id}", e)` and `temp.delete()`, then reports the dictation once through a guarded call (`try/catch (Throwable)`); the rename fallback does not report. The listener runs under the `@Synchronized` lock — lightweight, no store re-entry. `append()`/`update()` still return the transformed `Dictation` (Q3); no caller semantics changed.
- **Q3 consequences — three, documented not fixed:** (1) **failed `append` (new dictation):** the text is lost immediately, not on restart — `materialiseCompose` (lines 2043–2062) clears `composeRaw`/`composePolished` right after `store.append` and rebuilds the pages, the missing id falls back to an empty compose slot; `onTranscriptArrived` NEW (lines 2834–2842) clears the compose state and reloads the same way. The toast is the visible trace, and the new-dictation transcript also goes to the clipboard (`deliver(text, notify = false)`, line 2844). (2) **failed `update` (raw edit, promote, clear):** the page cache is swapped in place (`commitEdits` lines 2672–2707, `persistRawDraft` lines 2732–2757) or the fields are written directly from the returned object (`promotePolished` lines 2630–2641, `clearPolishedText` lines 2655–2660), so fields/cache are ahead of the stored pages — divergence visible on restart. (3) **failed polish (`applyPolish`):** the result is NOT shown as saved — the page is reloaded from disk without the polish (`reload(Selection.Stored(id))`, line 2595) and the polished text is still delivered to the clipboard (line 2596); the failure toast must be the message the user ends on.
- **Q1 — toast once per Workbench visit:** `WorkbenchActivity` passes `onWriteFailed = { notifySaveFailed() }`; `notifySaveFailed()` hops to the main thread and defers the toast to the next main-loop turn (`Handler(Looper.getMainLooper()).post`) so the clipboard acknowledgement of `deliver(notify = true)` (`Toasts.short` cancels the running message) cannot cancel it; no-op when `isDestroyed`/`isFinishing`; instance flag `saveFailedNoticeShown` (private, not process-wide) throttles to one toast per Activity instance; a new visit shows again. `Toasts.show(this, getString(R.string.dictation_save_failed))` — informative default, no format arguments, no cause. Manual restore (`restoreLeftover`) arms a `@Volatile` one-shot `suppressSaveFailedNotice` around `RecoveryRestore.restore` and clears it after its own toast so `recovery_store_failed` stays the latest toast.
- **String:** `dictation_save_failed` = "Could not save the dictation" (28 characters, within the 70-character two-line budget from #333 Q6, no `%`, no newline); in `ToastTextPolicyTest.toastStrings` and the no-cause list.
- **Q2 — IME salvage path covered:** `SAVE_TEXT_AND_CANCEL` implies keep ON (`ImeLeftoverPolicy` returns `CANCEL_ONLY` for `!keepInWorkbench` before the `when`); new `DictationStore.appendVerified(raw): Dictation?` = `append(raw)` plus `loadAll().any { it.id == created.id }` (the `RecoveryCoordinator` read-back); the IME calls `appendVerified(salvage)`, a `null` result shows `dictation_save_failed` INSTEAD of `ime_leftover_saved` (never both), otherwise `ime_leftover_saved` unchanged; `controller.cancel()` unchanged. `RELEASE_TO_RECOVERY` needs nothing — it does not call `append`; a write failure there is reported as a failed recovery (`Single.Failed` in `RecoveryCoordinator`), not `NotStored`.
- **Verification:** `DictationStoreTest` +5 (incl. mandatory `appendVerified` failed/landed tests), `WorkbenchActivityTest` +5 (incl. mandatory polish/copy path pins and the manual-restore regression; `setWritable(false)` restored in `finally`/`@After`), `ToastTextPolicyTest` (`dictation_save_failed` budget/no-cause + source pins). No IME-level behavioural test (`ImePauseEntryTest`: no transcriber seam). Full suite + lint forced green, `assembleRelease`, four docs gates, pre-push; no version bump/release.

## 2026-12-27: #339 — Damaged dictation files become visible, not silently skipped

Owner decisions F1–F5 from the triage round (2026-12-27):

- **F1 — Page in the ring plus one-off toast per process:** A file in `filesDir/dictations/` that cannot be loaded as a dictation becomes its own ring page (`WorkbenchPage.Damaged(entry)`) — read-only, not focusable, no text, When-line with reason (`damaged — could not be read` / `the file is empty` / `no dictation id`), Hint, Dismiss with confirmation dialog; on the first Workbench entry of a process additionally a toast „1 dictation could not be loaded" / „%1$d dictations could not be loaded" (`plurals workbench_damaged_notice`, ≤ 70 characters, `ToastTextPolicyTest`), controlled via `WorkbenchActivity.damagedNoticeShown` (`internal`, test reset in `@Before`).
- **Damage means only what the app never writes itself:** parse errors (`UNPARSEABLE`), empty file (`EMPTY_FILE`), missing/blank `id` (`BLANK_ID`). A valid JSON with empty `raw` is written by the app itself when clearing the Raw field — it remains without a page and without a toast.
- **F2 — `.json.tmp` only via the Restore page:** A parseable `<id>.json.tmp` without a readable `<id>.json` is **not** silently adopted as a dictation (id addressing runs via `fileFor(id)` = `<id>.json`; without renaming the entry would be unreachable for `update()`/`pruneToSize()`/`clear()`), but becomes a `TEMP_RESTORABLE` page with an explicit „Restore" action (store: `restoreTemp(fileName)` renames to `<id>.json`, checks the id for path safety, never overwrites an existing target). Unparseable `.json.tmp` without a valid `.json` → `TEMP_UNRECOVERABLE` page without Restore; a `.json.tmp` next to a **readable** `.json` is a stale remnant and gets no page. A Restore refuses when the target exists — next to a damaged `.json` it only succeeds after its Dismiss.
- **F3 — no FIFO contribution:** Damaged files do not count against the cap, `pruneToSize()` does not touch them; only the explicit Dismiss action (`discardDamaged(fileName)`) deletes them. `loadAll()` remains unchanged in signature and result; `loadDamaged()` shares ONE scan with it.
- **F4 — write errors as a separate follow-up ticket:** `DictationStore.write()` errors remained `Log.w` here; the follow-up ticket **#341** ("Make failed saving of a dictation visible") is created (body back-reference to #339, no sub-issue link) and implemented in the 2026-12-28 #341 entry above.
- **F5 — external requester accepted (@pmchloekingscxh).**
- **Verification:** target classes + full suite/lint forced green, `assembleRelease` warning-free, four doc gates, `DictationStoreTest`/`WorkbenchPageTest`/`WorkbenchActionsTest`/`WorkbenchActivityTest`/`ToastTextPolicyTest` extended, `AppButtonPolicyTest`/`WorkbenchLayoutPolicyTest` updated for the fifth action button `workbench_restore_temp`. No version bump/release.
- **Open:** Owner device check (`owner-verdict`) with tester checklist.

## 2026-12-20: #308 — Language dropdown width: real row measurement plus safety margin instead of paint probe

- **Choice**: The #303 width measurement (`languageMeasureProbe.paint.measureText(text).toInt() + 1` + 24-dp row padding constant + popup background padding) is replaced by the shared `ui/LanguageDropdownLayout`: it inflates the REAL row layout (`item_language_dropdown.xml` or in the IME `ime_spinner_dropdown_item.xml`), sets the text on the `language_name` label and measures it with `UNSPECIFIED` (font size, typeface, letter spacing, font scale and row padding apply directly) plus a documented 2-dp safety margin. `LanguageDropdownWidthPolicy` stays pure/number-tested and only adds the popup background padding (`ListPopupWindow` narrows the rows by it); floor `minWidth`, ceiling screen width − 16 dp. The constants and the `dropdownBackgroundPaddingPx` code moved from `WorkbenchActivity` into the helper (N5); the seam `measureLanguageOptionWidth` remains injectable in the Activity and in the IME service.
- **Reason**: The owner reported that „LLM, keep language" wraps in the open dropdown. Empirically on the A03 (720 px, density 320): popup 332 px = rendered text width (~278 px) + 24-dp row padding + background padding — **zero reserve**; the #303 measurement thus hit exactly, and any other system font or a pixel of rounding tips into wrapping. The real row measurement eliminates any paint drift, the margin the zero reserve.
- **Tradeoff**: No truncation/`singleLine` ellipsis as a substitute (text remains fully visible, Q4); only beyond the cap does the existing ellipsis take effect. `item_language_dropdown.xml` remains unchanged (surface identical). No version bump/release/screenshot run.
- **Verification**: `LanguageDropdownLayoutTest` (row measurement = direct label measurement + margin, for Workbench and IME row; `dropDownWidthPx` = policy with injected seam), `LanguageDropdownWidthPolicyTest` (longest non-monospace entry wins + background padding), `WorkbenchActivityTest` (open width via seam/policy/rebuild), `ImeLanguageDropdownTest`, full suite/lint/release/doc-mockup gates.
- **Open**: Owner device check (Workbench and IME dropdown as wide as the longest entry, no wrapping).

## 2026-12-19: #305 — Summary survives edits; re-polish regenerates it in the same LLM request

The binding decisions F1–F5 from the approved plan:

- **A — Summary survives every edit:** `DictationStore.updateRaw` and `updatePolished` leave `summary` + `summaryLanguage` in place (only `polished` drops out); `replaceRawWithPolished` and `clearPolishedKeepingSummary` keep them as before; **only `applyPolish`** replaces or deletes them. `WorkbenchActivity.storedSummaryFor` is deleted — no more reuse, every explicit ✦ requests anew. The page swap in `commitEdits` remains so that `summaryOf`/`summaryOfShownPage` (Share/Stamp) see the retained summary.
- **B — One combined request:** `TranscriptionPipeline.PolishResult(text, summary?)` + `polishWithSummary(rawText, targetLanguage)` send polish prompt, editable summary prompt and a final language-neutral JSON output contract (code constant, NOT in `prompts.json`, no `response_format`/JSON mode) in ONE chat request. The contract explicitly ties the summary language to the `text` field (the cleaned transcript), not to the raw input. Gates (`isOnline`/`canReach`) fire exactly once upfront. Empty summary prompt remains the off switch: a plain polish request, `summary = null`.
- **F1 — fallback summary error:** If the plain-polish fallback succeeds but the separate summary call fails, `polishWithSummary` returns `Result.success(PolishResult(text, null))` without toast (and `applyPolish(..., null, ...)` deletes an old headline, F2). If plain polish fails, it is `Result.failure` and nothing is written.
- **F2 — empty/missing summary deletes:** `applyPolish` stores `summary = null` + `summaryLanguage = null` for (a) empty/missing combined summary, (b) the F1 case, (c) empty summary prompt with an existing prior summary. `""` is never stored.
- **F3 — output contract:** fixed code constant as the last block in the system content, language-neutral (no hard-coded „single-line headline"), `assets/prompts.json`/`PromptStore.KEY_SUMMARY` text-identical, no new key, no schema change.
- **F4 — public methods:** `TranscriptionPipeline.polish` and `.summarize` remain public as fallback building blocks; only `WorkbenchActivity.summaryRunner` (and `storedSummaryFor`) are deleted.
- **F5 — no fallback on errors:** HTTP/provider/offline/LAN errors return `Result.failure` directly without a second request; „unparseable" includes a 2xx response with empty/blank content and leads to exactly ONE fallback (plain polish + separate summary call, summary only with non-empty prompt). The fallback via `polish`/`summarize` checks their gates again (intended, documented).
- **Parser (#305 N1/N3):** String/escape-aware scanner extracts balanced `{...}` candidates (plain, fences, prose, multiple candidates → first parseable with `text` field), normalises unescaped CR/LF/TAB in string literals, then strict `Gson` adapter (not lenient); typed DTO with nullable fields. Missing `text` = parse error; valid JSON with blank `text` and blank `summary` = legitimate response `PolishResult("", null)`.
- **Tests/docs:** `DictationStoreTest`, `WorkbenchActivityTest`, `WorkbenchShareTest` (regression polish → promote → Raw edit → Share sends `EXTRA_SUBJECT`), `TranscriptionPipelineTest`; `CONVENTIONS`/`DOMAIN`/`ARCHITECTURE`/`help.html`/`state/workbench.md` updated; `docs/FEATURES.md` only at issue close (Owner Workflow).
- **Open:** Owner device check (`owner-verdict`; long dictation → ✦ → Promote → light Raw edit → Share ⇒ `EXTRA_SUBJECT`; second ✦ ⇒ fresh summary in exactly one chat request; empty summary prompt ⇒ no subject).

## 2026-12-19: #303 — Workbench refinements: portrait two-line bar, dropdown width, preview tap without keyboard, chevron-only, preview scrollbar

- **Q1 — bar two-line in portrait:** `raw_bar_row_line` (FlexRow kind between `raw_bar_polish` and `raw_bar_wrap`, `match_parent`, 1 dp as candidate, `@color/recording_divider`, no margins) is `VISIBLE` in portrait (`RawBar.setPortrait`, orientation from `resources.configuration`), `GONE` in landscape; as a full-width kind it breaks before/after, line 1 = toggle · language · promote · polish, line 2 = wrap · copy · share pick · share direct. Landscape keeps the previous `FlexRow` wrapping; `FlexRow` still never draws (`dispatchDraw` ban #296).
- **Q2 — language dropdown width:** the OPENED list is as wide as the widest current option text (`LanguageDropdownWidthPolicy.maxOptionWidthPx`, pure) + row padding (24 dp) + popup background padding (N1) — floored to `minWidth`, capped to screen width minus margin; measurement via the injectable seam `measureLanguageOptionWidth`, list from `LanguageDropdownAdapter.items()` (filter/rebuild-current), `setDropDownWidth` before every `showDropDown()`. Collapsed remains `wrap_content`/56-dp lower bound (`refreshLanguageWidth`), Settings remains unchanged.
- **Q3 — preview tap on the Raw field:** `openFromPreview(isRaw = true)` still sets focus (field open/editable), but no longer calls `requestKeyboard`; the keyboard comes on tapping a position in the field. Leftover path unchanged; `revealSoftKeyboard`/`requestKeyboard` remain for hand-over/arrival.
- **Q4 — access button:** `field_toggle_icon`/`ic_field_raw`/`FieldToggle.setIcon` deleted; only `field_toggle_chevron` remains, 32 dp × 32 dp, `android:scaleType="fitCenter"` (the 24-dp vector scales up into the 32-dp box), root remains a 48-dp target with borderless ripple.
- **Q5 — preview scrollbar:** `isVerticalScrollBarEnabled = bothCollapsed` on both preview scrollers (no overflow distinction; `applyPreviewScrollbars` at the start of `applyPreviewHeights`), so bars only on when BOTH fields are collapsed; XML `scrollbars="vertical"`/`fadeScrollbars="false"` remain standard equipment. Assumption "no thumb without overflow" is not verified on device.
- **Open:** Owner device check (one shared checklist on the #303 build incl. the #302 points untouched by #303; line thickness == spinner underline, dropdown width, preview tap without keyboard, chevron size, scrollbar in the expanded case). No version bump/release/screenshot run.

## 2026-12-19: #302 — Workbench refinements: ONE top bar, theme ground, shared preview policy, promote icon, long-press-only, language-independent summary, copy/share text decision, rotating star

All decisions Q1–Q12 from the approved plan:

- **Q1 — bar sequence:** the lower `polished_bar_bottom` is deleted; ONE bar
  `raw_bar_top` with order `raw_bar_toggle` · `raw_bar_language` · `raw_bar_promote`
  · `raw_bar_polish` · `raw_bar_wrap` · `raw_bar_copy` · `bar_share_pick` ·
  `bar_share_direct`; all fixed children 48 dp, language variable. `bar_share_pick`/
  `bar_share_direct` exist once; `workbench_bar_polished.xml`, `ui/PolishedBar`
  and `polished_bar_bottom` are deleted, `DuplicateIncludedIds` suppression drops out.
- **Q2 — sticky:** the top bar sticks over the whole page (`raw_bar_top` to
  bottom edge of `workbench_content`), `heldBars = 1`; `workbench_bottom_spacer` and
  `StickyBars.bottomTranslation` are deleted.
- **Q3 — dividers:** two 2-dp `recording_divider` hairlines above/below the pill,
  full mask width, no margins — thinner than the 4-dp field divider, thicker than the
  spinner underline (device check).
- **Q4 — background:** Workbench root without its own background (theme default like
  Settings); bar masks in `?android:attr/colorBackground` (opaque, equal to
  `windowBackground`, pinned on the inflated view); the warm roles `surface`/
  `surface_card`/`card_outline` remain declared untouched.
- **Q5 — preview policy:** seven visible lines are the lower bound in every collapsed
  state (even small window, page scrolls; `MIN_PREVIEW_LINES` deleted);
  both collapsed grow equally/at the same time from the lower bound up to the
  natural text height, the rest falls to the other field; one expanded = uncapped,
  the collapsed one gets the rest down to the window bottom (at least seven lines;
  with Polished open: `H − paddingBottom − rawTop − dividerBlock −
  heightPolishedField`, N10 fixpoint); never 0; PAGE coordinates; `setPreviewCap`
  idempotent.
- **Q6 — summary:** `summaryOf` without language filter (spinner change never hides/
  never deletes); ~~`storedSummaryFor` reuses the existing summary with the same
  language AND unchanged Raw (no second LLM call); a Raw edit discards
  Polished + Summary~~ — **superseded by #305 (2026-12-19):** `storedSummaryFor`
  deleted, every ✦ requests fresh, Raw edit/replacement polish/promote/long-press
  keep the summary.
- **Q7 — long-press:** on open `workbench_polished` AND all three preview views
  (`workbench_polished_preview_scroll`, `workbench_polished_preview`,
  `workbench_none_yet_polished`, mirror-equal to the tap); immediately without dialog/toast;
  deletes only Polished (`DictationStore.clearPolishedKeepingSummary`), summary remains;
  compose slot only clears in memory; empty field/leftover no-op; `isLongClickable`
  follows `clearPolished`; tooltip instead of contentDescription (N14).
- **Q8 — copy/share:** one text decision (`polishedField` when not empty, otherwise
  `rawField`) for Copy, Share-Pick and Share-Direct; Copy commitEdits first (N3),
  no subject; Share/Direct commitEdits first, Subject = existing summary;
  Wrap exactly once.
- **Q9 — promote icon:** new 24-dp vector `ic_promote.xml` according to U+21EF
  (`#FF000000`, tint `?android:attr/textColorPrimary` at the usage site), no
  text glyph; `workbench_promote` moves into the top bar.
- **Q10 — AI star:** during `polishing` continuous 360° rotation (linear,
  1 s, endless) in addition to the 0.4 alpha dim; `RawBar.setPolishing` idempotent
  (updateChrome runs on every keypress), stop + reset to 0° on success/error/cancel/
  destroy.
- **Q11 — trash can:** both trash UIs, `raw_bar_trash`, `DictationStore.delete`,
  `deleteDictation`/`showDeleteDictationHint`, `workbench_delete_dictation(_hint)`
  deleted; `pruneToSize`/auto-eviction remains the only deletion path; `ic_delete_outline`
  remains (IME/Settings).
- **Q12 — spinner:** the cause was the hint `@string/workbench_language` in the
  width measurement; `android:hint`/`textColorHint` removed, label as
  `contentDescription`, `minWidth 56 dp` remains, `RawBar.refreshLanguageWidth` after
  every `setText`; device check because of Robolectric text metrics.

**Superseded rules:** #279 (lower preview cap up to the pill, 2-line floor),
#295/#296 bar rules (two bars, `@color/surface` mask, `raw_bar_trash`),
#271 visibility binding of the summary to the spinner language, #291 Q7
(„einziger Trenner-View" — now field divider plus two 2-dp hairlines). The
owner sketches (`workbench.html.sketch`/`workbench.css.sketch`), the gallery text
(`index.html`) and the README rule `id` vs `class` for the now single
share pair remain old until the first `public-docs` run (N1 exception, noted in HANDOFF);
`docs/design/ui/workbench.html` is updated by hand for #302 so that
`check-ui-mockup.py` stays green.

## 2026-12-17: #296 — Workbench fine-tuning: flat share pair in both bars, no dividers, spinner after ✦, line-wrap at the delivery boundary

> **Bar rules superseded by #302 (2026-12-19): one top bar, lower bar/PolishedBar deleted, share pair once, Copy/Share with shared text decision** — the line-wrap boundary and the 24-dp logo box remain.

- **Direct share flat in both bars.** `workbench_bar_polished.xml` now carries
  `bar_share_pick`/`bar_share_direct` as two flat 48-dp siblings
  (like the raw pill); `workbench_bar_share.xml` and `ui/DividedRow` are
  deleted. The direct button loses its 8-dp padding; `SharePair.showTarget`
  pins the foreign logo in a 24-dp `DrawableWrapper` box (`ICON_DP = 24`,
  style scaling 1.2× remains) — without padding `ImageView` would blow up an
  intrinsic-less logo to the 48-dp content rect.
- **Vertical dividers removed.** `FlexRow` now only measures and lays out
  (no `dispatchDraw`, `measuredRows` gone); `ui/RowDividerPainter` is deleted
  with it. The horizontal `workbench_field_divider` remains unchanged.
- **Wrap spinner at position 5.** Raw order now toggle · language ·
  trash · copy · polish · `raw_bar_wrap` · share-pick · share-direct;
  spinner behaviour/store unchanged.
- **Line-wrap at the delivery boundary (Q1/Q2).** `TranscriptionPipeline`
  returns unwrapped (`finishTranscription`/`polish`; the
  `callerPackage` parameter drops out). `VoiceSessionController` wraps the
  success text once before `recordSessionOutcome`/`deliver` with
  `settings.wrapWidthFor(sessionCallerPackage)` — global for `null`/unknown,
  per-app override when known, **UNCHANGED for the own package**
  (`LlmTargetPolicy.forcesRaw` as predicate; Q2: Workbench fields and own
  Settings text fields remain unwrapped). `sessionCallerPackage` follows the
  `sessionForcedRaw` lifecycle (reset in `beginRecording`, not in
  `finally`/Cancel/Flush). `pendingResult`/held delivery inherit the wrapped
  text; `session.json.finalText` shows it. Workbench display and
  `DictationStore` remain unwrapped; `WorkbenchActivity.deliver` wraps
  globally once for the clipboard, the four share paths wrap the payload
  globally once (chooser and direct, fallback without double wrap). **New
  behaviour:** Copy/Share Polished wrap for the first time (previously unwrapped).
  Recovery/leftover stores unwrapped; no migration.

## 2026-12-17: #295 — Workbench design: one-pill raw bar, page colour instead of green, option A, new icons, raw deletion, table icon

> **Parts superseded by #302 (2026-12-19):** mask now `?android:attr/colorBackground` (theme default, root without background), one bar, `raw_bar_trash`/`DictationStore.delete` deleted, order with `raw_bar_promote`/`raw_bar_copy`, promote icon U+21EF; the one-pill structure, `ui/FlexRow`, icons (except `ic_promote`) and the IME bar remain.

The owner approved the sketches in `docs/design/ui/` (`workbench.html.sketch`/`workbench.css.sketch`)
as a finished specification (owner plan from the design session). Implementation:

- **Raw bar = ONE pill `raw_bar_one_pill`.** The outer `raw_bar_top` is a
  `FrameLayout` with the opaque page colour `@color/surface` as sticky mask and
  padding 8/4 dp; inside it exactly one pill `raw_bar_one_pill` (`ui/FlexRow`,
  `app:flexWrap="true"`) with flat 48-dp children in sketch order:
  Toggle · Language (`wrap_content`, `minWidth 56dp`, ellipsis) · Wrap spinner
  (48 dp) · `raw_bar_trash` · Copy · Polish · Share-Pick · Share-Direct.
  `WorkbenchBarPolicy.twoRows`, the row modules `workbench_bar_raw_head.xml`/
  `workbench_bar_raw_actions.xml` and `SharePair.distributeAsColumns` are
  deleted; the pure arithmetic lives in `ui/FlexRowPolicy` (`rows` = division
  of the rows, `positions`/`gaps` = integer `space-between` with remainder
  distributed outside→inside and tie-break left middle gap). The division and
  palindrome number tests are in `FlexRowPolicyTest`.
- **Polished bar option A.** `ui/FlexRow` (`app:flexWrap="false"`),
  `justify-content: space-between`, three fixed 48-dp squares, share pair as
  the one module `workbench_bar_share.xml` (wrap_content, 96 dp); no
  `0dp`/weight columns any more.
- **No green, no pill.** Both bars mask in `@color/surface`
  (Q1: visually transparent like the page, but opaque against scrolling-through
  content); `accent_pill.xml` and the roles `pill_accent`/`pill_content` are
  deleted. Icon/field tint and language/wrap text are the theme text role
  `?android:attr/textColorPrimary`; `SurfacePaletteContrastTest` pins the
  theme pairs to `surface`/`surface_card` and the wiring.
- **Dividers.** Shared `ui/RowDividerPainter` (1 dp × 20 dp
  `@color/recording_divider`, vertically centred in the row, horizontally in
  the gap between visible neighbours of the same row); `ui/FlexRow` and
  `ui/DividedRow` (share module) use it. Never between rows.
- **New icons.** `ic_copy` (two overlapping rounded rectangles, outline),
  `ic_share` (round three-node), `ic_delete_outline` (clean outline trash can
  with lid/handle, still 24 dp/1.6, no own tint — all shared usage sites tint
  at the usage site: IME `@color/recording_icon_tint`, both
  Workbench bars and `item_manage_language.xml:delete_button`
  `?android:attr/textColorPrimary`, dropdown row via code
  `delete.imageTintList = label.textColors`; `DeleteIconTintPolicyTest` pins
  this), `ic_polish` (24 dp, ONE upright four-pointed star; the
  180° rotation at `raw_bar_polish` drops out), paper plane in `ic_send`
  (`#FF000000`, IME tints at the usage site) and `ic_share_target_placeholder`
  (untinted, `@color/text_primary_enabled`).
- **`raw_bar_trash`.** Tap only shows the toast hint
  `workbench_delete_dictation_hint` („Touch and hold this button to delete the
  whole dictation."), never deletes; long-press deletes the WHOLE dictation
  (Raw + Polished + stored entry) immediately, without dialog/undo.
  Content-Description/Tooltip: `workbench_delete_dictation` („Delete the whole
  dictation — touch and hold"). `DictationStore.delete(id)` new; enable
  `deleteDictation = hasRaw && !polishing` (empty compose slot/leftover/polish
  disabled); in the compose slot only clear in memory (page remains), stored
  `store.delete(id)` + `reload(Selection.Stored(id))` → `applyPages` fallback
  to fresh compose slot; take/controller remain untouched.
- **IME Workbench icon.** Table silhouette (`table.svg` /
  `ic_workbench-variant-table.xml`, 24×24, one fill colour,
  `ic_workbench.xml` with `android:tint="@color/recording_icon_tint"`); replaces
  variant C (tray). **Superseded by #306 (2026-12-19):** active variant
  is **tools** (`variant-tools.svg` / `ic_workbench-variant-tools.xml`, the
  tool SVG supplied by the owner, normalised to 24×24; `ic_workbench.xml`
  with `android:tint="@color/recording_icon_tint"`).

**Superseded** are the bar rules from #270/#291 (green `accent_pill`,
four/„three bars equal"), #265 (`WorkbenchBarPolicy.twoRows`, columns,
`DividedRow` as pill root) and the #288 row-module cut; the tap model (#288 Q1),
the #291 divider view and sticking remain.

## 2026-12-16: #291 — TWO bars plus bold divider: the seam bar falls, all functions remain reachable by icon

> **Bar rules superseded by #295/#302; #291 Q7 („einziger Trenner-View") is superseded by #302 Q3:** field divider plus two 2-dp hairlines on the top bar.

> **Bar rules superseded by #295 (2026-12-17): one-pill raw bar, page colour instead of green, option A, new icons, raw deletion, table icon.**

The owner wanted the middle bar removed („Werkbank: Mittelstreifen
entfernt") and demanded an icon check. The #288 seam bar was a
duplicate (raw head + raw actions + the two polished actions ✕/⇧); after its
removal the page carries **two** bars:

- **Two bars, one divider.** `raw_bar_top` (Raw: access · language ·
  wrap · ✦ · Copy · share pair) and `polished_bar_bottom` (Polished:
  ✕ · ⇧ · Copy · share pair) — between them `workbench_field_divider`, a
  `View` with 4 dp height, `@color/recording_divider`, full content width within
  the 16-dp margin and 8 dp margin top/bottom (owner decision Q1), visible in every
  state. Deleted: `workbench_bar_middle.xml`, `ui/PolishedActions`,
  `ui/RawBar(extraColumns)`, the mirroring of language/wrap/`sharePairs` to
  a second bar.
- **Sticking newly derived (Q4).** Raw area = [top edge `raw_bar_top`,
  top edge divider], sticking only at the top; Polished area = [bottom edge
  divider, bottom edge `polished_bar_bottom`], sticking only at the bottom;
  `heldBars = 1` on both sides (mandatory parameter since #291, no default `= 2`
  any more); `pinBars` takes both bars optionally. The divider lies between
  the areas, the lower bar never lies on it. While editing Raw,
  `bottomOccupied = 0` — not because `bottomTranslation` returns 0 there, but
  because no raw lower bar exists any more and the Polished bar rises at most
  to the divider bottom edge.
- **FieldToggle without `belowField` (Q5, house practice).** The 2-case rule
  (`rotation(expanded)`: closed −90°, open 0°) replaces four chevron cases; the
  180° branch and `RawBar.setExpanded(expanded, belowField)` drop out.
- **Icon check passed.** Every function has a reachable control in
  the upper or lower bar (or the unchanged dropdowns/leftover
  buttons); only the duplicates of the seam bar are gone. A layout pin in
  `WorkbenchLayoutPolicyTest` lists the remaining action IDs of both bars; the
  rule "no divider views" remains for bar rows and pins as the only exception
  `containsExactly("@+id/workbench_field_divider")` (Q7).
- **Design (Q1/Q2).** Sketches updated (`<divider id="workbench_field_divider">`,
  seven one-off raw IDs from `class` to `id`), `workbench.html` newly derived,
  gallery tile „2 Leisten + Strich", README vocabulary `divider`.

**Superseded:** the #288 entry below remains history; its seam bar
(`raw_bar_middle`), `ui/PolishedActions`, `ui/RawBar(extraColumns)` and
`heldBars = 2` were struck with #291.

## 2026-12-13: #288 — THREE bars instead of four: the fields SHARE the bar at the seam, and Polished expands on tap on its text

> **Superseded by #291 (2026-12-16): the seam bar is gone — two bars plus bold divider; the rest of this entry (Polished on tap, flat page) remains in force.**

The owner had the Workbench in `docs/design/ui/workbench-georg.html` and
`workbench-overview.html` „flattened und de-tangled" (both versioned since `c32e1b5`;
**removed 2026-12-13 — the sketch deleted, the structure document lives on as sketch pair
`workbench.html.sketch`/`workbench.css.sketch`, the image `workbench.html` is derived from it**)
and decided: **„follow mock-up: no toggle for polished.
New behavior of the polished text field: a tap into textfield toggles. For the
raw textfield: A tap toggles-open. Hence we need an icon to toggle-close for
raw."** Three decisions carry this:

- **One seam bar, three bars per page.** Instead of four bars (Raw top +
  bottom, Polished top + bottom, #255) the seam carries ONE bar
  (`raw_bar_middle`, `layout/workbench_bar_middle.xml`): the raw head row
  (access · language · wrap), the raw actions (✦ · Copy ·
  share PAIR — it is the raw pair) **plus** the two Polished actions ✕ and
  ⇧ (`middle_bar_trash`/`middle_bar_promote`, `ui/PolishedActions`). The
  raw pill is split into two row modules for this
  (`workbench_bar_raw_head.xml` / `workbench_bar_raw_actions.xml`), because the
  seam bar reuses BOTH — one definition per row, included
  instead of copied. Six equal columns on row 2: the action row carries
  weight 4, ✕ and ⇧ each 1; `ui/RawBar(extraColumns = …)` counts them in
  `fixedPx` so nine slots are never squeezed into ONE row.
- **Polished no longer has a switch — the tap is the switch.** The
  `polished_bar_toggle` drops out everywhere (layout, `ui/PolishedBar`, mockup,
  tests); `ic_field_polished.xml` and `workbench_polished_toggle_desc` are
  deleted (precedent `ic_keyboard.xml` in #155). The open Polished `TextView`
  gets a click listener (`togglePolishedFromField` →
  `toggleSection(isRaw = false)`); the collapsed preview remains the way in
  (#258). **Raw only opens:** `openFromPreview(isRaw = true)` remains
  unchanged, and `workbench_raw` deliberately gets NO listener — a tap
  into the open field is the cursor. Raw therefore keeps its close button
  (`raw_bar_toggle`) in the upper AND in the seam bar.
- **One section, derived sticky bounds (Q8 = M1, own second commit).**
  The two containers `workbench_raw_section`/`workbench_polished_section`
  drop out; `ui/StickyBars` gets its bounds per field from the
  bar positions (`rangeTop = pageTopOf(bar)`,
  `rangeHeight = pageTopOf(bottom) + height − rangeTop`), and `heldBars` tells
  the arithmetic how many bars an area holds (Raw two, Polished one).
  `pinBars` takes an optional top bar (`null` for Polished). The
  numbers are identical (four equations in plan §4.2); the visible gain
  is zero, the benefit is model hygiene — therefore as its own, individually
  revertible commit.

**M1 implemented (second commit, 2026-12-13).** The two containers are gone:
`workbench_content` carries the flat order bar · preview · field ·
seam bar · preview · field · `0dp` spacer · bar, the 8-dp gap sits
on `raw_bar_top`, and the two section layout listeners are ONE listener on
`workbench_content` (the applies call `applyStickyBars()` additionally explicitly).
`pinBars` takes areas instead of containers, `scrollRawToCaret` reads
`pageTopOf(rawTop.view)`/`pageTopOf(rawMiddle.view)`, and the
`InefficientWeight`/`NestedWeights` suppressions fall with the section. The
device points 6/7 (sticking, short page) are the acceptance evidence of exactly this
commit; if something tips there, it is reverted instead of patched in commit 1.

**Untouched:** header and stamp (Q7: the `<bar>`/`<summary>` form of the
overview file is structure, not a pill), the #279 preview cap, the
chevron rule, the IME, `app/lint.xml`.

**Owner sketches are not images.** `scripts/check-ui-mockup.py` has checked since
#288 the SET OF THE GALLERY (`<nav class="tiles">` in `docs/design/ui/index.html`)
instead of `Path.glob('*.html')`: the two owner sketches remain versioned and
are not ID-checked, WIP files no longer make the gate red (#289), and
a sketch row reports every HTML file without a gallery entry (exit 2 on
missing/empty gallery). The test case for this is in
`scripts/check_ui_mockup_test.py` and runs in pre-push.

## 2026-12-12: #279 — the cap of the LOWER preview is the free space up to the pill (floor two lines), only when BOTH fields are collapsed

> **Superseded by #302 Q5 (2026-12-19):** shared preview policy with seven-line lower bound in every collapsed state, equal growth of both collapsed fields, rest down to the window bottom (no floor up to the pill any more — the lower bar is gone).

Owner finding: when collapsed and both texts long, the lower field was either
cut off behind the lower pill or left a dead strip up to the
pill — both consequences of the window-blind seven-line cap from #270.
The assignment: „das untere Feld nimmt so viel Platz, wie zwischen seinem Oberrand
und der Pille frei ist — nicht mehr (die Pille darf nicht rausgedrängt werden),
nicht weniger (kein Abschneiden)."

- **One formula, both symptoms.** `WorkbenchPreviewPolicy.bottomPreviewCapPx`
  = free space between the **top edge** of the Polished preview (in
  PAGE coordinates, `pageTopOf`) and the bottom edge of the lower pill
  (window height − top edge − pill height − content margin), at least
  `MIN_PREVIEW_LINES` (2) lines. On a tall window the preview thus grows
  beyond seven lines (the dead strip closes), on a small one it shrinks
  (nothing disappears behind the pill); below that the floor applies, the page
  scrolls as before and the pill sticks to the window edge.
- **Only in the state „beide zugeklappt".** The gate sits in the Activity code
  (`!rawExpanded && !polishedExpanded` plus guards `scrollRoot.height > 0` and
  `polishedBottom.view.height > 0`), the arithmetic in the policy. Every other
  state — and always the upper (Raw) preview — remains at the seven-line cap,
  byte-identical to #270.
- **The top edge, never its own height.** The formula reads only the top edge of
  the preview, so it is a FIXPOINT: a second layout pass does not change the value.
  The top edge is the PAGE coordinate (section top + preview top) —
  the section-relative `top` is too SMALL by everything above the preview, the
  cap would be correspondingly too large and would push the pill right out. The
  cap follows the window (rotation, keyboard close), which explicitly retracts
  the #270 clause „the cap knows no window" for the lower preview; for Raw
  it still applies.
- **No zero value.** `MaxHeightScrollView` reads 0 as UNCAPPED; the policy
  therefore never returns 0 (floor), and a changed cap is only written on a real
  change — plus the `requestLayout` it needs because the scroller only reads it
  in `onMeasure`.
- **Trigger:** the section layout listeners now also call `applyPreviewHeights`
  — otherwise the cap would remain after a collapse/expand until the next scroll
  (the scroll-root listener does not fire on pure child growth).

## 2026-12-12: #271 — the summary (KF) is a POLISH artefact: one slot tied to the language, `EXTRA_SUBJECT` on sharing, KF in the overview line, editable prompt

> **Amended by #302 Q6 (2026-12-19):** the visibility/sending binding to the spinner language falls — the summary remains visible on language change and is still sent.
> **Further amended by #305 (2026-12-19):** reuse via `storedSummaryFor` drops out (every ✦ produces a fresh summary), a Raw edit/a replacing polish does NOT discard it any more, and the two sequential requests (Polish → Summary) are replaced by ONE combined request (`polishWithSummary`, with fallback); Promote and long-press clear still keep it.

The owner decided the generation timing bindingly: **„1 × pro Sprache.
KF wird immer zugleich mit polish angefordert, wenn sich entweder der raw text
geändert oder die Einstellung im Sprach-Spinner geändert haben."** In addition the
question sieve's overruling: the summary prompt **must** be editable in Manage Prompts,
with reset-to-default like the existing prompts.

- **No new trigger.** There is still exactly one entry: `polishCurrent`
  (the ✦ in the raw bar). No auto-polish (#176 remains), no call from
  `render`/`updateChrome`/watcher. One ✦ tap now costs **two** requests,
  **one after the other** — the KF is formed from the polish RESULT (the text that
  would be shared), which is only possible sequentially. `polishing` remains
  during both
  requests; the dimmed ✦ alpha is the honest in-flight indicator.
- **One slot, tied to the language.** `Dictation.summary` +
  `Dictation.summaryLanguage`; `null` as language is the legitimate
  „keep language" value. A ✦ with the same language and an existing KF
  **skips** the second call and writes the stored value again
  („1× pro Sprache"). Text or language change regenerates.
- **One write operation.** `DictationStore.applyPolish(id, polished, summary,
  summaryLanguage)` writes both in ONE `update()` — one `updatedAtMs` bump,
  no MRU jump through a second write path (risk R3). An empty KF is
  stored as `null`, never as `""`; with it the language also drops out.
- **Invalidation.** `updateRaw`, `updatePolished` and `clearPolished` delete the
  KF together with the polish slot (a KF about text that no longer exists is a
  lie). **Promote keeps it** — the text is unchanged, and Promote is a pull,
  not a new dictation (#208).
- **Display.** `WorkbenchStamp.overview(summary, parts)` is pure: without KF
  byte-identical to #188/#262, with KF `"<KF> (21:48 · 570 words)"`. `summaryOf(page)`
  shows it only on a `Stored` page and only as long as
  `summaryLanguage == polishLanguage`; a language change in the spinner hides the
  old KF immediately (the line repaints in `chooseLanguage`). The layout remains
  unchanged, a long KF wraps.
- **Sharing.** `ShareTarget.send(text, subject)` is the ONE intent builder for
  chooser AND direct send (previously `shareVisibleText` built its intent
  itself — risk R5); `directIntent`/`fallbackIntent` carry the subject
  as well. `EXTRA_SUBJECT` only if a non-empty KF exists — no empty
  extra. All four call sites (Raw/Polished × Picker/Direct) pass
  `summaryOfShownPage()`; leftover and clipboard paths get none.
- **The prompt.** `assets/prompts.json` gets `summary` (one line, ≤ 60
  characters, no Markdown), `PromptStore.KEY_SUMMARY`/`summaryPrompt`; editable
  via `SettingsDraft.summaryPrompt` → `SettingsValidation.apply`, with its own
  reset button (immediate store reset + deleted draft entry, #212 pattern).
  **An empty prompt is the off switch**: the pipeline then does not send
  (`TranscriptionPipeline.summarize` → failure), there is no KF and no
  subject. `ConfigTransfer` needs no change — the prompt prefs travel as a
  whole.
- **Deliberate gap (risk R1, documented instead of glossed over):** without ✦
  there is neither KF nor title. Anyone who wants to close this needs the
  replacement of #176 (automatic polishing) — its own issue, not #271.
- **Tests:** `WorkbenchStampTest` (overview format), `DictationStoreTest`
  (`applyPolish`, invalidation, promote keeps, legacy `null`),
  `TranscriptionPipelineTest` (`summarize`: prompt, carrier, empty/offline/LAN/
  no provider/empty prompt), `PromptsActivityTest`/`SettingsValidationTest`/
  `PromptStoreTest`/`ConfigTransferTest` (third prompt + reset + transfer),
  `ShareTargetTest`/`WorkbenchShareTest` (subject in chooser **and** direct, no
  extra without KF, language binding), `WorkbenchActivityTest` (one KF request per
  language, polish error ⇒ no KF request, KF error ⇒ silent).
- **NO version bump (owner policy).**

## 2026-12-11: #237 — the design matrix gets a budgeted US model lane (owner approval)

The owner rule of 2026-12-03 („keine Modelle amerikanischer Firmen") remains
in force for every agent task. For **this one run** the owner approved on
2026-12-11 a budget-limited exception: the design matrix #237
may use two US image families, because otherwise the matrix would have only CN/UK families
and no US view.

- **Scope of the exception:** exclusively the #237 run (6 families × 4 styles ×
  3 app parts = 72 artefacts), raster lane `openai/gpt-image-2.5-sunburst`,
  SVG code lane `gpt-5.6-terra` + `claude-sonnet-5.5` (both via Cortecs).
  No other agent task, no production code, no generalisation.
- **The exception is time-limited and capped:** hard cap 5 EUR cumulative
  (OpenRouter `data.usage` in USD + Cortecs `usage.cost` in EUR), measured before
  and after every row; on excess the run aborts and escalates.
- **The price basis is measured, not estimated:** the planning notes
  („Kosten 0", 0.041/0.035/0.012/0.080 $/image) are outdated. Live on
  2026-12-11 via `GET /api/v1/models/<id>/endpoints`: qwen 0.003 $/image,
  Seedream 0.008 $/image, gpt-image token-priced (0.00003 $/token),
  Recraft token-priced (0.00001916… $/token). Details in `CONVENTIONS.md`.
- **The choice remains with the owner:** the run produces illustrative material,
  the matrix replaces no product decision; only the owner choice opens
  the palette layer (#238).

## 2026-12-10: Feedback round #270, finding 13 — the on-entry state RESTS: both sections collapsed, no keyboard; the keyboard comes only on owner action

The owner on device: entry (app start AND re-entry after Back) showed both fields
OPEN and immediately raised the keyboard — two actions he had never ordered. **The
reversal is official:** the #173 decision 4 („entering the Workbench must show the soft
keyboard" along with the OxygenOS focus retry in `onWindowFocusChanged`) and the #189 entry contract
(„the visit starts with Raw expanded") are REVOKED — history remains, the texts stand
below. New:

- **Entry rests.** `onResume` does NOTHING more about state: no `setSectionExpanded`,
  no `requestFocus`, no `revealSoftKeyboard`. `onWindowFocusChanged` has dropped
  entirely with the retry. The sections keep what they had; a fresh visit starts
  COLLAPSED (`rawExpanded`/`polishedExpanded` initially `false` — the #189-D15 lines in
  `wireActions` enforcing are deleted, the initial value is the whole contract).
- **The keyboard comes only on owner action:** ＋ (`newEntry()`, #173 decision 6), the
  preview tap (#258, `openFromPreview`) and a started take (`onRecordingStarted()`,
  the field for IME insertion). The D15 auto-start of the own IME in RecognitionService
  is untouched — only the Workbench no longer requests anything of its own accord.
- **The state remains visit property** (#189: never persisted, `setSectionExpanded` changes
  only through owner action) — only WHERE it starts has changed: collapsed, not open.
  The #270 preview contract (findings 9+11) is thereby the entry state of both fields.
- **Test seam:** the `requestKeyboard` seam (#258) is the observable channel;
  `WorkbenchActivityTest` pins „onResume without prior action → no requestKeyboard,
  both sections closed". The old entry expectations (chevrons, placeholder matrix,
  sticky geometry, preview taps) are turned to the new contract.

## 2026-12-10: Feedback round #270, findings 9+11 — the preview contract: BOTH fields ONE rule, seven lines, the thumb is the invitation, the position lives ONE page visit

> **Superseded by #302 Q5 (2026-12-19):** seven-line lower bound remains, but both collapsed previews grow equally up to natural text height (rest down to window bottom), one open field gives the collapsed one the rest, 2-line floor drops out.

**[AMENDED 2026-12-12, #279 — for the LOWER (Polished) preview and ONLY in the state „beide
zugeklappt": its cap is the free space between its top edge and the lower pill
(floor two lines), so it grows beyond seven lines and follows the window. The upper
(Raw) preview keeps everything written here unchanged; the new entry above carries the
reason.]**

The second findings round on the same acceptance day. Finding 9 (black screen on ◀) was a BUG,
not a decision: the band clip was drawn in the WRONG coordinate space (local
space instead of content space — a child's canvas is already shifted by −scrollY by the parent,
so `StableScrollView.draw` catches it in CONTENT coordinates; the clip
`band + scrollY` was the contract, confirmed live on the opo: scrollY 5891, band 270..1146,
overlap with the viewport in the wrong space: none — all black, the pinned
bars included). **[RETIRED 2026-12-10, finding 12: the band clip as a whole has
been dormant since then (owner decision B — the opaque pills are the mask); the
coordinate-space diagnosis remains as find history and as a platform-independent lesson
in `pitfalls/workbench.md`.]** Finding 11 is the owner contract (grilling 2026-12-10, FINAL) and
revises sandwich rule 7 (marked inline there):

- **One rule for both fields (owner: „beide gleich — eine Regel").** Collapsed, each field shows
  its grey preview, capped to **7 wrapped layout lines** (wrap lines,
  no hard newlines), shorter text natural height, empty „None Yet". ONE constant place (superseded by #333)
  (`WorkbenchPreviewPolicy.PREVIEW_MAX_LINES`, the arithmetic `capPx`), ONE test pin
  (`WorkbenchPreviewPolicyTest`, purely arithmetic — `pitfalls/testing.md` forbids
  text measurement) — NO second button per field. **(*#279: applies to the UPPER preview; the
  lower one gets in the state „beide zugeklappt" the free space up to the pill — see the
  entry above and `bottomPreviewCapPx`.*)**
- **Scrollable inside.** The raw preview mechanism (#232 `MaxHeightScrollView`) is now
  the one for BOTH: `workbench_polished_preview_scroll` hosts the Polished preview and its
  placeholder (a ScrollView carries exactly one child), the cap assignment runs via the ONE
  function `WorkbenchActivity.applyPreviewHeights` (7 × line height + the vertical padding
  of the preview — *#279: for the lower preview in the collapsed state instead the free
  space up to the pill, floor two lines*).
- **The thumb is the invitation.** `scrollbarFadingEnabled=false` (XML
  `fadeScrollbars="false"`) on both scrollers: as long as scrolling is possible, the
  platform thumb remains visible — its existence says „da ist mehr". Short text has no
  scroll range, the thumb never draws itself (no fading logic needed).
- **The scroll position lives ONE page visit.** Layout churn, keyboard open/close, closing and
  opening the same field keep it (the #244 `scrollTo(0,0)` on closing has died);
  it is forgotten ONLY on page change (◀/▶/＋/new page). The rule sits
  in `render()` at the visit key (`currentId ?: currentSession ?: compose`) — a
  re-render of the same page (polish result, position sync, recovery rescan) keeps the
  position, a real page change resets both previews to the top. No persistence
  across visits.
- **The half/window geometry of #244 is buried** (`WorkbenchRawHeights` with
  `previewCapPx`/`fixedRowsPx` deleted): the cap knows no window, no keyboard, no
  other field — an IME change does not shift it (tested). **(*#279: this clause
  applies only to the UPPER preview; the lower one plans in the collapsed state against the
  free space up to the pill and thus follows the window — deliberate retraction, not
  relapse into #244: the formula hangs on the top edge, not on its own height.*)** The open
  fields remain untouched (#267: as tall as their text, the page scrolls — the
  #257 inset sits since #270 on the Polished scroller, as always on the
  Raw scroller).

## 2026-12-10: Feedback round #270 — ONE pale-green pill for all four bars, the share dummy, ✦ at 180°, subtle glyphs

> **Superseded by #295 (2026-12-17): the green `accent_pill` and the roles `pill_accent`/`pill_content` are deleted (bars in `@color/surface`, icons `?android:attr/textColorPrimary`); ✦ stands upright (one star). The share dummy remains (now paper plane).**

The first owner acceptance round on the finished sandwich (the acceptance is the session itself) yielded
six findings; they run as ONE issue with a 6-point checklist (#270), commit `64cec85`.
This decision revises parts of the sandwich contract of 2026-12-09 (rules 3, 4, 12, 13 —
marked inline there).

- **All 4 bars carry the SAME pill (owner: „alle 4 Leisten in diesem grünton, aber etwas
  blasser (mehr alpha). und alle 4 Leisten gleich").** New: `pill_accent` = the app icon green
  `#1B5E20` (`ic_launcher_background`) at 30 % alpha — the pill is a TRANSPARENT tone over
  the page, no opaque surface accent any more; the red `#D50000`/#D32F2F (`accent_red`) and the
  neutral `neutral_pill` are deleted. The content role is called `pill_content` (light `#404040`,
  night `#C0C0C0`) and remains EXPLICITLY pinned — the theme's disabled dimming must never hit
  the pale-green pill (accent_on_red precedent #238). Contrast is measured on the COMPOSITE over
  `surface` (light `#B1C2A8`: 5.50:1; night `#23341E`: 7.30:1); `SurfacePaletteContrastTest`
  pins the transparency itself as design and computes with `Contrast.compositeOver`.
- **The share direct slot never disappears (owner: „rechts neben den share icons fehlt … das
  icon … bei ersten Mal brauchen wir da ein dummy").** Before the first pick the chip carries the
  dummy `ic_share_target_placeholder` (rounded app square in `pill_content`, i.e.
  darkened), afterwards the real, never tinted logo; forgetting/loading error falls back to the dummy,
  the tap falls to the picker without a target (existing). Consequence: the pair ALWAYS spans
  two columns (weight 2), the raw pill plans with five 48-dp fixed columns — „one column per
  VISIBLE button" (#265) is superseded. This is the revocation of wireframe E: E („vor dem ersten
  Teilen kein Logo") applied only until the first device sighting.
- **The ✦ stands at 180°** (owner image: „der fette Stern also wird dann rechts, die beiden
  kleinen sind dann übereinander links") — the #261 quarter turn („das Schiff steigt") is
  revoked; pure display, the asset remains byte-identical.
- **The glyph scale of `WorkbenchIconButton` drops 1.5× → 1.2×** (owner: „die svg icons wirken
  sehr klobig … der diamant und die sprechblase haben eine schön dezente Größe"). Taste value,
  owner verdict on device pending.
- **Explicitly regular where the OEM skin bolded:** the closed spinner label
  (`workbench_wrap_spinner_item.xml`) and the raw edit field (`workbench_raw`) pin
  `sans-serif` + `textStyle="normal"`; the size remains (owner: „die font-size passt aber").
- **Collateral (contrast arithmetic):** the sand chip `logo_chip=#D8C9B2` disappeared on the
  pale-green pill (1.16:1 < 1.3 floor) → light `#F6F1E6` (1.67:1 on the composite), night
  remains `#575046` (1.67:1). The pitfall is in `pitfalls/workbench.md`.
- **Addendum (acceptance findings 7+8, same day on the opo):** the pill is applied as a PRE-COMPOSITE
  OPAQUE — 30 % of `#1B5E20` computed over the page ground and stored as a fixed colour
  (light `#B1C2A8`, night `#23341E`). The first draft with REAL alpha turned the
  sticky bars into windows: the field text showed through (the bars are
  masking surfaces, #266 — „blass" comes from colour arithmetic, never from transparency on
  a cover surface). And the owner tightened: „der scrollbereich muss genau den Platz
  zw. den Leisten sein" — for a short while the page drew only in the band between the sticky
  bars (`StickyBars.topBand`/`bottomBand` → `StableScrollView.setContentBand`).
  **[RETIRED 2026-12-10, finding 12, owner decision B — „Band raus, die opaken Pillen sind
  die Maske": the pills fulfil the finding-8 demand themselves — every strip the
  band would have masked is exactly the one on which an opaque bar paints; the band was for the
  content a visual no-op and clipped the bars themselves away in deep scroll. The
  stickiness itself remained untouched (owner: „perfekt").]**

## 2026-12-10: Feedback round #270, finding 12 — band clipping goes out entirely; the opaque pills are the ONE mask

> **Superseded by #295 (2026-12-17): the opaque mask is now `@color/surface` (page colour) instead of `pill_accent`; band clipping remains deleted.**

The owner tested the finding-9 fix on the opo (screenshot 21:49, deeply scrolled open field):
the text renders (the coordinate-space fixation of finding 9 was effective — no black
any more), but ALL FOUR sticky bars are missing. Diagnosis: the band IS the space between the
bars — the bars are its edges and children of the clipped ScrollView, the clip
paints them away as soon as the band is closed (deep scroll); at `scrollY = 0` the
band is open, which is why this never showed in the shallow test. **Owner decision (evening,
option B): band clipping goes out COMPLETELY.** Deleted: `StableScrollView.setContentBand`
+ the draw clip, `StickyBars.topBand`/`bottomBand` along with band tests; the pinning arithmetic
(`topTranslation`/`bottomTranslation`, `elevation = 1f`) remains untouched. The mask is
from now on ONLY the 100 % opaque pre-composite (`pill_accent`, light `#B1C2A8`, night `#23341E` —
NO alpha change, no 99 % experiment). Behaviour: the text glides under the opaque
bars, nothing appears under them, the bars are always visible.

## 2026-12-09: Sandwich — every field is two IDENTICAL bars with the content in between; the 14 rules from epic #249 are the standing contract

The owner drew the Workbench design on 2026-12-09 on the OnePlus, the wireframes A–D
lie corrected in epic #249 (plus E: „vor dem ersten Teilen kein Logo", and the
sticky picture), and the implementation ran as tickets #250–#268. The design in one sentence: **Every
field is a sandwich of two identical bars with the content in between — always, also
collapsed.** What stands here is the standing contract; the details per ticket stand in
the entries of 2026-12-10 (#242, #267, #266, #265, #264, #257, #256, #255, #253, #251) and
of 2026-12-09 (#250) as well as in `state/workbench.md`.

The 14 rules (owner decisions, epic #249):

1. **Structure:** header (◀ position ⚙ ＋ ▶) and below it the centred stamp; then the
   Raw sandwich, then the Polished sandwich; densely stacked, no blank lines. The header
   scrolls away with the page.
2. **Sandwich:** Every field ALWAYS carries two identical bars, top and bottom, in every
   state — also collapsed. The page always has four bars. When opening and closing
   nothing moves; only the chevrons and the content change.
   **SUPERSEDED 2026-12-13 (#288):** the page has THREE bars — the fields share
   the bar at the seam, and the Polished bar carries no access button any more
   (tap on the Polished text). See the #288 entry above.
3. **Raw bar (green pill since #270, before red):** access button · language choice ·
   line-wrap spinner · polish ✦ · copy · share · app logo slot.
4. **Polished bar (the same green pill since #270, before neutral):** access button ·
   trash can · promote · copy · share · app logo slot. No ✦. „Nochmal polieren"
   runs via the ✦ of the Raw bar; that is the same pipeline.
5. **Access button:** chevron first, then field icon, together ONE 48-dp button. Tapping
   toggles on and off, without keyboard. Raw icon: speech bubble with waveform. Polished icon:
   diamond.
6. **Chevron:** collapsed `>` in both copies. Expanded both point to the content: upper
   bar `v`, lower bar `^`.
7. **Content collapsed** (revised 2026-12-10, #270 finding 11 — the preview contract:
   BOTH fields ONE rule, capped to **7 wrapped lines**, scrollable inside, the
   remaining thumb as invitation, the position lives one page visit; the half/
   whole-rest geometry and the three ellipsis lines are buried — the verbatim text
   in `HISTORY.md`; **for the lower preview amended 2026-12-12, #279 — see below**):
   Raw shows the grey, read-only preview, capped to seven
   wrapped lines, scrollable inside. Polished shows the same preview; if BOTH fields
   are collapsed, its cap is the free space between its top edge and the bottom edge
   of the lower bar, with a floor of two lines (no longer cut off behind the
   bar, no dead strip in front of it — the #279 entry above carries the formula), in every
   other state seven lines as before. Empty shows „None Yet". Tapping the preview (superseded by #333)
   or the placeholder
   opens the field, for Raw additionally in edit mode with keyboard. The level „Collapse
   Preview" drops out.
8. **Content expanded:** Raw is editable, without cap and without own frame, as tall
   as the text. Polished shows the whole text. The page scrolls.
9. **Sticking:** When scrolling, the upper bar of a field sticks to the top edge and the
   lower to the bottom edge (above the keyboard), each only within its field, until one
   has passed the field. On a short page the lower Polished bar remains at the bottom edge. The
   cursor remains visible between the bars while dictating and typing; otherwise nothing
   slips.
10. **Distribution:** equal spacing, the gaps stand out through fine dividers
    (like in the keyboard bar). On small phones the pill wraps after the
    language choice: line 1 is access button plus language choice plus spinner, line 2 the
    remaining buttons distributed evenly. Never is a button left alone.
11. **Stamp:** „14:31 · 18 words" — the time as today, plus the word count of Raw; if Raw is
    empty, that of Polished. Counted live, centred.
12. **Share:** The share icon opens the app picker. The slot next to it sends the same
    text directly to the last chosen app — as a DUMMY (darkened app silhouette) before
    the first choice, as the real app logo afterwards (revised 2026-12-10, #270: „appears only
    after the first choice" is revoked). If the app is gone, it falls back to the picker
    and the dummy returns. The logo sits on a subtle round ground.
13. **Polish icon ✦:** rotated 180° — the thick star on the right, the two small ones
    stacked on the left (revised 2026-12-10, #270; the #261 quarter turn „das Schiff
    steigt" is revoked). Pure display, the asset remains unchanged.
14. **Keyboard bar (IME):** unchanged.

**Superseded decisions — none of them applies any more:**

- **The #239 contract** („collapsed ~5 lines scrollable/not editable, expanded
  capped in a limited area with visible bars") is replaced by rules 2, 7 and 8:
  the preview is a real reading surface on the measured window, the open field is
  uncapped and as tall as its text. The #239 line stand-in (`collapsedCapPx`) and the
  #239 train of thought „one bar in the field that switches the state" are thereby dead.
- **The #244 bar rule** („a field shows ONE bar, top or bottom, depending on state") is
  superseded by rule 2: always two, in every state. Likewise the **#244 cap of the open
  field** along with 30 % keyboard minimum height (`expandedCapPx`/`expandedCapFloorPx`/
  `minExpandedCapFraction`) — rule 8 has no cap.
- **#240 „the page does not move while dictating"** is superseded by rule 9: the page
  SCROLLS now (the open field is unrestricted), the bars stick, and the ONE intended
  movement is the cursor rule `ui/WorkbenchCaretPolicy` — `StableScrollView` still refuses
  every bring-into-view wish from outside, i.e. from keyboard and field.

**Build principle (no hard line gate):** one definition per bar type, included instead of
copied (`ui/RawBar`/`ui/PolishedBar`/`ui/SharePair`/`ui/FieldToggle`, all pure rules in
`ui/WorkbenchBarPolicy`/`ui/StickyBars`/`ui/WorkbenchCaretPolicy`/`ui/WorkbenchRawHeights`);
delete before adding; no second truth for states; no divider views when the
row itself can draw. The line balance stands as a report in ticket #268, not as a gate.

## 2026-12-10: #242 — the pill's wrap spinner writes the SAME storage as the Settings page; an open Settings draft takes precedence

The owner (epic #249, rule 11): a compact spinner right of the language choice with 80 / 120 / 200 /
„ohne Zeilenumbruch", which reads and writes the SAME setting as the Settings page „Line wrap
and per-app line wrap" — „EIN Wahrheitsort, kein zweiter". Three decisions carry this:

- **The four widths stand in one place.** `ui/WrapWidthPresets` (pure, no Context) carries
  `widths = [80, 120, 200, 0]`, `label()` („80"/„120"/„200"/„off"), `fieldText()` (digits, 0 = off)
  and `entries(stored)`. The four Settings preset buttons read the same list (behaviour
  unchanged: they still only set the field text, `SettingsValidation` parses digits), the pill
  builds its adapter from it. A stored value that is none of the four (everything from 20 is
  valid, thus also 90) stands as its OWN entry in the list — the display never lies, it does
  not disguise 90 as 80. The labels are literals in the object, as `LanguageOptions` carries its
  own (both are testable without Context, the app delivers English UI).
- **The pill has no own value.** `WorkbenchActivity.seedWrapSpinner()` runs in every
  `onResume` and fills BOTH copies from `SettingsStore.wrapWidth` (#250 mirror discipline as with
  the language choice); a selection writes immediately into the same store and re-renders both copies.
  The spinner is a second DISPLAY, never a second store. The spinner width counts in the
  #265 wrap rule, namely from the layout (`layoutParams.width` = 44 dp), not as a
  second constant in code.
- **An open Settings draft wins (task 3, „im Zweifel nur schreiben, wenn dort kein Entwurf
  hält").** `SettingsDraft.wrapWidth != null` means: the Settings page holds an unsaved
  width, which it only applies on back exit. A store write of the pill would thus later be
  silently overwritten — the pill would meanwhile have shown an untruth. Writing into the draft
  would be the reverse break: the Settings page promises to persist nothing during editing.
  Therefore the pill does NOT write, says once why (`workbench_wrap_draft_pending`) and jumps back
  to the stored value. The state is only reachable if one leaves Settings via Home from a sub-screen
  (the back exit cleans up the draft); normally it is empty when entering the Workbench.
- **Untouched:** `LineWrapPolicy`, the per-app setting, the rest of the Settings page, the IME,
  `app/lint.xml`, all colours (the spinner inherits `accent_on_red` of the pill, the dropdown uses the
  platform row).

## 2026-12-10: #267 — the open Raw field has no cap any more: it is as tall as its text, the PAGE scrolls, the cursor remains between the bars

Owner (epic #249, rules 8-9): „die deckelung des editierbaren raums fällt weg" and in
wireframe B „dem text soviel platz machen, wie er braucht, und scrollen. ein fach gutes UI
bitte!" Thereby the contract „ausgeklappt editierbar in begrenztem Gebiet" (#239), the „die
Seite bewegt sich beim Diktieren nicht" (#240) and the cap formula with 30 % minimum height
(#244) are superseded. Four decisions carry this:

- **The field lies DIRECTLY in the section.** `workbench_raw_scroll` is gone; `workbench_raw` is
  a `wrap_content` EditText between the two Raw bars, with `minLines=2` and WITHOUT
  `android:scrollbars`. The 8-dp margin left/right is since #267 the field ITSELF (it is a
  content surface in the sense of #257, the scroller that carried it is deleted).
  `expandedCapPx`, `expandedCapFloorPx`, `minExpandedCapFraction` and the expand branch in
  `applyRawHeights()` are removed with their contract; `WorkbenchRawHeights` carries only
  the PREVIEW cap (`previewCapPx`, `visibleHeightPx`, `fixedRowsPx`, `marginsPx`), and
  `fixedRowsPx` excludes since #267 the open Raw field itself (unrestricted height).
- **The cursor rule is pure arithmetic** (`ui/WorkbenchCaretPolicy`, table-tested):
  `targetScrollY(caretTop, caretBottom, scrollY, windowHeight, topOccupied, bottomOccupied)` returns
  `null` as long as the cursor LINE lies in the free band `[scrollY + topOccupied,
  scrollY + window height − bottomOccupied]`, otherwise the NEXT `scrollY` that brings it in
  (never negative). `topOccupied`/`bottomOccupied` are the heights of the CURRENTLY STICKING bars:
  `topEdgeOccupiedPx`/`bottomEdgeOccupiedPx` cut the bar's viewport rectangle
  (section top − scrollY + `translationY`) against the window edge. A section that is not
  taller than its bars reports 0 — then the whole window is free.
- **The #244 gate of the caret snap remains.** `scrollRawToCaret` still fires only on REAL
  text or cursor change (`caretFollowLength`/`caretFollowEnd`); a foreign re-layout
  (keyboard, rotation, resize) does not scroll. New is only the target: the cursor line in
  PAGE coordinates (`pageTopOf`, the sum of `top`s up to the ScrollView) and ONE
  `scrollRoot.scrollTo(0, target)`. The scroll listener re-pins the bars immediately.
- **The page still refuses — it is only moved DELIBERATELY.** `requestChildRectangleOnScreen`
  remains `false` (#240): no bring-into-view wish (IME, field) shifts the page. The
  caret policy call is the ONLY intended scroller, not a request. Consequence that the
  owner judges on device: when opening a long dictation the page positions itself at the
  cursor (= text end) — exactly the place the inner scroller showed before.
- **Untouched:** the preview cap along with its own scroller, `requestChildRectangleOnScreen` =
  `false`, the IME, the delivery paths, `app/lint.xml`, `docs/FEATURES.md` history.

## 2026-12-10: #266 — the bars STICK: top and bottom at the window edge, as long as one is in its own field; the bar rule of #244 is thereby superseded

> **Superseded by #302 Q2 (2026-12-19):** only the top bar sticks, namely over the whole page (`raw_bar_top` to bottom edge `workbench_content`, `heldBars = 1`); the lower bar drops out.

The owner (epic #249, rule 9): „die begrenzenden action-leisten bleiben sticky am oberen bzw.
unteren rand, bis sie wegscrollen". That is CSS `position: sticky` with `top: 0` or
`bottom: 0`, limited to its own field. Two decisions carry this:

- **The field is a SECTION, and only the section limits sticking.** Each field lies
  in ONE container (`workbench_raw_section`/`workbench_polished_section`) with its two
  bars and its content; the root has only the scroll. The rule is pure
  arithmetic (`ui/StickyBars`, table-tested): top
  `clamp(scrollY − sectionTop, 0, sectionHeight − barHeight)`, bottom
  `max(min(windowHeight + scrollY − (sectionTop + sectionHeight), 0), −(sectionHeight − barHeight))`,
  and a section that is not taller than its two bars moves nothing. `translationY`,
  never a padding: the bar remains in its field's layout and is only drawn shifted.
- **The "visible height" is the MEASURED height of the ScrollView.** The #244 cap calculated
  display pixels minus inset sum minus bar height; since the lower bar lies IN the field, that is
  the second truth for the same size. `WorkbenchInsets.contentBottomPx` and
  `stickyBarPx()` are gone without replacement along with the #244 cap, `WorkbenchRawHeights.visibleHeightPx`
  takes the measured scroll height — the keyboard is thereby automatically included (the window
  pads itself).
- **On a short page the lower bar remains at the bottom.** The Polished section carries `weight=1`
  and before the last bar a `0dp` spacer: the page is the fillViewport content,
  the section swallows the remaining height and the spacer pushes the bar to the lower
  edge (on a long page both are 0). Lint would like `0dp` here (InefficientWeight)
  — precisely this value collapses the section on a long page (UNSPECIFIED spec of the
  ScrollView ⇒ EXACTLY 0); the suppression with reason stands in the layout.
- **A sticking bar must lie ABOVE its field.** The section draws its children in
  document order, the UPPER bar is the FIRST — without intervention the field covers it.
  Therefore `elevation = 1f` + `outlineProvider = null` (Z order for drawing AND touch, no
  shadow, the flat look remains).
- **Untouched:** the cap of the editable Raw (#267), the chevron rule, the IME,
  `requestChildRectangleOnScreen` remains `false`, `app/lint.xml`.

## 2026-12-10: #265 — the pill wraps AFTER the language choice; the row draws its dividers itself; 56 dp is the floor, not the measurement

> **Superseded by #295 (2026-12-17): no wrapping „after the language choice" any more, but `ui/FlexRow` + `FlexRowPolicy` (`flex-wrap: wrap`, fixed 48-dp children, `space-between` in every row); the 56-dp language lower bound remains. `WorkbenchBarPolicy.twoRows` is deleted.**

The owner (epic #249, rule 10): „es dürfen 2 Reihen werden auf kleinen Handys … `{display: flex;
flex-wrap: wrap; justify-content: space-around;}`. und lass die zwischenräume optisch etwas
hervortreten." Three decisions carry this:

- **Wrapping is an orientation, not a mechanism.** The pill is one row made of two
  rows (`raw_bar_head` = access + language, `raw_bar_actions` = ✦/Copy/Share); `ui/RawBar`
  only switches the orientation of the outer row and the widths of the two rows. A
  flow layout, a second set of layouts or a programmatic re-parenting of views would be the
  second truth for the same pill. Consequence: the two-liner is the XML DEFAULT (the case
  that must never wrap), the one-liner is released at measured width.
- **The row draws, not a divider view.** `ui/DividedRow.dispatchDraw` paints 1 dp ×
  20 dp in `@color/recording_divider` between VISIBLE neighbours. A `<View>` like in the
  keyboard bar belongs to ONE gap of ONE arrangement and remains as an orphaned stroke
  on wrapping (the issue's argument); the drawn variant exists exactly
  where two visible neighbours meet — also in the share pair, where the logo appears
  and disappears. Only horizontal rows draw (stacked vertically the stroke would be a
  foreign body).
- **56 dp is the floor, the text width the truth.** The rule is
  `fixedPx + languageMinPx > availablePx`, and the caller passes
  `min(max(56 dp, text width + field padding))`: the language name must not drop below 56 dp
  (then it would be a stump), but as long as it fits, the pill remains one-line. With „English"
  (≈60 dp) it fits on both devices; „LLM, keep language" (≈150 dp) wraps on the A03
  (316 dp) and — as soon as the share logo is there (240 dp buttons) — also on the OnePlus
  (349 dp). No magic, only the measured arithmetic of the issue.
- **The arrangement must stand in `onMeasure`, not in the layout listener.** A layout listener
  fires AFTER the pass; the first drawn frame would otherwise show the XML default (measured
  2026-12-10: the two-line geometry appeared only after a second pass). Therefore
  the narrow hook `DividedRow.onMeasuredWidth`, which only the pill pays.
- **The share pair is one column per VISIBLE button.** `weight = 2` with remembered logo
  (four equal columns in row 2, six in the Polished bar — wireframes C/D), `weight = 1`
  without (five columns, wireframe E). A pair with two columns and one button would let the glyph
  swim in half a column; `SharePair.distributeAsColumns` owns the share and
  reports every visibility change back to the bar.

## 2026-12-10: #264 — the share pair: the glyph opens the picker, the app logo sends directly; `logo_chip` is a background role with TWO reasons

The owner (epic #249, rule 12): „der share icon soll den app-picker öffnen. und der icon rechts
daneben … soll ohne umschweife den text an die zuletzt gehabte app weitergeben." Until #263
the ONE share button showed the app logo and opened the picker anyway — the button lied about its
effect. Now it is two buttons with two meanings.

- **ONE module, four pairs.** `layout/workbench_bar_share.xml` (`bar_share_pick` +
  `bar_share_direct`) is included by BOTH bar modules, so each child exists
  four times (Raw top/bottom, Polished top/bottom); the bars keep their include ID
  (`raw_bar_share`/`polished_bar_share`). All access runs via `ui/SharePair`
  (`bind(enabled, pick, direct)`, `setEnabled`, `showTarget(icon)`) — the #250/#251/#253 module path.
- **The tint belongs to the bar, not the module.** Like `FieldToggle`, `SharePair` copies the
  `imageTintList` of an action button of its bar (✦ or trash can). Thereby
  `renderShareIcon`, `shareTints` (the IdentityHashMap from #250) and `restoreShareFallback`
  die without replacement: the glyph NEVER changes its image, a foreign logo is NEVER tinted (R2/N2) —
  there is nothing left to save and restore.
- **The direct button exists only after the first choice.** It starts `gone` and without `src`;
  `SharePair.showTarget(null)` (no target, or no icon for the package) lets the pair shrink
  to the glyph. Cold start and re-creation paint it from `settings.lastShareTarget`.
- **The ladder of direct sending** (`WorkbenchActivity.directShareIntent`): remembered
  FULL COMPONENT (`ShareTarget.directIntent`, explicit, no chooser) → old value with package only
  (`ShareTarget.fallbackIntent`) → nothing remembered = picker. `ActivityNotFoundException` means
  „the app is gone": forget target (both keys), redraw pair, picker with the same text —
  the tap is never a dead end. Raw commits beforehand as with the picker (#202/#203).
- **`logo_chip` is a background role with two measurement reasons.** The circle sits on the red
  AND on the neutral pill; one value cannot have 4.5:1 to both, and it does not
  need to — it carries no text. The lower bound is visibility (1.3:1), `SurfacePaletteContrastTest`
  pins it in both palettes (light `#D8C9B2`: 3.37/1.52; night `#575046`: 1.60/1.77).
- **The direct button does NOT carry the style's 1.5× glyph scaling** (`scaleX/Y=1`): a
  scaled background disc would be clipped by the 48-dp bar. It draws in its
  box (chip 40 dp, logo 32 dp, ripple as `android:foreground`) and thus sits calmly in the circle.
- **Untouched:** enable rules (`WorkbenchActions`), `commitEdits()` before raw text sharing, the
  audio sharing of the leftover page, the IME, `app/lint.xml`.


### #270 addendum (2026-12-10, two revisions by the owner feedback round)

The two button lifecycle clauses above are SUPERSEDED; the ladder of direct sending and
the tint set remain unchanged:

- **The direct button NEVER hides any more.** #270 (owner: „das icon … fehlt auf allen 4
  Leisten"): before the first choice it carries the DUMMY (`ic_share_target_placeholder`, the
  darkened app silhouette), afterwards the real, never tinted logo; a stale target falls
  back to the dummy. The pair therefore ALWAYS spans two columns („one column per VISIBLE button"
  is retired).
- **The chip is DELETED (#270-revised, finding 10).** The owner: the disc seemed „elliptisch".
  Cause: as a column button (width 0dp + weight) the disc background fills the COLUMN WIDTH —
  on the wrapped bars that was not a circle but an oval. `app_icon_chip` and
  `logo_chip` are struck from both palettes, the button sits directly on the pill green
  (style ripple, 8dp breathing ring). The contrast measurement of the disc (1.67:1) drops with the reason;
  the `logo_chip` traffic-light clause above is history. Pin: „no background attribute" +
  „drawable file deleted" (`WorkbenchLayoutPolicyTest`, `SurfacePaletteContrastTest`).

## 2026-12-10: #257 — content no longer carries its own frame: the bars are the frame, ONE text inset of 8 dp

The owner (wireframe B in the epic): „nicht noch ein extra Rahmen, hier einfach editierbar sein" and
„dem text soviel platz machen, wie er braucht". Until here the two content cards of the
#238 draft were stacked `card_section_*` ShapeDrawables on the content views (preview,
fields, „None Yet"). They are gone without replacement: the four bars (per field top and bottom) frame the (superseded by #333)
content, between them lies the page ground `surface`.

- **The one rule:** a CONTENT SURFACE never gets a background. The only painted
  surfaces of the screen are the pills (`accent_pill` red, `neutral_pill` neutral) — therefore
  `surface_card`/`card_outline` remain as colour roles although the card drawables are
  deleted.
- **The one inset:** all five surfaces carry `paddingStart`/`paddingEnd` = 8 dp, so the
  text edge lies everywhere equally far (8 dp) inside the bar edge. The horizontal inset
  belongs to the SURFACE, never to the text view inside — otherwise it silently adds up to double;
  `WorkbenchLayoutPolicyTest` pins both („no card background and one 8dp inset").
- **#238 is thereby outdated for the content** (the palette roles themselves remain): the
  card look lives on only as a pill. A future „the content needs a surface"
  would be a new owner decision, not a rollback of this one.

## 2026-12-10: #256 — the bar IS the field header: both label rows are deleted, the access button is the only switch

The owner (wireframes A/B in the epic, „dicht gestapelt"): there is no row any more that writes
„Raw" or „Polished". The access button (#253) in each bar opens and closes the field, the
content lies directly between the two bars of its field — bar, content, bar. The
rows had until then been the header of the fields and doubled three to four bar buttons.

- **Deleted, not hidden:** `workbench_raw_toggle` and `workbench_polished_toggle` along with
  children (`workbench_raw_chevron`, `workbench_copy_raw`, `workbench_polished_chevron`,
  `workbench_clear_polished_b`, `workbench_promote_b`, `workbench_copy_polished`), their
  Activity fields, listeners and the two own chevron rotation lines. The chevron rotation
  lives since #253 only in `FieldToggle.rotation` — after #256 it is the only one.
- **No second truth:** the row buttons called the same methods as the bars
  (`copyRaw`, `promotePolished`, `emptyPolished`, `deliver(polished)`); after the deletion there
  is exactly one place per action, and `updateChrome()` sets four fewer enable lines.
- **The content descriptions travel with the button:** `workbench_raw_toggle_desc` /
  `workbench_polished_toggle_desc` still name the switch (now the access button,
  set by `RawBar`/`PolishedBar`); `workbench_polished` (the row label) is deleted,
  `workbench_raw` remains as hint text of the EditText.
- **New document order (binding for `WorkbenchLayoutPolicyTest`):** header · stamp ·
  leftover actions · empty hint · Raw bar top · Raw preview · Raw field · Raw bar
  bottom · Polished bar top · Polished preview · Polished placeholder · Polished field
  (the Polished bar bottom is the sticking one, sibling of the scroll).
- **Test move:** click on a row → click on the access button (`raw_bar_toggle` /
  `polished_bar_toggle`), row button → bar button (`raw_bar_copy`,
  `polished_bar_promote`, `polished_bar_trash`, `polished_bar_copy`). The two comparisons
  „lower bar mirrors the row" dropped with the row; their statements are covered by
  „both polished bar copies …" and „the bar copies share their enable states".
- **Untouched:** bar contents/order, preview rules, sharing, IME, the ✦ of the
  Polished bar (until #259), `app/lint.xml`.

## 2026-12-10: #255 — EACH field carries its bar top AND bottom, in EVERY state — the #244 one-bar rule is superseded

> **Superseded 2026-12-13 (#288):** the page has THREE bars; the fields share
> the bar at the seam (`raw_bar_middle`), and the Polished bar carries no
> access button any more. The entry remains as history; valid is the
> #288 entry above.

The owner (corrected wireframe A) collapsed: BOTH Raw pills and BOTH Polished bars
remain. The page always shows four bars; when opening and closing nothing moves,
only the chevrons and the content change. This bindingly replaces the rule of 2026-12-08
(„a collapsed field carries exactly one bar", below as history) — #244 remains
valid for everything else (preview, „None Yet", sticky bar, chooser share), its (superseded by #333)
bar count not.

- **Production:** the two visibility lines from `updateChrome()`
  (`rawBottom.isVisible = rawExpanded`, `polishedTop.isVisible = polishedExpanded`) and the
  `isVisible` properties of `ui/RawBar`/`ui/PolishedBar` are gone; the includes
  `raw_bar_bottom` and `polished_bar_top` no longer start `gone`. **No code toggles
  a bar any more** — that is the rule, not a coincidence of the initial state (the reason
  why `polished_bar_top` was changed too: the task list named only the lower
  Raw bar, but a `gone` include without a switch would remain invisible forever).
- **No growth of rows in the expanded state:** collapsed the page already had today four
  rows (two bars, two label rows), expanded six.
- **Untouched:** content and order of the bars, preview cap, the IME, `app/lint.xml`.
  The label rows live on until #256 (two ways to toggle).
- **Test pin:** `WorkbenchActivityTest` — „every field carries both of its bars in every
  state" checks all four bars in all four states; the two #253 tests that used the
  bar visibility as an open marker now hang on the field itself
  (`workbench_raw_scroll` / `workbench_polished`).
- **Verification:** `./gradlew test lintDebug --rerun-tasks` green (numbers in the issue close),
  Lint without new findings, the three contrast audits at zero violations.

## 2026-12-10: #253 — the access button is its own module (`workbench_field_toggle.xml` + `ui/FieldToggle`), chevron first, a pure rotation rule, tint from the layout

Access to a field (owner sketch of 2026-12-09, circles ①/②: „hier wünsche ich ein icon
welches polished symbolisiert und das Feld auf und zuklappt") is ONE 48-dp button made of chevron
and field icon, no second button — that saves 48 dp of width for the language name. It is a
own definition (`layout/workbench_field_toggle.xml`) that sits as the FIRST child in both
bar modules; the IDs `raw_bar_toggle`/`polished_bar_toggle` are the same per bar type in
both copies, the copy distinguishes `RawBar`/`PolishedBar` (the #250/#251 pattern).
Four decisions that bind follow-up changes:

- **Chevron first, then the field icon** (epic rule 5, legend `[> SPR]`/`[> DIA]`). The
  task list of #253 names the children in the other order; the owner legend is
  the binding source, the implementation follows it.
- **The rotation rule is pure and lives in ONE place** (`FieldToggle.rotation(expanded,
  belowField)`): collapsed `-90f` in both copies, expanded `0f` above the field and
  `180f` below it. The label rows continue to rotate themselves until #256 — after #256
  this rule remains the only one.
- **The tint comes from the layout, never from code and never from the toggle layout:**
  `FieldToggle` takes over the `imageTintList` of an action button of its own bar
  (`accent_on_red` on the red pill, `textColorSecondary` on the neutral one). An
  `android:tint` declaration in the shared toggle layout would be wrong for both bars.
- **`setExpanded` is idempotent:** an unchanged state does not restart the 200-ms rotation
  (`updateChrome()` runs on every keypress); the tests set the state
  deterministically and idle the main looper (`idleFor(ROTATION_MS + 100)`).

Intended interim state: as long as the label rows live (#256), there are two ways to
open/close. `tools:ignore="Overdraw"` at the layout root is a documented
detector false alarm for included layouts, no shift of `app/lint.xml`.

## 2026-12-10: #251 — the Polished bar is a module (`workbench_bar_polished.xml` + `ui/PolishedBar`), included twice, both copies carry the neutral pill

The Polished bar (Polish · trash can · promote · copy · share) was — like the
Raw bar before — copied twice by hand, only the lower copy had a background
(`card_section_bottom`). Now: ONE definition (`layout/workbench_bar_polished.xml`), included twice
via `<include>` (`polished_bar_top` starts `gone` and is switched to `polishedExpanded` solely by
`updateChrome()`; `polished_bar_bottom` is the sticking
bar, always visible, its 16-dp margins stand on the include tag). Consequence as with #250:
`polished_bar_polish`/`_trash`/`_promote`/`_copy`/`_share` exist TWICE — all access
runs via `ui/PolishedBar`, never via the Activity root. Both copies carry
`@drawable/neutral_pill` (shape of the red language pill, fill `surface_card`, 1-dp border
`card_outline`): that is the one intended visible change. Behaviour, visibility and
enable rules unchanged.

## 2026-12-09: #250 — the Raw bar is a module (`workbench_bar_raw.xml` + `ui/RawBar`), included twice; child IDs exist twice

The red bar (language choice · polish · copy · share) was copied twice by hand, with
own IDs per copy and double wiring. Now: ONE definition
(`layout/workbench_bar_raw.xml`), included twice via `<include>` (`raw_bar_top` always
visible, `raw_bar_bottom` switched solely by `updateChrome()`). The copy-specific
attributes (id, 8-dp margin, pre-render `gone`) sit on the includes — `layout_*` on an
`<include>` only applies together with overridden width AND height. Consequence that binds every
follow-up change: `raw_bar_language`/`raw_bar_polish`/`raw_bar_copy`/`raw_bar_share`
exist TWICE — a lookup from the Activity root always hits copy 1, so all
access runs via `ui/RawBar`; `shareTints` is therefore keyed by view identity. Behaviour
and appearance unchanged.

## 2026-12-08: #244 — the #239 contract is AMENDED: the preview is back, the bar rules, „None Yet" binding, the spinner repaired, share via the chooser (superseded by #333)

> **SUPERSEDED (#267, 2026-12-10): the CAP of the open Raw.** „ausgeklappt editierbar in
> einem höhengedeckelten Gebiet", `expandedCapPx`, `expandedCapFloorPx` and the
> 30 % minimum height are deleted with `workbench_raw_scroll` (see entry above). Still
> valid: the preview cap, the #244 gate of the caret snap (only real text/cursor change),
> „None Yet", the spinner fix, the seed guard and the share path. (superseded by #333)

Owner dictation on the just-delivered Workbench redesign (#239/#240 + #238): „Bei der
Neugestaltung der Workbench sind Fehler passiert." Three waves, all binding:

- **The preview is back (the #239 amend):** collapsed Raw shows in future a real,
  greyed READING surface (`workbench_raw_preview`, a TextView — NEVER the EditText, never
  focusable), capped to **½ the visible window height**, as long as Polished carries text,
  and to the **full remaining height** if not („die Vorschau darf bis nach unten laufen"). The
  #239 five-line rule (`collapsedCapPx`) is thereby dead — the function was removed with its
  contract. Second stage: **„Collapse Preview"** sits in the field row of the
  collapsed Raw and collapses THIS preview area entirely; a renewed tap (or the
  chevron) brings it back. Both states are pure reading positions, never persisted.
- **The bar rule (SUPERSEDED by #266, see above):** an OPEN field carried its action bar TWICE (above and
  below the field — „vollkommen dupliziert", both fields expanded = four bars); a
  COLLAPSED field carried EXACTLY ONE. Raw keeps its upper copy (also collapsed), Polished
  only the **sticky bar** — the Polished copy 2, a SIBLING below the
  StableScrollView (never its child), visible in EVERY state. Both copies of a bar
  have identical children and identical enabled states (bound in updateChrome). (#255
  superseded the bar COUNT, #266 the sibling role of the lower bar: it now lies in the
  section and sticks there.)
- **„None Yet" is binding (R3/B9):** on normal pages (compose slot, stored (superseded by #333)
  dictations) every COLLAPSED, EMPTY field shows the placeholder in `textColorTertiary` — for
  Raw as for Polished, own resource IDs (`workbench_none_yet_raw`/`workbench_none_yet_polished`,
  pixel gate anchors). **The leftover page is the only exception** — its reason-aware
  `emptyHint` remains the only empty statement (`pitfalls/workbench.md`).
- **The spinner fix (wave 1):** the two cause classes — the plain ArrayAdapter FILTERED
  on the field text (with seed text the popup showed only the selected entry) and the
  enabled coupling to `actions.polish` (on the entry slot the spinner swallowed taps). Fix:
  the shared `LanguageDropdownAdapter` (BaseAdapter + Filterable, `performFiltering`
  returns the COMPLETE list on empty constraint OR exactly matched entry —
  `pitfalls/ime-field.md:45`), selection via the row label click (Oplus trap), and
  the new `language` flag in `WorkbenchActions` (enabled where the page CAN carry text;
  disabled ONLY on leftover pages). The polish BUTTON remains coupled to `hasRaw`.
- **The seed guard (R1/B3):** `seedLanguageSpinner()` seeds only on `languageChosen ==
  false`; `onSaveInstanceState` stores `languageChosen` + `polishLanguage` (null ONLY with
  chosen=true — the deliberate „LLM, keep language" choice survives rotation likewise).
- **The cap fixes (wave 1):** the caret snap fires only on REAL text/caret change
  (a foreign re-layout — keyboard, cap change — no longer yanks); the cap calculates against
  the VISIBLE window height (`WorkbenchInsets.contentBottomPx` →
  `WorkbenchRawHeights.visibleHeightPx`), not against `displayMetrics.heightPixels` — with the
  keyboard open the expanded cap no longer presses the action zones below the edge.
- **The floor (code review blocker, owner decision 2026-12-08):** the cap formula alone
  collapsed the expanded Raw with the system keyboard open to a 22-px shrink
  (keyboard inset ~1096 px + sticky bar + ~1074 px font-scaled chrome against ~1124 px
  visible window). The owner chose the floor variant: `expandedCapPx =
  max(computedCap, 30 % of the visible window height)` — a blanket rule WITHOUT
  keyboard regime branching; in the voice-bar regime (~450–500 px, the owner main flow)
  the floor never applies. Internal scrolling of the field never makes the floored cap
  content-losing.
- **GitHub is a share RECIPIENT, not a feature (owner clarification):** the dictation „GitHub issue
  from a text" was a misunderstanding — GitHub (the app) appears like WhatsApp/Telegram
  in the ACTION_SEND chooser; there is NO GitHub button, no PAT, no API client.
  The share button itself shows the icon of the LAST shared app (`EXTRA_CHOSEN_COMPONENT`/
  `ChooserResult` → `lastShareTarget` → `PackageManager.getApplicationIcon`, tint rule:
  foreign icon without vector tint, fallback `ic_share` with tint).
  The empty, expanded Polished TextView counts in the fixed rows (bound), only a
  BIG Polished text remains excluded (#239 reasoning remains).
- **Share (wave 3):** `ACTION_SEND` text/plain via the three-argument
  `Intent.createChooser(target, title, sender)` (one call across the whole minSdk range);
  the callback receiver is NOT_EXPORTED, registered in onCreate, unregistered in onDestroy;
  the PendingIntent is MUTABLE + UPDATE_CURRENT and the broadcast carries setPackage. The
  receiver reads BOTH payload forms with API-35 guard (ChooserResult only at SDK ≥ 35,
  legacy ComponentName as fallback — the change ID is @Overridable). The chosen package
  persists in `SettingsStore.lastShareTarget`; the share buttons show its icon WITH
  `imageTintList = null` (original colours — R2/N2), the fallback to `ic_share` restores the
  layout tint. GitHub is only a chooser recipient — no PAT, no
  Settings field, no API client (owner clarification: the „GitHub-Issue-Feature" never existed).
- **Tests:** the pins of the three classes inverted/extended (#189 pattern);
  `WorkbenchShareTest` (legacy, suite default SDK 34) + `WorkbenchShareModernPathTest`
  (`@Config(sdk = [35])` — Robolectric 4.14.1 carries the SDK-35 shadows; SDK 36 would need
  ≥ 4.16, which does not exist yet). Suite + Lint + assembleRelease green per wave.
- **NO version bump (owner policy).**


## 2026-12-03: #235 — the design process, the choice „warm", the RAW field contract (#239/#240) and the polish row (#242)

Owner session 2026-12-03 (dictated while hanging laundry): The Workbench look is
unsatisfactory — „es schaut einfach nicht gut aus und ich kann es nicht benennen,
warum". Taste process of the owner: he recognises beauty on SEEING, not
on descriptions — so proposals must be visible.

- **The process (#235, with sub-issues #236/#237/#238):** (1) real
  screenshots from the A03 into the repo (`docs/img/baseline/`, 7 shots, `535b6ef`);
  (2) identical input (screenshots + app description + owner criticism) to
  several non-American image generators — Seedream 5.0 Flash (ByteDance,
  3 prompt directions), Qwen-Image (Alibaba), Flux 3 (BFL Stuttgart), all 0 €
  via the OpenRouter subscription; (3) GLM-5.3-Flash reads the results and
  writes the comparison dossier; (4) the owner chooses. The mockups are committed as
  research artefacts (`docs/img/design-proposals/`, `e15e1ba`).
- **The choice: „warm" (#237 → #238 free).** The Seedream warm mockup
  (`01-seedream-warm.jpg`) is the only real new design: card sections
  on a warm paper tone, clear hierarchy, the red language bar as
  accent pill. The strong red remains signature (the blink rule/#232 rule
  applies unchanged). Mini research result: Seedream renders German text
  perfectly (even reconstructed umlauts from ASCII reference text), Qwen loses
  elements, Flux stumbles mid-sentence — the aesthetic direction comes from
  the prompt, not from the model origin.
- **The RAW field contract (#239) — amends the #189 collapse clause:**
  collapsed Raw shows in future **~5 lines** (scrollable, NOT editable)
  instead of the one-line ellipsised preview; expanded it is editable
  in a **height-capped area** (not fullscreen), action zones and
  the bar above Polished remain visible; scrolling happens only inside the
  Raw area. Pattern reuse: `MaxHeightScrollView` +
  `ImeTranscriptHeightPolicy` (#232, cap = half remaining space).
  **#240:** when dictating into the Workbench the PAGE must no longer
  slip — the growth is handled internally.
  **SUPERSEDED (#267, 2026-12-10):** both clauses — the height-capped
  edit area (#239) and „the page does not move" (#240) — are
  dissolved. The open field is as tall as its text, the PAGE scrolls and
  `ui/WorkbenchCaretPolicy` holds the cursor line between the bars; the
  page still refuses bring-into-view wishes
  (`requestChildRectangleOnScreen` remains `false`). See entry above.
- **The polish row (#242):** centred between language choice and AI icon a
  button-like spinner **80 / 120 / 200 / „ohne Zeilenumbruch"**,
  bidirectionally coupled with the Settings setting „Zeilenumbruch in der
  Workbench" (Output Control) — ONE truth location, two operating points. The
  ✦ polish icon is rotated **90° clockwise** (asset remains
  byte-identical, pure display rotation): big star left + small
  sparkles right then read as an **ascending spaceship** —
  owner decision after his own sighting („lustiger"; the first delegated
  rightward variant is thereby discarded — right would have the ship pointing
  forward, but the owner wanted the ascent).
- **Wave coordination:** #239/#240 (C wave) and #238/#242 touch
  `WorkbenchActivity.kt` + `activity_workbench.xml` — **sequentially, never
  in parallel** (C wave first, then warm palette, then spinner/icon).

## 2026-11-25: #208 — Promote is a pull, not a copy; the MRU ring remains; only ＋ creates a dictation

Owner report (Workbench, two stacked symptoms): (1) „after promoting a
polished text to be the new raw, it should be cleaned up instead of
duplicated"; when paging through with ◀ „was it always the same topic in one
translation or the other". (2) „at least one of the actions promote, edit,
polish cause a new dictation in the mru ring also."

- **Decision: Promote is a pull. (STAYS)**
  `DictationStore.replaceRawWithPolished` sets
  `copy(raw = polished, polished = null)` — the Polished slot is EMPTIED.
  The old reasoning („Polished is the polished version of the NEW Raw, so
  not outdated") did not survive the device test: both fields showed the same
  text, and the ring showed the same topic on adjacent pages. Strict
  no-op if `raw == polished` already holds (as in #178). The compose path
  in `promotePolished()` empties `composePolished` too; the stored path shows
  the emptied field IMMEDIATELY (`showPolished("")` — `syncPositions` writes
  fields deliberately never).
- **RETRACTED same day: Creation-Order.** `a7c7d89` had switched the ring to
  `createdAtMs` („a touch never reorders") — the owner corrected:
  „the ring order should not have been changed … edit SHALL promote to
  youngest". The MRU jump was the INTENDED behaviour, not the finding.
  `11e5b56` restores `updatedAtMs`: bump on every real change,
  `loadAll`/eviction afterwards, edits protect against eviction again.
- **The new invariant (owner clarification): only ＋ creates a dictation.**
  „In the top bar it should only be the ‚+‘ icon that creates a new
  instance … leave all icons where they are." Found `append` sites:
  Compose materialisation (＋/Polish-on-Compose/navigation, #173 model 2),
  transcript arrival, restore-from-leftover — NONE of them sits on
  Promote/Edit/Polish/◀/▶/⚙ on a stored page; the supposed
  „new entry" was the MRU jump itself. Pinned by
  `promote, edit and polish stay on their dictation without instantiating a
  new one` (ring size and IDs unchanged).
- **Tests:** `DictationStoreTest` (promote empties; MRU bumps as in #173;
  no-instantiation pin; legacy file without stamp → `createdAtMs`),
  `WorkbenchActivityTest` („edits it and bumps it to the top" back,
  zone B/C promote with empty Polished field + disabled buttons).
  766 `:app` tests green, `lintDebug` 0, release installed on the OnePlus
  (`f6de166c`). No version bump.

## 2026-11-24: #189 — sections collapse again, Promote points up, zones B and C are identical

Owner report: „Wenn ich in der Workbench auf **RAW** klicke, hatte ich den
Rohtext bisher zugeklappt wie bei HTML summary/details. Das ist verloren
gegangen … Das Icon (eine Linie mit einem Pfeil nach unten) ist irreführend;
ein Pfeil nach oben wäre besser. Zusätzlich soll das Mülleimer-Icon in der
untersten Leiste unter der Polished-Sektion stehen. Ebenso soll ein Tab für
Polished das Polished-Feld zuklappen können."

- **Decision: the #173 accordion comes back, for BOTH sections.** The
  label row is the toggle again (chevron `▾`/`▸` · label · copy button),
  collapsed below it stands a **one-line, ellipsised preview** of the
  content (empty = no line, so no dead space arises). Thereby the
  #178 rule „the accordion is gone" (along with test) is replaced, not extended.
- **Decision: the state lives for ONE visit** (not persisted,
  not in `savedInstanceState`; both sections start open). That is the
  #173 rule „state is not persisted" — collapsing is a reading position,
  not a setting.
- **Decision: a recording opens RAW itself.** A `GONE` field has no
  input connection, the IME insert would be lost (D10 is the delivery path).
  `onRecordingStarted()` (and `newEntry()`, and entry) expands RAW;
  Polished remains untouched because nothing is ever written into it.
- **Decision: Promote points up.** `ic_promote` was Material
  `publish` (line at top, arrow **down**) — read as „push text down",
  although the action lifts Polished **up** into RAW. Now
  `vertical_align_top`, the exact mirror image.
- **Decision (owner, in the plan dialog): the two action rows are
  identical** — `promote` + trash can under RAW **and** in the bottom bar under
  Polished. The trash can is thereby where the owner wanted it, without
  removing the upper access; two IDs (`_b`, `_c`), one action.
- **Tests:** `WorkbenchLayoutPolicyTest`: the „Accordion ist weg" test is
  inverted (order toggle → chevron → copy → preview → field, chevron
  without accessibility, preview one-line + `gone`), the zone test knows the
  new IDs, and a new test compares the **children** of the two
  action rows via a parent index in the SAX collector (`childrenOf`).
  `WorkbenchActivityTest` +5 (collapsed/expanded + preview for Raw and
  Polished, empty section without preview, recording start opens RAW, trash can in
  zone C).
- **No version bump** — the app remains 1.5.1 / 10501.

## 2026-11-24: #202/#203 — a RAW edit is saved while typing, and Polish commits first

Owner report: „In der Workbench wirkt es, als ob das Editieren des RAW-Textes
nicht funktioniert … wenn ich im Textfeld editiere und dann sofort auf Polish
gehe, nicht der aktuellste Text aus dem Eingabe-RAW-Feld verwendet wird."

- **Finding (not a field bug but a commit bug).** `polishCurrent()` read the
  field text correctly, but `commitEdits()` ran only on field loss (and on
  pause/navigation). A click on a button does not shift focus in
  touch mode, so the store still held the OLD raw: the polish result
  hung on the old text via `updatePolished(id, …)`, and the `reload` after the
  response reset the old text. Exactly that reads as „mein Edit ist
  weg".
- **Decision: implicit saving means saving while typing.** The
  TextWatcher starts a 500-ms debounce (`persistRawDraft`) that writes the draft
  via `DictationStore.updateRaw` — and thereby discards the
  Polished slot like every Raw edit. Deliberately NOT part of it: `shownRaw` (the D11b marker
  „already delivered to the clipboard") and the re-merging of the ring; otherwise
  the page would jump under the user or the delivery on
  focus loss would be swallowed.
- **Additionally: every reader commits first.** `polishCurrent()` now begins
  with `commitEdits()`; thereby the result hangs on the edited text and the
  reload shows it. A subsequent focus loss does not deliver the text
  twice (the marker is set).
- **Discarded (owner suggestion from the issue, not confirmed):** a
  disk button above/below RAW. The existing policy is implicit saving;
  a button would be a second save path and an additional explanation in the UI
  — #201/#204 were just going in the opposite direction.
- **Tests:** 1035 → 1037 (`:app`); both new tests were red against the old
  production file (verified via `git stash`).

## 2026-11-23: #191 — on an unfinished page reason and way out stand together; the banner is the ONE way there

*(Banner clause SUPERSEDED 2026-11-29 by #226: the banner is deleted — „Leftovers never announce themselves"; the order rule applies without the banner stage: Header → When-line with the reason → Actions → language/polish zone → Raw.)*

The device test of the #186 flight (Samsung, airplane mode) disproved the arrangement from #188:
on an unfinished page the four actions (Retry STT,
Restore, Share, Dismiss) stood at the very bottom — the owner first paged through 1/3 · 2/3 · 3/3
before he found Retry STT. The banner named count and time, but did not read
as something that leads anywhere. Two rules follow from this; otherwise nothing
changes (same actions, same `RecoveryActions` rule, same
`pendingTarget`/retry paths, no automatic page change).

- **Order on an unfinished page:** header icons → banner (if
  present) → When-line with the reason → **actions** → language/polish zone →
  Raw. Nothing stands between the reason and the way out; the actions are
  `0dp` + `layout_weight=1`, so the long labels wrap inside the button on a narrow screen
  instead of running out of the page (no own scroller —
  only the outer ScrollView scrolls, #173 decision 8).
- **The banner is the ONLY affordance that leads to a leftover.** It
  sits directly under the header, is full width, carries count + latest stamp +
  „tap to open" and a ripple. It is **not** filled with the accent colour:
  DeviceDefault accent is dark in the light theme (#475D92 in AOSP) and in the
  night theme very light (#D9E2FF) — neither `textColorPrimary` nor
  `textColorPrimaryInverse` remains readable on both. Therefore accent text +
  2-dp accent border on `?android:attr/colorBackground`, height from
  `?android:attr/listPreferredItemHeightSmall`, inner padding from
  `listPreferredItemPadding{Start,End}` — all theme attributes, no
  colour literal (`XmlColorPolicyTest`).
- **No automatic page change** (owner decision, deliberate): the
  compose page remains the landing page; the banner is the declared way to the
  leftover, not a jump on entry.

## 2026-11-22: #188 — unfinished dictations are pages of the Workbench ring

#185 gave the leftovers their own screen (Activity + layout + own list) next to the ring.
Those were two lists about the same question — „what is still waiting for me?" — and
the user had to jump between them. #188 merges them: one ring,
two page kinds. Four decisions, all confirmed by the owner on 2026-11-22.

- **Merged view, NO schema change.** A `WorkbenchPage` is a
  view over its source — `DictationStore` remains the one truth for text,
  `FragmentJournal` the one for audio. No page is persisted, no field
  is added, no second store arises. A schema move would have copied the
  audio truth into the text world, and the next aborted run
  would have two states that can diverge.
- **Chronological by last change.** Ascending like
  `DictationStore.loadAll()` (`updatedAtMs` for stored dictations,
  `startedAtMs` for a leftover, an undated leftover at the END, ties
  by ID). The last element is „neueste". Reasoning: a leftover has
  no content one could touch — its start is its whole being, and
  a page that could be from today must not be buried under everything else.
  A special case „leftovers always on top" was discarded: it
  would have produced two orders in one ring, and the MRU concept (#173) applies
  to text, not to pages.
- **The leftover page is read-only and not focusable.** Raw is empty,
  `isEnabled`/`isFocusable` false; `DictationTarget` is `NEW` there, so a delivered
  transcript creates a NEW dictation instead of editing a page
  that has nothing to edit. The alternative (leaving Raw editable) would have
  meant that the IME writes into a field whose content may never be saved
  — the `read()` invariant of `DictationStore` (empty `raw` is
  discarded) otherwise turns this into silently lost input.
- **The own screen from #185 is retired, the actions move onto the page.**
  The Activity, `activity_recovery.xml`, `item_recovery.xml`, its manifest entry,
  `ContrastMatrix.SCREEN_RECOVERY` and its test are deleted;
  Retry STT / Restore text / Share audio / Dismiss sit on the page
  (`RecoveryActions` rule unchanged). The two non-trivial flows are
  extracted as `recovery/RecoveryRestore` and `recovery/RecoveryShare` so that
  the Workbench carries no second copy and the contracts (store before
  journal delete; SEND vs SEND_MULTIPLE) remain testable. `RecoveryCoordinator.onFinished`
  now has exactly ONE owner (the Workbench).
- **The banner is count + jump.** `"<n> incomplete dictations · <stamp of the
  newest>"`, tap jumps to `WorkbenchPages.newestLeftoverIndex` — there is
  no list any more behind which it could lead.
- **Discarded:** an `updatedAtMs` field in the journal (schema), a third
  store instance as merge cache (the three existing instances and their
  per-instance `@Synchronized` are already a trap), and an auto-open of the
  newest leftover page on entry (that would tear the user out of the
  compose slot zone, D15).

## 2026-11-20: #178 — the Workbench has two polish sites and a read-only Polished field

- **Two polish buttons, one language:** `workbench_polish_a` (zone A, above
  Raw) and `workbench_polish_b` (zone B, between Raw and Polished) are both
  `Button`s with `ic_polish` and the text "Polish"; the two
  language spinners (`workbench_language_a`/`_b`) share ONE per-visit
  `polishLanguage` — D9 from #173 (the per-dictation language of the spinner, never written back to
  `settings.targetLanguage`) remains valid. A third
  trigger does not exist.
- **Polished is read-only:** `workbench_polished` is a `TextView`
  (`focusable=false`), not an `EditText`; the field cannot hold focus, so
  `POLISHED_EDIT` drops out as target — `DictationTarget` is only
  `NEW` / `RAW_EDIT`.
- **Promote and Clear are store actions in place:**
  `DictationStore.replaceRawWithPolished(id)` sets Raw = Polished (the
  Polished text remains, MRU bump only on a real change, `null` without
  Polished text — **superseded by #208**: Promote empties the Polished slot,
  a pull instead of a copy; see the top entry);
  `clearPolished(id)` sets Polished to `null` (bump only on
  change).
- **Enablement lives in pure code:** `ui/WorkbenchActions.enabled(hasRaw,
  hasPolished, polishing, ringSize, onCompose)` → `Actions(polish, promote,
  clearPolished, copyRaw, copyPolished, prev, next, new)`; the Activity
  writes no enablement rule. The asymmetry is intentional: a single
  stored entry is reachable from the compose page
  (`prev/next = ringSize >= 1`), not within the ring (`>= 2` — a
  one-entry ring would be a self-loop).
- **Chrome:** only icon header (◀ · position label · ⚙ · ＋ · ▶) and three
  action zones (A above Raw, B between Raw and Polished, C below Polished); the
  accordion machinery from #173 is removed, both fields stand permanently.
- **Tests:** new `WorkbenchActionsTest`, `PostSendParkingPolicy` suite; the
  store cases for `replaceRawWithPolished`/`clearPolished` and the
  `WorkbenchLayoutPolicyTest` geometry are adapted. 767 tests green
  (`:app` 541, `:core` 171, `:analyzer` 55), `lintDebug` 0 errors,
  `assembleRelease` green.
- **NO version bump (owner policy).**

## 2026-11-20: #176 — the Workbench polishes only when asked: Auto LLM removed

Owner decision after the keyboard handover landed: *"ich habe das so diktiert
und dann war ich eigentlich fertig … ich muss den Tastatur-Wegblenden-Knopf
einfach verwenden."* That settled the send/dismiss flow (#174/#175); the next
question was the Workbench's button clutter and whether Auto LLM earns its
place. **It does not.**

- **Why it goes:** the Workbench is a text manager — dictate, redact, deliver.
  Auto LLM rewrote the Raw text on field-leave, i.e. exactly the text being
  redacted, and it was a second trigger for the same action as **Re-polish**
  (the rule "polish once on field-leave while the Polished slot is empty" is a
  state machine nobody re-derives later). A polish is now a deliberate click.
- **What stays untouched and matters:** Workbench dictations are still raw —
  #168 forces raw inside our own app and the IME bar is disabled there, so the
  "polish happened in the IME" and "polish happened in the Workbench" paths can
  never both fire. The polish itself is `TranscriptionPipeline.polish`,
  driven by Re-polish with the per-dictation language (never written back to
  `settings.targetLanguage`). A raw edit still discards the polished slot, no
  confirmation, no re-polish. **The "Re-polish is the only polish site" reading
  is superseded by #178** — the Workbench now has two polish buttons (above Raw,
  below Polished) sharing one per-visit language; the superseded claim is in
  HISTORY.md.
- **Removed:** the checkbox (`activity_workbench.xml`), `workbench_auto_llm`
  string, `SettingsStore.workbenchAutoLlm` + its key, the checkbox wiring and
  `silenceAutoLlm` guard, `onAutoLlmChanged`, the `onFieldLeft` auto-polish
  block (#173 decision 9) and the auto-polish after a delivered dictation
  (#171). No migration — the stale key is never read.
- **Tests:** four Auto-LLM tests removed; the former "with auto-llm off …" test
  survives renamed as *"a delivery never polishes on its own — a raw edit
  empties the polished slot"*, because that is now the invariant for every
  delivery, not a branch.
- **Supersedes** the Auto-LLM clauses of #171 (D8) and #173 (decision 9); the
  page/MRU model of #173 is unaffected (its accordion was removed later, by
  #178).
- **NO version bump (owner policy).**

## 2026-11-19: #173 — the Workbench entry model: compose slot, page-decided target, MRU ring

Owner report after the first real run on the OnePlus plus the grilling of
2026-11-19. **This entry replaces D4's target rule ("a manually changed Raw
field ⇒ continue that edit") and D4's entry picture ("opening the screen shows
the newest dictation and never creates")** — the page model below is binding.

- **The visible page decides the target, never a text comparison.** Compose slot ⇒ NEW · stored dictation ⇒ RAW_EDIT (at the caret, whether or not the user typed first). The old rule compared the field text with the text shown at render time, so a caret move alone meant "new" and dictating into an old Raw silently created another entry. Consequence: on a stored page a dictation never creates an entry; the compose slot and ＋ are the only creators. **The third branch (focus in Polished ⇒ `POLISHED_EDIT`) was removed by #178** — two targets only, and the read-only polished field cannot hold focus; the superseded text is in HISTORY.md.
- **The compose slot is transient.** It exists in memory only, is the page on entry, is never persisted while empty, never counts against the cap and is not part of the ring. Navigating away from a pristine slot discards it; any content materialises it first (`DictationStore.append`), also when ＋ is pressed. A dictation without raw text is rejected by `read()`, so polished-only slot content becomes the raw text when materialised.
- **A fresh slot on every `onCreate`** — cold start, rotation, dark-mode change, process-death restore alike. No `savedInstanceState` plumbing: `onPause` materialises a typed-into slot, so nothing is lost; the user returns to a fresh entry page.
- **Ordering is last-touched (MRU).** `Dictation.updatedAtMs` is the sort and eviction key (legacy files fall back to `createdAtMs`); `append` sets both stamps, `updateRaw`/`updatePolished` bump only on a real change. Display order and eviction order are the same list, so they cannot disagree. Mere browsing never bumps. (Re-affirmed 2026-11-25 by #208 after a same-day excursion to creation order was retracted — see the top entry.)
- **The ring wraps; the compose slot is outside it.** ◀/▶ cycle the stored dictations in both directions; both arrows leaving the compose slot land on the newest. The label is `n / m` in the ring and "new" on the compose slot. ＋ New sits centred in the header and is always enabled; on an already-pristine slot it only focuses Raw.
- **The fields are permanently visible, stacked in one column.** `wrap_content` + `minLines=2`, no inner scrollbar, no cap — only the outer ScrollView scrolls. **#178 removed the accordion:** each label row carries only the label and the copy icon, the actions live in three zones around the fields, and there is no chevron and no one-line preview any more (superseded text in HISTORY.md). `WorkbenchLayoutPolicyTest` still pins the geometry statically.
- **No automatic polish remains.** The Auto-LLM bullet of this entry (polish once on Raw field-leave while Polished is empty) is gone since #176 — see that entry; a raw edit still discards the polished text.
- **The IME auto-start stays** (decision 4 of the grilling): entering the Workbench starts the recording and shows the soft keyboard. `showSoftInput` from `onResume` was measurably ignored on the OPO (`mShowRequested=false`), so `revealSoftKeyboard()` retries from `onWindowFocusChanged` and also asks the compat insets controller. Verified on the device (`mInputShown=true`, keyboard above the insets-padded content).
- **Swipe navigation is out of scope** (owner, parked 2026-11-19) — it needs its own issue and a decision between ViewPager2, a fling interceptor and chrome-only swipe.
- **NO version bump (owner policy).**

## 2026-11-19: Epic #166 — the Workbench, and what the grilling settled (#167–#172)


The full decision set D1–D15 lives in issue #166's "Grilling complete" comment
(the spec). This entry records the implementation-shaping consequences.

- **The FIFO is a directory, not a preference.** One JSON file per dictation under `filesDir/dictations/`, temp file + rename (#167). SharedPreferences rewrites the whole file on every `apply()` and would lose exactly the edits the persistence exists for; the directory is excluded from cloud backup and device transfer in ALL three rule containers, pinned by `BackupRulesTest` exactly like #101 does for the secrets file.
- **A dictation is created by a transcript, and the target is decided when the recording STARTS.** The IME inserts into the focused field (D10), so after the insertion a user edit and a keyboard insertion are indistinguishable. `WorkbenchActivity` therefore snapshots the target on `StateChanged(RECORDING)`: Polished focused ⇒ edit the polished text; a manually changed Raw field ⇒ continue that edit; otherwise ⇒ a new FIFO entry (D4). Opening the screen never creates or evicts anything. (**SUPERSEDED by #173** — the target rule is now page-decided, the entry page is the transient compose slot; see the top entry.)
- **LLM is forced off inside our own app, session-scoped, never persisted.** `LlmTargetPolicy` + `TranscriptionPipeline.forceRawMode` set by the controller for exactly one run (#168). The bar toggle renders disabled. (**Display rule superseded by #211:** it shows the **effective** state — unchecked inside our own app — not the global one; the old "shows the still-global state, 'off' would be a lie" reasoning held only while the toggle was enabled.) The global `raw_mode` is never written by the rule.
- **The Workbench has no automatic polish.** The pipeline's `polish(raw, language)` is the deliberate polish path; #176 removed Auto LLM entirely (no setting, no field-leave trigger, no post-delivery trigger), and #178 split its one trigger into two buttons sharing one per-visit language (see both entries). A raw edit discards the polished slot with no confirmation and no silent re-polish (#171).
- **Delivery is unconditional and sensitive.** Send ⇒ transcript, changed field on focus loss ⇒ its text, copy button ⇒ the visible field; unchanged field left ⇒ nothing. `ClipboardDelivery` sets `EXTRA_IS_SENSITIVE` on API 33+ — an automatic delivery is not the deliberate IME-salvage copy (#170, #138's asymmetry is intended).
- **The Workbench is the launcher entry; Settings becomes an unexported screen** reached from the Workbench and the IME gear (#169). Exactly one MAIN/LAUNCHER activity, pinned by `LauncherEntryTest`.
- **The screen owns its insets** (`WorkbenchInsets`: bars + cutout + IME, max per side, rebuilt from the XML base) — the first activity that does, because targetSdk 36 lays it out edge-to-edge.
- **Documents amended, not silently overridden:** CONVENTIONS' "the UI never shows raw" is explicitly amended (Raw/Polished are now field labels), DOMAIN's statelessness is scoped to the service (the app is stateful by design), and AGENTS.md's AppCompat/Material claim is corrected (false since #61).

## 2026-09-30: Dictation target recorded at dictation start (#102 amendment)
- **Choice**: Both entry points call `SettingsStore.recordKnownApp(callerPackage)` when a dictation **starts** — IME `PolishedVoiceInputIME.startIfPermitted()` (send-button start + `onStartInputView` auto-start) and bound `PolishedRecognitionService.onStartListening()` (after `resolveCallerPackage`). The insertion/delivery-time calls stay as the authoritative capture/fallback and are absorbed by the 24 h throttle, so still no extra disk I/O. No `SettingsStore` API change, no Settings UI change.
- **Reason**: The MRU/learning was only bumped on a **successful insertion**, so while dictating into an app (RECORDING/PAUSED) and opening Settings via the IME gear — which pauses and launches Settings — the previously-inserted app was still on top, violating the minimum requirement that the currently active app is on top. `currentCallerPackage()` was likewise re-resolved after focus could have moved.
- **Semantics**: "used" now starts at dictation **start** — an app the user starts dictating into but cancels is learned (owner-approved; simpler than an MRU-only start bump that would preserve insertion-only persistence).
- **Tests**: `SettingsStoreTest` +1 ("recording the target at dictation start makes a new app the top entry immediately"). `./gradlew test` → **281 green** (was 280); `./gradlew assembleRelease` green. Owner on-device feel-check **done 2026-10-01** (daily use); #102 closed, shipping in v1.3.4 (10304).

## 2026-09-30: In-memory MRU ordering for the learned-app dropdown (#102)
- **Choice**: `SettingsStore` keeps a `@Volatile` immutable `mruOrder: List<String>` (copy-on-write, mirroring `knownAppsCache`). `recordKnownApp()` moves the package to the front on every successful dictation **before** the 24 h throttle check; `knownAppsByRecency()` returns MRU-ordered apps first and the remaining known apps by descending `lastSeenMs` (MRU entries no longer in the known map are dropped defensively); `forgetKnownApp()` removes the package from the MRU list. Settings UI unchanged — the top entry (now the last-used app) is already auto-selected (`SettingsActivity.kt:199`).
- **Reason**: #100's ordering (descending `lastSeenMs`, rewritten only every 24 h) left a re-used app below a more-recently-inserted one within a day, contrary to the everyday expectation that the app just dictated into is on top. Settings is normally opened from the IME gear in the same process, so an in-memory list is exact for the common flow.
- **I/O**: zero additional disk writes and reads — the MRU is memory-only; the existing `known_apps` throttle/write path is untouched.
- **Tradeoff**: Exact only within a running process; after a process death the order falls back to the stored `lastSeenMs` (up to 24 h coarse). Persisting a scalar `last_used_package` per dictation (Option B) was considered and deferred — addable later without rework.
- **Semantics**: "used" = successful dictation insertion; selecting/editing a width in Settings does not reorder.
- **Tests**: `SettingsStoreTest` +3 (bump inside the 24 h window; A→B→A restores A; forget drops the MRU entry). `./gradlew test` 280 green.

