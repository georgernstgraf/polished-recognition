---
type: State
title: Project State
description: Current project status and pointers to the open threads.
tags: [knowledge, state]
generated: { by: opencode/knowledge-persistence, at: 2026-12-03T09:30:00Z }
status: stable
---

# Project State

Current status as of 2026-12-03: **v1.6.0 (10600) is RELEASED (#234, tag `v1.6.0` on bump commit `361778a`)** — Play Alpha upload verified (`Successfully committed 11702116317461787749`), GitHub release assets (AAB + APK) live, F-Droid pickup expected ~2026-12-06. Scope: everything since 1.5.1 — IME-Vertrag C (#227–#233), Leftover-Recovery (#217/#219/#222/#225/#226), Workbench-Redesign, Providers (#153/#214/#223), Fixes (#224/#210/#205/#207). ALL THREE devices run 1.6.0/10600 in-place (OnePlus, Pixel, A03; config + `firstInstallTime` preserved). Known issues shipped deliberately: #215/#216 (1.6.x candidates). Owner decisions: release despite 13 open verdicts — **the Alpha channel is the verification vehicle**; the upcoming UI redesign follows in PATCH versions (1.6.x); #156 (screenshots) deferred until the redesign stabilizes. Release-verification found a two-day-old drift: build.yml red since 2026-12-01 (`OldTargetApi`, CI-only lint notice) — fixed in `54aaf65`, green again (`47053299713`). Suite 1160 forced green via the pre-push gate, lint 0.

Open verdict queue (all `owner-verdict`, to verify against the 1.6.0 Alpha build): #233, #232, #230, #229, #228, #226, #225, #224, #223, #222, #219/#217, #214, #153, #210 — the detailed owner checks live in [HANDOFF.md](HANDOFF.md), the per-issue implementation detail in the `state/` theme files. (#205 and #207 were closed as obsolete by #231 — their content is contract C, which is shipped.)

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

**v1.6.0 (10600) is shipped (#234, 2026-12-03)** — the whole backlog since 1.5.1 is on the Play Alpha track and (in ~3–5 days) on F-Droid. The owner-verdict queue (#233, #232, #230, #229, #228, #226, #225, #224, #223, #222, #219/#217, #214, #153, #210) now verifies against the 1.6.0 build on all three devices — the Alpha channel IS the verification vehicle (owner decision, #234). Next line of work per the owner: the thorough UI redesign, to ship in PATCH versions (1.6.x), with #215/#216 as the first patch candidates; #156 (screenshots) waits for the stabilized redesign. The weekly `issue-janitor` automation auto-closes owner-verdict issues after 30 days of silence (see HANDOFF.md). Owner-gated research: #129 (seam-parameter proposal) has no deadline.

## Pending

- [ ] **F-Droid pickup watch (issue #234 closed, watch rides here)** — v1.6.0 expected on f-droid.org ~2026-12-06 (tag 2026-12-03 + 3–5 days); verify the suggested version flips to 10600.
- [ ] **#129 FINAL (gated on owner dictations; issue OPEN)**: bist-class dictations on either device → bundles land in `files/audio/` → analysis via the analyzer path (`analyzer pull` → `scan` Q-scan → offline Gegenprobe, loop-masked) → parameter proposal (adopt `axisK=0.75`; the REAL `qualityMin` from sick-seam data) → close-out.
- [ ] **Owner dictation check (~25 s)** on the release build (rides #129): `session.json` cadence with REAL `stitched` values, stop→raw ≤ ~2.4 s worst case, Settings fragment field blank. NOTE: release builds still carry the PROVISIONAL seam defaults (0.65/100/10.0) until #129 concludes.
- [ ] **#118 churn-line check (owner; issue closed, the check was never run)** — rotate while dictating and read ONE `churn=` line in `ime-lifecycle.log`; the repeated rebind cycle must read all zeros.
- [ ] **UI redesign (owner-planned, not yet an issue)** — thorough redesign, to ship in 1.6.x PATCH versions; #215/#216 fix candidates ride the same patches. #156 (screenshots) is deferred until it stabilizes.

## Device Notes
- `68251JEA307489` = **Pixel 10a — new lab member 2026-11-28**: GrapheneOS 2026111801, bootloader RE-LOCKED (verified boot active), VPN fleet member `pixel10a` @ 10.8.0.6. **2026-12-03: v1.6.0/10600 installed IN PLACE** (`installRelease`, "Installed on 1 device."; config preserved). Open question: app-level DNS behind the OpenVPN split tunnel (see `pitfalls/device-lab.md`); Play/BAWAG test pending.
- `f6de166c` = OnePlus 7T — the owner's DAILY DRIVER. **2026-12-03: v1.6.0/10600 installed IN PLACE** (`installRelease`, "Installed on 1 device."; config, permissions and `firstInstallTime` preserved — 2026-08-22/2026-10-03 era preserved across all in-place updates).
- `R7SRB06XF5K` = SM-A032F — **2026-12-03: v1.6.0/10600 installed IN PLACE** (`installRelease`, "Installed on 1 device."; `firstInstallTime=2026-10-03` verified). This is the device whose log measured the 2320 ms room-noise zombie (#233). The full study corpus (38 WAVs) stays at `files/samples/`.
- gregor up (2026-10-12): reachable via `htl.graf.priv.at` (nginx 80→443, OpenAI-compatible `/v1/`); the #129 research arms measured ~16–20 s per arm (probe 16 s end-to-end incl. join + shadow reference).
- Research results LIVE IN THE REPO (git-ignored, /tmp is unreliable): `samples/results/` (per-arm dirs + `winners.txt`), corpus `samples/corpus/` (38 WAVs, sha256-verified), retained pulls `samples/retained/` (3 research-run sessions, md5-verified). Derived CSV: `tools/seam-study/quality_results.csv` (git-ignored, regenerated per arm).
- F-Droid: the app is LIVE on f-droid.org — v1.5.1 (10501, added 2026-10-25) and v1.5.0 (added 2026-10-16); **v1.6.0 (10600) pickup watch: expected ~2026-12-06** (tag pushed 2026-12-03; `AutoUpdateMode: Version`).
