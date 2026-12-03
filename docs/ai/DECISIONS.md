---
type: Decisions
title: Decisions
description: Index of the architectural and technical decisions still in force, grouped into theme concepts.
tags: [knowledge, decisions]
generated: { by: opencode/knowledge-persistence, at: 2026-12-03T21:50:00Z }
status: stable
---

# Decisions

Architectural and technical decisions made in this project. Each entry documents WHAT was
decided and WHY. The entries themselves live in the theme concepts under
[decisions/](decisions/index.md) — this file routes you to the right one and lists the ten
newest.

## Where a new decision goes

Append the entry to the theme file that owns the surface it describes, then add one line to
[decisions/index.md](decisions/index.md). If the entry could plausibly belong to a second
theme, add a one-line pointer under **Also stored elsewhere** in both files — never copy the
body.

| Theme | Use it for |
|---|---|
| [Foundations](decisions/foundations.md) | Stack, framework and platform choices the whole app rests on: manual DI, SharedPreferences storage, plain platform Views, the app shell and the test infrastructure. |
| [Build, Release and Distribution](decisions/build-release.md) | Gradle and toolchain, signing, CI, lint gates, versioning, the Play and F-Droid channels, listing assets and the repo docs. |
| [IME and the Target Field](decisions/ime-field.md) | The keyboard surface: its bar, icons and pulse, keyboard switching, the composing region, insertion, spacing and line wrap. |
| [Session Lifecycle](decisions/session-lifecycle.md) | Recording state: pause, resume, cancel, auto-start, rotation, the post-send park, the journal and the recovery path. |
| [Audio Pipeline](decisions/audio-pipeline.md) | Capture, spooling, slicing and seams, the silence-quality metric, compression, audio evidence and the forensic session bundle. |
| [STT, LLM and Providers](decisions/stt-providers.md) | Endpoint configuration, model listing, prompts, failure classification, retries, uploads, language handling and latency. |
| [Workbench](decisions/workbench.md) | The Workbench pages, the entry model, the polish sites, the unfinished-dictation ring and its actions. |
| [RecognitionService](decisions/recognition-service.md) | The bound Android speech service: its scope, caller checks and the delivery contract towards secondary sessions. |

## Newest decisions

* 2026-12-03: #235/#237 — Owner wählt „warm": Design-Verfahren (A03-Screenshots → Seedream/Qwen/Flux-Matrix → Flash-Dossier → Wahl), rote Signatur bleibt → [workbench](decisions/workbench.md)
* 2026-12-03: #239/#240 — der RAW-Feld-Vertrag (zugeklappt ~5 Zeilen scrollbar/nicht editierbar, ausgeklappt gedeckelt mit sichtbaren Leisten; die Seite verrutscht beim Diktieren nie) amendet #189 → [workbench](decisions/workbench.md)
* 2026-12-03: #242 — Wrap-Spinner (80/120/200/ohne) in der Polier-Zeile, bidirektional an die Settings-Einstellung gekoppelt; ✦ rotiert 90° im Uhrzeigersinn = aufsteigendes Raumschiff → [workbench](decisions/workbench.md)
* 2026-12-01: #233 — der untouched Take wird NIE gesichert: `!touched && Dauer < 3 s` → stiller Kill (Button = Keep-Signal, Floor = Netz; der 2320-ms-A03-Zombie erzwang 3 s statt 2 s) → [session-lifecycle](decisions/session-lifecycle.md)
* 2026-12-01: #232 — IME-Redesign: die Vorschau ganz oben (wachsen + scrollen), nur die Aktionsleiste blinkt, Farbverlauf statt Alpha → [ime-field](decisions/ime-field.md)
* 2026-11-29: #231 — Vertrag C Welle 3: der kontrollierte Rückbau — die Composing-Maschinerie ist entfernt, Send/⌫ sind die einzigen Feld-Schreiber → [ime-field](decisions/ime-field.md)
* 2026-11-29: #230 — Vertrag C Welle 2a: `ime_live_preview` Default OFF — Send ist der einzige Commit; die Mitschrift hängt am eigenen `transcriptEnabled`-Gate → [ime-field](decisions/ime-field.md)
* 2026-11-29: #230 — Vertrag C Welle 2b: der stille Park — PAUSED hält KEIN FGS mehr (bewusste #83-Abweichung; Snapshot + Journal + `restore()` sind der Vertrag) → [session-lifecycle](decisions/session-lifecycle.md)
* 2026-11-29: #226 — Leftovers never announce themselves: der Banner stirbt, Recovery läuft lautlos ab Prozessstart → [session-lifecycle](decisions/session-lifecycle.md)
* 2026-11-29: #225 — A fixed cause heals its own residue: Auto-Retry als Ausschlussliste (AUTH/BUDGET draußen), einmal pro Prozess → [session-lifecycle](decisions/session-lifecycle.md)
* 2026-11-28: #219 — Cross-App-Leftovers werden automatisch zu Workbench-Diktaten (Keep-Checkbox) → [session-lifecycle](decisions/session-lifecycle.md)
* 2026-11-27: #217 — der Cross-App-Einstieg sichert den Take, statt zu stallen (Release statt Kept) → [session-lifecycle](decisions/session-lifecycle.md)
* 2026-11-26: #214 — Tokens gehören zur URL: geteilter Tresor, aktiv schlägt Tresor, Unvalidiertes ist wertlos → [stt-providers](decisions/stt-providers.md)
* 2026-11-25: #208 — Promote ist ein Zug, kein Kopieren; der MRU-Ring bleibt; nur ＋ erzeugt ein Diktat → [workbench](decisions/workbench.md)
* 2026-11-25: #205 — die Live-Vorschau ist implementiert (eine Abweichung von der Entscheidungstabelle) → [ime-field](decisions/ime-field.md)
* 2026-11-25: #205 — die Live-Vorschau ist entschieden (ersetzt #190) → [ime-field](decisions/ime-field.md)
* 2026-11-24: #189 — Sektionen klappen wieder zu, Promote zeigt nach oben, die Zonen B und C sind identisch → [workbench](decisions/workbench.md)
* 2026-11-24: #202/#203 — ein RAW-Edit wird beim Tippen gespeichert, und Polish committet zuerst → [workbench](decisions/workbench.md)
