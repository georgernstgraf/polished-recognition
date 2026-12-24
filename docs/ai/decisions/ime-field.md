---
type: Decisions
title: Decisions — IME and the Target Field
description: The keyboard surface: its bar, icons and pulse, keyboard switching, the composing region, insertion, spacing and line wrap.
tags: [knowledge, decisions, ime-field]
generated: { by: opencode/knowledge-persistence, at: 2026-12-24T18:00:00Z }
verified: { by: opencode/knowledge-persistence, at: 2026-12-24T18:00:00Z }
sources: ["#334", "#323", "#314", "#308", "#304", "#232", "#231", "#230", "#229"]
status: stable
---

# Decisions — IME and the Target Field

Moved out of `DECISIONS.md` in #206; entries are verbatim. New decisions in this area are appended here.

*Für #333 (alle Toasts = Android-System-Toasts, eine Linien-Rolle, neue Platzhalter) siehe [foundations.md](foundations.md).*

## 2026-12-24: #334 — IME-Pause-Knopf: ruhige 30-%-Scheibe in IDLE/PAUSED, `ic_resume` gelöscht

- **Choice**: Die Innen-Scheibe des `PauseIndicatorDrawable` bekommt in den ruhigen Zuständen (IDLE, PAUSED) 30 % Deckung ([PulseAlphaPolicy.CALM]) in der exakten Rolle der #333-Linie: `colorForeground` des Theme-Kontexts (`themeColorStateList(android.R.attr.colorForeground).defaultColor`), nicht angenommen gleich `textColorPrimary` (Q2 am SDK geprüft: DeviceDefault aliast beide, `Theme.Material` trennt sie — das Test-Wrapper-Theme ist deshalb `Theme_Material_Light`, dessen `colorForeground` schwarz und `textColorPrimary` 87 %-Schwarz ist; der Guard `colorForeground != textColorPrimary` macht den Pin nicht vakuos). Der Ring bleibt voll deckend in `textColorPrimary` (`PauseIndicatorDrawable.RING_ALPHA = 0xFF`). IDLE zeichnet denselben Drawable wie PAUSED (byte-gleiche Ring-/Scheibenfarbe und Alpha); `ic_resume.xml` ist gelöscht, `ic_pause.xml` bleibt XML-Fallback (`android:src`, Tint). `PulseColorPolicy.target(state, calmBase, foregroundBase, pulse)`: RECORDING → rot, IDLE/PAUSED → `calmBase`, PROCESSING → `foregroundBase` (unverändert). Content-Descriptions/Click-Pfade (`ime_new_take_desc`/„New take", `ime_resume_desc`/„Resume") unverändert.
- **Reason**: Owner-Aside/Q1/Q2 (#334): die volle 100-%-Scheibe im opaken Ring „schrie" den Owner an; gewünscht ist exakt die #333-Linienrolle bei 30 % nur für die Innen-Scheibe, der Ring bleibt wie die übrigen IME-Icons opak. Der Schnörkel (Kreis mit Pfeil, `ic_resume`) im IDLE-Zustand verschwindet; IDLE sieht aus wie PAUSED.
- **Tradeoff**: OEM-Skins können `colorForeground` und `textColorPrimary` unabhängig überschreiben; das Design bleibt exakt `colorForeground` @ 30 % (= `@color/line`), der Ring `textColorPrimary`. `XmlColorPolicyTest` Regel 6 verbietet `R.color.line` in Kotlin — die Farbe wird über `themeColorStateList` aufgelöst, die 30 % leben in `PulseAlphaPolicy.CALM`; die Allowlist bleibt unangetastet.
- **Verification**: Zielklassen `PulseAlphaPolicyTest`, `PulseColorPolicyTest`, `PauseIndicatorDrawableTest`, `ImeBlinkScopeTest`, `ImeThemeTest`, `ImePauseButtonLayoutTest` erzwungen grün (IDLE/PAUSED-Innenalpha 0,3/77, `innerArgb` == `@color/line`, IDLE-Drawable == PAUSED-Drawable, `Theme_Material_Light`-Guard); volle Suite/Lint/Release, vier Doku-Gates, Grep-Gates (kein `ic_resume`/↺ mehr), Screenshot-Lauf, pre-push.
- **Owner-Check (offen, `owner-verdict`)**: hell + dunkel: im Leerlauf bei `0:00` ruhige 30-%-Scheibe im voll deckenden Ring, kein ↺; nach Pause dieselbe ruhige Scheibe, Send aktiv; nach Fortsetzen roter pulsierender Kreis; Verarbeiten pulsierender Vordergrund-Halbkreis.

## 2026-12-20: #308 — IME-Oberzeile als FlexRow, einzeilige Landscape-Leiste, geteilter Sprach-Dropdown, Ring volldeckend

- **Choice**: vier Punkte aus dem Issue, Workbench als Vorbild. **(1) Oberzeile:** `ime_row_top` ist ein `ui/FlexRow` (`app:flexWrap="true"`, `space-between`); beide senkrechten Trennstriche (der anonyme nach dem Workbench-Knopf und `ime_quick_settings_divider` samt Feld/`findViewById`/Set-Visibility-Zeile) sind gelöscht. Kinder: ein `wrap_content`-Container `ime_row_head` (Workbench-Knopf + `ime_stage_text`), `ime_rec_timer`, `ime_language_spinner` (`AutoCompleteTextView`), `ime_llm`. Der Head hält den Stage-Text in PROCESSING links hinter dem Knopf — `FlexRowPolicy.positions` würde zwei sichtbare Kinder sonst an die Zeilenenden setzen; in IDLE/RECORDING/PAUSED (Head = nur Knopf, Timer sichtbar mit `0:00`/Zeit, Sprache, LLM, Stage GONE) verteilt `space-between` die vier sichtbaren Kinder. `ime_stage_text` ist `wrap_content` (nicht mehr `0dp`/weight — FlexRow misst `0dp` als 0). **(2) Landscape (Owner Q1):** neues `layout-land/ime_voice_input.xml` mit EINEM `FlexRow` (`app:flexWrap="false"`, `id ime_row_top`) über den unveränderten Transcript; alle neun Kontrollen plus Stage sind Nachkommen dieser Zeile, die fünf Bottom-Knöpfe tragen feste 48×72 dp statt `0dp`/weight, `ime_row_buttons` existiert nicht (Lint `InconsistentLayout` an beiden Wurzeln per `tools:ignore` mit Begründung). `applyTranscriptMaxHeight` misst die eine Zeile einmal (fehlendes `rowButtons` ist die Einzeilen-Struktur, kein Abbruch; nie 0/uncapped, nie doppelt). **(3) Sprache:** das IME nutzt jetzt denselben `AutoCompleteTextView` + geteilten `LanguageDropdownAdapter` wie die Workbench (Id `ime_language_spinner` behalten; `focusable=false`+`focusableInTouchMode=false` im Code UND XML, `clickable`, `cursorVisible=false`, `threshold=Int.MAX_VALUE`, Klick→`showDropDown`, `wrap_content` + `minWidth 56dp` + `ellipsize=end`, `@null` Hintergrund, explizite `@color/recording_text_primary`); Adapter-Layout ist `itemLayoutRes = ime_spinner_dropdown_item.xml` (weiß/schwarz, `language_name`-Id, kein Papierkorb) — die Workbench behält `item_language_dropdown.xml`; `ime_spinner_item.xml` ist gelöscht. Auswahl schreibt weiter `settings.targetLanguage` (`null` für `NONE_TARGET_LANGUAGE`), `refreshQuickSettings` rebuildet/seedet ohne Dropdown, `updateLanguageEnabled`/`setQuickSettingsEnabled`/`setQuickSettingsVisible` unverändert, `applyAlpha` setzt `languageSpinner?.setTextColor(base)` direkt; `silenceLangListener` bleibt nur für den LLM-Haken. **(4) Ring:** `PauseIndicatorDrawable.RING_ALPHA = 0xFF` — der Außenring ist volldeckend wie die anderen Symbole; Innenkreis-Puls (RECORDING rot 0,3↔1,0; PAUSED ruhig; PROCESSING ×0,5), Tint-Ignoranz (B1), 24-dp-Viewport und Stroke 1,6 unverändert. Kein Version-Bump/Release/Screenshot-Lauf; `docs/FEATURES.md` erst beim Issue-Abschluss.
- **Reason**: Owner-Request (#308) mit der Workbench als verbindlichem Muster (#295/#296/#303): Trennstriche raus, `FlexRow`-Verteilung, Sprachfeld so breit wie die Auswahl, Landscape „als ob flex-wrap entfernt wäre", Ring wie die Nachbar-Symbole voll deckend.
- **Tradeoff**: Die Workbench-AutoCompleteTextView-Unterstreckung/Pfeil entfällt im IME (`@null`), wie schon im Mockup `ime.html` ohne Trennstrich; das Sprachfeld hat keine eigene Dropdown-Affordanz außer dem Tipp (Workbench-Muster). `AutoCompleteTextView` im IME-Service-Kontext ist auf dem echten Gerät zu prüfen (Fallback: Width-Adapter an der Spinner-Mechanik, laut Plan-Risiko); die Service-Farben sind explizit gepinnt. Der Stage-Text sitzt in einem zusätzlichen Wrap-Content-Container (N1-Alternative statt eines FlexRow-`start-packed`-Modus, der in Landscape-PROCESSING auch die fünf Knöpfe links gepackt hätte).
- **Verification**: `ImeLandscapeLayoutTest` (`@Config(w892dp-h412dp-land)`: neun Ids + Stage auflösbar, genau EINE `FlexRow` mit `flexWrap=false`, keine `ime_row_buttons`/Divider-Id, feste Buttonmaße, Transcript darüber, Einzeilen-Ausrichtung, Cap aus EINER gemessenen Zeile, nicht 0, nicht doppelt), `ImeLanguageDropdownTest` (closed `wrap_content`/56 dp/Ellipsis/Focus/Threshold, geöffnete Breite über geteilte Policy+Seam, Auswahl schreibt `settings.targetLanguage` inkl. `null` für NONE, Service-Zeilen schwarz auf weiß, disabled+alpha 0.4 bei LLM aus/eigenem App), `ImeTopRowStateTest` (IDLE/RECORDING/PAUSED vs. PROCESSING, Portrait `space-between`-Positionen + Stage links hinter dem Knopf, Landscape Einzeilen-PROCESSING mit fünf Knöpfen, N2: Wort-löschen aktiv), `PauseIndicatorDrawableTest`/`ImeBlinkScopeTest` (`0xFF`), `ImePauseButtonLayoutTest`/`ImeSwitchGlyphTest` (Portrait-XML), `ImeTranscriptTest` (Portrait-Cap, Transcript oben), `LanguageDropdownLayoutTest` (echte Zeilenmessung + Marge), `LanguageDropdownWidthPolicyTest`, `WorkbenchActivityTest`, volle Suite, `lintDebug`, `assembleRelease`, vier Doku-/Mockup-Gates — siehe state/ime-field und state/workbench.
- **Owner-Check (offen, `owner-verdict`):** Portrait: obere Zeile ohne Striche, Knopf/Timer/Sprache/LLM gleichmäßig verteilt, Sprachwechsel kurz ↔ „LLM, keep language" sauber; IME- und Workbench-Dropdown so breit wie der längste Eintrag ohne Umbruch; Landscape: alle neun Elemente in EINER Zeile, Transcript unverändert darüber, gut tappbar; Pause-Ring voll deckend hell+dunkel, Innenkreis-Puls unverändert; PROCESSING: nur Knopf + Stage links dahinter (ohne Überlappung), Timer/Sprache/LLM weg, in Landscape Prozess-Folge in derselben Zeile.

## 2026-12-19: #304 — IME-Redesign: die Leiste bleibt durchgehend neutral, nur der Innenkreis des Pause-Knopfs pulsiert

- **Choice**: der Owner verlangte das IME-Redesign: die Tastaturleiste bleibt **durchgehend in der Vordergrundfarbe (neutral)** — im Diktat pulsiert nicht mehr die ganze Aktionsleiste, und Timer, Sprache, LLM-Haken, Stufen-Text wie die übrigen Icons werden nie mehr rot. Ein laufendes Diktat zeigt **nur noch der vorletzte Button** (`ime_pause_resume_button`): ein neues `service/PauseIndicatorDrawable` zeichnet im 24-dp-Viewport (wie die Nachbar-Icons per `scaleX/Y=1.5`, Ring-Stroke 1.6 wie #95, F7) einen **statischen konzentrischen Außenring** (50 % Alpha der Vordergrundfarbe in #304 — dynamisch im Drawable abgeleitet, `Paint.color = foreground`, `Paint.alpha = 0x80`, F2 „#xxyyzz80", **keine neue Farbrolle**; die Palette bleibt resource-first; **seit #308 voll deckend `RING_ALPHA = 0xFF`**) um eine **gefüllte innere Kreisscheibe**. RECORDING: innere Scheibe `recording_pulse_red` (#D50000 hell / #FF1744 nacht) mit dem exakt bisherigen Alpha-Puls (`PulseAlphaPolicy.blinkAlpha`, `BREATH_FLOOR=0.3f`, `BREATH_CEIL=1f`, `BREATH_CYCLE_MS=1333L`, linearer Phase-Animator 0..2π, infinite RESTART, F6 — keine Farb-/Skalenwelle, #232-Alpha-Regel); der Ring bleibt statisch. PAUSED: ruhige Kreisscheibe in der Vordergrundfarbe (`recording_icon_tint`/`recording_text_primary`, hell schwarz, nacht weiß, F1), Alpha = 1, kein Pfeil-/Strichsymbol, kein Rot. F3: IDLE (`ic_resume`/↺ + `ime_new_take_desc`) bleibt auf dem Vektorglyph. F4 (Owner-Follow-up 2026-12-19): PROCESSING zeigt nicht mehr das deaktivierte `ic_pause`, sondern den Drawable deaktiviert mit `ime_pause_desc`; der Vordergrund-Innenkreis pulsiert wieder mit halber Deckung (Breath × 0,5, `PulseAlphaPolicy.PROCESSING_CEIL`, `setFlashing` läuft in RECORDING und PROCESSING). Ring und Innenkreis stoßen ohne Padding aneinander (`INNER_RADIUS_DP = RING_RADIUS_DP − RING_STROKE_DP/2`; Owner-Korrektur). F5: kein Element der `ime_row_top` und kein anderes Bottom-Icon wird rot; `rowTop.alpha = rowButtons.alpha = 1f`; der Tint-Block schreibt `pauseResumeButton` nicht mehr. **B1 (Tint, Option a):** `android:tint="@color/recording_icon_tint"` bleibt im XML (die Glyphen sind `#FFFFFF` und wären im hellen Modus sonst unsichtbar, PITFALL `pitfalls/ime-field.md`); das Custom-Drawable ignoriert den ImageView-Tint (`setTintList`/`setTint`/`setColorFilter` als No-ops) und malt nur seine eigenen Paint-Farben. Click-/Long-Press-Hint-/Content-Description-Semantik unverändert; `ImageButton` bleibt (alle `findViewById<ImageButton>`-Tests kompilieren weiter). Die gestapelten veralteten KDoc-Blöcke über `applyAlpha` sind ersetzt (N3); `applyUiState` ruft `applyAlpha()` am Ende jedes Render-Signaturwechsels, damit auch ein wiederhergestellter PAUSED-Take (wo `setFlashing(false)` früh zurückkehrt) den Drawable konfiguriert bekommt.
- **Reason**: Owner-Designvorgabe; der Blink bleibt Alpha-only (#232), aber sein Scope schrumpft auf den Innenkreis. Der Ring ist abgeleitet statt als Farbrolle dupliziert, damit er jeder Palettenänderung folgt; die XML-Tint-Regel bleibt aus dem Lichtmodus-Grund (B1).
- **Tradeoff**: der Ring bei 50 % Alpha kann auf dem Overlay je Theme schwach wirken (Gerätecheck; Stellhebel am Drawable, nicht an der Mechanik; **seit #308 auf voll deckend `0xFF` gestellt**). F8: #304 fasst keine Bilder an; #156 bleibt offen und nimmt den neuen IME-Look im Capture-Lauf auf (Hinweis-Kommentar unter #156). Kein Version-Bump/Release/Screenshot-Lauf.
- **Verification**: Zielklassen erzwungen grün (`ImeBlinkScopeTest`, `PulseAlphaPolicyTest`, `PulseColorPolicyTest`, `PauseIndicatorDrawableTest`, `ImePauseButtonLayoutTest`, `ImePauseEntryTest`, `ImeNoTakeBarTest`, `ImeTranscriptTest`); volle Suite/Lint/Release/Doku-Mockup-Gates nach dem Umbau — siehe state/ime-field; `PauseIndicatorDrawableTest` zeichnet in eine `RecordingCanvas` (N2-Variante ohne `@GraphicsMode(NATIVE)` — ein zweiter Robolectric-Sandbox-Modus würde den fork-weiten `CaptureThreadGuard` verlieren) und pinnt Ring `#xxyyzz80`, Scheibe `#xxyyzz`/rot, 24-dp-Viewport, Stroke 1.6 und Tint-Ignoranz.
- **Owner-Check (offen, `owner-verdict`):** hell + dunkel; Diktat ⇒ Leiste neutral, vorletzter Knopf roter pulsierender Innenkreis mit Ring; Pause ⇒ ruhige Kreisscheibe, kein Rot; PROCESSING ⇒ Ring mit halb-opakem Vordergrund-Puls (nicht klickbar); IDLE-↺ im hellen Modus sichtbar; Klick/Long-Press unverändert.

## 2026-12-16: #216 — der IME-Boden ist der fensterbezogene Ignoring-Visibility-Nav-Inset

- **Was der Reporter meldete:** Samsung Galaxy S23, aktuelle One UI (Android 15+), 3-Tasten-Navigation,
  Polished als HeliBoard-Stimmeingabe: die untere Knopfreihe (X / Wort löschen / Papierkorb / Pause / Send)
  liegt teilweise unter Samsungs Navigationsleiste (Tastaturwechsel-, Ausblenden-, Home- und Recents-Knopf
  überlappen sie); Gesten-Navigation macht die Knöpfe tappbar. Das ist dieselbe Symptomklasse wie #157.
  Die Vermutung des Reporters (nicht auf einem Laburgerät verifizierbar — die S23 ist sein Gerät):
  der Inset, der den IME-Inhalt erreicht, ist null oder kleiner als die Leiste, die One UI bei
  gezeigter Tastatur zeichnet. **Muster #165:** fixen + Diagnose jetzt, Reporter-Retest auf dem S23
  mit dem CI-`build-<run>`-Release-APK (kein Version-Bump), Issue bleibt bis zum Reporter-Verdikt
  mit `owner-verdict` offen (30-Tage-Janitor, `CONVENTIONS.md:363–367`).
- **Entscheidung:** Die Padding-Regel ist `base + max(navigationBars(), getInsetsIgnoringVisibility(
  navigationBars()), displayCutout())` pro Seite. Der Boden kommt aus demselben Dispatch wie der
  sichtbare Inset, aber mit `getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())` —
  fensterbezogen: AOSP rechnet ihn aus demselben Quell-Frame wie den sichtbaren Inset und überspringt
  nur die Sichtbarkeitsprüfung (`InsetsState.java:128, 145–159`, `relativeFrameMax = window frame,
  ignoreVisibility = true`). Porträt 3-Taste 126 (No-op gegen den sichtbaren 126), Gesten 63,
  Landscape 3-Taste bzw. „Fenster liegt schon über der Leiste" 0. Kein `config_navBarInteractionMode` /
  Porträt / `config_navBarCanMove`-Guard, keine `getIdentifier`-Reflexion im Padding, kein SDK-Gate
  (die #157-Regel „kein Gate" hält; unter API 30 ist der Compat-Fallback allerdings KEIN
  fensterbezogener Nav-Wert, siehe #157-Eintrag — die neuen Fälle sind auf `@Config(sdk = [34, 35])`
  begrenzt).
- **Abgelehnte Alternativen (diagnose-only, nie Padding-Eingaben):**
  - **Ressourcen-Untergrenze (`navigation_bar_height`/`_landscape`) + OEM-Guards:** hinterlässt 48 dp
    toten Raum, wenn ein OEM das Fenster über die Leiste setzt und Nuller dispatcht; braucht
    OEM-Reflexion, die keine Messung deckt.
  - **`mandatorySystemGestures`:** im Gesten-Modus gemessen 84 px > Nav 63 px — würde 21 px toten Raum
    addieren.
  - **`tappableElement`:** würde über den Gesten-Inset hinauswachsen.
  - **`currentWindowMetrics.windowInsets`:** displayweit (der Inset, den ein MATCH_PARENT-Fenster hätte)
    — Landscape: Cutout links 136 / Nav rechts 126 gegen dispatchte Nuller → `max` würde die Seiten
    doppelt padden. Wird im Diagnose-Pfad nur bedarfsweise gelesen, wenn der Listener nie feuerte oder
    keinen Boden beitrug (synchroner WMS-Binder-Aufruf auf dem Cold-Start-Main-Thread, #165: 1,1 s bis
    zum ersten Draw — N5), nie als Padding-Quelle.
- **Diagnose (kein neuer Log-Strom):** die deduplizierte `insets`-Zeile trägt zusätzlich
  `ignoreNav=l/r/b` (`insets sdk=… nav=… ignoreNav=… cutout=… base=… applied=…`). Am ersten Draw je
  Show schreibt `onInputViewDrawn()` (nicht `onStartInputView`: dort ist `rootWindowInsets` null, weil
  `mWindow.show()` erst danach läuft — die Repo-Regel `PolishedVoiceInputIME.kt:312–316`) eine
  `insetSources`-Zeile mit allen Kandidaten: dispatchte `navigationBars`, `ignoreNav`, `tappableElement`,
  `mandatorySystemGestures`, `systemGestures`, `displayCutout`, `rootWindowInsets` (`ViewCompat.getRootWindowInsets`,
  gleicher Controller-Wert wie der Dispatch, `InsetsController.java:935–946`; kein zweiter Listener),
  die aufgelösten `navigation_bar_height`/`_landscape`-Werte und die finalen `applied`-Paddings + base.
  `ImeLifecycleTrace` bleibt best-effort, 200-Zeilen-Kappe.
- **Bewusste Risiken / offen:** (N8) `ignoring-visibility` deckt nur „Quelle als unsichtbar gemeldet,
  Frame schneidet das Fenster" — nicht „gleicher Frame, aber zu klein" und nicht „gar kein Dispatch";
  der S23-Trace (`insetSources`) zeigt das. Ist One UIs Tastatur-Leiste höher als der Plattform-Nav-Inset,
  bleibt der Wert zu klein (öffentlicher Befund: HeliBoard #1519, Galaxy S23+, One UI 7, 156 px statt
  AOSP-126) — ein Folge-Fix bräuchte einen gemessenen, bewachten Wert, nicht jetzt geraten. Immersiver
  Modus auf API ≥ 35: `getInsetsIgnoringVisibility` meldet die Leiste auch versteckt → toter Boden
  akzeptiert und in `pitfalls/ime-field.md` dokumentiert.
- **Tests:** `ImeWindowInsetsTest` (+5: ignoring-only 126, Gesten 63+63→63, Landscape-Nuller→base,
  max-nicht-Summe über Cutout/Nav/Ignoring, Idempotenz; 11 gesamt); `ImeInputViewInsetsTest` (+4
  `@Config(sdk = [34, 35])`: Dispatch mit sichtbar 0 / ignoring 126 hebt `paddingBottom`, wiederholter
  Dispatch wächst nicht, Landscape-Nuller lassen base, Basis kehrt zurück; +1 `@Config(sdk = [35])`
  Service-Verdrahtung `Robolectric.buildService` + `onCreateInputView` + `dispatchApplyWindowInsets`
  prüft Padding und Trace; 18 gesamt mit SDK-Bein). API-29/34-Legs bleiben grün.
- **Kein Version-Bump** (Owner-Politik, `decisions/session-lifecycle.md:687`,
  `decisions/ime-field.md:533`); #216 ist ein 1.6.x-Kandidat (`decisions/build-release.md:48/:68`).

## 2026-12-15: #290 — der Feld-Bind gibt Ziffernfelder ab (Zahl/Telefon/Datum)

- **Entscheidung (Owner, 2026-12-15):** Wird die Sprach-Tastatur auf ein Feld gebunden, das
  nur Ziffern aufnimmt (`EditorInfo.inputType` = `TYPE_CLASS_NUMBER`, `TYPE_CLASS_PHONE` oder
  `TYPE_CLASS_DATETIME`, klassifiziert über `TYPE_MASK_CLASS`), gibt sie das Feld
  **automatisch** per `switchInputMethod` an die letzte Tipp-Tastatur ab (`FieldTypePolicy`,
  gepostet aus `onStartInput` über den Main-Looper, ein Wechsel pro Ziffernfeld). Mechanik
  wie der X, aber still und ohne bewussten Balken-Kontakt (kein `markTouched()`): ein
  laufender Take wird mit `cause=number-field` pausiert, nicht gecancelt. **Einbahnig** — der
  Rückweg ist manuell über ein Textfeld; wer im Ziffernfeld auf Polished zurückschaltet,
  wird sofort wieder abgegeben (das **Abprallen** ist die definierte Wirkung).
- **Keine Paket-Ausnahme:** auch die eigenen Zahlen-Settings-Felder (`wrap_width`,
  `app_wrap_width`, `slice_seconds`, `search_percent`, `workbench_fifo_size`) geben ab; danach
  bleibt die Fremd-Tastatur Default, auch im Raw-Feld der Workbench, bis manuell
  zurückgewechselt wird.
- **Kein Ziel ⇒ still:** ohne Tipp-Tastatur bleibt Polished, startet aber nicht:
  `AutoStartPolicy.entryAction` nimmt `fieldAcceptsDictation` (default `true`) und liefert in
  jedem Zustand `NONE`; kein `openKeyboardSettings()` (das darf der X, der Automatismus
  nicht), kein Toast, kein Zeitfenster, kein zweites Flag. `TYPE_NULL`/`0` bleibt diktierbar.
- **Stummer Verlust verhindert (B1):** `fieldReadable()` lautet jetzt
  `editorConnected() && fieldAcceptsDictation` — ein Ziffernfeld ist für die Zustellung
  **nicht** lesbar, weil der `NumberKeyListener` des Feldes Buchstaben aus `commitText`
  herausfiltert. Ein Send auf einem Ziffernfeld hält daher (`holdUnreadableDelivery`, kein
  `requestHideSelf`), und `attemptHeldDelivery` bekommt `readable = false` ⇒ `KEEP`. Ein
  erfolgreicher Wechsel zerstört die Instanz; deren `onDestroy` salvaged ein gehaltenes
  #207-Ergebnis in die Zwischenablage (wie beim X; ein app-scoped Held-Store ist bewusst
  nicht Teil dieses Issues).
- **Abgrenzung:** Dies kehrt die #174/#277-Linie **für den Feld-Bind** um — dort ging es um
  den Post-Send-/Rückweg (Hide statt Wechsel, kein automatisches Zurückschalten).
  `DOMAIN.md` („automatic switch-back … impossible and unwanted") bleibt wahr:
  Weg-Schalten bei Ziffernfeldern ist kein Zurückschalten. Die #277-Aussage „Das X bleibt der
  einzige Weg zur Tipp-Tastatur" und die #174-Zeile „Leaving the voice keyboard is the X's
  job" gelten nur noch für den manuellen/Post-Send-Weg (siehe die Präzisierungs-Notizen dort).
- **Trace:** `onStartInputView` trägt `dictation=blocked|allowed`; je Ziffernfeld eine Zeile
  `numberField switch=<targetId|none> paused=<bool>` in `ime-lifecycle.log`.
- **Pins:** `FieldTypePolicyTest`, `AutoStartPolicyTest` (#290-Fälle),
  `ImeNumberFieldSwitchTest`, `ImeNumberFieldDeliveryTest`.

## 2026-12-13: #287 — der Short-Tap im eigenen Workbench-Raw-Feld tut nichts

- **Entscheidung (Owner, 2026-12-13):** Ist die Sprach-Tastatur bereits auf das
  **Raw-Feld der eigenen Workbench** gebunden, tut der Short-Tap auf
  `ime_workbench_button` **gar nichts** — kein `pauseTake`, kein
  Segment-Schnitt, kein `newEntry()`, kein `resume()`, keine Rückmeldung. Der
  Tap hatte dort nur den #282-Hand-over-Zyklus (Z10) abgefahren, ohne dass der
  Nutzer etwas davon sah: er war schon dort, wo der Knopf hin will. Das
  revidiert die #282-Design-Entscheidung Z10.
- **Bedingung (feldgenau, nicht paketweit):** `packageName == packageName`
  **und** `fieldId == R.id.workbench_raw`, geprüft über
  `currentFieldId()` (EditorInfo zuerst, `boundField` als Fallback).
  `EditorInfo.fieldId` ist die `View.getId()` des editierten Views, das
  Raw-Feld meldet also seine Ressourcen-Id. Ein Feld ohne Id (`fieldId == 0`)
  gilt **nie** als unser Feld — ein nicht zuordenbarer Tap wird nie
  verschluckt. Die Settings-Textfelder der eigenen App bleiben Hand-over: dort
  ist die Workbench nicht vorn, der Tap hat ein Ziel.
- **Was wegfällt:** `EXTRA_RESUME_NOW` ist **gelöscht** (Konstante, Feld,
  Read/`removeExtra`, Resume-Zweig, KDocs) — er existierte nur für „kein Bind
  folgt", und genau dieser Fall ist jetzt der Kurzschluss. Damit ist der
  Workbench-Pfad für eigenes und fremdes Feld identisch: der **Bind** setzt
  fort (`AutoStartPolicy`, PAUSED + gleiches Ziel ⇒ `RESUME`). Präzedenz: der
  #277-Park wurde ebenfalls gelöscht, nicht konserviert.
- **Was bleibt:** der Fremd-App-Hand-over (`pauseTake("workbench-handover")` →
  `EXTRA_CONTINUE_TAKE` → `retargetPause` → Fortsetzung per Bind), der
  #286-Long-Press-Hint, der `disabled`-Zustand in PROCESSING, kein
  `markTouched()` (Z11 — der Hand-over verlegt den Take, er beendet ihn), und
  `AutoStartPolicy`/`ImeStartDecision`/`LlmTargetPolicy` unverändert.
- **Sichtbarkeit:** nur eine `ime-lifecycle.log`-Zeile
  (`workbench-tap own-field state=…`, belegt den Zweig am Gerät), bewusst
  **kein** Toast/Hint — eine Meldung für den erwarteten Fall wäre Lärm.
- **Pins:** `ImeWorkbenchHandoverTest` (11) deckt RECORDING / IDLE / PAUSED im
  eigenen Raw-Feld als No-op ab (kein Intent, kein `cause=`, Zustand und
  Pause-Ziel unverändert) plus zwei Kontrastfälle (eigenes Paket + `stt_token`
  ⇒ Hand-over; eigenes Paket + `fieldId == 0` ⇒ Hand-over);
  `WorkbenchHandoverTest` (8) pinnt, dass der Hand-over den Take **PAUSED**
  lässt und er trotzdem als **ein** Eintrag endet.

## 2026-12-13: #286 — der Long-Press des Workbench-Knopfs zeigt den Hint; der #107-Vertrag ist für diesen Knopf aufgelöst

- **Entscheidung (Owner, Geräte-Verdikt zu #282):** Der obere IME-Knopf
  (`ime_workbench_button`) zeigt auf Long-Press **nur** den #88-Hint-Toast
  (`ime_workbench_hint` = „Workbench — open your dictations") — genau wie der
  Tastatur-Button und die drei anderen unteren Knöpfe. Das ist die
  Owner-Korrektur am einzigen abgelehnten Punkt des #282-Verdikts (10/11
  grün): der Long-Press öffnete die volle Hilfe (`HelpActivity`) und pausierte
  dabei einen laufenden Take (`pauseTake("gear-help")`); beides fällt weg.
- **Mechanik:** `ImeHintPolicy.hintFor` bekam den fünften Zweig
  (`ime_workbench_button -> ime_workbench_hint`), der Knopf steht in der
  `attachPressHint`-Liste (Long-Click zeigt den Toast und konsumiert, der
  `OnTouchListener` blendet ihn beim Abheben aus, Einzel-Tap bleibt
  byte-gleich). Kein `markTouched()`, keine Zustandsänderung — der Take läuft
  durch den Long-Press unverändert weiter.
- **Der #107-Vertrag ist damit für diesen Knopf aufgehoben, nicht für die
  Hilfe:** `HelpActivity` bleibt unangetastet und `exported="false"`; der
  einzige verbleibende Einstieg ist der Help-Chip in Settings → About
  (`SettingsActivity.setupAboutSection`). Siehe die Superseded-Notiz in
  [foundations.md](foundations.md). Nicht neu verhandeln: der Owner hat den
  IME-Einstieg ausdrücklich verworfen („do not re-open").
- **Pins:** `ImeHintPolicyTest` pinnt Mapping **und** Wortlaut des neuen Hints
  (der `isNull()`-Pin des #107-Vertrags ist ersetzt, nicht gelöscht);
  `ImeWorkbenchHandoverTest` pinnt „Long-Press zeigt den Toast und startet
  nichts" sowie „Long-Press während eines Takes pausiert nicht"
  (`state == RECORDING`, keine `cause=`-Zeile, `started` leer).

## 2026-12-12: #283 — die Werkstatt-Familien entstehen, der Owner wählt C (Ablage)

- **Entscheidung (Agent nach den #282-Kriterien, Anlass = Owner-Wunsch nach
  echter Wahl):** Der Owner wollte je Idee **drei Konstruktionen** statt drei
  Strichstärken derselben Form — die Runde-1-Varianten A–E waren ihm zu
  gleichförmig (fünf Papier-Metaphern). Geliefert sind neun Varianten in drei
  Familien: F gekreuzte Werkzeuge, G Schraubstock, H Werkbank von der Seite.
  Nach den Kriterien blieb zunächst A (Notizstapel) aktiv, weil keine der neun
  Kriterium 4 erfüllte: die Workbench *ist* der MRU-Stapel der Diktatseiten,
  Werkzeuge und Möbel benennen die Werkstatt, nicht den Inhalt. **Der Owner
  hat nach der Galerie trotzdem C (Ablage) gewählt (2026-12-12)** — „Ablage
  der Diktate" statt „Stapel" — und das aktive Drawable getauscht. Owner-Wahl
  schlägt die Kriterien; sie ist der Beleg, dass die Galerie die richtige
  Entscheidungsfläche ist.
- **Schwelle für einen Wechsel, dauerhaft:** eine Variante muss bei 24 dp eine
  saubere Ein-Farb-Silhouette mit höchstens einem Hauch Innenzeichnung sein
  und darf mit Send, Pause, Papierkorb, Backspace, Tastatur-X, altem Zahnrad
  und Teilen nicht verwechselbar sein. Die Metapher ist **Owner-Sache**: die
  Kriterien liefern eine Empfehlung, aber „Ablage" (C) und „Stapel" (A) sind
  beide ehrlich — der Owner entscheidet nach der Galerie, nicht der Agent.
- **Konsequenz:** Der Satz lebt als Galerie (`preview.html`, pro Familie eine
  Vergleichsleiste), nicht als Debatte — jede künftige Variante wird dort bei
  24 dp gegen die Verwechslungsreihe gestellt, und der Owner tauscht per
  `cp`-Zeile statt per Diskussion.

## 2026-12-12: #282 — der Workbench-Knopf ersetzt das Zahnrad; ein Take wechselt die App per Pause-Ziel

- **Entscheidung (Owner, Q1 = A):** Der obere IME-Knopf (der alte Zahnrad-Slot)
  öffnet die Workbench, nicht Settings. Läuft ein Take, wird er **übernommen**,
  nicht gesichert und neu gestartet: der IME pausiert ihn (`workbench-handover`),
  `VoiceSessionController.retargetPause(packageName)` hängt das **Pause-Ziel**
  auf die eigene App um (meta-only, kein zweiter Spool-Copy, kein Event), und
  der nächste Bind auf das Workbench-Raw-Feld setzt über `AutoStartPolicy`
  (`PAUSED` + gleiches Ziel ⇒ `RESUME`) fort. Ein Take, ein Eintrag.
- **Bedeutungswandel von `pausePackage`:** Aus „die App, in die diktiert wurde"
  wird im Hand-over-Fall „die App, in die der Take jetzt diktiert" — ehrlich,
  denn das Raw-Feld der Workbench ist das neue Ziel. Folge (bewusst, im Plan
  als Risiko geführt): ein so geparkter Take würde in JEDEM Feld der eigenen
  App fortgesetzt, weil `AutoStartPolicy` nur auf das Paket schaut; das Fenster
  ist klein, weil der Hand-over sofort fortsetzt.
- **`EXTRA_RESUME_NOW` nur im eigenen Feld:** Ist der IME bereits auf unser
  Feld gebunden, kommt kein Bind mehr — dann resümiert die Workbench selbst.
  Im Fremdfeld-Fall setzt der **Bind** fort; ein vorschnelles `resume()` träfe
  `ImeStartDecision.CANCEL` (`RECORDING/PROCESSING` auf anderem Feld).
  **Abgelöst durch #287 (2026-12-13):** im eigenen Raw-Feld gibt es keinen
  Hand-over mehr — der Tap tut nichts; `EXTRA_RESUME_NOW` ist gelöscht.
- **IDLE öffnet ruhend (Q9), Long-Press bleibt Hilfe (Q3), PROCESSING disabled
  (Q8).** Die Workbench konsumiert das Extra ZUERST und prüft dann den
  Live-Zustand (B1) — ein zwischen Tap und `onResume` beendeter Take lässt die
  Seite ruhen. Kein `markTouched()` (Z11): der Hand-over beendet den Take
  nicht, er verlegt ihn.
- **Settings-Zugang:** nur noch Workbench-Kopf (und Settings → About → Hilfe);
  `SettingsActivity` bleibt `exported="false"`. Der Übergabe-Pfad erreicht
  `ImeLeftoverPolicy` nie — auch ein < 7-s-Take wird nicht verworfen (#281).
- **Icon:** vier Füllvarianten einer Familie + eine Kontur-Variante, vom Agenten
  gewählt (variante A, Notizstapel — die Workbench IST der MRU-Stapel); alle in
  `docs/design/ime-workbench-icon/`, Tausch per dokumentiertem `cp`. Kein
  Bildmodell-Lauf (Q6, Kosten abgelehnt).

## 2026-12-12: #277 — Send schließt die Tastatur (Hide, kein IME-Wechsel); der #177-Park fällt

- **Entscheidung (Owner):** nach einem erfolgreichen Send **schließt sich die
  Sprach-Tastatur** — sie ist aus dem Weg, statt wie eine Tipp-Tastatur stehen
  zu bleiben. Mechanismus ist der aus #133: **`requestHideSelf(0)`** am Ende
  des Erfolgspfads, **kein** `switchInputMethod`, **kein** `hideWindow()`. Nur
  das Verstecken, nie das Weiterschalten: die `default_input_method` bleibt
  Polished (#155, `pitfalls/ime-field.md`), der nächste Feld-Tap öffnet sie
  wieder. Das X bleibt der einzige **manuelle** Weg zur Tipp-Tastatur (#175 bleibt in
  Kraft). **[Präzisiert 2026-12-15 durch #290: der Bind auf ein Ziffernfeld gibt
  ebenfalls automatisch an die Tipp-Tastatur ab — für den Feld-Bind, nicht für den
  Post-Send-Weg.]**
- **Unbedingt, keine Einstellung (Owner):** eine Präferenz, die nur den
  entschiedenen Vertrag rückgängig macht, ist die Falle, die #175 schon einmal
  entsorgt hat.
- **Der #177-Post-Send-Park fällt vollständig** — `PostSendParkingPolicy`, das
  IME-Flag `postSendParked`, der `RebindChurn.UiSignature`-Eintrag, der
  Auto-Start-Gate in `requestAutoStart`, die Feldwechsel-/Dismiss-Aufhebung
  und `PostSendParkingPolicyTest`. Mit dem Hide hat der Park keinen Zweck
  mehr: es gibt keine stehende Tastatur, die eine geparkte Leiste zeigen
  könnte. Die leere Leiste (Send tot, ↺ „New take", Timer `0:00`, kein
  Stage-Text) bleibt unverändert — sie ist jetzt einfach „kein Take".
- **Wiedereintritt (F6, Owner: „wir nehmen gleich wieder auf (evtl. resume
  wenn noch begonnenes da ist)")** — der nächste Bind nimmt auf:
  `IDLE` + Berechtigung ⇒ `FRESH_START` (frische Aufnahme, kein ↺-Tipp);
  `PAUSED` **derselben** App ⇒ `RESUME` (Audio hängt an, keine Zeitgrenze);
  `PAUSED` einer **fremden** App ⇒ Leftover-Politik (#217/#233) und eine
  frische Aufnahme. Das ist die unveränderte `AutoStartPolicy`; #277 entfernt
  nur den Gate davor.
- **Die zwei Ausnahmen (Rescue/Hold):** ein **gehaltenes** Ergebnis (#207,
  Feld unlesbar) und ein **Rescue** (#186, partial oder leer) schließen die
  Tastatur **nicht** — die #277-Bedingung bleibt in #333 unverändert (keine
  Verhaltensänderung; Meldungen sind seit #333 Android-System-Toasts und
  überleben ein Hide, eine spätere Vereinfachung wäre ein eigenes Follow-up;
  die frühere eigene Toast-Leiste ist abgelöst durch #333). Der Fehlerpfad hidet
  ebenfalls nie.
- **F5 — die leere Leiste erklärt sich:** entscheidet `onStartInputView`
  `NONE`, **weil** die Mikrofon-Berechtigung fehlt (`IDLE` +
  `!hasMicPermission()`), zeigt die IME **eine** Meldung
  (`R.string.ime_mic_blocked`) — dieselbe Zeile wie der Mikrofon-Abbruch. Bei
  `NONE` aus anderem Grund (RECORDING/PROCESSING) bleibt es still. Keine neue
  String-Ressource, kein Layout-Eingriff.
- **Diagnose:** die neue Trace-Zeile `postSend hide chars=… partial=…` bzw.
  `postSend keep inserted=… messages=…`; auf dem Gerät liest man danach
  `onStartInputView … action=FRESH_START|RESUME`.
- **NO version bump (Owner-Policy).**

## 2026-12-01: #232 — die Blink-Designentscheidung des Owners: ALPHA, ausschließlich — und das kräftige Rot bleibt

- **Choice**: (`8835a6f`) der Owner stellte die Designentscheidung explizit: „Bis dato wurde das Blinken ausschließlich durch die Veränderung von Alpha-Werten erzeugt. Das ist eine Designentscheidung, die muss festgehalten und befolgt werden." Der #232-Farbwellen-Exkurs (zwei deckende Rots gemischt) ist REVOKDIERT — `PulseAlphaPolicy` (mit `target()`: RECORDING → Breath-Alpha, sonst FULL) und der Alpha-Puls 0,3↔1,0 sind 1:1 zurück, gescoped auf die Aktionsleiste; `PulseColorPolicy` ist wieder die reine Zustands-Schaltentscheidung (statisch rot im RECORDING); die Wellen-Farben (`recording_pulse_red_bright`/`_dark`) sind gelöscht, die Palette trägt wieder EIN `recording_pulse_red` — hell `#D50000`, nacht `#FF1744` (Owner: „Solange das kräftige Rot bleibt, bin ich glücklich"). Die Regel steht in CONVENTIONS.md („The blink rule").
- **Reason**: der Farbverlauf war am Gerät als „nicht einmal die unterste Leiste blinkt" unlesbar — der Alpha-Puls erzeugt den sichtbaren Helligkeitswechsel, die Farbe bleibt statisch. Zwei getrennte Designentscheidungen des Owners, die NICHT vermengt werden dürfen: (1) Mechanik = Alpha; (2) Farbe = kräftiges Rot (das Nacht-`#FF8A80` WAR das „Rosa").
- **Tradeoff**: im HELL-Modus mischt der Alpha-Tiefpunkt (0,3) das Rot über den weißen Balken zu blassem Rot — das ist der Preis der Alpha-Mechanik; am Gerät prüfen, der Stellhebel dafür ist `BREATH_FLOOR` (nie der Mechanismus).
- **Verification**: Suite forced grün (`test lintDebug --rerun-tasks`), Lint 0, Release-Compile warnungsfrei; Release `8835a6f` auf dem A03 (`R7SRB06XF5K`) installiert; OnePlus + Pixel pending (nicht mehr an USB). Pins: `ImeBlinkScopeTest` (Alpha-Puls: Tiefpunkt 0,3/Statik der Farbe, Config-Leise ruhig, Mitschrift neutral, Pause pinnt alles), `PulseAlphaPolicyTest` (target + Sine, wiederhergestellt), `PulseColorPolicyTest` (statische Schaltentscheidung, Wellen-Tests gelöscht).
- **Scope abgelöst 2026-12-19 durch #304:** die Mechanik (Alpha-sine, kräftiges Rot) bleibt; der Scope ist jetzt nur der Innenkreis des Pause-Knopfs (statischer Ring, Leiste durchgehend neutral) — siehe #304-Eintrag oben.

## 2026-12-01: #232 — IME-Redesign: die Vorschau ganz oben (wachsen + scrollen), nur die Aktionsleiste blinkt — und der Blink ist ein Farbverlauf, kein Alpha

- **Choice**: (`d9b10e7`) drei Einheiten in einem Commit. **(a) Layout:** die Mitschrift (`dictation_transcript`) sitzt GANZ OBEN im Balken — über der Config-Leiste (`ime_row_top`), die über der Aktionsleiste bleibt; der Toast-Strip (#222) bleibt temporäres erstes Kind (abgelöst durch #333). **(b) Wachsen + scrollen:** der TextView verliert `maxLines`/`ellipsize` und liegt in der neuen `service/MaxHeightScrollView` (die Plattform-`ScrollView` hat KEIN `setMaxHeight` — das gehört `ProgressBar`); das Cap = **halb des restlich verfügbaren Bildschirmplatzes** (`ImeTranscriptHeightPolicy.maxHeight(displayHeight, fixedRows)`, rein), die fixen Zeilen werden **on demand gemessen** (intrinsische Höhen — kein Rennen mit dem ersten Layout-Pass bei First-Show/Restore/Rotation), `fadeScrollbars=false` + permanenter Daumen-Drawable (`ime_scrollbar_thumb`), Auto-Scroll zum neuesten Ende über einen **Layout-Change-Listener** am TextView (deterministisch nach dem Wachstums-Layout — ein `post` kann veraltete Höhen lesen; `scrollTo` clampt). **(c) Blink-Umfang:** NUR die Aktionsleiste blinkt; Config-Leiste und Mitschrift sind im RECORDING statisch rot, volle Deckkraft; PAUSED pinnt ALLES neutral (#213-Fortschreibung, Owner-Entscheidung). **Der Blink-Mechanismus selbst ist seit dem Owner-Einspruch (2026-12-01, `8835a6f`) wieder der Alpha-Puls** — siehe den darüberstehenden Entscheidungs-Eintrag; der Farbwellen-Teil dieses Eintrags ist ersetzt. Palette: hell `#D50000`, nacht `#FF1744`; das Nacht-„Rosa" `#FF8A80` ist GELÖSCHT.
- **Reason**: Owner-Befunde nach der ersten Live-Erfahrung mit der #229-Mitschrift: (1) die Vorschau gehört nach oben und soll mitwachsen, mit Scrollbalken, wenn der Platz zu Ende ist; (2) die Config-Leiste soll ruhig bleiben wie die Vorschau — nur die Action-Buttons blinken; (3) das blinkende Rot stellte sich am Gerät als „grausliches Rosa" dar — zwei Quellen, beide tot: das Nacht-Puls-Rot WAR `#FF8A80`, und der Alpha-Blink mischte das Hell-Rot bei Alpha 0,3 über den weißen Balken zu Rosa. Deckende Farbverläufe machen Rosa strukturell unmöglich.
- **Tradeoff**: die Trennstriche bleiben neutral (ein 30 %-Alpha-Rot über Weiß WÄRE die Rosa-Haarlinie, die der Owner hasst). Der Spinner-Text-Farb-Toggle ist best-effort (ein Adapter-Rebind verliert die Farbe bis zum nächsten Breath-Frame). Robolectric kann keine realen Texthöhen messen (siehe `pitfalls/testing.md`) — die Scroll-Clamp-Pins fahren synthetische Kinder mit fester `onMeasure`-Höhe, das Cap-Arithmetik-Pin liest `maxHeightPx` direkt.
- **Verification**: Suite forced grün (`test lintDebug --rerun-tasks`, 0 Failures), Lint 0, Release-Compile warnungsfrei; Release auf dem A03 (`R7SRB06XF5K`) installiert („Installed on 1 device."). Neue Pins: `ImeBlinkScopeTest` (3: Farbwelle ohne Transparenz, Config-Leiste ruhig, Pause pinnt neutral), `MaxHeightScrollViewTest` (3: Clamp hält das Kind ungebunden), `ImeTranscriptHeightPolicyTest` (3), +3 `ImeTranscriptTest` (Reihenfolge oben, Cap-Arithmetik, Ende-Scroll), `PulseColorPolicyTest` +4 (Welle zwischen den Rots, nie ein Transparenz-Mix), `PulseLevelPolicyTest` (blinkAlpha geerbt).
- **Owner-Check (offen, Liste im Issue)**: Reihenfolge oben; Wachstum bis ~halber freier Platz; dann Scrollen mit sichtbarem Balken und Ende-Auto-Scroll; Config-Leiste statisch rot, nur die 5 Buttons blinken; auch am Blink-Tiefpunkt sattes Rot (nachts wie tags); Pause → völlig rotfrei; Feld bleibt bis Send leer; Power-Taste während des Diktats → 30 s → Timer weitergelaufen, Zwischentexte da (der Mikrofon-FGS trägt das Diktat über Standby — bewusst KEIN Code).

## 2026-11-29: #231 — Vertrag C, Welle 3: der kontrollierte Rückbau — die Composing-Maschinerie ist entfernt

- **Choice**: der kontrollierte Rückbau der Composing-Maschinerie, gelöscht samt Tests (`320694f`): `service/LivePreview.kt` komplett (`LivePreview`, `LivePreviewReconcile`, `LivePreviewTerminal`, `StreamOutcome`), `reconcileLivePreviewAtBind` / `attemptRecomposeAtBind` / `abandonLivePreview` samt Selection-Restore-für-Preview (B/K-Fingerabdruck-Logik), der Display-Tick-Composing-Pfad (`handleDisplayChanged` schreibt nur mehr die #229-Mitschrift), die Terminal-Klassifikation samt `insertResultText`-Verzweigung (die `COMMITTED_BY_APP`/`SUFFIX_APPENDED`/`MISMATCH`-Toasts `ime_raw_kept`/`ime_polished_copied`/`ime_stream_incomplete` und die Strings sind weg), `logStreamAppend` (+ `InsertionReason.STREAM`), die `insertion.json`-Preview-Felder (`streamed`, `streamOutcome`, `streamAborted`, `reconciled`, `selectionUnreadable`) — `logInsertion` selbst und die übrigen Felder bleiben —, die `Event.Completed`-Felder `streamed`/`streamOutcome`, `VoiceSessionController.livePreview` (Feld + `begin`/`onFragments`/`end`), `selectionSnapshot`/`selectionCaptured`, den inert gewordenen `SettingsStore.imeLivePreview`-Wrapper samt Key-Konstante (kein Leser mehr; der gespeicherte Pref-Key bleibt inert — Präzedenz #175). Tests: `ImeLivePreviewTest`, `LivePreviewPolicyTest` gelöscht; die drei `handleCompletedSuccess`-Suiten (`ImeCompletedHandoverTest`, `ImePauseEntryTest`, `ImeNoTakeBarTest`) pinnen jetzt `fieldReadable() == true` (die lesbare Welt), `ImeHeldDeliveryTest` pinnt die unlesbare Welt — das Lesbarkeits-Gate ist jetzt der EINE Terminal-Pfad: **Send → Feld lesbar ⇒ `insertResultText` (`commitWithSpacing`), Feld unlesbar ⇒ Held Delivery (#207)** — der Held-Delivery-Schutz gilt jetzt für jeden Send, nicht nur für Preview-Sessions. `EditorPort`/`InputConnectionEditorPort` bleiben laut Bleiben-Liste unangetasst (Test-Seam; `ImeTranscriptTest` pinnt über den Port `composingWrites == 0` — `setComposingText` hat keinen Produktions-Aufrufer mehr). Die Mitschrift (#229) bleibt unangetastet: `Event.DisplayChanged` füttert die Leiste weiter über das eigenständige `transcriptEnabled`-Gate (#230).
- **Reason**: der Endzustand des Epics #227. Die Zeitfenster-Begründung (#230) trägt den Rückbau: die Composing-Region ist **wortskaliert** (Lebensdauer des aktuell formulierten Worts), das #205-Fenster hielt sie 3–4 Größenordnungen länger offen als designt. Die AOSP-Belege machen den Rückbau endgültig: IME-seitiges `closeConnection()` ist ein **No-Op** — die IME kann die Composition am Feldende nicht verhindern; der Teardown-Commit läuft **client-seitig** über `finishComposingText` (AOSP-Default bei jedem `onFinishInput`); und **kein Flag existiert**, das dieses Verhalten abschalten könnte — Plattform-Philosophie, nicht Bug. Eine Maschinerie, die einen Sekunden-Kanal über Minuten offen hält und gegen einen nicht abschaltbaren Plattform-Commit verteidigen muss, ist strukturell falsch am Feld — die display-only-Fläche ist die #229-Mitschrift in der Leiste.
- **Tradeoff**: der Lesbarkeits-Check deckt jetzt jeden Send (auch den alten `DISABLED`-Pfad ohne Feld-Prüfung) — ein unlesbares Feld hält das Ergebnis statt es still zu verwerfen, d. h. für die Tests musste die lesbare Welt explizit gepinnt werden (`fieldReadable() = true` in drei Suiten). Der inerte `ime_live_preview`-Pref alter Instanzen bleibt ohne Wirkung in den SharedPreferences liegen (#175-Präzedenz). Der brittle 3-Toast-Count in `ImeHeldDeliveryTest` (er codierte die Reshow-Chain-Timing-Artefakt der alten Maschinerie) wurde auf die Substanz reduziert: Clipboard + neuester Toast-Text — kein exakter Scheduler-Count mehr.
- **Verification**: Suite forced grün (`:app:test :core:test --rerun-tasks`, 1160 Tests, 0 Failures), `lintDebug` grün; `grep -rn "livePreview" app/src/main core/src/main` → NO MATCHES; `grep -rn "setComposingText" app/src/main core/src/main` → genau 2 Treffer in `EditorPort.kt` (der geschützte Seam, kein Aufrufer); Release `320694f` gepusht, Geräte-Install pending (kein Gerät an USB).
- **Owner-Check (offen)**: Diktat in Markor → das Feld bleibt LEER, nur die Mitschrift in der Leiste wächst; Send → der Text landet sofort final im Feld; ⌫/Mistkübel löschen sofort.

## 2026-11-29: #230 — Vertrag C, Welle 2: Send ist der einzige Commit (`ime_live_preview` Default OFF), die Mitschrift kriegt ein eigenes Gate

- **Choice**: (a) `SettingsStore.imeLivePreview` fällt auf **Default OFF** — eine frische Installation schreibt NIE in die Composing-Region; der Terminal-Pfad ist byte-identisch zur Welt vor #205 (`before == null` → Fallback → `commitWithSpacing` → `InsertionSpacingPolicy` → `commitText`). Der Advanced-Checkbox-Eintrag für die Feld-Vorschau ist GELÖSCHT (ersetzt durch den Mitschrift-Schalter `ime_transcript` aus #229); der Pref-Key `ime_live_preview` bleibt inert bestehen (#175-Präzedenz, keine Migration) — nur ein Alt-Install mit stale Pref kann die Vorschau noch einschalten. Die Clear-/Reconcile-Maschinerie (#205: `abandonLivePreview`, `reconcileLivePreviewAtBind`, `attemptRecomposeAtBind`) bleibt im Code, läuft mit OFF aber nie — das Löschen ist Welle 3. (b) **Die Mitschrift wird entkoppelt**: der Controller hält das neue Feld `transcriptEnabled` (`!shared && settings.imeTranscript`, am selben Sessionstart-Seam gelesen wie `livePreview.begin(...)`), und beide Transkript-Gates im IME (`updateTranscript`, `applyUiState`-Sichtbarkeit) hängen daran statt an `livePreview.enabled`. Damit überlebt die Mitschrift (Default `ime_transcript` = AN) den Default-Wechsel der Vorschau; der Kill-Switch wird wie #205 D1 einmal pro Session gelesen (nicht mehr pro Tick).
- **Reason**: Der Owner-Beschluss zum Epic #227: die Composing-Region ist **wortskaliert** (Sekunden-Lebensdauer), unser #205-Fenster hielt sie über Minuten offen — 3–4 Größenordnungen jenseits des Designpunkts. Welle 2 schaltet sie still, Welle 3 entfernt sie. Der AOSP-Vertrag bleibt die Begründung: Composing ist für das aktuell formulierte Wort, nicht für ein wachsendes Diktat; die #229-Mitschrift in der Leiste ist die display-only-Ersatzfläche, die Send-commit-Fluss (#207 held delivery) bleibt unverändert.
- **Tradeoff**: Der Transkript-Kill-Switch greift erst mit der NÄCHSTEN Session (Read-once- statt Read-per-Tick-Semantik) — bewusst, spiegelt das #205-D1-Muster. Eine restored Take zeigt weiterhin keine Mitschrift (#229-Kopplung, Welle 3 entscheidet das Endverhalten). Die ⌫-Kollision verschwindet automatisch (deleteSurroundingText trifft nur echten Text).
- **Verification**: Suite forced grün (`:app:test :core:test --rerun-tasks`, 903 `:app`-Tests), `lintDebug` grün, Release auf dem Pixel 10a (`68251JEA307489`); OnePlus + A03 nicht angeschlossen — Reinstall-Pending. Pins: `imeLivePreview defaults to off - Send is the only commit`, `the transcript survives the live-preview default off` (Mitschrift wächst, `composingWrites == 0`), `the IME's own session opens the transcript gate with the preview off` (Controller-Ebene).
- **Owner-Check (offen)**: Diktat in Markor → Feld bleibt leer → Send → GENAU der polierte Text liegt einmalig im Feld.

## 2026-11-25: #205 — die Live-Vorschau ist implementiert (eine Abweichung von der Entscheidungstabelle)

Die Owner-Entscheidungen D1–D6 stehen unverändert; umgesetzt sind sie in
`service/LivePreview.kt` (app-weiter Zustand + die reinen Policy-Objekte),
`service/EditorPort.kt` (die Editor-Naht) und der IME. Eine Stelle der
D3-Tabelle war **nicht eindeutig** und wurde zugunsten der Invariante 5
(„nie ein Duplikat") aufgelöst:

- **Entscheidung: beim Bind bedeutet `B + P` „committetes Präfix K = P", nicht
  „Composition hat überlebt".** `setComposingText` **ersetzt** die
  Composing-Region; sind `B + P` im Feld und P bereits committet, würde ein
  erneutes Senden von P das Feld verdoppeln. Die Plattform committet bei jedem
  Feldende (`onFinishInput` → `finishComposingText`), also ist K = P der
  Normalfall eines Rebinds (D3 sagt das selbst). Die Tabellenzeile
  „`B + P` ⇒ resend" gilt für den **Tick auf der lebenden Verbindung**, wo
  `B + K + sent` das Ersetzen der Region erlaubt; beim Bind wird sie nie
  ausgeführt. Folge: Ein Diktat, das eine Rotation überlebt, endet raw
  vollständig (`SUFFIX_APPENDED` bzw. `COMMITTED_BY_APP`) mit Q in der
  Zwischenablage — genau der Owner-Satz „roh oder poliert, egal; vollständig
  ist die Anforderung".
- **Entscheidung: B beim ersten Append um die Selektion kürzen.** Der erste
  Compose-Schreibvorgang ersetzt die Selektion; ohne die Kürzung enthielte B
  den markierten Text und der Restore-Guard (`Fenster == B`) könnte nach dem
  Löschen der Composition nie passen.
- **Entscheidung: ein Tick mit unlesbarem Fenster bricht nur die ANZEIGE ab**
  (`streamAborted`); die Lieferung entscheidet der Terminal-Schritt. Ein
  unlesbares Feld am Terminal ist `MISMATCH` (nichts einfügen, Q ins
  Clipboard), ein nie geschriebenes Feld `UNREADABLE` (heutiger Pfad).

## 2026-11-25: #205 — die Live-Vorschau ist entschieden (ersetzt #190)

#190 wurde als *superseded* geschlossen; alle Owner-Entscheidungen stehen in
#205 als D1–D6. Was sich gegenüber dem #190-Entwurf geändert hat:

- **Anzeigetakt statt „Kadenz“**: ein Sprung pro fertigem Fragment. Keine
  zusätzlichen STT-/LLM-Requests, keine zweite Anzeige-Kadenz, keine verkürzte
  Produktions-Slice, kein Streaming-STT. Gemessen 20 s (gregor/ogg), 137 s
  (GROQ); Bootstrap 21 s, Untergrenze `8 s/(1−p)` ≈ 11 s. Ein Diktat kürzer als
  eine Slice zeigt nichts — akzeptiert.
- **Rotation = NavBar-Schließen**: ein Mechanismus. Die Plattform committet beim
  Field-Ende (`onFinishInput` → `finishComposingText`), K ist damit der
  Normalfall. Reconciliation beim Bind gegen die Fensterprobe (`B+P` / nur `B` /
  `B+K`); **verifiziertes** Wiederaufsetzen ist erlaubt — die frühere
  Invariante 4 („nie wieder komponieren“) gilt nur noch unverifiziert.
- **Streaming-Zustand app-weit** (neben dem Controller): nach einem
  IME-Instanz-Tod kommt `Completed(redelivered = true)` an eine Instanz ohne
  Gedächtnis; ein instanzgebundener Zustand machte den blinden Insert in ein
  K-Feld zum verbotenen Duplikat (Invariante 5).
- **Terminal-Kaskade E → B → A** für `0 < K < P`: Anzeige fortsetzen, sonst
  Roh-Suffix anhängen (Cursor-Verifikation, Marker gestrippt), sonst nichts +
  Clipboard. Nie löschen; **Invariante 2** ist auf den Streaming-Pfad
  eingegrenzt (Löschen nur als ausdrückliche Nutzeraktion).
- **Invariante 1** gilt „auf der Verbindung, die gestreamt hat“; **I6** keine
  Zusatzkosten; **I7** Marker und Zwischentext sind nie Liefertext.
- **Neue Naht `EditorPort`**: es gibt keinen Fake-`InputConnection`, und
  `insertResultText` liegt über dem Commit — ohne diese Naht ist die
  Composing-Seite nicht testbar.
- Unterlage: `docs/design/190-live-vorschau-begriffe.pdf` (9 Seiten, `a9ef070`);
  wird um die Kadenz-Sektion und diese Entscheidungen ergänzt.

## 2026-11-22/23: #190 — die Zwischenanzeige läuft über die Composing-Region, der Endzustand bleibt #116 Option C

Das Diktat soll im Zielfeld wachsen, während transkribiert wird — und nach Send
soll das Feld aussehen wie heute. Beides zusammen ist nur eine Anzeige-Frage:
`setComposingText` (bisher an keiner Stelle im Repo) ist der einzige Kanal, den
die IME besitzt und der kein Input des Clients ist. Der Richtungswechsel gegen
#116 Option C ist gewollt — aber nur für die ANZEIGE; der Endzustand bleibt
Option C. Sechs Punkte (Q1–Q6) hat der Owner am 2026-11-23 einzeln entschieden.

- **Composing statt Commit — nie ein Rewrite, und immer EINE Region.**
  `setComposingText` ERSETZT die Composing-Region; es gibt kein „append to
  composition". Also trägt eine einzige Region den ganzen Zwischentext, und jeder
  Fragment-Append sendet ihn komplett neu (ein paar KB IPC, irrelevant). Das
  Event trägt deshalb den gejointen, echo-getrimmten Snapshot (`snapshot()`),
  keinen Delta — sonst stünden Seam-Duplikate auf dem Schirm, die der Endtext
  nicht hat. Am Send wird die Region VERWORFEN (`setComposingText("", 1)`),
  danach läuft der heutige Pfad unverändert: `commitWithSpacing(polished)` →
  `InsertionSpacingPolicy` → `commitText`. `deleteSurroundingText` auf
  committetem Text bleibt verboten — das war der eigentliche #116-Felsen
  (Selection-State, Auto-Edits, fremde Compose-Regions).
- **Der Terminal-Pfad ist eingefroren.** Jedes Ergebnis, das heute nichts
  einfügt, räumt die Composing-Region und fügt nichts ein: X/Cancel
  (#113-Salvage bleibt Clipboard), **Flush (#86)** (dessen Audio bewusst
  verworfen wird — die Zwischenanzeige muss mit ihm verschwinden), STT-Fehler,
  geparktes PAUSED, AUTH/BUDGET/OFFLINE-Latch. #118 Phase B bleibt unberührt:
  Streaming kann nicht ändern, was landet.
- **Auswahl am Sessionstart (#190/Q1):** Snapshot via
  `getSelectedText(GET_TEXT_WITH_STYLES)` + Range, VOR dem ersten Append.
  Non-null ⇒ bei jedem nicht-liefernden Ausgang zurückschreiben
  (`setComposingText(snapshot)` → `finishComposingText()` → `setSelection`) —
  ein committeter Edit plus Re-Selektion (TextWatcher, Undo, Markor dirty;
  Styles nur so weit, wie der Editor spanned commits annimmt). Restore nur, wenn
  das Before-Window noch passt, sonst Snapshot in die Zwischenablage +
  `ime_selection_restore_failed`. **`null` ⇒ trotzdem streamen**, ohne Snapshot,
  ohne Restore, ohne Toast (`selectionUnreadable`): die API kann „keine Auswahl"
  nicht von „sage ich nicht" unterscheiden, und der Owner will die Anzeige lieber
  als die Daten. „Nichts wird committet und später ersetzt" gilt damit nur noch
  für den SENDE-Pfad; ein Cancel ist in solchen Apps bewusst verlustbehaftet.
- **Guard = Before-Window (#190/Q3).** `getTextBeforeCursor(n)` über den ganzen
  Zwischentext ist nicht implementierbar (Kosten, Capps, `null`) — verglichen
  wird ein ~64-Zeichen-Fenster gegen das beim ersten Append gemerkte
  Before-Window plus Schwanz des Zwischentexts. Der ERSTE Fehlschlag stoppt nur
  das Appenden (`streamAborted`), er entscheidet NICHT die Lieferung; Autorität
  ist der Terminal-Check nach dem Verwerfen (Fenster muss wieder exakt das
  Before-Window sein — der Vergleich gegen das Before-Window statt gegen
  „unseren Text" verhindert den False Positive, wenn das Diktat mit denselben
  Wörtern endet, die davor stehen). Ist das Feld von Anfang an nicht lesbar, wird
  gar nicht gestreamt (heutiger Pfad, blinder Commit) — nie in ein Feld
  schreiben, das man nicht lesen kann.
- **Drei Terminal-Ausgänge (#190/Q4), nicht zwei.** (a) Fenster = Before-Window ⇒
  polierten Text über den heutigen Pfad einfügen (`CLEARED`). (b) Das Feld endet
  mit unserem Zwischentext ⇒ der Client hat ihn als committeten Text behalten —
  Rotation/Rebind, Fokusverlust (das Committen einer Composition ist der
  Plattform-Vertrag, kein App-Fehler) oder ein Editor, der `setComposingText` wie
  `commitText` behandelt. Dann NICHTS einfügen, den polierten Text in die
  Zwischenablage und Toast `ime_raw_kept` („Raw text kept — polished version
  copied"): der Text ist da, nur roh — die Owner-Regel „roh oder poliert, egal"
  ist erfüllt, kein Duplikat (`COMMITTED_BY_APP`). (c) Alles andere ⇒ nichts
  einfügen, Zwischenablage + `ime_polished_copied` (`MISMATCH`). Die
  #118-Taxonomie (`LIVE`/`REDELIVERED`/`RAW_RESCUE_PARTIAL`) bleibt unangetastet;
  der Terminal-Record bekommt additiv `streamed`/`streamOutcome`.
- **`<pending>` für ein endgültig gescheitertes Fragment (#190/Q5).** Ein
  Fragment-Fehlschlag ist NICHT session-fatal (nur AUTH/BUDGET/OFFLINE latchen),
  spätere Fragmente transkribieren weiter — das Loch entsteht also schon während
  der Aufnahme, nicht erst beim Drain. Anzeige: ein `<pending>` pro
  zusammenhängender Lücke, **nur im Anzeige-Join** (nie in `Drained.text`, nie im
  gelieferten Text); bei `COMMITTED_BY_APP` bleibt es als ehrliche Spur im Feld.
  Stirbt der IME-Prozess, bleibt der Zwischentext im Client stehen — akzeptiert,
  kein Bug (besser als ein leeres Feld; das Audio liegt im #152-Journal).
- **Rotation setzt keine Composition wieder auf — und der Client darf den Text
  behalten.** Der Span stirbt mit dem Input-View; ein Wiederaufbau wäre eine
  zweite Wahrheit über Text, den niemand committet hat. Der Client kann das Feld
  inklusive unseres Zwischentexts sichern und wiederherstellen (Plattform, kein
  Fehler) — dann landet er als committeter Rohtext im Feld, der Terminal-Check
  erkennt (b) und legt die polierte Fassung in die Zwischenablage. Zugestanden:
  ein Rotationsdiktat endet damit roh im Feld statt poliert wie heute; repariert
  wird das NICHT durch Löschen des wiederhergestellten Texts.
- **Kill-Switch (#190/Q6):** Settings-Toggle „Live preview in the text field"
  (`SettingsStore.imeLivePreview`, Key `ime_live_preview`, Default AN), gelesen
  am Sessionstart. AUS ⇒ null Composing-Schreibzugriffe, byte-identisch zu heute.
  Das ist der einzige Ausweg für einen Client, der den Zwischentext sofort
  committet (sonst landet der polierte Text nur in der Zwischenablage) — bewusst
  KEINE Package-Blacklist, keine Heuristik, kein Kompatibilitätsmodus.
- **Der Owner hat die Nebenwirkungen akzeptiert:** in einem plain `EditText`
  (Markor, Settings-Felder) ist der Zwischentext voraussichtlich unterstrichen,
  `TextWatcher` feuern pro Fragment (Drafts, Markor dirty), App-Autocomplete und
  Spell-Check sehen Composing-Wörter, und ein App-Send mitten im Diktat kann den
  rohen Zwischentext verschicken. „Exakt wie heute" gilt für **Feldinhalt und
  Cursor nach Send**, nicht für die Event-Historie der App.
- **Verworfen:** eine reine Bar-Vorschau ohne Feld-Schreibzugriff (das
  risikofreie Gegenmodell — der Wunsch ist, die App füllen zu sehen); jede
  satzweise oder pro-Fragment-Politur (#116-Entscheid: EIN Full-Context-Pass);
  Partial Results auf der `RecognitionService`-Fläche (Gboard-Mikro, API 31+ —
  eigene Fläche, eigenes Issue; `partialResults` ist heute unbenutzt); jeder
  Per-App-Workaround (Package-Blacklist über `EditorInfo.packageName` wäre
  technisch möglich und ist abgelehnt).
- **Beschlossen, nicht gebaut:** die Umsetzung steht hinter #188, #191, #156 und
  den offenen Owner-Gerätechecks. Ein Issue, kein Epic — der Scope, der es zum
  „big rock" machte, ist explizit weggefallen.

## 2026-11-19: #175 — the exit decides the keyboard; `switchBackAfterSend` is gone; the Workbench/IME boundary clarified

**[abgelöst durch #277 — nur die SEND-Hälfte: Send schließt die Tastatur
jetzt per `requestHideSelf(0)`. Der X-/Gear-Vertrag und die Begründung gegen
das Setting bleiben in Kraft.]**

- **The contract (owner decision):** **Send** ⇒ Polished stays the default IME
  (#174 delivers the mechanism). **X** ⇒ the previous typing keyboard comes
  back, exactly as before (#155): pause a running take, resolve the last-used
  keyboard with `SwitchTargetPolicy`, `switchInputMethod`; no target or an
  ineffective switch ⇒ `openKeyboardSettings()`. **Gear** ⇒ typing keyboard +
  Settings, unchanged and deliberate (2026-09-07 #72): Settings' EditTexts
  cannot be filled by a voice IME, and no app can switch itself back
  afterwards with public APIs.
- **Why the setting died instead of being kept as an override:** with Send
  never switching, `switchBackAfterSend` had exactly one remaining effect —
  resurrecting the behaviour #174 removes. A preference that can only undo a
  decided contract is a trap for the next reader.
- **No prefs migration.** The key simply stops being read; a stale
  `switch_back_after_send` boolean in SharedPreferences is inert. (Removing it
  would need a write on every startup for a value nothing consumes.)
- **Removed:** `SettingsStore.switchBackAfterSend` + its key, the Settings
  checkbox and its hint (`activity_settings.xml`), both strings, the load/save
  pair in `SettingsActivity`, and the two `SettingsStoreTest` cases.
  `README.md` and `docs/help.html` now state the contract; the help gains a
  "Send and the keyboard" section and names the gear exception explicitly.
- **#166 boundary clarified on the owner's wording** — "die Workbench ist
  einfach ein Textmanager, die IME bleibt eine Tastatureingabe, und die
  scheinbare Verletzung ist keine": nothing forces the IME into the
  Workbench. Entering the Workbench while another keyboard is active starts
  no dictation — by design. The user dictates with that keyboard's mic key,
  which calls our delegated `RecognitionService` (enabled from API 31,
  `values-v31/bools.xml`) into the focused field; `callerPackage` still forces
  raw inside our own app (#168), and since #176 nothing polishes a Workbench
  dictation automatically — it stays raw until a polish button is tapped
  (#178). No
  `privateImeOptions` protocol, no Activity-hosted recording bar — both were
  evaluated and rejected as unnecessary machinery.
- **Also confirmed (no code change):** the IME inserts exactly ONCE, with the
  finished (already polished) text — #116 option C, recorded 2026-10-07. There
  is no fragment-by-fragment insertion into the field and therefore no
  "replace the raw text with the polished text" step to build; the fragment
  progress is visible only in the stage line.
- **NO version bump (owner policy).**

## 2026-11-19: #174 — Send behaves like a normal keyboard: the voice keyboard stays, nothing switches, nothing hides

**[abgelöst durch #277: Send schließt die Tastatur (`requestHideSelf(0)`),
ohne den IME zu wechseln. „Nothing hides" gilt nicht mehr; „nothing switches"
bleibt.]**

Owner report: "eine normale Tastatur wird ausgeblendet, wenn ich im
Navigationsmenü die Pfeiltaste nach unten drücke … unsere Tastatur sollte
genauso arbeiten." **This entry supersedes #133's automatic post-send switch
and the `requestHideSelf(0)` that closed that path.**

- **What happens on a successful send:** the finished (already polished, #116
  option C) text is committed ONCE via `insertResultText` → `commitWithSpacing`,
  the app-usage learning runs, and that is all. No `switchInputMethod`, no
  `requestHideSelf(0)`, no policy object.
- **Why the policy is gone rather than inverted:** the old
  `PostSendSwitchPolicy.decide(autoSwitch, target)` existed only to choose
  between SWITCH and HIDE_ONLY. With both arms removed there is no decision
  left; a policy object that always returns the same answer is noise.
- **Hiding is the platform's contract.** The navigation-bar down arrow / Back
  dismisses the input view; because the *default* IME was never touched, the
  next focus opens Polished again. That is exactly the typing-keyboard
  behaviour the owner asked for, and it makes the "always Polished next after
  Send" rule (#175) true by construction. Only `switchInputMethod` changes the
  default IME; `requestHideSelf` never did (PITFALLS, #155).
- **Leaving the voice keyboard is the X's job** (#155, contract in #175):
  pause a running take, resolve the last-used typing keyboard, switch. The
  gear keeps its documented switch (DECISIONS 2026-09-07 #72): Settings'
  EditTexts cannot be filled by a voice IME, and an automatic return is
  impossible with public APIs. **[Präzisiert 2026-12-15 durch #290: seit #290
  gibt auch der Bind auf ein Ziffernfeld (Zahl/Telefon/Datum) automatisch an die
  Tipp-Tastatur ab — der Satz meint den Post-Send-/Rückweg und den manuellen
  Weg, nicht den Feld-Bind.]**
- **Testability change:** the class is `open` and the success path is
  `internal fun handleCompletedSuccess(text, event)` with the single insertion
  point factored out as `internal open fun insertResultText(text)`.
  `ImeCompletedHandoverTest` (Robolectric) subclasses the service, records
  `switchInputMethod`/`requestHideSelf`/`insertResultText`, and pins: one
  insert, zero switches, zero hides — for the live and the redelivered
  (`pendingResult`) path alike. The seam exists for the recording subclass
  only; there is no production caller besides `onEvent`.
- **Unchanged on purpose:** the failure path (toast + PAUSED parking, the
  keyboard stays), rotation/`onFinishInputView` pause, the `onDestroy` state
  matrix, and #138's consume-once guard — that guard protects every *other*
  teardown (rotation, process death, a later X), not just the removed switch.
- **NO version bump (owner policy).**

## 2026-11-13/14: #161–#164 — the app owns its text palette, and only our own palette is gated

> **Abgelöst durch #314 (2026-12-21, „Farben gehören dem Betriebssystem"):** die eigene
> Textpalette, die Selektoren und die WCAG-Gates sind gelöscht; die Tastatur trägt das
> App-Theme und erbt die Systemfarben. Siehe den #314-Eintrag unten und
> `decisions/foundations.md`.

- **The app theme declares its own `textColorPrimary/Secondary/Tertiary` (owner decision).** The audit measured the shipped palette at 16 light-mode failures (secondary `#70777C` on `#F0F0F3` = 4.00:1 in 13 rows, accent-as-text 3.99:1, disabled 1.88:1). Inheriting the platform's translucent greys means every OEM night skin decides our legibility — and #160 proved an OEM skin can even point those attributes at selectors. So the theme owns the palette through `res/color/text_{primary,secondary,tertiary}.xml` selectors over `values`/`values-night` colour pairs (light `#212121`/`#4A4A4A`/`#666666`, night `#FFFFFF`/`#C0C0C0`/`#A0A0A0`), opaque by construction. The alternative — patching individual screens — was rejected: it fixes the 16 rows and leaves the mechanism.
- **The `_enabled` suffix is a hard naming rule, not taste.** `res/color/text_primary.xml` and `<color name="text_primary">` are the SAME resource id, so the enabled colour is `text_primary_enabled` and the disabled one `text_disabled`. Renaming either back collides at build time.
- **Disabled text must reach 3.0:1, hence own disabled entries (owner decision).** The platform's 26 % black measured 1.88:1 on the "Forget" button. WCAG exempts disabled controls, but an unreadable button is a defect regardless — so each selector carries an explicit `state_enabled="false"` entry (`#808080` light / `#8A8A8A` night = 3.47 / 5.0) and the gate enforces 3.0 there.
- **OEM-theme runs are measured but NOT gated (owner decision).** The audit runs every screen under `Theme.Material`/`Theme.Material.Light` (the selector-based OEM shape) because that is where #160's class of bug lives, but a foreign skin's palette is not ours: those runs assert the mechanic (the walk matched, no invisible text) and print the ratios for triage, while the zero-violation gate applies to the app theme only. Gating a foreign palette would produce red builds we cannot fix.
- **Thresholds: 4.5 normal / 3.0 large / 3.0 disabled, and "large" means bounds AND measured glyph height ≥ 18 sp.** Nothing in this app qualifies as large, so the effective floor is 4.5 for all enabled text — the large rule exists so the gate cannot be softened later by relabelling a row.
- **`TextContrast` stays declared in `lint.xml` although it does not exist in lint 32.1.1 (AGP 9.1.1).** Verified by jar inspection and empirically. Removing the declaration would hide the intent; keeping it silently does nothing. Decision: keep it, document it as inert in the file and in CONVENTIONS/PITFALLS, and treat `XmlColorPolicyTest` as the effective gate. The lint baseline (91 entries: 2 pre-existing errors, 88 warnings) is accepted as-is — it must never gain a contrast issue.
- **The render test is opt-in, not part of the required suite.** It costs > 10 s and depends on Robolectric `NATIVE` graphics internals; promotion needs 10 identical consecutive runs, two green CI weeks and < 10 s inside the suite, and any non-reproducible verdict reverts it (criteria in CONVENTIONS).
- **NO version bump for #161–#164 (owner policy).** The palette is user-visible but rides the next release with its own bump; shipping a build for it alone would burn a version number for a change no store listing mentions.

## 2026-11-13: #157 — the IME pads itself away from the navigation bar, unconditionally

- **The problem only exists from API 35, and it is a platform change, not an app setting.** Same build, same 3-button navigation, two AVDs: API 31 keeps the IME content above the nav bar (the platform applies the inset to the IME window's content), API 35 lays the IME window out edge-to-edge (`[0,2058][1080,2400]` against a nav bar at `[0,2274][1080,2400]`). So the "targetSdk 36 ⇒ edge-to-edge" explanation in the report was right about the trigger and wrong about the mechanism (it is not the Activity enforcement; the IME window itself stopped insetting its content).
- **No SDK gate.** The alternative — `if (SDK_INT >= 35)` — would encode a guess. Measured instead: on API 31 the root view never receives an inset dispatch (the platform consumes it at the decor; the trace line never appears), so the same listener is inert there. A gate would only protect against double padding that provably does not happen, and would hide the mechanism from the next reader. If a future OEM reports the opposite (31 with a dispatch), the trace line will show it immediately.
- **Padding is recomputed from the XML base, never appended.** Insets are dispatched repeatedly (show, rebind after rotation, split-screen); appending to `root.paddingBottom` grows the keyboard on every event. The listener therefore carries the base paddings captured at inflation.
- **`max`, not sum, per side.** In landscape the 3-button navigation bar sits inside the cutout region; summing both would over-pad the bottom row sideways.
- **The insets stay unconsumed** (the listener returns them): the IME window itself is still placed by the platform from them.
- **Amended 2026-12-16 by #216:** the padding source grew a fourth candidate — the window-relative
  `getInsetsIgnoringVisibility(navigationBars())` merged per side with `navigationBars()` and
  `displayCutout()` via `max` (OEM case: One UI dispatches zero or a too-small visible inset). The
  #157 rules stand unchanged: no SDK gate, rebuild from the XML base, `max` not sum, insets
  unconsumed. The no-gate reasoning holds only down to API 30 for the new candidate — below API 30
  `getInsetsIgnoringVisibility` has no window-relative nav value (compat fallback, N12); the new
  dispatch cases are pinned at `@Config(sdk = [34, 35])`. See the 2026-12-16 entry.

## 2026-11-12: #155 — the IME loses its top-row keyboard button; the X hands the field back to the typing keyboard
- **Trigger (owner request):** the keyboard-switch button at the far left of the top row was redundant next to the bottom row, and the language spinner (`layout_weight="1"`) was cramped. The button is **removed without replacement**: the spinner grows into the freed 36 dp + 8 dp margin automatically.
- **The X inherits the switch:** `ime_cancel_button` → `ime_switch_button` (icon and geometry unchanged), handler = the removed button's body verbatim — pause a running take, `resolveKeyKeyboardTarget(selfId)`, `switchInputMethod(target)`; no target or an ineffective switch → `openKeyboardSettings()`.
- **The X no longer cancels:** `controller.cancel()` and `requestHideSelf(0)` are gone from it. Discarding is the trash button's job (`flush()` — clears audio + timer, stays in the keyboard). Consequence, accepted: throwing a take away and leaving costs two taps (trash, then X), and the #113 clipboard salvage on an *explicit* cancel is no longer reachable from the bar (it still fires on app/field change and on the `onDestroy` IDLE cancel).
- **The X always switches — NOT gated by `switchBackAfterSend`:** that setting governs only the automatic post-send switch (`PostSendSwitchPolicy`). Gating the X as well would leave no manual way out of the voice keyboard once the second switch control is gone.
- **#134 salvage untouched:** `onStartInputView`/`AutoStartPolicy` (PAUSED + different field/app → `cancel()` + #113 salvage + fresh recording) and the `onDestroy` IDLE cancel remain the only discard-on-context-change path. The pause the X performs is exactly what makes the same-field return resume the dictation.
- **Renames:** `ime_cancel`/`ime_cancel_desc`/`ime_cancel_hint` deleted; `ime_switch_keyboard_desc` ("Switch keyboard") and `ime_switch_hint` ("Keyboard — back to your text keyboard") now belong to the X, and `ImeHintPolicy` maps `ime_switch_button` → `ime_switch_hint`. `docs/help.html`'s interactive demo follows (top row without the switch key, X labelled "Keyboard").
- **Rejected alternative — gate the X by `switchBackAfterSend`:** consistent-looking, but with the top-row button gone it would strand users in the voice keyboard whenever the setting is off; the setting is about *automatic* behaviour, the X is the explicit gesture.
- **Out of scope (deliberate):** no version bump, no `docs/marketing/*` edits, no pipeline/session behaviour change.

## 2026-11-12: #154 — UI speaks LLM (inverted IME toggle), Settings raw-mode checkbox removed, one language entry "LLM, keep language"
- **Trigger (owner request):** the label "RAW" described the *implementation*, not the *choice*. Users do not think "skip the LLM", they think "do I want the polish?". So the bar checkbox now reads **LLM** and means what it says: checked = the LLM polishes (and translates when a target language is set), unchecked = plain transcription.
- **UI-only inversion (binding):** `SettingsStore.rawMode`, the preference key `raw_mode`, `PipelineOutcome.rawMode`, `SessionBundle` (`provider.rawMode`/`llm.rawMode`) and the analyzer DTOs are UNCHANGED. The inversion lives at exactly two call sites in the IME — `llmCheckbox.isChecked = !settings.rawMode` and `settings.rawMode = !isChecked` — plus `updateLanguageEnabled()` (spinner enabled only while the LLM is on). Consequence: no preference migration, no forensic-format break, and existing bundles keep their meaning.
- **Settings checkbox removed:** `raw_mode` (CheckBox + string + `rawModeCheckbox` field/load/save in `SettingsActivity`) is gone — the IME toggle is the single place, and it already persists immediately, so the state survives restarts. The Settings screen keeps the target-language dropdown.
- **Language entry unified:** both language constants are `"LLM, keep language"`, one source (`CustomLanguages.NONE_TARGET_LANGUAGE`, re-exported by `LanguageOptions`). The old split ("Polish only" for the narrow IME bar, "None (polish only)" for Settings) existed only because the IME bar is narrow; the new label is equally long, so two variants would only invite drift.
- **Rejected alternative — rename + migrate the stored setting** (e.g. `llm_mode`, default true, one-shot migration of `raw_mode`): it touches three persisted/forensic surfaces for zero user-visible gain, can silently flip the behaviour of existing installs if the migration misses, and would desynchronise the analyzer's existing bundles. Renaming the *UI* names only (`ime_llm`, `quick_llm`) keeps the vocabulary honest where users see it.
- **Out of scope (deliberate):** no version bump (rides the next release), no marketing-post edits (`docs/marketing/*` are version-free), no pipeline behaviour change.

## 2026-10-13: #133 shipped — auto-switch back to the typing keyboard after a successful send (default ON, silent-hide fallback)
- **Two owner decisions deviate from the issue body:** (a) the new `switchBackAfterSend` setting defaults to **ON** (the body proposed opt-in/OFF to preserve existing behaviour — the owner explicitly wants the new behaviour as the default; existing users get it on upgrade since a missing prefs key reads `true`); (b) the "no typing keyboard available" fallback is a **silent hide**, NOT an auto-open of the system keyboard settings — with the feature default ON, auto-opening settings after every dictation would be intrusive for users who have only Polished enabled. The MANUAL keyboard-switch button keeps its settings-screen fallback unchanged.
- **Shape:** pure `service/PostSendSwitchPolicy.decide(autoSwitch, target)` → `SWITCH` / `HIDE_ONLY` (enum, matching the `ImeStartDecision` object+enum style; no sealed hierarchy needed since the caller already holds the resolved target string). The target comes from the EXISTING `resolveKeyKeyboardTarget()` / `SwitchTargetPolicy` — no duplicated history parsing.
- **Firing point:** in the IME's `Event.Completed` SUCCESS branch only, between `commitWithSpacing(text)` and `requestHideSelf(0)`. Ordering fact verified in `VoiceSessionController`: `Completed` is emitted BEFORE the `IDLE` transition on success (and the recording is already stopped at send), so the switch only ever fires on a finished, successfully inserted session — the issue's "switch only after IDLE with inserted text" edge case is satisfied without extra plumbing. Cancel and pipeline-failure paths stay on the voice keyboard for retry; a failed `switchInputMethod` degrades to the plain hide (no loops, no settings detour).
- **Delegated RecognitionService route needs NO guard:** `PolishedRecognitionService` never calls `switchInputMethod` at all (the calling keyboard owns insertion and re-shows itself), so the auto-switch is a no-op there by construction.
- **Tests:** +3 (`PostSendSwitchPolicyTest`: on+target → SWITCH, off → HIDE_ONLY, null target → HIDE_ONLY) +2 (`SettingsStoreTest`: default-true, round-trip) → suite **479 green**; `assembleRelease` green.

## 2026-10-05: The voice-input notification uses a custom widened mic vector (#109)
- **Choice**: The ongoing voice-input notification uses a custom 24dp vector `app/src/main/res/drawable/ic_notification_mic.xml` (variant **B**) as its small icon instead of the platform bitmap `android.R.drawable.ic_btn_speak_now` — in **both** notification paths: `PolishedVoiceInputIME` (channel `voice_recognition_ime`, id 1002) and `PolishedRecognitionService` (channel `voice_recognition_service`, id 1003). Variant B reconstructs the AOSP silhouette (studio/condenser mic: capsule + yoke arms + stem + elliptical foot) with the capsule widened ~20 %; bolder alternatives **C** (~+38 %) and **D** (~+51 %) are kept as drop-in vectors in `docs/design/notification-icon/`.
- **Reason**: The platform icon is a **bitmap** (`drawable-*dpi/ic_btn_speak_now.png`), not a vector, whose capsule is only ~5.5 units wide in a 24-unit box and reads too narrow in the status bar. The notification is ours, so its icon is fully under our design control. (The green mic/dot shown next to it on Android 12+ is the SystemUI privacy indicator and is **not** customisable.)
- **Trade-off**: Android renders notification small icons as a **monochrome (alpha) silhouette** — the system tints it, so only shape/size is ours, not colour. Android `VectorDrawable` has **no `<ellipse>`/`<rect>`** — the elliptical foot is a `<path>` (`a rx,ry 0 1 0 …`). Variant B is the owner's pick; C/D ship only as design references (not wired into the APK).
- **Out of scope**: the notification channel name/description and the notification texts; requesting `POST_NOTIFICATIONS` (Android 13+ still hides the notification; only the system privacy indicator remains).
- **Verification**: `./gradlew test` + `./gradlew assembleRelease` (+ `lintVitalRelease`) green; the on-device visual check (owner, Android 12 OnePlus) is **pending**.

## 2026-10-03: Line-wrap breaks at hyphens, URL-safe and orphan-free (#103)
- **Choice**: `LineWrapPolicy` splits a word after `-`, `–` (U+2013) or `—` (U+2014) as an additional break opportunity, keeping the dash at the end of the line; the break point is chosen classically greedily (last dash that fits). A fragment shorter than `MIN_DASH_FRAGMENT = 4` on **either** side of a dash is merged with its neighbour, so no orphan fragment (`a-` / `-a`) ends up alone on a line (short fragments merge forward, a short tail backward). URL-like whitespace tokens (`^[A-Za-z][A-Za-z0-9+.-]*://` or `^www\.`, case-insensitive) are never split. U+2011 (non-breaking hyphen) is not a break point. Words without dashes and `width <= 0` are byte-for-byte unchanged; no new setting.
- **Reason**: A long compound (e.g. `Datenschutz-Grundverordnung`) previously occupied a single over-long line because a word was never hard-split. Breaking at existing hyphens fills the configured width without touching ordinary words. The symmetric minimum prevents ugly one- or two-char orphans, and the URL guard preserves the long-standing "long tokens survive intact" property (copy-paste/clickability).
- **Considered**: Minimal variant (split only words longer than the width, move shorter ones whole to the next line) — rejected by the owner in favour of classic greedy, which fills lines better; left-only minimum — rejected in favour of the symmetric rule; splitting URLs — rejected (breaks links); separate on/off setting — rejected as unnecessary since the change is purely additive (only breaks text that already overflowed).
- **Also**: en/em dash were explicitly included in the break set (owner choice); U+2011 stays excluded.
- **Tests**: `LineWrapPolicyTest` +9 (hyphen, hyphen after a preceding word, en/em dash, URL, U+2011, leading-fragment merge, trailing-fragment merge, dash-free regression, `width == 0`). `./gradlew test` green.

## 2026-09-28: Per-app line-wrap width with learned apps (#100)

> **Amended by #296 (2026-12-17):** the wrap no longer happens in `TranscriptionPipeline` with a `callerPackage` parameter; `VoiceSessionController` wraps at the delivery boundary with `settings.wrapWidthFor(sessionCallerPackage)` and leaves the app's own package unwrapped (Q2: own settings text fields included). Workbench Copy/Share apply the global width once; the stored/displayed Workbench text stays unbroken.
- **Choice**: The global `wrapWidth` stays the default; an optional per-app override (`KnownApp(label, lastSeenMs, wrapWidth: Int?)`, `null` = global, `0` = off, `>= 20` = width) is applied. Validation unified to `0 or >= SettingsStore.MIN_WRAP_WIDTH (20)` for both. Resolution happens in `TranscriptionPipeline` via `settingsStore.wrapWidthFor(callerPackage)`; the caller package is captured from `EditorInfo.packageName` (IME) and `RecognitionService.Callback.getCallingUid()` → `PackageManager.getPackagesForUid` (bound service, framework captures the client uid on the binder thread — works on API 29+). Both entry points learn the dictation target only on successful insertion/delivery; own package and blank are ignored.
- **Storage**: A **separate** SharedPreferences file `known_apps` (candidate Option A), so the frequent learner writes and the OS backup stay isolated from `polished_recognition_settings`. Included in Google Auto Backup by default (`allowBackup=true`, no rules) — learned apps/overrides survive a device change. `SettingsStore` keeps an in-memory cache (lazily loaded) so the throttle check is O(1) and no JSON/IO runs on the insertion hot path.
- **Async writes**: All `known_apps` persistence runs on an injectable single-thread daemon executor; failures only `Log.w`. The learner task is **only enqueued when the last dictation in that app is older than 24 h** (or the app is new) — no thread on the common path. Tests inject a direct executor.
- **Settings UI**: Output Control gains a "Line wrap per app" section — dropdown of learned apps (recently-used first) + value field (empty = global) + forget button; empty-state hint. No installed-app scan, no `<queries>`, no new permission.
- **Considered**: app-type categories (rejected — not reliably detectable on Android); `QUERY_ALL_PACKAGES`/installed-app picker (rejected — Play friction, user only wants learned apps); writing on every dictation (rejected — read-modify-write churn); `Binder.getCallingUid()` at dispatch (rejected — `onStartListening` runs on the main thread after the binder identity is lost; `Callback.getCallingUid()` carries it correctly).
- **Tradeoff**: The learned list is re-learned on a fresh install if the user disables OS backup; persisted `lastSeen` ordering is coarse (up to 24 h stale between writes; refined for the running process by #102's in-memory MRU). API tokens remaining in Auto Backup is tracked separately (#101).

## 2026-09-24: Redundant IME timer/spinner divider removed (#97)
- **Choice**: `ime_rec_timer_divider` deleted from `ime_voice_input.xml` and `PolishedVoiceInputIME` (property, `findViewById`, three visibility writes in `updateRecTimer`). `ime_quick_settings_divider` remains the single separator before the language spinner. Commit `0a91a8e`.
- **Reason**: #88 (`9939418`) moved the spinner behind the timer, leaving `ime_rec_timer_divider` (added in #71 to separate the timer from the then-right Raw checkbox) directly beside `ime_quick_settings_divider` — two bars + 16dp gap between timer and spinner during RECORDING/PAUSED.
- **Tradeoff**: None; pure deletion. Verified `./gradlew test` green.

## 2026-09-24: IME bottom-row icons unified — 24dp / 1.6 stroke, line backspace cross, full-height cancel (#95)
- **Choice**: All five bottom-row ImageButtons render 24dp-intrinsic vectors (`scaleX/Y=1.5` → 36dp): `ic_close`/`ic_pause`/`ic_resume`/`ic_send` bumped 18dp→24dp; `ic_pause` bars stretched to y3–21; `ic_close` `strokeWidth` 2→1.6 and its X stretched to full height (y3–21, like trash/pause/send); `ic_backspace` inner X redrawn as two line strokes (was a stroked closed polygon → hollow/"outlined" look), outline+X both 1.6; `ic_delete_outline` lid redrawn as a single 1.6 rim line + handle (was a 2-unit band whose lower edge merged with the can top → visibly thick).
- **Reason**: Owner visual review — cancel/pause/send looked optically smaller than backspace/trash (intrinsic 18dp vs 24dp); backspace X looked outlined; trash rim a touch too thick; pause not full height.
- **Tradeoff**: `ic_backspace` wrapped in `<group android:scaleX/Y="0.9333">` with `strokeWidth 1.714` (net screen stroke 1.6) to shrink it ~5% **and** move the right edge off x=24, where the 1.6 stroke was half-clipped by the viewport (only 0.8 visible). All four small drawables are IME-only (`VoiceRecognitionActivity` removed in #61); `ic_delete_outline` stays shared with the Settings language rows. Commits `0882890` + `15fea5b`, owner feel-check "wunderbar".

## 2026-09-20: #84 + #88 closed (feel-checks passed); spacing watch verified; social preview built (#74)
- **Choice**: Owner passed both feel-checks — #84 (airplane-mode retry) and #88 (long-press hints) closed as completed, both shipped in v1.3.0. Insertion-spacing rules (#66/#73) verified working nicely in daily use — watch stays passive (refine only on new reports). Social preview: `docs/img/social-preview.png` (1280×640, PIL/Noto, icon + tagline + pipeline strip + phone crop) ready for owner upload in GitHub settings; repo text suggestions delivered (description/homepage/topics).
- **Reason**: Closes the v1.3.0 verification loop; everything implemented this cycle is now either closed or in release watch.

## 2026-09-19: Long-press overlay hint Toast, two broken attempts removed (#88, OPEN)
- **Choice**: `service/ImeHintPolicy` maps the 4 lower-row buttons to fixed detailed hints (new `ime_cancel_hint`/`ime_flush_hint`/`ime_mic_send_hint`/`ime_pause_resume_hint`; top row has none). The IME shows the hint as a `Toast` at the top of the screen on long-press (consumed, no tap) and cancels it on finger lift — visible only while pressed, never under the thumb, never touching IME layout. Touch listener returns false so single taps are byte-for-byte the old path.
- **Reason**: Two failed attempts per owner: (1) `android:tooltipText` pops up under the thumb — unreadable; (2) press-hold text in the stage line shifts the bar mid-tap (release lands off-button, single taps die) and forces itself into the IME layout.
- **Tradeoff**: A held press past the Toast duration (~3.5 s) outlives the popup until release re-shows nothing — accepted, holding help that long is not a real flow. `ImeHintPolicyTest` locks mapping + wording. Follow-up `6614ec1`: mic-icon remnants removed (send icon + `ime_send_desc` in all 4 states, `ime_send_button` rename, dead `ime_record`/`ime_stop`/`ime_mic_desc` + `ic_mic.xml` deleted, sweep verified clean), send-only `ime_send_hint`, single reused Toast (consecutive-press fix). Deliberately kept: `AudioRecorder`/mic FGS/`RECORD_AUDIO` (capture path) + notification mic icon (accurate while recording). On-device feel-check pending.

## 2026-09-19: Volume-independent sine blink during recording, RMS chain deleted (#87, CLOSED)
- **Choice**: RECORDING pulse is a pure sine blink — linear 0..2π phase `ValueAnimator` (1333 ms exact = 2000/1.5, RESTART, `LinearInterpolator`) driving the pure `PulseAlphaPolicy.blinkAlpha(phase, floor, ceil)` → 0.3↔1.0 (floor 0.3, ceil 1.0 per owner; ceil extended to full 1 on explicit confirmation). The sine eases in/out at the extrema with no keyframes and no dwell. `PulseAlphaPolicy.target(state, breathAlpha)` is single-value; non-RECORDING states stay pinned to full opacity (#77 rule unchanged). Deleted: `RmsAlphaMapper` + test, `Event.RmsChanged`/`SpeechBegin`, `AudioRecorderListener`, per-buffer `computePcmRms` + its 6 regression tests; `AudioRecorder.start()/resume()` take no listener and the capture thread only appends PCM.
- **Reason**: Owner request — remove the volume-dependent blinking, don't go as low as the 0.15 floor, ~1.5× faster. The RMS chain's only consumer was the pulse (`SpeechBegin` was already a no-op in the IME), so full removal leaves no dead audio-thread work (no per-buffer sqrt, no EMA).
- **Tradeoff**: Recording loudness no longer influences the UI at all (silence and speech look identical); the deleted sign-correction/noise-gate knowledge moves to HISTORY.md for any future audio-coupled UI. 5 new sine-mapping tests; suite 244→235, green + `assembleRelease` green. On-device feel-check PASSED by owner 2026-09-19 — issue closed.

## 2026-09-17: REC time counter in IME bar, divider-framed right of language dropdown (#71)
- **Choice**: New `ime_rec_timer` TextView (monospace, 13sp) + `ime_rec_timer_divider` in `ime_voice_input.xml`, placed between the language spinner and the Raw checkbox (Raw stays at the right edge); pure `service/RecTimeFormatter` (`recording()` → "REC m:ss", `paused()` → frozen "m:ss"); 1 s main-handler tick in `PolishedVoiceInputIME.updateRecTimer()` fed by `VoiceSessionController.recordedDurationMs()` (active mic time only, pauses excluded). PAUSED shows option (a) from the ticket (frozen, no REC prefix); notification unchanged (IME bar only).
- **Reason**: Owner request — deterministic recording indicator alongside the pulse; adaptive noise floor stays dropped per the earlier #71 decision.
- **Tradeoff**: Tick granularity is 1 s (no sub-second display); format string lives in code, not in `strings.xml` (single testable source).

## 2026-09-16: Configurable output line-wrap, 0 to disable, default 80 (#81)

> **Amended by #296 (2026-12-17):** the wrap moved from `TranscriptionPipeline` to the delivery boundary (`VoiceSessionController`); the Workbench's own text is stored/displayed unwrapped, while Copy/Share apply the global width once to the payload.
- **Choice**: `SettingsStore.wrapWidth` (Int, default 80, `0` = disabled) + pure `pipeline/LineWrapPolicy` greedy word-wrap applied to the final text in `TranscriptionPipeline` (both raw and LLM paths, before `InsertionSpacingPolicy` padding in the IME). Settings UI: numeric `EditText` (`inputType="number"`) + quick-set buttons 80/120/200/0-off + validation (0 or ≥10).
- **Reason**: Owner request — on-demand wrapping at 80/90/200 chars, fully disableable via 0, default 80.
- **Tradeoff**: Wrapping runs before spacing padding, so the trailing space from `InsertionSpacingPolicy` can push a line 1 char over width — accepted (padding correctness beats exact width). Long single words are never hard-split (URLs survive).

## 2026-09-13: IME pulse applies only while RECORDING; all other states full opacity (#77)
- **Choice**: Extract `service/PulseAlphaPolicy.target(state, breathAlpha, voiceAlpha)` — returns `maxOf(breathAlpha, voiceAlpha)` only in `RECORDING`, else `1f`. `PolishedVoiceInputIME.applyAlpha()` delegates to it.
- **Reason**: Pausing during the breathing cycle's deep/dwell phase cancelled the animator but left the last animated `breathAlpha` (floor 0.15) applied; since `RmsChanged` is only honored in `RECORDING`, nothing ever lifted it and the IME froze near-invisible in `PAUSED`. The pulse is a *live-recording* indicator, so it has no meaning outside `RECORDING` — full contrast everywhere else (also fixes stale dimming inherited by `IDLE`/`PROCESSING`).
- **Considered**: PAUSED-only override (rejected — leaves `PROCESSING`/`IDLE` able to inherit stale values); resetting `breathAlpha`/`voiceAlpha` on pause (works but implicit and untestable).
- **Tradeoff**: One new policy object + test file; `IDLE` rows now render at `1.0` (previously sat at the leftover `BREATH_CEIL = 0.9`).

## 2026-05-30: `ValueAnimator` blink with ease-in-out
- **Choice**: Replace Coroutine-based blink with `ValueAnimator.ofFloat(0.3f, 1.0f)` using `AccelerateDecelerateInterpolator`, `INFINITE` repeat, `REVERSE` mode
- **Reason**: CSS-like "ease-in-out" smooth pulse instead of abrupt alpha steps. `ValueAnimator` is Android-native and doesn't need a coroutine scope
- **Considered**: `ObjectAnimator` (less control over repeat/reverse), keeping coroutine approach with smoother steps (more code)
- **Tradeoff**: Removed `Job`, `delay`, `isActive` imports. Animator lifecycle tied to manual start/cancel

## 2026-05-30: Blink animation on status text instead of mic button
- **Choice**: `ValueAnimator` on `statusText.alpha` instead of `micButton.alpha`
- **Reason**: Three-button layout removed the large mic button. Blinking "Recording…" text at 28sp provides the visual feedback that recording is active, matching iOS voice memos UX pattern
- **Considered**: Adding a separate indicator dot (extra layout element)
- **Tradeoff**: Status text loses blink during pause — user sees static "Paused" text. Clear enough for the paused state distinction.

## 2026-06-01: Dynamic language dropdown with persistent custom languages
- **Choice**: Replace fixed language list from `LanguageMapper.supportedLanguages` with a dynamic `LanguageDropdownAdapter` combining "None (no translation)" + "English" (always present) + `settings.customLanguages` (user-entered, persisted as JSON array in SharedPreferences). Delete via "Manage saved languages" dialog with trash icon per row
- **Reason**: Users want to type any language name and have it persist across sessions. A static list of 29 languages forces users to type the same language every time. AutoCompleteTextView dropdown items cannot contain focusable children (ImageButton steals touch → row not selectable), so deletion is handled in a separate dialog, not inline in the dropdown
- **Considered**: Swipe-to-delete in dropdown (conflicts with ListView scrolling), long-press popup via reflection (fragile), trash icon in dropdown (not selectable), long-press via OnTouchListener (unreliable with ListView touch dispatch)
- **Tradeoff**: Two-step delete (Manage dialog → tap trash). Delete happens immediately without confirmation. A Toast confirms removal.

## 2026-08-22: Auxiliary voice IME + remove bound RecognitionService (MR !40029, @bhavyashah04122005)
- **Choice**: Added an auxiliary `InputMethodService` (`PolishedVoiceInputIME`, `isAuxiliary="true"`, `imeSubtypeMode="voice"`, `res/xml/voice_method.xml`) so the app appears natively in HeliBoard/Fossify/OpenBoard's voice-typing picker — and **removed** the bound `PolishedRecognitionService` (and its `Settings.Secure.putString("voice_recognition_service", …)` "Set as Voice Input" button), which silently `SecurityException`d on OEM ROMs. `VoiceRecognitionActivity` (the `RECOGNIZE_SPEECH` intent path, full UI with pause/resume + quick language/raw) is **kept** as the rich surface and the AnySoftKeyboard fallback.
- **Reason**: `@bhavyashah04122005`'s on-device report on MR !40029 (tested Samsung One UI 8.5/Android 16) showed the `RecognitionService` path is broken-by-design on OEM ROMs (hidden `VOICE_INPUT_SETTINGS`, `Settings.Secure` blocked without root/ADB) and that modern open keyboards query auxiliary voice IMEs, not bound `RecognitionService`s. Validated against `woheller69/whisperIME(+)` (canonical pattern). F-Droid maintainer `linsui` endorsed: "I thought this should be implemented."
- **De-duplication**: extracted `VoiceSessionController` (owns `AudioRecorder` + drives `TranscriptionPipeline`; emits `StateChanged`/`StageChanged`/`Completed` on the Main thread) so the activity and the IME share one record→transcribe flow instead of two/three copies.
- **Keep vs replace**: kept the activity (richer UI) and only added the IME — diverging from the comment's "replaced" wording. Removed the bound service entirely (user-approved): the only loss is the stock-Pixel system-voice-picker entry, marginal since the app requires a cooperating keyboard regardless.
- **Tradeoff**: IME permission-from-service needs a `PermissionTrampolineActivity` trampoline (named `MicrophonePermissionActivity` until #246) (`InputMethodService` can't request runtime perms directly). Recording inside an IME uses a `FOREGROUND_SERVICE_TYPE_MICROPHONE` notification via `ServiceCompat.startForeground`. `INSTALLATION.md` rewritten: dropped the ADB `voice_recognition_service` block and the AnySoftKeyboard-as-required step; AnySoftKeyboard demoted to optional (intent path still works).

## 2026-08-22: Compact IME bar over delegate-to-activity + on-device findings
- **Choice**: The `PolishedVoiceInputIME` shows its **own compact inline bar** (mic/status/quick-settings/gear) rather than delegating to the full-screen `VoiceRecognitionActivity`. After on-device testing (Oplus/OnePlus phone, v1.2.0), the user confirmed the compact bar is acceptable **if** it gains pause/resume + quick language/raw + a settings gear — so the bar is enriched in place (issue #44), not replaced by the activity.
- **Controller deadlock fix**: `VoiceSessionController.stopAndTranscribe` now resets `state = IDLE` and emits `StateChanged(IDLE)` after `Completed`. Without this, the IME's mic button saw `PROCESSING` on the 2nd dictation → deadlock (the `when(state)` only handles IDLE/RECORDING). Harmless to the activity (it finishes on Completed).
- **CrashDialog Copy-to-Clipboard**: `CrashDialogActivity` now uses a custom `dialog_crash.xml` with two buttons — **Copy to Clipboard** (left, copies type+message+stacktrace via `ClipboardManager`, toast "Copied", dialog stays open) and **Close App** (right, `finishAffinity`+`exitProcess`). Replaced the single-positive-button `AlertDialog`. Motivated by the IME crash-loop where the on-screen stacktrace was visible but not copyable.
- **On-device findings (Oplus)**: (1) the IME crash was `?attr/selectableItemBackgroundBorderless` (Material theme attr) in the service context → fixed `@null` (PITFALL). (2) HeliBoard's mic uses `voice_recognition_service`, not the auxiliary IME — so removing the bound service (#43) broke HeliBoard's mic→Polished (a possible follow-up is to re-add the service additively; the user later decided to defer all UI work to fresh agents). (3) `adb ime`/`settings secure`/`pm grant` all blocked from shell on this ROM — UI-only. (4) The compact-bar language `Spinner` dropdown is unreadable (dark-on-dark) in the service context — needs custom explicit-color item layouts (issue #44).
- **Deferred to fresh agents**: the compact-bar redesign (issue #44) and the Settings theme-free rewrite (issue #45) are NOT implemented in this session — the user chose to hand them to new agents with a clean context window. This commit only persists the findings + the already-done fixes (crash fix, controller deadlock fix, CrashDialog Copy button, v1.2.0 bar baseline).

## 2026-08-30: IME gear + notification open a hint dialog, not Settings (#51) [superseded for the gear 2026-09-07 by #72]
- Moved to HISTORY.md — the notification `contentIntent` still launches `SettingsHintActivity` (unchanged); the gear now opens real Settings via keyboard switch (see the 2026-09-07 #72 decision).

## 2026-08-30: Editable + deletable custom target languages (#48, #53)
- **Choice**: (1) Rename: pencil icon per row in the manage-languages dialog → rename dialog (`CustomLanguages.validateRename`: blank → error; existing name incl. built-ins, case-insensitive → error; case-only rename of same entry allowed) — rename replaces in place and re-points `targetLanguage` if it was selected. (2) Delete: clickable **non-focusable** (`focusable="false"` + `focusableInTouchMode="false"`) trash `ImageButton` directly in the target-language dropdown rows for custom entries (`item_language_dropdown.xml` now a LinearLayout row); built-ins (None/English) get no icon. Shared `deleteCustomLanguage()` persists immediately, resets selection when the deleted entry was active, rebuilds the adapter.
- **Reason**: Old Material UI (#14-era) had edit-selected + append-on-save + per-entry trash icons; the #45 theme-free rewrite lost edit + in-dropdown delete. Append-on-save already survived in `saveAndClose()`.
- **Considered**: Long-press-to-delete in the dropdown — not implementable (no `setOnItemLongClickListener` on `AutoCompleteTextView`); visual-only icon + dialog-only delete — rejected (clickable non-focusable child is framework-sound: `AbsListView` only blocks rows with `hasFocusable()` descendants).
- **Tradeoff**: Supersedes the 2026-06-01 "two-step delete via Manage dialog" decision (that decision was driven by the old focusable-child pitfall interpretation). On-device verification of icon-tap vs row-tap still pending.

## 2026-08-30: Long-press inline edit + always-open manage dialog (#48 round 2)
- **Choice**: (1) Long-press on the target-language field enters inline edit mode (field becomes focusable, `text|textNoSuggestions`, cursor + IME shown); commit via IME Done or focus loss. Commit semantics (`CustomLanguages.commitEdit`): blank → revert to previous value; matches existing entry (built-ins incl., case-insensitive) → select it; new name → **append to `customLanguages` + select + Toast**, no Save needed. Short tap keeps opening the dropdown (tap-to-open selector untouched). (2) The manage-languages dialog now always opens; when the list is empty it shows a hint message instead of the early-return toast that left the user with no input surface.
- **Reason**: User report (#48 reopened): "Manage saved languages" yielded only a toast on first use — there was no input surface at all. User-specified interaction model: short tap = open dropdown, **holding the selected value = make it editable** (old Material behavior, edits saved directly to the list).
- **Considered**: Add-input inside the manage dialog (rejected — user specified long-press-on-field as the add/edit gesture); immediate-append on plain field edit without long-press (rejected — would conflict with tap-to-open selector semantics); inline rename of the selected entry (rejected — rename stays in the manage dialog pencil, inline edit is add/select per #53's "appended to the list").
- **Tradeoff**: While in edit mode, tapping the field still opens the dropdown (matches old Material); focus-loss commit can fire when the user taps Save — harmless (commit then save, both persist). Case-only edit of the selected custom entry resolves to the canonical existing entry (case rename stays a dialog operation). On-device verification pending (device disconnected this round).

## 2026-08-31: Two-line IME with flash pulse + inline stage display (#57)
- **Choice**: IME bar reduced from three rows to two. Row 1: gear (far left) + language spinner | divider | Raw checkbox + a `ime_stage_text` TextView (`GONE` by default). Row 2: cancel | pause/resume | mic/send (unchanged). The standalone status line (and its `ime_status_*` strings) is removed.
- **Flash feedback**: superseded the same day — see "Voice-reactive RMS-driven pulse (#57 round 2)". Initially a fixed-cycle `ValueAnimator` on root alpha (1.0 ↔ 0.7, 500 ms).
- **Paused signal**: pause/resume button scales up to 1.3× (150ms `ViewPropertyAnimator`) in PAUSED, back to 1.0 otherwise — no text indicator.
- **Processing feedback — zero toasts**: on PROCESSING the quick settings (spinner/divider/Raw) become `GONE` and `ime_stage_text` becomes visible in their place, updated by the existing `Event.StageChanged` callback ("Transcribing (STT)…" / "Polishing (LLM)…"). Because Raw mode makes the pipeline single-stage (`TranscriptionPipeline.kt` early-returns before the LLM call), the inline text automatically shows only one stage in Raw mode — fixed two toasts would have misstated the stage count. Success = transcript committed + IME hides; failure = existing error toast; foreground notification remains the fallback when the IME is hidden.
- **Reason**: user change request — remove the "Recording…"/"Paused" text line, move the gear to the left of row 1, and signal recording by flashing the whole bar. The inline-stage idea was the user's own suggestion (re-use row 1's space during processing).
- **Considered**: toast feedback (rejected — user chose inline stage text over one/two toasts); background-color animation between two explicit colors (rejected — root alpha is simpler and theme-safe); stage text as a separate always-visible row (rejected — that's the three-line layout being removed).
- **Tradeoff**: PAUSED is only signaled by the enlarged resume icon (no text); PROCESSING only by disabled buttons + stage text. The animator holds the root view — cancelled in `onDestroy()` (input view recreation creates a fresh one). View alpha dims children too, which matches "the entire IME flashes".

## 2026-08-31 (round 2): Voice-reactive RMS-driven pulse (#57) [partially superseded by round 3]
- **Choice**: The fixed-cycle flash is replaced by a microphone-loudness-driven pulse. `Event.RmsChanged` (raw 16-bit RMS per ~40–80 ms buffer, emitted continuously while RECORDING, previously ignored) feeds `RmsAlphaMapper` (pure object, unit-tested): EMA smoothing (weight 0.3), log-scaled normalization against `RMS_CEILING = 2500`, mapped to root alpha `0.5 + 0.5·level` (floor 0.5 = deep gray on silence, 1.0 = full contrast on loud speech). The IME chases the target with `View.animate()`: slow dive / quick rise, deadband skip; `View.animate()` reuses the per-view animator and starts from the current value, so frequent RMS events chase smoothly without flicker.
- **Reason**: User feedback: the fixed pulse was "too frantic" and felt like superficial tinkering; wanted solid visual feedback. Voice-reactive gives cause-and-effect.
- **Outcome / superseded in part**: on device the bar sat at ~0.8–0.95 the whole recording — a live mic never reads RMS 0 (ambient noise ~50–200), so the log map from zero parked everything near the top; the 0.5 floor was mathematically unreachable. Fixed in round 3 (noise gate + breathing baseline); see PITFALLS.

## 2026-08-31 (round 3): Hybrid pulse — breathing baseline + gated RMS boost (#57)
- **Choice**: While RECORDING the displayed alpha is `max(breathAlpha, voiceAlpha)`. (1) **Breathing baseline**: repeating `ValueAnimator` on a `breathAlpha` field, `BREATH_CEIL 0.9 ↔ BREATH_FLOOR 0.6`, 1000 ms per direction (2 s cycle), ease-in-out — the bar gently breathes during silence instead of sitting static. (2) **Voice layer**: `RmsAlphaMapper` now gates ambient noise (`NOISE_FLOOR = 200f`, aligned with `AudioRecorder`'s speech-begin threshold) before log-normalizing to `RMS_CEILING = 2500`, so silence → exactly 0.5 and speech (400–2000+) → 0.84–1.0. `applyTargetAlpha()` chases `max(breath, voice)` via `View.animate()` (rise 150 ms / dive 600 ms, deadband 0.015 — smaller since breathing needs continuous updates). Both animators reset/cancelled on non-RECORDING states and in `onDestroy`. Throttled `Log.d("PolishedRMS")` diagnostics (every 10th event) for logcat calibration of `RMS_CEILING`; to be removed after calibration.
- **Reason**: On-device round-2 failure (bar stuck near full contrast — see round-2 outcome) plus user request for "flashing *additional* to the loudness feedback". User picked the breathing band 0.6 ↔ 0.9 from three options.
- **Considered**: Deeper breathing 0.5 ↔ 0.95 (rejected — speech indistinguishable at breathing peaks); subtler 0.7 ↔ 0.9 (rejected — user wanted visible idle motion); adaptive noise floor (deferred — static 200 gate first, logcat data decides).
- **Tradeoff**: Breathing dominates silence entirely (voice floor 0.5 < breath floor 0.6); speech is distinguishable from all but the breathing peak. Two animators coordinate via the `max()` composition, not the view — the breathing animator never touches the view directly. Tuning knobs: `RMS_CEILING` (mic sensitivity), `NOISE_FLOOR` (room noise), breath band + periods.

## 2026-08-31 (round 4): RMS NaN root cause + single-animator pulse + quick settings during recording (#57, #56)
- **Choice**: (1) Fixed `AudioRecorder.computeRms` — 16-bit LE samples were assembled unsigned (0..65535); squares of values > 46340 overflowed `Int` → negative sum → `sqrt(negative) = NaN` for any normal speech. Now sign-corrected (`sample ≥ 32768 → sample − 65536`) + `Long` accumulation, extracted as testable `computePcmRms` with 7 regression tests. (2) IME pulse is now **single-owner**: the breathing `ValueAnimator` writes `root.alpha = maxOf(breathAlpha, voiceAlpha)` directly every frame; RMS events only update the `voiceAlpha` field; `!rms.isFinite()` guard; the deadband/`View.animate()` chase was removed (its restart math crawled on descents even with finite values). (3) #56: quick settings (spinner + Raw) are now **enabled during RECORDING** (were alpha-0.4-disabled); PROCESSING stays locked.
- **Reason**: Round-3 on-device evidence — `logcat PolishedRMS` showed `rms=NaN` on nearly every event while `breathAlpha` oscillated; `maxOf(breath, NaN) = NaN` froze the view alpha. The NaN generator predated #57 (latent since AudioRecorder was written — RMS was never consumed before). The user's "hunt for a bigger issue" instinct was correct. The chase-architecture removal was second-order hardening. Enabling quick settings during recording implements #56's main request (toggle RAW mid-recording); the pipeline reads settings at transcription time so changes take effect.
- **Language evidence (NO prompt changes — user decision)**: all 10 logged `llm-prompt.json` files contained the target-language clause (selection persistence is fine; no spinner clobbering). Compliance was intermittent (7/10 correct: Japanese/English/Persian/Urdu/one Polish; 3 failures all German-source dictations → German out). A directive *spoken inside the dictation* always worked. Deferred: directive-in-user-message mitigation (known strong lever), model A/B via Settings.
- **Tradeoff**: Commit hygiene note — the #56 one-liner landed inside the #57 commit `8d56d20` (same file as the pulse fix; splitting would have required force-push). Breathing + voice still compose via `max()`, so at breathing peaks speech is momentarily indistinguishable. RMS calibration via logcat still pending a live dictation.

## 2026-08-31 (round 5): Clause wording hardened + gear divider; user-message purity locked (#56, #57)
- **Choice**: (1) Default Target Language Clause reworded — "Please produce the output in {{target_language}}." → "IMPORTANT: Write your output in {{target_language}}, regardless of the language of the transcription." (resolves into the system prompt's last line via `{{target_language_clause}}`; position unchanged). (2) IME row 1: vertical divider between gear and language spinner (mirrors the spinner|Raw divider). (3) RMS diagnostics kept temporarily (owner decision).
- **Reason**: Log evidence: clause present in 10/10 prompts but compliance flaky (7/10; failures clustered German-source → German out); owner observed gpt-oss-120b never makes these mistakes → model-capability-dependent; owner chose wording hardening (option C) over user-message injection (A) or prompt-restructuring (B).
- **Locked design principle**: the LLM user message stays **exactly the freshly transcribed text** (`{{text}}`) — clean split of duties, owner-affirmed. User-message injection is permanently rejected as a language-compliance lever.
- **Tradeoff**: C is the weakest of the three levers (wording only, same position) — if flakiness persists, remaining levers are model A/B via Settings (strongest evidence: gpt-oss-120b) and, last, position changes within the system prompt. A stored clause/system-prompt override shadows the new default (restore-defaults path documented on #56).

## 2026-08-31: Verification-round fixes — hint task affinity, rows-only pulse, explicit label select, theme-aware IME icons (#59, #48/#53)
- **Choice**: (1) `SettingsHintActivity` gets `android:taskAffinity=""` — after OK the user returns to the previous app instead of the stale Settings task. (2) The IME pulse animates only the two foreground rows (`ime_row_top`/`ime_row_buttons` alpha), not the root view — root background static. (3) The Settings target-language dropdown commits selection via an explicit label click listener (`settings.targetLanguage` + `setText(item, false)` + `dismissDropDown()`), not the popup ListView's internal item click. (4) IME cancel/pause/send icons get `android:tint="@color/recording_icon_tint"` at the usage site (drawables untouched — `VoiceRecognitionActivity` reuses them on colored buttons).
- **Reason**: (1) NEW_TASK attached the hint to the app task whose root was a still-alive SettingsActivity → finishing the dialog dumped the user INTO Settings mid-dictation (the circular trap the hint warns about). (2) Root-alpha pulse looked like a pulsing background in light mode but invisible in dark (white-on-dark vs black-on-dark) — owner chose "pulse icons only". (3) On-device: label taps on custom rows (visible trash) were swallowed by the popup ListView; built-ins worked — owner-verified twice. (4) Bottom icons were hardcoded white → invisible on light-mode overlay.
- **Considered**: (1) owner's original proposal: gear short-tap no-op + long-press tooltip (rejected — kills in-IME discoverability, the rationale for keeping the gear in #51); removing the gear. (2) pulsing a foreground-only overlay drawable.
- **Tradeoff**: (1) one extra task for the hint (invisible — `excludeFromRecents`). (2) pulse no longer dims the bar background. (3) selection bypasses `AutoCompleteTextView`'s internal replaceText path — duplicated commit logic lives in the adapter. (4) none.

## 2026-09-07: Keyboard-switch button redesign — history-resolved target + settings fallback (#65)
- **Choice**: The switch button means *"give me a keyboard with keys"*. Tap: pause if RECORDING → resolve the target ourselves via `SwitchTargetPolicy`: parse `input_methods_subtype_history` (most-recent-first), pick the first entry that is enabled, has keys (non-auxiliary subtypes, or an IME with zero subtypes), and isn't Polished → `switchInputMethod(target)`. No such keyboard → open `Settings.ACTION_INPUT_METHOD_SETTINGS` (the enable-keyboards screen). Safety net: fresh `default_input_method` read (direct provider query, bypassing the in-process Settings cache) before/after the switch — unchanged → open the settings screen. The picker fallback (`showInputMethodPicker`) is gone.
- **Reason**: On-device smoke test proved `switchToPreviousInputMethod()` unusable as the decision point: it resolves "last" from the subtype history whose head reverts to Polished after **every** settings touch (IME enable/disable, even via adb) → self-targeted silent no-op switch → returns `true` → any `on false` fallback is dead code (IMMS logs "Illegal subtype state: old subtype = null" because our IME never sets a current subtype). And `showInputMethodPicker()` was useless in the fallback state anyway (lists enabled IMEs = Polished itself). Owner spec: "entweder zurückspringen auf das letzte Keyboard mit Tasten; wenn das ich selber bin, soll die Tastatur-Systemeinstellungen aufgehen — der User will eine Tastentastatur, und wenn keine in der History ist, muss er in den Aktivieren-Schirm".
- **Considered**: Keep system resolution + post-check only (insufficient — the self-target trap fires in the common case, right after any settings change); read-only `enabledInputMethodList` check without history (misses "last used" semantics when several keyboards are enabled); hidden-key reads are accepted (history + `default_input_method` as string literals — reads of Settings.Secure are unrestricted; only the post-check needs a fresh provider query).
- **Tradeoff**: Relies on two hidden Settings.Secure keys (`input_methods_subtype_history`, `default_input_method`) — stable platform surface since API ~11, but undocumented. Enabled-but-never-used keyboards are not in the history → button opens the settings screen (owner-approved). 160 unit tests green; verified on S5 (settings fallback + direct switch) and installed on both test devices (S5, OnePlus 7T).

## 2026-09-07: Pulse dives to alpha 0.15 with 15% floor dwell (#69)
- **Choice**: Both pulse floors 0.45 → **0.15**: `RmsAlphaMapper.ALPHA_FLOOR` (voice layer) and `BREATH_FLOOR` (breathing layer) — lowered together because the displayed alpha is `max(breath, voice)`; a lone breath floor below the voice floor would just clamp flat at 0.45. `startBreathing()` reworked from `ofFloat(CEIL, FLOOR)` + REVERSE (1 s halves) to a **keyframe cycle** (2000 ms, infinite): fall 42.5% → **dwell 15% of the cycle at the floor** (300 ms) → rise 42.5%, `AccelerateDecelerateInterpolator` retained. Test speech thresholds re-based on the 0.15 floor (400→≥0.7, 800→≥0.8, 2000→≥0.95).
- **Reason**: Owner: "das Pulsieren geht nicht tief genug in den low-contrast Bereich hinein". Two causes: (1) floors at 0.45 too shallow; (2) perceptual — the old animator *touched* the floor only momentarily (ease-in-out, zero dwell time), so even the existing depth was barely visible. Owner confirmed the 0.15 depth is safe because speech lifts `voiceAlpha` to 0.8+ instantly via EMA — the deep range exists only during silence, by design.
- **Considered**: Keeping `ALPHA_FLOOR` at 0.45 (rejected — would mute the new depth); adaptive noise floor for the known gate-clamp problem (deferred again, see Tradeoff); alpha 0.30/0.35 (owner explicitly picked 0.15).
- **Tradeoff**: Static `NOISE_FLOOR = 200` gate stays: in a louder room (ambient RMS 250–600) `voiceAlpha` parks at 0.58–0.81 and the 0.15 depth is unreachable — the round-3 deferred "adaptive noise floor" is the prepared lever if device testing shows this. At 0.15 the rows are ~85% transparent (near-invisible) at the floor dwell — owner-accepted. Implemented via `PropertyValuesHolder.ofKeyframe` + `getAnimatedValue("breathAlpha")` (ValueAnimator has no direct keyframe overload). Verified: tests green, assembleRelease green, installed on OnePlus (S5 not connected — on-device feel check pending).

## 2026-09-07: Prominent Gboard-hardcoded-mic warning + EN-only docs (#70)
- **Choice**: README gets a **prominent callout directly under the intro** ("Gboard will never use this.") plus a sharpened "Works everywhere" bullet (delegation mechanism = system voice-input service + explicit Gboard exception) and a Troubleshooting bullet. INSTALLATION.md de-Germanized (whole German section removed — **all docs EN-only**, owner decision); keyboard recommendations per owner: **AOSP keyboard (LineageOS)** added first ("cool"), **HeliBoard marked "(F-Droid only)"**, **AnySoftKeyboard dropped** ("very old") — the `RECOGNIZE_SPEECH` intent support itself stays (app capability), only the stale example was neutralized. Samsung Keyboard hardcoding also noted.
- **Reason**: Owner: "im README möchte ich prominent sehen, dass das Mikro von Gboard NIE ein externes voice-IME nutzt". Verified via FUTO Voice Input README ("Incompatible keyboards: Gboard — hardcoded to use Google's voice input, does not support third-party options"; Samsung Keyboard likewise; delegating: HeliBoard, FlorisBoard, AnySoftKeyboard, Unexpected Keyboard, AOSP/LineageOS). README previously claimed delegation with no exception; INSTALLATION.md had it only buried in Troubleshooting.
- **Considered**: German variant of the new note (rejected — owner: "alles EN-only", extends to removing the INSTALLATION.md German section); FlorisBoard/Unexpected Keyboard in the README list (kept out — owner only endorsed AOSP/HeliBoard/Fossify/OpenBoard).
- **Tradeoff**: README gains one callout block (visual weight above the hero screenshots); INSTALLATION.md loses its German audience — deliberate owner call. Issue #70 closed same-session (commit `4c70c45`).

## 2026-09-07: Whitespace padding around committed text (#66)
- **Choice**: `InsertionSpacingPolicy` (pure object, unit-tested) pads the transcription before `commitText`: a **leading space** when the cursor sits at field start (`before` null/empty) or after non-whitespace (letters, punctuation `.,?;)`), a **trailing space** when no whitespace follows (`after` null/empty = field end). The IME reads the one-char neighbors via `getTextBeforeCursor(1,0)`/`getTextAfterCursor(1,0)` in the new `commitWithSpacing()` and applies the policy before committing.
- **Reason**: Issue #66: text inserted right after sentence punctuation glued onto the sentence ("bar.foo" instead of "bar. foo"); owner requested symmetric trailing padding ("am Ende … wenn danach kein Leerzeichen vorhanden ist"). Owner-confirmed rules: any whitespace counts (newline/tab/NBSP suppress padding); `null` neighbors (some apps don't support the text read) count as "no whitespace" → space still added — a missing separator is worse than a doubled one; whitespace already inside the transcription itself suppresses padding (no doubling).
- **Considered**: New issue for the extended scope (rejected — open #66 already covered the leading-space-before-punctuation core, extension documented in its implementation comment); restricting to real U+0020 neighbors (rejected — a newline before the insertion point would then get an extra space).
- **Tradeoff**: Padding operates on 1-char windows only (a multi-space run is fine — first char decides); NBSP needed an explicit union with `Character.isSpaceChar` because `isWhitespace()` misses it (see PITFALLS). Feel-check on device: **passed 2026-09-07** — rules are now the owner-verified baseline in `DOMAIN.md` ("evolving — refine from longer use"); issue #66 closed.

## 2026-09-07: Gear opens Settings via keyboard switch (#72) — supersedes the #51 gear-hint
- **Choice**: The IME gear no longer shows the "open from launcher" hint. Tap: pause if RECORDING → resolve the target key keyboard via the same `SwitchTargetPolicy` logic as the switch button (extracted into shared private `resolveKeyKeyboardTarget(selfId)` in `PolishedVoiceInputIME`) → **null** → open `Settings.ACTION_INPUT_METHOD_SETTINGS` (Polished settings NOT opened — nothing to type on) → otherwise `startActivity(SettingsActivity, FLAG_ACTIVITY_NEW_TASK or FLAG_ACTIVITY_CLEAR_TOP)` **before** `switchInputMethod(target)` (launch-first: the switch destroys the IME service, #65 pitfall; `CLEAR_TOP` prevents Back from landing on a stale launcher-Settings instance, #59 pitfall).
- **Reason**: #51's hint existed only because the voice IME made Settings' EditTexts untypable; #65's verified switch mechanism removes that blocker — switch to the text keyboard first, then Settings is fully editable. Owner decisions: **return path = nothing automatic** (no picker, no WRITE_SECURE_SETTINGS — user returns manually via nav-bar switcher/globe key; a fully automatic return is impossible without WRITE_SECURE_SETTINGS because only the *current* IME can `switchInputMethod` and the Polished IME service is destroyed by the outbound switch); settings closed other than back/save (home swipe, recents) → do nothing.
- **Considered**: IME picker on back/save (rejected — extra tap, owner wants nothing automatic); auto-return via adb-granted `WRITE_SECURE_SETTINGS` + `Settings.Secure.putString` on `default_input_method` (rejected — one-time per-device setup, Oplus blocked adb settings-writes); opening Polished settings without switching when no key keyboard exists (rejected — untypable fields).
- **Tradeoff**: Returning to Polished after settings is manual (2 steps via keyboard switcher); a paused dictation survives the whole detour app-scoped and auto-resumes on Polished's re-entry (#65 mechanics). `SettingsHintActivity` + hint strings stay for the mic-notification `contentIntent`. Owner smoke test on the OnePlus 2026-09-07: **PASS** (switch+settings+edit+back+auto-resume+notification-hint); "no key keyboard" fallback not exercisable there (identical to the verified switch-button path), S5 not retested — owner-accepted. Issue #72 closed.

## 2026-09-07: No leading blank at genuine field start (#73) — refines the #66 spacing rule
- **Choice**: `InsertionSpacingPolicy` splits the leading-space condition that #66 shared between field start and unreadable neighbors: `before` == **empty string** (genuine field start, position 0) → **no** leading blank; `before` == **null** (app does not support `getTextBeforeCursor`) → conservative leading blank stays. Trailing rule unchanged (field-end trailing space stays, `after` null/empty → space).
- **Reason**: Owner report after #72: dictating at position 0 in Markor inserted one leading blank too many — an empty field should not get an indent. `getTextBeforeCursor(1,0)` returns `""` at position 0, and the old `before.isNullOrEmpty()` branch treated it like "no whitespace present". Owner explicitly chose to keep the blank for the null case (#66 rationale: a missing separator mid-text is worse than a doubled space).
- **Considered**: Dropping the leading blank for null too (rejected — apps without text read would glue dictation onto the previous word); test-first-in-Markor-before-deciding-null (rejected — owner decided upfront).
- **Tradeoff**: An app that returns `""` for unreadable neighbors (instead of null) would now lose the leading blank mid-text — unknown such app; the 1-char read is the standard InputConnection contract. Policy + 19 tests updated together; DOMAIN.md rule text updated. Owner feel-check (Markor on OnePlus): **passed 2026-09-07** — field start clean, mid-text separators intact, trailing preserved. Issue #73 closed.

## 2026-09-20: IME UI batch — 1.5x lower row, no REC prefix, delete-word button, outline trash, no pause-enlarge (#90, OPEN)
- **Choice**: Lower-row buttons 48dp→72dp + `scaleX/Y=1.5` on all five (layout bounds unchanged); new `ime_delete_word_button` (⌫ `ic_backspace`) directly left of the trash — tap deletes trailing-ws + last token via pure `service/DeleteWordPolicy` (same whitespace predicate as `InsertionSpacingPolicy`), long-press clears the whole field (select-all + empty commit in batch edit, 9999-char surrounding-text fallback when no extracted text); always enabled in every state; no press-hint (long-press taken, locked by test). Flush uses new stroke-based `ic_delete_outline` (solid `ic_delete` untouched — shared with Settings dialogs). `setPausedEnlarged()` deleted entirely. `RecTimeFormatter.recording()` returns plain `m:ss`.
- **Reason**: Owner UI requests; pulse already signals recording (REC redundant); trash solid too dominant; pause-enlarge broke button equality.
- **Tradeoff**: 1.5x via view scale (not larger vectors) — ripple scales too, accepted. 261 tests green (8 new), `assembleRelease` green. Open: owner on-device visual feel-check.

## 2026-09-20: #90 follow-up — outline backspace + Settings trash, solid ic_delete deleted
- **Choice**: `ic_backspace` redrawn as stroke-based outline (same 1.6dp round stroke pattern as `ic_delete_outline`); both Settings trash usages (`item_manage_language.xml`, `item_language_dropdown.xml`) switched to `ic_delete_outline`; now-unreferenced solid `ic_delete.xml` deleted.
- **Reason**: Owner follow-up — backspace solid was as dominant as the trash had been; Settings trash cans match the IME flush icon now.
- **Tradeoff**: None — colors/tints unchanged, only fill→stroke. 261 green + `assembleRelease` green. Still open: owner visual feel-check before `finish` #90.

## 2026-10-09: Settings-detour IME restore evaluated and rejected — manual return stands (#72)
- **Choice**: No code change. An automatic "switch back to Polished on Settings exit" was evaluated and rejected: (a) it is impossible with public APIs — only the currently bound IME may switch (IMMS token check); after the gear-tap `switchInputMethod(target)` Polished is unbound, so neither the IME instance nor `SettingsActivity` holds a token (`InputMethodManager.setInputMethod` / `switchToLastInputMethod` all require the CURRENT IME's token); (b) the semi-automatic `showInputMethodPicker()` on Settings exit was explicitly rejected by the owner — it would add an extra click, exactly what he does not want.
- **Reason**: Owner report of the practical flow: after Save/Back from Settings he lands in the dictation target app with HeliBoard (the key keyboard Polished switched to) still active — and HeliBoard's mic key re-invokes Polished via the auxiliary voice subtype (#46), where `ImeStartDecision` auto-resumes the paused app-scoped session (#83). The manual return is therefore a single, familiar tap, not friction worth an API workaround.
- **Tradeoff**: The #72 decision ("return to Polished is manual — nothing automatic") is reaffirmed. Framing (owner): this is an **Android-infrastructure limitation**, not a product preference — our decisions (manual return, no picker) are deliberate choices WITHIN what Android enables, not concessions. Revisit only if the platform ever exposes a public switch-back API.


**Also stored elsewhere** (ambiguous placement, cross-referenced per #206):
- [session-lifecycle.md](session-lifecycle.md) — die #192-Regel „dieselbe Ziel-App setzt IMMER fort" hat seit #290 ihre erste Ausnahme: auf einem Ziffernfeld liefert `AutoStartPolicy` `NONE`, der Take bleibt PAUSED und wird beim nächsten Textfeld fortgesetzt
- [session-lifecycle.md](session-lifecycle.md) — „2026-11-20: #174/#177 — Post-Send ist ein UI-Parkzustand, kein Controller-State"
- [session-lifecycle.md](session-lifecycle.md) — „2026-11-19: #165 — the auto-start waits for the first IME frame, and a blocked mic aborts the take"
- [session-lifecycle.md](session-lifecycle.md) — „2026-10-10: #118 Phase A shipped — insertion breadcrumb + tagged deliveries (`99b2e46`)"
- [audio-pipeline.md](audio-pipeline.md) — „2026-10-08: #116 Phase 1 shipped — no IME field rewrite (Option C), dedicated latency stream, failure-cache retry semantics"
- [workbench.md](workbench.md) — „2026-09-30: Dictation target recorded at dictation start (#102 amendment)"
- [audio-pipeline.md](audio-pipeline.md) — „2026-09-01: Compression stage feedback in the IME bar (#60)"

## 2026-12-21: #314 — Die Tastatur trägt das App-Theme

- **Welle-0-Sonde (7T, A03, Pixel 10a; hell + dunkel):** Ein Service ohne eigenes Theme
  bekam auf dem Gerät den Framework-Default ohne Tag/Nacht-Schaltung — die Ursache des
  unlesbaren IME-Dropdowns (`pitfalls/ime-field.md`, #44). Mit
  `setTheme(R.style.Theme_PolishedRecognition_Plain)` als **erster** Anweisung in
  `onCreate` **vor** `super.onCreate()` (danach wirft `InputMethodService.setTheme()`
  `IllegalStateException`, SDK-Quelle API 36 Z. 1769–1774; `selectSystemTheme` behält ein
  gesetztes Theme) ist der Dropdown in beiden Modi lesbar: hell `#212121` auf `#F0F0F3`
  (14,16:1), dunkel `#FFFFFF` auf `#191C1E` (17,13:1) auf dem 7T; A03/Pixel analog.
- **Tastatur-Layout und Code:** Wurzel `?android:attr/colorBackground` (opak, Owner-Entscheid
  2), Text und Icon-Tints `?android:attr/textColorPrimary`, LLM-Checkbox verliert
  `buttonTint` (nativ, Entscheid 4), Scrollbalken-Daumen `?android:attr/colorControlNormal`
  (Q4: auf allen drei Geräten Alpha ≥ 0x80 — A03 `#CC8F8F8F`/0xCC, 7T/Pixel deckend;
  unterscheidbar und sichtbar schwächer als der Vordergrund), `applyAlpha()` liest nur
  `textColorPrimary` aus dem Theme-Kontext
  und `recording_pulse_red` aus `R.color` — die redundanten `setTextColor`/`imageTintList`-
  Zeilen sind weg. Die vier alten IME-Rollen (`recording_overlay`, `recording_text_primary`,
  `recording_icon_tint`, `recording_divider`) sind gelöscht; der #44-Dropdown-Row trägt
  Theme-Textfarbe ohne eigenen Hintergrund.
- **Live-Moduswechsel (7T-Befund):** Auf OxygenOS bleiben bei lebendem IME-Service
  (`onConfigurationChanged`, gleiche PID) die Framework-Attribute des Theme-Objekts im
  alten Modus stehen (colorBackground/colorForeground/colorAccent/listDivider stale),
  während A03 und Pixel sie aktualisieren. Deshalb wird der Input-View pro
  `onCreateInputView` mit einem frischen `ContextThemeWrapper(this,
  R.style.Theme_PolishedRecognition_Plain)` inflatiert (`uiContext`) und `applyAlpha()`
  liest über diesen Kontext; damit trägt die Owner-Checkliste „Hell/Dunkel im offenen
  Tastaturwechsel ohne Neustart" auch auf dem 7T.
- **Q1/Q2/Q4:** Q1 = `colorForeground` + View-Alpha 0,3 für `SettingsDivider` und die
  Workbench-Hairlines (`listDivider` bringt auf A03 18-dp-Insets und ist auf 7T/Pixel mit
  12 % Alpha praktisch unsichtbar; seit #333 die eine Rolle `res/color/line.xml`);
  Q2 = „Bleiben" der dunklen Toast-Pille — abgelöst durch #333 (alle Toasts sind
  Android-System-Toasts); Q4 = `colorControlNormal`. Die Entscheidungen stehen im
  Issue-Kommentar zur Sonde.
- **Abgelöst:** die eigene Tag/Nacht-Palette vom 2026-06-16
  (`recording_overlay`/`recording_text_primary`/`recording_icon_tint`/`recording_divider`),
  die expliziten Dropdown-Farben (schwarz auf weiß) und der #44-Pitfall in seiner alten
  Form.
- **Owner-Abnahme (2026-12-21, OnePlus 7T `f6de166c` + Samsung A03 `R7SRB06XF5K`, hell +
  dunkel):** abgenommen — inklusive Live-Hell/Dunkel-Wechsel am 7T (kein Stale-Theme);
  Schlussbericht 7919907126, Issue mit dem Wissens-Commit geschlossen.
