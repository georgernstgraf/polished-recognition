---
type: State
title: Project State — Session Lifecycle
description: Pause/resume/cancel, auto-start, rotation resilience, the journal and recovery.
tags: [knowledge, state, session-lifecycle]
generated: { by: opencode/knowledge-persistence, at: 2027-01-01T21:15:00Z }
verified: { by: opencode/knowledge-persistence, at: 2027-01-01T21:15:00Z }
sources: ["#343", "#233", "#230", "#226", "#225", "#219", "#217"]
status: stable
---

# Project State — Session Lifecycle

## #375 — leftovers heal by themselves: event-driven healer, 60-s real-request pacing, rotation, no manual Retry STT (2027-01-01, implemented; owner device check 2027-01-02 returned three findings → fix round 1 implemented, re-check pending)

Detailed decision record: [decisions/session-lifecycle.md](../decisions/session-lifecycle.md) (2027-01-01 #375, amended 2027-01-02 fix round 1).

- **Fix round 1 (2027-01-02, owner device check):** (1) **Un-wedged the healer.** The `beforeFragment` yield gate (`PolishedRecognitionApp.journalReplay`) is now `recovery/LivePathGate` — same 250-ms poll while the controller is RECORDING/PROCESSING, with a **30-s deadline** (`DEFAULT_DEADLINE_MS`, injectable `now`/`sleep` for frozen-clock tests); on the deadline it throws `LivePathBusyAfterDeadline`. `JournalReplay.replay` catches a `beforeFragment` exception (rethrows `CancellationException`) and maps it to `ReplayBlocked` (cause carried): zero requests, journal untouched, `RecoveryCoordinator` records a BLOCKED failure (`realRequest = false` → pacing untouched), the run ends and `running` resets — the session is retried on the next wake. `RecoveryCoordinator` gained `@Volatile var runStartedAtMs: Long?` (set in `start()` with `runIds`, cleared in the `finally`; injectable `now`). `PolishedRecognitionApp.wakeRecovery`'s in-flight branch logs the truth: `recovery wake trigger=$trigger skipped: run in flight since=$since` (the old hardcoded `candidates=0 started=false` is gone) plus a `Log.w` wedge hint (`possible wedge`) when the run is older than 10 minutes. (2) **Reconnect edge tracks the GLOBAL predicate.** `AndroidReconnectMonitor` registers BOTH `registerDefaultNetworkCallback` AND `registerNetworkCallback(NetworkRequest … NET_CAPABILITY_INTERNET)`; every callback path (`onCapabilitiesChanged`, `onAvailable`, `onLost` on either registration) re-evaluates `status.isValidated()` (the #343 global read) and fires only on its false→true edge; `onLost` recomputes the global read instead of clearing blindly; `start()` seeds from the global read (arms false in airplane mode with a stale VPN); `stop()` unregisters both (idempotent, exceptions swallowed). Fixes the always-on-VPN swallowed edge. (3) **Ring cap** now dictations-only — see [workbench](workbench.md) ("#375 fix round 1"). (4) **REASON_FIFO_EVICTED** has no production writer any more; the constant stays in `FragmentJournal` as the persisted tombstone vocabulary (no `RecoveryReason` mapping exists).
- **Fix round 2 (2027-01-02, code review B2):** a busy-gate block (`LivePathBusyAfterDeadline` → `ReplayBlocked` with that cause) is kept OUT of the session's sticky `lastReplayFailure`: `Single.Failed.livePathBusy` (cause-chain check `isLivePathBusy()`) makes the coordinator skip `markReplayFailure` — the healer never tried the session, so the status block keeps showing the real reason (OFFLINE/AUTH); the attempt is still blocked/zero-request/pacing-free and the outcome Failure message still carries the gate text. Other blocked causes (missing journal audio, no provider config — #226) are recorded as before. Test: `RecoveryCoordinatorTest` +1 (busy gate leaves `lastReplayFailure` null and AUTH as the class reason; a later OFFLINE fragment failure resolves to OFFLINE; a later missing-audio block records its own message).
- **Tests fix round 1:** `LivePathGateTest` (new: idle/paused pass, yield until done, deadline throws at 30 s, clears-in-time never throws), `JournalReplayTest` +1 (throwing gate → `ReplayBlocked`, zero calls, PENDING record), `RecoveryCoordinatorTest` +2 (pinned PROCESSING controller → blocked failure at the deadline, `running` false, journal kept, pacing untouched, zero runner calls; `runStartedAtMs` published/cleared), `BackgroundRecoveryTriggerTest` +1 (source pin: honest in-flight log, no fake `candidates=0`, deadline gate wiring), `AndroidReconnectMonitorTest` rewritten (7: both callbacks registered/unregistered, stale-VPN no-fire, global predicate, airplane arming, VPN-default with unchanged caps + underlay validation fires once, repeat collapse, onLost recompute, seeded online no fire).

- **Core (`FragmentJournal`):** `SessionRecord.lastReplayAttemptAtMs` / `SessionSummary.lastReplayAttemptAtMs` (filled in `summaryOf`), new `markReplayAttempt(sessionId)` (`@Synchronized`, touches only the attempt stamp; old markers read `null`), `recoverableSessions()` sorted OLDEST-first (`SESSION_ORDER`: `startedAtMs` asc, undated last, tie by sessionId), `REASON_FIFO_EVICTED = "fifo_evicted"` beside `REASON_USER_DISCARDED` + corrected KDocs (`dismissReason`, the class "dismissed" bullet; since fix round 1 `REASON_FIFO_EVICTED` has no production writer, kept as tombstone vocabulary).
- **Policy:** `RecoveryReason.autoRetryable(kind) = kind != COMPLETED` (AUTH/BUDGET included). New `recovery/RecoveryPacing.kt`: `RecoveryPacing(now, spacingMs = 60_000)` (`mayAttemptRealRequest`/`recordFailedRealRequest`) and `RecoveryRequestPolicy.madeRealRequest(error)` (SttRequestException cause, class ≠ OFFLINE/LOCAL_NETWORK; `ReplayBlocked`/cause-less = no request).
- **Coordinator:** `autoAttempted` deleted; `realRequestFailed` `LinkedHashSet` (insertion order = recency; never a filter) orders never-failed oldest-first then real-failed least-recently-failed-first; `startAuto` refuses while running or while `!pacing.mayAttemptRealRequest()`; the run loop checks pacing before each session, calls `journal.markReplayAttempt(id)` before `replay()`, stops on a failed real request (`markRealRequestFailed` + `pacing.recordFailedRealRequest()`), continues on success and zero-request attempts; `Single.Failed.realRequest` (replay failures via the classifier, post-replay failures via `replayedCount > 0`); `runIds` (`activeRunSessionIds()`) published synchronously in `start()` before `scope.launch` and cleared in `finally` (N4); `storeDictation` seam; `startManual`, `Outcome.manual` deleted.
- **Triggers:** `PolishedRecognitionApp.wakeRecovery(trigger)` (`internal open`) is the ONE entry point; foreground = `ActivityLifecycleCallbacks` started-counter (0→1); IME `ime-bind` (`onStartInputView`), `ime-record` (`startIfPermitted`), `ime-kick` (`kickRecovery`); Workbench `workbench-rescan` (`recoverLeftovers`), `workbench-delivered` (`onCompletedEvent`, `partial == null && visible`, after `onTranscriptArrived`); service `service-delivered` (`wakeHealerAfterDelivery`, guard `partial == null`); IME `ime-delivered` (`handleCompletedSuccess`, `partial == null`, held delivery included). `startBackgroundRecovery`/`backgroundRecoveryStarted` deleted; `TestPolishedRecognitionApp` overrides `wakeRecovery` (records triggers; `wakeSuppressed = true` default → no super; `BackgroundRecoveryTriggerTest` sets it `false`).
- **Deleted:** `recovery/RecoveryShare.kt`, `recovery/RecoveryAudio.kt`, `RecoveryShareTest`, `RecoveryAudioTest`, the `.recovery` FileProvider + `res/xml/recovery_paths.xml`, strings `workbench_retry_stt`/`workbench_share_audio`/`workbench_dismiss_leftover`/`recovery_recovered`/`recovery_still_pending`/`recovery_failed`/`recovery_busy`/`recovery_dismiss_*`/`recovery_share_empty`/`recovery_chooser` (`recovery_cancel` and `recovery_failed_reason` stay).
- **Tests:** `FragmentJournalTest` (+5, oldest-first flipped), `RecoveryPacingTest` (new, pure), `RecoveryCoordinatorTest` (rewritten: oldest-first, liveness, rotation, pacing, zero-request, attempt stamp, run ids, FIFO exclusion), `RecoveryReasonTest`, `RecoveryActionsTest`, `BackgroundRecoveryTriggerTest` (rewritten: foreground counter + real run), `ToastTextPolicyTest`, IME/service trigger pins (`ImePauseEntryTest`, `ImeAutoStartGateTest`, `ImeCompletedHandoverTest`, `ImeHeldDeliveryTest`, `PolishedRecognitionServiceTest`).
- **Open:** owner device re-check after fix round 1 (the §8 checklist with point 7 REWRITTEN: unhealed leftovers stay until healed; dictations alone respect Keep last N; plus the three findings: no wedge after a stuck PROCESSING, reconnect edge under the always-on VPN, tap on the status block triggers a heal try-round).

## #343 — public-provider offline gate under an always-on VPN in airplane mode (2026-12-29, implemented, verified; owner device check PASSED 2027-01-01 — CLOSED; monitor per-callback predicate superseded 2027-01-02 by #375 fix round 1 — global predicate + underlay registration)

- **Was (measured in the #337 counter-probe on the Pixel 10a `68251JEA307489`):** the owner's always-on OpenVPN (`de.blinkt.openvpn`, network 101, `tun1`) stays the active default network in airplane mode and still reports `NET_CAPABILITY_VALIDATED`; `AndroidNetworkStatus.isValidated()` read only that flag, so the public-provider gate stayed open and the request left the device (DNS `UnknownHostException`, 3 `TRANSIENT` attempts, rescued) instead of being saved offline.
- **Code (commit `08f0e25`):** `NetworkGate.activeValidated(activeValidated, activeIsVpn, nonVpnValidatedInternet)` — validated non-VPN ⇒ online; validated VPN ⇒ only with a validated non-VPN underlay; unvalidated ⇒ offline; `shouldAttempt`/`reconnectFires`/`LocalNetworkGate` unchanged. `AndroidNetworkStatus` detects `TRANSPORT_VPN`, scans `allNetworks` (visibly justified `@Suppress("DEPRECATION")`) for a candidate `!=` active with `NET_CAPABILITY_INTERNET` + `NET_CAPABILITY_VALIDATED` and no `TRANSPORT_VPN`, and exposes `NetworkStatus.isValidated(network, capabilities)` (default delegates to `isValidated()`, `isValidated()` reuses it). `AndroidReconnectMonitor.onCapabilitiesChanged` calls that predicate instead of reading VALIDATED from the raw callback capabilities; `start()` still seeds from `status.isValidated()`, `onLost` still resets. `PolishedRecognitionApp` wiring unchanged (KDoc only); no new permission; `CONNECTED`/`NetworkInfo.isConnected()` never read.
- **Tests:** `NetworkGateTest` +5 (full `activeValidated` matrix, stale-VPN loopback/LAN bypass), `AndroidNetworkStatusTest` (9, Robolectric; one call-site `@Suppress("DEPRECATION")` on the `networkInfo()` helper only — `android.net.NetworkInfo` incl. `DetailedState`/`State` is deprecated in Android SDK 37 and Robolectric's non-deprecated `ShadowConnectivityManager.setActiveNetworkInfo`/`addNetwork` only accept that class, while `ShadowNetworkInfo.newInstance` uses the non-deprecated `State` overload; plus a second validated VPN network is pinned as not an underlay), `AndroidReconnectMonitorTest` (4, Robolectric + fake `NetworkStatus` overriding the per-event overload and recording its `network`/`capabilities` arguments, `ShadowConnectivityManager.setNetworkCallbacksEnabled(true)` / `networkCallbacks`); `LocalNetworkGateTest`, `SttRequestRunnerTest`, `TranscriptionPipelineTest`, `WorkbenchActivityTest` unchanged.
- **Docs:** [CONVENTIONS.md](../CONVENTIONS.md) (API Patterns), [ARCHITECTURE.md](../ARCHITECTURE.md) (`NetworkGate`/`AndroidNetworkStatus`/`ReconnectMonitor`), [DOMAIN.md](../DOMAIN.md) ("Offline session"), [decisions/session-lifecycle.md](../decisions/session-lifecycle.md) + [DECISIONS.md](../DECISIONS.md), [pitfalls/session-lifecycle.md](../pitfalls/session-lifecycle.md).
- **Closed (2027-01-01):** owner device check on the Pixel 10a `68251JEA307489` PASSED — all four tester-checklist checkpoints: VPN off + airplane + public target ⇒ immediate `OFFLINE`, no upload; VPN connected + airplane + public target (the bug path) ⇒ the same, zero requests; VPN + airplane + loopback `http://127.0.0.1:8178/v1/` ⇒ text delivered (#337 bypass unchanged); airplane off ⇒ public dictation works as before and the offline-saved dictations heal automatically. `docs/FEATURES.md` sentence added; `owner-verdict` removed, issue closed. No version bump, no release. Device note: the loopback server itself is a Termux whisper.cpp build that nothing auto-starts — it was down after a reboot and had to be restarted for checkpoint 3; start/control procedure in [pitfalls/device-lab.md](../pitfalls/device-lab.md) (2027-01-01 entry).

## #284 — Back from the Workbench starts no dictation: a one-shot bind gate (2026-12-12, `24871c9` — CLOSED, owner verdict "ist abgenommen, funktioniert")

- **What:** `WorkbenchActivity.onBackPressed()` arms the app-scoped marker
  `PolishedRecognitionApp.workbenchExitMs` as its first statement; the next
  IME bind reads it, checks `AutoStartPolicy.workbenchExitFresh`
  (`WORKBENCH_EXIT_WINDOW_MS = 2_000L`, inclusive boundary, sentinel `0`) and
  passes `suppressFreshStart` to `entryAction(...)` — then resets it to `0L` (one-shot).
  Only the `IDLE` branch becomes `NONE`; `PAUSED`/`RECORDING`/`PROCESSING` and the
  permission prelude are byte-identical. The `onStartInputView` trace line carries
  `workbenchExit=<bool>` (read before the reset).
- **Why:** with Back the owner correctly lands in Markor, the keyboard comes up
  — and it took a fresh take although he only wanted to insert. The
  issue body ("keine Tastatur") was outdated; `0c3b6ee` (window hide) remains
  correct but is not enough.
- **Not touched:** `ImeLeftoverPolicy`/#281 floor (Back without send = normal
  app switch), `scheduleProvisionalResume` (PAUSED only), the F5 message
  (hangs on `!hasMicPermission()`, a suppressed `NONE` with permission granted stays silent),
  `PolishedRecognitionService`, no manifest, no layout and no string change.
- **Tests:** `AutoStartPolicyTest` +4 (IDLE suppressed in both `sameTarget`,
  PAUSED unchanged, RECORDING/PROCESSING/permission unchanged,
  window boundaries 0/0/1999/2000/2001), new `ImeWorkbenchExitTest` (4 — real
  Activity Back → `NONE` + empty look + marker consumed; counter-check
  `FRESH_START` + `startIfPermitted` runs; expired window; PAUSED in
  own/foreign app), `WorkbenchActivityTest` pins the armed marker after
  Back in addition to the window hide.
- **Verification:** V1 targeted classes forced (161 tests, 0 failures), V2 full
  suite forced (1535 tests: app 1156, core 324, analyzer 55; 0 failures, 12
  skipped), V3 `lintDebug` "No issues found", V4 `assembleRelease` without a
  `w:` line.
- **Device check (2026-12-12, passed):** Markor → dictation → Workbench → Send →
  Back → bar empty/`0:00`/`Send` off/`↺` live; insertion works; `↺`
  deliberately starts; counter-check normal focus still starts; Back without send =
  normal app switch. Owner: "ist abgenommen, funktioniert." Issue
  closed.

## #281 — the flat 7-second rule: every sub-7-s take dies silently on an app switch (2026-12-12, `61d3c72` — owner device check pending, `owner-verdict`)

- **What:** `ImeLeftoverPolicy` now checks **one** floor —
  `pausedDurationMs < SHORT_TAKE_FLOOR_MS (7000)` → `CANCEL_BELOW_FLOOR`, **before**
  the #219 keep short-circuit and without `touched` (the parameter is removed from
  `decide(...)`). The IME branch calls `controller.cancel(silent = true)`
  and logs `cause=foreign-app cancelled-below-floor pausedMs=…`. From 7000 ms
  the #217/#219 matrix is byte-identical (Keep OFF → discard toast, Keep ON →
  text append or release into recovery).
- **Why:** the owner left a ~4-s take via app gesture and still saw the
  discard toast — the #233 rule ("untouched **and** < 3 s") was too narrow.
  The owner's instruction: every started take under 7 s is silently
  discarded on an app switch, in both Keep positions, data loss consciously accepted.
- **Silence is by construction (F5):** `cancel(silent = true)` skips
  `Event.CancelledWithTranscripts` (clipboard + `cancelled_dictation_saved`),
  the `stt-text` line remains; `cancel()` without the flag is byte-identical
  (trash, `onDestroy`, error paths).
- **Inert, not removed (F4):** `VoiceSessionController.markTouched()` /
  `touched` / `SessionMeta.touched` remain the take record
  (`VoiceSessionControllerTest` pins them), KDoc says "inert since #281".
- **F8 (owner):** `cross_app_keep_hint` names the boundary and the silence
  below it; the label `cross_app_keep` is unchanged. Checked in the release artifact
  (V-C: `aapt2 dump strings` contains "seven seconds", the label
  unchanged).
- **Tests:** `ImeLeftoverPolicyTest` (6999 silent / 7000 old matrix, both
  Keep positions, 0 ms and the 2320-ms zombie silent), `ImePauseEntryTest`
  (default 7200, touched 1-s take **flipped** to silent discard,
  zombie token + notification emptiness), `VoiceSessionControllerTest` +1
  (silent cancel without salvage event).
- **Verification:** V5 targeted green (89 tests), V6 full suite forced green,
  `lintDebug` clean, `assembleRelease` without `w:` and without AAPT hint about
  `cross_app_keep_hint`. **Pending: the device checkpoints** (a) 4-s take silent,
  (b) ≥ 7 s Keep OFF → toast, (c) ≥ 7 s Keep ON → Workbench, (d) zombie silent,
  (h) the hint in Settings → Advanced — all in the owner's run, because both
  diagnostic devices were PIN-locked.

## #280 — the FGS notification dies with the take: explicit cancel + flag reset on dismissal (2026-12-12, `30d016c` — owner device check pending, `owner-verdict`)

- **What:** `PolishedVoiceInputIME.stopMicForeground()` and
  `PolishedRecognitionService.stopServiceForeground()` cancel their
  notification id (1002 or 1003) **explicitly** via the `NotificationManager`,
  after the `ServiceCompat.stopForeground(REMOVE)`; `onWindowHidden` sets, in the
  `dismisses` branch, additionally `foregroundAsserted = false`.
- **Why:** after Send (keyboard hidden, no take left) the owner saw
  "Processing voice input…" in the bar. Three mechanisms are compatible with
  the code and all end the same: (a) the PROCESSING text goes out as a
  simple `notify()` (#118 Phase C) and `stopForeground` only removes
  what the service holds as its **FGS notification**; (b) `requestHideSelf` (#277) takes
  the while-in-use types away from the service (#165: `FGS logic changed: [WIU changed] …
  New WIU:DENIED`), it is then de facto no longer a microphone FGS; (c)
  `foregroundAsserted` stayed `true` after the hide, the next
  `startMicForeground()` skipped the real assert and only posted the text
  (#165 "silent recording"). The fix is armed against all three: explicit,
  idempotent cancel **after** the release and a flag that no longer lies after a real
  dismissal. **None of these paths is reproduced on our devices**
  — the measurement below came out negative on both devices; the
  fix is therefore defensive, not proven.
- **Not changed (F1, plan review N1):** no rework of the PROCESSING branch to
  `startForeground`, no change to `RebindChurn`/`UiSignature` — the
  churn pin (`ImeRebindChurnTest` "an identical notification and foreground
  assert are skipped") remains unchanged; the FREEZE branch keeps `fgs:0`
  (#118 Phase C), the rotation storm never reaches the reset.
- **Tests:** `ImeRebindChurnTest` +2 — "a dismissal drops the foreground flag
  so the next take re-asserts" (fails without the reset: expects 2 asserts, is
  1 — verified by temporary removal of the line) and "processing then idle
  leaves no notification behind" (regression net; Robolectric cancels in
  `stopForeground` itself — and the device measurement did NOT confirm the
  mechanism, see below).
- **Verification:** V1 targeted green (30 tests), V2 full suite forced green,
  `lintDebug` clean, `assembleRelease` without `w:`.
- **The device measurement is NO LONGER pending — it was run on BOTH devices
  and came out NEGATIVE (2026-12-12):** the state is nowhere reproduced on pre-fix code,
  so the fix is **defensive, not proven**.
  Pixel 10a (`68251JEA307489`): `POST_NOTIFICATIONS` never granted (notification
  invisible) and a provider that responds in ~1.8 s even for 2:40 audio —
  in 7 sends no case (`numPostedByApp=7`, `numRemovedByApp=7`). OnePlus 7T
  (`f6de166c`, pre-fix `1.6.2` proven by `dexdump` as the measured build):
  airplane-mode send → notification gone ≤ 1 s, network send with insertion → 0.2 s after the
  FGS step-down; `dumpsys notification` shows that a same-id `notify()` on
  Android 12/ColorOS keeps the FGS ownership, `stopForeground(REMOVE)` thus removes it
  correctly. Also the `foregroundAsserted` reset is unreachable via the normal
  dismissal path (the dismissal pauses the take and
  `stopMicForeground()` had already dropped the flag). The owner's 15:10 screenshot
  remains the only evidence that the state exists. **The fix is
  installed in-place on the 7T (`lastUpdateTime` 2026-12-12 18:22:40,
  `firstInstallTime` unchanged); the issue stays open for a
  recurrence.** Measurement procedure, run table and the two refuted
  assumptions: [pitfalls/device-lab.md](../pitfalls/device-lab.md).

## #277 — post-send parking is gone: the next bind records (F6) (2026-12-12, `44390ec` — CLOSED, owner verdict on device: "es funktioniert eigentlich alles sehr sehr gut")

- **What:** `service/PostSendParkingPolicy`, the IME flag `postSendParked`, the
  auto-start gate in `requestAutoStart`, the `FIELD_CHANGED`/`DISMISSED`
  clearing and `PostSendParkingPolicyTest` are deleted. A successful
  send closes the keyboard (`requestHideSelf(0)`, no IME switch) — there is
  therefore no standing keyboard left that could show a parked bar.
- **F6 (owner decision):** re-entry IS the recording — `IDLE` +
  permission ⇒ `FRESH_START` (no ↺ tap), `PAUSED` of the **same** app ⇒
  `RESUME` (audio continues, no time limit), `PAUSED` of a **foreign** app ⇒
  leftover policy (#217/#233) and a fresh recording. `AutoStartPolicy`,
  `ImeStartDecision` and `ImeLeftoverPolicy` are untouched — #277 removes
  only the gate in front of them; the matrix is now effective again.
- **#233:** unchanged (the untouched take < 3 s is still silently killed) —
  the re-show after the hide produces exactly this constellation, though. The
  owner verdict run for #277 did not explicitly address the 0-s case; #233 remains
  with `owner-verdict` in the verdict queue.
- **Tests:** `ImePauseEntryTest` (rebind without dismissal records, foreign app
  stays `FRESH_START`), `ImeCompletedHandoverTest` (F6 resume immediately
  after the send hide, `startCalls == 0`).

## #233 — the untouched zombie is silently killed (2026-12-01, `db2e420` — SUPERSEDED 2026-12-12 by the flat 7-second rule #281)

- **The finding:** after every send the bar parks (#177), the auto-start bind (#192) starts
  a fresh take that immediately pauses (`keyboard-switch`/`keyboard-dismissed` — 0–2.3 s
  room noise, no fragments); on the next foreign-app bind `hasBufferedAudio` was enough for
  `RELEASE_TO_RECOVERY` → recovery transcribed the room noise as a "Thank you." entry,
  the ring filled up (owner: position 4/5).
- **The rule (owner decision, details in `decisions/session-lifecycle.md`):**
  `!touched && duration < 3 s` → `ImeLeftoverPolicy.CANCEL_UNTOUCHED`, decided BEFORE the #219 keep short-circuit
  — silently in BOTH Keep configurations. `touched` (`VoiceSessionController`, false on every fresh
  take, `markTouched()` from ⏸/↺/X BEFORE the action, in the `session.meta` snapshot, pre-#233 field → default `true`).
- **`runAutoStart`:** `controller.cancel()` (the journal dies with it), trace
  `cause=foreign-app cancelled-untouched pausedMs=… touched=false`, normal `startIfPermitted()` —
  no toast, no journal write, no Workbench append. No new string needed.
- **Tests:** `ImeLeftoverPolicyTest` +2 (zombie silent in both Keep positions, floor boundary
  2999/3000), `VoiceSessionControllerTest` +3 (flag lifecycle, snapshot round-trip both ways,
  pre-#233 default), `ImePauseEntryTest` +4 (the measured 2320-ms zombie silent with Keep ON and
  OFF, touched 1-s take still saved, untouched ≥ floor take still discard toast).
  Suite forced green (`test lintDebug --rerun-tasks`), lint 0, release installed on the A03
  (`R7SRB06XF5K`, "Installed on 1 device." — the device of the measured zombie); OnePlus + Pixel pending.
- **Owner check (pending):** (a) dictate → Send → app switch → NO "Gesichert" toast, the ring
  does NOT grow; (b) leave a real ≥ 3 s dictation via gesture → still saved; (c) "Ja."
  parked via ⏸ → still saved; (d) `cross_app_keep` OFF → the zombie still does not toast.
- **Open side thread (diagnostic):** WHY does the fresh take pause immediately after Send?
  Suspicion: the target app (Telegram) closes the keyboard after sending. Pull `ime-lifecycle.log`
  from the OnePlus on the next USB visit — the rule stands regardless.

## #230 (wave 2b) — silent parking: PAUSED no longer holds an FGS (2026-11-29, `ca635d9` — CLOSED 2026-12-12 in the collective verdict)

- **Behaviour:** FGS map (owner decision): RECORDING → mic FGS "Listening…" stays; PROCESSING → FGS stays (upload in flight); **PAUSED → FGS OFF, status bar silent, always** (also with visible keyboard); IDLE → off. Both `StateChanged` handlers (IME + `PolishedRecognitionService`) map PAUSED to `stopMicForeground()`/`stopServiceForeground()`; the IME `onDestroy` PAUSED branch calls `stopMicForeground()` next to `snapshot()` + `detach()`. The #218 pause notification (`paused_notification`, `ic_notification_pause`) is deleted; rebind in PAUSED with the same target starts RESUME → RECORDING → FGS back on; `AutoStartPolicy`/`ImeStartDecision` (#192) unchanged.
- **The contract bought in (documented in the handler comment):** without FGS the process can be reaped mid-pause — the snapshot (`pause()` writes synchronously to disk), the fragment journal and `restore()` are the whole contract. The #83 FGS retention applies only to RECORDING/PROCESSING anymore.
- **Tests:** `ImeRebindChurnTest` — `a parked take drops the foreground service - the status bar goes silent` (PAUSED → FGS gone + notification cancelled, exactly idempotent, resume re-asserts) + `a rebind storm while recording keeps the foreground service up` (rotation mid-RECORDING, churn `fgs:0`, FGS stays). Suite forced green, `lintDebug` 0.
- **Owner check (pending):** pause → status bar empty, bar shows "Paused…"; NAV close mid-take → no pause sign anywhere; same app → resume from the buffer; other app → leftover path as today (#219).

Moved out of `STATE.md` in #206; sections are verbatim, newest first. The current status line, focus and pending items stay in `STATE.md`.

## #226 — Leftovers never announce themselves (2026-11-29, implemented `bd63136` — CLOSED 2026-12-12 in the collective verdict, banner absence statically proven)

- **The banner (#188/#191) is deleted** — view, bind, tap, strings, drawable,
  `WorkbenchRecoveryBannerTest`, `newestLeftoverIndex` (only its jump target);
  the layout order test now checks When-line → actions → Zone A WITHOUT the banner.
- **Process start is the first recovery trigger** (`PolishedRecognitionApp.startBackgroundRecovery`,
  once per process, app scope) — same filter, same `autoAttempted` set
  as the Workbench path; entry + reconnect remain triggers, but without toast.
- **The auto path is silent**: `Outcome.manual` decides — only the manual
  Retry STT toasts; an auto outcome rescans silently. The only visible
  effect of a healing is the disappearing page.
- **Blocked replay failures are honest**: `JournalReplay.ReplayBlocked`
  (no provider config / no fragments / missing journal audio — never a
  request, never a fragment record) → `FragmentJournal.markReplayFailure`
  (`lastReplayFailure` in `session.json`) → the When-line prefers it over the
  class reason. Diagnostic finding from the Pixel: THREE INTERRUPTED sessions from
  00:33, the #225 auto run fired and failed on a blocked path —
  the exact cause is now shown by the When-line (profile: "STT provider not
  configured" or "journal audio is missing").
- **Verification**: forced green (`:core` + `:app`), lint 0, pre-push green,
  release `bd63136` on OnePlus + Pixel; the A03 fell off USB mid-run
  (catch-up file). **Owner check**: never a banner again; the three
  Pixel leftover pages name their real reason; a healable session
  disappears silently after a process restart.

## #225 — Auto-retry as an exclusion list: a fixed cause heals its own backlog (2026-11-29, implemented `525779c` — CLOSED 2026-12-12 in the collective verdict; invisible by design, test-pinned)

- **`RecoveryReason.autoRetryable` is now an exclusion list**: only `AUTH`,
  `BUDGET` and `COMPLETED` stay out — newly auto-attempted are
  `PROTOCOL` and `TERMINAL` (once per process, the limit remains the unchanged
  `autoAttempted`).
- **Motive (the living counter-proof):** the two Groq 400 dictations from 09:25
  (#224) still showed at 09:53 — after fix and installation — the banner
  "2 incomplete dictations · 09:25 — tap to open" above the fresh sheet, because
  a 400 was classified as `TERMINAL` and never auto-healed. The owner
  would have had to do a manual Retry STT — exactly the persistent disruption that
  the new principle excludes.
- **The 1:1 retry rule is UNTOUCHED** (owner, binding): HTTP 4xx is a
  client error and is never retried 1:1; `attemptsFor` remains
  byte-identical (TRANSIENT 3, otherwise 1), #75 body gate and #122 prompt drop
  stand. The change lives at the session level — a replay through the
  CURRENT code is a new request shape, not a repetition.
- **Documentation**: CONVENTIONS.md — the 4xx principle sentence above in "STT
  failure classes", the recovery rule rewritten to "Auto-retry what may heal
  (exclusion list, #225)"; FEATURES.md one user sentence.
  Leftover reason strings checked — all factual, none claims
  TERMINAL is manual.
- **Verification**: suite forced green, lint 0, pre-push green,
  `assembleRelease` green, no version bump; release on ALL THREE devices
  (OnePlus `f6de166c`, A03 `R7SRB06XF5K`, Pixel `68251JEA307489`).
- **Owner check**: open Workbench ONCE (OnePlus) → the two 09:25 dictations
  heal THEMSELVES via Groq (one "Recovering 2 pending dictations…" toast),
  text delivered, journal deleted, banner GONE without Retry STT. Worst case:
  one replay per session per process, class re-recorded, banner stays.

## #219 — Cross-app leftovers automatically + Keep checkbox (2026-11-28, implemented `40ddfdc`/`5c766a4`/`9bb3cb9` — OPEN until owner device check, `owner-verdict`)

- **`ImeLeftoverPolicy.decide` takes `keepInWorkbench: Boolean = true`**; `false` →
  `CANCEL_ONLY` in every case (pure, tested). The setting: `cross_app_keep`
  ("Keep dictations discarded by an app switch in the Workbench", default ON,
  AdvancedActivity).
- **IME `FRESH_START` branch:** the setting is read BEFORE the cancel (the
  cancel deletes `pausedPackage()`); OFF → an `ime_leftover_discarded` toast that quotes the
  real checkbox wording; ON → `ime_leftover_saved` with app label AFTER
  `controller.cancel()` (wins the #113 salvage toast slot, "one toast alive").
  The label: `SettingsStore.appDisplayName(pausedPackage(), ime_leftover_unknown_app)`.
- **Zombie pruning in `WorkbenchActivity.scanLeftovers()`:** `completed` +
  `RecoveryRestore.textOf(records).isBlank()` → `deleteSession` + log line
  `prune: zombie session …` (own tag `WorkbenchActivity`); the live-take filter
  runs BEFORE the prune; COMPLETED-with-text and Interrupted remain; a failed
  delete keeps the page (best-effort contract of the journal).
- **Reason-aware hint:** `workbench_leftover_hint_completed` ("Transcribed — restore
  the text, share the audio, or dismiss."); the failure kinds keep the old hint.
- **Toast duration 5.5 s remains** (#207); recovery toasts have run over
  Android system toasts since #333 (the earlier owned toast bar is replaced by #333; see
  [state/ime-field.md](ime-field.md) + [state/workbench.md](workbench.md)).
- **Review/Tests:** `ImeLeftoverPolicyTest` +1 matrix case, `ImePauseEntryTest` +2,
  876 `:app` green, lint 0, release on BOTH devices (2026-11-28). Two-axis review
  (standards + spec): no hard violations; findings fixed or decided
  (review fix `9bb3cb9`: IME host attach window, toast copy, log tag).
- **Owner check:** (a) checkbox OFF → dictation in app A, switch app → no
  Workbench entry, but the discard toast with the app name on every fresh
  dictation; (b) ON → ONE entry in the Workbench, SAVED toast, no banner/no
  leftover page for this path; (c) the toasts appear above the lower
  half of the screen (~60 %), not at the bottom edge.
- **Deferred decisions:** see the issue comment on #219 from 2026-11-28 (among others the
  preparer worker in the idle poll after `releaseToRecovery` — documented, not fixed).

## #218 — the PAUSED take shows "Pausiert…" instead of "Listening…" (2026-11-28, shipped `a23f9d4`)

- **The finding (owner screenshot):** the keyboard was in the paused state
  (take at 0:05), but the FGS notification still read "Listening… ·
  2m" and the status bar icon remained the mic. Root: both
  `StateChanged` handlers (IME + `PolishedRecognitionService`) mapped only
  RECORDING/PROCESSING/IDLE — `State.PAUSED` fell into `else -> Unit`; the
  "2m" timestamp was the #118 churn suppression, which never reposts identical text.
- **The rule (owner decision, text + icon):** in the PAUSED state
  the notification shows the text `paused_notification` ("Paused…") with
  the new small icon `ic_notification_pause`. The FGS itself STAYS UP —
  the #83 pitfall (Oplus reaps the process without mic FGS mid-rotation) is
  untouched; only the display is corrected. The
  pause/resume switch is now a real text change and thus gets honest, fresh
  timestamps under the churn suppression.
- **Implementation:** `buildNotification`/`updateNotification`/`postNotification`
  carry an icon parameter (default `ic_notification_mic`) in both
  services; the `PAUSED` branch posts the paused look. `onDestroy`
  unchanged (FGS release only on IDLE).
- **Tests:** new case in `ImeRebindChurnTest` — PAUSED posts
  "Paused…" + pause icon (via `ShadowIcon.resId`), repetition is
  suppressed, resume repairs the text back to the mic look; the first
  "Listening…" post rides on the FGS assert and counts as `fgs`, never as
  `notify`. Suite + `lintDebug` green (forced), release on both devices
  (OnePlus `f6de166c`, A03 `R7SRB06XF5K`). **Owner check pending:** pause
  take → "Paused…" with pause icon, no mic symbol in the
  status bar; resume → "Listening…" with fresh timestamp.

## #217 — cross-app entry releases an uncommitted take to the Workbench (2026-11-27, shipped `1edb349`)

- **The finding (owner report + device logs):** in Markor the IME came up in the
  pause look and stayed there (longer than 1 s, not reproducible). The
  `ime-lifecycle.log` episode (f6de166c, 2026-11-26) proved the path: the
  #152 kept branch held on to a foreign PAUSED take (11.976-s keyboard switch remainder
  from the own Workbench) and suppressed the auto-start — three times
  in a row over ~1 min. Nothing was broken; the rule only stalled.
- **The rule (owner, 2026-11-26):** what the take yields is saved into the Workbench —
  always the raw text, or the audio if there is still
  an untranscribed fragment in the chain. Implemented as a pure
  `ImeLeftoverPolicy` matrix + `VoiceSessionController.releaseToRecovery()`
  (tail flush + backlog journaling + journal survival; `cancel()` untouched).
  Details: [decisions/session-lifecycle.md](../decisions/session-lifecycle.md)
  (2026-11-27).
- **The toast** ("Leftover take (%s) saved — the Workbench will transcribe
  it", `Toasts.show`, 5.5 s) appears while the new dictation is already
  recording; the out-of-band transcription runs via
  `RecoveryCoordinator.startManual` and yields to the live dictation at
  fragment boundaries. The Workbench entry comes as ONE full raw text from
  the recovery (including the provisionally streamed text).
- **The second finding in the same train:** the owner read the switch X as
  "discard everything" — the button carries the #65 keyboard icon again
  (`ic_close` removed, #195 rule; static XML guard `ImeSwitchGlyphTest`).
- **Tests:** +3 (`ImeLeftoverPolicyTest`), +2 (`VoiceSessionControllerTest`:
  release keeps journal, no downgrade), `ImePauseEntryTest` rewritten
  (release + fresh start + kick + trace), +2 (`ImeSwitchGlyphTest`).
  Suite + `lintDebug` green; release installed on the A03 (OnePlus on
  next plug-in). **Pending:** owner device check (HANDOFF.md).

## #207 — an UNREADABLE delivery is HELD, never silently dropped (2026-11-25, shipped `7e0b244`)

- **The drop the device logs exposed:** two same-evening sends parked with `terminal outcome=UNREADABLE` (`COMPLETED_SUCCESS parked=true`) and were cleared by the owner's `USER_TAP_RESUME` without delivery. Root cause (file:line evidence from the wave-2 trace): the park itself holds NO text (`applyParkingEvent` sets only the bar flag; `PostSendParkingPolicy`), and the IME's delivery path ran `insertResultText` → `commitWithSpacing` → `currentInputConnection ?: return` — a null connection was a silent no-op. The controller-level `pendingResult` redelivery never applied (the IME callback WAS bound; the event was delivered live).
- **The fix:** new pure `service/HeldDeliveryPolicy.kt` — `KEEP` (field not readable / a live take owns it), `DELIVER` (bound field == origin field via `RotationGate.isSameField`), `SALVAGE` (foreign field or unknown origin — #192 rule c: never "any field"). The IME holds an UNREADABLE result in `heldDelivery` (+ `ime_delivery_pending` toast), `attemptHeldDelivery(trigger)` fires on the resume-tap (`:323`, BEFORE the fresh recording starts) and on bind (`:631`): same field → insert, foreign field → clipboard + `ime_delivery_salvaged` toast. A second hold salvages the older one first ("superseded"); `onDestroy` is a last-resort salvage. Never silently dropped.
- **Deliberately stricter than the work order:** delivery only at `controller.state == IDLE` (a same-field bind during a paused take is `keep` — conservative #192 guard).
- **Tests:** +13 (`HeldDeliveryPolicyTest` 6, `ImeHeldDeliveryTest` 7 incl. resume-tap → delivered, foreign-bind → salvage, instance-teardown → salvage, older-hold-first). Robolectric double-`onDestroy` needed a test-subclass guard (`SoftInputWindow.dismissForDestroyIfNecessary` is illegal twice) — test artifact only.
- **Open:** the owner device check (unreadable field → send → pending toast → resume tap delivers); the `DISABLED` kill-switch path keeps the old null-connection drop byte-identically (#205 promise) — closing it there would be a one-liner if the owner wants it.

## #186 device defect — a raw-mode rescue was delivered as an empty "success" (2026-11-22, fixed and device-verified 2026-11-23; #186 closed)

- **Was (measured on the Samsung SM-A032F, airplane mode on, release `147d404`, raw mode on):** `runTranscription` returns `Result.success(...)` for a rescued session, so the success branch of `stopAndTranscribe` ran `journal.markCompleted(sid)` + `discardFragmentSession()`. A session whose EVERY fragment failed was therefore "completed" and its journal deleted; the IME inserted `""` and said nothing. Evidence: `prepare.json` = `{"rawRescue":true,"failed":"fragment 1/1","failedIndex":1,"chunkCount":1,"error":"No usable network — saved for later"}`, no `stt-latency` record (the #186 gate made ZERO requests — correct, unchanged), `insertion.json` = `{"reason":"RAW_RESCUE_PARTIAL","length":0,…}`, `stt-text.json` = `{"text":"","textLength":0}`, no incomplete dictation in the Workbench, no Toast.
- **The fix is one condition, not a new path:** `markCompleted` + discard run only when `rescuePartial == null`. A rescue drops the transcriber/preparer caches as before but keeps the journal (`discardFragmentSession(keepJournal = true)`) and then FORGETS the session (`sessionId`/`preparer`/`sessionBundle` = null), so the session stays PENDING with every fragment's recorded failure class and `recoverableSessions()` lists it — and a later idle `cancel()` (the IME's `onDestroy` calls it) can no longer delete the journal the Workbench now owns. One `Log.w` line names the failed fragment, its class and its message.
- **The reason travels:** `Event.PartialInfo` gained `failure: SttFailure? = null` and `message: String? = null` (additive, defaulted), filled from the drained failure. Nothing else changed in the delivery path — `deliver()` still consumes the marker exactly once, and `markCompleted` still sits immediately before the delete (#138).
- **The IME:** `handleCompletedSuccess` inserts the text only when it is not blank and always shows exactly ONE Toast — `SttFailureText.resFor(partial.failure)` hint (when mapped) + `partial.message` + the new `ime_rescue_saved` ("The recording is saved in the Workbench — Retry STT there."). No generic failure Toast in addition; the bar still parks as after any send.
- **The delegated mic path:** `PolishedRecognitionService` reports a blank rescue as `error` (reason mapped by `mapRecognitionError`, so OFFLINE → `ERROR_NETWORK`) instead of an empty `results` success — and deliberately does NOT `controller.cancel()`, which would delete the very journal the rescue saved. Pure rule: `isBlankRescue(partial, text)`.
- **Tests:** 979 → **985** (`VoiceSessionControllerTest` +2: the rescue keeps the journal recoverable — OFFLINE class, zero requests, `recoverableSessions()` lists it; and the clean raw-mode success still completes + deletes; `ImeCompletedHandoverTest` +2: blank rescue → zero insertions + one Toast, non-blank → text + the same Toast; `PolishedRecognitionServiceTest` +2: `isBlankRescue` halves + the OFFLINE reason maps to `ERROR_NETWORK`). No version bump.
- **Not verified:** the repeated airplane-mode flight on the device ("nothing lost, the page is there, the Toast explains it").

## #186 — a dictation recorded offline is saved, not failed (2026-11-22, shipped; device-verified 2026-11-23 — see the device-defect section above)

- **Was:** without a network the app asked anyway. Every fragment spent its three transient attempts (or one, if DNS failed fast), the session parked as a failure, the IME said "transcription failed", and the audio sat in the journal with a `TRANSIENT` label. The user had to reconnect and find the Workbench themselves.
- **The gate is a pure read (`:app` `network/NetworkGate`):** `shouldAttempt(online)` (since #337 `shouldAttempt(online, host = null)`, endpoint-aware — see [stt-providers.md](stt-providers.md) "#337") and `reconnectFires(validated, previouslyValidated) = validated && !previouslyValidated` — the one-shot edge, because `onCapabilitiesChanged` repeats for the same network. `AndroidNetworkStatus` reads `activeNetwork → getNetworkCapabilities → NET_CAPABILITY_VALIDATED` (every null step = false), the honest bar: connected-but-captive is not online. No new permission (`ACCESS_NETWORK_STATE` was already there); the app had NO `ConnectivityManager` usage before.
- **`SttFailure.OFFLINE` (`:core`):** `classify(...)` gained `offline: Boolean = false` LAST (every existing call site compiles unchanged) and `offline = true` dominates every other input; `attemptsFor(OFFLINE)` = 1, documented as unreachable-by-request — the gate returns before the loop. Message: `No usable network — saved for later`, `httpCode = null`.
- **The runner asks first:** `SttRequestRunner` ctor gained `isOnline: () -> Boolean = { true }`; at the TOP of `run(...)` a closed gate returns the OFFLINE failure with **no request, no `stt-upload` and no `stt-latency` record** (nothing went out — evidence would be a lie). In the `catch` branch the gate is re-read: a connection that died while the network vanished is OFFLINE, the same exception with the gate open stays TRANSIENT.
- **One transition per session:** `FragmentTranscriber.blockedFailure` covers AUTH, BUDGET and OFFLINE — a 3-fragment offline session makes ZERO requests and journals all three PENDING with class `OFFLINE`, each with its composed upload. `resetFailures()` clears it like the other latches.
- **The polish is gated too:** `TranscriptionPipeline` gained the same `isOnline` (default `{ true }`); `finishTranscription` returns an `SttRequestException(failure = OFFLINE)` before the chat call and still reports `PipelineOutcome(rawText = …)` — the raw text is the half that cost the recording. The manual `polish()` refuses the same way.
- **Foreground-only reconnect (`:app` `network/ReconnectMonitor`):** an interface with `start(onValidated)`/`stop()`, implemented over `registerDefaultNetworkCallback`; the Workbench starts it in `onResume` and stops it in `onPause`, and a fired edge calls `recoverLeftovers()` — the SAME entry path, so the ring's reason, the auto rule and the Toast stay in one place. No service, no WorkManager, no background upload (owner decision).
- **No new UI:** `RecoveryReason.Kind.OFFLINE` (auto-retryable, "Offline — saved, will transcribe when online") renders through the #188 when-line; `SttFailureText` maps OFFLINE to `ime_stt_offline`, so the IME shows hint + detail unchanged. The parked IME bar after a failure is untouched.
- **No age rule (deliberate):** the journal's 256-MB cap keeps everything and nothing expires, so nothing can be dropped silently — the issue's "kept or dismissed with a recorded reason" is satisfied by keeping. There is no `offline_expired` reason.
- **Tests:** 962 → **979** (`:core` 297 → 304: classifier +2, runner +4, transcriber +1; `:app` 610 → 620: `NetworkGateTest` 4, pipeline +2, `RecoveryReasonTest` +1, `SttFailureTextTest` +1, `WorkbenchActivityTest` +2). No version bump.
- **Not verified on the device:** the flight (airplane mode → dictate → leftover page with the offline reason and no `stt-latency` entry → reconnect → transcribes). The Samsung `R7SRB06XF5K` is **PIN-locked** and no credentials were available; the release APK was installed and the Workbench launched behind the keyguard, but no input reaches a locked screen. Owner check in HANDOFF.md. **The check was later run and found the raw-mode rescue defect documented in the section above.**

## #182 — durable fragment journal (2026-11-20, shipped)

- **Was:** the fragment audio lived only in `cacheDir/fragments/<sessionId>/` — a cache dir the OS may clear at any time — and the forensic `session.json` (#142) is gated by the retention slider (release default 0). So "the audio is still there" after a failed upload meant "until the next cleanup". The journal closes that gap.
- **Layout:** `filesDir/journal/<sessionId>/` = `session.json` (marker, written first) + `fragment_%04d.json` + `upload_%06d.<ext>`. States `PENDING` → `DONE` | `NEEDS_MANUAL` (the last one is only ever set by #183). Atomic `.tmp` + rename everywhere; the audio is written BEFORE its record, so a crash leaves an orphan file and never a record whose audio is missing.
- **What is journaled:** the **composed upload** (pre-roll + fragment), not the bare fragment — ~1 s pre-roll per fragment (≈2 %), and it makes a retry byte-identical to the original attempt, the property #184's idempotency rests on.
- **Wiring:** `FragmentTranscriber` takes `journal` + `sessionId`; the write-ahead sits in `process()` right after `composeUpload()` and before `sttRunner.run(...)`, the flip after `transcripts[index] = stored`. All journal IO on `Dispatchers.IO` (the worker is Main-dispatched). Best-effort: a journal failure logs and never fails the fragment.
- **Lifecycle:** `VoiceSessionController` creates nothing explicitly (the journal creates its session dir on the first write) and deletes the session inside `discardFragmentSession()` — the single funnel for delivered / cancelled / flushed. The pipeline-**failure** path never reaches it (it parks PAUSED), which is the contract: a failed session keeps its journal until a retry delivers or the user discards it.
- **Cap:** 256 MB over the whole root (`prune`), **no age rule** — an unfinished dictation is never aged away; the newest session and a named live session are never evicted; every eviction logs its reason. Prune runs at app start and after each `deleteSession`.
- **Backup:** `journal/` is excluded in `backup_rules.xml` and in BOTH containers of `data_extraction_rules.xml` (`BackupRulesTest` extended — it pins the exact exclude set and fails on any drift).
- **Deliberate scope cut:** #182 ships **no** unfinished-session scanner (`unfinishedSessions()` is not in the class); cold-start discovery belongs to #185 and is recorded there as its own task.
- **Refactor:** the #132 session-dir clock moved out of `AudioEvidenceStore` into `SessionDirTime` — both stores now order session dirs by the same rule, and `AudioEvidenceStoreTest` stayed green as the regression proof.
- **Tests:** 777 → **802** (`FragmentJournalTest` 13, `SessionDirTimeTest` 4, `FragmentTranscriberTest` +5, `VoiceSessionControllerTest` +2, `BackupRulesTest` +1). No version bump.
- **Not verified:** the force-stop acceptance criterion needs a device (claw has none) — it is an owner check in HANDOFF.md.

## #177 — the IME parks after a send (2026-11-20, shipped)

- **Trigger:** #174 keeps the bar visible after a successful send, but the next bind ran the #165 auto-start and began a fresh take; the bar read as a ready recorder instead of "done, start again when you want".
- **Fix:** pure `service/PostSendParkingPolicy.decide(state, parked, event)` plus the instance flag `postSendParked`, set in `handleCompletedSuccess`. Parked bar = ▶ (`ic_resume`) enabled, Send and Flush disabled, Gear/X enabled, timer hidden. `requestAutoStart` exits on the flag BEFORE the whole #165 path, the deferred first-draw start included; ▶/Send clear the parking and start a fresh take.
- **Field identity decides:** `onStartInputView` clears the flag on a field change; the same field (rotation, hide/show) stays parked; `DISMISSED` changes nothing. The controller is untouched — after a send it is genuinely IDLE, and forcing PAUSED would break the repo-wide meaning of "audio ready, resume pending" (#67/#84/#134) and could revive a delivered dictation.
- **Limit:** the flag is IME instance state — if the service dies after a send, the next bind behaves as before #177. `▶` is acoustically a restart; the content description stays `ime_resume_desc`.
- **Tests:** `PostSendParkingPolicyTest` (12), `ImeCompletedHandoverTest` 3→6. No version bump.

## #165 — auto-start recorded silence on a cold start (2026-11-19, fixed, emulator-proven)

- **Reproduced before the fix on AVD `Medium_Phone_API_36.1`**: `am force-stop` + open a text field → `W ActivityManager: Foreground service started from background can not have location/camera/microphone access` + `E … FGS logic changed: [WIU changed] Orig WIU:PROC_STATE_PERSISTENT New WIU:DENIED`, 19 ms after `onStartInputView`, with the window's `mDrawState=HAS_DRAWN` only afterwards. Emulator precondition without which nothing shows: `settings put secure show_ime_with_hard_keyboard 1` (the AVD advertises a hardware keyboard, so the soft IME never appears) and an auxiliary-IME-aware flow — with only Polished enabled the system refuses the show, so Gboard stays enabled and `ime set` is issued right before the activity launch.
- **Fix (`4955ccc`)**: `AutoStartTiming` parks the auto-start until the input view's first draw; `onWindowHidden`/`onDestroy`/a user tap discard it; the 1500 ms timeout keeps waiting while `isInputViewShown()` and drops otherwise. `MicAccessPolicy` + `AudioRecorder.isClientSilenced()`/`isCapturing()` abort a take whose mic is blocked, 400 ms after the start. New trace rows in `ime-lifecycle.log`: `onWindowShown`, `onWindowHidden`, `firstDraw run=…`, `autostart deferred|dropped|cancelled|still-waiting`, `micGuard mode=… silenced=… capturing=… blocked=…`.
- **Emulator proof after the fix**: same cold start → 0 denial lines, `autostart deferred … drawn=false` → `onWindowShown` → `firstDraw run=FRESH_START` (1.1 s later) → `micGuard mode=0 silenced=false capturing=true blocked=false`; the bar shows a running take (`0:15`).
- **Tests**: `AutoStartTimingTest` (8, incl. the timeout asymmetry), `MicAccessPolicyTest` (7), `ImeAutoStartGateTest` (4 Robolectric on the real service: cold bind starts nothing, the draw starts it, a window hidden before its draw drops it, a stray draw does nothing). The IME test tears its session down in `@After` — a leaked live session polluted `SettingsActivityTest`'s toast assertion once.
- **Closed 2026-11-19 (owner: close autonomously).** Not verified: the S24 Ultra itself (the reporter's device) and Android 12/13 devices, which predate the while-in-use FGS restriction and were never affected. A recurrence reopens the issue; the trace rows name the stage.

## #138 — what shipped (`d0e7dbe`, 2026-10-14)

- **The regression:** after #133 the successful send ends with `switchInputMethod` → IME destroyed → `onDestroy()` IDLE branch → `controller.cancel()` → the never-cleared transcriber success cache was salvaged (`CancelledWithTranscripts`) — error toast + clipboard copy of already-inserted text. Owner report after v1.4.0 daily use.
- **Fix A (root):** consume-once — the success branch of the transcribe job (`VoiceSessionController.stopAndTranscribe`) calls `discardFragmentSession()` (salvage return ignored) after `clearPrepared()`, BEFORE `deliver()`; the transcriber lazily rebuilds per session (unchanged).
- **Fix B (invariant):** `cancel()` salvages only when `state != IDLE` on entry; IDLE cancel = pure teardown no-op (spool/snapshot cleanup preserved). The genuine #113 salvage paths (cancel from RECORDING/PAUSED/PROCESSING) are untouched.
- **Clipboard policy (owner decision):** after a successful insertion the clipboard stays UNTOUCHED — no salvage write, no clearing (clearing would destroy the user's prior clipboard content).
- Tests +1 → **481 green** (regression: success → Completed → teardown cancel emits nothing); `assembleRelease` + pre-push green.

## #134 — what shipped (`c782e88`, 2026-10-13)

- **Entry rule change:** a PAUSED leftover entered on a DIFFERENT field/app is no longer auto-resumed — it is discarded through the normal cancel path (#113 salvage keeps already-transcribed fragments in the clipboard) and a fresh empty recording auto-starts. Same-field return keeps auto-resume (#65 pause→detour→return flow intact); the discriminator is the existing `RotationGate` same-field identity.
- **Shape:** `AutoStartPolicy` collapsed into one pure `entryAction(state, sameField, permission)` → `RESUME | FRESH_START | NONE` (the two booleans are gone); the IME tail maps it — cancel-iff-PAUSED then `startIfPermitted()`. `ImeStartDecision` decision logic untouched (only its PROCEED doc updated); FREEZE (live sessions, rotation, restored snapshots) and PROVISIONAL_FREEZE (same-field PAUSED delayed resume) paths unchanged; the delegated RecognitionService route already always started fresh.
- Tests: `AutoStartPolicyTest` rewritten for the matrix (9 cases) — suite green, pre-push green.


**Also stored elsewhere** (ambiguous placement, cross-referenced per #206):
- [workbench.md](workbench.md) — „#185 — the recovery UI: the leftovers become visible and actionable (2026-11-21, shipped)"
