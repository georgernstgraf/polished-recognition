---
type: Handoff
title: Handoff
description: Open tasks for the next agent session.
tags: [knowledge, handoff]
generated: { by: opencode/knowledge-persistence, at: 2026-12-11T02:35:00Z }
status: stable
---

# Hand Off

**2026-12-13 — #282 GESCHLOSSEN (Owner-Verdikt: 10/11 Checkpoints grün) + Folge-Issue #286.** Der Geräte-Durchgang bestätigt Knopf-Optik, ruhenden Einstieg, die Take-Wanderung in allen Varianten (fremd/pausiert/< 7 s/eigenes Feld/Rückweg) und den Settings-Weg über den Workbench-Kopf. Der Widerspruch: der Long-Press soll wie beim Tastatur-Button **nur** den Hilfe-Toast zeigen statt der vollen Hilfe (`HelpActivity`) — der #107-Vertrag ist damit für den neuen Knopf aufgehoben. **#286** dokumentiert die Änderung (Hint in `ImeHintPolicy`, Help-Zugang bleibt über Settings → About). Detail: [state/ime-field.md](state/ime-field.md).

**2026-12-13 — #153 GESCHLOSSEN (Owner-Verdikt „it works").** Der Geräte-Durchgang auf v1.6.2/10602 bestätigt die Kette: OpenCode-Go-Preset → Fetch Models durch (kein HTTP 400, der `x-opencode-session`-Header trägt), der Reasoning-Spinner erscheint unselected mit den provider-gemeldeten Levels, die Wahl „high" persistiert, und das Diktat + Send läuft mit gewähltem Level end-to-end durch — damit ist die „Not verified"-Lücke des 401-Probes geschlossen. FEATURES-Satz drin; Detail: [state/settings.md](state/settings.md), [state/stt-providers.md](state/stt-providers.md). **Die historische Verdikt-Queue ist leer (#153, #214 am 2026-12-13 abgenommen, „it works" / „es passt überall"); der einzige offene `owner-verdict`-Check ist der von #282 (Workbench-Knopf) — Checkliste im HANDOFF-Eintrag zu #282.**

**2026-12-13 — #214 GESCHLOSSEN (Owner-Verdikt „es passt überall").** Der Geräte-Durchgang (v1.6.2/10602 auf 7T + zweitem Gerät) bestätigt beide Teile: die Fehlerkugel verschwindet beim Editieren sofort, der Token-Tresor bringt den Token beim Zurückwechseln ohne Neu-Eintippen. FEATURES-Satz drin; Detail: [state/settings.md](state/settings.md). **Rest-Queue mit echtem Gerätetest: #153.**

**2026-12-12 — #284 GESCHLOSSEN (Owner-Verdikt am 7T: „ist abgenommen, funktioniert").** Back aus der Workbench startet kein Diktat mehr: `WorkbenchActivity.onBackPressed()` schaltet den app-scopen `workbenchExitMs` scharf, der nächste IME-Bind konsumiert ihn (2-s-Fenster, `AutoStartPolicy.workbenchExitFresh`) und macht aus `FRESH_START` ein `NONE` — nur im `IDLE`-Zweig; `PAUSED`, die F5-Meldung und `ImeLeftoverPolicy` sind byte-gleich. Trace: `onStartInputView` trägt `workbenchExit=<bool>`. Umsetzung `24871c9`, Doku `c6eaa37`/`c5a5dad`, Tests 1535/0, Lint sauber, Release warnungsfrei. Detail: [state/session-lifecycle.md](state/session-lifecycle.md) („#284"), Entscheidung: [decisions/session-lifecycle.md](decisions/session-lifecycle.md), Fallstrick: [pitfalls/session-lifecycle.md](pitfalls/session-lifecycle.md). Nichts offen.

**2026-12-12 — #285 UI-Abbilder als editierbares Pseudo-HTML (`0752069`/`3725b1d`/`779b67f`/`dc97af5`, GESCHLOSSEN).** `docs/design/ui/` enthält die Workbench (fünf Zustände: Raw eingeklappt, Raw aufgeklappt, leere `new`-Seite, Leftover nicht transkribiert, Leftover transkribiert) und die Tastatur (diktierend, verarbeitend) als **editierbares** Pseudo-HTML — Custom-Elemente (`<screen> <card> <pill> <icon class="share"> <preview> <field> <caret> <foot> <leftover> <note>`), ein `<style>`-Block, Inline-`style` nur an Abweichungen, Blocknummern `data-block="W3"` plus `data-id` = echtes `android:id`. Das HTML ist die **Absicht**, der Code die **Wahrheit**: `scripts/check-ui-mockup.py` (Zeile im `pre-push`) macht ein `data-id` ohne Layout-Id zum Fehler. Der Owner editiert die Datei und zeigt auf einen Block, statt zu beschreiben. **Abgelehnt:** die Politur der Nummern-Chips (Rand statt Überdeckung, Nummern-Schalter) — ihn interessiert das funktionale Layout, nicht die Nummern-Kosmetik; verworfen, nichts davon ist im Repo. Detail: `docs/design/ui/README.md`, `docs/design/ui/index.html`.

**2026-12-12 — #283 Icon-Runde 2 UMGESETZT (`5fc9be1`/`7e1d790`/`4cc7bc7`/`93d83e6`), der Owner hat **C (Ablage)** gewählt, Issue geschlossen.** Neun Varianten in drei Familien, je drei Konstruktionen: **F** gekreuzte Werkzeuge (`f1` Hammer+Schraubenschlüssel 90°, `f2` Schraubenschlüssel+Zange 55°, `f3` Kontur 1,6), **G** Schraubstock (`g1` offen vorn, `g2` geschlossen, `g3` seitlich), **H** Werkbank von der Seite (`h1` breit mit Strebe, `h2` schmal mit liegendem Hammer, `h3` mit zwei Schubladen) — je `variant-*.svg` und `ic_workbench-variant-*.xml` in `docs/design/ime-workbench-icon/`. Galerie `preview.html` nach Familien (der Runde-1-CSS-Fehler mit Android-`#AARRGGBB`-Literalen ist behoben), pro Familie `comparison-f/-g/-h.png` bei 24/36 dp hell+dunkel. **Aktiv ist C (Ablage):** die Kriterien hatten A (Notizstapel) gewählt, der Owner hat nach der Galerie C vorgezogen und `ic_workbench.xml` getauscht (Pfad = `ic_workbench-variant-c.xml` + `android:tint`, `assembleRelease` und 1147/0 Tests grün). Bei 24 dp lesbar sind `f1`, `f3`, `h1`, `h3`, während `f2` und die G-Familie Details verlieren. 18 Dateien wohlgeformt (24/24 viewport, ein `<path>`, eine Farbe), Tausch-Probe 4× `assembleRelease` grün, `:app:testDebugUnitTest --rerun-tasks` 1147/0, kein Produktcode angefasst. **Offen:** Galerie ansehen und bei Gefallen per `cp` tauschen. Detail: `docs/design/ime-workbench-icon/README.md`, [state/ime-field.md](state/ime-field.md), Entscheidung: [decisions/ime-field.md](decisions/ime-field.md).

**2026-12-12 — #282 UMGESETZT, der Gerätecheck ist offen (`owner-verdict`).** Der Zahnrad-Slot der oberen IME-Zeile ist jetzt der **Workbench-Knopf**: Ein Tipp öffnet die Workbench und **nimmt einen laufenden Take mit** — der IME pausiert ihn (`workbench-handover`), `retargetPause` hängt das Pause-Ziel auf die eigene App um (meta-only), und der nächste Bind auf das Raw-Feld setzt denselben Take fort (ein Take, ein Eintrag, kein Leftover-Pfad). IDLE öffnet ruhend, Long-Press bleibt Hilfe, PROCESSING disabled; Settings läuft nur noch über den Workbench-Kopf. Icons: `docs/design/ime-workbench-icon/` (A–E plus F/G/H, **C aktiv** seit dem Owner-Entscheid 2026-12-12, `cp`-Tausch dokumentiert, kein Bildmodell-Lauf). Gezielte Klassen erzwungen grün; voller Lauf gemessen am erzwungenen Lauf vom 2026-12-12: 1526 Tests, 0 Fehler (app 1147, davon 7 übersprungen; core 324; analyzer 55). Lint sauber, Release warnungsfrei, Tausch-Probe grün. **Offen:** Gerätecheck der Checkliste (ruhender Einstieg, ~4-s-Take im Fremdfeld, Send ⇒ ein Eintrag, pausierter Take, Z10, Long-Press-Hilfe) — Checkpoint „< 7 s" erst nach #281. Detail: [state/ime-field.md](state/ime-field.md), Entscheidung: [decisions/ime-field.md](decisions/ime-field.md).

**2026-12-12 — #281 ABGESCHLOSSEN (`61d3c72`), Owner-Verdikt „all works" am 7T (Build 18:22:40).** Die flache 7-Sekunden-Regel ersetzt das #233-Kombikriterium: `ImeLeftoverPolicy` prüft nur noch `pausedDurationMs < SHORT_TAKE_FLOOR_MS (7000)` → `CANCEL_BELOW_FLOOR` (vor dem #219-Keep-Short-Circuit, `touched` als Parameter entfernt), der IME-Zweig ruft `controller.cancel(silent = true)` (kein #113-Clipboard/Toast, `stt-text` bleibt) und loggt `cancelled-below-floor`; ab 7 s ist der #217/#219-Vertrag byte-gleich. `markTouched()`/`touched` bleiben als Take-Record (KDoc: inert seit #281). **F8 (Owner):** `cross_app_keep_hint` nennt die Grenze und die Stille darunter, das Label bleibt — als owner-autorisierte Ergänzung zu #281s „No new strings needed" (die meinte die Toasts) dokumentiert. Gezielte Klassen 89 Tests, volle Suite erzwungen grün, Lint sauber, Release warnungsfrei, der neue Hint im Release-Artefakt per `aapt2 dump strings` belegt. **Abnahme 2026-12-12:** die Checkpoints (a) 4-s-Take per Geste → still, (b) ≥ 7 s Keep AUS → Verwerfungs-Toast, (c) ≥ 7 s Keep AN → Leftover-Seite im Workbench, (d) Zombie still und (h) der lesbare Hint in Settings → Advanced sind mit dem Owner-Verdikt „all works" durch. Detail: [state/session-lifecycle.md](state/session-lifecycle.md) („#281"), Entscheidung: [decisions/session-lifecycle.md](decisions/session-lifecycle.md), Fallstrick: [pitfalls/session-lifecycle.md](pitfalls/session-lifecycle.md).

**2026-12-12 — #280 ABGESCHLOSSEN (`30d016c`), Owner-Verdikt „all works" am 7T.** Die Vordergrund-Meldung stirbt jetzt mit dem Take: `PolishedVoiceInputIME.stopMicForeground()` und `PolishedRecognitionService.stopServiceForeground()` canceln ihre Notification-Id (1002/1003) **explizit** nach dem `stopForeground(REMOVE)` (defensiv: der angenommene Mechanismus — ein `notify()` verliert die FGS-Ownership, WIU-Verlust beim Hide — ist auf unseren Geräten NICHT reproduziert, siehe [pitfalls/device-lab.md](pitfalls/device-lab.md)), und ein echtes Dismissal setzt `foregroundAsserted = false`, damit der nächste Take real assertet statt nur zu posten. Gezielte Klassen 30 Tests, volle Suite erzwungen grün, Lint sauber, Release warnungsfrei. **Die Gerätemessung ist gelaufen und NEGATIV (2026-12-12):** Pixel 10a `68251JEA307489` — dort waren die Notifications nie erteilt, die Meldung war unsichtbar; OnePlus 7T `f6de166c` — Pre-Fix-Build per `dexdump` bewiesen (kein `NotificationManager.cancel` in `stopMicForeground`), Meldung im Flugmodus ≤ 1 s und nach einem erfolgreichen Netz-Send 0,2 s nach der FGS-Freigabe weg, weil `stopForeground(REMOVE)` bei gleicher Id korrekt abräumt. Der Fix ist damit **defensiv, nicht bewiesen**; er ist seit 18:22:40 auf dem 7T installiert (In-Place, `firstInstallTime` unverändert); das Issue ist am 2026-12-12 mit dem Owner-Verdikt „all works" geschlossen und für ein Wiederauftreten wiedereröffbar. Detail: [state/session-lifecycle.md](state/session-lifecycle.md) („#280"), Fallstrick: [pitfalls/session-lifecycle.md](pitfalls/session-lifecycle.md).

**2026-12-12 — #277 ist ABGESCHLOSSEN (Owner-Verdikt am 7T: „es funktioniert eigentlich alles sehr sehr gut").** Send versteckt die Tastatur sofort, der Wiedereintritt nimmt frisch auf bzw. setzt einen pausierten Take derselben App fort (F6), Rescue/Hold behalten die Tastatur, und im **Flugmodus** bleibt das IME zu ohne Textverlust — auch ohne Rescue-Checkbox. Geschlossen mit `44390ec`/`431e43b`. **Zwei Folge-Arbeitsaufträge aus demselben Gerätedurchgang: #280 (die FGS-Meldung „Processing voice input…" überlebt den Send, obwohl kein Take mehr läuft) und #281 (der Owner verschärfte die Verwerfungs-Regel auf FLACHE 7 SEKUNDEN — alle begonnenen Diktate unter 7 s werden beim App-Wechsel still verworfen, kein Toast, beide Keep-Stellungen; #233 ist damit überholt und geschlossen). #281 ist klein (Policy-Floor + Tests) und bereit für die Pipeline.** Detail: [state/ime-field.md](state/ime-field.md), [state/session-lifecycle.md](state/session-lifecycle.md).

**2026-12-12 — #278: GESCHLOSSEN — Owner-Verdikt „Works now" auf dem 7T (`1623ce3`).** Der Nachtest auf `8ded45c` hatte den ersten Anlauf widerlegt: Toast „previous token is kept", der abgelehnte Token aber weiter wirksam. Zwei belegte Defekte sind zu: `rollbackSttToken`/`rollbackLlmToken` schreiben Secret UND Tresor unbedingt (der #214-Zweig in `writeProvider` übersprang bei leerem Vorgänger den Tresorschreibvorgang — genau dort überlebte der abgelehnte Token) und lesen den Store danach zurück; `RollbackResult` (APPLIED/SUPERSEDED/FAILED) ist damit ein Beweis, keine Absicht, und „kept" wird nur bei bestandenem Read-back gerendert. Neu (Owner-Entscheidung F4): ist auch der Vorgänger abgelehnt, wird er aus Secret **und** Tresor gelöscht (read-back-geprüft) und die Meldung fordert einen gültigen Token. Der LLM-Token wird mit dem Mini-Chat von „Test Token" (`max_tokens=1`) geprüft statt mit dem Listing, und der Probe reist auf dem Chat-Client — sonst sieht der Go-Endpunkt nur HTTP 400 (#153). Vorgänger bei geändertem Endpunkt ist der Tresoreintrag der NEUEN URL (#214). 28 Guard-Tests, +3 Store-Tests, +1 Activity-Test; Suite 1126 + 324 grün, Lint sauber, Release warnungsfrei. Owner-Check bestanden: gültiger Vorgänger zurückgerollt + Diktat läuft, toter Vorgänger gelöscht, offline „not verified". Doku in FEATURES/decisions/pitfalls seit `355c39d`.

**2026-12-12 — #210 (Rotation) ist am Gerät abgenommen** („das mit der rotation passt", OnePlus 7T, `1.6.2`): die Seite überlebt die Recreation, Landscape zeigt die Voice-Bar. Geschlossen. **Rest-Queue mit echtem Gerätetest: #153, #214; #217/#219 sind am 2026-12-12 auf Owner-Anordnung geschlossen (durch die #281-Regel angepasst, Checkpoints in #281 aufgegangen); #233 ebenso (überholt) — der 0-s-Fall wird im #281-Gerätecheck mitgeprüft.**

**2026-12-12 — Sammel-Schluss der älteren Owner-Verdikte: #222, #224, #225, #226, #228, #229, #230 zu, Epic #227 mit ihnen.** Auf Owner-Anordnung („close group A"), ohne Einzel-Gerätetest; der Beleg steht je Issue im Schlusskommentar: #226/#222 über Absenz bzw. den einen Toast-Pfad, #224 über die grep-belegte Entfernung der drei Multipart-Felder, #225 über die testgepinnte Klassifikation (unsichtbar by design), #228/#229/#230 über neun Tage tägliche Nutzung des `1.6.x`-Builds auf dem 7T. **Rest-Queue mit echtem Gerätetest: #153, #210, #214 — ein gemeinsamer 15-Minuten-Durchgang; #233/#217/#219 sind am 2026-12-12 über die #281-Regelentscheidung geschlossen (überholt bzw. angepasst).**

**2026-12-12 — #238, #239 und #240 sind GESCHLOSSEN (Owner-Verdikt am OnePlus 7T).** Der Owner bestätigte alle drei auf dem Release-Build `15ee569` in einem Rutsch („they all pass") und verwies den Rest des Redesigns ausdrücklich ins offene #235 („the rest will be done in the open redesign ticket"). #238 (warme Palette) ist damit abgenommen; #239/#240 (RAW-Vertrag, Scroll-Stabilität) sind im Sandwich #249/#270 aufgegangen — die alten Mechanismen (`WorkbenchRawHeights`, der Deckel beim offenen Feld, „die Seite bewegt sich nicht") waren längst von #244/#249 abgelöst, das Owner-Verdikt bestätigt den Nachfolge-Vertrag. FEATURES-Sätze drin, `owner-verdict`-Label entfernt. **Offen bleibt #235 als Redesign-Sammelticket** — Palette-Ausbreitung auf Settings/Providers/Prompts/Output/Advanced, #215/#216, #156.

**2026-12-12 — #237 (Design-Matrix) ist MATERIALFERTIG und wartet auf die Owner-Wahl.** 72/72 Zellen (`ok`, manifest.json), 6 Reader-Durchgänge, Galerie + Dossier auf `origin/main` (`docs/img/design-matrix/`: `index.html`, `Dossier.md`, `SPEC.md`, `manifest.json`). Kosten gemessen **4,60 € von 5-€-Kappe** (OpenRouter-Delta 3,3962 USD + cortecs 1,5109 €; Live-Spot-Check 53,9078 USD bestätigt); Verfeinerungsrunde U6 übersprungen (Rest 0,40 € < 1,00-€-Gate). Bekannt und im Dossier protokolliert: **P-ime-Template-Defekt** — „the 18-word German sentence above" verweist aufs Workbench-Template, der Satz fehlt im eigenständigen IME-Prompt, deshalb scheitert `eighteen_words` bei den meisten IME-Zellen (Zellen mit Defekt-Flag bei der Wahl abwerten; SPEC.md trägt seit `b8ff489` die Protokollnotiz für einen künftigen Re-Run). Reader-Divergenz „drei IME-Streifen" (A ja / B nein, fast alle IME-Zellen) ist Signal, nicht Fehler — vor einer IME-Shortlist ansehen. Owner-Wahl ⇒ **Re-Palette-Entscheidung für #238** (#238 ist implementiert, `owner-verdict`-Queue; die Wahl ersetzt/ergänzt die Palette, kein Unblocking nötig) ⇒ danach Umbrella #235 schließen. Die Lockerung der US-Modell-Regel (budgetlimitiert, 5 €) ist in CONVENTIONS/DECISIONS/decisions/workbench dokumentiert (U0, `2e88d52`).

**NÄCHSTE SESSION — #247 (SDK-Aufräumen, Welle C) ist durch; alle drei Wellen aus #243 sind abgeschlossen.** Es bleibt Watch #248 (Play Large-Screen Stufe 3 ab April 2027), die älteren `owner-verdict`-Warteschlangen (Verdict-Queue in `STATE.md`) und der F-Droid-Pickup von 1.6.1/1.6.2 (Tags 2026-12-11, erwartet ~2026-12-15 / ~2026-12-16). Was Welle C nachtrug: `targetSdk` 37 in `AGENTS.md`/`CONVENTIONS.md`, den #245-Bullet im DECISIONS-Router, den `STATE`-Nachzug (Pending, F-Droid-Kette, Device-Notes 1.6.2 auf Pixel 10a + S5), die FEATURES-Reihenfolge (1.6.2 über 1.6.1), die B3-Getter-Lehre in `pitfalls/foundations.md`, die #234-Einlösung im build-release-Fallstrick, den `index.md`-Slug-Satz und den N16-Nachtrag im #243-Plan-Kommentar. Kein Code, kein Release.

**Vorher — #246 ist durch; Watch #248 war der nächste Schritt.** Die Welle B ist als **1.6.2/10602** umgesetzt und auf dem neuen API-37-Emulator verifiziert:

1. **SDK-Bump:** `compileSdk`/`targetSdk` 37 + `suppressUnsupportedCompileSdk=37`; **AGP 9.1.1 reicht** (F3 nicht gebraucht). Side-finding: `SHOW_IMPLICIT` ist API-37-deprecated, lint `WrongConstant` verlangt sie weiter → `@Suppress("DEPRECATION")` an zwei Stellen.
2. **Local Network (Kernposten):** `LocalNetworkGate` (Private Ranges inkl. VPN = LAN, Loopback ausgenommen, fail-open), `SttFailure.LOCAL_NETWORK` mit Latch + Hint + Recovery-Kind, `canReach`-Gate in Runner und Pipeline (null Requests, null Evidence), Anfrage über **Providers** (primär) + `PermissionTrampolineActivity` (IME-Fallback; aus `MicrophonePermissionActivity` hervorgegangen, Mikrofon-Pfad byte-gleich). Der Rescue-Pfad trug die Fehlerklasse auf `PartialInfo.failure` — die Lücke fand der Emulator, Fix `2c1d622`.
3. **Verifikation:** erzwungene Suite **1429 Tests, 0 Fehler**; `lintDebug` ohne `OldTargetApi` sauber; Release-Compile warnungsfrei; aapt2: `ACCESS_LOCAL_NETWORK` + `targetSdkVersion:'37'`. API-37-Emulator-Matrix: LAN ohne Grant blockiert (Journal `LOCAL_NETWORK`, Dialog), LAN mit Grant (10.0.2.2 **und** Host-LAN-IP) HTTP 200, Loopback ohne Grant ok, öffentlicher HTTPS-Endpunkt HTTP 200 (CT default-on ohne Regressionsfall), Rotation/Pause/FGS/Toasts/RecognitionService ohne Befund. Emulator-Eigenheiten in [pitfalls/device-lab.md](pitfalls/device-lab.md).
4. **Update-Notices** einmalig gelesen (11 Hinweise, Liste in [decisions/build-release.md](decisions/build-release.md)); kein Upgrade committet. `OldTargetApi`-Ignore entfernt (Einlösung #234).
5. **Owner-Punkte (halten das Issue nicht offen):** Play-Console-Deklaration für `ACCESS_LOCAL_NETWORK` (wirksam ab 25.08.2027; Dialog-Copy: „find, connect to, and determine the relative position of nearby devices") und die Geräte-Regression über `owner-verdict`. F-Droid-Pickup von 1.6.2 ~3–5 Tage nach dem Tag.
6. **Fallstrick für Nachahmer:** das frische API-37-Image zeigt bei der ERSTEN IME-Bindung keine Input-View (`ImeTracker … PHASE_IME_ON_SHOW_SOFT_INPUT_TRUE`); ein `ime set` auf Gboard und zurück bindet neu (Details `pitfalls/device-lab.md`).

**Vorher — #245 ist durch.** Die SDK-Welle A ist als
**1.6.1/10601** ausgeliefert (Bump `bc0b0c5`, Pin `465cdf1`, Tag `v1.6.1` separat gepusht,
Alpha-Upload über `release.yml`; Whatsnew 193 Zeichen). Die Stationen kurz:

1. `minSdk` 29 + FGS-Typ-Guard (die Mikrofon-Konstante ist API 30) — Lint erzwungen, genau
   zwei `InlinedApi`-Funde, danach 0 Findings; Release-Compile warnungsfrei.
2. API-29-Test-Legs (Robolectric 29) für IME-Insets, Rebind-Churn, Toast-Strips, Clipboard;
   erzwungene Suite 1408 Tests / 0 Fehler.
3. Emulator-Matrix (13 Punkte) auf `Medium_Phone_API_29` — ohne Regressionsbefund.
4. **Encoder-Evidenz:** der Emulator kann kein OGG (Goldfish-Images registrieren keinen
   Opus-Encoder) → Kontingenz an den Owner → **auf dem S5 (klte, LOS 17.1) belegt**:
   vier Fragmente `mode:"ogg"`, `mediaType:"audio/ogg"`, `OggS`, kein `fallback`.
   Details in [state/build-release.md](state/build-release.md) („#245"), Entscheidung in
   [decisions/build-release.md](decisions/build-release.md) (2026-12-11).
5. Doku-Sweep: vier falsche „API 30"-Aussagen → „seit API 29", alle minSdk-Floor-Aussagen
   auf 29, README-Nutzerzeile „Requires Android 10 (API 29) and newer.".
6. Geräte: `68251JEA307489`, `f6de166c`, `d890cc9e` alle auf 1.6.1 in place;
   `R7SRB06XF5K` war nicht angeschlossen.

**Nächster Schritt: #246 (targetSdk 37)** — `ACCESS_LOCAL_NETWORK`-Konzept, CT-Verifikation,
`OldTargetApi`-Einlösung, Update-Notices im selben Zug, Play-Deklaration 25.08.2027. Danach
#247 (Aufräumen) und Watch #248. Der Issue-Abschluss von #245 (Kommentar + `owner-verdict`)
ist Sache des Orchestrators.

**NÄCHSTE SESSION — FREI. Die Feedback-Runde #270 ist ABGESCHLOSSEN; das Owner-Verdikt ist
vollständig.** Der Owner hat am 2026-12-10 (spät) sein finales Gerät-Verdikt gegeben:
**„für mich ist das sandwich-epic erledigt. oder willst noch dass ich konkret was abchecke?"**
Alle 14 Befunde der Runde sind umgesetzt und am Gerät GUT. Die Stationen:

1. „zugeklappt on entry und last-app-logo" — Befunde 13 (ruhiger Eintritt: beide Sektionen
   starten zugeklappt, keine Tastatur bis auf Aktion; `9948de4`) und 14 (Last-App-Logo auf
   allen vier Share-Buttons; `f772c68`) gut (Issue-Kommentar 7602216673).
2. „passt super jetzt" — nach der Root-Cause-Diagnose (Android-11-Paketsichtbarkeit ohne
   `<queries>`/`ACTION_SEND text/plain` → `NameNotFoundException`, AdaptiveIconDrawable mit
   LEEREN Bounds) und dem Manifest-Fix `dd6d183`; Beweis im Log:
   `icon=AdaptiveIconDrawable Rect(0, 0 - 0, 0)`. Fallstrick in `pitfalls/workbench.md`.
3. Das finale Verdikt (siehe oben).
4. Zu den drei offenen Punkten: **„2 vergessen wir 3 auch und 1: da passt auch alles"** —
   (1) die letzten Checklistenpunkte (Befund 9 ◀/Black Screen, Befund 11 Vorschau-Vertrag)
   sind am Gerät GUT; (2) das Watch-Item **Phantom-Leerzeichen** und (3) die
   **A03-Streifen-Diktat-Weisung** sind FALLSCHLOSSEN (2026-12-10) — der Owner lässt beide
   fallen, ohne Charakterisierung; es gibt keinen offenen Eintrag mehr dazu.

Schluss-Doku erledigt: die FEATURES-Sätze der Runde stehen in `docs/FEATURES.md`
(Schlusskommentar in #270 = Issue-Kommentar 7603118749); die Wireframe-Lektion des Owners
(„das Zeichnen des Bildes (wireframe) hat es dann gebracht") steht in
`CONVENTIONS.md` → „Owner Workflow". **Das Issue #270 ist GESCHLOSSEN (2026-12-10, spät):
der Owner erklärte „Epic 270 ist hiermit ABGENOMMEN!" — mit diesem ausdrücklichen Wort hob
er die Konvention „der Agent schließt nie" selbst auf; der Abschluss-Kommentar ist
7603322829.** Die damals verbliebenen Verdikt-Warteschlangen (#222, #224–#226, #228–#229, #233) wurden am 2026-12-12 im Sammel-Schluss erledigt — #222/#224–#226/#228–#229 geschlossen, #233 wartete auf #277 (jetzt geliefert, Fall noch nicht geprüft). Die Sandwich-Familie selbst (#249 Epic, #242, #251–#268) ist am
2026-12-10 auf das Owner-Abnahme-Wort hin geschlossen (reason completed, je Ticket ein
Verweis auf das #270-Schlussverdict).

**Was bleibt:**

- Watch **#248** — Play Large-Screen Stufe 3 ab April 2027; die SDK-Wellen **#245/#246/#247**
  sind abgeschlossen, es wartet nichts mehr hinter einer Abnahme.
- Die älteren, davon unabhängigen Verdikt- und Watch-Punkte (verdict queue in `STATE.md`,
  #129, F-Droid-Pickup, Palette-Ausbreitung) bleiben, wie sie sind.
- Geräte-Randnotiz (nicht blockierend): das Pixel startet die App nicht per USB
  (`Error type 3`, GrapheneOS-USB-Sperre — Neustart/Entsperren löst es mutmaßlich).

**Automation:** issue-janitor (cron Mo 09:00 Europe/Vienna) ist aktiv — nichts zu tun.
