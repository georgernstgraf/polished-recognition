---
type: State
title: Project State
description: Current project status and pointers to the open threads.
tags: [knowledge, state]
generated: { by: opencode/knowledge-persistence, at: 2026-12-01T08:00:00Z }
status: stable
---

# Project State

Current status as of 2026-12-01: **#233 (`db2e420`) — the untouched post-send zombie is never rescued: `!touched && Dauer < 3 s` → `ImeLeftoverPolicy.CANCEL_UNTOUCHED`, decided FIRST, silent in BOTH `cross_app_keep` configurations (the measured A03 zombie held 2320 ms, hence the 3 s floor instead of the issue's 2 s); the bar buttons (⏸/↺/X) are the keep-signal via `VoiceSessionController.touched` (rides in `session.meta`, pre-#233 snapshots default `true`).** Installed on the A03; OnePlus + Pixel pending. On top of that: the IME bar is redesigned (#232, `d9b10e7`): the transcript sits at the TOP of the bar, grows to HALF the remaining screen space and then scrolls (permanent scrollbar, auto-scroll to the newest end, read-only untouched); only the action row blinks — as a COLOUR wave between two opaque reds (light `#D50000` ↔ `#7F0808`, night `#FF1744` ↔ `#B71C1C`; the night "Rosa" `#FF8A80` is deleted, the alpha blink is gone). The release is installed on the A03 (`R7SRB06XF5K`, „Installed on 1 device."); OnePlus + Pixel pending the next USB visit. Epic #227 (IME-Vertrag C) is CODE-COMPLETE — Welle 3 (#231, `320694f`) removed the composing machinery entirely; #231 is CLOSED, the Owner device check is pending (the `320694f` release was installed on ALL THREE devices 2026-11-29 19:11: OnePlus `f6de166c`, A03 `R7SRB06XF5K`, Pixel `68251JEA307489`).** Send inserts, ⌫/trash deletes — both immediate, both final; the field's only other writer is held delivery (#207). The Mitschrift (#229) survives on the standalone `transcriptEnabled` gate; `grep livePreview` in `src/main` is EMPTY, the two remaining `setComposingText` hits live in the protected `EditorPort` test seam with zero production callers. Suite 1160 forced green, lint 0. Before that: **#230 (Welle 2, `ca635d9`) stays OPEN (`owner-verdict`)** — 2a: `imeLivePreview` Default OFF (now moot — the wrapper is gone with #231; the stored key stays inert, #175 precedent), 2b: PAUSED drops the mic FGS in BOTH `StateChanged` handlers and the IME `onDestroy` PAUSED branch; the status bar goes silent, always; the #218 paused notification is deleted; the deliberate #83 deviation is documented (the synchronous snapshot, the fragment journal and `restore()` are the whole contract). Before that: **#229 (Welle 1, `57a8484`) stays OPEN (`owner-verdict`)** — the dictation transcript grows in the keyboard bar, filled straight from the `Event.DisplayChanged` ticks past the #118 render throttle; kill switch `imeTranscript` (default ON). Before that: **#228 (`52aba27`, `owner-verdict`)** — the trash shows 0:00 immediately; **#226 (`bd63136`, `owner-verdict`)** — leftovers never announce themselves, process start is the first recovery trigger; **#225 (`525779c`)** — fixed causes heal their own residue once per process; **#224 (`6fb6e87`)** — the Groq regression fixed; **#223 (`b6f5872`)** — config import/export; **#219 (five commits, `owner-verdict`, auto-closes after 30 days)** — cross-app leftovers become Workbench dictations. Still open, all `owner-verdict`: #232, #230, #229, #228, #226, #225, #224, #223, #222, #219/#217, #214, #153, #210, plus #156 (screenshots) — see [HANDOFF.md](HANDOFF.md). (#205 and #207 were closed as obsolete by #231 — their content is contract C, which is shipped.)

## Shipped work by area

* [Foundations](state/foundations.md) — 1 section, newest first
* [Build, Release and Distribution](state/build-release.md) — 7 sections
* [IME and the Target Field](state/ime-field.md) — 12 sections
* [Session Lifecycle](state/session-lifecycle.md) — 11 sections
* [Audio Pipeline](state/audio-pipeline.md) — 14 sections
* [STT, LLM and Providers](state/stt-providers.md) — 4 sections
* [Workbench](state/workbench.md) — 11 sections
* [Settings](state/settings.md) — 6 sections

Per-issue detail lives in those files; only the status line, the focus, the pending
list and the device notes stay here. A "see the section below" points into the area
file listed above.

## Current Focus

The active epic is **#227 (IME contract C — only Send commits) — code-complete**: Welle 1 (#229, the transcript in the bar), Welle 2 (#230: 2a Default OFF + 2b stiller Park) and Welle 3 (#231: the machinery removed, issue CLOSED) are implemented. On top of it, **#232 (`d9b10e7`) reshaped the bar** — the transcript at the top (grow to half the remaining space, then scroll), the config row calm, the colour-wave blink. The remaining surface is the owner-verdict queue: #232, #229, #228, #226, #225, #224, #223, #219, #222, #217, #214, #153, #210 wait for device checks — the weekly `issue-janitor` automation auto-closes them after 30 days of silence (see HANDOFF.md). The #232 release is installed on ALL THREE devices (2026-12-01: A03 + OnePlus + Pixel, in-place); the #231 release `320694f` sat on all three (2026-11-29 19:11). Owner-gated research: #129 (seam-parameter proposal) has no deadline; #156 (screenshot refresh) is unblocked.

## Pending

- [ ] **#129 FINAL (gated on owner dictations; issue OPEN)**: bist-class dictations on either device → bundles land in `files/audio/` → analysis via the analyzer path (`analyzer pull` → `scan` Q-scan → offline Gegenprobe, loop-masked) → parameter proposal (adopt `axisK=0.75`; the REAL `qualityMin` from sick-seam data) → close-out.
- [ ] **Owner dictation check (~25 s)** on the release build (rides #129): `session.json` cadence with REAL `stitched` values, stop→raw ≤ ~2.4 s worst case, Settings fragment field blank. NOTE: release builds still carry the PROVISIONAL seam defaults (0.65/100/10.0) until #129 concludes.
- [ ] **#156 screenshots (owner, issue OPEN)** — the shot list lives in the issue; the IME surface changed again with the toast strip (#222).
- [ ] **#118 churn-line check (owner; issue closed, the check was never run)** — rotate while dictating and read ONE `churn=` line in `ime-lifecycle.log`; the repeated rebind cycle must read all zeros.

## Device Notes
- `68251JEA307489` = **Pixel 10a — new lab member 2026-11-28**: GrapheneOS 2026111801, bootloader RE-LOCKED (verified boot active), VPN fleet member `pixel10a` @ 10.8.0.6. The release build with `b6f5872` (#223) installed via `installRelease`. **2026-12-01: the `d9b10e7` release (#232) installed IN PLACE** ("Installed on 1 device."). Open question: app-level DNS behind the OpenVPN split tunnel (see `pitfalls/device-lab.md`); Play/BAWAG test pending.
- `f6de166c` = OnePlus 7T — the owner's DAILY DRIVER. **The release build with `9bb3cb9` installed IN PLACE 2026-11-28** (`installRelease`, "Installed on 1 device."; config, permissions and `firstInstallTime` preserved) — carries #219 (all four waves + review fix), #222, #218, #217, #214, #153, #213. **2026-12-01: the `d9b10e7` release (#232) installed IN PLACE** ("Installed on 1 device.").
- `R7SRB06XF5K` = SM-A032F — **the same `9bb3cb9` release installed IN PLACE 2026-11-28** ("Installed on 1 device."); now also carries #223 (`b6f5872`, installed with the Pixel 2026-11-28), **#232 (`d9b10e7`, installed IN PLACE 2026-12-01** — the transcript-top bar, the colour-wave blink) and **#233 (`db2e420`, installed IN PLACE 2026-12-01** — the untouched-zombie silent cancel; this is the device whose log measured the 2320 ms room-noise zombie). The full study corpus (38 WAVs) stays at `files/samples/`.
- gregor up (2026-10-12): reachable via `htl.graf.priv.at` (nginx 80→443, OpenAI-compatible `/v1/`); the #129 research arms measured ~16–20 s per arm (probe 16 s end-to-end incl. join + shadow reference).
- Research results LIVE IN THE REPO (git-ignored, /tmp is unreliable): `samples/results/` (per-arm dirs + `winners.txt`), corpus `samples/corpus/` (38 WAVs, sha256-verified), retained pulls `samples/retained/` (3 research-run sessions, md5-verified). Derived CSV: `tools/seam-study/quality_results.csv` (git-ignored, regenerated per arm).
- F-Droid: the app is LIVE on f-droid.org — v1.5.1 (10501, suggested, added 2026-10-25) and v1.5.0 (added 2026-10-16); the 1.5.0 pickup watch is resolved (verified 2026-11-28).
