---
type: Decisions
title: Decisions — Session Lifecycle
description: Recording state: pause, resume, cancel, auto-start, rotation, the post-send handover, the journal and the recovery path.
tags: [knowledge, decisions, session-lifecycle]
generated: { by: opencode/knowledge-persistence, at: 2026-12-28T20:25:00Z }
verified: { by: opencode/knowledge-persistence, at: 2026-12-28T20:25:00Z }
sources: ["#337", "#233", "#230", "#226", "#225", "#219"]
status: stable
---

# Decisions — Session Lifecycle

Moved out of `DECISIONS.md` in #206; entries are verbatim. New decisions in this area are appended here.

## 2027-01-02: #375 fix round 1 — gate deadline + honest in-flight log; reconnect edge on the GLOBAL predicate (always-on VPN)

- **Choice**: (a) **Un-wedge the healer**: the `beforeFragment` yield gate is `recovery/LivePathGate(state, now, sleep, deadlineMs = 30_000, pollMs = 250)` — RECORDING/PROCESSING waits are bounded to 30 s per gate entry; on the deadline it throws `LivePathBusyAfterDeadline`. `JournalReplay.replay` catches a non-cancellation exception out of `beforeFragment` and returns `ReplayBlocked(message, cause)` — zero requests, journal untouched, `RecoveryRequestPolicy.madeRealRequest` stays false (outside pacing), so the run ends, `running` resets and the next wake retries. `RecoveryCoordinator` publishes `@Volatile runStartedAtMs` (set in `start()` with `runIds`, cleared in `finally`; injectable `now`); `wakeRecovery`'s in-flight branch logs `recovery wake trigger=$trigger skipped: run in flight since=$since` and a `Log.w` wedge hint when older than 10 minutes. (b) **Reconnect edge tracks the GLOBAL predicate**: `AndroidReconnectMonitor` keeps `registerDefaultNetworkCallback` and adds `registerNetworkCallback(NetworkRequest.Builder().addCapability(NET_CAPABILITY_INTERNET).build())`; every callback path on either registration re-evaluates `status.isValidated()` (the #343 read the request gate uses) and fires on its false→true edge (`NetworkGate.reconnectFires`); `onLost` recomputes the global read instead of clearing blindly; `start()` seeds `previouslyValidated = status.isValidated()`; `stop()` unregisters both (idempotent, exceptions swallowed).
- **Reason**: the owner's device check (Pixel 10a, plane 2027-01-02): auto-heal dead since 05:19 (a controller parked in PROCESSING wedged the unbounded gate forever; every later in-flight wake printed the hardcoded `candidates=0 started=false` lie); and the always-on OpenVPN swallowed the reconnect edge because `registerDefaultNetworkCallback` reports only the VPN network, whose per-callback capabilities can stay VALIDATED across the real wifi drop/return.
- **Tradeoff**: a wedged live path now costs one 30-s wait per fragment boundary per run (bounded, blocked failure) instead of a permanent wedge; the second registration costs one extra `ConnectivityManager` callback pair the first since #186 (still one monitor per visible screen, stopped in `onPause`).
- **Fix round 2 (code review B2):** the busy-gate deadline is NOT written into the session's sticky `lastReplayFailure` — `Single.Failed.livePathBusy` (the `ReplayBlocked` cause chain holds `LivePathBusyAfterDeadline`) skips `markReplayFailure`, so the status block keeps the real reason (OFFLINE/AUTH) instead of "live path busy after 30 s" forever; the outcome Failure message still carries the gate text; other blocked causes (missing journal audio, no provider config, #226) still record as before.
- **Verification**: `LivePathGateTest` (new), `JournalReplayTest` (+1), `RecoveryCoordinatorTest` (+3 incl. round 2), `BackgroundRecoveryTriggerTest` (+1 source pin), `AndroidReconnectMonitorTest` (rewritten, 7); full suite + lint + cold release audit green.

## 2027-01-01: #375 — leftovers heal by themselves (event-driven); one failed real request per 60 s; rotation instead of exclusion; no manual Retry STT

- **Choice**: (a) **`autoAttempted` is deleted**; every unfinished session is auto-retryable (`RecoveryReason.autoRetryable(kind) = kind != COMPLETED` — AUTH and BUDGET included; the user fixes token/budget in Settings and the next wake-up heals). (b) **Order**: oldest first (`FragmentJournal.SESSION_ORDER`: `startedAtMs` ascending, undated last, ties by sessionId; `recoverableSessions()` flipped from newest-first). (c) **Pacing** (`recovery/RecoveryPacing`, one app instance): at most one FAILED real network request per 60 s, process-wide; the unit is the failed replay ATTEMPT (the runner's own MAX_ATTEMPTS/ladder stays), zero-request attempts (OFFLINE, LOCAL_NETWORK, `ReplayBlocked`) are free, a success continues immediately. The classifier is `RecoveryRequestPolicy.madeRealRequest` (an `SttRequestException` in the cause chain, class ≠ OFFLINE/LOCAL_NETWORK; post-replay failures count when `replayedCount > 0`, N9). (d) **Liveness**: a session that failed with a real request in this process is de-prioritised, never excluded — `realRequestFailed` (insertion order = failure recency) puts it behind the never-failed candidates and rotates least-recently-failed-first inside the group. (e) **Triggers**, all through the ONE `PolishedRecognitionApp.wakeRecovery(trigger)` (`internal open`, the test seam): foreground entry (ActivityLifecycleCallbacks started-counter 0→1), IME bind / recording start / released take, Workbench entry + reconnect, a clean live delivery (`partial == null`) on the IME, the service and the Workbench (wake AFTER `onTranscriptArrived`). Process start no longer runs a recovery. No timer. (f) **Manual path removed**: `RecoveryCoordinator.startManual`, `Outcome.manual`, `manualSession`, `retryRunner`, `recovery_busy`/`recovery_recovered`/`recovery_still_pending`/`recovery_failed`; `markReplayAttempt` records the last-try instant on every attempt before `replay()`.
- **Reason**: the owner's complaint — "Offline — saved, will transcribe when online" never retried in the same process, because `autoAttempted` spent the one attempt on the process-start / Workbench-entry run. Once the Retry button is gone, the healer must be livelier; a 60-s real-request ceiling plus the oldest-first rotation bounds cost without starving younger healable pages (a deterministic TERMINAL/PROTOCOL zombie would otherwise eat every paced request).
- **Tradeoff**: a zombie still gets one paced real request per rotation (accepted: at most one per 60 s; zero-request attempts are free; excluding it would break healing after the provider is fixed). A session whose post-replay step fails counts as a real request when fragments were uploaded (N9). Completed leftovers add 0 to the ring cap (Q2), so the ring can show more pages than the cap.
- **Supersedes**: #225 (exclusion list AUTH/BUDGET) and the #226 trigger set (`startBackgroundRecovery`, process start).

## 2026-12-29: #343 — an active VPN network counts as online only with a validated non-VPN underlay

Measured on the Pixel 10a `68251JEA307489` (#337 counter-probe): the owner's
always-on OpenVPN (`de.blinkt.openvpn`, network 101, `tun1`) survives airplane
mode as the active default network and still reports `NET_CAPABILITY_VALIDATED`.
Reading only the active network's VALIDATED capability kept the public-provider
gate open and sent the request into a DNS black hole (3 `TRANSIENT` attempts,
rescued). The #186/#337 rule stays; the "online" answer gets one more condition:

- **`NetworkGate.activeValidated(activeValidated, activeIsVpn, nonVpnValidatedInternet)`**
  (pure, #343): `!activeValidated → false`; validated non-VPN → `true`; validated
  VPN → `nonVpnValidatedInternet`. `shouldAttempt` and `reconnectFires` are
  byte-identical in semantics; `LocalNetworkGate` is untouched, so the #337
  loopback/LAN bypass still passes while `online` is `false`.
- **`AndroidNetworkStatus`**: active VPN (`TRANSPORT_VPN`) scans `allNetworks`
  for a candidate `!=` the VPN with `NET_CAPABILITY_INTERNET` +
  `NET_CAPABILITY_VALIDATED` and without `TRANSPORT_VPN` (one visibly justified
  `@Suppress("DEPRECATION")` on `getAllNetworks()`, deprecated since API 31, no
  public non-deprecated replacement; `getUnderlyingNetworks()` is not in the
  public SDK). No underlay ⇒ offline (fail-closed, owner Q2): the dictation is
  saved instead of sent into the void. `CONNECTED` / `NetworkInfo.isConnected()`
  is never used as a fallback — a captive portal is connected and must count as
  offline (the #186 pitfall).
- **`ReconnectMonitor`** evaluated the SAME predicate:
  `NetworkStatus.isValidated(network, capabilities)` (default delegates to
  `isValidated()`, `AndroidNetworkStatus` overrides it and reuses it from
  `isValidated()`). A raw VALIDATED read in `onCapabilitiesChanged` would fire
  a false reconnect on Workbench entry in airplane mode and set
  `previouslyValidated = true`, swallowing the real edge when airplane mode is
  switched off (owner Q3). `start()` still seeds from `status.isValidated()`;
  one monitor per visible screen unchanged. **Superseded 2027-01-02 (#375 fix
  round 1):** the per-event predicate was itself the swallowed-edge bug under
  the owner's always-on VPN — the monitor now evaluates the GLOBAL
  `status.isValidated()` on every callback of BOTH registrations (default +
  `INTERNET` underlay; the underlay arrives while the VPN is the default
  network), and `onLost` recomputes the global read.
- **Wiring unchanged**: `PolishedRecognitionApp` keeps the ONE `isOnline` lambda
  over `networkStatus.isValidated()`; `SttRequestRunner`, `TranscriptionPipeline`,
  `canReach`/`LocalNetworkGate`, `SavedTokenGuard`/`HttpTokenProbe` untouched;
  no new permission (`ACCESS_NETWORK_STATE` already declared).
- **Risk (documented, accepted):** a VPN whose traffic is not routed over a
  visible OS network counts as offline for public targets; the dictation is
  saved and heals on reconnect / Workbench entry / Retry STT. The documented
  non-deprecated fallback, if a device variant hides the underlay, is a
  `NetworkRequest`/`NetworkCallback` (INTERNET, VPN removed) — a design change
  with a lifecycle owner, not the plan of record.
- **Tests:** `NetworkGateTest` (full `activeValidated` matrix + stale-VPN
  loopback/LAN bypass), `AndroidNetworkStatusTest` (Robolectric: no active
  network / no capabilities / validated non-VPN / unvalidated / stale VPN /
  VPN + validated underlay / underlay lacking VALIDATED or INTERNET /
  per-event predicate agrees), `AndroidReconnectMonitorTest` (Robolectric +
  fake `NetworkStatus`: stale validated VPN callback does not fire, real edge
  fires once, repeats do not, `onLost` re-arms, `start()` seeds).
- **Verification:** targeted classes forced green, full suite + lint forced
  green, `assembleRelease` warning-free, four docs gates green, pre-push green.
  Device check pending on the Pixel 10a with always-on OpenVPN (tester
  checklist points 1–4); `docs/FEATURES.md` sentence follows at close.

## 2026-12-28: #337 — the online gate is endpoint-aware: loopback and LAN targets bypass VALIDATED, public targets do not

Owner decision Q1 (2026-12-28): a local STT provider (`http://127.0.0.1:8178/v1/`,
`whisper-server`) must be reachable while the device has **no validated internet**
(airplane mode / Wi-Fi without uplink). The #186 gate stays — it is NOT removed and
NEVER reads `CONNECTED` — but becomes endpoint-aware:

- **`LocalNetworkGate.isLoopback(host)`** (pure; same normalisation as `isLocalTarget`,
  reuses `ipv4Octets`): `localhost`, `127/8`, `::1` (also `[::1]`, `::1%lo`) — explicit,
  not delegated to `isLocalTarget` (which excludes loopback and whose `ipv6IsLocal`
  returns `false` for `::1`).
- **`NetworkGate.shouldAttempt(online, host = null)`** =
  `online || isLoopback(host) || isLocalTarget(host)`. Q1 bypasses LAN too; the
  classification stays literal (hostnames that merely resolve to a private address stay
  gated). `reconnectFires` unchanged. No `lanBypass` parameter — Q1 is settled and no
  caller would pass anything else.
- **One wiring lambda** in `PolishedRecognitionApp` (`isOnline: (String) -> Boolean` over
  `LocalNetworkGate.hostOf(baseUrl)`) feeds both `TranscriptionPipeline` and
  `SttRequestRunner`; both gates pass the target URL (`config.baseUrl` /
  `llmConfig.baseUrl`) and the runner's exception re-read uses the same URL. `canReach`
  (#246) stays beside it unchanged (loopback exempt, LAN needs `ACCESS_LOCAL_NETWORK`).
- **Behaviour change (intended, pinned in tests):** an unreachable loopback/LAN target
  while offline is now `TRANSIENT` instead of an immediate `OFFLINE` with zero requests:
  `MAX_ATTEMPTS = 3` with the 1 s / 2 s backoff and the app's 30 s connect timeout per
  attempt — about **93 s per silent LAN host per fragment** (`TRANSIENT` is not latched;
  `MAX_TOTAL_WAIT_MS` caps only the sleep). The OFFLINE latch for public targets is
  unchanged.
- **Tests:** `NetworkGateTest` (loopback/LAN pass offline, public/null stay gated),
  `LocalNetworkGateTest` (`isLoopback` matrix + `hostOf` end to end),
  `SttRequestRunnerTest` (gate receives `config.baseUrl`, loopback offline success with
  `stt-latency` record, loopback `IOException` stays TRANSIENT with 3 attempts),
  `TranscriptionPipelineTest` (loopback LLM attempted offline, gate receives the LLM
  `baseUrl`).
- **Verification:** targeted classes forced green, full suite + lint forced green, lint
  "No issues found.", `assembleRelease` warning-free, four docs gates green, pre-push
  green. Device E2E verified by the owner on 2026-12-28 in airplane mode (two
  in-app loopback dictations HTTP 200 `verbose_json`; sessions
  `20261228-2115-e2cfd3e6`/`20261228-2116-b95be72b`); the always-on-VPN Groq
  counter-probe observation (DNS `UnknownHostException`, rescued) is a follow-up
  candidate (#186 edge case). Measurements: [state/stt-providers.md](../state/stt-providers.md) ("#337").

## 2026-12-12: #284 — the Workbench back is a ONE-SHOT bind gate on the IDLE branch (~2 s), not a state

Owner correction (2026-12-12, verbatim): "I DO correctly land in markor, but with an open
soft-keyboard." The keyboard MAY therefore come back — it just must not start recording. The body
of the issue ("Back must not leave a keyboard behind") was outdated by that; `0c3b6ee` (Back clears
the IME window) remains right, but does not resolve the issue.

- **What:** `WorkbenchActivity.onBackPressed()` arms `PolishedRecognitionApp.workbenchExitMs = SystemClock.uptimeMillis()` as the FIRST statement (app-scope, because
  the IME service instance can die between Workbench and target app — the same rationale as
  `imeConfigChangeMs`); the NEXT bind reads the marker, checks it with
  `AutoStartPolicy.workbenchExitFresh(armedAt, now)` (`WORKBENCH_EXIT_WINDOW_MS = 2_000L`,
  boundary inclusive, sentinel `0` = not armed — the mirror of `RotationGate.isFresh`) and
  passes the result as `suppressFreshStart` to `entryAction(...)`. After that the marker sits
  at `0L` — one-shot.
- **IDLE branch only:** `suppressFreshStart` turns `FRESH_START` into `NONE`; `PAUSED`
  (#192/#281), `RECORDING`/`PROCESSING` and the permission pre-run remain byte-identical. Back
  WITHOUT send is therefore a normal app switch — the owner decision in the re-scoping.
- **Target state on device:** the bar appears EMPTY (`Send` off, `↺` live, timer `0:00` — the
  existing #192 look, no new UI, no new string), insertion works, `↺` deliberately starts
  a take (`startIfPermitted`).
- **Contrast with #177:** expressly NOT the deleted post-send park. That was a STATE
  with its own clearing rules; here it is a bind gate that expires through the window
  itself without consumption. A consuming `FREEZE`/`CANCEL` bind has no consequence (no take starts
  there anyway), and the F5 microphone message does not fire when `NONE` is suppressed — it
  hangs on `!hasMicPermission()`.
- **Trace:** the existing `onStartInputView` line carries `workbenchExit=<bool>` (no new
  stream); it is read BEFORE the reset, otherwise the trace would always report `false`.
- **Tests:** `AutoStartPolicyTest` +4 (IDLE both `sameTarget`, PAUSED unchanged in both
  directions, RECORDING/PROCESSING/permission unchanged, window boundaries 0/0 ms/1999/2000/2001);
  new `ImeWorkbenchExitTest` (4: the owner path through the REAL `WorkbenchActivity` → `NONE` +
  empty look + marker consumed, counter-check "next bind decides `FRESH_START` and
  starts", expired window, PAUSED in own/foreign app unchanged);
  `WorkbenchActivityTest` additionally pins the armed marker after Back.
- **Verification:** targeted classes forced green (161 tests), full suite forced green
  (`:app` 1156, `:core` 324, `:analyzer` 55 — 0 failures), `lintDebug` "No issues found",
  `assembleRelease` without `w:`. **Open: the owner's device check** (`owner-verdict`).

## 2026-12-12: #281 — the FLAT 7-second rule (replaces the #233 combined criterion; F8: the hint states the limit)

Owner decision (2026-12-12, verbatim in the issue): **every started take under 7 seconds
of recorded duration is SILENTLY discarded on an app switch** — no toast in **both**
`cross_app_keep` settings, no journal write, no Workbench append, `touched` irrelevant. Real
takes from 7 s keep the #217/#219 contract byte-identically (Keep OFF → discard toast, Keep ON →
release into recovery).

- **Cause:** the owner left a ~4 s take via app gesture and still saw the discard toast
  (screenshot in the issue). The #233 rule ("untouched **and** < 3 s") was too narrow: it knew the
  difference between "nothing dictated" and "briefly dictated" only via button contact, and the
  button is never touched in the gesture case.
- **The criterion is decoupled:** `!touched && pausedDurationMs < 3 s` → `pausedDurationMs <
  SHORT_TAKE_FLOOR_MS (7000)`. `touched` is NO LONGER an input parameter (`decide(...)` has lost
  it, the parameter that decides nothing must not exist); `markTouched()` /
  `touched` / `SessionMeta.touched` remain as the take record (pinned by
  `VoiceSessionControllerTest`) and have been inert for the leftover decision since #281.
- **Renamed because the old name would lie:** `UNTOUCHED_FLOOR_MS` → `SHORT_TAKE_FLOOR_MS`,
  `Action.CANCEL_UNTOUCHED` → `CANCEL_BELOW_FLOOR`, trace token `cancelled-untouched` →
  `cancelled-below-floor` (code + `ImePauseEntryTest` in sync).
- **"Silent" is absolute (F5):** the branch calls `VoiceSessionController.cancel(silent = true)` —
  this skips `Event.CancelledWithTranscripts` (clipboard + `cancelled_dictation_saved` toast
  of the #113 salvage), the `stt-text` evidence line remains. A sub-7 s take geometrically fills
  no 21 s slice today, so there would be nothing to salvage — but that makes the silence
  construction, not accident. `cancel()` without the flag remains byte-identical (trash, `onDestroy`, error paths).
- **Data loss deliberately accepted (owner):** every take < 7 s is lost on the app-switch path.
  The rule applies in both keep settings; with Keep ON the checkbox no longer promises
  more than the rule keeps because F8 updates the hint.
- **F8 (owner decision, added later):** `cross_app_keep_hint` states the limit ("takes of
  seven seconds or longer are secured … Takes under seven seconds are always discarded
  silently."); the **label** `cross_app_keep` remains unchanged. This **amends #281's line "No
  new strings needed"** — that line meant the **toasts** (`ime_leftover_discarded`,
  `ime_leftover_saved`, `ime_leftover_unknown_app` remain unchanged); the hint is an
  owner-authorised addition, **not scope drift**. `docs/help.html` does not repeat the
  checkbox rule (checked via grep).
- **Tests:** `ImeLeftoverPolicyTest` re-cut (boundary 6999/7000 in both
  keep settings, 0 ms and the 2320 ms zombie silent, ≥ 7000 unchanged matrix);
  `ImePauseEntryTest` (default duration 7200, the touched 1 s take **flipped** to silent
  discarding, zombie trace token updated, zombie additionally without notification);
  `VoiceSessionControllerTest` +1 (`cancel(silent = true)` emits no salvage event, the
  flag-less `cancel()` still does). Suite forced green, lint clean, release warning-free.

## 2026-12-01: #233 — the untouched take is NEVER secured (combined criterion: button is the keep signal, 3 s floor as net) — SUPERSEDED 2026-12-12 by the flat 7-second rule (#281)

Owner design decision (2026-12-01, two-stage): (a) **Principle** — a take into which virtually
nothing was dictated is per se NOT securing-worthy: *„weil sie quasi untouched ist, kann
man eigentlich schon entscheiden, dass diese nicht in die Workbench gerettet werden muss — auch
nicht wenn das IME plötzlich in einer anderen App erscheint und auch nicht wenn dieser
Kill-Switch abgedreht ist, also in Wahrheit nie."* (b) **Criterion** — from three candidates
the owner chooses the COMBINED one: `!touched && duration < floor` → silent kill. The button (⏸/↺/X)
is the deliberate keep signal; the floor is the net for everything not button-driven.
- **Floor = 3 s, NOT the issue's 2 s:** the measured A03 zombie (2026-11-29) had
  `pausedMs=2320` of room noise — a 2 s floor would have let EXACTLY this zombie through. 3 s catches
  both observed zombies (OnePlus ~0 s, A03 2.32 s); price: a real < 3 s dictation WITHOUT
  button contact (left via gesture) is silently discarded — accepted loss (parked via ⏸
  it stays secured because `touched=true`).
- **Mechanics:** `VoiceSessionController.touched` (false on every fresh take — the auto-start bind
  is the keyboard's own action, not the user's; `markTouched()` is called by the bar buttons BEFORE the
  action so `pause()`'s snapshot carries it; auto paths `keyboard-dismissed`/`onDestroy` pause/
  auto-start bind do NOT set it). It rides in the `session.meta` snapshot; a pre-#233 snapshot
  (field missing) defaults to `true` — old parked takes remain securing-worthy.
- **`ImeLeftoverPolicy.CANCEL_UNTOUCHED` is decided BEFORE the #219 keep short-circuit** — the
  kill is SILENT in BOTH keep configurations: no toast (neither `ime_leftover_saved` nor
  `ime_leftover_discarded`), no journal write, no Workbench append, trace
  `cause=foreign-app cancelled-untouched pausedMs=… touched=false`. The rest of the matrix is
  byte-identical: touched takes bypass the floor completely ("Ja." via ⏸ → secured), an
  untouched take ≥ 3 s secures as today (the net for app-gesture abandon).
- **Residual risk (documented, deliberately open):** a ≥ 3 s take of pure room noise (keyboard
  left open, gesture away) is still secured and can still produce a "Thank you."
  entry. Mitigation would be a silence/energy check at the tail — deliberately NOT in scope (#233).
- **Candidates, rejected:** candidate 1 (only `touched`) would leave every normal dictation flow born-untouched —
  a real dictation left via gesture would be silently lost; candidate 2 (only floor) discards
  a short dictation deliberately parked via ⏸. The combined one covers the gaps of each other.
- Tests: `ImeLeftoverPolicyTest` +2, `VoiceSessionControllerTest` +3, `ImePauseEntryTest` +4
  (the measured 2320 ms zombie silent with Keep ON and OFF, the touched 1 s take still secured,
  the untouched ≥ floor take still with discard toast). Suite forced green, lint 0.

## 2026-11-28: #219 — cross-app leftovers automatically become Workbench dictations (keep checkbox)

Owner reinterpretation of #217: an app-switch leftover is NO failure — the
incomplete-dictation UI (banner, leftover page, restore/share/dismiss) was
an unwanted burden for him. New rule: an Advanced checkbox `cross_app_keep`
("Keep dictations discarded by an app switch in the Workbench", default ON) decides
whether a foreign-app leftover is secured at all.

- **ON:** both securing branches confirm with ONE toast including the app name
  ("Dictation from <app> saved to the Workbench"); the app label comes via
  `SettingsStore.appDisplayName` (known-apps label → PackageManager label → package name,
  `ime_leftover_unknown_app` as fallback) and replaces the #217 duration statement.
- **OFF:** no securing at all (pre-#217 discard) and on EVERY fresh dictation state
  a toast that quotes the real checkbox name — the first wording named a
  non-existent setting (review fix `9bb3cb9`).
- **Zombie deletion is owner-blessed (orchestrator decision):** a COMPLETED
  journal session without stored text is DELETED (not merely hidden) —
  the text had long been delivered, the audio has no recoverable value; a
  merely hidden zombie session would keep burdening banner/page navigation. Log line
  `prune: zombie session …` under the tag `WorkbenchActivity`.
- **The hint remains two-way** (COMPLETED vs. failure kinds): the when-line above the
  hint names the concrete reason; the hint is action guidance.
- **Toast duration 5.5 s remains** (#207 readability decision; "one brief toast" means
  the one-toast rule, not the duration).
- Documented, not fixed: on a continued take, `releaseToRecovery()` keeps
  the preparer worker thread alive in an idle poll (50 ms) until the next fresh take —
  it cannot journal anything (transcriber cancelled, channel closed) and heals itself on the next
  `startFragmentPreparation`.
- Waves: `40ddfdc` (keep checkbox + app-name toasts), `5c766a4` (zombie pruning +
  reason-aware hint), `7bcbcca` (owned toast strip, #222 — superseded by #333), `a4d4890` (racy test fix),
  `9bb3cb9` (review fix). Tests: `ImeLeftoverPolicyTest` +1 matrix case, `ImePauseEntryTest`
  +2; 876 `:app` green, lint 0, release on BOTH devices (2026-11-28).

- (2026-11-28: "#218 — Pause corrects only the notification, never the FGS" — **SUPERSEDED 2026-11-29 by #230**: the parked take no longer holds an FGS; the entry lives in HISTORY.md, the successor decision is below.)

## 2026-11-29: #230 — Contract C, wave 2b: the silent park — PAUSED holds NO FGS any more (the deliberate #83 deviation)

- **Choice**: The FGS target map (owner decision): RECORDING → mic FGS "Listening…" STAYS; PROCESSING → FGS stays (upload in flight); **PAUSED → FGS OFF, status bar silent, always** (even with keyboard visible); IDLE → off. Both `StateChanged` handlers (IME + bound `PolishedRecognitionService`) now map PAUSED to `stopMicForeground()`/`stopServiceForeground()` instead of the #218 pause notification; the PAUSED branch of the IME `onDestroy` teardown calls `stopMicForeground()` alongside `snapshot()` + `detach()`. The #218 presentation (`paused_notification`, `ic_notification_pause`) is unreachable and deleted (strings, icon, test pins); notification policy keeps "Listening…" (RECORDING) and the PROCESSING line. Churn: rebind in RECORDING still re-asserts nothing (FREEZE branch, `foregroundAssertions` counter still correct); rebind in PAUSED with the same target starts RESUME → RECORDING → FGS again. NAV close parks via `onKeyboardDismissed()` and is thus automatically invisible; `AutoStartPolicy`/`ImeStartDecision` (#192) are UNCHANGED.
- **Reason**: Owner decision on the silent park: a paused keyboard must claim NOTHING in the status bar — no microphone, no pause sign, not even with the bar visible. This deliberately buys the #83 deviation: **without FGS the process can be reaped mid-pause** — the snapshot (`pause()` writes synchronously to disk), the fragment journal and `restore()` are now the whole contract; the paused session no longer depends on the FGS as reaping protection.
- **Tradeoff**: The Oplus reaping window mid-pause is open (documented in the handler comment); a reap costs the RAM session, not the data — snapshot + journal cover restore. The #118 "Paused…" line in the bar remains (`RecTimeFormatter`), only the status bar is silent.
- **Verification**: Pins rebuilt/new in `ImeRebindChurnTest`: `a parked take drops the foreground service - the status bar goes silent` (RECORDING → FGS on, PAUSED → FGS gone + notification cancelled, repeat PAUSED no-op, resume re-asserts fresh), `a rebind storm while recording keeps the foreground service up` (rotation mid-RECORDING, churn `fgs:0` line, FGS stays). Suite forced green, `lintDebug` green, release on the Pixel 10a; OnePlus + A03 not connected — reinstall pending.
- **Owner check (open)**: pause → status bar empty, bar shows "Paused…"; NAV close mid-take → no pause sign anywhere; same app → resume from the buffer; other app → leftover path as today (#219).
- **Supersedes**: the #218 decision "Pause corrects only the notification, never the FGS" (2026-11-28 — moved to HISTORY.md); the #83 FGS retention applies only to RECORDING/PROCESSING any more.

## 2026-11-27: #217 — the cross-app entry secures the take instead of stalling (release instead of kept)

Owner report (Markor): the keyboard came up in the pause look and stayed there —
not reproducible, longer than 1 s. The device logs (f6de166c, episode
2026-11-26) proved the path: the #152 kept branch
(`kept=audio-without-transcripts`) held a foreign PAUSED take and
suppressed auto-start (one episode >1 min, three times in a row;
the audio was the 11.976 s keyboard-switch remainder from its own Workbench).
The owner's sentence as a rule: **„Was wir in die Workbench sichern wollen, ist
immer der rohe Text — beziehungsweise das Audio, wenn noch ein
untranskribiertes Fragment in der Kette vorhanden ist."** He deliberately
revises #113's "in-flight fragments are not counted" for this path.

- **`ImeLeftoverPolicy`** (pure, beside `AutoStartPolicy`): transcripts AND
  no untranscribed audio → `SAVE_TEXT_AND_CANCEL` (raw text via
  `DictationStore.append` into the Workbench, then the unchanged #113 cancel:
  clipboard + toast, journal goes — nothing untranscribed remains).
  Untranscribed audio (queued backlog, PENDING in the journal or
  uncut tail) → `RELEASE_TO_RECOVERY`. No audio → `CANCEL_ONLY`
  (lossless as before the guard).
- **`VoiceSessionController.releaseToRecovery()`**: ends the take WITHOUT
  destruction — `ensureFragmentPreparer` (restored case, manifest prefix),
  `prepareTailSync` (the spool remainder after the last cut becomes the last
  fragment), then EVERY committed fragment without a journal record becomes synchronous
  PENDING (the queued backlog never reaches the worker's write-ahead log;
  the `readRecord` guard prevents a DONE downgrade). Then:
  `transcriber?.cancel()`, forget session, clear snapshot, IDLE — the
  journal session survives as the recovery contract. `null` (the take stays,
  old kept state) if NOTHING was journaled — the release never becomes
  a silent loss.
- **IME side**: fresh start IMMEDIATELY in every branch (the keyboard never comes
  up stalled again); toast (#207, 5.5 s, "Leftover take (0:12) saved —
  the Workbench will transcribe it") WHILE the new dictation is already recording;
  `kickRecovery` → `RecoveryCoordinator.startManual(releasedSid)` — the
  out-of-band transcription starts at the cross moment and yields to the live dictation at
  fragment boundaries (#185 wiring); `onFinished` stays
  owned by the visible screen, the IME never sets it.
- **Constructively duplicate-free**: the text branch deletes the journal (nothing to
  recover), the release branch does NOT append — recovery creates ONE
  full raw-text entry, including the text provisionally streamed into the
  origin app (that is the same transcript pool, not a separate store).
  The commit boundary ("unless committed into the origin app") is the
  path's condition of existence: a committed take never exists as a
  PAUSED corpse.
- **Unchanged**: the trash (`flush` + #113 clipboard salvage), the X
  (pauses + switches, #155 — it never discarded; the owner read it as discard
  — exactly this misreadability was the second finding), `ImeStartDecision`,
  the #185 recovery semantics. Glyph swap: the switch button carries the
  #65 keyboard icon again; `ic_close` was dead after the swap and is removed
  (#195 rule).
- **Tests**: `ImeLeftoverPolicyTest` (3), `VoiceSessionControllerTest` +2
  (release keeps journal; no downgrade of an AUTH-PENDING), `ImePauseEntryTest`
  (release + fresh start + kick + trace; no-audio cancel),
  `ImeSwitchGlyphTest` (2, static XML guard). Suite + `lintDebug` green,
  release installed on the A03; the OnePlus gets it on next
  plug-in. Known probe bias: `untranscribedAudioPending()` over-approximates
  against a restored-without-preparer take (whole spool) —
  the safe direction.

## 2026-11-24: #201/#204 — the bar without a recording is a perfectly normal pause state at 0:00

Owner report: after sending, to the right of the checkbox stood "Sent — ↺ starts a
new take" (or "↺ starts a new take" in fresh IDLE). „Das brauche ich
überhaupt nicht. Es soll ein ganz normaler Pausezustand bei 00:00 Minuten sein."

- **Decision: no stage line without a recording.** `applyUiState` shows the
  stage line only in `PROCESSING` any more (there the events write it). In `IDLE`
  it is GONE — the timer (`0:00`) is the only text. The strings
  `ime_no_take`/`ime_post_send_parked` are deleted (lint would have reported them as
  unused).
- **Unchanged:** the bar's shape (Send disabled, ↺ live with
  `ime_new_take_desc`, Gear/X live, timer visible at `0:00`) and the park's effect
  (#177: suppresses auto-start after a send). The difference
  between "just sent" and "never sent" is therefore exclusively
  invisible — it lives only in the flag any more.
- **Why no replacement text.** An explanation of what ↺ does is a third statement
  about a state the user reads as pause. The content description ("New take")
  carries the meaning for screen readers; on screen the pause stays a pause.
  Deliberately accepted: a fresh IDLE and a freshly
  parked IDLE are pixel-identical — distinguishable only by behaviour
  (no auto-start after the send, field switch ends the park).

## 2026-11-24: #198 — a Throwable in the capture/worker thread parks PAUSED, it does not kill the process

Noticed via the test suite: a fork died with `exit value 2` and **without** a
test failure. The cause was no heap problem (which the comment in
`build.gradle.kts` had claimed since #86/#131), but the app's own, JVM-global
`Thread.setDefaultUncaughtExceptionHandler` in `PolishedRecognitionApp`, which ends with
`Process.killProcess(...)` + `System.exit(2)` — in Robolectric the
application lives in the test JVM, so **one** unhandled Throwable on a
background thread kills the whole fork, silently.

The Throwable was real: `IllegalArgumentException: PCM range […] beyond buffer (0B)`,
thrown by the `FragmentPreparer` worker while `VoiceSessionController.flush()`
truncated the spool under it.

- **Order:** `flush()` stops and joins the worker **before** truncating.
- **Worker/AudioRecorder:** no Throwable leaves the worker loop or the
  capture thread; an error reports `onCaptureFailure`, and the controller parks
  the recording PAUSED with its audio (#84 park) instead of crash dialog + app kill.
- **Handler:** logs the Throwable before the process ends (`Log.e`) — an
  exit-2 fork is now diagnosable instead of silent.
- **Tests:** `CaptureThreadGuard` replaces the handler in the live-take classes
  and turns a caught Throwable into a readable test failure.

## 2026-11-23: #192 (addendum) — ONE bar without a recording (parked at 0:00), and a cancel destroys only what it can yield

Two owner decisions after the first #192 commit. Both are small and
change only the "nothing buffered" state and the automatic cancel.

### "fresh idle should advance to a parked at 00:00"

There is only ONE bar without a recording any more. `State.IDLE` always renders the
parked form: layer (Send) disabled — there is nothing to send —, ↺ live with
`ime_new_take_desc` ("New take"), timer visible and pinned at `0:00`.
~~Stage line either `ime_post_send_parked` or `ime_no_take`~~ — **the
stage line has been gone in IDLE since #201/#204** (see the newer entry above).

- **Why.** Two looks for the same state ("nothing buffered") was one
  too many, and fresh IDLE read as a normal, dead idle. The rule
  behind it is the owner's: **a control is live only when
  pressing it does something.** Therefore the layer is always disabled in IDLE
  (pressing would send nothing) and ↺ is always live (pressing starts a
  recording). ~~The difference between "just sent" and "never sent anything"
  is only the SENTENCE, not the shape — the park flag still controls
  auto-start suppression after a send (#177) and the stage line.~~
  **Since #201/#204 there is no sentence any more either** (owner: „ein ganz normaler
  Pausezustand bei 00:00"); the park flag controls only
  auto-start suppression after a send (#177).
- **The ↺ tap had to follow suit.** The click handler previously started only
  `if (postSendParked)`; in fresh IDLE ↺ was thus live without effect — exactly
  the state the rule forbids. Now the tap clears the park flag (if
  set) and always calls `startIfPermitted()`.
- **No second state, no controller knowledge.** The park remains pure
  IME UI (`service/PostSendParkingPolicy`, controller is really IDLE): PAUSED
  still means "audio buffered, resume pending" (#67/#84/#134), and a park
  there would resurrect an already delivered dictation recording.
- **Visible consequence for #192 (b) on the device:** a real pause shows
  buffered time and active Send, the no-take bar `0:00` and a dead
  layer — the difference is readable without layout change.

### A cancel may destroy only what it can yield

The foreign-app path (`AutoStartPolicy.FRESH_START`) cancelled every PAUSED recording
via the #113 path. But with a recording restored from the snapshot, the
`FragmentTranscriber` has not run at all yet: there is audio but
no transcripts — `cancel()` then deletes the journal session without clipboard
and without toast. Exactly the silent destruction that #152 exists against.

- **The question before the cancel.** `FragmentTranscriber.peek()` is a
  NON-destructive look at what `cancel()` would return (`null`
  as long as nothing is transcribed); `VoiceSessionController.salvageableText()`
  is the same look at controller level (plus `isNotBlank`). A second
  call yields the same, and the following `cancel()` still yields it —
  a consuming look would turn the guard into exactly the loss it
  prevents (tests on both levels).
- **The rule.** Foreign app + PAUSED + buffered audio + no transcripts ⇒
  **no cancel and no fresh start**: the recording stays PAUSED (in its
  app, buffered time visible, trash = explicit discard), the
  trace line reads
  `pause cause=foreign-app kept=audio-without-transcripts pausedMs=<n>`. If there is
  text to salvage, the #113 path runs unchanged (clipboard + toast + fresh);
  if the pause holds no audio at all, the cancel is permitted as well — it destroys
  nothing then.
- **Deliberate consequence:** a foreign app can NO LONGER silently
  sweep away a paused recording. The price is a deliberate tap (trash)
  or a send in the own app — the only way #152 allows.

- **Tests:** `ImeNoTakeBarTest` (3: fresh IDLE = parked at 0:00; ↺ tap
  starts; ~~after send only the stage line differs~~ — since #201/#204
  the sentence is gone too, park and fresh IDLE are pixel-identical),
  `ImePauseEntryTest` rewritten
  (park vs. pause with `0:00`/buffered time; foreign app with audio without
  transcripts stays PAUSED + trace line; pause without audio is ended),
  `FragmentTranscriberTest` +2 (`peek` non-destructive, `peek` null without
  transcripts), `VoiceSessionControllerTest` +2 (`salvageableText` = what the
  cancel yields and consumes nothing; null with audio without transcripts).
  **No version bump** — the app stays 1.5.1 / 10501.

### Owner answer 2026-11-24 — the post-send look was never wanted (variant "A")

To the issue's last open question (must the post-send bar be *distinguishable*
from a pause?) the answer came in two steps. The owner did not want
this state at all: „ein ganz normaler Pausezustand bei 00:00"
(#201/#204, no sentence any more). And on the follow-up whether this meant only the **looks**
(A) or also the **behaviour** — that is, auto-start after a
send should no longer be suppressed (B) — came **A**.

- **Consequence:** `postSendParked` stays unchanged (pure IME UI, suppresses
  only auto-start; field switch and keyboard dismiss clear it). No ticket
  for B, no code change.
- **Consequence for the issue:** the acceptance point "visually distinguishable" is
  **replaced, not implemented** — there is nothing to distinguish because the
  "too deep pause" no longer exists. #192 is thereby device-verified
  (`f6de166c`, 2026-11-24) and closed.

## 2026-11-23: #192 — a pause belongs to ONE app: the same one always continues, a foreign one salvages and replaces

A pause was anonymous: `pause()` set PAUSED, and the next bind decided
"PAUSED + same field → continue" — regardless of WHO paused. On the
owner's OnePlus this destroyed a recording: X (keyboard switch) paused at 20:17,
automatically continued 3.6 minutes later, and the next send carried
the old audio along (`INSERTION length=1125` at 20:23:44; the audio was from
before 20:17). The decisive question is not "is it paused?" but "does
this recording belong in the app that now binds the keyboard?".

- **The rule is the shortest possible: the same target app ALWAYS continues.**
  Pause button, X (#155), nav-bar close, a hidden keyboard window and
  a recording restored from the #67 snapshot after process death/reboot
  behave identically: return to the same app → `RESUME` (audio is
  appended). **No time window, no "needs ↺", no special case for
  restore** — owner, after two corrections to a first draft with
  a 10 s window: "continue even after ten seconds", then "always continue, no
  exceptions". Elapsed time must never decide over a recording. **Exception since #290 (2026-12-15):** does **not** apply on a numeric field
   (`TYPE_CLASS_NUMBER|PHONE|DATETIME`): the bind hands the field over via
   `switchInputMethod`, `AutoStartPolicy.entryAction` gets
   `fieldAcceptsDictation = false` and returns `NONE` in every state — the take
   stays PAUSED and is continued on the next text field of the same app.
- **A foreign app ends the recording via the existing #113 path.**
  Different target package → `FRESH_START`: `cancel()` (copies already transcribed
  fragments to the clipboard + toast) and a fresh empty recording.
  That replaces #134's FIELD comparison for PAUSED: a different field of the SAME app
  is still "my own dictation" and is continued.
- **The only remaining state is the target package.** When pausing, the controller remembers
  `callerPackage` (`pausedPackage()`), clears it in
  `resume()`/`cancel()`/`stopAndTranscribe()` and writes it into the
  EXISTING process-death snapshot (`cacheDir/session.meta`, additive and
  nullable — a pre-#192 snapshot still parses and falls back to the last
  served field). No Workbench entry, no journal session, no
  further state.
- **Deliberately NO `PauseReason` taxonomy.** A first draft had an enum
  (`USER_PAUSE`/`KEYBOARD_SWITCH`/`KEYBOARD_DISMISSED`) plus
  `SALVAGE_AND_FRESH`. After the final rule the reason decides NOTHING
  any more — "same app → continue, foreign app → salvage" applies to every pause path
  — and a type without a decision is dead weight. Removed (owner: "do not
  keep a taxonomy that carries no decision"). What remains: `AutoStartPolicy`
  gets only `(state, sameTarget, permission)` → `RESUME` /
  `FRESH_START` / `NONE`; the reason stands as a pure label in the existing
  `pause cause=… pkg=…` line in `ime-lifecycle.log` (no new stream).
- **A disappearing keyboard window pauses a running recording.**
  Previously it kept running invisibly (measured `20:13:36 onWindowHidden
  state=RECORDING`); now `onWindowHidden`/`onFinishInputView` pauses — but
  only without rotation signal (`configChangeInProgress`, fresh `RotationGate`),
  otherwise every rotation would stop the recording (#83, Oplus rebind storm).
  `ImeStartDecision` remains unchanged; the delayed PROVISIONAL_FREEZE
  resume (500 ms) now calls the SAME decision instead of unconditionally `resume()`.
- **Restore is no longer a FREEZE case.** `ImeStartDecision` loses the
  `restored` parameter: "always continue, no exceptions" means that a
  recording restored from the snapshot is also decided on the FIRST bind
  (same app → continue). Only rotation still freezes — there the
  session is alive and the bind is a re-creation, not a return.
- **The post-send park ends with the keyboard.** "if after send I close the IME
  with nav, and then tap to edit text, it should just start a new dictation" —
  `PostSendParkingPolicy.Event.DISMISSED` clears the park (previously it held
  it); for the standing keyboard #177 remains unchanged.
- **The park no longer looks like a deep pause.** ↺ carries
  `ime_new_take_desc` ("New take"), Send stays disabled, the timer stays
  hidden; a real pause shows buffered time and active Send. No
  layout change, no colour. (**Superseded on 2026-11-24 by #201/#204:** since
  the #192 addendum the timer is visible at `0:00`, and there is
  no stage line any more.)
- **Deliberate consequence (owner decision, not an oversight):** a recording
  paused the day before can join a much later dictation session in the same app.
  That is the price of "always continue, no exceptions".
- **Tests:** +18 (`:app` 642 → 660): `AutoStartPolicyTest` as matrix,
  `ImePauseEntryTest` (11: closing → same app; foreign app → salvage +
  fresh; restore → same app; different field of the same app; X × pause button;
  rotation storm; hide RECORDING; park end on close; park vs. pause),
  `VoiceSessionControllerTest` +5 (target remembered/deleted/snapshot round-trip),
  `ImeStartDecisionTest` (restore no longer falls under FREEZE),
  `PostSendParkingPolicyTest` (DISMISSED clears). **No version bump** — the
  app stays 1.5.1 / 10501.

## 2026-11-23: #118 Phase C — a rebind skips identical work instead of repeating it

A rotation delivers a rebind **storm** on Oplus (several
`onStartInputView → onConfigurationChanged → onFinishInputView` cycles on
the same instance; PITFALLS). The session has survived it since #113
(`ImeStartDecision` FREEZE) — what remained visibly ugly was the WORK per cycle:
`applyUiState` repainted every button, `startMicForeground` entered
`startForeground` again, `updateNotification` rewrote the notification, and
`setFlashing` restarted the mic button's breathing animation — `startBreathing()`
cancels the `ValueAnimator` and creates a new one, so the phase jumped
back on every cycle. That was the most conspicuous hitch ("far from clean").
Phase C is pure coalescing: identical work is skipped. Nothing changes at
TEXT insertion (`commitWithSpacing`, `pendingResult`, the
#113 salvage and the #186 rescue paths are untouched), nor in WHAT is
rendered — only in whether an identical repetition runs.

- **One pure policy, four questions.** `service/RebindChurn` (Android-free,
  table test `RebindChurnTest`): `render(previous, next)` over a
  `UiSignature` (`state`, `postSendParked`, `llmForcedOff` — exactly the inputs
  `applyUiState` reads), `notify(previousText, nextText)`,
  `assertForeground(alreadyAsserted)` and `startBreath(currentlyFlashing,
  nextFlashing)`. Every function answers `false` for an UNCHANGED input;
  so only identical repetition can be skipped, never a real
  change.
- **Render hangs on a signature, a new view always paints.** In
  `onCreateInputView`, `invalidateUiRender()` runs before the terminal
  `applyUiState()`, so every newly created view paints exactly once (also after
  a rotation). The price: on skip, `updateRecTimer` and
  `updateLanguageEnabled` do not run along — the tick keeps posting itself (it
  returns only when not RECORDING), and `refreshQuickSettings` (every bind)
  calls `updateLanguageEnabled` anyway.
- **The FREEZE re-assert is now per-instance.** `startMicForeground`
  skips `ServiceCompat.startForeground` when THIS instance already holds the
  microphone FGS (`foregroundAsserted`, set AFTER the successful
  call, cleared in `catch` and in `stopMicForeground`). The old rationale
  ("the previous instance may have died") applies exactly to a NEW instance —
  its flag starts `false`. Because an assert brings its own notification,
  it counts as `fgs` and never additionally as `notify`.
- **The notification follows the TEXT, not the event.**
  `lastNotificationText` (cleared in `stopMicForeground`) prevents the
  identical post; the FGS skip path only repairs the text — after a
  failed session "processing" would otherwise stand over a new recording.
- **The breathing animation is touched only on a real state change.**
  `startBreathing()` increments `breathStarts`; the counter is the proof that a
  cycle does NOT restart it.
- **Measured in the EXISTING stream — no new channel.** The
  `onStartInputView` line in `ime-lifecycle.log` now ends with
  `churn=render:<r> fgs:<f> notify:<n> breath:<b>`; the four `internal var`
  counters are zeroed directly after the log, so every line describes
  the interval that just ended. An identical repetition writes
  `churn=render:0 fgs:0 notify:0 breath:0`; the first line after a new
  view carries `render:1` (the mandatory paint).
- **Boundary.** An IME cannot prevent rotation (see "Rotation
  cannot be blocked by an IME" below) — Phase C makes the storm cheap, not
  invisible. Phase B is handed over to #190 (addendum in the Phase A entry).
- **Tests:** +14 (`RebindChurnTest` ×11 table cases; `ImeRebindChurnTest` ×3 —
  the trace line with `churn=render:0 …` for the second bind, the
  `fgs`/`notify` coalescing including a real text change, and a REAL
  RECORDING rebind that does not restart the breathing animation). Suite 1001 green
  (12 skipped), `lintDebug` clean, `assembleRelease` green, no version bump.

## 2026-11-22: #186 — a raw rescue is NO completion; an empty rescue is never inserted

The device test of the #186 flight (Samsung SM-A032F, aeroplane mode on, raw mode on,
release `147d404`) refuted the core of the feature: the session was completely
offline, all fragments failed — and `runTranscription` still returned
`Result.success("")`. The success branch of `stopAndTranscribe` marked the
journal session as done and deleted it; the IME inserted an empty string
and said nothing. Neither Workbench nor toast: the dictation was gone, although the
feature is called "nothing gets lost". Four rules follow from this.

- **Completed + delete only without rescue.** `journal.markCompleted(sid)` and
  `discardFragmentSession()` run in the success branch only when
  `rescuePartial == null`. A rescue keeps its journal session (all
  fragments remain PENDING with their recorded failure class), so
  `recoverableSessions()` lists it as an unfinished dictation and the reason stays visible.
  The memory cache (transcriber/preparer) drops as before — the
  journal copy is the durable one, not `cacheDir`. Thus a rescue is
  expressly NOT a `completedAtMs` case, although text was delivered: delivered
  ≠ done.
- **The reason travels with the event.** `Event.PartialInfo` carries additively and
  defaulted `failure: SttFailure?` and `message: String?` (both with default,
  every existing construction compiles unchanged). An observer can
  thus say WHY a rescue happened (OFFLINE vs. 410) instead of only "something
  is missing". `deliver()` still consumes the field exactly once.
- **An empty rescue is NEVER inserted — and is never silent.** The IME inserts
  the text only if it is not empty, and ALWAYS shows exactly ONE toast:
  failure-class hint (`SttFailureText.resFor`) + technical reason +
  `ime_rescue_saved` ("The recording is saved in the Workbench — Retry STT
  there."). No additional generic error toast — the dictation is
  saved, just not fully transcribed.
- **The delegated mic path agrees.** `PolishedRecognitionService` reports a
  rescue with empty text as `error` (reason via `mapRecognitionError`) instead of as
  an empty `results` success — and expressly does NOT call
  `controller.cancel()`: that would delete, via `discardFragmentSession()`, exactly the
  journal the rescue saved.
- **The Workbench Retry STT is the completion path.** A rescued dictation
  can become complete only there (or automatically after the next network run),
  because the IME session ends with the rescue. Clean success
  remains unchanged (Completed + delete) — both halves are pinned by
  controller tests, not only the new one.

## 2026-11-22: #186 — the gate reads VALIDATED, reconnect is foreground-only, and an offline dictation is a state, not an error

A dictation recorded without usable network is not a failure: nothing is
asked, the fragment is recorded as `OFFLINE`, the session
remains in the ring as an unfinished dictation with a reason — and it transcribes once
the network is back. Six decisions, all agreed with the owner
(privacy and battery: nothing uploads in the background).

- **The gate reads `NET_CAPABILITY_VALIDATED`, not "connected".** A
  captive portal or a Wi-Fi without upstream is connected and still not
  usable; VALIDATED is exactly the signal with which the OS routes too. The
  query (`network/AndroidNetworkStatus`) is a pure read via
  `activeNetwork → getNetworkCapabilities`, every `null` step is `false` —
  in doubt it is saved instead of sent. No new permission:
  `ACCESS_NETWORK_STATE` has been in the manifest since forever.
- **One place, two consumers.** `SttRequestRunner` and
  `TranscriptionPipeline` get `isOnline: () -> Boolean = { true }` (the default
  keeps every existing caller unchanged); `PolishedRecognitionApp` injects
  ONE lambda that live path, `JournalReplay` and the legacy chunk path
  share. It is checked with `NetworkGate.shouldAttempt` — a
  non-suspending snapshot, no callback registration per fragment
  (see PITFALLS).
- **`OFFLINE` is a class, not an error text.** `SttFailure.OFFLINE` beats
  every other input (no request went out, so no status and
  no exception describes the situation better); `attemptsFor(OFFLINE) = 1` is unreachable by contract
  and exists only so the table stays total. The runner returns
  the class BEFORE every log/record — a gated fragment creates neither
  `stt-upload` nor `stt-latency`, because nothing went out. If a connection
  dies MID-request, the gate is read again: network gone → OFFLINE, otherwise
  it remains the #183 TRANSIENT.
- **The session latch counts OFFLINE too.** `FragmentTranscriber.blockedFailure`
  now knows AUTH, BUDGET and OFFLINE: a 3-fragment dictation offline costs
  ZERO requests, every fragment ends up PENDING with class `OFFLINE` and its
  composed upload in the journal — nothing is silently discarded.
- **Reconnect is foreground-only.** No service, no WorkManager, no
  background upload: `network/ReconnectMonitor` (`registerDefaultNetworkCallback`)
  is started by the Workbench in `onResume` and stopped in `onPause`.
  It fires only on the EDGE (`reconnectFires(validated,
  previouslyValidated) = validated && !previouslyValidated`), because
  `onCapabilitiesChanged` arrives several times for the same network — otherwise every
  repeat callback would start a recovery run. The edge rule is pure and lives in
  `NetworkGate`, so test and production use the same rule. Plus the
  two other paths: the next Workbench entry and the manual
  Retry STT — so even without callback every session heals.
- **NO age rule in the journal.** The 256 MB cap holds everything, nothing expires,
  so nothing can silently disappear — the issue's demand ("either
  keep or discard with documented reason") is fulfilled by KEEPING.
  An `offline_expired` reason deliberately does not exist: it would have introduced a second
  discard kind for which there is no occasion.
- **No new UI.** The ring from #188 renders the reason from `RecoveryReason`;
  #186 supplies only `Kind.OFFLINE` (auto-retryable, "Offline — saved, will
  transcribe when online") and the IME line `ime_stt_offline`. The parked
  IME state after a failure remains unchanged — no new
  controller state.
- **The LLM call is gated just the same.** Offline, the pipeline returns
  `SttFailure.OFFLINE` and saves the RAW text (`PipelineOutcome.rawText`) —
  the half that the recording cost is never lost; both
  `finishTranscription` and the manual `polish`.
- **Rejected:** a background upload (privacy/battery and a second,
  invisible writer to the same provider), a persisted
  offline queue (the journal IS the queue), and an age rule for unfinished
  sessions.

## 2026-11-20: #182 — the journal holds the COMPOSED upload, not the bare fragment

A dictation is irrecoverable work; the recovery contract must not depend on the
retention slider or on `cacheDir`. The journal is therefore its own
store under `filesDir/journal/<sessionId>/`, not an appendage of the evidence store.

- **Composed upload instead of bare fragment:** the pre-roll costs ~1 s per
  fragment (~2%) but makes every retry **byte-identical** to the first attempt
  — exactly the property #184 (idempotent uploads) builds on — and
  frees a later re-run (#185) from pre-rolls that no longer exist in the cache.
- **Journal ≠ evidence store:** `AudioEvidenceStore` is a forensic
  archive, controlled by the slider, copied to `externalFilesDir` (adb-readable).
  The journal is the recovery contract, always on, in `filesDir`. Two purposes,
  two stores — no shared retention model.
- **The fragment root stays in `cacheDir`:** moving the preparer to
  `filesDir` would be cheaper (no double copy) but would mix the working set with
  the durability record; `startFragmentPreparation` prunes the
  directory to **one** session and would thereby delete an unfinished
  dictation.
- **No age cap, only a size cap (256 MB):** deleting unfinished work by age
  is exactly the window in which the user would have to act; order
  is oldest-first, the newest (and a named live) session
  always survives, every cleanup is logged.
- **No scanner in #182:** `unfinishedSessions()` is deliberately NOT built —
  cold-start detection belongs to the recovery UI (#185), which alone knows
  what it wants to display.
- **`SessionDirTime` extracted:** evidence store and journal sort their
  session directories by the same #132 rule; the private copy in the
  evidence store became the shared class, `AudioEvidenceStoreTest` stayed
  green as regression proof.

## 2026-11-20: #174/#177 — post-send is a UI park state, not a controller state

**[superseded by #277: the park is DELETED (`PostSendParkingPolicy`,
`postSendParked`, the auto-start gate). A successful send closes the
keyboard via `requestHideSelf(0)`; the next bind records (F6). The
controller-state part below ("why no PAUSED") remains valid.]**

After a successful send the keyboard stays standing (#174) — but the
next bind immediately started a fresh recording because auto-start (#165)
kicked in unchanged. #177 solves this in the IME, not in the controller.

- **Decision:** the pure `service/PostSendParkingPolicy.decide(state,
  parked, event)` plus the IME flag `postSendParked`, set in
  `handleCompletedSuccess`. The parked bar renders ▶ (`ic_resume`,
  enabled), Send and Flush disabled, Gear/X enabled, timer hidden.
- **Auto-start is suppressed entirely:** `requestAutoStart` exits with the
  parked flag before the entire #165 path, including the delayed
  first-draw starts. ▶/Send clear the park and start a fresh
  recording.
- **Field change clears the park** (`onStartInputView` clears the flag);
  the same field (rotation, hide/show) stays parked; `DISMISSED`
  changes nothing.
- **Why no controller state:** after sending, the controller is really
  IDLE. A forced PAUSED would break the repo-wide meaning of PAUSED
  ("audio ready, resume pending", #67/#84/#134) and could revive
  an already delivered dictation.
- **Rejected:** (a) controller state PAUSED — rejected; (b) leave IDLE
  and gate only auto-start — rejected, because the bar would then suggest "send/
  record" instead of "▶ starts new".
- **Price:** the flag is instance state and dies with the IME service — a
  service death after sending behaves on the next bind as before #177.
  ▶ is a restart in effect; the content description remains
  `ime_resume_desc`.
- **Tests:** `PostSendParkingPolicyTest` (12), `ImeCompletedHandoverTest`
  (3→6). **NO version bump (owner policy).**

## 2026-11-19: #165 — the auto-start waits for the first IME frame, and a blocked mic aborts the take

- **The window gate is the first DRAW, not a platform callback.** AOSP API 36 `InputMethodService.showWindow()` calls `onWindowShown()` *before* `mWindow.show()` (lines 3196 vs 3201), and `isInputViewShown()` is `mDecorViewVisible`, set earlier still in `prepareWindow()` (3297). Both would have started the microphone FGS inside the exact gap that costs the while-in-use grant. So `AutoStartTiming` + a `ViewTreeObserver.OnDrawListener` on `ime_root` own the decision, and only a real frame releases a parked auto-start. This is the platform contract, not a ROM quirk: the emulator reproduced the reporter's `New WIU:DENIED` byte for byte.
- **Warm windows keep the old behaviour.** Field-to-field switches and returns happen with the window still drawn (`windowDrawn` stays true between shows), so they start immediately; only a cold bind can defer. The rotation FREEZE path (#83/#157) is untouched — its `startMicForeground()` re-assert belongs to a session that already holds the grant.
- **The 1500 ms timeout drops only a window that is not coming up (owner decision: 1500 ms).** Measured while proving the fix: the first frame arrived **1.1 s** after the bind on a loaded AVD, uncomfortably close to the limit. So on timeout the decision is `AutoStartTiming.onTimeout(windowDrawn, isInputViewShown())`: still showing → keep waiting, not even showing → drop (the client-hides-the-keyboard-on-IME-change case). A slow cold start therefore never loses the dictation, and a hidden keyboard never records.
- **Layer 2 aborts, it never retries (owner decision).** `MicAccessPolicy` checks 400 ms after a start for an app-op `MODE_IGNORED`/`MODE_ERRORED`, `AudioRecordingConfiguration.isClientSilenced()`, or an `AudioRecord` that never initialized; any of them cancels the session and toasts ("Microphone unavailable — tap the mic to start again") instead of uploading noise. Deliberately one-shot: a retry needs its own state machine and can loop, while the manual tap lands in a now-visible window anyway.
- **NO version bump (owner policy).** The fix rides the next release; the reporter confirms on the S24 Ultra before the issue closes.

## 2026-10-13: #134 — a paused leftover on a DIFFERENT field is salvaged and replaced by a fresh empty recording (same-field auto-resume kept)
- **Owner problem:** after #133 the keyboard hand-back is the normal flow, and the owner invokes Polished from another typing keyboard (system IME picker). Expected: a fresh dictation — empty buffer, straight into RECORDING. But a leftover PAUSED session auto-resumed even on a DIFFERENT field (deliberate per the #65/#83 "auto-resume PAUSED on a different field" clause), so an old paused dictation (hand-pause, gear/switch detour, parked failure) could resurrect hours later in a different app, appending new audio to the old buffer.
- **Decision (two owner answers):** PAUSED + **different field** → discard via the NORMAL CANCEL PATH (#113 salvage: already-transcribed fragments → clipboard + toast) then a fresh empty recording auto-starts. PAUSED + **same field** → unchanged auto-resume (#65's pause→detour→return flow survives). The discriminator is the existing `RotationGate` same-field identity — a same-field rebind can never be a genuine field change (#83), so "same field" reliably means "returning to my own dictation". The delegated RecognitionService route needs no change (`onStartListening` already cancels leftovers and starts fresh), and the process-death restore stays FREEZE-parked for a manual decision.
- **Shape:** `AutoStartPolicy` collapsed from two booleans (`shouldAutoStart`/`shouldAutoResume`) into one pure `entryAction(state, sameField, permission)` → `RESUME | FRESH_START | NONE`; the IME's `onStartInputView` tail maps it (FRESH_START cancels first iff PAUSED — salvage — then `startIfPermitted()`). `ImeStartDecision` is UNTOUCHED as a decision (PROCEED still covers different-field PAUSED) — only its doc line changed; the behaviour change lives entirely in the action mapping, which keeps the FREEZE/PROVISIONAL_FREEZE paths and all their tests intact.
- **Tests:** `AutoStartPolicyTest` rewritten for the matrix (9 cases: IDLE both fields, no-permission across all states, PAUSED same→RESUME / different→FRESH_START, live states→NONE); suite green, pre-push green (no flake).

## 2026-10-10: #118 Phase A shipped — insertion breadcrumb + tagged deliveries (`99b2e46`)
- **Choice**: The rotation partial-insertion investigation ships INSTRUMENTATION first (no behaviour change), because the owner's answer — "no send, text appeared on rotate" — has NO code path: `commitWithSpacing()` is the only editor-insertion site, and `Event.Completed` is emitted only from the live `deliver()` or the `pendingResult` re-emit in `attach()`. (a) `Event.Completed` gained `redelivered: Boolean` (came from the `pendingResult` hold after rotation, #83) and `partial: PartialInfo?` (`failedIndex`, `chunkCount` — a raw-mode rescue delivery whose joined text is incomplete by construction). (b) `pendingResult` now holds the whole `Event.Completed`, so `attach()` re-emits it with `redelivered = true`. (c) A new evidence stream `insertion.json` records every insertion: `surface` (`ime`|`service`), `reason` (`LIVE`|`REDELIVERED`|`RAW_RESCUE_PARTIAL` via the pure `service/InsertionTrace`), text `length`, origin-vs-current `FieldId` (captured at send in app-scoped `PolishedRecognitionApp.imeSessionField`) and `InputConnection` presence. The `RecognitionService` surface logs the same stream because the caller (Gboard etc.) inserts our returned result itself — the IME site cannot see that flow. (d) `rescuePartial` in the controller carries the rescue detail from `runTranscription` to `deliver`, reset per run so it cannot leak.
- **Reason**: the owner's four answers (flow unsure; perceived no-send; raw mode varies; partial → clipboard + toast, retry = paste) leave the MECHANISM unpinned — both ranked causes (raw-rescue partial, `pendingResult` re-delivery) require a send, so shipping the Phase B delivery policy first would risk fixing the wrong thing. Phase A is cheap and makes the next repro conclusive.
- **~~Planned next (Phase B)~~ — SUPERSEDED 2026-11-23 by #190, do not build.** The planned pure `InsertionDecision` at the insertion point (LIVE success → COMMIT; REDELIVERED + same field → COMMIT, to preserve #83; REDELIVERED + changed field → clipboard + toast; RAW_RESCUE_PARTIAL → clipboard + toast) IS #190's final classification `MISMATCH` (changed field ⇒ clipboard, no auto-commit) plus its before-window guard — building it here would write the same policy twice (see the #190 entry). The raw-rescue half of Phase B shipped with **#186** (an empty rescue inserts nothing and always explains itself; a non-empty one inserts *with* a toast that names the reason). The defect suspected then was no delivery-policy question anyway: the reports "partial text / much missing" were the #119 WAV pre-roll regression (`580cc38`), and Phase A's breadcrumb showed `reason: LIVE` for every insertion. **Phase C (storm UX) shipped on 2026-11-23 — see the `#118 Phase C` entry above**; Phase D (on-device matrix) remains owner work.
- **Tests**: +5 (`InsertionTraceTest` ×4; `VoiceSessionControllerTest` ×1 raw-mode rescue partial marker, plus the `redelivered` assertion in the existing stash test). Full suite green; `pre-push` hook passed.

## 2026-09-19: Pipeline failure parks as ordinary PAUSED, PCM preserved (#84, OPEN)
- **Choice**: `VoiceSessionController.stopAndTranscribe()` uses non-destructive `AudioRecorder.stopPreservingBuffer()` (new; existing `stop()` delegates to it + `flushBuffer()`); the buffer is discarded only after a successful upload. On pipeline failure the session parks as ordinary PAUSED — audio stays buffered (retry re-sends, resume appends), `accumulatedMs` preserved, disk snapshot re-written for #83 `restore()` coverage. `CancellationException` is rethrown (a user `cancel()` during PROCESSING must not resurrect as PAUSED). IME unchanged: existing failure Toast fires, no hide, PAUSED bar offers send/resume + editable language/Raw settings. Owner decisions: IME stays visible, Toast as-is, no special retry — "as if the send never happened"; inherits #83 auto-resume on field return.
- **Reason**: Owner request — network loss discarded the dictation; now the user fixes connectivity and taps send again.
- **Tradeoff**: Returning to the field after a failure auto-resumes the mic (standard #65/#83 PAUSED behavior) instead of waiting still-paused — retrying the exact bytes requires sending without leaving the field. 6 new tests (4 controller + 2 recorder); suite green + `assembleRelease` green. On-device feel-check pending.

## 2026-09-19: Flush button discards PCM keeping session mode + unit-test worker heap 1536m (#86, OPEN)
- **Choice**: New `ime_flush_button` (4th bottom-row button, `ic_delete` + `recording_icon_tint`, "Discard recording") — `AudioRecorder.flushBuffer()` resets `bufferStream` + speech-begin latch without touching the live `AudioRecord` thread; `VoiceSessionController.flush()` keeps the mode (RECORDING keeps capturing into a fresh buffer with restarted timer, PAUSED stays paused with zeroed timer), clears the disk snapshot (no #83-restore ghosts), keeps the UI callback attached (emits `StateChanged(sameState)`), no-op in IDLE/PROCESSING. Flush is enabled only in RECORDING/PAUSED. Owner decisions: discard + stay in mode (closing is cancel's job), bottom-row placement (appended after mic/send so cancel/pause/send keep order).
- **Reason**: Owner request — discard a bad take and re-record from scratch without leaving the IME. Mode-preserving (vs `cancel()` which nulls the callback + hides the IME). Complements #84 (buffer preserved on pipeline failure; flush is the manual escape hatch).
- **Tradeoff**: 4 equal-weight buttons are narrower; PROCESSING offers no flush (upload bytes already extracted — the pipeline owns them). RMS smoother resets on flush-while-recording so the pulse restarts from floor.
- **Infra (same commit `9b67336`)**: unit-test worker `maxHeapSize 512m → 1536m` in `app/build.gradle.kts` (`testOptions.unitTests.all`). The suite (244 tests) exceeded Gradle's 512m default — the executor died with exit value 2 exactly at the pipeline→service boundary while every package passed in isolation. Test-only setting, no effect on release artifacts/CI build outputs.

## 2026-09-18: Rotation-proof session on Oplus — same-field freeze, FGS retention, disk snapshot, lifecycle trace (#83 follow-up, CLOSED)
- **Choice**: Pure `service/ImeStartDecision` (FREEZE/CANCEL/PROVISIONAL_FREEZE/PROCEED) drives `onStartInputView`: RECORDING/PROCESSING cancel **only onto a different field** — a same-view rebind can never be a genuine field change, so no rotation mark is needed for the destructive decision. PAUSED on the same field with no signal yet freezes provisionally and finalizes after 500 ms (gate still stale + still PAUSED → auto-resume per #65; gate fresh → rotation confirmed, stay frozen; generation-guarded so superseded runnables no-op and user taps win). `onDestroy` releases mic FGS only when IDLE (dropping it mid-session let Oplus reap the process mid-rotation); the freeze path re-asserts FGS. `VoiceSessionController.snapshot()/restore()` persist raw PCM + duration to `cacheDir/session.{pcm,meta}` on pause/teardown and restore as PAUSED with continuing timer (the #67 reopen condition — process-death loss now observed on device). `service/ImeLifecycleTrace` appends pid-tagged bind/config/finish/destroy events to `ime-lifecycle.log` next to the rotating API logs (Oplus suppresses IME logcat). App-scoped `PolishedRecognitionApp.imeConfigChangeMs` + `imeLastField` feed the pure `service/RotationGate` (3 s freshness window, `fieldId==0` matches on package).
- **Reason**: On-device `ime-lifecycle.log` proved two mechanisms: (1) Oplus rebinds input (`restarting=false`, same field) ~150 ms BEFORE `onConfigurationChanged` delivers the mark — every mark-based check mis-fired, cancelling the live session and auto-starting a fresh `00:00` one; (2) full process death across rotation on the old build, caused by unconditional FGS release in `onDestroy` (owner experiment: PAUSED + rotate → timer `00:00` + pre-rotation audio gone, with no code path that discards a live PAUSED buffer).
- **Tradeoff**: Auto-resume after hide/show and switch-return lags ~0.5 s (provisional window); IDLE auto-start still fires immediately (a rotation-born spurious session loses no data — delaying it would regress every-focus auto-start). Snapshot I/O is synchronous on pause/teardown (session is stopped there, never mid-capture) and catches `Throwable` incl. OOM. Supersedes the `onConfigurationChanged`-flag design below (moved to HISTORY) and implements the deferred #67 proposal (moved to HISTORY).

## 2026-05-30: Auto-start recording in VoiceRecognitionActivity
- **Choice**: `VoiceRecognitionActivity` starts recording immediately in `onCreate()` (or on permission grant) instead of showing "Tap mic to speak" idle state
- **Reason**: One less tap for the user. When AnySoftKeyboard launches voice input, the user's intent is already "I want to dictate" — no need for a confirmation tap
- **Considered**: Keeping the explicit tap-to-start flow (safer but slower)
- **Tradeoff**: User must tap to STOP instead of START. Stop icon (square) replaces old mic/pause icon for clarity

## 2026-05-30: Pause/resume recording with three-button layout
- **Choice**: Replaced single mic button with three-button layout (Cancel / Pause-Resume / Stop) and moved blinking animation from mic to status text. Pause stops AudioRecord while keeping PCM buffer; resume appends to the same buffer. Stop extracts the full buffer for STT. `android:noHistory="true"` removed from manifest so activity survives navigation to Settings.
- **Reason**: Users need to change settings (e.g. target language) mid-session without losing recording. Pause → Settings → Save → Resume → Stop must use the new settings for transcription. `TranscriptionPipeline` reads settings at transcription time, not recording time, so changes apply automatically. `noHistory` was destroying the activity on navigation, losing the buffer — removed.
- **Considered**: `startActivityForResult` with auto-resume (complex lifecycle, overkill), saving PCM to temp file on pause (additional I/O, fragile)
- **Tradeoff**: Activity stays in back stack during Settings — if system kills it under memory pressure, buffer is lost. Counter: voice input sessions are short, and system kill in this window is unlikely.

## 2026-06-02: configChanges for rotation safety
- **Choice**: Add `android:configChanges="orientation|screenSize"` to `VoiceRecognitionActivity` in the manifest
- **Reason**: Default Activity rotation destroys and recreates the Activity, which calls `onDestroy()` → `audioRecorder.cancel()` → discards the entire PCM buffer. The user loses their recording and only gets the last fragment. `configChanges` prevents recreation; the AudioRecord thread continues uninterrupted.
- **Considered**: `android:screenOrientation="portrait"` (simpler but blocks landscape), ViewModel/AAC binding for recording state (overkill for a ~10s overlay)
- **Tradeoff**: Layout is reused as-is — no landscape-specific variant exists, but the centered layout works in both orientations.

## 2026-06-12: terminateSession for session cleanup
- **Choice**: Add `abortSession()` + `terminateSession()` to `opencode_client.ts`, add `try/finally` blocks around retry loops in `dispatchProficiency` and `dispatchTranslate`
- **Reason**: polished-recognition used `closeSession()` without `try/finally` — sessions leaked on errors and timeouts. zazentimer's `terminateSession()` calls abort then close with proper error handling.
- **Considered**: Wrapping existing `closeSession` calls (doesn't guarantee execution on exception)
- **Tradeoff**: Two additional HTTP calls per session cleanup. Negligible compared to the session lifespan.

## 2026-08-30: Auto-start mic recording when the keyboard appears (#54) [partially superseded 2026-09-07 by #65]
- Moved to HISTORY.md — the auto-start-on-IDLE policy remains in force; the "auto-resuming PAUSED sessions (rejected)" clause was overturned by #65 (see the 2026-09-07 decision).

## 2026-09-07: Preserve paused dictation across keyboard switches + auto-resume on re-entry (#65)
- **Choice**: `VoiceSessionController` is app-scoped (`PolishedRecognitionApp.voiceSessionController` lazy singleton). The IME attaches its event listener in `onCreate` (`attach`) and, in `onDestroy`, detaches instead of cancelling when the session is PAUSED (`detach` — rebindable listener, no state change); every other state cancels as before. `AutoStartPolicy.shouldAutoResume(state, perm)` (PAUSED + permission) makes `onStartInputView` auto-resume recording, with `startMicForeground()` before `resume()` (mirrors `startIfPermitted` ordering).
- **Reason**: Owner feedback: the new switch button (#65) discarded the dictation — `switchToPreviousInputMethod()` destroys the IME service and `onDestroy`'s `controller.cancel()` wiped the PCM buffer; the per-IME controller would have made the buffer unreachable on re-creation anyway. Owner workflow: dictate → switch icon (pause) → type on the real keyboard → return → recording continues appending to the old PCM → send. Auto-resume scope: owner chose "immer bei PAUSED" (also after manual pause + field/app switch) for minimal button presses, overriding #54's rejection.
- **Considered**: Per-IME controller with on-disk PCM session store (restore on create) — deferred to #67 (restore I/O on the keyboard-show path, more moving parts); provenance flag "paused-by-switch" to limit auto-resume to switch-caused pauses — rejected (owner wants resume on every PAUSED re-entry).
- **Tradeoff**: The preserved session is memory-only — process death while on the other keyboard loses the dictation (#67). A manually paused session now resumes on any keyboard re-show (owner-approved). 150 unit tests green; on-device smoke test pending at commit time.

## 2026-10-10: Rotation cannot be blocked by an IME — resilience, not prevention; partial output is a delivery-side decision (#113/#118)
- **Choice**: Do not pursue any rotation-blocking mechanism. There is none: no `InputMethodService`/`InputMethodManager` API controls the client Activity's orientation, and the global rotate-lock (`Settings.System.ACCELEROMETER_ROTATION`) needs `WRITE_SETTINGS` and is blocked on Oplus. Keep the app-scoped session + snapshot/restore + `RotationGate` FREEZE as the sanctioned resilience, and handle partial / rotation-re-delivered text on the delivery side (`commitWithSpacing`) rather than preventing the rotation.
- **Reason**: Owner asked whether the IME can request Android to block rotation while running. The Android contract is the opposite — an IME must survive config changes — and on-device logs (2026-10-10) show the FREEZE gate already preserves the dictation through the Oplus rebind storm; the remaining defect is a partial *insertion*, which blocking rotation would only mask (and which cannot be blocked anyway).
- **Tradeoff**: The rebind storm stays visible as UI churn (extra `applyUiState`/FGS/notification cycles); mitigating it is a UX task (Phase C of #118), not prevention. The residual bias of a wrongly-surviving live session (owner taps cancel) is unchanged from #113.

## 2026-10-14: #138 — transcripts are consume-once; salvage keys on a live session; clipboard untouched after successful insertion
- **Choice**: (a) The success branch of `stopAndTranscribe`'s transcribe job drops the fragment session (`discardFragmentSession()`, salvage return ignored) right after `clearPrepared()` and BEFORE `deliver()` — the transcriber's success cache is consumed the moment the result is delivered (the transcriber is lazily rebuilt per session). (b) `VoiceSessionController.cancel()` salvages (`Event.CancelledWithTranscripts` + `stt-text` log) only when `state != IDLE` on entry; an IDLE cancel is a pure teardown no-op. (c) Owner decision: after a SUCCESSFUL insertion the clipboard stays UNTOUCHED — never written (no salvage), never cleared (clearing would destroy the user's prior clipboard content). #113 salvage remains exclusive to the real cancel path (RECORDING/PAUSED/PROCESSING).
- **Reason**: #133 regression — the post-send `switchInputMethod` destroys the IME, its `onDestroy()` IDLE branch calls `cancel()`, and the never-cleared transcript cache (which exists for the retry-after-failure re-drain) was mistaken for undelivered work: error toast + clipboard copy of text already in the field. Pre-#133 unreachable (a successful send never switched IMEs).
- **Tradeoff**: The salvage check is a state snapshot, not a delivery flag — a future path that cancels between `deliver()` and `state = IDLE` would still salvage; the success-path consume makes that window empty in practice. Clearing before `deliver()` (not after) is deliberate: race-free against any delivery-time teardown.
- **Verification**: 481 tests green incl. the new regression `cancel after a successful delivery emits no salvage event` (restored fragment session, success pipeline, Completed received, teardown cancel silent); `assembleRelease` green; pre-push green; pushed `d0e7dbe`.

## 2026-11-21: #185 — the journal's session marker is the recovery state; re-run replays the gaps; the Workbench retries on entry

- **Choice**: (a) **The session state lives in the journal's `session.json`** (owner idea: write a marker into the bundle), not in a separate audit file: `completedAtMs` (written by the controller's success branch immediately before the existing delete), `dismissedAtMs`/`dismissReason` (tombstone). A session without either marker is a leftover. A marker-less session whose records are all `DONE` ALSO counts as completed — nothing is left to send, so the honest action is restore, not re-run. (b) **Dismissal = write the reason, then delete the audio and the records, keeping only `session.json`.** Tombstones are capped by count (50, newest win) inside `prune`; they do not consume the 256-MB audio cap. (c) **Re-run = per-fragment replay of the MISSING fragments only**, spliced with the stored text in index order: the journal's own composed upload (byte-identical), the recorded prompt, `EchoTrim` (now a pure `:core` object, delegated to by `FragmentTranscriber`), `LoopGuard` on a forced seam, `session_id`/`fragment_index` unchanged. Stops at the first failure; every `DONE` flip is durable. (d) **The Workbench is the entry point**: on entry it scans, shows a GONE-at-zero banner, Toasts BEFORE the first request, auto-retries only `TRANSIENT`/interrupted sessions (never AUTH/PROTOCOL/TERMINAL) *(auto-retry scope SUPERSEDED 2026-11-29 by #225: exclusion list, AUTH/BUDGET stay manual — see the 2026-11-29 decision)*, remembers its attempts per PROCESS (`autoAttempted` — no persisted backoff; a restart is a new chance), and yields at every fragment boundary while the controller is RECORDING/PROCESSING. (e) **Sharing** rebuilds ONE WAV for WAV sessions (pre-rolls cut, `recovery/RecoveryAudio`) and attaches the pieces for OGG (no decoder on device), through a new `FileProvider` (`<pkg>.recovery`). (f) **The text is stored before the journal is deleted**; a failed polish falls back to the raw transcript.
- **Reason**: The owner's model ("the bundle is written during dictation, deleted on success, kept on failure") is already the #182 journal — the release default of 0 bundles gates only the *evidence* copy under `files/audio`, which is why the recovery UI must never read it. The marker the owner asked for fits the journal's `session.json`, which already is the write-ahead validity marker; a separate `dismissed.json` would be a second source of truth. Replaying byte-identical composed uploads is the only re-run that keeps every live-path property (prompt conditioning, acoustic echo trim, loop guard, #184 idempotency); reconstructing audio would fail for OGG and lose the prompts.
- **Tradeoff**: The delete on success is NOT reordered (#138 is load-bearing: the transcriber cache must be consumed before `deliver()`), so the completion marker is one tiny write whose visible effect is a delete that fails or a process death in between — deliberately accepted, it costs nothing and turns an invisible loss into a "text available" row. A completed dir that survives lingers until the user acts (there is no age rule; it is a handful of KB of audio). The re-run's `attempt` counter restarts at 1 — the dedupe identity is `session_id:fragment_index`, which stays. Journal audio of `DONE` fragments is KEPT (deleting it would strip the audio from a session the user may still want to share); the 256-MB cap bounds it.
- **Verification**: 874 tests green (`:core` 258 incl. `EchoTrimTest` 10, `JournalReplayTest` 13, `FragmentJournalTest` +13; `:app` +`RecoveryActionsTest`, `RecoveryReasonTest`, `RecoveryAudioTest`, `RecoveryCoordinatorTest`, its own screen test, `WorkbenchRecoveryBannerTest`, the recovery screen added to `ContrastMatrix`), `lintDebug` green (only the three pre-existing warnings), `assembleRelease` green, pre-push green. No version bump (consistent with #182–#184).
- **Not verified**: the force-stop acceptance criterion needs a device (claw has none) — owner check in HANDOFF.


## 2026-11-29: #225 — a fixed cause heals its own residue: auto-retry as an exclusion list (AUTH/BUDGET out), once per process

- **Choice**: `RecoveryReason.autoRetryable` changes from an allow list (`NETWORK`/`INTERRUPTED`/`OFFLINE`) to an **exclusion list**: every failure class is auto-attempted ONCE per process — now also `PROTOCOL` and `TERMINAL`; excluded remain only `AUTH` (dead token — asking again is wrong), `BUDGET` (spend wall, #75 — asking again does not fill the balance) and `COMPLETED` (not an error). The limit is the unchanged `RecoveryCoordinator.autoAttempted` (one auto attempt per session per process; an app restart is a new chance).
- **Reason**: Owner principle (2026-11-29, binding): **An incomplete dictation must not leave a persistent fault state that the app itself can remove.** The living counter-proof: the two Groq-400 dictations from 09:25 (#224, our own bug) were still on the fresh Workbench sheet as a banner at 09:53 — after fix and installation — because `TERMINAL` never auto-heals and the owner had to do manual Retry STT. A `TERMINAL`/`PROTOCOL` error can be shaped by our own shipped code — after the fix the cause is obsolete, so the session is replayed with the CURRENT code/settings.
- **Untouched — the one-request rule (owner, 2026-11-29, binding):** HTTP 4xx is a client error and is NEVER repeated 1:1. `SttRequestRunner.attemptsFor` remains byte-identical (TRANSIENT 3 attempts, everything else 1); the #75 body classification and the #122 prompt-drop exception (the only 4xx re-send is a MODIFIED request) stand. What changes is the session level: a replay through the current code is a NEW request shape after a fix, not a repetition of a failing one. Worst case of a truly still-broken request: one replay attempt per session per process, the class is recorded anew, the banner stays.
- **Verification**: `RecoveryReasonTest` (PROTOCOL/TERMINAL → true; AUTH/BUDGET/COMPLETED → false), `RecoveryCoordinatorTest` (TERMINAL exactly once per process, BUDGET never), suite forced green, lint 0, release on all three devices (`525779c`). Owner check: open Workbench → the two 09:25 dictations heal themselves through Groq, banner gone.

## 2026-11-29: #226 — leftovers never announce themselves: the banner dies, recovery runs silently from process start, a blocked replay failure is named honestly

- **Choice**: (a) **The banner (#188/#191) is DELETED** — view, bind, tap, strings (`recovery_banner`, `recovery_banner_tap_to_open`, `recovery_started`), drawable, test; `newestLeftoverIndex` was only its jump target and died with it. A leftover is ONLY a silent ring page any more (reachable only by paging). (b) **Process start is the FIRST recovery trigger**: `PolishedRecognitionApp.startBackgroundRecovery()` (once per process, app scope, same `shouldAutoRecover` filter and same `autoAttempted` set as the Workbench path — one attempt per session per process across ALL triggers); Workbench entry (`onResume`) and reconnect edge remain triggers, but without toast. (c) **The auto path is COMPLETELY silent**: `Outcome` carries `manual: Boolean`; only the manual Retry STT talks (today's toasts unchanged), an auto outcome rescans silently — the only visible effect of a healing is the disappearing page. (d) **A blocked replay failure is named on the session**: `JournalReplay.ReplayBlocked` (no provider config, no fragments, missing journal audio — the paths that NEVER reach a request and write no fragment record) is noted by the coordinator via the new `FragmentJournal.markReplayFailure` in `session.json` (`lastReplayFailure` + timestamp, latest wins); the when-line prefers it over the class reason ("recovery failed: fragment 0: journal audio is missing" instead of a lying "interrupted"). A request failure does not need this — its fragment record is the fresher fact.
- **Reason**: On the Pixel (current #225 state!) the owner saw the banner "3 incomplete dictations · 00:33" — the auto run HAD fired and failed on the early replay paths without touching the journal: the when-line still logged "interrupted", `autoAttempted` silently spent the one attempt. Owner decision (2026-11-29, binding): **An incomplete dictation must never report itself as a UI disturbance** — the #191 "unmissable" rule (correct then: the actions were hidden below) flips because the actions have been on the page since #188 and the banner is only noise now. And: an honest healing is silent; whoever toasts it disturbs for something the user never ordered.
- **Tradeoff**: Without a banner a non-healable session is findable only by paging — accepted, the banner was the disturbance, not the path. The process-start trigger also runs when the keyboard starts the process (no Workbench visit needed); offline it writes OFFLINE classes with zero requests (honest, #186 shape). In the Robolectric test (provider-less) every replay blocks — `recordReplayFailures` is the test seam so the display tests keep their class reasons.
- **Verification**: `:core:test` + `:app:testDebugUnitTest` forced green, lint 0, pre-push green; release on OnePlus + Pixel (the A03 dropped off USB mid-run — catch-up pending); release `bd63136`. Owner check: never a banner again; the three Pixel pages name their real reason.
- **Supersedes**: the banner clauses from #188 (D6) and #191 (#226); built on the #225 exclusion list.

**Also stored elsewhere** (ambiguous placement, cross-referenced per #206):
- [ime-field.md](ime-field.md) — "2026-12-15: #290 — the field bind hands off numeric fields (number/phone/date)"
- [foundations.md](foundations.md) — "2026-11-24: #200 — the retention default is no longer persisted on read"
