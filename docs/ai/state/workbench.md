---
type: State
title: Project State — Workbench
description: The Workbench pages, the entry model, the polish sites and the recovery surface.
tags: [knowledge, state, workbench]
generated: { by: opencode/knowledge-persistence, at: 2026-12-31T06:00:00Z }
verified: { by: opencode/knowledge-persistence, at: 2026-12-31T06:00:00Z }
sources: ["#370", "#341", "#342", "#339", "#333", "#323", "#314", "#308", "#288", "#291", "#295", "#296", "#302", "#303", "#305", "#235", "#236", "#237", "#238", "#239", "#240", "#241", "#242", "#249", "#250", "#251", "#252", "#253", "#254", "#255", "#256", "#257", "#258", "#259", "#260", "#261", "#262", "#263", "#264", "#265", "#266", "#267", "#268", "#270", "#271", "#279"]
status: stable
---

# Project State — Workbench

## #375 — the leftover page's status block replaces the three buttons; the ring cap counts stored dictations only (2027-01-01, implemented; owner device check 2027-01-02 returned three findings → fix round 1 implemented, re-check pending)

Detailed decision record: [decisions/workbench.md](../decisions/workbench.md) (2027-01-01 #375, amended 2027-01-02 fix round 1).

- **Layout / strings:** `workbench_leftover_status` (title + body, plain platform TextViews, 8dp gap, GONE) between `workbench_stamp` and `workbench_leftover_actions`; the three leftover buttons are gone; the damaged dismiss button id/string becomes `workbench_dismiss_damaged`; `workbench_leftover_detail` has two placeholders (`%1$d s · %2$d fragment[·s]`); new `workbench_leftover_status_title`/`_body`/`workbench_leftover_not_tried`; reworded `workbench_leftover_hint`/`_completed`, `ime_rescue_saved` ("Saved — transcribes automatically.").
- **Fix round 1 (2027-01-02, owner device check):** (1) **Q2 OVERRIDDEN BY THE OWNER** — the ring cap counts stored dictations ONLY; unhealed leftovers never enter the cap and are never evicted by it (the journal's 256 MiB `prune` is their only automatic bound). `WorkbenchFifo.plan(dictations, cap)` lost the `leftovers` parameter and `Eviction` lost `sessionIds`; `WorkbenchFifoEnforcer(store, cap, now)` lost the journal read, the unhealed filter, the `excluded` lambda and the `sessionIds` eviction loop (no `REASON_FIFO_EVICTED` writer any more; the constant stays as the persisted tombstone vocabulary, no `RecoveryReason` mapping exists). (2) **Tap the status block** (owner request): `workbench_leftover_status` is clickable/focusable with the borderless platform ripple (`?android:attr/selectableItemBackgroundBorderless` — the #213 icon-button ripple; plain `selectableItemBackground` is the #173 night-theme warning), bound in `bindLeftoverStatus` (unfinished leftovers only) → `app.wakeRecovery("leftover-tap")`; no new string. `WorkbenchLayoutPolicyTest` pins the clickable + ripple allowance.
- **Activity:** `bindPageActions` (unfinished → status + action row GONE; completed → Restore only; damaged unchanged), `bindLeftoverStatus` through `ui/LeftoverStatus`, `leftoverDetail` without the reason, `appendDictation`/`appendDictationVerified` (ring cap around `store.append(raw, prune = false)`), `recoverLeftovers`/`refreshPages` run `app.workbenchFifo.enforce(0)` before the scan, `onRecoveryFinished()` silent rescan only.
- **Ring cap:** `ui/WorkbenchFifo.plan` (pure; stored dictations only since fix round 1, one `WorkbenchPages` comparator, cap `coerceAtLeast(1)`) + `dictation/WorkbenchFifoEnforcer.enforce(reserve)` (re-reads the store, evicts via `DictationStore.deleteById`, live `cap`); wired in `PolishedRecognitionApp` (`workbenchFifo`, `storeDictation`, `storeDictationVerified`), `FileTranscriptionCoordinator.storeDictation`, `SettingsValidation` FIFO shrink, the activity's append paths.
- **Docs:** `docs/design/ui/workbench.html` (status block), `scripts/screenshots_driver.py` (waits on `workbench_leftover_status`), `docs/help.html` (automatic healing + status block + tap clause, dictations-only ring, no Retry STT), `docs/FEATURES.md`.
- **Tests:** `WorkbenchFifoTest` (rewritten to the dictations-only planner), `WorkbenchFifoEnforcerTest` (rewritten: no journal interplay, leftovers never touched, `deleteById` pin), `WorkbenchActivityTest` (+ tap wakes `leftover-tap`, completed leftover has no click listener), `WorkbenchLayoutPolicyTest` (clickable + borderless ripple), `AppButtonPolicyTest`, `ToastTextPolicyTest`, `SettingsValidationTest` (shrink evicts dictations only, leftovers survive).
- **Open:** owner device re-check after fix round 1 (README screenshots `docs/img/workbench-leftover-*.png` still show the old buttons — follow-up, plan appendix N5; recorded non-blocking leftovers N1–N12; N1's FIFO race became moot through the Q2 override).

## #370 — Workbench ＋ long-press: pick an audio file → STT-only Raw of a new dictation, streaming O(1) memory (2026-12-31, implemented; owner device check pending)

Detailed decision record: [decisions/workbench.md](../decisions/workbench.md) (2026-12-31 #370).

- **Entry point (`WorkbenchActivity`):** `newButton.setOnLongClickListener { startAudioPicker(); true }`; the click handler stays `newEntry()` and `newButton` stays enabled for tap during a file job. `newButton.tooltipText` becomes `workbench_new_tooltip` ("Touch and hold to transcribe an audio file"); `contentDescription` stays `workbench_new`. `startAudioPicker()` uses the classic Material-free route (`Intent(ACTION_OPEN_DOCUMENT)` + `CATEGORY_OPENABLE` + `type = "audio/*"`, `runCatching { startActivityForResult(...) }`), no `<queries>` entry and no `resolveActivity`; `onActivityResult` (`@Deprecated("Deprecated in Java")`) acts only on `REQUEST_PICK_AUDIO` + `RESULT_OK` with a Uri and **re-checks the busy guard**. No storage permission, no `takePersistableUriPermission`.
- **Busy guard (`audioPickRefusal`)**: `controller.state != IDLE`, a running file job, `recoveryCoordinator.isRunning()` → `workbench_audio_busy`; `settingsStore.sttProvider == null` → `workbench_audio_no_provider`. Refuses before the picker and again on result; the coordinator's `start(uri)` returns `StartResult.NoProvider`/`Busy`/`Started` and checks the provider before any work.
- **Streaming chain (`:core` pure + `:app` audio):** `WavReader.readHeader` (44-byte header only, shared with `read`); `FileAudioChunkPolicy` (chunk bytes from `WavChunker.MAX_CHUNK_BYTES`/`MAX_CHUNK_SECONDS`, `MAX_DECODED_SECONDS = 3 h`, `MAX_SOURCE_BYTES = 2 GiB` copy cap, `BUFFER_BYTES = 64 KiB`); `FileAudioChunkStream` (pull-style `nextChunk()` over `PcmAudioSource`; lazy chunk creation — no empty trailing chunk at an exact multiple — `WavWriter` header patched at finalize, `maxDecodedBytes` cap, zero audio → `FileAudioException`); `PcmMixdown` (16-bit/float channel-average to mono, pure JVM). `:app`: `PickedAudioSource` (stream copy ≤ 64 KiB buffer into `cacheDir/file-transcribe-<token>/source.<ext>`, copy cap, delete partial target on failure, sweep leftover `file-transcribe-*` at every job start), `WavPcmAudioSource` (streams canonical WAV after the header-only check), `CodecPcmSource` (`MediaExtractor` + `MediaCodec` blocking loop, `findDecoderForFormat`, 16-bit/float output, mono downmix, source sample-rate preserved, no resampling, typed `FileAudioException` on any failure), `FileAudioSourceFactory.open` (canonical WAV header → WAV source, everything else incl. OGG → decoder — no OGG pass-through).
- **Job (`pipeline/FileTranscriptionCoordinator`, app-scoped in `PolishedRecognitionApp` beside `RecoveryCoordinator`):** one job at a time; copies, pulls one chunk, yields through the injected `beforeChunk` gate (`ChunkYieldGate` waits while `controller.state != IDLE` or `recoveryCoordinator.isRunning()`), uploads via `pipeline.sttRequestRunner.run(audioFile=chunk, config, chunk, chunkCount)` (one request path; `chunkCount` from the source estimate, null when unknown), deletes the chunk in `finally`; temp dir deleted in `finally` (NonCancellable). Joined transcript per `runStt`: non-blank chunks joined with `" "`, trimmed. Blank transcript → `Outcome.NoSpeech`, nothing stored; STT/decoder failure → `Outcome.Failed`; missing provider → no work. No LLM pass, no `forceRawMode`, no polished text/summary. App-scoped: survives rotation/Back, not process death (no FGS in v1).
- **Write ownership (N1):** outcome delivered on the main dispatcher once; a visible Workbench listener (`onResult` registered in `onResume`, cleared in `onPause` only if still its own) claims it (`true`) and does `commitEdits()`/`materialiseCompose()`, `store.appendVerified(raw)` (the #341 write-failure toast is the store listener), `reload(Selection.Stored(created.id))`, silent clipboard `deliver(text, notify = false)`, end toast; a null/non-claiming listener leaves the append to the coordinator (`appendVerified`, background) so the dictation sits at the top of the ring next time. A shown stored page is never edited.
- **In-flight state (F7):** the #302 idiom on ＋ — alpha `0.4` (`POLISHING_ALPHA`) + endless 360° `ObjectAnimator` (`NEW_ROTATION_MS = 1000`) while `isRunning()`, reset on every exit path (animator cancelled in `onDestroy`); start toast on accepted pick, end/failure/no-speech toasts; no status line.
- **Strings:** `workbench_new_tooltip`, `workbench_audio_busy`, `workbench_audio_no_provider`, `workbench_audio_started`, `workbench_audio_done`, `workbench_audio_no_speech`, `workbench_audio_failed`, `workbench_audio_unavailable` — all toasts in `ToastTextPolicyTest.toastStrings` (≤ 70 chars, no newline).
- **Tests:** `:core` `FileAudioChunkPolicyTest` (15), `WavReaderTest` +3 header-only cases, `PcmMixdownTest` 4; `:app` `PickedAudioSourceTest` 5, `WavPcmAudioSourceTest` 4, `FileTranscriptionCoordinatorTest` 10 (success/join, multi-chunk one-at-a-time + deletion, blank → no store, no provider, STT failure, decoder failure, second start/gate, orphan sweep, write ownership both ways), `ChunkYieldGateTest` 4, `WorkbenchActivityTest` +10 (picker intent, cancel, active dictation guard, no-provider guard, re-check in `onActivityResult`, reload/appendVerified path, compose materialisation, blank result, tooltip + tap, tap works during job + second long-press refused + in-flight alpha). `ToastTextPolicyTest` extended.
- **Verification:** targeted runs green; full forced suite/lint green (see the closing verification commit); `assembleRelease` warning-free; `stageHelpAssets`/docs/mockup gates green; `git grep readBytes()/readText()` on the file-audio path clean. No version bump/release.
- **Open:** owner device check (plan §8 checklist: real picker, real codec formats m4a/ogg/mp3/wav, chunks on a long file, flat memory on the A03, rotation/Back, tap/long-press guards, no-speech file, missing provider).

## #341 — A failed dictation save becomes visible: store listener, per-visit toast, IME salvage read-back (2026-12-28, CLOSED)

- **Store (`DictationStore`):** new last constructor parameter with a default, `onWriteFailed: (Dictation) -> Unit = {}` (all existing call sites unchanged; the app-wide store in `PolishedRecognitionApp` and the Settings store stay on the no-op — background recovery stays silent, #226). `write()`'s `catch` block keeps `Log.w(TAG, "write failed for ${dictation.id}", e)` and `temp.delete()`, then invokes the listener once; guarded by its own `try/catch (Throwable)` so a broken listener cannot abort `append()`/`update()`. The successful rename fallback (`target.writeText` + `temp.delete()`) does not report. The listener runs under the `@Synchronized` lock — lightweight, never calls back into the store. New `@Synchronized appendVerified(raw): Dictation?` = `append(raw)` plus the `RecoveryCoordinator` read-back (`loadAll().any { it.id == created.id }`); returns `null` when the write did not land; `append()`/`update()` return semantics unchanged (Q3); `update()` with no existing `current` writes nothing and reports nothing.
- **String:** `dictation_save_failed` = "Could not save the dictation" (28 chars, no placeholder, no cause), listed in `ToastTextPolicyTest.toastStrings` and the no-cause list.
- **Workbench (`WorkbenchActivity`):** the single store construction in `onCreate` passes `onWriteFailed = { notifySaveFailed() }`. `notifySaveFailed()` hops to the main thread (`runOnUiThread`) and defers the toast to the next main-loop turn (`Handler(Looper.getMainLooper()).post`), so the clipboard acknowledgement of `deliver(notify = true)` (polish/copy → `Toasts.short` → `cancelMessage()`) cannot cancel it and the failure ends as the message the user reads; no-op when `isDestroyed`/`isFinishing`; no format arguments. Instance flag `saveFailedNoticeShown` throttles to one toast per Workbench visit (owner Q1) — a new Activity instance shows it again; `Toasts.show`, not `short`. Manual restore arms `@Volatile suppressSaveFailedNotice` around the `RecoveryRestore.restore` call and clears it after the path's own toast, so `recovery_store_failed` stays the latest toast; `restoreTarget`'s own read-back stays unchanged.
- **IME salvage (`PolishedVoiceInputIME`, `SAVE_TEXT_AND_CANCEL`, owner Q2):** flat rule — `SAVE_TEXT_AND_CANCEL` implies keep ON (`ImeLeftoverPolicy` returns `CANCEL_ONLY` for `!keepInWorkbench` before the `when`), so there is no keep-off variant. The branch calls `dictationStore.appendVerified(salvage)`; `created == null` shows `dictation_save_failed` INSTEAD of `ime_leftover_saved` (never both), otherwise `ime_leftover_saved` unchanged; `controller.cancel()` (the #113 clipboard salvage) unchanged. `RELEASE_TO_RECOVERY` untouched — it does not call `append`; a write failure there ends as a failed recovery in `RecoveryCoordinator` (`Single.Failed(…, "could not store the transcript")`), not as `NotStored` (which only the MANUAL restore path delivers).
- **Q3 consequences recorded, not fixed:** failed `append` (new dictation) loses the text immediately — `materialiseCompose` and `onTranscriptArrived` NEW clear the compose state and reload to an empty slot; the toast is the visible trace and the new-dictation transcript also goes to the clipboard (`deliver(text, notify = false)`). Failed `update` (raw edit, promote, clear) leaves the fields/page cache ahead of the stored pages (`commitEdits`, `persistRawDraft`, `promotePolished`, `clearPolishedText`) — divergence visible on restart. Failed polish (`applyPolish`) reloads the page from disk without the polish (`reload(Selection.Stored(id))`) and still delivers the result to the clipboard; the failure toast is the message the user ends on.
- **Tests:** `DictationStoreTest` +5 (54: listener once + `loadAll()` empty, no listener does not throw, throwing listener safe, `appendVerified` returns the dictation on a landed write / `null` on a failed write while the listener still fires; deterministic failure via a regular file where the dictations directory belongs); `WorkbenchActivityTest` +5 (104: debounced edit failure shows the toast once per visit and a second failed save stays silent, a new visit shows again, failed polish ends on "Could not save the dictation" with the page reloaded without the polish and the clipboard still holding the result, failed copy ends on the toast, failed manual restore keeps "Could not store the transcript"; `setWritable(false)` blocking restored in `finally` and `@After`); `ToastTextPolicyTest` (7: `dictation_save_failed` in `toastStrings` + no-cause list, source pins for the Workbench call site without arguments and the IME `appendVerified(salvage)`/`R.string.dictation_save_failed`/no `dictationStore.append(salvage)`). No IME-level behavioural test for the salvage branch (`ImePauseEntryTest`: real STT endpoint, no transcriber seam).
- **Verification:** target classes, full suite + lint forced green (lint "No issues found."), `assembleRelease` warning-free, four docs gates, pre-push green; no version bump/release; the `docs/FEATURES.md` sentence follows at issue close.

## #339 — Damaged dictations become visible: page in the ring, restore, one-time toast (2026-12-27, implemented; REOPENED on 2026-12-27 — reporter-verdict pending, awaiting @pmchloekingscxh)

- **Store (`DictationStore`):** ONE private scan behind `loadAll()` and the new `loadDamaged(): List<DamagedDictation>`; `DamagedDictation(fileName, changedAtMs, reason)` with `reason` = `UNPARSEABLE | EMPTY_FILE | BLANK_ID | TEMP_UNRECOVERABLE | TEMP_RESTORABLE` (`restorable` only for `TEMP_RESTORABLE`), `changedAtMs` = `lastModified` (fallback `yyyyMMdd-HHmm` prefix of the name, otherwise `null`). Valid JSON with empty `raw` is NO damage (app-owned state, stays invisible). `discardDamaged(fileName)` deletes exactly one direct `.json`/`.json.tmp` file (name check, no path traversal); `restoreTemp(fileName)` renames a parseable temp remnant to `<id>.json` (id from the JSON, `SAFE_ID` pattern, no `..`, target must not exist). `loadAll()` unchanged; `pruneToSize()`/`clear()` do not touch damaged files (`clear()` still deletes only `*.json`).
- **Ring (`WorkbenchPage`):** `WorkbenchPage.Damaged(entry)` (no text, read-only, not focusable), `WorkbenchPages.merge(dictations, leftovers, damaged = emptyList())` (default keeps all existing calls stable), `changedAt`/`idOf` (file name) handle them; `storedCount` still counts only `Stored`.
- **Actions (`WorkbenchActions`):** new parameter `onDamaged` — all text actions and the language are off on a damaged page, navigation/new as before.
- **Workbench (`WorkbenchActivity`):** `mergedPages()` loads `store.loadDamaged()` on every merge (`reload`/`refreshPages`/`syncPositions`/`materialiseCompose`); `Selection.Damaged(fileName)` + `currentDamaged` (in `savedInstanceState`), `pageVisitKey`, `render`, `applyRawSection`/`applyPolishedSection`, `openFromPreview`, `onRecordingStarted` treat Damaged like Leftover (no text, no focus, no placeholder, `DictationTarget.NEW`). When-line: `damagedDetail(entry)` (reason string per `DamageReason`); hint: `workbench_damaged_hint` or `workbench_damaged_restore_hint`; the shared action row `workbench_leftover_actions` shows Dismiss (with confirmation dialog `workbench_damaged_dismiss_title`/`_message` → `store.discardDamaged`) and for `restorable` the new button `workbench_restore_temp` (→ `store.restoreTemp`, then `Selection.Stored(id)`; refusal → toast `workbench_restore_temp_failed`, page stays). Success toast `workbench_restored_temp`. Layout/policy: fifth allowed row button, `AppButtonPolicyTest`/`WorkbenchLayoutPolicyTest` updated.
- **One-time toast (F1):** `notifyDamagedOnce()` in `onResume` after `reload()` — `plurals workbench_damaged_notice` („1 dictation could not be loaded“ / „%1$d dictations could not be loaded“), `Toasts.show`, once per process (`WorkbenchActivity.damagedNoticeShown`, `internal`, test reset in `@Before`), appears only when `loadDamaged().isNotEmpty()`. Entered in `ToastTextPolicyTest.toastPlurals`.
- **Follow-up ticket (F4):** **#341** "Make failed saving of a dictation visible" created (body back-reference to #339, no sub-issue link); `write()` errors remained `Log.w` in #339 — implemented in the #341 section above.
- **Tests:** `DictationStoreTest` 49 (+damage/restore/FIFO cases), `WorkbenchPageTest` +4, `WorkbenchActionsTest` +1, `WorkbenchActivityTest` +8 (99; page read-only, dismiss dialog, restore, toast once per process, singular/plural, empty-raw case, rotation, delivery to Damaged), `ToastTextPolicyTest` (`workbench_damaged_notice`, `workbench_restored_temp`, `workbench_restore_temp_failed`), `AppButtonPolicyTest`, `WorkbenchLayoutPolicyTest`.
- **Verification:** target classes, full suite + lint forced green (lint "No issues found."), `assembleRelease` warning-free, four docs gates, pre-push green; no version bump/release; the `docs/FEATURES.md` sentence follows on closure.
- **Owner verdict/closing (2026-12-27) — superseded by the reopen:** instruction „pls close ticket" — accepted; the `docs/FEATURES.md` sentence added, `owner-verdict`/`ready to ride on` labels removed, issue CLOSED (closing), pipeline state archived. Because the issue was reported externally and @pmchloekingscxh never confirmed the fix, #342 reopened it on 2026-12-27, set `reporter-verdict` instead of `owner-verdict` and posted an English reporter checklist comment addressed to @pmchloekingscxh; the label is removed when the reporter confirms/closes.

## #333 — Placeholders, one line role, system toasts in the Workbench (2026-12-24, implemented — accepted by the owner on 2026-12-24 and CLOSED)

- **Placeholders:** `workbench_none_yet` replaced by `workbench_placeholder_raw` („Enter Text here.") and `workbench_placeholder_polished` („No polished text available"); view ids `workbench_none_yet_raw`/`workbench_none_yet_polished` stay, tap/long-press listeners unchanged, open raw hint remains "Raw". Documentation/mockup (`docs/help.html`, `docs/design/ui/workbench.html`, `.sketch`) and tests updated.
- **Lines & borders:** `res/color/line.xml` (30 % `colorForeground`) for `workbench_field_divider`, `raw_bar_top_line`/`raw_bar_row_line`/`raw_bar_bottom_line`, `AppButton` and help pill (the latter stays a pill); `raw_bar_language` loses the platform underline (`@null`). Full screenshot run `scripts/screenshots.sh --serial emulator-5556 --out docs/img` (32 PNGs/16 states + `manifest.json`, 8 dark `phoneScreenshots/` byte-identical; visual check: placeholders/lines visible, no toast in required states).
- **Toasts:** all Workbench and IME messages are Android system toasts (own toast bar deleted, superseded by #333); `WorkbenchActivityTest` switched to `ShadowToast`. Screenshot driver: conservative toast waits + `wait_toast_gone()`/`assert_no_toast()` gate with emulator self-probe.
- **Review fix B1/B2 (`9bd2a4c`):** the manual recovery error toast now shows only the short label `recovery_failed` („Re-run failed"), `failure.message` goes only into `Log.w` (the cause remains on the leftover page in `recovery_failed_reason`); `WorkbenchActivityTest` checks the short label and the absence of the cause; `ToastTextPolicyTest` pins the call site; N3 placeholder comments cleaned up.
- **Owner verdict/closing (2026-12-24):** „Everything turned out really beautiful. Please close the ticket." — accepted; 7T `f6de166c` installed via SSH/termux-open with APK `/sdcard/Download/polished-333.apk` (build `9bd2a4c`) and checked, Pixel 10a `68251JEA307489` + A03 `R7SRB06XF5K` carried `9bd2a4c` via `installRelease`; `owner-verdict` label removed, issue CLOSED (closing), pipeline state archived (orchestrator after this docs push). **Pipeline:** plan explicitly approved by the owner (plan comment `8034970367`); plan review 2/5 approved (R1 3 blocking fixed, 4 non-blocking); code review 2/5 approved (R1 B1/B2 fixed in `9bd2a4c`, B3 orchestrator: `owner-verdict` label + tester checklist comment `8037684706`; R2 6 non-blocking); post-flight forced filtered aggregate verification green (33 tasks executed, BUILD SUCCESSFUL), working tree clean, `origin/main == HEAD == 9bd2a4c`; no version bump/release.


Moved out of `STATE.md` in #206; sections are verbatim, newest first. The current status line, focus and pending items stay in `STATE.md`.

## #314 — Colours from the system: dividers, share placeholder, palette deleted (2026-12-21, implemented — accepted on device and CLOSED)

- `SettingsDivider` + `workbench_field_divider` + `raw_bar_top_line`/`raw_bar_row_line`/`raw_bar_bottom_line` switch from `@color/text_secondary`/`@color/recording_divider` to `?android:attr/colorForeground` with `android:alpha="0.3"` (Q1 fallback; heights/margins unchanged). `WorkbenchThemeTest` pins mask (`?android:attr/colorBackground`), roles and 0.3 alpha.
- `ic_share_target_placeholder` is `#FF000000`; `bar_share_direct` carries `android:tint="?android:attr/textColorPrimary"` (first frame), `SharePair.showTarget` resets the theme tint for the placeholder and `null` for a real logo; `WorkbenchShareTest` adjusted. `surface`/`surface_card`/`card_outline` deleted from both palettes; `WorkbenchLayoutPolicyTest`/`WorkbenchThemeTest` pulled onto the new roles.
- Docs: `CONVENTIONS.md`, `decisions/foundations.md`, `docs/design/ui/` (mockup roles).
- **Owner verdict (2026-12-21, OnePlus 7T `f6de166c` + Samsung A03 `R7SRB06XF5K`, light + dark): accepted** — dividers with 0.3 alpha, share placeholder tint, deleted palette and the output-control preset row with 8dp `layout_marginStart` fit. Final report 7919907126, issue closed with this commit.

## #308 — Language dropdown width: real row measurement + safety margin (2026-12-20, implemented; accepted on 7T — owner verdict "perfect", closure with this commit)

- **What:** new `ui/LanguageDropdownLayout` (shared with the IME): measures the `language_name` label in the real row layout (`item_language_dropdown.xml` or `ime_spinner_dropdown_item.xml`) with `UNSPECIFIED` (real font/padding) + 2-dp safety margin, `backgroundHorizontalPaddingPx(field)` (popup background), `dropDownWidthPx(field, options, measureOption)` = `LanguageDropdownWidthPolicy` with seam; constants `SCREEN_MARGIN_DP=16`, `SAFETY_MARGIN_DP=2`, `MIN_WIDTH_DP=56` move here. `WorkbenchActivity`: `languageMeasureProbe` (paint probe `measureText.toInt()+1`), `dropdownBackgroundPaddingPx` and the two padding/margin constants deleted; seam `measureLanguageOptionWidth` defaults to `LanguageDropdownLayout.measureItemWidthPx(this, text)`; `showLanguageDropDown` delegates to `dropDownWidthPx`. Policy unchanged in formula, KDoc pulled to "measured row width incl. own padding + margin, policy adds only popup background padding". `item_language_dropdown.xml` unchanged.
- **Cause (proven on A03):** installed 1.7.1, 720 px / density 320: popup frame 332 px; "LLM, keep language" renders 243..521 = 278 px, 27 px margin left/right → text + 24-dp row padding + popup background = exactly the popup width, **zero reserve**. #303 therefore measured quite accurately; every other system font/rounding tips into wrapping.
- **Tests:** `LanguageDropdownLayoutTest` new (row measurement = direct label measurement + margin for both row layouts; `dropDownWidthPx` = policy with injected seam), `LanguageDropdownWidthPolicyTest` (+ regression "longest non-monospace entry wins + background padding"), `WorkbenchActivityTest` (expectation with background padding instead of row padding, seam semantics).
- **Docs:** `CONVENTIONS.md` (dropdown width #303/#308), `ARCHITECTURE.md`, `pitfalls/ime-field.md` (zero reserve/real row measurement), `decisions/workbench.md` (#308), router, log.
- **Owner verdict (2026-12-20, OnePlus 7T after `install -r`): "perfect".** Workbench and IME dropdown as wide as the longest entry, no wrapping of "LLM, keep language".

## #306 — IME Workbench icon: tool silhouette replaces the table (2026-12-19, implemented — accepted on device and CLOSED 2026-12-19)

- **Icon:** the SVG supplied by the owner (`tools-svgrepo.svg`, viewBox 359.211) was normalised to 24 dp / 24 viewport and now lives at the project location `docs/design/ime-workbench-icon/variant-tools.svg`; the matching drawable `docs/design/ime-workbench-icon/ic_workbench-variant-tools.xml` next to it is the same path in a `<vector>` (one fill colour `#FF000000`, no own tint). The active `app/src/main/res/drawable/ic_workbench.xml` is switched to this variant and still carries `android:tint="@color/recording_icon_tint"`.
- **Docs:** `docs/design/ime-workbench-icon/README.md` (active variant, table row, switching command), `docs/ai/CONVENTIONS.md`, `decisions/workbench.md` (superseded note on #295), `docs/design/ui/ime.html` (tool silhouette) updated.
- **Verification:** `./gradlew test lintDebug assembleRelease` green (BUILD SUCCESSFUL), `check-docs.py` and `check-ui-mockup.py` 0 errors.
- **Owner verdict (2026-12-19): passed.** Issue CLOSED; `docs/FEATURES.md` extended by the user-visible sentence.

## #305 — Summary survives edits; re-polish regenerates it in the same LLM request (2026-12-19, implemented — owner device check pending)

- **A — Summary survives edits:** `DictationStore.updateRaw`/`updatePolished` leave `summary` + `summaryLanguage` alone (only `polished` drops); `replaceRawWithPolished`/`clearPolishedKeepingSummary` keep them; only `applyPolish` replaces/deletes them (KDoc in `DictationStore`/`Dictation` updated, N5 field KDoc). `WorkbenchActivity.storedSummaryFor` deleted; `commitEdits` B1 comment and `persistRawDraft` comment rewritten to the new rule (`summary` preservation in the page cache swap); `summaryOf` KDoc and `chooseLanguage` comment adjusted.
- **B — One combined request:** `TranscriptionPipeline.PolishResult(text, summary?)`, `polishWithSummary(rawText, targetLanguage)` with one-time gates (`isOnline`/`canReach`), system content = polish prompt + summary prompt + `COMBINED_OUTPUT_CONTRACT` (code constant, F3), user carrier = raw text, `reasoningEffort` sent along, `llm-prompt` logged; `executeChat` helper for `polish`/`summarize`/combined/fallback. Parser: balanced `{...}` candidates (string/escape-aware), unescaped CR/LF/TAB normalisation in string literals, strict `Gson` adapter (not lenient) on `CombinedPolishDto(text?, summary?)`; missing `text` = parse error, blank `text`+blank summary = `PolishResult("", null)` (N3); empty/blank/null summary ⇒ `null`. Fallback: exactly once via `polish` + `summarize` on unparseable 2xx response (incl. empty body); HTTP/provider/gate errors ⇒ `Result.failure` without fallback (F5); plain polish error ⇒ failure; plain polish ok + summary error ⇒ `PolishResult(text, null)` (F1). Empty summary prompt = one plain polish request, no contract. `finishTranscription` unchanged. `PromptStore` KDoc updated.
- **Workbench:** `polishRunner` seam returns `Result<TranscriptionPipeline.PolishResult>` (only seam; `summaryRunner` deleted), `polish()` calls exactly one runner run per ✦, on success one `store.applyPolish(id, text, summary, polishLanguage)` + `reload` + `deliver`, on error nothing written + toast. F2: a result without summary deletes the old headline.
- **Tests:** `DictationStoreTest` (raw edit/replaced slot keep summary+language, promote→raw edit keeps summary, applyPolish/clear still pinned); `WorkbenchActivityTest` (all 14 `polishRunner` places on `PolishResult`, 11 `summaryRunner` assignments removed; raw edit leaves summary in store/stamp, second ✦ asks again, error keeps old polish+summary, F2 deletes previous headline, language switch); `WorkbenchShareTest` (regression polish → promote → raw edit → share sends `EXTRA_SUBJECT`, copy/share N3 sends the preserved summary); `TranscriptionPipelineTest` (+14 tests: combined happy path/order/contract language binding, plain/fence/prose/multiple candidates/unescaped newlines, missing/blank/null summary, N3 blank, malformed/missing-text/empty-body fallback, fallback error cases F1, empty summary prompt, gates once/refusals, HTTP error without fallback, request count 1/3/2).
- **Docs:** `CONVENTIONS.md`, `DOMAIN.md`, `ARCHITECTURE.md`, `decisions/workbench.md` (#305 entry + superseded notes #302 Q6/#271), `docs/help.html`, `DECISIONS.md`, `HANDOFF.md`, `STATE.md`, `log.md`, index counters (+1). `docs/FEATURES.md` deliberately not (only on issue closure). `docs/design/ui/*`, README, `assets/prompts.json`, config transfer schema unchanged.
- **Verification:** forced target classes; full suite `./gradlew test --rerun-tasks`; `lintDebug`; `assembleRelease` warning-free; `check-docs.py`, `check_docs_test.py`, `check-ui-mockup.py`, `check_ui_mockup_test.py` green; pre-push green. No version bump/release/screenshot run.
- **Open:** owner device check (`owner-verdict`): long dictation → ✦ (summary appears) → promote → light raw edit → share ⇒ target app receives `EXTRA_SUBJECT` with the preserved summary; second ✦ ⇒ fresh summary in exactly one chat request; empty summary prompt ⇒ no subject; network/LLM log shows exactly one chat request per ✦ (happy path).

## #303 — Workbench refinements: portrait two-row, dropdown width, preview tap without keyboard, chevron-only, preview scrollbar (2026-12-19, implemented — accepted and CLOSED 2026-12-19; remaining regression → #305)

- **UI:** `workbench_bar_raw.xml` has between `raw_bar_polish` and `raw_bar_wrap` the new full-width line `raw_bar_row_line` (`match_parent`, 1 dp as candidate, `@color/recording_divider`, no margins, default `gone`); `RawBar.setPortrait` switches it `VISIBLE` in portrait (`WorkbenchActivity.onCreate` from `resources.configuration.orientation`), in landscape it stays `GONE`. `FlexRowPolicy.rows` breaks on the full-width child (own row), portrait: row 1 toggle · language · promote · polish, row 2 wrap · copy · share pick · share direct. `workbench_field_toggle.xml`: `field_toggle_icon`/`ic_field_raw` deleted, only `field_toggle_chevron` 32 dp × 32 dp `fitCenter`; `FieldToggle.setIcon`/`icon` deleted, `RawBar` sets no icon anymore.
- **Language:** `LanguageDropdownWidthPolicy.maxOptionWidthPx(textWidthsPx, horizontalPaddingPx, minWidthPx, maxScreenWidthPx)` new (pure); `LanguageDropdownAdapter.items()` new (current shown list); `WorkbenchActivity.showLanguageDropDown` measures via the seam `measureLanguageOptionWidth` (default: 16-sp TextView paint), adds 24 dp row padding + `dropDownBackground` padding (N1), `minWidth`, cap screen width − 16 dp, sets `setDropDownWidth` before `showDropDown()`. Collapsed unchanged (`wrap_content`, `minWidth 56dp`, `refreshLanguageWidth`).
- **Preview tap:** `openFromPreview(isRaw = true)` still sets `rawField.requestFocus()`, no longer calls `requestKeyboard(rawField)`; leftover unchanged; `revealSoftKeyboard`/`requestKeyboard` stay.
- **Scrollbar:** `applyPreviewScrollbars()` (start of `applyPreviewHeights`): `rawPreviewScroll.isVerticalScrollBarEnabled = bothCollapsed`, `polishedPreviewScroll.isVerticalScrollBarEnabled = bothCollapsed` (no overflow distinction); XML `scrollbars="vertical"`/`fadeScrollbars="false"` unchanged.
- **Tests:** `WorkbenchBarArrangementTest` (order with `raw_bar_row_line`, portrait row break, landscape `GONE`), `WorkbenchLayoutPolicyTest` (line/toggle/id pins, `scaleType=fitCenter`, `field_toggle_icon`/`ic_field_raw` gone), `FlexRowPolicyTest` (full-width child), `LanguageDropdownWidthPolicyTest` new, `LanguageDropdownAdapterTest` (`items()`), `WorkbenchActivityTest` (dropdown width with seam + custom rebuild, tint/name/chevron), `WorkbenchPreviewTapTest` (requests empty), `FieldIconsTest` (`ic_field_raw` test gone), `WorkbenchRawContractTest` (scrollbar state change), `WorkbenchWrapSpinnerTest` (id order).
- **Docs:** `docs/help.html`, `docs/design/ui/workbench.html` (`▾`, `raw_bar_row_line`), `docs/design/ui/README.md`, CONVENTIONS/ARCHITECTURE/decisions/state/DECISIONS/HANDOFF/STATE/log.
- **Verification:** forced target classes; full suite; `lintDebug`; `assembleRelease`; `check-docs.py`/`check_docs_test.py`/`check-ui-mockup.py`/`check_ui_mockup_test.py`. No version bump/release/screenshot run.
- **Open:** owner device check (one shared checklist on the #303 build incl. unchanged #302 items; line thickness == spinner underline, dropdown width, preview tap without keyboard, chevron size, scrollbar in the expanded case).

## #302 — Workbench refinements: ONE bar, theme ground, shared preview policy, promote icon, long-press-only, language-independent summary, copy/share, rotating star (2026-12-19, implemented — accepted and CLOSED 2026-12-19; remaining regression → #305)

- **UI:** `workbench_bar_raw.xml` is now a vertical `LinearLayout` root (mask `?android:attr/colorBackground`, padding 0) with two 2-dp `recording_divider` hairlines (`raw_bar_top_line`/`raw_bar_bottom_line`, full width, no margin) around the pill `raw_bar_one_pill` (`ui/FlexRow`, padding 8/4 dp); children in order `raw_bar_toggle` · `raw_bar_language` · `raw_bar_promote` · `raw_bar_polish` · `raw_bar_wrap` · `raw_bar_copy` · `bar_share_pick` · `bar_share_direct`. `activity_workbench.xml`: root without background, `workbench_bottom_spacer` and `polished_bar_bottom` deleted, `workbench_polished`/`workbench_polished_preview` `longClickable=true`; `workbench_bar_polished.xml` + `ui/PolishedBar.kt` deleted; `DuplicateIncludedIds` suppression/namespace removed. `ic_promote.xml` new (24 dp, U+21EF silhouette, `#FF000000`, tint `?android:attr/textColorPrimary` at the usage site).
- **Language:** `raw_bar_language` without `android:hint`/`textColorHint`, `contentDescription="@string/workbench_language"`, `minWidth 56dp` stays; `RawBar.refreshLanguageWidth()` (requestLayout/invalidate) after every `setText` in `seedLanguageSpinner`/`chooseLanguage`.
- **Kotlin:** `WorkbenchActions.Actions` = `polish`, `promote`, `clearPolished`, `copy`, `share` (`hasRaw || hasPolished`), `prev`, `next`, `new`, `language`; `deleteDictation`/`raw_bar_trash`/`deleteDictation()`/`showDeleteDictationHint()`/`emptyPolished()` removed. `applyStickyBars` sticks `raw_top` across the whole page (`raw_bar_top` up to bottom edge `workbench_content`, `heldBars = 1`); `StickyBars.bottomTranslation` deleted. `applyPreviewHeights` switched to `WorkbenchPreviewPolicy` #302: `capPx` (seven-line lower bound, never 0), `bothCollapsedCaps` (equal/simultaneous up to natural text height, remainder to the other field), `polishedCollapsedWithRawExpandedCap` (remainder to window bottom edge), `rawCollapsedWithPolishedExpandedCap` (N10: `H − paddingBottom − rawTop − dividerBlock − heightPolishedField`, fixed point), PAGE coordinates, `setPreviewCap` idempotent; `MIN_PREVIEW_LINES`/`availableHeightPx`/`bottomPreviewCapPx`/`minPreviewPx` deleted. Long press on `workbench_polished` and all three preview views (`preview_scroll`, `preview`, `none_yet_polished`) → `clearPolishedText()` with `DictationStore.clearPolishedKeepingSummary(id)` (summary + language stay), compose slot only in-memory, `isLongClickable` follows `actions.clearPolished`, tooltip string `workbench_clear_polished`; `DictationStore.clearPolished`/`delete` + tests removed. `summaryOf` without language filter; `storedSummaryFor` keeps reuse for same language + unchanged raw; `chooseLanguage` hides nothing. Copy/share: `preferredText()` (polished if not empty, otherwise raw), `copyText`/`sharePreferred`/`sharePreferredDirect` call `commitEdits()` first (N3), copy without subject, share with `summaryOfShownPage()`; wrap exactly once. `RawBar.setPolishing` rotates the ✦ via `ObjectAnimator` (360°, linear, 1 s, INFINITE) in addition to the 0.4-alpha dim, idempotent, stop/reset 0° on end/error/cancel/destroy (`rotating` as test seam, `isPolishRotationRunning()`).
- **Tests:** `WorkbenchPreviewPolicyTest` new (equal/unequal/small window/short/expanded/fixed point/never 0); `WorkbenchActionsTest`, `WorkbenchLayoutPolicyTest` (one bar, lines, background, new child list, deleted files), `WorkbenchBarArrangementTest`, `WorkbenchStickyBarsTest`, `WorkbenchRawContractTest` (new caps incl. N10), `WorkbenchTrashTest` (long press polished text/scroller, summary stays, no trash, compose, running take, auto-eviction), `WorkbenchWrapSpinnerTest`, `WorkbenchShareTest` (one text decision, copy polished-else-raw, subject, N3, long-press clear, summary language), `WorkbenchActivityTest` (promote/copy in upper bar, long press, rotation, summary stays on language switch), `FieldIconsTest` (ic_promote 24 dp), `DictationStoreTest` (clearPolishedKeepingSummary, delete tests gone), `SurfacePaletteContrastTest` (mask opaque = colorBackground = windowBackground in light/night, static pins), `DeleteIconTintPolicyTest` only comment adjusted.
- **Docs:** `docs/design/ui/workbench.html` hand-updated to one bar/lines/theme ground without dead ids (N1 exception: sketch pair, gallery text, README `id`/`class` rule for the one-off share pair stay old until the first `public-docs` run); `docs/design/ui/README.md` colour table/CSS↔Android; `.opencode/skills/public-docs/SKILL.md` without `workbench_bar_polished.xml`/`PolishedBar`; `docs/help.html` Workbench section; `docs/FEATURES.md`; CONVENTIONS/ARCHITECTURE/DOMAIN/DECISIONS/decisions/state/HANDOFF/log; superseded notes #279, #271 language binding, #295/#296 bars, #266, #270, #291 Q7; `STATE.md` pending "Palette rollout" marked obsolete.
- **Verification:** forced target classes; full suite `./gradlew test`; `lintDebug` "No issues found."; `assembleRelease` warning-free; `check-docs.py`, `check_docs_test.py`, `check-ui-mockup.py`, `check_ui_mockup_test.py`, `stageHelpAssets` green. No version bump, no release, no screenshot run.
- **Open:** owner device check (bar/lines/background/preview growth/spinner/promote icon/long press/no trash/rotating star/summary/copy/share behaviour; N12: check 2-dp lines thicker than the OEM spinner underline, N8: pair cohesion `bar_share_pick`/`bar_share_direct` on row 1/2 on the device), then close the issue.

## #296 — Workbench fine-tuning: flat share pair, no bar strokes, spinner after ✦, line wrap at the delivery boundary (2026-12-17, implemented — accepted, closed)

> **Parts superseded by #302 (2026-12-19): one upper bar, Polished bar/`PolishedBar` deleted, share pair once, copy/share polished-else-raw; line-wrap boundary and 24-dp logo box remain.**

- **UI:** `workbench_bar_raw.xml` order toggle · language · trash · copy · polish · `raw_bar_wrap` · share-pick · share-direct (spinner from position 2 to 5), `bar_share_direct` without `android:padding`; `workbench_bar_polished.xml` five flat 48-dp children (`bar_share_pick`/`bar_share_direct` instead of module include); `workbench_bar_share.xml`, `ui/DividedRow.kt`, `ui/RowDividerPainter.kt` deleted; `FlexRow` without `dispatchDraw`/`measuredRows`; `SharePair.ICON_DP = 24` with 24-dp `DrawableWrapper` (`BoundedIcon`, intrinsic-less logo is not blown up to 48 dp); `workbench_field_divider` unchanged.
- **Line wrap:** `TranscriptionPipeline.transcribe`/`finishTranscription` without `callerPackage` and unwrapped (raw + LLM + `polish()`); `VoiceSessionController.sessionCallerPackage` (reset in `beginRecording`, set in `stopAndTranscribe`), `wrapForDelivery` before `recordSessionOutcome`: foreign/null → `settings.wrapWidthFor(pkg)`, own package unchanged (Q2); `session.json.finalText`, `pendingResult`, held delivery carry the wrapped text. `WorkbenchActivity.deliver` and the four share paths wrap globally exactly once (`sharePayload`); fields/`DictationStore` remain byte-identical unwrapped; polished copy/share is new behaviour. Recovery/leftover unwrapped, no migration.
- **Tests:** `WorkbenchBarArrangementTest`, `WorkbenchLayoutPolicyTest` (no module/stroke pins, new order/padding-free), `WorkbenchWrapSpinnerTest` (position), `WorkbenchShareTest` (24-dp box via `DrawableWrapper`, copy/share raw+polished wrapped exactly once, fallback without double wrap, subject unchanged, fields/store unwrapped), `TranscriptionPipelineTest` (unwrapped), `VoiceSessionControllerTest` (foreign global/override, null global, own package unwrapped, `session.json.finalText`, stashed/redelivered, `beginRecording` reset), `VoiceSessionControllerSecondaryTest` (RecognitionService path), `ImeHeldDeliveryTest` (no second wrap), `SurfacePaletteContrastTest` (file list without module); `RecoveryCoordinatorTest` stubs on 2 arguments.
- **Docs:** `docs/design/ui/*` (spinner position, no `border-left`/RowDividerPainter), `docs/help.html`, `FEATURES.md`, CONVENTIONS/ARCHITECTURE/DOMAIN, decisions/workbench + ime-field (amendments), DECISIONS, HANDOFF, log, STATE.
- **Verification:** target tests `:app:testDebugUnitTest --rerun-tasks` of all affected classes 0 errors; full suite `./gradlew test --rerun-tasks` 0 errors; `lintDebug` "No issues found."; `assembleRelease` warning-free; `check-ui-mockup.py` 0 errors (52 data-ids, 122 layout ids).
- **Owner verdict (2026-12-17): OK** — no vertical strokes, direct logo fits, spinner after ✦, Workbench fields unwrapped, **with wrap ≠ "off"** copy/share raw+polished wrapped exactly once, foreign IME apps wrapped (override), own Workbench/Settings text fields unwrapped (Q2); issue closed.

## #295 — Workbench design: one-pill raw, page colour, option A, icons, raw deletion, table icon (2026-12-17, implemented — accepted via #296, closed)

> **Parts superseded by #302 (2026-12-19): mask `?android:attr/colorBackground`, root without background, one bar with `raw_bar_promote`/`raw_bar_copy`, `raw_bar_trash`/`DictationStore.delete` deleted, hairlines instead of "single divider view"; `FlexRow`/icons (except `ic_promote`)/IME bar remain.**

- **Bars:** new `ui/FlexRow` + pure `ui/FlexRowPolicy` (`rows()`/`positions()`/`gaps()`, division/palindrome number tests in `FlexRowPolicyTest`), shared `ui/RowDividerPainter` (also used by `DividedRow`). `layout/workbench_bar_raw.xml` = outer `FrameLayout` (`@color/surface`, padding 8/4) with ONE pill `raw_bar_one_pill` (`FlexRow`, `flexWrap=true`) and flat 48-dp children: `raw_bar_toggle`, `raw_bar_language` (`wrap_content`, minWidth 56dp), `raw_bar_wrap` (48dp), `raw_bar_trash`, `raw_bar_copy`, `raw_bar_polish`, `bar_share_pick`, `bar_share_direct`. `layout/workbench_bar_polished.xml` = `FlexRow` (`flexWrap=false`), three fixed 48-dp squares + share module `workbench_bar_share.xml`. Deleted: `workbench_bar_raw_head.xml`, `workbench_bar_raw_actions.xml`, `WorkbenchBarPolicy.kt` + test, `accent_pill.xml`, `pill_accent`/`pill_content` in both palettes. `SharePair` takes the two buttons directly (no column code, no `onButtonsChanged`).
- **Colours:** both bars mask in `@color/surface` (Q1); icons/language field/wrap label on `?android:attr/textColorPrimary`; `ic_share_target_placeholder` untinted in `@color/text_primary_enabled`. `SurfacePaletteContrastTest` switched to theme text on `surface`/`surface_card` + wiring pins.
- **Icons:** `ic_copy` (two overlapping rounded outline rectangles), `ic_share` (round three-node), `ic_delete_outline` (outline trash can, 24dp/1.6, without own tint — all shared usage sites tinted: IME `recording_icon_tint`, Workbench bars and `item_manage_language.xml:delete_button` `?android:attr/textColorPrimary`, dropdown via code `label.textColors`; `DeleteIconTintPolicyTest`), `ic_polish` (24dp, ONE upright star; `rotation="180"` removed), paper plane in `ic_send` and `ic_share_target_placeholder`; `ic_workbench.xml` = table silhouette (`docs/design/ime-workbench-icon/table.svg` + `ic_workbench-variant-table.xml`, **superseded since #306 by the owner-supplied tool variant `variant-tools.svg` / `ic_workbench-variant-tools.xml`**), README/CONVENTIONS updated.
- **`raw_bar_trash`:** tap = toast `workbench_delete_dictation_hint` (nothing deleted); long press (consumed) deletes the whole dictation (`DictationStore.delete(id)` new, `WorkbenchActions.Actions.deleteDictation = hasRaw && !polishing`, `WorkbenchActivity.deleteDictation()`: compose slot only in-memory, stored `store.delete(id)` + `reload(Selection.Stored(id))` → compose fallback; take/controller untouched). Strings `workbench_delete_dictation` („Delete the whole dictation — touch and hold") and `…_hint`. New `WorkbenchTrashTest` (tap/long press/compose/enable/polishing/take/wording), `DictationStoreTest` +3, `WorkbenchActionsTest` extended.
- **Design/docs:** `workbench.css.sketch` (bars `background: theme-background`, `.bar-icon/.bar-field` `theme-text`, no green/border/radius), `workbench.html.sketch` (glyphs), `workbench.html` derived anew, `docs/design/ui/index.html` tile/legend, `docs/design/ui/ime.html` (Workbench button = table silhouette, flush = 🗑), `docs/design/ui/README.md`; `docs/help.html`, `FEATURES.md`, CONVENTIONS/ARCHITECTURE/decisions/pitfalls.
- **Verification:** target tests `:app:testDebugUnitTest --rerun-tasks` (FlexRowPolicy/WorkbenchBar*/WorkbenchLayoutPolicyTest/WorkbenchWrapSpinnerTest/SurfacePaletteContrastTest/WorkbenchActions*/DictationStoreTest/WorkbenchActivityTest/WorkbenchStickyBarsTest/WorkbenchTrashTest) = 209 tests / 0 errors; full suite `./gradlew test --rerun-tasks` = **1592 tests / 0 errors** (app 1213/12 skipped, core 324, analyzer 55); `lintDebug` = "No issues found."; `assembleRelease` = BUILD SUCCESSFUL, no `w:` warnings; `python3 scripts/check-ui-mockup.py` = 0 errors (52 data-ids, 123 layout ids), `check_ui_mockup_test.py` 6/6.
- **Status (2026-12-17):** covered by #296 on owner instruction, formal sub-issue link to #296 resolved, issue closed (`superseded by #296`); screenshots remain in #156.

## #291 — two bars, bold divider, icon check (2026-12-16, implemented — accepted, closed)

- **What:** the #288 seam bar `raw_bar_middle` is deleted — `layout/workbench_bar_middle.xml`,
  `ui/PolishedActions`, `ui/RawBar(extraColumns = …)`. Between the fields sits
  `workbench_field_divider` as a `View`: 4 dp tall, `match_parent`, 8 dp margin top/bottom,
  `@color/recording_divider` (owner Q1), visible in every state.
- **Kotlin:** `sharePairs` contains two pairs; `liftOverField` over `rawTop.view` and
  `polishedBottom.view`; `applyStickyBars` — raw area [top edge `raw_bar_top`, top edge
  divider], polished area [bottom edge divider (= pageTopOf(divider) + divider.height),
  bottom edge `polished_bar_bottom`]; `pinBars` takes both bars optionally, `heldBars = 1`
  per area; `StickyBars.topTranslation`/`bottomTranslation` now require `heldBars`
  explicitly (mandatory parameter, N5); `scrollRawToCaret` with `bottomOccupied = 0` (no
  raw bottom bar; polished bar rises at most to the divider bottom edge);
  language/wrap only on `rawTop`.
- **FieldToggle (Q5):** `belowField` deleted — `rotation(expanded)` is the 2-case rule
  (−90°/0°), `RawBar.setExpanded(expanded)`.
- **Tests:** `StickyBarsTest` passes `heldBars` explicitly and additionally pins the
  `topTranslation(heldBars = 1)` case (+ named two-bar arithmetic case, N10);
  `WorkbenchStickyBarsTest` rewritten to two bars + divider (incl. "lower bar
  never lies on the divider"); `WorkbenchActivityTest` duplicates of the seam bar deleted,
  runtime tests name/icon/tint reduced to `raw_bar_top` (B3), `every field carries both of
  its bars in every state` also checks divider visibility (N4);
  `WorkbenchLayoutPolicyTest` pins the divider `View` as the only exception (Q7) and the
  action ids of both bars; `SurfacePaletteContrastTest` without seam module; `FieldToggleTest`
  two cases.
- **Design:** `workbench.html.sketch` + `workbench.css.sketch` updated (`divider` vocabulary,
  seven raw ids as `id`, share pair remains `class`), `workbench.html` derived anew,
  `index.html` tile "2 bars + stroke", `docs/design/ui/README.md` (vocabulary `divider`,
  CSS↔Android row).
- **Verification:** `python3 scripts/check-ui-mockup.py` 0 errors; `./gradlew test
  --rerun-tasks` green; `lintDebug` clean; `assembleRelease` warning-free.
- **Owner check (accepted 2026-12-16, A032F + 7T):** two bars + divider; raw collapses via chevron;
  polished via tap; sticky upper/lower bar never cross the divider; caret visible;
  short page; narrow device; night mode; all icons.
- **Cleanup candidates (non-blocking, code review round 1 from 2026-12-16 — not in scope of #291):**
  `WorkbenchCaretPolicy.bottomEdgeOccupiedPx` has had no production caller since `bottomOccupied = 0`
  (remove function + 2 tests); outdated two-copies/mirror comments
  in `WorkbenchActivity.kt:937/:1033`, `RawBar.kt:48/:64`, `WorkbenchWrapSpinnerTest.kt:30`,
  `WorkbenchActivityTest.kt:158–163`; outdated test names in `WorkbenchActivityTest.kt:1732/:1941/:1960`,
  `WorkbenchLayoutPolicyTest.kt:394`, `WorkbenchStickyBarsTest.kt:26–30/:136`; no distinguishing
  test for `bottomOccupied = 0` (case "caret line after snap at the window edge" missing).

## #288 — three bars, shared joint, polished collapses via tap (2026-12-13, implemented — device check pending)

> **Superseded by #291 (2026-12-16): the joint bar is removed; two bars plus bold divider.**

- **What:** the page shows THREE bars instead of four. The fields share the bar at the
  joint (`raw_bar_middle`, `layout/workbench_bar_middle.xml`): raw header
  (access · language · wrap) + raw actions (✦ · copy · share PAIR) **plus** the two
  polished actions ✕/⇧ (`middle_bar_trash`/`middle_bar_promote`, `ui/PolishedActions`).
  The raw pill is split into two row modules for this (`workbench_bar_raw_head.xml`,
  `workbench_bar_raw_actions.xml`), because the joint bar reuses both.
- **Interaction (owner Q1):** the polished bar carries no access button anymore;
  `ic_field_polished.xml` and `workbench_polished_toggle_desc` are deleted (Q6). The open
  `workbench_polished` toggles on tap (`togglePolishedFromField`), the preview remains
  the way in (#258). Raw collapses only UP (`workbench_raw` deliberately has no listener) and
  keeps `raw_bar_toggle` in the upper and in the joint bar.
- **Wrap:** `ui/RawBar(extraColumns = …)` counts ✕/⇧ in `fixedPx` (48·7 + 44 = 380) — at
  400 dp the joint bar wraps while the raw pill still fits in one row there
  (`WorkbenchBarArrangementTest` pins both).
- **Sticky:** `pinBars` takes an optional upper bar (`null` for polished), and
  `StickyBars.heldBars` tells the arithmetic how many bars an area holds (raw 2,
  polished 1) — the one-bar case is its own table test.
- **Containers gone (Q8 = M1, second commit):** `workbench_raw_section` and
  `workbench_polished_section` are deleted; `workbench_content` carries the flat
  order (bar · preview · field · joint bar · preview · field ·
  `workbench_bottom_spacer` · bar), the 8-dp gap sits on `raw_bar_top`, and the
  areas are derived from `pageTopOf`. The two section listeners are ONE listener
  on `workbench_content`; the `InefficientWeight`/`NestedWeights` suppressions fall.
- **Mockup check (#289):** `scripts/check-ui-mockup.py` checks the SET OF THE GALLERY
  (`<nav class="tiles">` in `docs/design/ui/index.html`) instead of `Path.glob('*.html')`; exit 2
  on a missing/empty gallery, one sketch line for files without gallery entry (the
  gallery itself excepted). The two owner sketches remain versioned and unchecked.
  Test case: `scripts/check_ui_mockup_test.py`, wired in pre-push.
- **Contrast (V8, side finding):** the two Workbench screens of `ContrastMatrix` were called
  "collapsed empty" and "raw preview", but clicked the access buttons and therefore measured the
  OPEN state. They now build the state their name says; the report lines change
  accordingly (app theme still at zero violations).
- **Verification:** `python3 scripts/check-ui-mockup.py` → 0 errors + two sketches;
  `./gradlew test lintDebug --rerun-tasks` green (numbers in the final report); `assembleRelease`
  green.
- **Owner check (open, list in issue):** one bar at the joint; polished closed via tap;
  raw closed via chevron; sticky top/middle/bottom; short page; narrow device.

## #279 — the lower preview's cap is the free space up to the pill (2026-12-12, CLOSED — owner verdict on device passed)

> **Superseded by #302 Q5 (2026-12-19): shared seven-line lower bound, even growth of both collapsed previews up to natural text height, remainder to window bottom edge; no pill as reference.**

- **What:** collapsed, every preview had the same fixed seven-line cap (#270).
  With two long texts the lower field was therefore either cut off behind the lower pill
  or left a dead strip up to the pill. New: the cap of the **lower (polished) preview** in the state "both collapsed" is the free space between
  its top edge and the bottom edge of the lower pill, floor **two lines**
  (`WorkbenchPreviewPolicy.bottomPreviewCapPx`). The upper (raw) preview stays at seven
  lines and still does not know the window.
- **Arithmetic:** `availableHeightPx(window, previewTop, bottomBarHeight, contentPaddingBottom)`
  = window − top edge − pill height − content margin (every value ≥ 0); `bottomPreviewCapPx`
  = `max(available, minPreviewPx)`. `previewTop` is the PAGE coordinate
  (`pageTopOf(polishedPreviewScroll)`), NEVER the section-relative `top`; its own height is
  no input, therefore fixed point. Never 0 (`MaxHeightScrollView` reads 0 as UNCAPPED).
- **Application:** `WorkbenchActivity.applyPreviewHeights` gates on
  `!rawExpanded && !polishedExpanded` plus `scrollRoot.height > 0`/`polishedBottom.view.height > 0`,
  writes only on change (`setPreviewCap`) and triggers the one needed `requestLayout`; the
  section layout listeners now call `applyPreviewHeights` too, otherwise the cap would remain after
  collapse/expand. `content` (`workbench_content`) delivers the 16-dp margin.
- **Tests:** `WorkbenchPreviewPolicyTest` (five pure formula pins: grow, shrink, floor,
  never 0), `WorkbenchRawContractTest` rewritten/extended (page fits, bottom edge of the pill
  = `window − paddingBottom` at `translationY == 0`, floor in the
  `w892dp-h420dp` window, gate with raw open, second pass = same cap, raw cap
  window-independent). Sticky/layout tests unchanged green.
- **Verification:** targeted four classes 45/0, full app suite **1134 tests / 0 errors**,
  `lintDebug` "No issues found", `assembleRelease` warning-free. Commit `de084b6`.
- **Open:** device acceptance (two long dictations, both collapsed; expand/collapse;
  short texts; rotation) — `owner-verdict`.

## #271 — Short summary as polish artefact, `EXTRA_SUBJECT` on share, third prompt (2026-12-12, completed — owner verdict: „das klappt alles")

> **Amended by #302 Q6 (2026-12-19): summary remains visible/sent on language change; reuse only for same language + unchanged raw remains; promote and long-press clear keep it.**

- **What:** a ✦ run consists of two requests ONE AFTER ANOTHER — `polish()` and
  then `summarize(<polish result>)` via the new seam `summaryRunner`.
  Both land in ONE `store.applyPolish(id, polished, summary, polishLanguage)`
  (one `updatedAtMs` bump). A stored summary of the same language is
  reused („1× pro Sprache"), a language change in the spinner invalidates it
  (repaint in `chooseLanguage`). Polish error ⇒ no summary request, no
  write (the old summary remains valid, plan N1); summary error ⇒ polished
  saved, summary `null`, no toast.
- **Model:** `Dictation.summary`/`summaryLanguage` (both `String?`); legacy files
  parse with `null`. `updateRaw`/`updatePolished`/`clearPolished` delete both,
  `replaceRawWithPolished` (promote) keeps them.
- **Display:** `WorkbenchStamp.overview(summary, parts)` (pure) →
  `KF (21:48 · 570 words)`; without summary byte-identical to #262. Visible only on
  `Stored` pages with `summaryLanguage == polishLanguage`.
- **Share:** `ShareTarget.send(text, subject)` as the ONE intent builder
  (chooser + direct now share it); `EXTRA_SUBJECT` only for non-empty summary;
  all four call sites via `summaryOfShownPage()`, leftover/clipboard without.
- **Prompt:** `assets/prompts.json` → `summary`; `PromptStore.KEY_SUMMARY`,
  `SettingsDraft.summaryPrompt`, `SettingsValidation.apply`, third field +
  own reset in `PromptsActivity`/`activity_prompts.xml`, `strings.summary_prompt`.
  Empty prompt = off (no request). `ConfigTransfer` needs no change.
- **Verification:** targeted classes green, full suite **1470 tests / 0 errors**
  (app 1091 + core 324 + analyzer 55), `lintDebug` green, `assembleRelease`
  warning-free (0 lines `^w:`/`^e:`). Owner check: summary field + reset, ✦ ⇒
  line with summary, share to the GitHub app ⇒ title = summary, language change + ✦ ⇒ new summary,
  never polished dictation ⇒ no title.

## #270 — the feedback round: one green pill for all four bars, share dummy, ✦ at 180° (2026-12-10, completed — owner verdict complete)

- **What:** the first six findings of the owner acceptance in one commit (`64cec85`, 23 files,
  suite forced green, lint 0): (1) ✦ at `rotation="180"` (thick star right, two small
  ones stacked left; the #261 pin rewritten to 180°). (2) `ic_share_target_placeholder`
  (rounded app square in `pill_content` = darkened) as start state of the
  `bar_share_direct` — `SharePair.showTarget(null)` paints the dummy instead of hiding it, the
  pair ALWAYS spans two columns (`visibleButtonCount()=2`, weight 2, raw plan five
  fixed columns; "one column per VISIBLE button" #265 superseded). (3) `pill_accent` =
  `#1B5E20` @ 30 % alpha as THE one pill surface for all 4 bars (`neutral_pill`
  DELETED, `accent_red`/`accent_on_red` deleted), content `pill_content` (light `#404040`,
  night `#C0C0C0`) explicitly pinned on language, spinner label and ALL bar tints
  (`?android:attr/textColorSecondary` is out of the bars). (4) spinner label pins
  `sans-serif`/normal. (5) `WorkbenchIconButton` 1.5× → 1.2×. (6) `workbench_raw` pins
  `sans-serif`/normal, size untouched.
- **Contrast (recomputed, on the COMPOSITE over `surface`):** pill light `#B1C2A8`, night
  `#23341E`; `pill_content` 5.50:1 / 7.30:1; `logo_chip` on the pill 1.67:1 / 1.67:1 — the
  old sand chip `#D8C9B2` lay on the green at 1.16:1 (below floor), therefore light now
  `#F6F1E6`. `SurfacePaletteContrastTest` computes with `Contrast.compositeOver`, pins the
  pill transparency as design (alpha < 0xFF, ≥ 10) and carries the one-pill wiring check
  (both bar modules reference `accent_pill`).
- **Tests updated:** `WorkbenchLayoutPolicyTest` (spark 180° pin, dummy slot pin instead of
  GONE pin, "the polished bar wears the ONE accent pill", spinner label pins, scale 1.2),
  `WorkbenchShareTest` (dummy visible + ResId in all four copies, logo swap, fallback),
  `WorkbenchWrapSpinnerTest` + `WorkbenchBarArrangementTest` (five-column arithmetic,
  weight always 2), `WorkbenchActivityTest` (KDoc).
- **Docs:** `docs/help.html` (green sentences, share dummy paragraph), `decisions/workbench.md`
  (entry 2026-12-10 + rules 3/4/12/13 revised inline), `pitfalls/workbench.md`
  (ground-change pitfall), `ARCHITECTURE.md` (pill/share sentences), FEATURES sentence follows
  on issue closure.
- **Verdict (in the closing below):** on device GOOD — especially the taste values dummy design (2) and
  icon size (5). Installed on OnePlus `f6de166c` + A03 `R7SRB06XF5K` (in-place); Pixel
  on next USB visit. Owner checklist: issue comment 7579869451.
- **Addendum — acceptance findings 7+8 (same day, owner's opo screenshot):** the
  30 % alpha pill made the sticky bars translucent (field text shone through) →
  `pill_accent` is now the PRECOMPOSITE opaque (light `#B1C2A8` / night `#23341E`,
  contrast unchanged 5.50/7.30 — the test pins opacity instead of transparency). And the
  visible scroll area should become the BAND between the bars: `StickyBars.topBand`/
  `bottomBand` (pure, +4 tests in `StickyBarsTest`) derived it from the same geometry as
  the translations, `applyStickyBars` took max/min over both sections,
  `StableScrollView.setContentBand` clipped every draw. Scroll REACH untouched (at the
  ends an open band — the text end remained reachable, no feedback loop); stickiness
  itself untouched (owner: „perfekt"). **[RETIRED — see finding 12 addendum
  below: the band clipping was completely retired in the evening of the same day.]**
- **Addendum — finding 10 (share chip, same day):** the chip disc under the direct button
  was an OVAL as a column button (the disc fills the column width) → the disc goes entirely
  away: `bar_share_direct` without background, style ripple + 8dp padding, `app_icon_chip`/
  `logo_chip` DELETED in both palettes; pins flipped (no background attribute, file
  gone), ThemeColors KDoc, ARCHITECTURE, CONVENTIONS (chip exception withdrawn), help.html
  (never mentions the disc — nothing to change), decisions/workbench.md (#264 addendum). Dummy AND
  real logo sit directly on the pill green.
- **Addendum — finding 9 (black screen on ◀, same day, diagnosed live with the owner on the opo):** the band clip was drawn in the WRONG coordinate space — the canvas
  `StableScrollView.draw()` receives is already shifted by −scrollY by the parent
  (CONTENT coordinates); the clip in this view space only worked at scrollY = 0 and
  clipped the ENTIRE viewport away at deep scroll (owner screenshot + `WorkbenchBand` log:
  scrollY 5891, band 270..1146 clean — the overlap viewport∩clip in the wrong space: 0,
  black including the pinned bars; transient recovery on scrolling up was the hint). Fix:
  `canvas.withClip(0, bandTop + scrollY, …, bandBottom + scrollY)`, the
  temporary `WorkbenchBand` logs deleted, new pin "the band clip is drawn in content
  coordinates - the scroll shifts it" (recording canvas subclass). Commit `854ac0e`.
  **[RETIRED — the pin went with the band (finding 12); the lesson stands generalised in
  `pitfalls/workbench.md`.]**
- **Addendum — finding 12 (band clipping goes, evening of the same day, owner decision
  B):** the owner tested the finding-9 fix on the opo (screenshot 21:49, deeply scrolled open
  field): the text renders, but ALL FOUR sticky bars are missing. Diagnosis: the band IS the
  space between the bars — the bars are its edges and children of the clipped
  ScrollView, the clip painted them away as soon as the band was closed (deep scroll); at
  `scrollY = 0` the band was open, therefore this never showed in the shallow test. Decision
  (option B): band clipping COMPLETELY out — `setContentBand` + draw clip,
  `topBand`/`bottomBand` including band tests deleted (the "the band clip is drawn in content
  coordinates" pin included, bitmap/canvas/RectF imports too), pinning
  (`topTranslation`/`bottomTranslation`, `elevation = 1f`) untouched. The mask is ONLY
  the 100 % opaque precomposite (`pill_accent`, light `#B1C2A8`, night `#23341E`) — finding 8
  („genau den Platz zw. den Leisten") is fulfilled by the pills painting exactly there,
  not by a clip. Finding-11 preview contract and caret snap untouched;
  `docs/FEATURES.md` follows on issue closure.
- **Addendum — finding 11 (preview contract, same day):** the owner contract: BOTH
  collapsed previews ONE rule — 7 wrapped layout lines (`WorkbenchPreviewPolicy.PREVIEW_MAX_LINES`,
  `capPx` = 7 × line height + vertical padding), scrollable inside, the remaining thumb
  (`fadeScrollbars="false"`) as invitation, the scroll position lives ONE page visit
  (page change via `render()` visit key forgets, churn/collapse keeps). Polished
  gets its own scroller (`workbench_polished_preview_scroll`, the #232 pattern),
  `maxLines/ellipsize` deleted; `WorkbenchRawHeights` (½/window arithmetic) and
  `WorkbenchRawHeightsTest` DELETED, `WorkbenchPreviewPolicyTest` + pins in
  `WorkbenchRawContractTest` (cap formula, one rule against other field, IME insensitivity,
  position hold/forget). The #260 three-line decision is buried (decisions inline
  rule 7 + HISTORY), help.html sentence, CONVENTIONS, ARCHITECTURE updated. Verdict on device:
  GOOD (closing addendum below).
- **Closing (2026-12-10, late):** the final owner verdict — **„für mich ist das
  sandwich-epic erledigt"**; on the three open points: „2 vergessen wir 3 auch und 1:
  da passt auch alles" — the checklist items (finding 9 ◀/black screen, finding 11
  preview contract) are GOOD on device; the watch items **phantom spaces** and
  **A03 strip dictation** are CLOSED without characterisation. 14/14 findings good;
  the root-cause chain for finding-14 logo lives in `pitfalls/workbench.md`
  (manifest fix `dd6d183`). FEATURES sentences in (`docs/FEATURES.md`); closing comment
  in #270 = issue comment 7603118749. **The issue closure is the owner's click.**

## #268 — the closing: docs, knowledge check and overall verification; the sandwich wave is done (2026-12-10, implemented)

- **Docs (the actual task):** `docs/help.html` Workbench section rewritten AS A WHOLE
  (sandwich, access button, preview and tap, sticky bars, share pair,
  stamp with word count, spinner, wrap) — the wrong accent-bar sentence from the
  #226 time is deleted, the rest of the help untouched. `docs/FEATURES.md`: the nine
  individual entries of the wave (#250, #256, #257, #259, #264, #265, #267, #242 and the
  Workbench sentences from #244) are summarised into ONE status paragraph (date + epic #249);
  older entries unchanged. `docs/ai/CONVENTIONS.md`: the "two polish buttons" rule
  (named the old ids) rewritten to the ONE ✦ of the raw bar, the background rule now carries the
  pill as the one row surface with the app chip as named exception, the `collapsedCapPx` sentence was already
  done with #266 (only the polished preview sentence pulled to three lines). `ThemeColors.kt` KDoc: `surface_card`
  is the pill tone, no longer the deleted section card.
- **Knowledge:** `decisions/workbench.md` has the entry "2026-12-09: Sandwich" with all 14
  owner rules and the three superseded decisions (#239 contract, #244 bar rule +
  cap, #240 „die Seite bewegt sich nicht"); `DECISIONS.md` lists the wave in the
  "newest decisions" and marks #239/#240 as superseded; `HANDOFF.md`/`STATE.md` stand on
  the closed state (wave done, owner acceptance is the next step);
  `docs/ai/index.md`, `decisions/index.md`, `pitfalls/index.md` and `state/index.md` carry
  newly computed counters.
- **ConfigTransfer (task 10):** `last_share_target` AND `last_share_component` have been
  in `ConfigTransfer.EXCLUDED_KEYS` since #263; `ConfigTransferTest` pins it
  („doesNotContain(\"last_share_target\")"). Nothing to do.
- **Verification (forced):** `./gradlew clean test lintDebug --rerun-tasks` →
  BUILD SUCCESSFUL, 52 tasks EXECUTED (no `UP-TO-DATE`); **1394 tests, 0 failures**
  (`:app` 1023 of which 12 opt-in skips, `:core` 316, `:analyzer` 55), `lintDebug` "No issues
  found.". The three contrast gates (`ThemeContrastAuditTest`, `ThemeContrastAuditNightTest`,
  `SurfacePaletteContrastTest`) are green in the run; the OEM fall-through report shows
  unchanged only the pre-existing, ungated lines („Forget" 1.88/2.59, „None Yet" (superseded by #333)
  4.48 ×2 in the light OEM run).
- **Devices:** release installed on `R7SRB06XF5K` (SM-A032F) and `68251JEA307489` (Pixel 10a);
  `f6de166c` (OnePlus 7T) was not on USB during the run.
- **Review round (2026-12-10, after the code review of `f9ae6fa`):** `WrapWidthPresets.fieldText`
  uses `String.format(Locale.ROOT, "%d", …)` instead of `toString()` (CONVENTIONS rule; a
  locale test pins it — without ROOT `ar-EG-u-nu-arab` renders Arabic digits), the open
  raw field carries `android:background="@null"` (an `EditText` otherwise inherits the platform
  `editTextBackground` = underline/box, measured as `InsetDrawable` on the
  inflated view — exactly the box rule 8 forbids), the "rule 11" quotes of the
  spinner are "rule 3" (rule 11 is the stamp), the bar content and share comments in the
  layout are current (#259/#264), and help/FEATURES describe the distribution as #265
  builds it (neutral bar = equal columns, red pill = 48-dp squares with the language choice as
  stretching field). Noted as open device point: a cursor jump without a bounds change does not
  scroll (rule 9), and `wordCountLabel` reads the visible raw text without
  `commitEdits()` (pure display, per keystroke).
- **Line balance (report, not a gate):** the eight files of the epic table stand today at
  3334 lines (then 3376); the wave relieved `activity_workbench.xml` by 176 lines
  and split it into five layout modules (357 lines), `WorkbenchActivity.kt` grew by 149, new
  are ten `ui/` modules (1100 lines). The whole sandwich surface (activity + all layouts +
  all modules) measures 4791 lines; tests: 17 classes/6243 lines (then 9 classes/3876), the
  test count of the Workbench classes rose from 133 to 229.

## #242 — the wrap spinner lives in the pill; the four widths stand in ONE place (2026-12-10, implemented)

- **Production:** new `ui/WrapWidthPresets.kt` (pure, without context: `widths = [80, 120, 200, 0]`,
  `OFF = 0`, `label()` → „80"/„120"/„200"/„off", `fieldText()` → digits (0 = off),
  `normalised()`/`entries()` — a stored 90 appears as its OWN entry, the display does not
  lie) and `res/layout/workbench_wrap_spinner_item.xml` (closed view: centred, 13 sp,
  `@color/accent_on_red`, no own background). `workbench_bar_raw.xml`: one `Spinner`
  `raw_bar_wrap` in row 1 behind the language choice — 44 dp × 48 dp, `background=@null` (no
  platform arrow, the red pill shows through, the contrast audit measures `accent_on_red` on
  `accent_red`), `spinnerMode=dropdown`, dropdown rows = platform `simple_spinner_dropdown_item`.
  `ui/RawBar` owns display and selection: `showWrapWidth(stored)` builds the adapter from
  `entries(stored)`, the item-selected listener writes ONLY a real change (it compares the
  displayed value plus `position == selectedItemPosition`, never a render flag — the
  adapter change notification runs afterwards, see `pitfalls/testing.md`). `fixedWidthPx()` counts
  the spinner width from THE layout (`layoutParams.width`), not as a constant; therefore the
  #265 wrap rule counts it too. `WorkbenchActivity`: `seedWrapSpinner()` in `onResume` (task 4),
  `chooseWrapWidth()` writes `SettingsStore.wrapWidth` and renders both copies. `OutputControlActivity`:
  the four preset buttons read `WrapWidthPresets.widths`/`fieldText()` — behaviour unchanged
  (field text, draft, "0" for off).
- **Draft rule (task 3):** if `SettingsDraft.wrapWidth` holds an open draft, the pill does NOT
  write (toast `workbench_wrap_draft_pending`, spinner jumps back to the stored value) — reasoning
  in the `decisions/workbench.md` entry of 2026-12-10 (#242).
- **Tests:** `WrapWidthPresetsTest` 6 (order, labels incl. 90 and ≤ 0, `fieldText`, `entries`
  for preset/non-preset/≤ 0), `WorkbenchWrapSpinnerTest` 10 (Robolectric: 80 / off / 120 / 90 in
  BOTH copies, a selection writes the store and mirrors, same value writes nothing, a
  settings change appears after `pause()`/`resume()`, an open draft blocks, `w270dp` breaks
  ONLY because of the spinner (inner width 200–244 px pinned), `w412dp` stays single-line),
  `WorkbenchLayoutPolicyTest` 23 (row-1 pin extended by `raw_bar_wrap`, new structure pin
  44 dp/48 dp/`@null`/dropdown + item layout with `accent_on_red`/centred/`singleLine`).
- **Verification:** `./gradlew test lintDebug --rerun-tasks` green (app 1023 tests, 0 failures, 12
  opt-in render skips; core 316; analyzer 55; lint "No issues found", report after the last
  source change), the three contrast audits at zero violations.
- **Not checked on device (deliberate):** the owner checklist (spinner "off" → settings "0 (off)";
  settings 120 → spinner "120"; OnePlus stays single-line with "English"). The row measurement stands in the
  issue comment on #242.

## #267 — the open raw field is uncapped; the page scrolls and keeps the cursor between the bars (2026-12-10, implemented)

- **Production:** `activity_workbench.xml` — `workbench_raw_scroll` deleted, `workbench_raw`
  lies directly in `workbench_raw_section` (`wrap_content`, `minLines=2`, no
  `android:scrollbars`, `paddingStart/End` 8 dp on the field itself). `ui/WorkbenchRawHeights.kt` —
  `expandedCapPx`/`expandedCapFloorPx`/`minExpandedCapFraction` and the
  `ImeTranscriptHeightPolicy` import gone; the object carries only the preview cap and
  excludes the open field in `fixedRowsPx`. New `ui/WorkbenchCaretPolicy.kt` (pure):
  `targetScrollY(caretTop, caretBottom, scrollY, windowHeight, topOccupied, bottomOccupied)`
  (null in the free band, otherwise next position, never negative), `topEdgeOccupiedPx`,
  `bottomEdgeOccupiedPx`. `WorkbenchActivity`: `scrollRawToCaret` computes the cursor line via
  `pageTopOf` in page coordinates and makes ONE `scrollRoot.scrollTo`; the occupancy comes from
  `translationY` of the currently sticking raw bars; the #244 gate
  (`caretFollowLength`/`caretFollowEnd`) remains; `applyRawSection` now switches
  `rawField.isVisible` instead of the scroller.
- **Tests:** `WorkbenchCaretPolicyTest` new (13: band inside/outside/edge, travelling band,
  empty bars, never negative, too tall line, no window, edge occupancy). `WorkbenchRawHeightsTest`
  5 → 2 (only preview cap + visible height). `WorkbenchRawContractTest` rewritten:
  „an expanded raw area is uncapped — it is as tall as its text" (parent = section, height =
  text block + paddings, page taller than the window), the synthetic row test now pins the
  FULL preview cap (before − 100 px, independent arithmetic, +100 px back), the
  IME test the preview cap on the shrunken window, new „during a dictation the page keeps
  the caret between the bars" + „a caret that already lies between the bars leaves the page
  still"; the request test is called „only the caret policy scrolls it" and measures that the request
  does NOT move the position. `WorkbenchActivityTest` caret test ported to the page,
  `visible(workbench_raw_scroll)` → `visible(workbench_raw)`. `WorkbenchLayoutPolicyTest`:
  section children, order, content surfaces (#257: the field IS now a surface), exactly ONE
  inner scroller (preview). `WorkbenchStickyBarsTest`: short raw text, so that the
  section ends in the window as before.
- **Device:** installation on the attached devices, owner check on OnePlus and A03
  (dictate 30 lines → cursor above the lower pill, page scrolls along, pills stay).
- **Docs:** `docs/help.html` + `docs/FEATURES.md` (#244 sentence replaced), `docs/ai/CONVENTIONS.md`
  (field bullet new), `docs/ai/decisions/workbench.md` (new entry; #239/#240 and #244 marked
  as superseded), `docs/ai/ARCHITECTURE.md` (raw line).

## #266 — the bars stick inside their own field; the lower polished bar lives in the section (2026-12-10, implemented)

- **Production:** new `ui/StickyBars.kt` (pure: `topTranslation(scrollY, sectionTop,
  sectionHeight, barHeight)`, `bottomTranslation(scrollY, windowHeight, sectionTop,
  sectionHeight, barHeight)`, a section ≤ two bars moves nothing).
  `activity_workbench.xml`: `workbench_raw_section` (raw bar · preview · field · raw bar,
  8 dp gap AT THE TOP of the section) and `workbench_polished_section` (`weight=1`, polished bar ·
  preview/placeholder · field · `0dp` spacer `workbench_polished_spacer` · lower bar
  as LAST child, without own margins); the root carries only `workbench_scroll`.
  `WorkbenchActivity.applyStickyBars`/`pinBars` set the four `translationY` from the REAL
  layout (scroll listener + layout listener on scroll and both sections), `liftOverField`
  lifts each bar 1 px in Z (`outlineProvider = null`, no shadow). `RawBar.view` new
  (like `PolishedBar.view`) as structural handle.
- **Slimmed down (#266 removes the #244 coupling):** `WorkbenchInsets.contentBottomPx` and
  `WorkbenchActivity.stickyBarPx()` deleted, `WorkbenchRawHeights.visibleHeightPx` takes only
  the MEASURED ScrollView height, `fixedRowsPx` calls sum across the
  section nesting (sections skipped entirely, their bars per section, plus
  `marginsPx` of the sections); the cached insets (`lastSystemBars/lastCutout/lastIme`) are
  gone.
- **Tests:** `StickyBarsTest` 8 (table: top/bottom each before · inside · after, short
  section, unmeasured bar), `WorkbenchStickyBarsTest` 4 (Robolectric: both bars stick in the tall
  polished field, turn away behind the raw field, short page → lower bar at
  the page edge at `translationY = 0`), `WorkbenchLayoutPolicyTest` 21 → 22 (root one child,
  section children, spacer, no margins on the include), `WorkbenchActivityTest` sibling test
  flipped (last child of the section), `WorkbenchRawContractTest` switched to the measured
  scroll height (incl. IME test with forced layout pass),
  `WorkbenchInsetsTest` 5 → 4, `WorkbenchRawHeightsTest` 2 (new basis).
- **Verification:** `./gradlew test lintDebug --rerun-tasks --no-build-cache` green (app 995,
  core 316, analyzer 55; 0 failures, 7 opt-in render skips; lint "No issues found"), the
  contrast audits (`ThemeContrastAuditTest`/`…NightTest`/`ContrastTest`/`SurfacePaletteContrastTest`)
  at zero violations. Lint suppressions in the layout: `InefficientWeight` on the
  polished section (0dp would collapse the section on a long page) and
  `NestedWeights` on the spacer (the design), both with reason in the XML.
- **Not checked on device (deliberate):** the owner checklist (long field → both bars at
  the edges, past the field → they move away, short page → bottom) — it stands in the
  issue comment on #266.

## #265 — the pill wraps, distributes evenly and draws its dividers itself (2026-12-10, implemented)

- **Production:** new `ui/WorkbenchBarPolicy.kt` (pure: `twoRows(availablePx, fixedPx,
  languageMinPx)`, `LANGUAGE_FLOOR_DP = 56`, `languageFloorPx`, `languageWidthPx`) and
  `ui/DividedRow.kt` (LinearLayout subclass, draws in `dispatchDraw` a 1-dp stroke
  over 20 dp height between VISIBLE neighbours, colour `@color/recording_divider`; only at
  `orientation == HORIZONTAL`; `onMeasuredWidth` hook for the arrangement). `workbench_bar_raw.xml`
  is now pill → `raw_bar_head` (access + language) + `raw_bar_actions` (✦, copy, share pair),
  root orientation = wrap, two-row is the XML default; `workbench_bar_polished.xml`
  distributes five columns (`0dp` + weight, access button first column);
  `workbench_bar_share.xml` root is a `DividedRow` (stroke between glyph and logo,
  wireframe A).
- **Rules:** `ui/RawBar.applyArrangement` decides on every measure (via the
  `DividedRow.onMeasuredWidth` hook — the FIRST layout pass is already right), on every
  layout change and on every language text change; `fixedPx` = 48 dp × (3 + visible
  share buttons), `languageMinPx` = max(56 dp, `paint.measureText(Name) + field padding`).
  Single-row: header takes the rest (`weight 1`), action row hugs its 48-dp buttons.
  Two-row: both rows `match_parent`, ✦/copy `0dp`+weight 1, share pair `0dp`+weight
  = visible buttons (1 without, 2 with remembered target). `ui/SharePair.distributeAsColumns(on)`
  owns the column share of the pair and reports changes via `onButtonsChanged` to the
  bar (the remembered logo is one more 48-dp column).
- **Tests:** `WorkbenchBarPolicyTest` 5 (fits, long language wraps on both devices,
  exact fit + 1 px, floor 56 dp, one column more = #242), `WorkbenchBarArrangementTest` 4
  (Robolectric: 412 dp single-row, 320 dp with logo two-row, 412 dp with logo single-row,
  polished columns in both copies), `WorkbenchLayoutPolicyTest` 17 → 21 (#265 structure,
  polished columns, DividedRow/stroke pins).
- **Verification:** `./gradlew test lintDebug --rerun-tasks` green (app 983, core 316,
  analyzer 55; 0 failures, 12 opt-in render skips; lint "No issues found"), the three
  contrast audits at zero violations. Geometry cross-checked on the renderer (native graphics,
  320 dp with logo): pill 288×106, row 1 access 48 + language 228, row 2 69/69/138
  (four equal columns), polished 46/46/47/47/94 (six equal columns), strokes exactly on
  the column boundaries.
- **Not checked on device (deliberate):** the checks of the owner checklist (OnePlus "English"
  single-row, A03 "LLM, keep language" two-row, polished distribution, light/dark) — they
  stand in the issue comment on #265.

## #264 — the share pair: picker glyph and direct button with app logo (2026-12-10, implemented)

- **Production:** new `res/layout/workbench_bar_share.xml` (`bar_share_pick` with `ic_share`,
  `bar_share_direct` without `src` and `gone`) + `ui/SharePair.kt` + `drawable/app_icon_chip.xml`;
  both bar modules replace their one share button with the `<include>`
  (`raw_bar_share`/`polished_bar_share` remain the include ids). `ui/RawBar`/`ui/PolishedBar`
  pass the tint on as `tintSource` (✦ or trash can) and bind two callbacks
  (`onShare` = picker, `onShareDirect`).
- **Deleted (last consumer gone):** `renderShareIcon`, `restoreShareFallback`,
  `shareTints` (the IdentityHashMap from #250) and `shareButtons`; `ImageButton`/`ColorStateList`/
  `IdentityHashMap` imports. The glyph never changes its image — there is no fallback level anymore.
- **Activity:** `shareRawDirect`/`sharePolishedDirect` → `shareDirectly(text)` →
  `directShareIntent(text)` (component from #263 → package fallback → `null` = picker) and
  `shareStarter` (seam) with `ActivityNotFoundException` → `forgetShareTarget()` (both keys
  delete, `renderShareTarget()`) → picker. `renderShareTarget()` resolves the icon ONCE and calls
  `SharePair.showTarget` on all four pairs.
- **Palette:** `@color/logo_chip` in both palettes (light `#D8C9B2`, night `#575046`), role in
  `ui/ThemeColors.kt` documented. `SurfacePaletteContrastTest` pins opacity + 1.3:1 against
  `accent_red` AND `surface_card` in both modes; the bar wiring check now reads the
  share module and `app_icon_chip.xml`.
- **Tests:** `WorkbenchShareTest` 13 → 17 (picker statements unchanged, direct button:
  explicit intent without chooser, package fallback, `gone` without target, stale target → picker +
  target deleted, cold start/rebuild only on the direct button, R2/N2 swap), modern path
  unchanged green; `WorkbenchActivityTest` pins `bar_share_pick`/`bar_share_direct` in the
  distinct and enable comparisons; `WorkbenchLayoutPolicyTest` reads the fifth module, pins the
  two include slots, the child order and the chip wiring.
- **Verification:** `./gradlew test lintDebug --rerun-tasks` green, lint without new findings, the
  three contrast audits at zero violations.
- **Docs:** `docs/help.html` (share paragraph) and `docs/FEATURES.md` (#244 sentence defused,
  new #264 entry); CONVENTIONS/ARCHITECTURE name the pair.

## #257 — the content lies without its own frame between the bars (2026-12-10, implemented)

- **Production:** `res/layout/activity_workbench.xml` — the five content surfaces
  (`workbench_raw_preview_scroll`, `workbench_raw_scroll`, `workbench_polished_preview`,
  `workbench_none_yet_polished`, `workbench_polished`) lose their `android:background` and
  carry `paddingStart`/`paddingEnd` = 8 dp (polished preview/"None Yet" from 12 dp to 8 dp). (superseded by #333)
  The horizontal inset moved from the text views to the surface (their `paddingTop`/
  `paddingBottom` 8 dp stay) — otherwise it would have doubled to 16 dp. The text edge lies
  thereby everywhere 8 dp inside the bar edge (24 dp from screen edge with the 16-dp page padding
  of `workbench_content`).
- **Deleted (last consumer gone):** `res/drawable/card_section_middle.xml` and
  `card_section_bottom.xml`; `card_section_top.xml` had already gone with #256. `grep
  card_section app/src` is empty. `surface_card`/`card_outline` stay — the neutral pill
  carries them.
- **Tests:** `SurfacePaletteContrastTest` now pins the roles the page really carries —
  `@color/surface`, `@drawable/accent_pill`, `@drawable/neutral_pill`, `@color/accent_on_red` —
  and reads the page PLUS both bar modules (`workbench_bar_raw/polished.xml`).
  `WorkbenchLayoutPolicyTest` newly pins „the content surfaces carry no card background and one
  8dp inset": all five surfaces without `android:background` and with 8-dp start/end, and the
  inner text views without horizontal own spacing (17 tests).
- **Verification:** `./gradlew test lintDebug --rerun-tasks` green (app 942, core 316,
  analyzer 55, 0 failures; lint "No issues found"), the three contrast audits at zero
  violations (app-theme gate).
- **Side note OEM run (not gated, by owner decision):** the two "None Yet" lines of the (superseded by #333)
  `collapsed empty` screen fall in the OEM theme from 4.55:1 (on `surface_card`) to 4.48:1 (on
  `surface`) and stand there as FAIL; the app theme measures 4.92:1 and passes. Cause is the
  ground change, not a text colour — `text_tertiary` is untouched.
- **Install:** `installRelease` after the push on every attached device (see below).
- **Not checked on device (deliberate):** the text impression left (pill vs. text edge) in light
  and dark mode — the owner point of the checklist in the issue.

## #256 — the bar is the head of the field: the label rows are gone (2026-12-10, implemented)

- **Production:** `res/layout/activity_workbench.xml` — the two row blocks
  (`workbench_raw_toggle` with `workbench_raw_chevron`/`workbench_copy_raw`,
  `workbench_polished_toggle` with `workbench_polished_chevron`/`workbench_clear_polished_b`/
  `workbench_promote_b`/`workbench_copy_polished`) are deleted; the content stands directly
  between the bars. `WorkbenchActivity` loses the fields `copyRawButton`,
  `copyPolishedButton`, `promoteBButton`, `clearPolishedBButton`, `rawToggle`, `rawChevron`,
  `polishedToggle`, `polishedChevron`, their `findViewById`/listeners and the two own
  chevron rotation lines (the rotation lives only in `FieldToggle.rotation` since #253); four
  enable lines in `updateChrome()` drop out. Line difference: −184/+47 in production code.
- **Task 2 checked:** the access buttons carry the content descriptions from #253 —
  `RawBar.init` sets `workbench_raw_toggle_desc`, `PolishedBar.init` sets
  `workbench_polished_toggle_desc` on the 48-dp button (tooltip identical).
- **Strings:** `workbench_polished` (the row label) is deleted; `workbench_raw` remains as
  hint text of the EditText, `workbench_polish`/`workbench_promote`/`workbench_clear_polished`/
  `workbench_copy_*_desc`/`*_toggle_desc` are still read one each by the bar or the button.
- **New document order:** header · stamp · leftover actions · empty hint · raw bar
  top · raw preview · raw field · raw bar bottom · polished bar top · polished preview ·
  polished placeholder · polished field.
- **Test move:** `WorkbenchActivityTest` — row clicks → access button, row buttons →
  bar buttons (scoped via `inBar`/`clickInBar`/`enabledInBar`); the two
  "lower bar mirrors the row" tests dropped with the row (83 → 81 tests).
  `WorkbenchRawContractTest` clicks the raw button via the new helper `toggleRaw()`.
  `WorkbenchLayoutPolicyTest` — new pin on the direct children of `workbench_content` in
  the new order, the row pin „the raw row carries chevron label and copy" drops,
  the polished accordion pin checks only preview/field (17 → 16 tests). `ContrastMatrix`
  folds both screens via the access buttons.
- **Verification:** `./gradlew test lintDebug --rerun-tasks` green (numbers in the final report),
  lint without new findings, the three contrast audits at zero violations.
- **Owner check (open, list in issue):** no row "Raw"/"Polished" anymore; access button
  expands and collapses; trash, promote and copy of the polished bar work as before.

## #255 — every field always carries both bars, even collapsed (2026-12-10, implemented)

- **Rule now:** the page ALWAYS shows four bars (raw top/bottom, polished top/bottom);
  expand/collapse changes only chevrons and content. The #244 one-bar rule is superseded
  (decision: [decisions/workbench.md](../decisions/workbench.md), 2026-12-10 #255).
- **Production:** the two visibility lines in `updateChrome()` and the
  `isVisible` properties of `ui/RawBar`/`ui/PolishedBar` are removed; the includes
  `raw_bar_bottom`/`polished_bar_top` no longer start `gone`. No code switches a
  bar; `updateChrome()` only switches chevrons, previews, placeholders and enablement.
- **Untouched:** bar content/order, preview cap, IME, `app/lint.xml`; the
  label rows remain until #256.
- **Test pins:** `WorkbenchActivityTest` — „every field carries both of its bars in every
  state" (four states × four bars); the two #253 button tests now mark the state
  on the field (`workbench_raw_scroll`/`workbench_polished`) instead of on a bar.
- **Verification:** `./gradlew test lintDebug --rerun-tasks` green, lint without new findings,
  contrast audits at zero violations; installation on all attached serials.
- **Owner check (open, list in issue):** collapse everything → four bars (wireframe A); a
  field expand and collapse → no bar appears or disappears.

## #253 — the access button (chevron + field icon) stands in all four bars (2026-12-10, implemented)

- **Production:** `res/layout/workbench_field_toggle.xml` — one 48×48-dp `LinearLayout`
  (`clickable`/`focusable`, `?android:attr/selectableItemBackgroundBorderless`), children
  `field_toggle_chevron` (16 dp, `ic_chevron_down`) and `field_toggle_icon` (26 dp), 2 dp
  apart. It is the FIRST child of `workbench_bar_raw.xml` (`raw_bar_toggle`) and
  `workbench_bar_polished.xml` (`polished_bar_toggle`); new wrapper `ui/FieldToggle`
  (`setIcon` → `ic_field_raw`/`ic_field_polished` from #252, `setContent` → the existing
  toggle descriptions, `setOnClickListener`, `setExpanded`, pure
  `companion fun rotation(expanded, belowField)`), owned by `RawBar`/`PolishedBar`, which
  expose `setExpanded(expanded, belowField)`; the bars bind the click in `bind()`
  (`onToggle`) to `toggleSection()`. `WorkbenchActivity` calls `setExpanded` exactly where the row chevrons rotated today: top `belowField=false`, bottom `true`.
- **Chevron rule (pure, unit-tested):** collapsed `-90f` in BOTH copies, expanded
  `0f` above the field and `180f` below it; the change runs via `animate().rotation(…)` with
  200 ms, an unchanged state does not restart the rotation (`updateChrome` runs on
  every keystroke).
- **Tint from the layout, not from code:** `FieldToggle` takes the `imageTintList` of an
  action button of its own bar (`raw_bar_polish` → `accent_on_red`,
  `polished_bar_polish` → `textColorSecondary`); the toggle layout itself declares NO
  colour (held by layout pin).
- **Deliberate deviation from the task list:** the chevron stands as FIRST child (owner
  legend `[> SPR]`/`[> DIA]`, epic rule 5 „Chevron zuerst, dann Feld-Icon"); the
  task list names the two children in order icon → chevron.
- **Intended intermediate state:** the label rows remain (their disappearance is #256) —
  there are for now two expand/collapse ways.
- **Lint exception:** `tools:ignore="Overdraw"` on the root element of the new layout. That is
  a false alarm of the detector for an INCLUDED layout (it guesses the activity theme, see
  its own note); `app/lint.xml` remains untouched, because it carries design exceptions.
- **Test pins:** `FieldToggleTest` (the four cases of the pure rule); `WorkbenchActivityTest`
  +5 (the four buttons are distinct views with their own chevron; each button toggles ITS field;
  the button expands again and the field is disabled when collapsed — no keyboard; all
  four chevrons follow the rule in all four field states; the tint takeover by
  identity; field icon + content description per bar via
  `Shadows.shadowOf(drawable).createdFromResId`); `WorkbenchLayoutPolicyTest` reads the
  fourth layout file too, both bar child lists now start with the button, new pin
  „the access button heads both field bars as one 48dp target".
- **Verification:** `./gradlew test lintDebug --rerun-tasks --no-build-cache` green (app 945,
  core 316, analyzer 55, 0 failures; lint "No issues found"), the three contrast audits at
  zero violations.
- **Install (2026-12-10, after the push):** `installRelease` ran on all three
  attached serials — `f6de166c` (OnePlus 7T), `R7SRB06XF5K` (A03),
  `68251JEA307489` (Pixel 10a) — each with `Installed on 1 device.`
- **Not checked on device (deliberate):** the readability of button + chevron on the red and
  the neutral pill — that is the owner point of the checklist in the issue.

## #251 — the polished bar is a module: one definition, two inclusions, neutral pill (2026-12-10, implemented)

- **Production:** `res/layout/workbench_bar_polished.xml` (root = the neutral pill
  `@drawable/neutral_pill` without id, children `polished_bar_polish` · `polished_bar_trash` ·
  `polished_bar_promote` · `polished_bar_copy` · `polished_bar_share`), included twice in
  `activity_workbench.xml` via `<include>` (`polished_bar_top` with
  `visibility="gone"` and switched solely by `updateChrome()`, `polished_bar_bottom` = the
  sticking bar with its 16-dp margins on the include tag, always visible); new thin
  view wrapper `ui/PolishedBar` (pattern `ui/RawBar`) resolves all children from its own root,
  binds the five actions (`bind`) and sets enablement + `#213` polish alpha (`apply`).
- **Visible change (intended, the ONE of this ticket):** both copies carry the neutral
  pill instead of the card edge of the lower copy; `@drawable/neutral_pill` has the shape of the red
  language pill (24 dp radius) with `surface_card` fill and 1-dp `card_outline` border. Everything
  else unchanged.
- **Test pins:** `WorkbenchLayoutPolicyTest` now reads THREE layout files (scan helper
  `allWorkbenchLayouts()`; icon-button, inner-scroller and title rules cover the five
  moved buttons again; the copies statement checks the includes plus
  `childrenOfRoot(workbench_bar_polished.xml)`; new pin „the polished bar is one neutral
  pill in both copies"); `WorkbenchActivityTest` +5 (distinct views/children, copy in both
  copies, trash in both, promote in both, "re-polish" in both via the
  `polishRunner` seam) and the enable pairs of the polished bar are compared scoped
  (`enabledInBar`); `WorkbenchShareTest` +1 („die untere Polished-Kopie teilt wie die obere")
  and the fallback/icon pins run via `buttonInBar`. `grep` for the old ids is empty.
- **Verification:** `./gradlew test lintDebug --rerun-tasks` green (app 932 tests, core 316,
  0 failures; lint "No issues found"), contrast audits unchanged at zero violations.
- **Install:** after the push on every attached device (`installRelease`).

## #250 — the raw bar is a module: one definition, two inclusions (2026-12-09, implemented; owner verdict 2026-12-10 green — CLOSED)

- **Production:** `res/layout/workbench_bar_raw.xml` (root = the red pill without id/margin/
  visibility, children `raw_bar_language` · `raw_bar_polish` · `raw_bar_copy` · `raw_bar_share`),
  included twice in `activity_workbench.xml` via `<include>` (`raw_bar_top` always visible,
  `raw_bar_bottom` with `visibility="gone"` and switched solely by `updateChrome()`); new
  thin view wrapper `ui/RawBar` resolves all children from its own root, binds the three
  actions (`bind`) and sets enablement + `#213` polish alpha (`apply`). `WorkbenchActivity`
  keeps only `rawTop`/`rawBottom`, shares `copyRaw()` and keys `shareTints` by
  view identity (`IdentityHashMap`), because `raw_bar_share` exists twice.
- **Test pins:** `WorkbenchLayoutPolicyTest` reads both layout files (scroll, title and
  icon-button rules cover the moved views again; the copies statement checks the
  includes plus `childrenOfRoot` of the new file); `WorkbenchActivityTest` +2 („die zwei Kopien
  sind distinkte Views und besitzen ihre Kinder", „beide Kopien kopieren den sichtbaren
  Roh-Text"), `WorkbenchShareTest` +1 („die untere Kopie teilt wie die obere") and the
  fallback pin now checks glyph + tint for the lower copy too; the enable pairs of the raw bar
  are compared scoped. `grep` for the old ids is empty.
- **Install (2026-12-09, after the push):** `installRelease` ran on all three then
  attached serials — `f6de166c` (OnePlus), `R7SRB06XF5K` (A03), `68251JEA307489`
  (Pixel) — each with `Installed on 1 device.`
- **Owner verdict (2026-12-10):** checked on OnePlus `f6de166c`, owner verdict green
  („es passt alles") — issue closed. Checked were the four checklist items from the
  final report: appearance, all four buttons in both copies, language mirroring, collapse.

## #244 — the Workbench fixes: three waves (2026-12-08, implemented `9888fc9` + `fcc8f3d` + `956d194`)

- **Wave 1 (bug fixes, `9888fc9`):** the caret snap follows only real text/caret change
  (`caretFollowLength`/`caretFollowEnd` in the `scrollRawToCaret` guard; regression test pins
  „fremdes Re-Layout yankt nicht"); the cap computes against the visible window height
  (`WorkbenchInsets.contentBottomPx` + `WorkbenchRawHeights.visibleHeightPx`); the spinner
  hangs on the new shared `ui/LanguageDropdownAdapter` (full-list filter rule, label click,
  trash focusable=false set in code — Robolectric drops the XML attribute); the new
  `language` flag (disabled only on leftover); the seed guard `languageChosen` +
  `onSaveInstanceState` (`STATE_LANGUAGE_CHOSEN`/`STATE_POLISH_LANGUAGE`); settings uses the
  shared adapter with own callbacks (write-through unchanged). Tests:
  `LanguageDropdownAdapterTest` (8), `WorkbenchActionsTest` +language/+share flags,
  `WorkbenchActivityTest` +6, `WorkbenchRawHeightsTest` +`WorkbenchInsetsTest`.
- **Wave 2 (layout, `fcc8f3d`):** new tree — root LinearLayout, `workbench_scroll`
  (StableScrollView, weight 1), the sticky bar `workbench_actions_polished_bottom` as
  SIBLING below it; duplicated field bars (`workbench_actions_raw_top`/`_bottom`,
  `workbench_actions_polished_top` + the sticky bar; „ beide Kopien identisch"); the raw
  preview as its own TextView in its own capped scroller
  (`workbench_raw_preview_scroll`, cap `WorkbenchRawHeights.previewCapPx`: ½ remaining height with
  polished text, full remaining height without); "None Yet" placeholder (superseded by #333)
  (`workbench_none_yet_raw`/`workbench_none_yet_polished`, textColorTertiary, binding,
  leftover exception); a collapse preview button in the raw row
  (`workbench_collapse_preview`, two-sided "Show Preview") — **removed since #254**
  (the intermediate stage "Collapse Preview" is superseded: collapsed always shows the preview);
  the collapse path runs through
  `onRawFieldLeft` BEFORE disabling (commit + D11b delivery preserved);
  `WorkbenchLayoutPolicyTest` rewritten, `WorkbenchRawContractTest` inverted
  (preview instead of five lines), `ContrastMatrix` +2 Workbench states.
- **Wave 3 (share, `956d194`):** `SettingsStore.lastShareTarget` (package name); the share
  buttons on all four bars, `ic_share` new; `shareVisibleText` via the
  three-argument `createChooser` with PendingIntent sender (MUTABLE + UPDATE_CURRENT,
  setPackage); the `lastShareReceiver` (NOT_EXPORTED, onCreate/onDestroy symmetric) reads
  both payload forms with API-35 guard; `renderShareIcon` with tint rule (app icon ⇒ tint
  null, fallback ⇒ layout tint restored); `WorkbenchShareTest` (legacy SDK 34) +
  `WorkbenchShareModernPathTest` (`@Config(sdk = [35])`).
- **Script wave:** `scripts/contrast-audit.sh` — `--activity` (clear-task fresh start),
  repeatable `--pre` drivers (after EVERY mode change), the three gates
  `--expect-node`/`--expect-visible`/`--expect-gone` (exit 2, never pass); `contrast_audit.py`
  carries `resourceId` in rows + JSON + skipped elements and evaluates the gates (offline on the
  synthetic dump verified).
- **Review wave (code review R1+R2, `3c390d8` + `1c0b177` + `e4347aa` + `4ea102a`):**
  `renderShareIcon()` also runs in `onCreate` (after tint capture) — the persisted
  last-share icon survives cold start/recreation; behind it the `appIconLoader` seam
  (Robolectric resolves NO application icon — null falls back to the glyph, tint
  restored); the independent cap arithmetic (N1) uncovered the real bug:
  `contentBottomPx` cached the inset dispatch while the sticky bar still measured 0 px — the
  cap never subtracted the bar; fix: cache only the system insets, merge the bar height live in
  `WorkbenchInsets.contentBottomPx`; `shareRaw`/`sharePolished` separated from
  `hasRaw`/`hasPolished`; asymmetry tests (raw-only/polished-only/both empty);
  `WorkbenchRawContractTest` computes caps independently (own child sum, synthetic
  child with fixed `onMeasure` height, IME change). Gate runs: exit 0 in both modes
  (states 1–3, on the OnePlus — the A03 held a recording of the owner).
- **Floor (owner decision, `21f8781`):** with the system keyboard open the
  expanded cap collapsed to ~22 px (IME inset ~1096 px + sticky bar + ~1074 px chrome against ~1124 px
  visible window); `WorkbenchRawHeights.expandedCapPx = max(computedCap, 30 % of the
  visible window height)` (`minExpandedCapFraction = 0.3`) — a blanket rule without
  regime branching; in the voice-bar regime (~450–500 px) the floor never applies; three spec pins
  (keyboard regime rises to the floor, healthy cap untouched, floor scales with the
  window). `b993aee`: the quiet foreground guard now also parses slash-less
  window names (`NotificationShade`).
- **Open for the owner check:** the 8-point checklist stands in the plan; upper-vs.-lower
  raw bar variant and the placeholder look are owner visual points. No
  version bump. **Install state (final, 2026-12-08):** the floor build ran via
  `installRelease` on ALL THREE devices (SM-A032F, Pixel 10a, HD1903 — "Installed on
  3 devices"); the owner check is done (verdicts „it is done"), #244 CLOSED.
  Non-blocking remaining point for a follow-up wave: the share fallback tests pin
  only the tint, not the `ic_share` glyph itself.

## #235 — design process: "warm" chosen, C wave AND warm wave delivered (2026-12-03)

- **Issues:** epic #235 with sub-issues #236 (CLOSED — 7 baseline screenshots
  from A03, `535b6ef`), #237 (CLOSED — matrix + dossier + owner choice "warm";
  with transparency correction: the dossier came from a model WITHOUT
  image input — the choice holds because the owner saw it himself), #238 (CLOSED
  2026-12-12 after owner verdict on OnePlus 7T; implemented `a57a8cd` — central palette roles
  `surface`/`surface_card`/`card_outline`/`accent_red`/`accent_on_red`,
  Workbench cards as stacked ShapeDrawables without wrapper ViewGroup (the
  #239 height arithmetic remains intact), red language pills, night twin with
  #D32F2F instead of pulse red #FF1744 — white-on-#FF1744 = 3.85:1 < 4.5 gate;
  contrast audit worst 4.92/4.98, `SurfacePaletteContrastTest` pins),
  #242 (OPEN — next: wrap spinner + ✦ spaceship 90° CW). Plus:
  #239/#240 (CLOSED 2026-12-12 after owner verdict on 7T; implemented
  `2632ccc`, their contract lived on in sandwich #249/#270): collapsed ~5
  scrollable, non-editable lines (`WorkbenchRawHeights.collapsedCapPx`,
  one-line preview DELETED), expanded #232 cap via
  `fixedRowsPx` (excludes raw scroller AND polished — a long
  polished text never uncaps raw), root = `StableScrollView`
  (`requestChildRectangleOnScreen` → false, the page scrolls only via
  user touch; caret follow inside via #232 layout-change hook);
  `WorkbenchRawContractTest` pins the contract). #241 (CLOSED —
  `docs/IDEAS.md`, `d43e49d`).
- **Both builds were in-place on the A03** (2632ccc 22:04, a57a8cd from the
  subagent; keyboard default + uimode reset). **Owner check
  2026-12-12 on the OnePlus 7T (release `15ee569`): all three passed**
  ("they all pass") — the 4-point checklists stand in the issue comments
  of #238/#239/#240; the remaining redesign runs via #235.
- **Image reading rule (from the #237 correction):** GLM-Flash instances have
  NO image input — never claim image content as observed; visual
  verification = script measurement (contrast audit) or owner look.

## #226 — the banner is deleted; leftovers never announce themselves (2026-11-29, implemented `bd63136` — CLOSED 2026-12-12 in the collective verdict)

- **The banner views/strings/tests are GONE** (`workbench_recovery`, `recovery_banner`,
  `recovery_banner_tap_to_open`, `recovery_started`, the drawable, `WorkbenchRecoveryBannerTest`,
  `newestLeftoverIndex`); the layout order test (#191 rule) applies without the banner stage.
  The following #185/#188/#191 sections describe historical states — everywhere where
  "banner" stands, this applies: **deleted, #226**; the auto path is silent (no pre-toast,
  no outcome toast, `Outcome.manual`); the first recovery trigger is process start
  (`PolishedRecognitionApp.startBackgroundRecovery`, same `autoAttempted` set);
  a blocked replay failure stands in `session.json` (`lastReplayFailure`) and the
  when-line prefers it over the class reason. The full decision:
  [decisions/session-lifecycle.md](../decisions/session-lifecycle.md) (2026-11-29, #226).

## #219 wave (2026-11-28): zombie pruning in the scan, reason-aware hint, the toast strip overlay — superseded by #333

- **Zombie pruning in the scan:** `scanLeftovers()` deletes a COMPLETED journal session
  without stored text (`RecoveryRestore.textOf(records).isBlank()`) instead of only
  hiding it — it cannot be restored and cannot be run again
  (the COMPLETED path is restore) and would keep burdening banner/page navigation.
  Log line `prune: zombie session …` under the tag `WorkbenchActivity`; the
  live-take filter runs BEFORE pruning, COMPLETED-with-text and Interrupted remain,
  a failed delete keeps the page.
- **Reason-aware hint:** the when-line names the concrete reason; the hint is
  action guidance — COMPLETED reads `workbench_leftover_hint_completed`
  („Transcribed — restore the text, share the audio, or dismiss."), the failure kinds
  keep the old hint.
- **The earlier toast overlay (superseded by #333):** the Workbench host no longer renders the
  recovery toasts (recovery start, reconnect, ...) itself — since #333 all
  toasts are Android system toasts at the system default location; host, policy and colours are
  deleted. Details of the old mechanics: [state/ime-field.md](ime-field.md) (#219/#222).

### #213 icon wave (2026-11-26, `b5cefbd`): borderless, larger icons, tooltips, header space-around

- **What:** owner wishes for the same #213 look wave: (1) the polish button
  should become icon-only — text and border gone, (2) trash/promote/copy
  should be drawn larger without their own box, like the
  IME buttons, (3) all Workbench buttons should support long press with help text,
  (4) since border/background drop away, drawn larger.
- **Cause of the "box":** the Workbench `ImageButton`s never declared an
  `android:background` — the visible border came from the **default**
  background of the ImageButton style under `Theme.DeviceDefault`. The
  AppButton polish buttons also carried the 1dp border.
- **Fix:** the new shared style `WorkbenchIconButton` in `themes.xml` —
  `?android:attr/selectableItemBackgroundBorderless` (the IME pattern,
  transparent up to touch, therefore night-mode-clean), **48dp** touch area,
  icon drawn via `scaleX/scaleY 1.5` (exactly the IME pattern). Applies to
  ALL Workbench icon buttons: header (◀ ⚙ ＋ ▶), polish ×2, trash,
  promote, 3× copy, copy raw.
- **Polish icon-only:** `Button` + AppButton + text + `drawableEnd` →
  text-less `ImageButton` with `ic_polish`, `workbench_polish` is now
  contentDescription **and** tooltip. The in-flight state („Polishing…")
  no longer stands in the text, but dims the icon (`alpha 0.4`, constant
  `POLISHING_ALPHA`); `workbench_polishing` string removed. The
  extra tooltip comes natively: `android:tooltipText` on every icon button
  (API 26+, min SDK 29 — the tooltip shows the bubble on long press
  and does NOT trigger the action), text = the respective
  contentDescription resource.
- **Header space-around:** the five header children sit in equal
  weight slots (`0dp` + `weight 1`, content centred) — even
  spacing around every element, the position label centred in the slot.
- **Tests:** `WorkbenchLayoutPolicyTest` — the old rule "ImageButton without
  `android:background`" became the pin rule "every ImageButton carries the
  WorkbenchIconButton style + tooltip"; the collector now also reads
  element texts, so the style itself is pinned in `themes.xml`
  (borderless, 48dp, 1.5×, centerInside). New: header space-around pin.
  `WorkbenchActivityTest` — the two "Polishing…"/"Polish" text assertions
  became alpha pins (0.4 in flight, 1.0 afterwards). `:app` suite + lint
  green, release installed on BOTH devices (OnePlus `f6de166c` 11:15,
  Samsung `R7SRB06XF5K` 11:16, in-place).
- **Owner check (this wave):** (1) no box around trash/promote/
  copy/polish in both modes, (2) the icons read larger, (3) long
  press on every icon shows the bubble without triggering the action,
  (4) the header distributes evenly, (5) running polish dims the
  star.

## #213 — polished zone: actions in the summary row, bottom only copy (2026-11-26, implemented — #213 closed; CORRECTION wave `63e2a52`)

- **What:** owner wish: one row less in the Workbench UI. The
  polished summary row now carries **chevron · "Polished" · trash ·
  promote · copy** (exactly this order); the previous own
  promote+trash row above the summary (`workbench_actions_b` with
  48dp icons) is gone. Under the read-only polished field stands **only the
  copy icon** (`workbench_copy_polished_bottom`, 40dp) — the zone-C ids
  `workbench_promote_c`/`workbench_clear_polished_c` are removed from the
  resources as tested (`getIdentifier == 0`).
- **Ids kept:** `workbench_promote_b`/`workbench_clear_polished_b` only moved
  (into the summary row, 40dp) — the activity logic stayed with the
  known ids. Only the bottom copy button is new: the same
  `deliver(polished)` path as `workbench_copy_polished`, the same
  enable policy (`actions.copyPolished`).
- **Buttons:** all text buttons of the app now carry `@style/AppButton`
  (`app_button_bg`: 1dp border in `textColorSecondary`, 6dp corners, ripple,
  theme attributes only); the polish buttons switched to `drawableEnd`
  (text then icon). Rule in CONVENTIONS.md "AppButton".
- **Tests:** `WorkbenchLayoutPolicyTest` — zone pin new (zone C only copy,
  the _c_ ids forbidden), summary row pin (chevron · label · trash ·
  promote · copy); `WorkbenchActivityTest` — bottom copy delivers the same
  text as the summary row, bottom-bar-holds-only-copy pin. Suite + lint
  green, release installed on the OnePlus (`f6de166c`); Samsung (A032F)
  was not attached.
- **Owner check (part 1 of #213):** the summary row reads
  chevron · polished · 🗑 · ↑ · ⧉ in this order, one row less
  than before; under the polished field only ⧉ with the same effect; the
  polish buttons are visibly framed with slightly rounded corners, icon
  AFTER the text. (The red IME is part 2, see state/ime-field.md.)

### #213 correction (2026-11-26, `63e2a52`): cursor + button padding

- **Cursor finding:** dictation into the raw field — after inserting, the
  cursor stood at the START of the field. Cause NOT the IME (its terminal path
  leaves the cursor correctly at the end of the inserted text), but the Workbench:
  `onTranscriptArrived` rewrote the (identical) text via `setText`,
  which resets the selection to 0.
- **Fix:** `writeRaw(text)` — an UNCHANGED text is no longer set
  (selection stays where the IME left it), a CHANGED rewrite
  places the selection at the end of the new text. Used in `showRaw`
  and in the `rewriteFields` block of `reload()`. Two new pins in
  `WorkbenchActivityTest` (cursor stays at the end; rewrite → end).
- **Button padding finding:** the polish buttons had much vertical,
  zero horizontal padding — the 24dp icon protruded the 14sp font
  (centred → air top/bottom), horizontally the text stuck to the border
  (the shape drawable has no padding, the AppButton style sets none).
- **Fix:** `AppButton` explicitly sets 4dp padding on ALL four sides +
  `includeFontPadding=false`; `ic_polish` shrinks to 16dp intrinsically
  (used only in the two polish buttons). Border-to-content reads
  evenly all around now.
- **Addendum (superseded by #314 follow-up, 2026-12-21):** the 4dp padding rule is
  replaced by branch A — `AppButton` now sets `minWidth=0dp` + `minHeight=0dp`
  (overriding the platform minima 88dp/48dp) and **12dp** padding on all four
  sides; `includeFontPadding=false` stays, `app_button_bg.xml` unchanged. The
  four Workbench leftover action buttons remain the documented exception without
  `AppButton` (`?android:attr/buttonBarButtonStyle` in the `buttonBarStyle` row,
  #191); `ui/AppButtonPolicyTest.kt` pins both.

## #210 — rotation preserves the shown page; no new dictation (2026-11-25, implemented — CLOSED 2026-12-12, owner verdict on 7T: „das mit der rotation passt")

- **What:** owner finding: dictate into a Workbench edit, then rotate —
  the resume/rebind created a NEW dictation instead of continuing the edit.
- **Cause:** the Workbench activity loses its page state on
  rotation (no `configChanges` in the manifest ⇒ recreation). `index`,
  `currentId`, `currentSession`, `composeRaw`, `composePolished` were
  instance fields without `onSaveInstanceState`; freshly created
  `currentSelection()` fell back to the empty ring ⇒ compose slot ⇒ the
  auto-resumed take got `pendingTarget = NEW` ⇒ `store.append`.
- **Fix (`246a22b`):** (1) `onSaveInstanceState` + `restore()` in `onCreate`
  — index, ids, session and the compose drafts; the first `reload` follows
  a `pendingReloadSelection` (id-based, the usual selection rule —
  a default `currentSelection()` reads the still empty ring). (2) Self-heal
  in `onResume`: if the controller is already RECORDING at attach (the IME
  resumed BEFORE the new instance hung its secondary listener — the
  `StateChanged` event is gone), `onRecordingStarted()` runs explicitly —
  **after** `reload()`, because it reads the filled ring.
- **Tests:** +2 `WorkbenchActivityTest` (`a rotation restores the shown
  stored page` via `saveInstanceState`+`create(bundle)`; `a take already
  recording at attach targets the restored page` — controller on RECORDING before the
  rebuild, store must hit RAW_EDIT on `onTranscriptArrived`, never append). Suite **771 green** (forced), lint 0, release on
  the OnePlus installed. No version bump.
- **Owner check (part 1 of #210):** dictate into a stored edit →
  rotate → the same page remains under the user (`n / m` unchanged),
  the dictation lands in the edit, no new ring entry.
- The cold-start fallback (process death, no bundle ⇒ compose slot) remains
  deliberately and is pinned by the test `a rotated screen starts on a fresh
  compose slot …`.

## #209 — collapse chevrons: from 22sp glyph to 32dp drawable (2026-11-25/26, CLOSED — owner verdict)

- **What:** owner feedback: „the arrows to collapse the raw and polished field
  are visually way too small" — the #189 glyphs (`▾`/`▸` as text) stood
  at 14sp in secondary colour and read as decoration, not as a control.
- **First fix (`4bd3f19`):** glyphs to **22sp**; the owner judged on
  2026-11-26: „besser geworden, aber noch immer zu klein".
- **Second fix (`f2847f5` + `1d9b1b4`, the documented drawable follow-up):** both
  chevron TextViews are now **`ic_chevron_down` ImageViews**
  (`?android:attr/textColorSecondary` tint; the drawable points down,
  collapsed it rotates −90° to the right — the glyph constants
  `CHEVRON_OPEN`/`CHEVRON_CLOSED` are removed). Per owner wish "one
  step larger", both stand at **32dp** (first step was 24dp).
  `WorkbenchLayoutPolicyTest` pins ImageView + `ic_chevron_down` +
  `>= 32dp`. Suite forced green, `lintDebug` 0, release on both
  devices installed (gradle + explicit `adb install -r`). No
  version bump. **Owner nodded off on 2026-11-26 — issue closed.**
- **If it ever seems too small again:** pure size bump (40dp+), no
  return to glyphs.

## #208 — promote empties polished; the MRU ring stays; only ＋ creates (2026-11-25, CLOSED — owner verdict „the functionality is good now")

- **What:** two owner device findings: (1) after promoting, RAW **and**
  polished held the same text („same topic in one translation or the other" when
  paging with ◀), (2) „promote/edit/polish cause a new dictation in the mru ring".
- **Promote is a move (stays):** `replaceRawWithPolished` empties the
  polished slot (`copy(raw = polished, polished = null)`), strict no-op at
  `raw == polished`; compose path empties `composePolished`; the stored path
  shows the emptied field immediately (`showPolished("")` — the bug in the
  first wave was exactly the missing show, `syncPositions` never rewrites fields). After promoting both promote buttons are disabled.
- **Intermediate state, taken back:** `a7c7d89` put the ring on
  creation order (`createdAtMs`, no touch bump, `updatedAtMs` deleted).
  Owner correction: „the ring order should not have been changed … edit SHALL
  promote to youngest" — the MRU jump was intended. `11e5b56` restores
  `updatedAtMs` as MRU key (bump on change, display + eviction,
  edits protect again against eviction); the legacy request
  (file without stamp → `createdAtMs`) also covers the files of the
  intermediate state.
- **The clarified invariant:** only the ＋ icon (or the compose materiali-
  sation) creates a dictation — promote/edit/polish/◀/▶/⚙ never. All
  `append` places checked; pinned by a new store test
  (ring size + ids unchanged).
- **Tests:** 766 `:app` tests green, `lintDebug` 0, release on the OnePlus
  installed. No version bump.
- **Owner check:** promote → polished field empty, both promote buttons
  disabled; edit/polish an old dictation → it jumps to the ring end
  (`n / m` becomes the youngest position) WITHOUT a new entry arising.

## #202/#203 — a RAW edit is saved while typing, polish commits first (2026-11-24, shipped)

- **What:** the owner edited RAW and pressed polish immediately — the result hung on the old text and the reload reset the edit; „wirkt, als ob Editieren nicht funktioniert". Cause was not a field but a commit error: `commitEdits()` ran only on field loss/pause/navigation, but a button click does not shift focus in touch mode.
- **Fix:** (a) `persistRawDraft` with 500-ms debounce from the TextWatcher writes the draft via `DictationStore.updateRaw` — without touching `shownRaw` (D11b delivery stays) and without re-merging the ring (no jumping page); (b) `polishCurrent()` starts with `commitEdits()`.
- **Discarded:** disk button above/below RAW (owner suggestion in the issue) — the policy is implicit saving.
- **Tests:** 1035 → 1037; both new tests (`WorkbenchActivityTest`) were red against the old production file (`git stash`), afterwards green. `lintDebug` clean, `assembleRelease` green. No version bump.

## #189 — sections collapse again, up arrow, bin at the bottom (2026-11-24, shipped)

- **What:** the owner missed the RAW accordion from #173 („wie HTML summary/details") that #178 had replaced; the promote arrow (Material `publish`, line + arrow **downwards**) pointed the wrong way for "polished up into RAW"; the bin sat in zone B (under RAW) instead of in the lowest bar under polished; polished could not be collapsed at all.
- **Accordion:** both label rows are `<summary>` again (chevron `▾`/`▸` · label · copy button) with a one-line, ellipsised preview (`*_preview`) in the collapsed state. The state lives **one visit long** (not persisted, not in `savedInstanceState`); `setSectionExpanded` is *changed* only by a tap, `updateChrome()` refreshes chevron/preview only after content.
- **IME protection (the one new rule):** a collapsed field has no input connection — the insert would be lost. Therefore `onRecordingStarted()` opens RAW, as do `newEntry()` and entry (`onResume`, D15 contract: keyboard up on entry).
- **Icon:** `ic_promote` is now `vertical_align_top` (line at top, arrow up) — exactly the mirror image of the old `publish`.
- **Zones B and C are identical** (owner decision): `workbench_promote_{b,c}` + `workbench_clear_polished_{b,c}`, same alignment; the bin therefore stands in the bottom bar under polished.
- **Verification:** 1037 → **1043** tests (`:app` 675 → 681), `lintDebug` clean (two real lint findings fixed en route: `UseKtx` wants `isVisible`, `RtlSymmetry` wants `paddingStart` next to the chevron `paddingEnd`), `assembleRelease` green, pre-push. No version bump.
- **Tests:** `WorkbenchLayoutPolicyTest` inverted (instead of "accordion is gone" now "both sections are summary-like and their fields lie below"), new test "the two action rows are identical" (SAX collector now tracks parent indices, `childrenOf(id)`), `WorkbenchActivityTest` +5 (RAW collapse/expand + preview, polished tab toggles only polished, empty section without preview, recording start opens RAW, bin in zone C). No version bump.

**#192 shipped 2026-11-23, amended the same day** (a pause belongs to one app — same app continues, another salvages; see DECISIONS): the owner's two follow-ups are in. (1) **One no-take bar at `0:00`**: `State.IDLE` renders the parked shape always — Send disabled, ↺ live as "New take", the timer visible and pinned to `0:00` — and a ↺ tap starts a take in fresh idle too (it used to require the park flag, i.e. a live control without an effect). **#201/#204 (2026-11-24) removed its stage line**: the bar is a plain pause at `0:00`, no sentence explains the ↺. (2) **A cancel only destroys what it can hand over**: `FragmentTranscriber.peek()` / `VoiceSessionController.salvageableText()` are non-destructive reads, and the foreign-app `FRESH_START` keeps a PAUSED take with buffered audio but no transcripts instead of cancelling it into silence (`pause cause=foreign-app kept=audio-without-transcripts pausedMs=…` in `ime-lifecycle.log`). **Device-verified by the owner on `f6de166c` and CLOSED 2026-11-24** — the whole pause matrix works (same app continues, another app salvages, X continues after minutes, hiding while RECORDING stops the mic, fresh `0:00` bar whose ↺ starts a take). One acceptance item was **replaced, not implemented**: the post-send bar need not be distinguishable from a paused one, because the owner never wanted that state (2026-11-24, answer "A") — since #201/#204 a bar with nothing buffered is a plain pause at `0:00` with no sentence, and the park flag only suppresses the auto-start.

**#191 shipped 2026-11-23** (device finding: on an incomplete dictation the four actions sat at the very bottom, so the owner paged 1/3 · 2/3 · 3/3 before finding Retry STT): they now sit directly under the when-line, and the banner is an accent bar under the header reading `<n> incomplete dictation(s) · <newest stamp> — tap to open`, still GONE at zero and still jumping to the newest leftover page. No automatic page change.

**#118 Phase C shipped and the issue closed 2026-11-23** (the rebind storm's UI churn): `service/RebindChurn` coalesces the four per-cycle works — the render (over a `UiSignature` of `state`/`postSendParked`/`llmForcedOff`), the notification text, the microphone FGS assert (now per instance, so one storm does not re-enter `startForeground`) and the breathing animation, whose cancel+recreate was the most visible churn (the phase jumped back on every cycle). Nothing about text insertion changed. Measured in the existing stream: every `onStartInputView` line in `ime-lifecycle.log` now ends in `churn=render:<r> fgs:<f> notify:<n> breath:<b>` and reports the interval that just ended, so an identical repeat reads all zeros. **#118 Phase B is no longer pending work: it is superseded by #190's terminal classification `MISMATCH` + before-window guard** (the raw-rescue half shipped in #186). Owner check: rotate while dictating and read one `churn=` line.

## #188 — incomplete dictations are pages of the Workbench ring (2026-11-22, shipped)

- **What:** #185 kept the audio and gave it a screen — but that screen was a second list over the same question ("what is still waiting?"), reachable only through a banner, with its own rows, its own empty state and its own copy of the restore/share code. The ring and the leftovers were two places a dictation could be.
- **Merged ring (`ui/WorkbenchPage`, pure):** `WorkbenchPage` is `Stored(dictation)` or `Leftover(SessionSummary, hasAudio)`; `WorkbenchPages.merge` orders ascending by the page's last change — `updatedAtMs` for stored, `startedAtMs` for a leftover, an undated leftover LAST, ties by id/sessionId (total order) — so the last element is "newest", the direction `DictationStore.loadAll()` already had. No store schema change, no second source of truth: a page is a view over `DictationStore` (text) and `FragmentJournal` (audio).
- **A leftover page has no text.** Raw is empty, `isEnabled`/`isFocusable` false; `DictationTarget` is `NEW` there, so a delivered transcript APPENDS a dictation (the field cannot take focus, so the IME never commits into it). The empty hint reads "Not transcribed yet — Retry STT or start a new dictation".
- **The when-line (`ui/WorkbenchStamp`, pure):** `HH:mm` same local day, `EEE HH:mm` ≤ 7 local days, `d MMM` (+ `yyyy` when the year differs); local DATES decide the tier (a DST night stays one day), 24-hour time, names from the locale. A leftover continues the same line with `seconds · fragments · reason` (`workbench_leftover_detail` + `RecoveryReason`).
- **The four actions moved onto the page:** Retry STT (`RecoveryCoordinator.startManual`, seam `retryRunner` for the tests), Restore text, Share audio, Dismiss — enablement unchanged from `RecoveryActions.enabled(completed, hasAudio, busy, providerConfigured)`. `recovery/RecoveryRestore` (store → verify → journal delete, `Target` interface) and `recovery/RecoveryShare` (`files` + `intent`: SEND / SEND_MULTIPLE / `null`, read grant, authority `<pkg>.recovery`) are the extracted contracts, so the screen is not a second copy.
- **Retired:** the #185 screen, `activity_recovery.xml`, `item_recovery.xml`, its manifest entry, `ContrastMatrix.SCREEN_RECOVERY` and its 4 tests (each assertion carried into `WorkbenchActivityTest`). `RecoveryCoordinator.onFinished` has exactly ONE owner now; after a run whose session disappeared the Workbench selects the newest stored page (the "moved to the top" effect).
- **Banner:** `<n> incomplete dictation(s) · <stamp of the newest>`, GONE at 0, tap jumps to `WorkbenchPages.newestLeftoverIndex`. The auto-run and its pre-request Toast are unchanged.
- **Strings/help drift fixed en route:** the eight strings only the deleted screen used are gone; `docs/help.html` described "a list you open" — it now describes the page, Retry STT and the never-aged-away rule.
- **Tests:** 932 → **962** (`:app` 580 → 610: `WorkbenchPageTest` 6, `WorkbenchStampTest` 8, `RecoveryRestoreTest` 4, `RecoveryShareTest` 4, `WorkbenchActivityTest` +10, `WorkbenchRecoveryBannerTest` 2 → 3, minus the screen's 4). No version bump.
- **Not verified:** every device criterion (jump on a real screen, share to a real chooser, a restored text landing under the thumb) — owner checks in HANDOFF.md.


## #185 — the recovery UI: the leftovers become visible and actionable (2026-11-21, shipped)

- **Was:** #182 kept the audio, #183 classified the failure, #184 made a retry idempotent — but nothing in the app could SHOW an unfinished dictation, and the only notice was the one-shot IME Toast. The recovery contract existed on disk and had no user surface.
- **Session state in `session.json` (owner idea: a marker in the bundle):** `completedAtMs` (written by `stopAndTranscribe`'s success branch immediately before the existing delete — NOT reordered, #138 is load-bearing), `dismissedAtMs`/`dismissReason`. Unfinished = neither marker. A marker-less session whose records are ALL `DONE` also counts as completed — nothing is left to send, so the honest action is restore. `recoverableSessions()` returns both kinds (newest first) with count/duration/bytes and the failure class of the LOWEST incomplete fragment; a marker-only dir (crash before the first record) is debris and never listed.
- **Dismissal:** `markDismissed` writes the reason FIRST, then deletes every other file — the `session.json` tombstone stays (`no silent drops`). Tombstones are capped by COUNT (`MAX_TOMBSTONES` = 50, newest win) inside `prune` and never consume the 256-MB audio cap.
- **Re-run (`JournalReplay`, `:core`):** replays ONLY the fragments without a stored transcript, splices the stored `DONE` text in index order. Each request is the journal's own composed upload (byte-identical), the RECORDED prompt, `session_id`/`fragment_index` unchanged (the `attempt` counter restarts at 1 — the dedupe identity is the pair); echo trimmed by the newly extracted pure `EchoTrim` (the live worker delegates to it now) against the previous stored transcript, `LoopGuard` on a forced seam, the #117 400-without-prompt fallback. *(Superseded by #346: the runner's prompt rung; `JournalReplay` only reads `promptRefused`.)* Stops at the FIRST failure (`markFailed` with class + HTTP code); every `DONE` flip is durable, so a cancelled run resumes. `beforeFragment` is a suspend gate.
- **Auto-recovery on Workbench entry (`RecoveryCoordinator`):** scan → banner (GONE at 0) → Toast BEFORE the first request → run. Only `TRANSIENT`/interrupted sessions are retried (`RecoveryReason.autoRetryable`); a dead token, a protocol problem or a rejected request stay for the list. One run at a time, one AUTO attempt per session per PROCESS (`autoAttempted`; no persisted backoff — a restart is a new chance), and the run yields at every fragment boundary while the controller is RECORDING/PROCESSING so the live path keeps the provider.
- **Result path:** STT text → `finishTranscription` with the CURRENT settings (raw/LLM/wrap) → append to `DictationStore` → verify → `markCompleted` → `deleteSession`. A failed polish stores the RAW text; a failed store keeps the journal. Never the other way round.
- **Screen (a separate pending-transcriptions screen — retired by #188):** rows(time · seconds · fragments · reason) with Re-run / Restore-text / Share / Dismiss; enablement from pure `ui/RecoveryActions`, reasons from `recovery/RecoveryReason`; dismissal asks via `AlertDialog`; the empty state has no dead UI. Platform Views only, theme attributes only, and the screen joined `ContrastMatrix` (`SCREEN_RECOVERY`).
- **Share (`recovery/RecoveryAudio`):** a WAV session becomes ONE reconstructed file (pre-rolls cut at 32 bytes/ms, `WavReader`/`WavWriter`) in `cacheDir/recovery-share/`; an OGG session shares its pieces (no decoder on device). New `FileProvider` (`<pkg>.recovery`, `res/xml/recovery_paths.xml`).
- **Tests:** 840 → **902** (`:core` 270: `EchoTrimTest` 10, `JournalReplayTest` 13, `FragmentJournalTest` +14; `:app` 577: `RecoveryActionsTest` 5, `RecoveryReasonTest` 4, `RecoveryAudioTest` 5, `RecoveryCoordinatorTest` 8, the screen's own 4, `WorkbenchRecoveryBannerTest` 2). No version bump.
- **Docs drift fixed en route:** `docs/help.html` still said Polished is editable (contradiction since #178) and called the polish button "Re-polish" — corrected in the same commit.
- **Not verified:** every device criterion (force-stop leftover, airplane-mode auto-recovery, share on a real chooser, tombstone across a restart) — claw has no device; owner checks in HANDOFF.md.

## #178 — the Workbench redesign (2026-11-20, shipped; children #179/#180/#181)

- **Store (#179):** `DictationStore.replaceRawWithPolished(id)` (raw = polished, the polished text stays, MRU bump only on a real change, `null` without polished text) and `clearPolished(id)` (polished = `null`, bump only on change). New pure `ui/WorkbenchActions.enabled(hasRaw, hasPolished, polishing, ringSize, onCompose)` → `Actions(polish, promote, clearPolished, copyRaw, copyPolished, prev, next, new)`; the Activity writes no enablement rule of its own.
- **Drawables (#181):** six new vectors `ic_arrow_left`, `ic_arrow_right`, `ic_add`, `ic_copy`, `ic_polish` (Material `auto_awesome`), `ic_promote` (Material `publish`); `ic_settings`/`ic_delete_outline` reused; no tint inside the drawable (`fillColor #FF000000` only), the tint comes from the layout.
- **Layout (#180):** icon header only (◀ · position label · ⚙ · ＋ · ▶), three action zones (A above Raw, B between Raw and Polished, C below Polished), two polish sites (`workbench_polish_a`/`_b`) sharing one per-visit language, `workbench_polished` as a read-only `TextView`, the #173 accordion machinery removed, `DictationTarget` reduced to `NEW`/`RAW_EDIT`, promote/clear only through the store.
- **Regression fixed in `1cf992c`:** with exactly one stored dictation both arrows were dead and the card was unreachable from the compose slot; now `prev/next = ringSize >= 1` on the compose slot and `>= 2` on a stored card (a one-entry wrap would be a self-loop).
- **Tests:** `WorkbenchActionsTest` new; store and layout tests adjusted. No version bump.

## #176 — the Workbench polishes only when asked (2026-11-20, shipped)

- **Trigger:** the owner's own flow ("dictated, sent, done, hide the keyboard with the system button") made the Workbench's automation look wrong: Auto LLM rewrote the Raw text on field-leave — the very text being redacted — and duplicated Re-polish as a second trigger with the state rule "once per field-leave, only while Polished is empty".
- **Removed:** `activity_workbench.xml` checkbox, `workbench_auto_llm` string, `SettingsStore.workbenchAutoLlm` + `WORKBENCH_AUTO_LLM_KEY` (no migration), `WorkbenchActivity`'s `autoLlmCheckbox`/`silenceAutoLlm`/`onAutoLlmChanged`, the `onFieldLeft` auto-polish block and the auto-polish after a delivered dictation.
- **Unchanged:** dictations are raw inside our own app (#168 gives the IME no LLM toggle there), `TranscriptionPipeline.polish` stays the only polish call and is driven by Re-polish with the per-dictation language, a raw edit discards the polished slot silently.
- **Tests:** four Auto-LLM tests deleted; `a delivery never polishes on its own — a raw edit empties the polished slot` replaces the old "with auto-llm off" branch test. Docs: help page, ARCHITECTURE workbench row, CONVENTIONS "only polish site" bullet, DOMAIN vocabulary via a new Re-polish row, plus the DECISIONS entry superseding #171 (D8) / #173 (decision 9).
- **Verification:** `test` + `lintDebug` + `assembleRelease` green; pre-push green. No version bump.
