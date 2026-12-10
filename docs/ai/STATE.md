---
type: State
title: Project State
description: Current project status and pointers to the open threads.
tags: [knowledge, state]
generated: { by: opencode/knowledge-persistence, at: 2026-12-10T20:40:00Z }
status: stable
---

# Project State

Current status as of 2026-12-10 (night): **#249 (Sandwich) ist FERTIG — 20 von 20 Tickets.** #250 ist CLOSED (Owner-Verdikt grün), #251–#267, #268 und #242 (Wrap-Spinner, Ticket 19) sind implementiert, grün verifiziert und tragen `owner-verdict`; der Release `a9ef9ec` (mit dem Aggregate-Review-Fix: EditText-Kästchen unter dem offenen Raw-Feld war real, `@null` + Testpin) liegt auf ALLEN DREI Geräten (A03 07:48, Pixel 07:49, OnePlus 08:39, in-place 2026-12-10). Die abgelösten Entscheidungen (#239-RAW-Vertrag, #244-Leisten-Regel + Deckel, #240 „Seite bewegt sich nicht") stehen mit Begründung in `decisions/workbench.md` (2026-12-09). **Nächster Schritt: die Owner-Abnahme des Sandwiches am Gerät — in einer NEUEN Session** (Checkliste A–E im Issue #268, Sammelpunkte im Handoff-Kopf). Das UI-Redesign-Verfahren (#235) bleibt RUNNING; die SDK-Wellen #245 (minSdk-Patch), #246 (targetSdk-Patch), #247 (Aufräumen) und Watch #248 (Play Large-Screen verifizieren) warten hinter der Abnahme.

Open verdict queue (all `owner-verdict`, to verify against the installed builds): the whole sandwich (#251–#268 plus #242), plus #238, #239/#240, #233, #232, #230, #229, #228, #226, #225, #224, #223, #222, #219/#217, #214, #153, #210, #205/#207 — the detailed owner checks live in [HANDOFF.md](HANDOFF.md), the per-issue implementation detail in the `state/` theme files. (#205 and #207 were closed as obsolete by #231 — their content is contract C, which is shipped.)

## Shipped work by area

* [Foundations](state/foundations.md) — 1 section, newest first
* [Build, Release and Distribution](state/build-release.md) — 9 sections
* [IME and the Target Field](state/ime-field.md) — 16 sections
* [Session Lifecycle](state/session-lifecycle.md) — 15 sections
* [Audio Pipeline](state/audio-pipeline.md) — 14 sections
* [STT, LLM and Providers](state/stt-providers.md) — 5 sections
* [Workbench](state/workbench.md) — 26 sections
* [Settings](state/settings.md) — 6 sections

Per-issue detail lives in those files; only the status line, the focus, the pending
list and the device notes stay here. A "see the section below" points into the area
file listed above.

## Current Focus

**#249 FERTIG (2026-12-10) — die Sandwich-Welle ist durch, der Owner prüft am Gerät.** Ticket 20 (#268) hat die Begleit-Doku (help, FEATURES, CONVENTIONS, Entscheidungs-Eintrag) auf die neue Sprache gebracht und die Gesamtprüfung erzwungen grün gefahren; alle 19 davor sind implementiert, #250 sogar schon abgenommen. Die abgelösten Verträge stehen in `decisions/workbench.md` (2026-12-09: „Sandwich"), die Umsetzungsdetails je Ticket in [state/workbench.md](state/workbench.md). Danach, in dieser Reihenfolge: die Owner-Abnahme, dann die SDK-Wellen #245/#246/#247.

**#243 CLOSED (2026-12-08, Evaluation-only — die SDK-Wellen sind ausgerufen).** Evaluationstick: kein Code, Repo unverändert (`d295ba1`); Bericht = Issue-Kommentar, Plan-Kommentar 7530707901 = kanonischer Plan (Revision 4). Zentrale Korrekturen der Issue-Analyse: OGG-Muxer + Opus-Encoder seit API 29 (nicht 30), `String.isBlank()` seit 33 (Extension-Bindung, keine Rewrite-Welle), `ACCESS_LOCAL_NETWORK` als Welle-B-Kernposten, Play-Deklaration 25.08.2027. Owner-Entscheidungen + Wellenaufteilung: `decisions/build-release.md` (2026-12-08-Eintrag), Umsetzungsdetail: [state/build-release.md](state/build-release.md) (Abschnitt „#243").

## Pending

- [ ] **#249-Sandwich: Owner-Abnahme** (`owner-verdict` auf #251–#268 und #242; #250 ist CLOSED). Die Checkliste A–E (alles zugeklappt = Wireframe A; Raw offen mit Tastatur = B, Cursor sichtbar; Polished offen = C; A03: Pille bricht um = D; erstes Teilen = E; langes Feld scrollen → Leisten kleben) steht im Issue #268. Der Release liegt auf allen drei Geräten.
- [ ] **#245/#246/#247 (SDK-Wellen aus #243, starten nach der Sandwich-Abnahme)**: minSdk 29-Patch (#245: Lint-Inventar per NewApi-Lauf, API-29-Emulator-Matrix mit VIER Vorbedingungen, die vier „API 30"-Wissenskorrekturen, README.md:164 amending), targetSdk 37-Patch (#246: `ACCESS_LOCAL_NETWORK`-Konzept, CT-Verifikation, OldTargetApi-Einlösung, Update-Notices im selben Zug, Play-Deklaration 25.08.2027), Aufräumen (#247). Plan = Issue-Kommentar 7530707901 auf #243; Bericht = 7531993674.
- [ ] **#248 (Watch)**: Play Large-Screen-Quality Stufe 3 ab April 2027 (Pressebericht, unverifiziert) — gegen die offizielle Quelle verifizieren und mit dem 2027er Release-Timing (#246) zusammenbringen.
- [ ] **Palette-Ausbreitung (nach der Sandwich-Abnahme)**: Settings/Providers/Prompts/Output/Advanced tragen noch den neutralen Grund.
- [ ] **Owner-Verdikte offen (älter als die Sandwich-Welle)**: #238 (warme Palette, 4 Checkpunkte im Issue-Kommentar), #239/#240 (RAW-Vertrag, 4 Checkpunkte — vom Sandwich abgelöst, aber die Geräte-Checks stehen noch).
- [ ] **F-Droid pickup watch (issue #234 closed, watch rides here)** — v1.6.0 expected on f-droid.org ~2026-12-06 (tag 2026-12-03 + 3–5 days); verify the suggested version flips to 10600.
- [ ] **#129 FINAL (gated on owner dictations; issue OPEN)**: bist-class dictations on either device → bundles land in `files/audio/` → analysis via the analyzer path (`analyzer pull` → `scan` Q-scan → offline Gegenprobe, loop-masked) → parameter proposal (adopt `axisK=0.75`; the REAL `qualityMin` from sick-seam data) → close-out.
- [ ] **Owner dictation check (~25 s)** on the release build (rides #129): `session.json` cadence with REAL `stitched` values, stop→raw ≤ ~2.4 s worst case, Settings fragment field blank. NOTE: release builds still carry the PROVISIONAL seam defaults (0.65/100/10.0) until #129 concludes.
- [ ] **#118 churn-line check (owner; issue closed, the check was never run)** — rotate while dictating and read ONE `churn=` line in `ime-lifecycle.log`; the repeated rebind cycle must read all zeros.
- [ ] **UI redesign rides the #235 epic** — die Wellen #239/#240 → #238 → #244 → #249 (Sandwich) sind ausgeliefert; die 1.6.x-Patch-Releases folgen, sobald der Owner das Sandwich abnimmt; #215/#216 fix candidates ride the same patches; #156 (README-Screenshots) wartet auf das stabilisierte Redesign.

## Device Notes
- `68251JEA307489` = **Pixel 10a — new lab member 2026-11-28**: GrapheneOS 2026111801, bootloader RE-LOCKED (verified boot active), VPN fleet member `pixel10a` @ 10.8.0.6. **2026-12-03: v1.6.0/10600 installed IN PLACE** (`installRelease`, "Installed on 1 device."; config preserved). **2026-12-08: per USB attached während #243** — Android 16 macht das Gerät zum Regression-Fahrzeug für die SDK-Wellen #245/#246 (kein Install im Evaluationstick — evaluation-only); kein Android 17 in der Flotte. Open question: app-level DNS behind the OpenVPN split tunnel (see `pitfalls/device-lab.md`); Play/BAWAG test pending.
- `f6de166c` = OnePlus 7T — the owner's DAILY DRIVER. **2026-12-03: v1.6.0/10600 installed IN PLACE** (`installRelease`, "Installed on 1 device."; config, permissions and `firstInstallTime` preserved — 2026-08-22/2026-10-03 era preserved across all in-place updates). **2026-12-10 08:39: the wave-final release `a9ef9ec` installed IN PLACE** — the sandwich wave's last missing device; all three are current.
- `R7SRB06XF5K` = SM-A032F — **2026-12-03: v1.6.0/10600 installed IN PLACE** (`installRelease`, "Installed on 1 device."; `firstInstallTime=2026-10-03` verified). This is the device whose log measured the 2320 ms room-noise zombie (#233). The full study corpus (38 WAVs) stays at `files/samples/`.
- gregor up (2026-10-12): reachable via `htl.graf.priv.at` (nginx 80→443, OpenAI-compatible `/v1/`); the #129 research arms measured ~16–20 s per arm (probe 16 s end-to-end incl. join + shadow reference).
- Research results LIVE IN THE REPO (git-ignored, /tmp is unreliable): `samples/results/` (per-arm dirs + `winners.txt`), corpus `samples/corpus/` (38 WAVs, sha256-verified), retained pulls `samples/retained/` (3 research-run sessions, md5-verified). Derived CSV: `tools/seam-study/quality_results.csv` (git-ignored, regenerated per arm).
- F-Droid: the app is LIVE on f-droid.org — v1.5.1 (10501, added 2026-10-25) and v1.5.0 (added 2026-10-16); **v1.6.0 (10600) pickup watch: expected ~2026-12-06** (tag pushed 2026-12-03; `AutoUpdateMode: Version`).
