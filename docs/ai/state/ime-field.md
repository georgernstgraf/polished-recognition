---
type: State
title: Project State — IME and the Target Field
description: The keyboard surface, its output control, the palette and the dictation transcript.
tags: [knowledge, state, ime-field]
generated: { by: opencode/knowledge-persistence, at: 2026-12-24T20:48:00Z }
verified: { by: opencode/knowledge-persistence, at: 2026-12-24T20:48:00Z }
sources: ["#334", "#333", "#319", "#318", "#314", "#308", "#304", "#232", "#231", "#229", "#222", "#213"]
status: stable
---

# Project State — IME and the Target Field

## #334 — IME-Pause-Knopf: ruhige 30-%-Scheibe in IDLE/PAUSED, `ic_resume` entfernt (2026-12-24, umgesetzt — am 2026-12-24 vom Owner abgenommen und GESCHLOSSEN)

- **Code-Commit:** `3c5e3f9` (Code + Tests + `ic_resume`-Löschung); Doku/Mockup/Screenshots in den folgenden #334-Commits.
- **Was:** `PulseAlphaPolicy.CALM = 0.3f` — IDLE/PAUSED pinnen die Innen-Scheibe auf 30 % (vorher `FULL`); `PulseColorPolicy.target(state, calmBase, foregroundBase, pulse)` nimmt die getrennte ruhige Basis (`colorForeground` via `themeColorStateList(android.R.attr.colorForeground)`, Q2: am SDK geprüft, nicht als `textColorPrimary` angenommen) und lässt PROCESSING auf `textColorPrimary`/halber Deckung und RECORDING auf `recording_pulse_red` unverändert. `PolishedVoiceInputIME.applyUiState` setzt in IDLE `pr.setImageDrawable(pauseIndicator)` statt `setImageResource(R.drawable.ic_resume)`; `applyAlpha()` konfiguriert den Drawable in allen Zuständen (IDLE == PAUSED byte-gleich: Ring `textColorPrimary` `0xFF`, Scheibe `colorForeground` @ 0,3 = 77/255). `res/drawable/ic_resume.xml` gelöscht; `ic_pause.xml` bleibt XML-Fallback (`android:src`, `android:tint="?android:attr/textColorPrimary"`); Layout-Kommentar, `strings.xml`-Kommentar und alle ↺-/`ic_resume`-Kommentare in `PolishedVoiceInputIME`, `AutoStartPolicy`, `VoiceSessionController`, Tests gesweept. Content-Descriptions/Click-Pfade unverändert (`ime_new_take_desc`/„New take", `ime_resume_desc`/„Resume").
- **Tests:** `PulseAlphaPolicyTest` (PAUSED/IDLE → `CALM` 0,3, `FULL` 1f), `PulseColorPolicyTest` (4-Argument-Signatur: RECORDING rot, IDLE/PAUSED `calmBase`, PROCESSING `foregroundBase`), `PauseIndicatorDrawableTest` (PAUSED/IDLE-Semantik 30 %), `ImeBlinkScopeTest` (PAUSED/Restored: `innerColour` = `colorForeground`, `innerAlpha` 0,3, `innerArgb` == `@color/line`; IDLE: `PauseIndicatorDrawable`, identischer Zustand wie PAUSED, `ime_new_take_desc`, Tap zählt Start; Tint-Test erwartet `colorForeground`), `ImeThemeTest` (`Theme_Material_Light`-Wrapper, Guard `colorForeground != textColorPrimary`, Ring `textColorPrimary`, Scheibe `colorForeground` @ 0,3), `ImePauseButtonLayoutTest` (Kommentar; XML-Pins unverändert), `PulseColorPolicyTest`-Nachbarn.
- **Doku/Mockup:** `docs/design/ui/ime.html` (`icon.paused::after` `opacity:.3`, Captions: pausiert/IDLE ruhige 30-%-Scheibe im opaken Ring, kein Resume-Symbol), `README.md`-Puls-Zeile ergänzt, `docs/FEATURES.md` Z. 103/214 ohne ↺-Glyph (der #334-Satz folgt erst beim Issue-Abschluss); `CONVENTIONS.md` (Icon-Liste, Blink-Regel), `ARCHITECTURE.md` (#304/#334-Absatz, `applyAlpha`-Farbrollen), `decisions/ime-field.md` + `DECISIONS.md`, `pitfalls/ime-field.md` (Puls-Pin, Tint, `colorForeground`-Rolle), `HANDOFF`/`STATE`.
- **Verifikation:** Zielklassen erzwungen grün, volle Suite `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache`, `assembleRelease`, vier Doku-Gates, Grep-Gates (`ic_resume`/↺), pre-push; Screenshot-Lauf `scripts/screenshots.sh --serial emulator-5556 --out docs/img`.
- **Owner-Check:** hell + dunkel: im Leerlauf bei `0:00` ruhige 30-%-Scheibe im voll deckenden Ring, kein ↺; nach Pause dieselbe ruhige Scheibe, Send aktiv; nach Fortsetzen roter pulsierender Kreis; Verarbeiten pulsierender Vordergrund-Halbkreis. **Owner-Verdikt (2026-12-24): „Approved."** — abgenommen; 7T `f6de166c` per Wireless-ADB `10.8.0.28:38483` mit `installRelease` nachinstalliert (Pixel 10a + A03 bereits), `docs/FEATURES.md`-Satz ergänzt, `owner-verdict`-Label entfernt, Issue GESCHLOSSEN (closing), Pipeline-State archiviert. **Pipeline:** Frage-Sieb ohne Owner-Fragen (Ride-on, 3 planner-decidable), Plan-Review 1/5 approved (5 non-blocking), Code-Review 1/5 approved (4 non-blocking), Post-Flight erzwungen grün (gefilterte Suite), keine superseded Tickets; kein Version-Bump/Release.

## #333 — Alle Toasts = Android-System-Toasts, eine Linien-Rolle, Platzhalter (2026-12-24, umgesetzt — am 2026-12-24 vom Owner abgenommen und GESCHLOSSEN)

- **Was:** `ui/ToastStrip.kt` (Strip + IME-/Workbench-Hosts) und `ui/ToastStripPolicy.kt` samt Tests gelöscht; `ui/Toasts.kt` ist reine System-Toast-Fassade (`show` + Re-Show-Kette, `short`, `hint`/`dismissHint`, `cancelAll`, `reshows`; keine Host-Registry/kein Strip-Zweig); Host-Felder/Attach/Detach/`toastStripText()` in `PolishedVoiceInputIME`/`WorkbenchActivity` entfernt; die früheren Toast-Strip-Ressourcen aus beiden `colors.xml`, `XmlColorPolicyTest.OWNED_COLOURS = { recording_pulse_red }` (abgelöst durch #333). Q6: `voice_keyboard_hint`, `ime_leftover_discarded`, `config_export_failed`/`config_import_failed` (ohne Cause), `ime_stt_*`, `ime_rescue_saved` und `failureText`/`rescueText` komprimiert (≤ 2 Zeilen, technische Ursache nur ins Log; `ToastTextPolicyTest`, `SttFailureTextTest`/`ImeCompletedHandoverTest` umgestellt); #277-Hide-Bedingung unverändert.
- **Linien:** `res/color/line.xml` (`?android:attr/colorForeground`, `android:alpha="0.3"`) ersetzt die fünf Dividers/Hairlines samt View-Alpha, `app_button_bg`/`help_chip`-Strokes und `raw_bar_language` `@null`; `XmlColorPolicyTest` erlaubt die Rolle `@color/line` (kein Paletten-Eintrag) und pinnt die Auflösung auf API 29/34; `WorkbenchThemeTest`/`WorkbenchLayoutPolicyTest`/`AppButtonPolicyTest` nachgezogen.
- **Verifikation:** Zielklassen (`ToastsTest`, `Workbench*Test*`, `Ime*Test*`, `SttFailureTextTest`, `ToastTextPolicyTest`, `XmlColorPolicyTest`, `AppButtonPolicyTest`) grün; volle Suite erzwungen `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` grün (1755 Tests: app 1359/0/12 skipped, core 341/0, analyzer 55/0; Lint „No issues found."), `assembleRelease` warnungsfrei, vier Doku-Gates grün; Grep-Gates (Code + Prosa) grün; `scripts/screenshots_driver.py` py_compile + voller Emulator-Lauf (32 PNGs/16 Zustände, Toast-Gate-Selbstprobe positiv + negativ grün); pre-push-Hook aktiv.
- **Review-Fix B1/B2 (`9bd2a4c`):** `PolishedRecognitionService`-Blank-Rescue und Fehlerpfad zeigen `SttFailureText.resFor`-Kurzlabel und loggen die technische Meldung (`Log.w`), `cb.error` mappt weiter mit der technischen Meldung; `ToastTextPolicyTest` erzwingt EIN 70-Zeichen-Zwei-Zeilen-Budget für alle Toast-Strings und -Plurale (repräsentative Platzhalter-Ersetzung) inkl. `failureText`/`rescueText` und Inline-Provider-Toasts sowie die Call-Sites ohne Ursachen-Interpolation; weitere komprimierte Strings (`settings_token_previous_dead`, `settings_token_no_previous`, `settings_save_blocked`, `model_not_in_fetched_list_saved`, `ime_delivery_pending`, `ime_delivery_salvaged`, `ime_mic_blocked`, `ime_leftover_saved`/`discarded`, `no_models_yet`, `recovery_failed`, `recovery_recovered`/`still_pending`, `cancelled_dictation_saved`); N2 Gravity-KDoc, N5 redundante Kondition entfernt, N6 `ime_stt_local_network` „Local network — allow in Providers".
- **Owner-Verdikt/Closing (2026-12-24):** „Everything turned out really beautiful. Please close the ticket." — abgenommen; 7T `f6de166c` per SSH/termux-open mit APK `/sdcard/Download/polished-333.apk` (Build `9bd2a4c`) installiert und geprüft, Pixel 10a `68251JEA307489` + A03 `R7SRB06XF5K` trugen `9bd2a4c` via `installRelease`; `owner-verdict`-Label entfernt, Issue GESCHLOSSEN (closing), Pipeline-State archiviert (Orchestrator nach diesem Doku-Push). **Pipeline:** Plan explizit vom Owner freigegeben (Plan-Kommentar `8034970367`); Plan-Review 2/5 approved (R1 3 blocking gefixt, 4 non-blocking); Code-Review 2/5 approved (R1 B1/B2 in `9bd2a4c` gefixt, B3 Orchestrator: `owner-verdict`-Label + Tester-Checkliste Kommentar `8037684706`; R2 6 non-blocking); Post-Flight erzwungene gefilterte Aggregat-Verifikation grün (33 Tasks executed, BUILD SUCCESSFUL), Working Tree clean, `origin/main == HEAD == 9bd2a4c`; kein Version-Bump/Release. **Watch (N4):** vorbestehender `VoiceSessionControllerTest`-Fall flakte einmal unter Last, kein eigenes Issue, unabhängig vom Diff.


## #319 — ImeThemeTrace auf die Farbrollen aufgeräumt (2026-12-24, umgesetzt — GESCHLOSSEN mit Closing-Commit)

- **Was:** `ImeThemeTrace.log` schreibt nur noch `event`, `night`, `density` und die Framework-Farbrollen (`colorBackground`, `textColorPrimary`/`Secondary`/`Tertiary`/`PrimaryInverse`, `colorControlNormal`/`Activated`, `colorAccent`, `colorForeground`); die schwere `listDivider`-Rasterdiagnostik (`divider`/`sample`/`raster`, Bitmap-Allokationen, Pixel-Schleifen, `"%.1f".format`) und der `base:`-Vergleich gegen `Theme.DeviceDefault.DayNight` sind gelöscht; `argb()` formatiert mit `String.format(Locale.ROOT, "#%08X", value)`. `PolishedVoiceInputIME.onConfigurationChanged` loggt mit `uiContext ?: this` (dasselbe Muster wie `applyAlpha()`), `onCreate` bleibt beim Service-Kontext. Keine Verhaltensänderung an der Tastatur.
- **Tests:** `ImeThemeTest` — Rollenliste ohne `listDivider=`, Negativ-Pins gegen `listDivider=`/`coverage=`/`intrinsic=`/`base:`, neuer Locale-Test (`Locale.GERMANY` ⇒ keine Komma-Dezimalzahlen, `finally` restauriert), neuer Theme-Quell-Test (`onConfigurationChanged` trägt die Wrapper-Werte aus `uiContext`) plus Fallback-Test ohne Input-View.
- **Verifikation:** Zieltest `ImeThemeTest`, volle Suite `./gradlew test lintDebug`, `assembleRelease`, vier Doku-Gates, pre-push grün; kein `docs/FEATURES.md`-Satz, kein Version-Bump/Release.
- **Pipeline/Closing:** Plan-Review Runde 1/5 approved (3 non-blocking), Code-Review Runde 1/5 approved (3 non-blocking), Post-Flight erzwungen grün (1769 Tests/0 Fehler/12 skipped, Lint „No issues found.", vier Doku-Gates grün); Commits `53eb4a7`, `e00248c` + Closing-Commit; Issue mit Closing-Commit geschlossen (autonom schließbar), keine superseded Tickets; kein `docs/FEATURES.md`-Satz, kein Version-Bump/Release.

## #318 — Robolectric-Pins für OxygenOS-Wrapper und undurchsichtige Tastaturwurzel (2026-12-23, trivial direkt umgesetzt und GESCHLOSSEN)

- **Pins in `ImeThemeTest.kt`:** der Input-View trägt einen frischen `ContextThemeWrapper` (nicht der Service-Kontext), löst `colorBackground`/`textColorPrimary` wie `Theme.PolishedRecognition.Plain` auf und bekommt pro `onCreateInputView()` ein neues Wrapper-Objekt; `applyAlpha()` nutzt nachweislich den `uiContext` (gegen ein kontrastierendes Wrapper-Theme geprüft, inkl. PAUSED-`PauseIndicatorDrawable`); beide Layout-Wurzeln (`layout/` und `layout-land/`) sind statisch auf `android:id="@+id/ime_root"` und `android:background="?android:attr/colorBackground"` gepinnt.
- **Verifikation:** Zieltest `ImeThemeTest` (`--rerun-tasks`) grün; volle Suite `./gradlew test lintDebug --rerun-tasks` grün; `assembleRelease` grün; pre-push grün. Commit `9da385d`; keine Produktions-/Layout-Änderung, kein `docs/FEATURES.md`-Satz, kein Release. Plan klassifizierte `trivial`, daher Pipeline-Bypass und direkte Umsetzung; #319 bleibt eigenständig offen.

## #314 — Welle 0/2: Die Tastatur trägt das App-Theme, Systemfarben statt Palette (2026-12-21, umgesetzt — am Gerät abgenommen und GESCHLOSSEN)

- **Welle 0:** `PolishedVoiceInputIME.onCreate` ruft `setTheme(R.style.Theme_PolishedRecognition_Plain)` vor `super.onCreate()`; `ImeThemeTrace` schrieb `theme-colors` (Modus, Framework-Rollen, damals zusätzlich rasterisierter `listDivider` und `Theme.DeviceDefault.DayNight`-Basis) bei Start und `onConfigurationChanged`; seit #319 nur noch die Farbrollen. Probe auf 7T/A03/Pixel 10a in hell + dunkel (Zahlen und Screenshots in den Issue-Kommentaren). `ImeThemeTest`/`ImeLanguageDropdownTest` decken das Setzen/den Theme-Row; die #44-Schwarz-auf-Weiß-Zeile ist weg.
- **Welle 2:** `ime_voice_input.xml` + `layout-land` ohne `@color/`-Verweise: Wurzel `?android:attr/colorBackground` (opak), Texte/Icons `?android:attr/textColorPrimary`, LLM-Checkbox ohne `buttonTint` (nativ, Owner-Entscheid 4). `ime_scrollbar_thumb` = `?android:attr/colorControlNormal` (Q4). `applyAlpha()` liest nur `textColorPrimary` aus dem Theme-Kontext und `recording_pulse_red` aus `R.color`; die redundanten `setTextColor`/`imageTintList`-Zeilen sind gelöscht, Puls + PAUSED-Restore bleiben. Die vier IME-Rollen (`recording_overlay`, `recording_text_primary`, `recording_icon_tint`, `recording_divider`) sind aus beiden `colors.xml` gelöscht; Allow-Liste nur noch `recording_pulse_red` (die frühere Toast-Farbe ist abgelöst durch #333 — System-Toasts). **7T-Befund:** OxygenOS hält die Framework-Attribute des Service-Theme nach einem Live-Moduswechsel stale — `onCreateInputView` inflatiert deshalb mit frischem `ContextThemeWrapper` (`uiContext`), `applyAlpha` nutzt ihn; A03/Pixel aktualisieren selbst. `ImeBlinkScopeTest` auf Theme-Auflösung und natives Checkbox umgestellt, `ImePauseButtonLayoutTest` auf `?android:attr/textColorPrimary`.
- **Beobachtung außerhalb #314 (Pixel 10a, Android 17):** Edge-to-Edge schiebt den Settings-/Advanced-Titel unter die Statusleiste — nicht angefasst, im Issue-Kommentar notiert. (Inzwischen umgesetzt in #317: [settings.md](settings.md) „#317".)
- **Owner-Verdikt (2026-12-21, OnePlus 7T `f6de166c` + Samsung A03 `R7SRB06XF5K`, hell + dunkel): abgenommen** — die Tastatur trägt das App-Theme, der Sprach-Dropdown ist in beiden Modi lesbar, der Live-Hell/Dunkel-Wechsel am 7T zeigt kein Stale-Theme (frischer `ContextThemeWrapper`), LLM-Checkbox nativ, Scrollbalken-Daumen sichtbar; Checkliste inkl. Live-Wechsel erfüllt. Schlussbericht 7919907126, `owner-verdict`-Label entfernt, Issue mit diesem Commit geschlossen.

## #308 — IME-Oberzeile als FlexRow, Landscape-Einzeile, geteilter Sprach-Dropdown, Ring volldeckend (2026-12-20, umgesetzt; am 7T abgenommen — Owner-Verdikt „perfect", Schließung mit diesem Commit)

- **Was:** (1) `ime_row_top` ist ein `ui/FlexRow` (`app:flexWrap="true"`, `space-between`) ohne Trennstriche; Kinder: `ime_row_head` (wrap_content: `ime_workbench_button` + `ime_stage_text` direkt dahinter), `ime_rec_timer`, `ime_language_spinner` (`AutoCompleteTextView`), `ime_llm`. `quickSettingsDivider`/`ime_quick_settings_divider` gelöscht; `ime_stage_text` `wrap_content` statt `0dp`/weight; `setQuickSettingsVisible` blendet nur noch Sprache/LLM. (2) `layout-land/ime_voice_input.xml` neu: der Transcript bleibt oben, darunter EIN `FlexRow` (`app:flexWrap="false"`, `id ime_row_top`) mit allen neun Kontrollen + Stage; die fünf Bottom-Knöpfe fest 48×72 dp (kein `0dp`/weight), `ime_row_buttons` fehlt absichtlich (`tools:ignore="InconsistentLayout"` an beiden Wurzeln); `applyTranscriptMaxHeight` misst bei fehlendem `rowButtons` nur `ime_row_top` einmal (nie 0/uncapped, nie doppelt). (3) IME-Sprachfeld auf `AutoCompleteTextView` + geteilten `LanguageDropdownAdapter` (`itemLayoutRes = ime_spinner_dropdown_item.xml` mit `language_name`, weiß/schwarz, ohne Papierkorb) umgestellt; `focusable=false`+`focusableInTouchMode=false` zusätzlich in Code, `threshold=Int.MAX_VALUE`, Klick→`showDropDown`, `wrap_content` + `minWidth 56dp` + `ellipsize=end`, `@null`-Hintergrund, explizite `recording_text_primary`; Auswahl schreibt `settings.targetLanguage` (`null` für NONE), `refreshQuickSettings` rebuildet/seedet ohne Öffnen, `applyAlpha` setzt `setTextColor(base)` direkt; `silenceLangListener` bleibt nur für den LLM-Haken; `ime_spinner_item.xml` und die alte Spinner-Listener-Logik gelöscht. (4) `PauseIndicatorDrawable.RING_ALPHA = 0xFF` — Ring volldeckend; Innenkreis-Puls/PAUSED/PROCESSING, Tint-Ignoranz (B1), 24-dp-Viewport, Stroke 1,6 unverändert.
- **Tests:** neu `ImeLandscapeLayoutTest` (`@Config(w892dp-h412dp-land)`: neun Ids + Stage, genau eine `FlexRow` `flexWrap=false`, keine `ime_row_buttons`/Divider-Id, feste 48×72-dp-Knöpfe, Transcript oben, Einzeilen-Ausrichtung, Cap aus einer gemessenen Zeile), `ImeLanguageDropdownTest` (closed `wrap_content`/56 dp/Ellipsis/Focus/Threshold, geöffnete Breite über geteilte Policy+Seam, `settings.targetLanguage` inkl. `null`, Service-Zeilen schwarz/weiß, disabled+0.4f bei LLM aus/eigenem App), `ImeTopRowStateTest` (Sichtbarkeit je Zustand Portrait+Landscape, `space-between`-Positionen, Stage links hinter dem Knopf, N2 Wort-löschen aktiv); `PauseIndicatorDrawableTest`/`ImeBlinkScopeTest` auf `0xFF`; `ImeBlinkScopeTest`-Sprachfeld-Test auf `AutoCompleteTextView`; `LanguageDropdownLayoutTest`/`LanguageDropdownWidthPolicyTest`/`WorkbenchActivityTest` (#308-Breite); `ImePauseButtonLayoutTest`/`ImeSwitchGlyphTest`/`ImeTranscriptTest`/`ImeLlmTargetTest`/`ImeNoTakeBarTest`/`ImeFullscreenModeTest` grün.
- **Doku/Mockup:** `docs/design/ui/ime.html` (Trennstriche raus, FlexRow-`space-between`, Stage-Gruppe links, Ring-CSS opak), `CONVENTIONS.md` (IME-Oberzeile/Sprachfeld/Dropdown-Breite/Blink-Regel), `ARCHITECTURE.md`, `pitfalls/ime-field.md`, `decisions/ime-field.md`/`workbench.md`, `state/ime-field.md`/`workbench.md`, Router. Kein Version-Bump/Release/Screenshot-Lauf; `docs/FEATURES.md` erst beim Issue-Abschluss.
- **Verifikation:** erzwungene Zielklassen, volle Suite `./gradlew test`, `lintDebug` („No issues found."), `assembleRelease`, `check-docs.py`, `check_docs_test.py`, `check-ui-mockup.py`, `check_ui_mockup_test.py`, pre-push grün. **Gerätebeleg für die Dropdown-Ursache:** A03 (720 px, density 320), Popup-Frame 332 px = Text ~278 px + 24-dp-Zeilenpadding + Hintergrund-Padding — null Reserve in #303; darum #308 echte Zeilenmessung + 2-dp-Marge.
- **Owner-Verdikt (2026-12-20, OnePlus 7T nach `install -r`): „perfect".** Portrait ohne Striche, gleichmäßig verteilt, Sprachwechsel sauber; IME- und Workbench-Dropdown so breit wie „LLM, keep language"; Landscape alle neun in EINER Zeile, Transcript darüber, gut tappbar; Ring volldeckend hell+dunkel; PROCESSING nur Knopf+Stage links dahinter, in Landscape Prozess-Folge in derselben Zeile.

## #304 — IME-Redesign: Leiste durchgehend neutral, Pausenscheibe im statischen Ring (2026-12-19, `83f1f53`; Owner-Gerätecheck offen)

- **Was:** neues `service/PauseIndicatorDrawable` (24-dp-Viewport, Ring-Stroke 1.6, statischer Außenring mit 50 % Alpha der Vordergrundfarbe in #304 — dynamisch `Paint.alpha = 0x80`, keine neue Farbrolle; seit #308 voll deckend `RING_ALPHA = 0xFF` — um eine gefüllte innere Scheibe; ignoriert ImageView-Tint per No-op-Overrides, malt nur eigene Paints, B1). `PolishedVoiceInputIME.applyUiState` tauscht den `ImageButton` in RECORDING/PAUSED/PROCESSING auf den Drawable (IDLE ↺ bleibt `ic_resume` samt XML-`android:tint`; PROCESSING deaktiviert, Vordergrund-Puls mit Deckel 0,5); `applyAlpha` ist auf den reduzierten Scope umgebaut: `rowTop`/`rowButtons` Alpha 1, alle Icons/Workbench-Button auf `recording_icon_tint`, Timer/Stage/Checkbox/Sprache/Transkript neutral `recording_text_primary`, **`pauseResumeButton`-Tint nicht mehr geschrieben**, Innerkreisfarbe via `PulseColorPolicy.target(state, foreground, pulse)`, Innenalpha via `PulseAlphaPolicy.target(state, breathAlpha)` (RECORDING 0,3↔1,0; PROCESSING × 0,5 = 0,15↔0,5; sonst FULL); Ring und Innenkreis stoßen ohne Padding aneinander (`INNER_RADIUS_DP = RING_RADIUS_DP − RING_STROKE_DP/2`); `applyAlpha()` läuft am Ende von `applyUiState`, damit ein restaurierter PAUSED-Take (setFlashing(false) early-return) konfiguriert wird. Alte gestapelte KDocs über `applyAlpha` ersetzt (N3). Keine Änderung an Click-/Long-Press-Hints/Content-Descriptions/`rebindChurn`/`breathStarts`.
- **Tests:** `ImeBlinkScopeTest` neu auf die neue Semantik (nur Innenkreis pulsiert 0,3↔1,0, Leiste/Icons/Timer/Transkript neutral, Pause pinnt Vordergrund-Scheibe Alpha 1, PROCESSING pulsiert Vordergrund mit 0,15↔0,5, Tint bleibt Vordergrund in IDLE/RECORDING/PAUSED/PROCESSING, Drawable ignoriert ihn); `PauseIndicatorDrawableTest` (`RecordingCanvas`-Zeichnung statt `@GraphicsMode(NATIVE)` — der zweite Sandbox-Modus würde den fork-weiten `CaptureThreadGuard` verlieren: Ring `#xxyyzz80`, Scheibe rot/Vordergrund mit Alpha, 24-dp-Intrinsic, Stroke 1,6, Tint-Ignoranz); `ImePauseButtonLayoutTest` (XML-Pin Id/ImageButton/72dp/Gewicht/scale/Ripple/Tint/src); `PulseColorPolicyTest`/`PulseAlphaPolicyTest` nachgezogen.
- **Doku/Mockup:** `CONVENTIONS.md` „The blink rule" (Scope #304), `decisions/ime-field.md`, `pitfalls/ime-field.md`, `ARCHITECTURE.md`, `README.md`-Puls-Zeile, `docs/design/ui/ime.html` (Zustand Diktat + Pausiert, Leiste neutral, Puls/Ring-CSS). Kein Version-Bump/kein Release/kein Screenshot-Lauf; `docs/FEATURES.md` bewusst erst beim Issue-Abschluss (Owner Workflow); #156 bekommt den Hinweis-Kommentar für den Capture-Lauf (F8).
- **Owner-Check (offen, `owner-verdict`):** hell + dunkel; Diktat ⇒ Leiste neutral, vorletzter Knopf roter pulsierender Innenkreis mit Ring; Pause ⇒ ruhige Vordergrund-Kreisscheibe, kein Rot; PROCESSING ⇒ Ring mit halb-opakem Vordergrund-Puls (nicht klickbar); IDLE-↺ im hellen Modus sichtbar; Klick/Long-Press unverändert.

## #216 — der IME-Boden ist der fensterbezogene Ignoring-Visibility-Nav-Inset (2026-12-16, umgesetzt; geschlossen auf Owner-Anweisung, Reporter-Retest ausstehend)

- **Was:** `ImeWindowInsets.paddings` nimmt eine vierte Quelle `ignoringVisibilityNav` (Default
  `Insets.NONE`), `ImeWindowInsets.apply` liest sie über
  `insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())`; pro Seite
  `base + max(navigationBars visible, ignoring-visibility nav, displayCutout)`. Keine
  Ressourcen-Untergrenze, keine OEM-Guards, kein SDK-Gate, weiter aus der XML-Basis neu gebaut,
  Insets un-consumed. `PolishedVoiceInputIME.applyImeWindowInsets` nutzt das erweiterte `apply`
  und schreibt die deduplizierte Zeile als
  `insets sdk=… nav=l/r/b ignoreNav=l/r/b cutout=l/r/b base=l/r/b applied=l/r/b`.
  Der neue Draw-Hook-Diagnosepfad `logInsetSources()` (aus `onInputViewDrawn()`, erster Draw
  jeder Show — NICHT `onStartInputView`, dort ist `rootWindowInsets` vor `mWindow.show()` null)
  schreibt `insetSources sdk=… nav=… ignoreNav=… tappable=… mandatoryGestures=… systemGestures=…
  cutout=… rootInsets=<null|nav=…,ignoreNav=…> navHeightRes=<portrait>/<landscape>
  metrics=<skipped|unavailable|nav=…,cutout=…> base=… applied=…`. `currentWindowMetrics`
  (`metrics=`) wird nur bedarfsweise gelesen (Listener nie gefeuert oder `applied.bottom <=
  base.bottom`); `rootWindowInsets` ist eine zusätzliche Quelle, kein zweiter Listener. Alles
  diagnose-only, `ImeLifecycleTrace` bleibt 200-zeilig/best-effort.
- **Emulator-Matrix `Medium_Phone_API_35` (2026-12-16, Release-APK dieses Commits, je Bein auch
  Kaltstart nach `am force-stop` mit neuem pid — `insetSources` aus dem Draw-Hook mit
  **nicht-null** `rootInsets`):**
  - **Porträt / 3-Taste:** `insets sdk=35 nav=0/0/126 ignoreNav=0/0/126 cutout=0/0/0
    base=32/32/21 applied=32/32/147`; `insetSources … tappable=0/0/126 mandatoryGestures=0/0/126
    systemGestures=0/0/126 rootInsets=nav=0/0/126,ignoreNav=0/0/126 navHeightRes=126/126
    metrics=skipped base=32/32/21 applied=32/32/147`; Screenshot: untere Knopfreihe vollständig
    über der 3-Tasten-Leiste.
  - **Porträt / Gesten:** `nav=0/0/63 ignoreNav=0/0/63 applied=32/32/84`; `insetSources …
    tappable=0/0/126 mandatoryGestures=0/0/126 systemGestures=78/78/126 navHeightRes=63/63
    applied=32/32/84`.
  - **Landscape / 3-Taste:** `nav=0/0/0 ignoreNav=0/0/0 cutout=0/0/0 applied=32/32/21`;
    `insetSources … navHeightRes=126/126 metrics=nav=0/126/0,cutout=136/0/0` (Bedarfsprobe griff,
    weil `applied.bottom <= base.bottom`; genau der displayweite Wert, der NICHT Padding-Input ist).
  - **Landscape / Gesten:** `nav=0/0/63 ignoreNav=0/0/63 applied=32/32/84`; `insetSources …
    navHeightRes=63/63 metrics=nav=0/0/63,cutout=136/0/0`.
  - **API-34-Leg (`Medium_Phone_API_34`):** keine `insets`-Zeile (Listener feuert nicht),
    `applied=32/32/21` = base; `insetSources sdk=34 … nav=0/0/0 ignoreNav=0/0/0
    rootInsets=nav=0/0/126,ignoreNav=0/0/126 metrics=nav=0/0/126,cutout=0/0/0 applied=32/32/21`.
  - **API-29-Leg (`Medium_Phone_API_29`):** keine `insets`-Zeile, `applied=32/32/21` = base;
    `insetSources sdk=29 … ignoreNav=0/0/0 rootInsets=nav=0/0/126,ignoreNav=0/0/126
    navHeightRes=126/126 metrics=unavailable applied=32/32/21` (Compat-Fallback unter API 30 ist
    kein fensterbezogener Nav-Wert, N12).
- **Tests:** `ImeWindowInsetsTest` 11 (neu: ignoring-only 126, 63+63→63, Landscape-Nuller→base,
  max-nicht-Summe Cutout/Nav/Ignoring, Idempotenz); `ImeInputViewInsetsTest` 18 (neu:
  `@Config(sdk = [34, 35])` Dispatch sichtbar 0 / ignoring 126 hebt `paddingBottom`, Wiederholung
  wächst nicht, Landscape-Nuller lassen base, Basis kehrt zurück; `@Config(sdk = [35])`
  Service-Verdrahtung `Robolectric.buildService` + `onCreateInputView` + `dispatchApplyWindowInsets`
  prüft Padding und `insets`/`insetSources`-Trace). Volle Suite erzwungen: **1569 Tests, 0 Fehler**
  (app 1190 mit 12 übersprungen, core 324, analyzer 55), `lintDebug` „No issues found.“,
  `assembleRelease` warnungsfrei, `check-ui-mockup.py` + `check_ui_mockup_test.py` exit 0. Kein
  Version-Bump (Owner-Politik).
- **Offen:** Reporter-Retest auf dem Galaxy S23 (`Cheeks2184`) mit dem CI-`build-<run>`-APK (Issue geschlossen auf Owner-Anweisung 2026-12-16; bei Befund wieder öffnen):
  `insets`/`insetSources`-Zeile aus `ime-lifecycle.log`, Screenshot mit 3-Tasten-Navigation,
  untere Reihe vollständig sichtbar und alle fünf Knöpfe tappbar; Issue bis dahin `owner-verdict`.

## #290 — Ziffernfelder werden abgegeben (2026-12-15, umgesetzt; Gerätecheck offen)

- **Was:** Neue reine Policy `FieldTypePolicy.acceptsDictation(inputType)` (Klasse über
  `inputType and TYPE_MASK_CLASS`; `NUMBER|PHONE|DATETIME` ⇒ `false`, `TYPE_NULL`/`0` und
  `TEXT` ⇒ `true`, keine Paket-Ausnahme). `PolishedVoiceInputIME` merkt `fieldAcceptsDictation`
  in `onStartInput`; ein Ziffernfeld postet `switchAwayFromDigitField()` über den
  Main-Looper (ein Wechsel pro Ziffernfeld; laufender Take → `pauseTake("number-field")`
  ohne `markTouched()`, Ziel über `currentDefaultImeId → resolveKeyKeyboardTarget →
  switchInputMethod`, kein Ziel ⇒ `numberField switch=none` still, kein
  `openKeyboardSettings()`). `AutoStartPolicy.entryAction` bekam
  `fieldAcceptsDictation: Boolean = true` und liefert bei `false` in jedem Zustand `NONE`;
  `onStartInputView` gibt es weiter und loggt `dictation=blocked|allowed`.
  `fieldReadable()` lautet `editorConnected() && fieldAcceptsDictation` (neue Naht
  `editorConnected()`) — Send auf einem Ziffernfeld hält (`heldDelivery held`, kein
  `requestHideSelf`), `attemptHeldDelivery` bekommt `KEEP`. `openKeyboardSettings`,
  `resolveKeyKeyboardTarget` und `currentDefaultImeId` sind `internal open` (Test-Naht).
- **Wirkung:** Bind auf Zahl/Telefon/Datum gibt das Feld automatisch an die Tipp-Tastatur ab
  (einbahnig, Abprallen beim manuellen Rückwechsel definiert); ohne Ziel bleibt Polished
  still stehen und startet nichts automatisch (↺ startet bewusst). `TYPE_NULL` diktiert
  unverändert. Eigene Zahlen-Settings-Felder geben mit ab (kein Paket-Ausnahme, Workbench
  Raw-Feld zeigt danach bis zum manuellen Rückwechsel die Fremd-Tastatur). Ein gehaltenes
  #207-Ergebnis überlebt einen erfolgreichen Wechsel nicht — der Teardown salvaged in die
  Zwischenablage (wie der X).
- **Tests:** `FieldTypePolicyTest` (4), `AutoStartPolicyTest` (+4), `ImeNumberFieldSwitchTest`
  (7: Ziel, kein Ziel, laufender Take, echte Reihenfolge, Textfeld, `TYPE_NULL`, Doppel-Bind),
  `ImeNumberFieldDeliveryTest` (5: Hold, Salvage am Textfeld, `TYPE_NULL`-Kontrast, Hold ohne
  Ziel, Teardown-Salvage mit Ziel). Gezielte Klassen und volle Suite mit `--rerun-tasks`
  erzwungen grün.
- **Doku:** `decisions/ime-field.md` (Eintrag + Präzisierungs-Notizen an #277/#174 +
  „Also stored elsewhere"), `decisions/session-lifecycle.md` (#192-Ausnahme + Verweis),
  `pitfalls/session-lifecycle.md` (Regel (e)), `pitfalls/ime-field.md` (Reentranz +
  Teardown), `ARCHITECTURE.md`, `CONVENTIONS.md`, `DECISIONS.md`, `DOMAIN.md`,
  `FEATURES.md`, `README.md`, `docs/help.html`, `STATE.md`, `HANDOFF.md`, Indexe.
- **Offen:** Owner-Gerätecheck — (1) Telefonnummernfeld ⇒ Polished weg, Text-Tastatur da,
  keine Aufnahme/Meldung; (2) Rückweg über ein Textfeld mit manuellem Rückwechsel ⇒ Diktat
  startet; (3) Abprallen im Ziffernfeld; (4) Datum/Uhrzeit; (5) eigene Settings-Zahlenfelder
  inkl. Workbench-Folge; (6) normale Textfelder unverändert; (7) `TYPE_NULL` unverändert
  (inkl. Fokus auf ein Ziffernfeld bei geschlossener Tastatur — ungeprüft); (8) kein Ziel ⇒
  still, per ↺ gestarteter Take wird beim Send gehalten, nicht eingefügt; (9) laufender
  Take pausiert und setzt nach Rückwechsel auf ein Textfeld derselben App automatisch fort.

## #287 — der Short-Tap im eigenen Workbench-Raw-Feld tut nichts (2026-12-13, umgesetzt; Gerätecheck offen)

- **Was:** Der Klick-Handler von `ime_workbench_button` schließt kurz, wenn
  `isOwnWorkbenchField()` wahr ist (eigene `packageName` **und**
  `fieldId == R.id.workbench_raw`, gelesen über `currentFieldId()`): nur eine
  `ime-lifecycle.log`-Zeile (`workbench-tap own-field state=…`), sonst nichts.
  `EXTRA_RESUME_NOW` ist aus `WorkbenchActivity` gelöscht (Konstante, Feld
  `handoverResumeNow`, Read + `removeExtra` in `readHandoverIntent`, der
  Resume-Zweig in `continueTakeIfPending`, beide KDocs); der N1-Kommentar im
  `StateChanged(RECORDING)`-Zweig des IME benennt den Grund für
  `scheduleMicGuard()` neu (Sicherheitsnetz für jeden RECORDING-Übergang ohne
  `startIfPermitted()`/`runAutoStart(RESUME)` — heute der ▶-Knopf).
- **Wirkung:** Im eigenen Raw-Feld ist der Tap ein echter No-op — keine Pause,
  kein Segment-Schnitt, kein `newEntry()`, kein Resume, kein Intent, keine
  Rückmeldung. Jedes andere Feld (Fremd-App **und** die Settings-Textfelder der
  eigenen App) fährt den #282-Hand-over unverändert; ein Feld mit
  `fieldId == 0` ebenfalls (nie verschlucken). Long-Press (#286), PROCESSING
  `disabled` und `AutoStartPolicy`/`ImeStartDecision`/`LlmTargetPolicy` bleiben
  byte-gleich.
- **Tests:** `ImeWorkbenchHandoverTest` 11 (7 → 11: der „eigenes Feld" -Fall
  ersetzt durch drei No-op-Fälle RECORDING/IDLE/PAUSED, dazu zwei Kontrastfälle
  `stt_token` und `fieldId == 0`), `WorkbenchHandoverTest` 8 (der
  Selbst-Resume-Fall ersetzt durch „der Hand-over lässt den Take PAUSED und er
  endet als ein Eintrag"). Beide Klassen mit `--rerun-tasks` erzwungen.
- **Doku:** `decisions/ime-field.md` (#287-Eintrag + Superseded-Notiz am
  #282-Bullet), `CONVENTIONS.md` (Knopf-Zeile), `ARCHITECTURE.md`
  (`PolishedVoiceInputIME`-Zeile), `FEATURES.md`, `README.md`,
  `docs/help.html`, `DECISIONS.md`, `STATE.md`, `HANDOFF.md`.
- **Offen:** Owner-Gerätecheck — (1) im Raw-Feld diktieren, Knopf tippen ⇒
  nichts, Timer läuft; (2) IDLE im Raw-Feld ⇒ nichts; (3) ⏸, dann Knopf ⇒
  nichts, ▶ setzt fort; (4) Fremd-App ⇒ Workbench öffnet, Take läuft dort
  weiter, ein Eintrag; (5) Settings-Feld ⇒ Hand-over wie bisher;
  (6) Long-Press ⇒ nur der Hint.

## #286 — der Long-Press des Workbench-Knopfs zeigt den Hint, nicht die Hilfe (2026-12-13, umgesetzt; Gerätecheck offen)

- **Was:** `ImeHintPolicy.hintFor` bekam den fünften Zweig
  `ime_workbench_button -> ime_workbench_hint`; der Knopf steht jetzt in der
  `attachPressHint`-Liste des IME wie die vier unteren. Der
  `setOnLongClickListener`-Block (HelpActivity-Start + `pauseTake("gear-help")`)
  ist gelöscht, der `HelpActivity`-Import mit ihm. Neuer String
  `ime_workbench_hint` = „Workbench — open your dictations" (Familie
  `ime_*_hint`, kein `%`); `ime_workbench_desc` bleibt die
  contentDescription. Layout-Kommentar nachgezogen, keine Attributänderung.
- **Wirkung:** Long-Press zeigt den #88-Overlay-Toast am oberen Rand und
  konsumiert; der `OnTouchListener` blendet ihn beim Abheben aus, der
  Einzel-Tap öffnet weiter die Workbench. Kein Pausieren, keine
  Zustandsänderung — ein laufender Take läuft durch. Hilfe ist nur noch über
  Settings → About erreichbar (`HelpActivity` unverändert, `exported="false"`).
- **Tests:** `ImeHintPolicyTest` 4/4 (Mapping + Wortlaut-Pin für den fünften
  Hint, der `isNull()`-Pin des #107-Vertrags ist ersetzt), `ImeWorkbenchHandoverTest`
  7/7 (der alte Help-Fall ist ersetzt durch „zeigt den Toast, startet nichts"
  plus „Long-Press während eines Takes pausiert nicht": `state == RECORDING`,
  `started` leer, keine `cause=`-Zeile). Beide Klassen mit `--rerun-tasks`
  erzwungen.
- **Doku:** `CONVENTIONS.md` (Zeile „IME top-row button"), `DOMAIN.md`
  („In-app help"), `decisions/ime-field.md` (#286-Eintrag),
  `decisions/foundations.md` (Superseded-Notiz am #107-Eintrag),
  `README.md`, `docs/help.html` (Satz + Demo-Knopf jetzt Workbench),
  `docs/FEATURES.md`, `docs/design/ime-workbench-icon/README.md`.
- **Offen:** Owner-Gerätecheck (Long-Press ohne Take ⇒ nur Toast; während
  einer Aufnahme ⇒ Timer läuft weiter, kein „Paused", kein Help; Settings →
  About → Help öffnet die Hilfe).

## #283 — Icon-Runde 2: neun Werkstatt-Varianten, der Owner wählt C (Ablage) (2026-12-12, umgesetzt, C aktiv)

- **Was:** neun neue Varianten in drei Familien, je drei **Konstruktionen**
  (nicht drei Strichstärken): **F** gekreuzte Werkzeuge (`f1` Hammer +
  Schraubenschlüssel 90°, `f2` Schraubenschlüssel + Zange 55°, `f3` Kontur
  1,6), **G** Schraubstock (`g1` offen von vorn, `g2` geschlossen, `g3`
  seitlich), **H** Werkbank von der Seite (`h1` breit mit Querstrebe, `h2`
  schmal mit liegendem Hammer, `h3` mit zwei Schubladenfronten). Je
  `variant-*.svg` (Quelle, eigenständig im Browser) und
  `ic_workbench-variant-*.xml` (Drawable) unter
  `docs/design/ime-workbench-icon/`.
- **Galerie:** `preview.html` nach Familien gruppiert (Runde 1 A–E, Runde 2
  F/G/H), `comparison-f/-g/-h.png` bei 24 dp und 36 dp, hell und dunkel, mit
  Verwechslungsreihe. Der CSS-Fehler der Runde 1 (Android-`#AARRGGBB`-Literal
  wird im Browser als *transparent* gelesen) ist behoben; das alte
  `comparison.png` bleibt unverändert.
- **Wahl:** Kriterium 4 hatte A gewählt — die Workbench *ist* der MRU-Stapel
  der Diktatseiten; Werkzeuge und Möbel sagen „Werkstatt", nicht „deine
  Diktate". **Der Owner hat nach der Galerie C (Ablage) vorgezogen
  (2026-12-12)** — „Ablage der Diktate" statt „Stapel" — und
  `app/src/main/res/drawable/ic_workbench.xml` getauscht (Pfad identisch zu
  `ic_workbench-variant-c.xml`, `android:tint` ergänzt; `assembleRelease` und
  `:app:testDebugUnitTest --rerun-tasks` 1147/0). Stärkste Neulinge bleiben
  `f1` und `h1`; bei 24 dp lesbar aus Runde 2: `f1`, `f3`, `h1`, `h3`,
  während `f2` und die ganze G-Familie ihre Details verlieren (`g2` wird ohne
  sichtbare Naht zum Block).
- **Checks:** 18 neue Dateien wohlgeformt, 24/24 viewport, genau **ein**
  `<path>` je Drawable, eine Füllfarbe, kein `<rect>`/`<ellipse>`, kein Feature
  unter 1,5 Einheiten nach Fit-Skalierung; Tausch-Probe 4× `assembleRelease`
  grün; `:app:testDebugUnitTest --rerun-tasks` 1147/0 (7 skipped). Kein
  Produktcode angefasst. Render-Werkzeug: `cairosvg` nach `/tmp` installiert
  (kein `rsvg-convert`, kein `inkscape`, kein `xmllint` auf claw; `pip --user`
  scheitert an PEP 668).
- **Offen:** die Owner-Sicht der Galerie. Der Tausch bleibt eine `cp`-Zeile
  (README, Abschnitt „Switching a variant").

## #282 — Workbench-Knopf statt Zahnrad; der Take wandert mit (2026-12-12, umgesetzt; Geräte-Verdikt 2026-12-13 — 10/11 grün, geschlossen; Long-Press-Änderung folgt als #286)

- **Was:** `ime_settings_button` → `ime_workbench_button` (Layout
  `ime_voice_input.xml`, 36 dp, `ic_workbench`, `ime_workbench_desc`); der
  Klick pausiert bei RECORDING (`workbench-handover`) und startet
  `WorkbenchActivity` mit `EXTRA_CONTINUE_TAKE` (bei IDLE ohne Extra, ruhend).
  `VoiceSessionController.retargetPause(pkg)` (nur PAUSED, meta-only, no-op im
  eigenen Paket) + `WorkbenchActivity.continueTakeIfPending()` (Extra zuerst
  konsumieren, dann Zustand: PAUSED/RECORDING ⇒ retarget + `newEntry()` +
  optional Direkt-Resume; IDLE/PROCESSING ⇒ ruhend). `singleTop` +
  `onNewIntent` (`setIntent`), `scheduleMicGuard()` zusätzlich im
  `StateChanged(RECORDING)`-Zweig (N1). Kein `markTouched()` (Z11).
- **Gelöscht/verschoben:** `switchInputMethod`/`SettingsActivity` aus dem
  Knopfpfad (Settings nur Workbench-Kopf), `ic_settings` bleibt als Datei
  (unreferenziert im IME), `ime_settings_desc` entfernt.
- **Icons:** `docs/design/ime-workbench-icon/` — fünf Varianten (SVG +
  VectorDrawable), zuerst A gewählt und am 2026-12-12 durch C ersetzt, README mit Kriterien und `cp`-Tausch; aktives
  `res/drawable/ic_workbench.xml` (24 dp, eine Füllfarbe, Tint am Nutzungsort).
- **Tests:** `ImeWorkbenchHandoverTest` (6), `WorkbenchHandoverTest` (8),
  `VoiceSessionControllerTest` +2, Id-Umstellungen in `ImeBlinkScopeTest` /
  `ImeHintPolicyTest`; gezielte Klassen erzwungen grün, voller Lauf gemessen am
  erzwungenen Lauf vom 2026-12-12: 1526 Tests, 0 Fehler (app 1147, davon 7
  übersprungen; core 324; analyzer 55), Lint „No issues found", Release
  warnungsfrei, Tausch-Probe (V12) grün.
- **Offen:** Owner-Gerätecheck (Checkliste im Plan: ruhender Einstieg, Take
  mit ~4 s im Fremdfeld, Send ⇒ ein Eintrag, pausierter Take, der Tap im
  eigenen Raw-Feld — seit #287 tut er dort nichts —, Long-Press-Hilfe, Icon im
  dunklen Balken). Checkpoint 6 (< 7 s) erst
  nach #281 verbindlich. `state/session-lifecycle.md` unberührt.

## #277 — Send schließt die Tastatur; der #177-Park ist gelöscht (2026-12-12, `44390ec` — GESCHLOSSEN, Owner-Verdikt am Gerät: „es funktioniert eigentlich alles sehr sehr gut")

- **Was:** `handleCompletedSuccess` hidet nach einem sauberen Insert per
  `requestHideSelf(0)` — kein `switchInputMethod`, kein `windowHide` —, wenn
  `inserted && messages.isEmpty()`. Ein gehaltenes Ergebnis (#207) und jeder
  Rescue (#186) behalten die Tastatur, weil ihre Meldung im
  der frühere IME-Toast-Host im IME-Fenster lebt und mit ihm stirbt (abgelöst durch #333). Neue Trace-Zeile:
  `postSend hide chars=… partial=…` bzw. `postSend keep inserted=… messages=…`.
- **Gelöscht:** `service/PostSendParkingPolicy` + `PostSendParkingPolicyTest`,
  das IME-Flag `postSendParked`, der Auto-Start-Gate in `requestAutoStart`, die
  `FIELD_CHANGED`/`DISMISSED`-Aufhebung, `applyParkingEvent` und der
  `RebindChurn.UiSignature`-Eintrag (die Signatur hat wieder zwei Felder:
  `state` + `llmForcedOff`).
- **Gerätebefund (2026-12-12, OnePlus 7T, `owner-verdict`):** alle Checkpoints
  gut — Send versteckt die Tastatur sofort, der Wiedereintritt nimmt frisch auf
  bzw. setzt fort, und im **Flugmodus** bleibt das IME zu und **kein Text geht
  verloren**, auch ohne die Rescue-in-Workbench-Checkbox. Neue Beobachtung: die
  FGS-Meldung „Processing voice input…" überlebt den Send — als #280 aufgelöst.
- **F5:** entscheidet `onStartInputView` `NONE`, weil die Mikrofon-Berechtigung
  fehlt (`IDLE` + `!hasMicPermission()`), zeigt die IME genau eine Meldung
  (`R.string.ime_mic_blocked`) — dieselbe Zeile wie der Mikrofon-Abbruch. Sie
  sitzt NACH dem Outcome-Switch, damit ein Rotations-FREEZE sie nicht
  wiederholt; `NONE` aus anderem Grund (RECORDING/PROCESSING) bleibt still.
  Keine neue String-Ressource, kein Layout-Eingriff.
- **Tests:** `ImeCompletedHandoverTest` 8→12 (Hide-Pins inkl. Redelivered,
  F6-Resume hinter dem Send-Hide, F6-Gegenprobe fremde App, F5-Meldung +
  Gegenprobe mit Berechtigung, Rescue-Keep), `ImeHeldDeliveryTest` 7 (der Hold
  hidet nie, der lesbare Send hidet), `ImePauseEntryTest` 17 (Rebind ohne
  Dismissal nimmt auf), `ImeNoTakeBarTest` 3, `RebindChurnTest` 11. Suite grün,
  Lint sauber, Release warnungsfrei.
- **Owner-Check (offen, neun Punkte im Issue):** Send ⇒ Tastatur weg; Feld-Tap
  ⇒ nimmt sofort auf; pausierter Take derselben App ⇒ `RESUME`; fremde App ⇒
  frische Aufnahme; offline/Rescue ⇒ Tastatur bleibt + eine Meldung;
  Workbench-Raw-Feld ruhig; Drehen nach dem Send fügt genau einmal ein;
  akzeptierter Re-Show (`postSend hide …` + `action=FRESH_START|RESUME` im
  `ime-lifecycle.log`); Mikrofon verweigert ⇒ leere Leiste + Meldung.

## #232 — IME-Redesign: die Vorschau ganz oben (wachsen + scrollen), nur die Aktionsleiste blinkt, Farbverlauf statt Alpha (2026-12-01, `d9b10e7` — #232 geschlossen; der Blink-/Palette-Vertrag ist seither mehrfach weitergebaut, siehe #238 und #270)

**Scope abgelöst 2026-12-19 durch #304:** seit #304 pulsiert nur der Innenkreis des Pause-Knopfs (statischer Ring); die Leiste bleibt durchgehend neutral.

- **Was:** drei Einheiten in einem Commit. **(a) Layout:** die Mitschrift sitzt GANZ OBEN (über `ime_row_top`, die über `ime_row_buttons` bleibt; die frühere Toast-Leiste #222 ist abgelöst durch #333). **(b) Wachsen + scrollen:** der TextView (keine `maxLines` mehr) liegt in `service/MaxHeightScrollView` — die Plattform-`ScrollView` hat kein `setMaxHeight` (das gehört `ProgressBar`); Cap = halb des restlichen Platzes (`ImeTranscriptHeightPolicy`, rein; fixe Zeilen on demand gemessen — kein Layout-Rennen bei First-Show/Restore/Rotation); `fadeScrollbars=false` + permanenter Daumen (`ime_scrollbar_thumb`); Auto-Scroll zum neuesten Ende über einen Layout-Change-Listener (Parameter 5 = das NEUE Bottom — ein `post` liest veraltete Höhen, `scrollTo` clampt). **(c) Blink:** nur die Aktionsleiste blinkt; Config-Leiste + Mitschrift statisch rot im RECORDING, PAUSED pinnt alles neutral; das Nacht-„Rosa" `#FF8A80` gelöscht, Palette `#D50000` hell / `#FF1744` nacht. **Der Blink ist SEIT DEM OWNER-EINSPRUCH (2026-12-01, `8835a6f`) wieder ein Alpha-Puls (0,3↔1,0, sine #87) — die Farbe bleibt statisch; der #232-Farbwellen-Exkurs (`PulseColorPolicy.blink`/`PulseLevelPolicy`) ist revoked, die Regel steht in CONVENTIONS.md („The blink rule").**
- **Tests:** Suite forced grün (`test lintDebug --rerun-tasks`), Lint 0, Release-Compile warnungsfrei. Neu: `ImeBlinkScopeTest` (3 — jetzt Alpha-Semantik), `MaxHeightScrollViewTest` (3, synthetische Kinder — Robolectric misst JEDEN Text gleich hoch, siehe `pitfalls/testing.md`), `ImeTranscriptHeightPolicyTest` (3), +4 `ImeTranscriptTest` (Reihenfolge, Cap-Arithmetik via `maxHeightPx`, Ende-Scroll via `setMinHeight`, Flush-Leerung), `PulseColorPolicyTest` (statische Schaltentscheidung), `PulseAlphaPolicyTest` (target + sine, wiederhergestellt).
- **Owner-Check (offen, Checkliste im Issue #232):** Reihenfolge; Wachstum bis ~halber Platz; dann Scrollen; Config-Leiste statisch rot, nur die 5 Buttons blinken; am Blink-Tiefpunkt sattes Rot; Pause → völlig rotfrei; Feld bis Send leer; Power-Taste im Diktat → 30 s → Timer weitergelaufen (Mikrofon-FGS trägt das Diktat über Standby — kein Code, bewusst).
- **Release:** auf dem A03 (`R7SRB06XF5K`) installiert („Installed on 1 device."); **2026-12-01: die ersten zwei Owner-Befunde umgesetzt (`977f5b0`), Release auf ALLEN DREI Geräten in-place installiert** (OnePlus + Pixel + A03). Befunde: (1) die Mitschrift trägt die NEUTRALE Lesefarbe in JEDREM Zustand — „ruhig" heißt lesefarben, nicht leserot; nur die Config-Leiste trägt das statische Rot (`applyAlpha` setzt `transcriptView` auf `base`, Pin in `ImeBlinkScopeTest` gedreht). (2) der Mistkübel entleert die Mitschrift SOFORT — im Flush-Handler nach dem #228-Repaint explizit `transcriptView?.text = ""` (Nutzeraktion schlägt die Render-Drossel); State bleibt RECORDING, die Vorschau bleibt sichtbar und leer, der nächste Display-Tick der FRISCHEN Session füllt neu (Stale-Ticks unmöglich — der Worker wird in `flush()` gestoppt+gejoint). Pin: `the trash empties the transcript immediately - a fresh take starts blank` in `ImeTranscriptTest`; Suite erzwungen grün, Lint 0.

## #231 (Welle 3) — der kontrollierte Rückbau: die Composing-Maschinerie ist entfernt (2026-11-29, `320694f` — CLOSED, Owner-Gerätecheck pending)

- **Was:** Epic #227 („IME-Vertrag C — nur Send committet"), Welle 3 — die reine Lösch-Welle. Gelöscht samt Tests: `service/LivePreview.kt` komplett (`LivePreview`, `LivePreviewReconcile`, `LivePreviewTerminal`, `StreamOutcome`), `reconcileLivePreviewAtBind` / `attemptRecomposeAtBind` / `abandonLivePreview` samt Selection-Restore, der Display-Tick-Composing-Pfad, die Terminal-Klassifikation (die drei Preview-Toasts `ime_raw_kept`/`ime_polished_copied`/`ime_stream_incomplete` samt Strings sind weg), `logStreamAppend` (+ `InsertionReason.STREAM`), die `insertion.json`-Preview-Felder (`logInsertion` bleibt), `Event.Completed.streamed/streamOutcome`, `VoiceSessionController.livePreview`, `selectionSnapshot`/`selectionCaptured` und der inert gewordene `imeLivePreview`-Settings-Wrapper (kein Leser mehr; der Pref-Key alter Instanzen bleibt inert, #175).
- **Der eine Lieferweg:** Send → Feld lesbar ⇒ `insertResultText` (`commitWithSpacing`), Feld unlesbar ⇒ Held Delivery (#207) — der Lesbarkeits-Check des alten `UNREADABLE`-Zweigs ist jetzt der einzige Terminal-Pfad und deckt jeden Send. Die drei `handleCompletedSuccess`-Suiten pinnen jetzt die lesbare Welt (`fieldReadable() = true`), `ImeHeldDeliveryTest` die unlesbare.
- **Die Mitschrift überlebt:** `Event.DisplayChanged` füttert die Leiste unverändert über das eigenständige `transcriptEnabled`-Gate (#230); `ImeTranscriptTest` pinnt `composingWrites == 0` über den `EditorPort`-Seam (der laut Spec-Bleiben-Liste unangetasst bleibt — `setComposingText` hat keinen Produktions-Aufrufer mehr, die zwei Grep-Treffer in `EditorPort.kt` sind KDoc + der ungerufene Adapter).
- **Tests:** Suite forced grün (1160 Tests, `--rerun-tasks`, 0 Failures), `lintDebug` 0; `grep livePreview` in `src/main` → NO MATCHES. `ImeHeldDeliveryTest`'s brittler 3-Toast-Count (Reshow-Chain-Timing-Artefakt der alten Maschinerie, HEAD-probiert nichtmal deterministisch) wurde auf die Substanz reduziert (Clipboard + neuester Toast-Text).
- **Owner-Check (offen):** Release `320694f` bei nächstem USB-Besuch installieren (kein Gerät war angeschlossen). Diktat in Markor → Feld bleibt LEER, nur die Leiste wächst; Send → sofort final im Feld; ⌫/Mistkübel löschen sofort.

## #230 (Welle 2a) — Send ist der einzige Commit: `ime_live_preview` Default OFF, Mitschrift am eigenen Gate (2026-11-29, `ca635d9` — GESCHLOSSEN 2026-12-12 im Sammel-Verdikt)

- **Verhalten:** eine frische Installation schreibt NIE in das Zielfeld — die Composing-Region (#205) bleibt zu, Send commitet GENAU den polierten Text einmalig über den heutigen Fallback-Pfad (`before == null` → `commitWithSpacing` → `InsertionSpacingPolicy` → `commitText`). Die #229-Mitschrift wächst unverändert in der Leiste: der neue Controller-Flag `transcriptEnabled` (`!shared && imeTranscript`, einmal pro Session am `beginRecording`-Seam) trägt ihr Gate, entkoppelt von `livePreview.enabled`. Der Advanced-Checkbox-Eintrag für die Feld-Vorschau ist GELÖSCHT; der Pref-Key `ime_live_preview` bleibt inert (#175). Die #205-Clear-/Reconcile-Maschinerie blieb im Code (inaktiv) und wurde in Welle 3 (#231, `320694f`) gelöscht.
- **Tests:** `SettingsStoreTest` (Default-OFF-Pin), `ImeTranscriptTest` +`the transcript survives the live-preview default off` (`composingWrites == 0`, Mitschrift sichtbar), `VoiceSessionControllerSecondaryTest` +`the IME's own session opens the transcript gate with the preview off`; die #205-Kill-Switch-Suite bleibt unverändert grün. Suite forced grün, `lintDebug` 0.
- **Owner-Check (offen):** Diktat in Markor → Feld bleibt leer → Send → GENAU der polierte Text liegt einmalig im Feld.
- **Follow-up:** der Transkript-Kill-Switch greift erst zur nächsten Session (Read-once); restored Takes zeigen keine Mitschrift (#229-Kopplung) — Welle 3 (#231) hat beide Verhalten unverändert gelassen (Read-once spiegelt das #205-D1-Muster; die restored-Take-Lücke ist dokumentiert).

Moved out of `STATE.md` in #206; sections are verbatim, newest first. The current status line, focus and pending items stay in `STATE.md`.

## #229 — Welle 1: die Mitschrift in der Tastaturleiste (2026-11-29, `57a8484` — GESCHLOSSEN 2026-12-12 im Sammel-Verdikt)

- **Was:** Epic #227 („IME-Vertrag C — nur Send committet"), Welle 1. Die
  **Mitschrift** ist der wachsende Diktattext in der Tastaturleiste — sie
  **reflektiert** das Take, sie liefert es nicht: sie kommt mit der Aufnahme,
  geht mit der Tastatur, und hinterlässt nichts im Zielfeld. Nur Send committet.
  Welle 1 fügt die Leiste NUR HINZU: die Composing-Preview (#205) bleibt
  bestehen, ihr Rückbau ist Welle 2a/W3, und das `imeLivePreview`-Default wird
  hier nicht geändert.
- **Layout:** neuer TextView `dictation_transcript` in `ime_voice_input.xml`,
  zwischen `ime_row_top` und `ime_row_buttons` (kein zweites Overlay — die
  Leiste wird höher, solange ein Take existert, und kollabiert bei IDLE).
  Default `GONE`, `maxLines=3` + `ellipsize=start` (konservative Grundhöhe;
  Feinjustierung Höhe/Scroll später am Gerät mit dem Owner). Textfarbe
  `@color/recording_text_primary` wie alle Geschwister in diesem Layout — die
  `@color/text_*`-Selektoren sind als Layout-Referenz nicht rule-3-konform
  (`text_primary` ist ein `res/color/`-Selektor ohne `<color>`-Eintrag in den
  Paletten, XmlColorPolicyTest Regel 3 würde rot); keine rohen Farbliterale.
  Die `ImeWindowInsets`-Padding-Logik (#157/#216) wirkt weiter nur auf `ime_root`.
- **Datenquelle:** der bestehende `Event.DisplayChanged(text, markers)`-Tick.
  Der IME-Handler (`handleDisplayChanged`) schreibt das Event-Text VOR den
  Stream-Guards in den Mitschrift-View (`updateTranscript`) — die Mitschrift
  überlebt deshalb auch einen `stream.aborted` (sie reflektiert das Take, nicht
  das Feld). `<pending>`-Marker bleiben sichtbar (display-only).
- **Render-Drossel:** Content-Updates laufen an der #118-Drossel VORBEI (wie
  `recTick`) — direkter `setText` pro Tick, NICHT in der churn-getakteten
  `applyUiState`. Nur die GONE/VISIBLE-Sichtbarkeit hängt an `applyUiState`
  (reine Funktion von State + Gate + Kill-Switch, vom #118-Signatur-Schema
  gedeckt). `updateTranscript` wacht zusätzlich über den echten
  Controller-State: nur RECORDING/PAUSED schreibt — ein nachdrängender
  PROCESSING-Drain-Tick kann die versteckte View nicht wieder füllen. Das
  Verstecken LÖSCHT den Text — ein frisches Take zeigt nie den Text des alten.
- **Sichtbarkeitsmatrix:** RECORDING VISIBLE, PAUSED VISIBLE, IDLE GONE,
  PROCESSING GONE (gepinnt in `ImeTranscriptTest`).
- **Gate (IME-eigene Sessions):** in Welle 1 hängt das Gate am Sessionstart-Flag
  `livePreview.begin(!shared && imeLivePreview)` (`livePreview.enabled`) —
  ein tastaturloser `startShared()`-Caller (RecognitionService, #82) bekommt
  keine Mitschrift. Bekannte Welle-1-Kopplung (bewusst, vom Spec so
  verlangt — „sauberhalten", bis Welle 3 das eigenständige
  `transcriptEnabled`-Flag baut): solange die Feld-Vorschau am Sessionstart
  AUS war (`imeLivePreview` OFF), gibt es auch keine Mitschrift; und ein
  RESTORED Take (Prozess-Tod → `restore()` → `resume()`) hat nie ein `begin`
  gesehen — keine Mitschrift für die restaurierte Restaufnahme.
- **Kill-Switch:** `SettingsStore.imeTranscript` (Key `ime_transcript`, Default
  AN), gelesen pro Tick/Repaint; Settings-Eintrag in Advanced (Checkbox + Hint)
  über den `SettingsDraft`/`SettingsValidation`-Mechanismus, analog dem
  `ime_live_preview`-Eintrag. OFF → Mitschrift GONE, nur Timer. Keine Migration
  des alten `ime_live_preview`-Keys (inert, Präzedenz #175).
- **Puls:** `applyAlpha` zieht die Mitschrift in die Schriftfarben-Familie des
  Balkens (`transcriptView?.setTextColor(color)`) — device-tunable.
- **Tests:** neuer `ImeTranscriptTest.kt` (7 Robolectric-Tests: Routing mit
  Zähl-Fake-Editor — Text steht im View, KEIN zusätzlicher
  `setComposingText`-Aufruf aus diesem Pfad; Sichtbarkeitsmatrix mit ECHTEN
  Controller-States über den Restore-Snapshot-Seam, denn `applyUiState` liest
  `controller.state` — ein synthetisches `StateChanged` kann sie nicht
  zeichnen; Kill-Switch OFF; Shared-Gate; Marker sichtbar; Clear beim Hide) +
  2 `SettingsStoreTest` (Default AN, Round-Trip). Suite 1216 grün
  (`--rerun-tasks`), `lintDebug` 0. Release `57a8484` installiert auf dem
  Pixel 10a (`68251JEA307489`); OnePlus (`f6de166c`) und A03
  (`R7SRB06XF5K`) nicht angeschlossen — Reinstall beim nächsten USB-Besuch.
- **Owner-Check (steht im Issue #229):** in Markor diktieren → Feld bleibt
  LEER, die Mitschrift wächst in der Leiste; eine Lücke bleibt sichtbar,
  während ein Fragment krankt; Kill-Switch OFF → nur Timer; Rotation →
  Mitschrift bleibt stehen.

## #228 — der Mistkübel zeigt sofort 0:00 (2026-11-29, `52aba27` — GESCHLOSSEN 2026-12-12 im Sammel-Verdikt)

- **Befund:** nach dem Flush (Mistkübel) zeigte der Timer die weggeworfene Dauer
  weiter an — im PAUSED zusätzlich eingefroren, weil dort kein Tick läuft.
- **Ursache:** `controller.flush()` erhält die Semantik (RECORDING bleibt
  RECORDING, PAUSED bleibt PAUSED), das emittierte `StateChanged` trägt daher
  eine UNVERÄNDERTE Ui-Signatur und fiel unter die #118-Render-Drossel — kein
  Repaint, der Timer zeigte die alte Dauer.
- **Fix (`52aba27`):** im Flush-Handler (`PolishedVoiceInputIME.kt` ~390–413)
  nach `controller.flush()` die Ui-Signatur invalidieren
  (`invalidateUiRender()` + `applyUiState()`) — eine bewusste Nutzeraktion
  schlägt die Render-Drossel, dasselbe Prinzip wie Pause/Resume (#218). Beide
  Zustände lesen sofort 0:00. Die Flush-Semantik ist unverändert: Flush startet
  nichts, wechselt nichts — der State bleibt.
- **Tests:** neuer `ImeFlushTimerTest.kt` (2 Robolectric-Tests am
  `ImePauseEntryTest`-Seam).
- **Owner-Check (steht im Issue #228):** geparktes Take bei 1:23 → Mistkübel →
  sofort 0:00; Resume zählt ab 0; laufendes Diktat → Mistkübel → läuft ab
  0:00 weiter.

## #219/#222 — Owned Toast-Strip im IME-Fenster (2026-11-28, `7bcbcca` + `9bb3cb9`) — abgelöst durch #333

- **Der Strip ist GEDOCKT (abgelöst durch #333):** `ToastStrip` ist das erste Kind von `ime_root` — das
  IME-Fenster macht das Anchoring, KEINE Screen-Math im IME (sonst driftet der Strip
  mit Tastaturhöhe/Insets/Orientation). Er ist `GONE`, wenn idle — das Layout bleibt
  byte-identisch zu pre-#222, solange kein Toast läuft.
- **`Toasts`-Registry keyed by Calling-Context:** `show`/`short` rendern über den Host
  des Kontexts (IME-Strip oder Workbench-Overlay), sonst Plattform-Fallback
  byte-identisch (die Settings-Screens sind unverändert). Die Ein-Toast-Alive-Invariante
  überspannt Strip und Plattform — `cancelMessage` cancelt auch den Strip.
- **Attach-Fenster (review-fix `9bb3cb9`): der Host ist registriert GENAU solange die
  Input-View sichtbar ist** — attach in `onCreateInputView` + je `onStartInputView`,
  detach in `onFinishInputView` und (zuerst) in `onDestroy`; ein Toast ohne sichtbare
  Input-View geht an den Plattform-Fallback (der #207-Held-Delivery-Toast kam sonst im
  unsichtbaren Strip abhanden). Eine neu erzeugte Input-View orphaned den alten
  Strip-Baum — der alte Host wird zuerst detached.
- **Farben:** Strip `#E6212121`/`#F0F0F3` in BEIDEN Paletten (Platform-Toast-Look,
  dunkle Pille + heller Text in Hell und Nacht; XmlColorPolicy-Regel), Kontrast ≥ 9:1.
- **Owner-Check (Teil von #219/#222):** Toasts erscheinen über der unteren
  Bildschirmhälfte (~60 %), über der Tastatur und in der Workbench, nicht am unteren
  Rand; ohne sichtbare Tastatur (z. B. Toast nach dem Feldwechsel) kommt der
  Plattform-Toast am gewohnten Ort.

## #213 — Recording-Rot KORRIGIERT: rote SCHRIFT nur im Diktat, Hintergrund nie (2026-11-26, `63e2a52` — #213 geschlossen, Owner-Verdikt lag vor; **der Alpha-Puls der Farbe ist seit #232 ein Farbverlauf zwischen deckenden Rots — die Palette oben ist ersetzt**)

- **Owner-Befund zur ersten Welle:** der statisch rote `recording_overlay`
  auf dem Layout-Root blieb in JEDDEM Zustand an — auch pausiert („sehr
  unerwünschtes Artefakt"), und zusammen mit dem Reihen-Puls las er sich
  wie ein pulsierender roter Hintergrund. Missverständnis im Plan-Gespräch:
  das Rot gehört zur SCHRIFT, nie zum Hintergrund; „der Hintergrund wird in
  Ruhe gelassen".
- **Fix (`63e2a52`):** `recording_overlay`/`recording_text_primary`/
  `recording_icon_tint`/`recording_divider` sind auf die Neutralwerte vor
  dem Rot-Versuch zurückgesetzt (weißer Balken in Hell, schwarzer in Nacht).
  Die SCHRIFT ist während des GESAMTEN Diktats durchgehend rot (nur das
  Alpha pulsiert weiter 0,3↔1,0) — Owner-Entscheidung gegen die
  Wellen-Mischung (Scheitel neutral, Tal rot), die Lerp-Mixung ist entfallen.
  `PulseColorPolicy.target(state, base, pulse)` ist jetzt eine reine
  Zustands-Schaltentscheidung: RECORDING → rot, ALLE anderen Zustände →
  neutrale Basis (Owner forderte explizit: „wenn das Pulsieren zu Ende ist,
  ist auch die Schrift nicht mehr rot"). Der Pin-Lauf über
  `setFlashing(false)` → `applyAlpha()` setzt das um — kein Einfrieren mehr.
- **Pulse-Rot neu abgestimmt für rote Schrift auf neutralem Grund:**
  Hell `#C62828` (kräftig auf Weiß), nacht `#FF8A80` (hell auf Schwarz) —
  am Gerät feinjustieren. `PulseColorPolicyTest` pinnt: RECORDING → rot,
  jeder andere Zustand → Basis.
- **Owner-Check (Teil 2 von #213, korrigiert):** im Diktat schwarze/weiße
  Leiste mit ROT pulsierender Schrift; pausiert keine Rotreste irgendwo —
  Hintergrund neutral, Schrift normal.

## #211 — die LLM-Checkbox zeigt den effektiven Zustand (2026-11-26, CLOSED — Owner-Urteil)

- **Was:** Owner-Befund: im Workbench-Kontext ist die LLM-Checkbox korrekt
  deaktiviert (#168), zeigte aber weiterhin den **globalen** Zustand — bei
  global aktivem LLM blieb sie **angehakt**, obwohl das Diktat roh liefert.
  Irreführend: die Box behauptet eine Politur, die nie passiert. Die alte
  #168-Begründung („unchecked-but-enabled würde eine weiterhin anstehende
  Einstellung behaupten") greift nicht mehr, weil die Box im eigenen Kontext
  gerade DEAKTIVIERT ist — sie darf ehrlich den effektiven Zustand zeigen.
- **Fix (`46761a3`):** `refreshQuickSettings()` setzt
  `llmCheckbox?.isChecked = !llmForcedOff && !settings.rawMode` — im eigenen
  Kontext effektiv ausgehakt, in fremden Apps der globale Zustand. Der
  Schreibschutz bleibt unberührt: Listener-Guard (`llmForcedOff`) +
  `silenceLangListener` verhindern weiterhin jeden Schreibzugriff auf
  `raw_mode`; `updateLanguageEnabled()` ändert ihr Verhalten nicht
  (`llmForcedOff` deaktiviert den Spinner ohnehin).
- **Tests:** `ImeLlmTargetTest` — der „shows the global state"-Pin ist
  gedreht (eigene App: `isChecked == false`, disabled, gedimmt); neu: ein
  Rebind in eine fremde App stellt den globalen Zustand wieder her
  (angehakt, enabled, volles Alpha). Suite erzwungen grün + `lintDebug` 0.
- **Owner-Check (ERLEDIGT 2026-11-26):** (1) Workbench mit global AN → Checkbox grau + AUS,
  Diktat roh; (2) fremde App (Markor) → Checkbox aktiv + AN, LLM poliert; (3) nach
  Workbench-Diktat zurück in fremde App → globale Einstellung wieder sichtbar. Release war
  auf beiden Geräten installiert (OnePlus `f6de166c`, Samsung A032F); Owner schloss das Issue.

## #210 — Landscape geht nie fullscreen (2026-11-25, implementiert — GESCHLOSSEN 2026-12-12, Owner-Verdikt am 7T: „das mit der rotation passt")

- **Was:** Owner-Befunde im Landscape: (1) „only the edit field with a stupid
  Done button", (2) das Raw-Feld wirkt **weiß** im Dark-Theme. Beides dieselbe
  Ursache: `InputMethodService`'s Default-`onEvaluateFullscreenMode` liefert
  in Landscape true ⇒ die Plattform legt ihren fullscreen Extract-Editor über
  die App (Done-Button; OxygenOS rendert das Extract-Feld auch in Dark hell).
- **Fix (`246a22b`):** `PolishedVoiceInputIME.onEvaluateFullscreenMode()`
  überschrieben, **unconditional false** — die Voice-Bar bleibt in jeder
  Orientierung eine Leiste über dem Zielfeld (D10). Nie per Konfiguration
  gemacht: das IME ist eine Leiste, kein Tastatur-Layout.
- **Tests:** neuer `ImeFullscreenModeTest` pinnt false für beide Orientierungen
  (ein späterer „fullscreen wäre in Landscape nett"-Gedanke muss zuerst mit
  diesem Test argumentieren).
- **Owner-Check (Teil 2 von #210):** Landscape diktieren → die Voice-Bar
  erscheint, kein Extract-Feld, kein Done-Button, kein weißes Feld.
- **Einordnung:** kein neuer Defect — dieses Plattform-Default war seit
  Entstehung des IME (#43) aktiv, wurde nur nie im Landscape benutzt.

## #205 — die Live-Vorschau im Textfeld (2026-11-25, implementiert, Gerätematrix offen)

- **Kanal:** Das Diktat wächst während der Transkription über die Composing-Region im Zielfeld (`setComposingText`), ein Anzeige-Tick pro fertigem Fragment — **keine zusätzliche STT/LLM-Anfrage** (D2). Der Terminal-Schritt bleibt eingefroren: Compose abbrechen → klassifizieren → heutiger Pfad (`commitWithSpacing` → `InsertionSpacingPolicy` → `commitText`).
- **App-weiter Zustand (die Kerninvariante):** `VoiceSessionController.livePreview` lebt neben dem app-weiten Controller, nie auf der IME-Instanz. Nach einer Rotation empfängt die neue Instanz `Completed(redelivered=true)` via `attach`; ohne den geteilten Zustand würde sie blind in ein Feld einfügen, das den Rohtext schon hält — das verbotene Duplikat (I5). Events werden nicht wiederholt, deshalb liest die neue Instanz den Zustand synchron.
- **Editor-Naht:** `EditorPort` (`textBefore/textAfter/commit/setComposing/finishComposing/selection/setSelection`) + `InputConnectionEditorPort`. Die `insertResultText`-Override-Naht bleibt für die vier bestehenden Robolectric-Klassen; die neuen Tests fahren ein `FakeEditor`-Modell, das `setComposingText` als **Ersetzen** der Region implementiert (genau die Semantik, über die die Policy nachdenkt).
- **Reconciliation beim Bind (D3):** `onStartInput` (nicht `onFinishInput` — das fehlt bei Nav-Bar-Close und `restartInput`). Drei Fensterfälle: `B` → ganzes P erneut, `B + K` → nur das Delta, sonst Abbruch. **Eine bewusste Abweichung von der Tabelle in D3:** `B + P` wird beim Bind als **committetes** K = P behandelt (nichts wird komponiert), weil die Plattform bei jedem Feldende committet; die „Composition hat überlebt"-Zeile gilt für den Tick auf der lebenden Verbindung, wo `B + K + sent` das Ersetzen der Region erlaubt.
- **Terminal-Kaskade (D4):** E (`B` → `CLEARED` → Q einfügen; `B + P` → `COMMITTED_BY_APP` → nichts + Q in die Zwischenablage + `ime_raw_kept`) → B (verifiziertes Präfix K, Cursor direkt dahinter → Roh-Suffix `P ohne K` anhängen, Marker gestrippt, `SUFFIX_APPENDED`) → A (`MISMATCH` → nichts, Q in die Zwischenablage, eigenes Wording `ime_stream_incomplete` — `ime_raw_kept` wäre gelogen). Nie löschen, nie einen polierten Suffix raten.
- **Nicht-liefernde Pfade (I1):** Cancel/X, Flush, STT-Fehler, geparktes PAUSED, Mic-Guard räumen die Composition auf der Verbindung, die gestreamt hat, und stellen den Selection-Snapshot wieder her (nur solange das Before-Window noch passt; sonst Snapshot in die Zwischenablage + `ime_selection_restore_failed`, im SELBEN Toast wie der Fehlergrund).
- **Selection-Snapshot (D6):** `getSelectedText(GET_TEXT_WITH_STYLES)` + Range aus `getExtractedText`; **B wird um den markierten Text gekürzt**, weil der erste Compose-Schreibvorgang die Selektion ersetzt — ohne diese Kürzung würde der Restore-Guard nie passen. Keine Selektion (Normalfall Cursor) ⇒ `selectionUnreadable`, gestreamt wird trotzdem.
- **Marker:** `FragmentTranscriber.PENDING_MARKER = "<pending>"`, **einer pro zusammenhängender Lücke** endgültig gescheiterter Fragmente; `displayText()` ist der Anzeige-Join, `snapshot()` (der Liefer-Join) bleibt markerfrei (I7).
- **Diagnose:** `insertion.json` bekommt pro Append `reason=STREAM` mit `surface/length/sameField/pendingMarkers`, der Terminal-Record `streamed`, `streamOutcome`, `streamAborted`, `reconciled`, `selectionUnreadable`; `ime-lifecycle.log` schreibt `livePreview ...`-Zeilen (Tick-Abbruch, `reconciled`, `terminal outcome=…`).
- **Kill-Switch:** `SettingsStore.imeLivePreview` (`ime_live_preview`, Default ON), am Sessionstart gelesen; OFF ⇒ null Composing-Schreibzugriffe, byte-identisch zu vorher.
- **Nur die eigene IME-Session streamt:** `beginRecording(shared)` setzt `livePreview` für `startShared()` (RecognitionService, #82) gar nicht erst aktiv — ein tastaturloser Aufrufer hat kein eigenes Feld, sein Transkript darf nicht in das gerade fokussierte Feld wachsen.
- **Gerätebefund und Fix (OnePlus 7T, 2026-11-25, `8fcc84b`):** der Owner diktierete ins Workbench-Feld — nur das **erste** Fragment erschien, dann frierte die Anzeige bis Send (das polierte Volltext-Insert). Ursache war der konstante 64-Zeichen-Fenster-Probe (siehe PITFALLS `pitfalls/ime-field.md`): die Komposition (534 Zeichen) outgrew das Fenster, jeder Tick ab dem zweiten brach ab (`abort tick reason=window provisional=1122`, dann `terminal outcome=CLEARED`); `stt-text.json` wies die Verdächtigen Satzzeichen/Leerzeichen als Fehlgriff aus (`chunkLengths` + Join-Spaces = `textLength`, kein Drift, `markers=0`). Fix: `LivePreviewReconcile.windowLength`/`windowLengthForBind` + `LivePreviewTerminal.windowLength` dimensionieren die Probe aus B + K + sent bzw. B + P; `decide`/`classify` finden die B-Grenze per Suche (Kontext links von B toleriert, rechts von B nur ein Präfix von P); die Abort-Zeilen tragen `window=<len> tail=<24>`. Die Selection-Restore-Fingerprint-Prüfe behält absichtlich das breite 64-Fenster (konservativ: Restore scheitert eher → Clipboard-Fallback; ein exakter Längen-Probe wäre bei leerem B ein False-Positive). +5 Tests (Lang-Komposition > 64, Kontext-links-von-B bei Tick und Bind, Probe-Längen, Terminal mit langem P), Suite + `lintDebug` grün.
- **Tests:** +17 `ImeLivePreviewTest` (Kill-Switch, Ticks, Terminal-Matrix inkl. Marker-Strip, Bind-Matrix, Instanz-Tod → Klassifikation statt Blind-Insert, Fehler-Clear + Selection-Restore inkl. Fehlschlag, unlesbares Feld), +18 `LivePreviewPolicyTest` (Reconcile-/Terminal-Matrix pur), +2 `SettingsStoreTest`, +3 `FragmentTranscriberTest` (Display-Join, ein Marker pro Lücke, Tick-Callback), +2 `VoiceSessionControllerSecondaryTest` (nur die IME-eigene Session aktiviert den Zustand). 1043 → **1085**.
- **Komposit-Verlust nach dem Unbind — dokumentiert + bewachter Re-Compose (#207, Workstream 3, 2026-11-25):** Nach JEDEM Unbind/Rebind mitten im Take (Gear-Detour, Pause-Rebind-Burst, Tastaturwechsel) committet die Plattform die Komposition (`onFinishInput` → `finishComposingText`, AOSP-Default); der Bind-Reconcile fand danach `reconciled committed=934 composed=0` und komponierte nichts — der provisorische Text renderte OHNE Unterstreichung, bis das nächste Fragment kam (bei pausiertem Take: für die ganze Pause). **Das ist Plattformverhalten, kein Bug der Vorschau** — dokumentiert am Reconcile in `PolishedVoiceInputIME`. Owner-Entscheidung „beides": der Bind versucht jetzt zusätzlich eine **bewachte Wiederherstellung** der Composing-Region, wenn der Stream aktiv ist, hinter dem `imeLivePreview`-Kill-Switch liegt, auf der lebenden Verbindung des EIGENEN Felds arbeitet (der Feld-Guard oben im Reconcile) und das Feld per Fensterprobe EXAKT B + P committet hält. Sequenz **read → delete → read-back → compose**, damit ein Mismatch das Feld nie verstümmeln kann: (1) der Probe-Read des Reconcile verifiziert B + P exakt — das Delete zielt damit ausschließlich auf unseren eigenen Text; (2) `deleteSurroundingText(P.length)` ist ein REQUEST; (3) der Read-Back VOR jedem Schreibzugriff läuft durch dieselbe Bind-`decide`-Maschinerie — nur ein Read-Back, das B intakt zeigt und LEER hinter dem Cursor, darf `setComposingText(P)` schreiben; (4) jede Abweichung bricht VOR dem Compose-Write ab: Delete verweigert (Feld byte-identisch B + P) ⇒ heutiges Verhalten als Fallback (committet, keine Komposition, `abort re-compose reason=delete-refused`), Delete unvollständig/ins B hinein/unlesbar ⇒ `aborted=true` + `abort re-compose reason=window`, das Terminal klassifiziert das echte Feld. Log-Marker der gelungenen Wiederherstellung: `reconciled committed=0 composed=<P> recomposed=true`. Folge: bei rohem Modus nimmt Send nach der Wiederherstellung den CLEARED-Pfad (Feld hält unsere Komposition) statt COMMITTED_BY_APP — der Clipboard-Kopi-Twin entfällt, das Feld endet mit exakt Q. Tests in `ImeLivePreviewTest`: Restore ohne Duplikat, Restore wächst mit dem nächsten Fragment, Delete-Refusal-Fallback, Unreadable-Read-Back-Abort, Partial-Delete-Abort; die Incident-Zwillinge (identische/polierende Zustellung) folgten dem neuen Bind-Verhalten.

**#193 shipped 2026-11-24** (lint backlog at zero): the 77 entries of `app/lint-baseline.xml` are worked off and the file is **deleted** — 71 real fixes (`UseKtx` → `prefs.edit { }`, dead resources gone, `importantForAutofill="no"` on the endpoint/token fields, `<plurals>`, legacy launcher PNGs deleted instead of repixelled, `mipmap-anydpi-v26` → `mipmap-anydpi`, `<monochrome>` layer) and 6 documented exceptions (`ClickableViewAccessibility`, `MissingPermission`, `InflateParams`, `SetJavaScriptEnabled` inline; `InsecureBaseConfiguration`, `Overdraw` as commented ignores — the permissive cleartext is a documented decision, the overlay is 90 % opaque **by design** under an activity theme three screens share). `warningsAsErrors = true`; `XmlColorPolicyTest` rule 6 is inverted — a re-appearing baseline now fails the suite. Decomposed into #194 (Kotlin), #195 (resources/layouts), #196 (icons/config), #197 (the cut-over), all closed (2026-11-24, parent closed after the children).

**#198 / #199 shipped 2026-11-24** (two test-suite defects the gates exposed, both real): #198 — the app's JVM-global crash handler ends in `System.exit(2)`, so one uncaught throwable on a background thread killed the whole test fork silently; the throwable was real (`PCM range […] beyond buffer (0B)`: `flush()` truncated the spool under the reading fragment worker). Fix: worker stopped+joined before truncation, no throwable escapes the worker/capture thread, a capture failure parks PAUSED instead of crashing, the handler logs before exiting, `CaptureThreadGuard` in the live-take tests. #199 — `VoiceSessionControllerTest > flush in PROCESSING is a no-op` flaked under load because the live-vs-batch path depends on a fragment having been committed; it now drives the case from a restored snapshot. **#200 is closed (2026-11-24)**: the cause was not a deferred `apply()` but the app's startup maintenance thread reading `evidenceRetentionSeconds`, whose getter materialised the debug default `2592000` into the prefs — the getter is now a pure read (see the #200 section).

## #174/#175 — the keyboard handover (2026-11-19, shipped)

- **#174 (`b0ab577`) — Send keeps the voice keyboard.** The `Completed`-success branch inserts and nothing else. Hiding belongs to the platform (nav-bar down arrow / Back); because the *default* IME is untouched, the next focus opens Polished again. Only `switchInputMethod` ever changed the default IME (`requestHideSelf` never did), so the whole handover was one `switchInputMethod` call that is now gone.
- **#175 (`20f7141`) — the exit decides, not a setting.** `switchBackAfterSend` deleted from `SettingsStore` (+key), the Settings checkbox + hint, both strings, `SettingsActivity` load/save, and its two `SettingsStoreTest` cases. No migration: the stale key is inert. X keeps #155's behaviour (pause → resolve typing keyboard → switch, settings screen when nothing resolves); the gear keeps #72's (typing keyboard + Settings) and is now documented in the help page as the deliberate exception.
- **Testability seam:** `PolishedVoiceInputIME` is `open`; the success path is `internal fun handleCompletedSuccess(text, event)` with `internal open fun insertResultText(text)` as the single insertion point. `ImeCompletedHandoverTest` subclasses the service and pins one insert / zero switches / zero hides for the live and the `pendingResult` path.
- **Workbench boundary (#166 clarified on the owner's wording):** the Workbench is a text manager, the IME stays keyboard input. Entering it with another keyboard active starts nothing by design — the user dictates with that keyboard's mic key, which invokes our delegated `RecognitionService` (API 31+, `values-v31/bools.xml`) into the focused field, forced raw (#168), polished afterwards by Auto LLM (#171). Rejected as unnecessary: a `privateImeOptions` protocol, an Activity-hosted recording bar, an automatic `showInputMethodPicker()`.
- **Confirmed, no code change:** exactly one insertion, with the finished (already polished) text — #116 option C. No fragment-by-fragment insertion exists, so there is no "replace raw with polished" step to build.
- **Verification:** `test` + `lintDebug` + `assembleRelease` green (15 m); pre-push hit the known `VoiceSessionControllerTest \`flush in PROCESSING is a no-op\`` flake once (IDLE-wait timeout, `time=17.2s`, evidence kept under `/tmp/georg-issues/flake/`), green immediately on re-run. No version bump.

## #157 — IME bottom row under the navigation bar (2026-11-13, fixed, verified on emulators)

- **The report is real, but only from Android 15.** Field report: 3-button navigation, the voice keyboard's bottom row (X / ⌫ / 🗑 / ⏸ / ➤) drawn under the system buttons. Verified on AVDs with the same release build: **API 35 → reproduced** (IME window `[0,2058][1080,2400]`, nav bar `[0,2274][1080,2400]`, screenshot shows the nav icons on top of the row), **API 31 → clean** (content ends above the nav bar; the platform inset the IME content itself). The owner's opo is **Android 12 / API 31 with 3-button navigation active** (`navigation_mode=0`), so a month of daily use could neither show nor rule out the defect — the edge-to-edge enforcement starts at API 35 with `targetSdk ≥ 35`.
- **Fix:** `service/ImeWindowInsets` (pure padding arithmetic: XML base + `max(navigationBars, displayCutout)` per side) applied by a `ViewCompat.setOnApplyWindowInsetsListener` on `ime_root` in `onCreateInputView`. No SDK gate — measured: on API 31 the view never receives an inset dispatch (the platform consumes it at the decor), so the same rule is inert there. A deduplicated trace line records the values (`insets sdk=… nav=… base=… applied=…`) in `ime-lifecycle.log`; on API 35 it read `nav=0/0/126 base=32/32/21 applied=32/32/147`.
- **Tests:** `ImeWindowInsetsTest` (6, pure arithmetic incl. max-not-sum and idempotence) + `ImeInputViewInsetsTest` (5, Robolectric on the real layout incl. repeated-dispatch and hide-restores-base).

## #158 — UI contrast gate COMPLETE (2026-11-14; #161–#164 shipped)

- **The palette (#161, `2b5aa1c` + `48f8291`).** The audit walks every screen × light/dark under `Theme.Material`/`Theme.Material.Light` (the OEM shape: attributes that resolve to selectors) — Settings, CrashDialog (dialog decor), SettingsHint (dialog), IME (manual inflate) and MicrophonePermission (no content view → zero rows, documented). Test sources live in `ui/contrast/` (`Contrast`, `ViewColors`, `ContrastAudit`, `ContrastMatrix`, `ContrastGate`, `AuditFormat`), driven by `ThemeContrastAuditTest` (light) and `ThemeContrastAuditNightTest` (`@Config(qualifiers="night")`); the table lands in `app/build/contrast-report.txt`. **Measured baseline: 16 light failures** — `textColorSecondary` `#70777C` on `#F0F0F3` = 4.00:1 (13 rows), `colorAccent` as text on the About chip 3.99:1, disabled text `#42000000` = 1.88:1. **Fix (owner decision):** the app theme declares `android:textColorPrimary/Secondary/Tertiary` → `res/color/text_{primary,secondary,tertiary}.xml` selectors over `values`/`values-night` pairs — light `#212121`/`#4A4A4A`/`#666666`/`#808080` = 14.2/7.8/5.05/3.47 on `#F0F0F3`, night `#FFFFFF`/`#C0C0C0`/`#A0A0A0`/`#8A8A8A` = 17.1/9.4/6.6/5.0 on `#191C1E` (the fourth value of each pair is `text_disabled`). The `_enabled` suffix is mandatory — `res/color/text_primary.xml` and `<color name="text_primary">` are the same resource id.
- **The gate (#161).** 4.5 normal / 3.0 large / 3.0 disabled. The **app theme** must have zero violations (we own that palette); the **OEM runs are measured but not gated** (a foreign skin's palette is not ours) — they assert the mechanic plus "no invisible text" only. `ThemeMechanicTest` guards the 9 `?android:attr/…` declarations in 3 layouts, `TextPaletteContrastTest` the palette pairs. Revert-proof: the old `TypedValue.data` form goes red with `SettingsActivity [night/app] slice_seconds '21' fg=#00000073 bg=#FF191C1E ratio=1.00 < 3.0 (alpha=0 of 255)`.
- **Known limitation:** 34 `UNMEASURED` rows, all `android.widget.Button` (the 9-patch/ripple background exposes no colour in Robolectric). Only `Button` may be unmeasured; any other unresolved background is a failure. Button text is covered by the render test.
- **Pixel proof (#162, `fa65986`):** `RenderSmokeTest` under `@GraphicsMode(NATIVE)`, fixed 1080×2400, opt-in via `-Pcontrast.render=true` (build-file `systemProperty` + `Assume`). Pixel minima 5.05/6.55 reproduce the #161 view-tree ratios; 5 consecutive runs byte-identical; 8.3 s inside the suite (budget < 10 s). 10 of 53 Settings boxes sit below the fold — reported, not gated.
- **Static gate (#163, `f35c573`):** `app/lint.xml` + `app/lint-baseline.xml` (91 entries: 2 pre-existing errors — `MissingPermission` `AudioRecorder.kt:51`, `StringFormatInvalid` `strings.xml:23` — and 88 warnings); `lintDebug` runs in `build.yml` **and** in `scripts/pre-push` (21.5 s warm, 53.6 s cold). `XmlColorPolicyTest` (9 tests) is the effective contrast gate: no raw colour literals in `res/layout`+`res/xml` (allow-list `ime_spinner_dropdown_item.xml`, #44), no bare `?attr/`, `@color/` refs exist in both modes, palette parity both ways, `recording_*` ≥ 4.5 per mode, and the baseline may never contain a contrast issue. **`TextContrast` does not exist in lint 32.1.1 (AGP 9.1.1)** — the declaration in `lint.xml` is inert and documented as such. **Amended 2026-11-22 (#187):** the baseline is **77 entries** (1 error + 76 warnings) — `StringFormatInvalid` (fixed via `formatted="false"`) and the three update-notice checks (now ignored in `lint.xml`) are gone. **Superseded 2026-11-24 (#193):** the baseline is deleted and lint runs with `warningsAsErrors = true` at zero findings; the only remaining exceptions are four inline `@Suppress` annotations and two commented `lint.xml` ignores, and `XmlColorPolicyTest` rule 6 now asserts the baseline file does NOT exist.
- **Device proof (#164, `7df59dd`):** `scripts/contrast-audit.sh` + `scripts/contrast_audit.py` measure the actual pixels. opo `f6de166c`: 5 rows at 4.00:1 → after `installRelease` light 5.05 / night 6.55, fail 0. A03 `R7SRB06XF5K`: 7 failures at 3.28:1 → 0 failures, light 5.60 / dark 6.86 (its window background is `#FCFCFC`/`#171717`, not the AOSP pair). It resolves no theme attributes, so it is the only check that can catch an OEM skin.
- **Review cleanup (`e567174`):** test code deduplicated (one `ContrastGate`/`AuditFormat` shared by both audit tests), the failure message completed (foreground, background, ratio, alpha), locale pinned.

## #158 — UI contrast gate (2026-11-13, epic; #159/#160 shipped)

- **#160 (bug, closed, `3a79c66`):** the Advanced slice/search fields were invisible in system dark mode. `SettingsActivity.themeColor()` returned `TypedValue.data`; an OEM night skin points `textColorPrimary/Tertiary` at `@color` selectors, so `data` was a resource id read as ARGB (alpha 0x01). New `ui/ThemeColors.kt` resolves theme attributes as `ColorStateList`; the locked display takes the **enabled** variant (disabled alpha on tertiary measured 2.12:1). Measured on the OnePlus: dark auto-on 5.41:1, dark editable 15.06:1, light auto-on 4.00:1. `ThemeColorResolutionTest` runs the real screen under `Theme.Material`/`Theme.Material.Light` (both selector-based = the OEM shape); red without the fix, green with it. PITFALLS entry written.
- **#159 (docs, closed, `82550a0`):** `docs/ai/` is a conformant OKF v0.2 bundle — frontmatter on all 8 concept files, `index.md` (`okf_version: "0.2"`), `log.md`; README and AGENTS.md bootstrap start at the index.
- **[SUPERSEDED 2026-11-14 — all four shipped, see the section above.]** ~~#161 (WCAG audit, all screens × light/dark), #162 (render smoke test), #163 (static lint/parity gate), #164 (device contrast script).~~

## #154/#155 — IME output control rework (2026-11-12, `dfdc37d` + `c925c4d`)

- **#154 — the UI speaks LLM:** the IME checkbox reads **LLM** and is inverted (checked = the LLM polishes, unchecked = plain transcription); the domain flag is unchanged (`SettingsStore.rawMode`, preference key `raw_mode`, `PipelineOutcome.rawMode`, bundle `provider.rawMode`/`llm.rawMode`, analyzer DTOs) — the inversion lives at exactly two IME call sites (`isChecked = !settings.rawMode`, `settings.rawMode = !isChecked`) plus `updateLanguageEnabled()` (spinner enabled only while the LLM is on). The **Settings raw-mode checkbox is gone** (layout block, string, `rawModeCheckbox` field/load/save) — the bar toggle is the single place and persists immediately. Both language lists share one constant: `CustomLanguages.NONE_TARGET_LANGUAGE = "LLM, keep language"`, re-exported by `LanguageOptions` (the old split "Polish only" / "None (polish only)" existed only for the narrow bar). UI ids/strings: `ime_llm`, `quick_llm`.
- **#155 — the X is the keyboard switch:** the top-row `ime_switch_keyboard_button` is removed (36 dp + 8 dp margin go to the spinner, which has `layout_weight="1"`); the bottom-row X (`ime_switch_button`, strings `ime_switch_keyboard_desc`/`ime_switch_hint`) pauses a running take and calls `switchInputMethod(target)` — always, NOT gated by `switchBackAfterSend`; no target or an ineffective switch opens the system keyboard settings. **The X no longer cancels** — discarding is the trash button's job; the #134 salvage (PAUSED + different field/app → `cancel()` + clipboard + fresh take) and the `onDestroy` IDLE cancel are untouched.
- **Root cause of the reported "after X comes Polished again":** `requestHideSelf(0)` only hides the input view, it does not change the default IME; only `switchInputMethod(target)` does. `PostSendSwitchPolicy` ran exclusively on the `Completed`-success path and was never wired to the X. Recorded in PITFALLS.
- **Verification:** 549 tests green (`:app` 338, `:core` 171, `:analyzer` 40), `assembleRelease` green (R8 + lintVital), pre-push hook green on both pushes.
- **Open (owner):** on-device check — X → next field tap opens the typing keyboard; returning to the same field resumes the paused dictation; a different app salvages via #134 and starts fresh; X stays disabled in PROCESSING. Screenshot refresh: `docs/img/ime-recording.png` (still shows `Raw` + the top-row button) and `docs/img/settings.png` (still shows the removed checkbox). Dead resource: `res/drawable/ic_keyboard.xml` is now unreferenced.

## #133 — what shipped (`07d3006`, 2026-10-13)

- **Behaviour:** a successful send no longer leaves the voice keyboard as the default IME — the IME resolves the last-used typing keyboard (the same target the keyboard-switch button resolves) and `switchInputMethod`s to it, then hides. Default ON (owner decision, deviating from the issue's opt-in/OFF proposal), toggleable in Settings → Processing ("Switch back to typing keyboard after send").
- **Decision points:** new `service/PostSendSwitchPolicy` (`SWITCH`/`HIDE_ONLY`); null target (Polished is the only enabled IME) = silent hide — NOT the settings screen the manual button falls back to (owner decision). Fires ONLY in the `Completed` success branch (which precedes the controller's `IDLE` transition); cancel/pipeline-failure keep the voice keyboard; a failed switch degrades to the plain hide.
- `SettingsStore.switchBackAfterSend` (key `switch_back_after_send`, default `true`); no SettingsStore constructor default needed (unlike `audioEvidence` — not build-type dependent).
- Tests: +3 policy, +2 store → suite **479 green**; `assembleRelease` green. The #133 pre-push run hit the unidentified flake ONCE (green on immediate re-run — see PITFALLS; evidence lost to the re-run, capture-before-rerun rule stands).


**Also stored elsewhere** (ambiguous placement, cross-referenced per #206):
- [session-lifecycle.md](session-lifecycle.md) — „#177 — the IME parks after a send (2026-11-20, shipped)"
