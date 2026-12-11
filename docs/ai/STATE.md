---
type: State
title: Project State
description: Current project status and pointers to the open threads.
tags: [knowledge, state]
generated: { by: opencode/knowledge-persistence, at: 2026-12-11T01:12:00Z }
status: stable
---

# Project State

Current status as of 2026-12-11: **#246 (targetSdk 37) umgesetzt als `1.6.2`/`10602`** — AGP 9.1.1 baut API 37, `ACCESS_LOCAL_NETWORK`-Gate + Anfragepfade verifiziert auf dem neuen API-37-Emulator (Suite 1428 Tests grün, Lint sauber). **#245 (SDK-Welle A) war als `1.6.1`/`10601` ausgeliefert** — minSdk 29, FGS-Typ-Guard, API-29-Test-Legs, Doku-Sweep; die OGG-Evidenz kam von echter Android-10-Hardware (S5/klte, LineageOS 17.1), weil die API-29-Goldfish-Images keinen Opus-Encoder registrieren (Details: [state/build-release.md](state/build-release.md), Abschnitt „#245"). #246 ist danach ebenfalls durch (1.6.2/10602); offen ist nur noch #247 (Aufräumen) und Watch #248. Vorher (2026-12-10, late night): **#270 (Feedback-Runde zur Sandwich-Abnahme) ABGESCHLOSSEN — 14/14 Befunde umgesetzt, das Owner-Verdikt ist vollständig: „für mich ist das sandwich-epic erledigt"; der Issue-Schluss ist der Klick des Owners (pending).** Die Stationen: „zugeklappt on entry und last-app-logo" (`9948de4`, `f772c68`), nach der Root-Cause-Diagnose + Manifest-Fix „passt super jetzt" (`dd6d183`), das finale Verdikt, und zu den drei offenen Punkten „2 vergessen wir 3 auch und 1: da passt auch alles" — die Checklistenpunkte (Befund 9 ◀, Befund 11 Vorschau-Vertrag) sind am Gerät GUT; die Watch-Items Phantom-Leerzeichen und A03-Streifen-Diktat sind FALLSCHLOSSEN (2026-12-10). FEATURES-Sätze drin, Wireframe-Lektion in CONVENTIONS.md. **Nächste Session: frei — #245/#246 sind ausgeliefert; #247 (Aufräumen) und Watch #248 können starten, es wartet nichts mehr hinter der Abnahme.**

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

**#246 — targetSdk 37 (Welle B), Release 1.6.2/10602 (2026-12-11).** AGP 9.1.1 + Suppress-Flag reichen für API 37 (kein AGP-Upgrade). Kernposten `ACCESS_LOCAL_NETWORK`: Manifest-Deklaration, pure `LocalNetworkGate` (Private Ranges = LAN, Loopback ausgenommen, fail-open), `SttFailure.LOCAL_NETWORK` mit Latch im FragmentTranscriber und `canReach`-Gate in Runner + Pipeline, Anfrage über Providers + verallgemeinertes `PermissionTrampolineActivity` (IME-Fallback; der Rescue-Pfad trug die Klasse — auf dem Emulator gefunden, Fix `2c1d622`). Erzwungene Suite 1428 Tests, Lint ohne `OldTargetApi` sauber, Release-Compile warnungsfrei; API-37-Emulator-Matrix grün (LAN ohne/mit Grant, Loopback ohne Grant, öffentlich ohne Grant/CT, Rotation, FGS, Toasts). Offen als Owner-Punkte: Play-Console-Deklaration (25.08.2027) und die Geräte-Regression (`owner-verdict`). Nächster Schritt: #247 (Aufräumen), Watch #248.

**#270 — Feedback-Runde zur Sandwich-Abnahme (abgeschlossen — Owner-Verdikt vollständig).** Der Owner prüfte das Sandwich am Gerät und lieferte die Befunde in Runden; alle 14 sind umgesetzt (`64cec85`, `ee88b4d`, `290a9b9`, `854ac0e`, der Vorschau-Vertrag-Commit, Band-Retirement-Commit `c8440fc`, `9948de4`, `f772c68`, Root-Cause-Fix `dd6d183`) und am Gerät GUT — finales Verdikt 2026-12-10: „für mich ist das sandwich-epic erledigt" (Schlusskommentar 7603118749); der Issue-Schluss ist der Klick des Owners. Danach: SDK-Wellen #245/#246/#247.

**#243 CLOSED (2026-12-08, Evaluation-only — die SDK-Wellen sind ausgerufen).** Evaluationstick: kein Code, Repo unverändert (`d295ba1`); Bericht = Issue-Kommentar, Plan-Kommentar 7530707901 = kanonischer Plan (Revision 4). Zentrale Korrekturen der Issue-Analyse: OGG-Muxer + Opus-Encoder seit API 29 (nicht 30), `String.isBlank()` seit 33 (Extension-Bindung, keine Rewrite-Welle), `ACCESS_LOCAL_NETWORK` als Welle-B-Kernposten, Play-Deklaration 25.08.2027. Owner-Entscheidungen + Wellenaufteilung: `decisions/build-release.md` (2026-12-08-Eintrag), Umsetzungsdetail: [state/build-release.md](state/build-release.md) (Abschnitt „#243").

## Pending

- [x] **#270 — Feedback-Runde: ABGESCHLOSSEN** — alle 14 Befunde umgesetzt, gepusht und installiert; Owner-Verdikt vollständig („das sandwich-epic ist für mich erledigt", 2026-12-10). Watch-Items Phantom-Leerzeichen + A03-Streifen-Diktat FALLSCHLOSSEN ohne Charakterisierung; FEATURES-Sätze drin. **Issue-Schluss: der Klick des Owners (pending).**
- [ ] **#249-Sandwich: Owner-Abnahme** (`owner-verdict` auf #251–#268 und #242; #250 ist CLOSED). Die Checkliste A–E (alles zugeklappt = Wireframe A; Raw offen mit Tastatur = B, Cursor sichtbar; Polished offen = C; A03: Pille bricht um = D; erstes Teilen = E; langes Feld scrollen → Leisten kleben) steht im Issue #268. Der Release liegt auf allen drei Geräten.
- [x] **#245 — SDK-Welle A: ABGESCHLOSSEN (1.6.1/10601, 2026-12-11).** minSdk 29, FGS-Typ-Guard, Lint-Inventar (2 `InlinedApi`-Funde), API-29-Test-Legs, vier „API 30"-Wissenskorekturen, README-Nutzerzeile, Emulator-Matrix (13 Punkte) + OGG-Evidenz auf dem S5. Offen bleiben: #246 (targetSdk 37, `ACCESS_LOCAL_NETWORK`, OldTargetApi-Einlösung, Update-Notices, Play-Deklaration 25.08.2027) und #247 (Aufräumen); Plan = Issue-Kommentar 7530707901 auf #243.
- [ ] **#248 (Watch)**: Play Large-Screen-Quality Stufe 3 ab April 2027 (Pressebericht, unverifiziert) — gegen die offizielle Quelle verifizieren und mit dem 2027er Release-Timing (#246) zusammenbringen.
- [ ] **Palette-Ausbreitung (nach der Sandwich-Abnahme)**: Settings/Providers/Prompts/Output/Advanced tragen noch den neutralen Grund.
- [ ] **Owner-Verdikte offen (älter als die Sandwich-Welle)**: #238 (warme Palette, 4 Checkpunkte im Issue-Kommentar), #239/#240 (RAW-Vertrag, 4 Checkpunkte — vom Sandwich abgelöst, aber die Geräte-Checks stehen noch).
- [ ] **F-Droid pickup watch (#234/#245)** — v1.6.0 (10600) war für ~2026-12-06 erwartet; **v1.6.1 (10601) jetzt zusätzlich: Tag 2026-12-11, erwartet ~3–5 Tage später (~2026-12-15)**; prüfen, dass die vorgeschlagene Version auf 10601 springt.
- [ ] **#129 FINAL (gated on owner dictations; issue OPEN)**: bist-class dictations on either device → bundles land in `files/audio/` → analysis via the analyzer path (`analyzer pull` → `scan` Q-scan → offline Gegenprobe, loop-masked) → parameter proposal (adopt `axisK=0.75`; the REAL `qualityMin` from sick-seam data) → close-out.
- [ ] **Owner dictation check (~25 s)** on the release build (rides #129): `session.json` cadence with REAL `stitched` values, stop→raw ≤ ~2.4 s worst case, Settings fragment field blank. NOTE: release builds still carry the PROVISIONAL seam defaults (0.65/100/10.0) until #129 concludes.
- [ ] **#118 churn-line check (owner; issue closed, the check was never run)** — rotate while dictating and read ONE `churn=` line in `ime-lifecycle.log`; the repeated rebind cycle must read all zeros.
- [ ] **UI redesign rides the #235 epic** — die Wellen #239/#240 → #238 → #244 → #249 (Sandwich) sind ausgeliefert; die 1.6.x-Patch-Releases folgen, sobald der Owner das Sandwich abnimmt; #215/#216 fix candidates ride the same patches; #156 (README-Screenshots) wartet auf das stabilisierte Redesign.

## Device Notes
- `68251JEA307489` = **Pixel 10a — new lab member 2026-11-28**: GrapheneOS 2026111801, bootloader RE-LOCKED (verified boot active), VPN fleet member `pixel10a` @ 10.8.0.6. **2026-12-11: v1.6.1/10601 installed IN PLACE** (Android-16-Regressionsfahrzeug der SDK-Welle). **2026-12-03: v1.6.0/10600 installed IN PLACE** (`installRelease`, "Installed on 1 device."; config preserved). **2026-12-08: per USB attached während #243** — Android 16 macht das Gerät zum Regression-Fahrzeug für die SDK-Wellen #245/#246 (kein Install im Evaluationstick — evaluation-only); kein Android 17 in der Flotte. Open question: app-level DNS behind the OpenVPN split tunnel (see `pitfalls/device-lab.md`); Play/BAWAG test pending.
- `f6de166c` = OnePlus 7T — the owner's DAILY DRIVER. **2026-12-11: v1.6.1/10601 installed IN PLACE** (`firstInstallTime=2026-08-22` erhalten). **2026-12-03: v1.6.0/10600 installed IN PLACE** (`installRelease`, "Installed on 1 device."; config, permissions and `firstInstallTime` preserved — 2026-08-22/2026-10-03 era preserved across all in-place updates). **2026-12-10 08:39: the wave-final release `a9ef9ec` installed IN PLACE** — the sandwich wave's last missing device; all three are current.
- `R7SRB06XF5K` = SM-A032F — **2026-12-03: v1.6.0/10600 installed IN PLACE** (`installRelease`, "Installed on 1 device."; `firstInstallTime=2026-10-03` verified). This is the device whose log measured the 2320 ms room-noise zombie (#233). The full study corpus (38 WAVs) stays at `files/samples/`.
- `d890cc9e` = **Galaxy S5 (klte) — downgraded to Android 10 (2026-12-11, #272)**: clean flash LineageOS 17.1 `20210418` (last official klte nightly) + MindTheGapps 10 arm via the Lineage recovery; stock baseband `G900FXXU1CQK3`/bootloader `CRA2` untouched. This is the fleet's minSdk-29 floor device for the #245 wave (complement to the API-29 emulator matrix). App v1.6.1/10601 installed IN PLACE (2026-12-11, nach der OGG-Evidenz der #245-Welle — vier Fragmente `mode:"ogg"` belegt), SharedPreferences (Groq provider, prompts, known_apps) unverändert; das Polished-IME wird nur für Evidenzläufe gesetzt und danach auf das Stock-AOSP-Latin zurückgestellt (so auch der Owner-Entscheid 2026-12-11). `adb root`/`ime`/`settings put secure` re-verified; `query-services` = only Google's RecognitionService (same as Android 11). **HeliBoard was wiped — owner decision 2026-12-11: no reinstall; the stock AOSP Latin IME suffices for IME-switch tests.** Flashing mechanics in [pitfalls/device-lab.md](pitfalls/device-lab.md).
- gregor up (2026-10-12): reachable via `htl.graf.priv.at` (nginx 80→443, OpenAI-compatible `/v1/`); the #129 research arms measured ~16–20 s per arm (probe 16 s end-to-end incl. join + shadow reference).
- Research results LIVE IN THE REPO (git-ignored, /tmp is unreliable): `samples/results/` (per-arm dirs + `winners.txt`), corpus `samples/corpus/` (38 WAVs, sha256-verified), retained pulls `samples/retained/` (3 research-run sessions, md5-verified). Derived CSV: `tools/seam-study/quality_results.csv` (git-ignored, regenerated per arm).
- F-Droid: the app is LIVE on f-droid.org — v1.5.1 (10501, added 2026-10-25) and v1.5.0 (added 2026-10-16); **v1.6.0 (10600) pickup watch: expected ~2026-12-06** (tag pushed 2026-12-03; `AutoUpdateMode: Version`).
