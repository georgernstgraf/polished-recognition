---
type: Decisions
title: Decisions
description: Index of the architectural and technical decisions still in force, grouped into theme concepts.
tags: [knowledge, decisions]
generated: { by: opencode/knowledge-persistence, at: 2026-12-18T07:40:06Z }
status: stable
---

# Decisions

Architectural and technical decisions made in this project. Each entry documents WHAT was
decided and WHY. The entries themselves live in the theme concepts under
[decisions/](decisions/index.md) — this file routes you to the right one and lists the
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
| [Session Lifecycle](decisions/session-lifecycle.md) | Recording state: pause, resume, cancel, auto-start, rotation, the post-send handover, the journal and the recovery path. |
| [Audio Pipeline](decisions/audio-pipeline.md) | Capture, spooling, slicing and seams, the silence-quality metric, compression, audio evidence and the forensic session bundle. |
| [STT, LLM and Providers](decisions/stt-providers.md) | Endpoint configuration, model listing, prompts, failure classification, retries, uploads, language handling and latency. |
| [Workbench](decisions/workbench.md) | The Workbench pages, the entry model, the polish sites, the unfinished-dictation ring and its actions. |
| [RecognitionService](decisions/recognition-service.md) | The bound Android speech service: its scope, caller checks and the delivery contract towards secondary sessions. |

## Newest decisions

* 2026-12-19: #304 — IME-Redesign: die Leiste bleibt durchgehend neutral (kein Rot mehr auf Config-/Aktionsleiste, Icons, Timer, LLM, Mitschrift); nur der vorletzte Button (`ime_pause_resume_button`) zeigt `PauseIndicatorDrawable` — statischer Ring (50 % Vordergrund in #304, dynamisch `Paint.alpha = 0x80`; seit #308 volldeckend 0xFF), innerer Kreis rot mit dem #232-Alpha-Puls (0,3↔1,0, 1333 ms) in RECORDING, ruhige Vordergrund-Kreisscheibe in PAUSED, Vordergrund-Puls mit halber Deckung in PROCESSING; IDLE-↺ unverändert; XML-Tint bleibt für die Glyphen, Drawable ignoriert ihn (B1) → [ime-field](decisions/ime-field.md)
* 2026-12-19: #305 — Summary überlebt Edits (nur `applyPolish` ersetzt/löscht sie; `storedSummaryFor`-Reuse entfällt), jedes ✦ erzeugt eine frische Summary in EINEM kombinierten Chat-Request (Polish-Prompt + editierbarer Summary-Prompt + sprachneutraler JSON-Contract, Summary-Sprache an `text` gebunden; exakt ein Fallback `polish`+`summarize` nur bei unparsebarer 2xx-Antwort, kein Fallback bei HTTP-/Gate-Fehlern; leerer Summary-Prompt = Aus-Schalter; F1–F5) → [workbench](decisions/workbench.md)
* 2026-12-19: #303 — Workbench-Verfeinerungen: Porträt zweizeilig (`raw_bar_row_line` 1 dp als FlexRow-Vollbreiten-Kind, `RawBar.setPortrait`), Sprach-Dropdown so breit wie der breiteste Optionstext (`LanguageDropdownWidthPolicy`, Padding inkl. Popup-Hintergrund, Seam), Preview-Tipp öffnet Raw ohne Tastatur, Zugriffs-Knopf nur 32-dp-Chevron `fitCenter` (`ic_field_raw`/`field_toggle_icon` gelöscht), Preview-Scrollbar nur bei beiden Feldern zugeklappt → [workbench](decisions/workbench.md)
* 2026-12-19: #302 — Workbench-Verfeinerungen: EINE obere Leiste (`raw_bar_promote` U+21EF, gemergtes Copy, ein Share-Paar; untere Leiste/`PolishedBar`/`raw_bar_trash`/`DictationStore.delete` gelöscht), Theme-Default-Hintergrund wie Settings mit zwei 2-dp-Hairlines, Sticky über die ganze Seite, `WorkbenchPreviewPolicy` mit Sieben-Zeilen-Untergrenze + gleichmäßigem Wachstum + N10-Fixpunkt, Spinner ohne Hint, Long-Press löscht nur Polished (Summary bleibt), Summary sprachunabhängig mit #271-Wiederverwendung, Copy/Share Polished-else-Raw, rotierender ✦ → [workbench](decisions/workbench.md)
* 2026-12-18: #298 — Public-Docs-Basis: project-local Skill `public-docs` (#299, einzige Hilfe `docs/help.html`, `StageHelpAssets` staged nur `help.html` + Marketing-GIF), Screenshot-Automatisierung (#300, `scripts/screenshots.sh` + Driver/gRPC-Audio/Mock, flache `-light`/`-dark`-PNGs + `manifest.json`, 14 Pflichtzustände + optional `help`), statisches Doku-Gate (#301, `scripts/check-docs.py` + 27 Tests im pre-push); #156 bleibt offene Ausführung → [build-release](decisions/build-release.md)
* 2026-12-17: #296 — Workbench-Feinschliff: Direct-Share flach in beiden Leisten (`workbench_bar_share.xml`, `RowDividerPainter`, `DividedRow` gelöscht, 24-dp-Logo-Box ohne Padding), keine senkrechten Trennstriche, Wrap-Spinner nach ✦; Line-Wrap wandert aus `TranscriptionPipeline` an die Auslieferungsgrenze (`VoiceSessionController` wrappt fremde Pakete vor `recordSessionOutcome`, eigenes Paket ungebrochen — Q2; Workbench-Copy/Share wrappen global genau einmal) → [workbench](decisions/workbench.md)
* 2026-12-17: #295 — Workbench-Design: EINE Raw-Pille `raw_bar_one_pill` (`ui/FlexRow` + `FlexRowPolicy`, feste 48-dp-Kinder, kein Gewicht), Polished-Leiste Option A (`wrap=false`, `space-between`, Share-Modul), beide Leisten in Seitenfarbe `@color/surface` als Maske (`accent_pill`/`pill_accent`/`pill_content` gelöscht, Tint `?android:attr/textColorPrimary`), `RowDividerPainter`, neue Icons (`ic_copy`/`ic_share`/`ic_delete_outline`/`ic_polish` 24 dp/`ic_send`/`ic_share_target_placeholder` Papierflieger), `raw_bar_trash` (Tap = Hinweis-Toast, Long-Press löscht das ganze Diktat, `DictationStore.delete(id)`), IME-Workbench-Icon = Tabellen-Silhouette → [workbench](decisions/workbench.md)
* 2026-12-16: #216 — der IME-Boden ist der fensterbezogene `getInsetsIgnoringVisibility(navigationBars())`-Inset, gemergt per `max` mit `navigationBars()` und `displayCutout()` (keine Ressourcen-Untergrenze, keine OEM-Guards, kein SDK-Gate); `mandatorySystemGestures`/`tappableElement`/`currentWindowMetrics`/`navigation_bar_height` bleiben diagnose-only, `insetSources`-Zeile am ersten Draw je Show, Reporter-Retest am S23 über den CI-Build (`owner-verdict`) → [ime-field](decisions/ime-field.md)
* 2026-12-16: #291 — ZWEI Leisten plus fetter Trennstrich (`workbench_field_divider`, 4 dp, `recording_divider`): die #288-Naht-Leiste (`raw_bar_middle`, `ui/PolishedActions`, `RawBar(extraColumns)`) fällt, Sprache/Umbruch/Share nur noch einmal, `heldBars = 1` Pflichtparameter, `FieldToggle` ohne `belowField`; Icon-Prüfung bestanden (nur Dubletten entfallen) → [workbench](decisions/workbench.md)
* 2026-12-15: #290 — der Bind auf ein Ziffernfeld (Zahl/Telefon/Datum) gibt das Feld automatisch per `switchInputMethod` an die Tipp-Tastatur ab (Mechanik wie der X, still, ohne Ziel kein Settings-Dialog; `TYPE_NULL` bleibt diktierbar, keine Paket-Ausnahme); ein laufender Take wird pausiert, `fieldReadable()` macht ein Ziffernfeld für die Zustellung unlesbar (Send hält, Teardown salvaged) → [ime-field](decisions/ime-field.md)
* 2026-12-13: #288 — DREI Leisten statt vier: die Felder teilen die Leiste an der Naht (`raw_bar_middle` = Raw-Kopf + Raw-Aktionen + ✕/⇧), die Polished-Leiste verliert ihren Zugriffs-Knopf (Tipp auf den Polished-Text schaltet um, Raw klappt nur auf und behält seinen Zuklapp-Knopf), die zwei Sektionen fallen als eigener zweiter Commit und die Klebe-Grenzen werden aus den Leisten hergeleitet; der Mockup-Check prüft die Galerie-Menge statt des Verzeichnisses (#289) — **abgelöst 2026-12-16 durch #291 (zwei Leisten + Trennstrich)** → [workbench](decisions/workbench.md)
* 2026-12-13: #287 — ist die Tastatur auf das Raw-Feld der eigenen Workbench gebunden (`packageName` + `fieldId == R.id.workbench_raw`), tut der Short-Tap auf den Workbench-Knopf NICHTS (keine Pause, kein Segment-Schnitt, kein `newEntry()`, kein Resume, kein Intent, keine Rückmeldung — nur eine Trace-Zeile); der Selbst-Resume-Extra der Workbench ist gelöscht, der Hand-over bleibt für jedes andere Feld und der folgende Bind setzt fort (`AutoStartPolicy`) → [ime-field](decisions/ime-field.md)
* 2026-12-13: #286 — der Long-Press auf dem Workbench-Knopf zeigt NUR den Overlay-Hint-Toast (`ImeHintPolicy`, Muster des Tastatur-Knopfs); kein `HelpActivity`-Start, kein Pausieren — der #107-Vertrag ist für den neuen Knopf aufgelöst, die Hilfe bleibt über Settings → About erreichbar → [ime-field](decisions/ime-field.md)
* 2026-12-12: #284 — Back aus der Workbench startet kein Diktat mehr: ein EIN-SCHUSS-Bind-Gate (app-scoper `workbenchExitMs`, `WORKBENCH_EXIT_WINDOW_MS = 2 s` inklusive, konsumiert vom nächsten Bind) macht aus `FRESH_START` im IDLE-Zweig ein `NONE` — die Tastatur darf zurückkommen, nur nicht aufnehmen; PAUSED/RECORDING/PROCESSING byte-gleich, ausdrücklich nicht der gelöschte #177-Park → [session-lifecycle](decisions/session-lifecycle.md)
* 2026-12-12: #277 — Send schließt die Sprach-Tastatur per `requestHideSelf(0)` (kein IME-Wechsel, keine Einstellung); der #177-Post-Send-Park fällt ganz, der nächste Bind nimmt auf bzw. setzt einen pausierten Take derselben App fort (F6), Rescue/Hold behalten die Tastatur → [ime-field](decisions/ime-field.md)
* 2026-12-12: #279 — der Deckel der UNTEREN Vorschau ist der freie Platz bis zur unteren Pille (Boden zwei Zeilen), nur wenn BEIDE Felder zugeklappt sind; Raw behält sieben Zeilen, die Formel hängt am Oberrand in PAGE-Koordinaten und ist ein Fixpunkt → [workbench](decisions/workbench.md)
* 2026-12-12: #271 — die KF ist ein POLISH-Artefakt: ein Slot an die Sprache gebunden (`summary`/`summaryLanguage`), ein `applyPolish`-Schreibvorgang, `EXTRA_SUBJECT` über den EINEN Intent-Bauer, Overview-Zeile `KF (21:48 · 570 words)`, editierbarer Summary-Prompt (leer = aus) → [workbench](decisions/workbench.md)
* 2026-12-11: #237 — die Design-Matrix läuft mit Owner-Freigabe und 5-EUR-Kappe über eine budgetierte US-Bildmodell-Lane (gpt-image-2.5-sunburst, gpt-5.6-terra/claude-sonnet-5.5 via Cortecs); die #235-US-Regel bleibt sonst in Kraft → [workbench](decisions/workbench.md)
* 2026-12-11: #273 — CI läuft auf dem Self-hosted Runner auf **think** (löst die claw-Stufe vom selben Tag ab): dedizierter Nutzer `ghrunner` + Label `think`, SDK vorinstalliert unter `/home/ghrunner/android-sdk`, `ANDROID_HOME` nur für die think-Läufe (bedingter `$GITHUB_ENV`-Schritt), `setup-android` entfernt, Härtungs-Drop-in (`ProtectHome=tmpfs`+`BindPaths`, `CPUWeight=50`/`MemoryHigh=16G`); **PR-Läufe bleiben GitHub-hosted** → [build-release](decisions/build-release.md)
* 2026-12-11: #246 — targetSdk 37 als eigener Patch: AGP 9.1.1 reicht (Suppress-Flag), `ACCESS_LOCAL_NETWORK`-Gate (Private Ranges = LAN, Loopback ausgenommen, fail-open), Anfrage über Providers + Trampolin, `OldTargetApi` eingelöst → [build-release](decisions/build-release.md)
* 2026-12-11: #245 — minSdk 29 als eigener Patch: FGS-Typ-Guard an beiden startForeground-Stellen, Lint-Inventar zwei InlinedApi-Funde, OGG-Evidenz von echter Android-10-Hardware (S5/LOS 17.1), Emulator-Matrix 13 Punkte → [build-release](decisions/build-release.md)
* 2026-12-10: #270 Befund 12 — das Band-Clipping fliegt GANZ raus: die opaken Pillen sind die EINE Maske (Owner-Entscheid B, `setContentBand`/`topBand`/`bottomBand` gelöscht) → [workbench](decisions/workbench.md)
* 2026-12-10: #270 Befunde 9+11 — der Vorschau-Vertrag: BEIDE Felder EINE Regel (7 umbrochene Zeilen, innen scrollbar, bleibender Daumen, Position einen Seitenbesuch); Befund 9 = der Band-Clip stand im falschen Koordinatenraum → [workbench](decisions/workbench.md)
* 2026-12-10: #242 — der Wrap-Spinner (80/120/200/ohne) sitzt in Zeile 1 der roten Pille und schreibt DENSELBEN `SettingsStore.wrapWidth` wie die Settings-Seite → [workbench](decisions/workbench.md)
* 2026-12-10: #267 — das offene Raw-Feld hat keinen Deckel mehr: so hoch wie sein Text, die SEITE scrollt, die Cursor-Regel hält die Zeile zwischen den Leisten → [workbench](decisions/workbench.md)
* 2026-12-10: #266 — die Leisten KLEBEN im eigenen Feld (oben und unten am Fensterrand), die untere Polished-Leiste lebt im Abschnitt → [workbench](decisions/workbench.md)
* 2026-12-10: #265 — die Pille bricht NACH der Sprachwahl um, jede Zeile zeichnet ihre Trennstriche selbst, die Knöpfe teilen sich gleichmäßig → [workbench](decisions/workbench.md)
* 2026-12-10: #264 — das Teilen-PAAR: Glyph = Picker, App-Logo = Direktversand auf einem dezenten Disc (`logo_chip`) → [workbench](decisions/workbench.md)
* 2026-12-10: #257 — Inhalte tragen keinen eigenen Rahmen: die Leisten sind der Rahmen, EIN Texteinzug von 8 dp → [workbench](decisions/workbench.md)
* 2026-12-10: #256 — die Leiste IST der Kopf des Feldes; beide Beschriftungszeilen sind gelöscht, der Zugriffs-Knopf ist der einzige Schalter → [workbench](decisions/workbench.md)
* 2026-12-10: #255 — JEDES Feld trägt seine Leiste oben UND unten, in JEDEM Zustand (vier Leisten pro Seite) — **abgelöst 2026-12-13 durch #288 (drei Leisten, Naht geteilt, Polished per Tipp)** → [workbench](decisions/workbench.md)
* 2026-12-10: #253 — der Zugriffs-Knopf ist ein Modul (Chevron zuerst, Feld-Icon, 48 dp), die Chevron-Regel ist rein → [workbench](decisions/workbench.md)
* 2026-12-10: #251 — die Polished-Leiste ist ein Modul (neutrale Pille), zweimal eingebunden → [workbench](decisions/workbench.md)
* 2026-12-09: #249 — **das Sandwich**: zwei GLEICHE Leisten je Feld in jedem Zustand, die 14 Owner-Regeln; löst den #239-RAW-Vertrag, die #244-Leisten-Regel samt Deckel und #240 „die Seite bewegt sich nicht" ab → [workbench](decisions/workbench.md)
* 2026-12-09: #250 — die Raw-Leiste ist ein Modul (`workbench_bar_raw.xml` + `ui/RawBar`), zweimal eingebunden → [workbench](decisions/workbench.md)
* 2026-12-03: #235/#237 — Owner wählt „warm": Design-Verfahren (A03-Screenshots → Seedream/Qwen/Flux-Matrix → Flash-Dossier → Wahl), rote Signatur bleibt → [workbench](decisions/workbench.md)
* 2026-12-03: #239/#240 — der RAW-Feld-Vertrag (zugeklappt ~5 Zeilen scrollbar/nicht editierbar, ausgeklappt gedeckelt mit sichtbaren Leisten; die Seite verrutscht beim Diktieren nie) amendet #189 — **2026-12-09 vom Sandwich #249 abgelöst** → [workbench](decisions/workbench.md)
* 2026-12-03: #242 — Wrap-Spinner in der Polier-Zeile und die ✦-Drehung um 90° = aufsteigendes Raumschiff (die Drehung gilt; der Spinner steht seit 2026-12-10 in Zeile 1) → [workbench](decisions/workbench.md)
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
