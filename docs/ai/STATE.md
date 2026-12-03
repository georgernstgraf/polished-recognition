---
type: State
title: Project State
description: Current project status and pointers to the open threads.
tags: [knowledge, state]
generated: { by: opencode/knowledge-persistence, at: 2026-12-03T21:50:00Z }
status: stable
---

# Project State

Current status as of 2026-12-03 (evening): **v1.6.0 (10600) released and on all three devices; the UI redesign procedure (#235) is RUNNING.** Owner picked **„warm"** (Seedream-5.0-Flash mockup, `docs/img/design-proposals/01-seedream-warm.jpg`) as the design direction for the palette wave #238 — warm card sections, the red voice bar stays the signature, platform-views only. The redesign backlog: #239/#240 (RAW-Feld-Vertrag + Scroll-Sprung, implementation subagent in flight at persistence time), #238 (Palette-Schicht + warm), #242 (Wrap-Spinner 80/120/200/ohne + ✦→Raumschiff, 90° CW aufsteigend). Closed today: #236 (baseline screenshots `535b6ef`), #237 (design matrix + dossier + choice), #241 (`docs/IDEAS.md`, 15 curated proposals, `d43e49d`). New agent rule (CONVENTIONS): **no US models** for any agent work; Flash for mechanical subagents; image generation via the owner's OpenRouter subscription (Seedream/Qwen/Flux).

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

**The UI redesign procedure (#235) is running — owner picked „warm".** Wave order on `WorkbenchActivity.kt`/`activity_workbench.xml` is STRICTLY SEQUENTIAL: (1) C-Welle #239/#240 (RAW-Feld-Vertrag + Scroll-Sprung — implementation subagent was in flight at persistence time; its report must be reviewed, tests forced green, then commit/push), (2) #238 warm palette layer (cards via drawables, red stays signature, night variant via ThemeColors), (3) #242 (Wrap-Spinner coupled to the Settings wrap + ✦ rotated 90° CW = ascending rocket). The verdict queue (#233, #232, #230, #229, #228, #226, #225, #224, #223, #222, #219/#217, #214, #153, #210) verifies against the 1.6.0 Alpha on all three devices. #156 (screenshots) waits for the stabilized redesign; the redesign ships in 1.6.x PATCH versions. `docs/IDEAS.md` (#241) holds 15 curated proposals for the owner to pick from.

## Pending

- [ ] **#239/#240 (OPEN, IN FLIGHT)**: C-Welle — RAW-Feld-Vertrag (zugeklappt ~5 Zeilen scrollbar/nicht editierbar; ausgeklappt höhengedeckeltes Editor-Gebiet mit sichtbaren Leisten) + Scroll-Sprung-Fix (Seite bleibt beim Diktieren stabil). Implementierungs-Subagent lief bei Persistierung; nächster Schritt: Report reviewen, Suite erzwungen grün (`--rerun-tasks`), lintDebug 0, committen/pushen, Release aufs A03.
- [ ] **#238 (OPEN, als nächstes nach der C-Welle)**: Palette-Schicht + „warm" (Karten über Drawables, rote Signatur bleibt, Nacht-Variante; Spec-Leitlinien lagen in `/tmp/opencode/specs/238-warm-palette.md` — flüchtig, Kern steht in #235/#237 und decisions/workbench.md).
- [ ] **#242 (OPEN, danach)**: Wrap-Spinner 80/120/200/„ohne Zeilenumbruch" in der Polier-Zeile, bidirektional an die Settings-Einstellung gekoppelt; ✦ 90° im Uhrzeigersinn (aufsteigendes Raumschiff, Owner-Entscheidung).
- [ ] **F-Droid pickup watch (issue #234 closed, watch rides here)** — v1.6.0 expected on f-droid.org ~2026-12-06 (tag 2026-12-03 + 3–5 days); verify the suggested version flips to 10600.
- [ ] **#129 FINAL (gated on owner dictations; issue OPEN)**: bist-class dictations on either device → bundles land in `files/audio/` → analysis via the analyzer path (`analyzer pull` → `scan` Q-scan → offline Gegenprobe, loop-masked) → parameter proposal (adopt `axisK=0.75`; the REAL `qualityMin` from sick-seam data) → close-out.
- [ ] **Owner dictation check (~25 s)** on the release build (rides #129): `session.json` cadence with REAL `stitched` values, stop→raw ≤ ~2.4 s worst case, Settings fragment field blank. NOTE: release builds still carry the PROVISIONAL seam defaults (0.65/100/10.0) until #129 concludes.
- [ ] **#118 churn-line check (owner; issue closed, the check was never run)** — rotate while dictating and read ONE `churn=` line in `ime-lifecycle.log`; the repeated rebind cycle must read all zeros.
- [ ] **UI redesign rides the #235 epic now** (was "owner-planned, not yet an issue") — waves #239/#240 → #238 → #242, then 1.6.x patch releases; #215/#216 fix candidates ride the same patches; #156 waits for the stabilized redesign.

## Device Notes
- `68251JEA307489` = **Pixel 10a — new lab member 2026-11-28**: GrapheneOS 2026111801, bootloader RE-LOCKED (verified boot active), VPN fleet member `pixel10a` @ 10.8.0.6. **2026-12-03: v1.6.0/10600 installed IN PLACE** (`installRelease`, "Installed on 1 device."; config preserved). Open question: app-level DNS behind the OpenVPN split tunnel (see `pitfalls/device-lab.md`); Play/BAWAG test pending.
- `f6de166c` = OnePlus 7T — the owner's DAILY DRIVER. **2026-12-03: v1.6.0/10600 installed IN PLACE** (`installRelease`, "Installed on 1 device."; config, permissions and `firstInstallTime` preserved — 2026-08-22/2026-10-03 era preserved across all in-place updates).
- `R7SRB06XF5K` = SM-A032F — **2026-12-03: v1.6.0/10600 installed IN PLACE** (`installRelease`, "Installed on 1 device."; `firstInstallTime=2026-10-03` verified). This is the device whose log measured the 2320 ms room-noise zombie (#233). The full study corpus (38 WAVs) stays at `files/samples/`.
- gregor up (2026-10-12): reachable via `htl.graf.priv.at` (nginx 80→443, OpenAI-compatible `/v1/`); the #129 research arms measured ~16–20 s per arm (probe 16 s end-to-end incl. join + shadow reference).
- Research results LIVE IN THE REPO (git-ignored, /tmp is unreliable): `samples/results/` (per-arm dirs + `winners.txt`), corpus `samples/corpus/` (38 WAVs, sha256-verified), retained pulls `samples/retained/` (3 research-run sessions, md5-verified). Derived CSV: `tools/seam-study/quality_results.csv` (git-ignored, regenerated per arm).
- F-Droid: the app is LIVE on f-droid.org — v1.5.1 (10501, added 2026-10-25) and v1.5.0 (added 2026-10-16); **v1.6.0 (10600) pickup watch: expected ~2026-12-06** (tag pushed 2026-12-03; `AutoUpdateMode: Version`).
