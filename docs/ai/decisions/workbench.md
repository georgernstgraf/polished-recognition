---
type: Decisions
title: Decisions — Workbench
description: The Workbench pages, the entry model, the polish sites, the unfinished-dictation ring and its actions.
tags: [knowledge, decisions, workbench]
generated: { by: opencode/knowledge-persistence, at: 2026-12-20T09:45:00Z }
status: stable
---

# Decisions — Workbench

Moved out of `DECISIONS.md` in #206; entries are verbatim. New decisions in this area are appended here.

## 2026-12-27: #339 — Beschädigte Diktatdateien werden sichtbar, nicht still übersprungen

Owner-Entscheide F1–F5 aus der Triage-Runde (2026-12-27):

- **F1 — Seite im Ring plus Einmal-Toast pro Prozess:** Eine Datei in `filesDir/dictations/`, die nicht als Diktat ladbar ist, wird eine eigene Ring-Seite (`WorkbenchPage.Damaged(entry)`) — read-only, nicht fokussierbar, kein Text, When-Line mit Grund (`damaged — could not be read` / `the file is empty` / `no dictation id`), Hint, Dismiss mit Bestätigungsdialog; beim ersten Workbench-Eintritt eines Prozesses zusätzlich ein Toast „1 dictation could not be loaded“ / „%1$d dictations could not be loaded“ (`plurals workbench_damaged_notice`, ≤ 70 Zeichen, `ToastTextPolicyTest`), gesteuert über `WorkbenchActivity.damagedNoticeShown` (`internal`, Test-Reset in `@Before`).
- **Schaden heißt nur, was die App nie selbst schreibt:** Parse-Fehler (`UNPARSEABLE`), leere Datei (`EMPTY_FILE`), fehlende/blanke `id` (`BLANK_ID`). Eine gültige JSON mit leerem `raw` schreibt die App selbst beim Leeren des Raw-Felds — sie bleibt ohne Seite und ohne Toast.
- **F2 — `.json.tmp` nur über die Restore-Seite:** Ein parsebarer `<id>.json.tmp` ohne lesbares `<id>.json` wird **nicht** still als Diktat übernommen (die id-Adressierung läuft über `fileFor(id)` = `<id>.json`; ohne Umbenennung wäre der Eintrag für `update()`/`pruneToSize()`/`clear()` unerreichbar), sondern als `TEMP_RESTORABLE`-Seite mit expliziter „Restore“-Aktion (Store: `restoreTemp(fileName)` benennt zu `<id>.json` um, prüft die id auf Pfadsicherheit, überschreibt nie ein existierendes Ziel). Unparsebarer `.json.tmp` ohne gültiges `.json` → `TEMP_UNRECOVERABLE`-Seite ohne Restore; ein `.json.tmp` neben einem **lesbaren** `.json` ist ein veralteter Rest und bekommt keine Seite. Ein Restore lehnt bei existierendem Ziel ab — neben einem beschädigten `.json` gelingt er erst nach dessen Dismiss.
- **F3 — kein FIFO-Beitrag:** Beschädigte Dateien zählen nicht gegen den Cap, `pruneToSize()` fasst sie nicht an; nur die explizite Dismiss-Aktion (`discardDamaged(fileName)`) löscht sie. `loadAll()` bleibt in Signatur und Ergebnis unverändert; `loadDamaged()` teilt sich mit ihm EINEN Scan.
- **F4 — Schreibfehler als eigenes Folgeticket:** `DictationStore.write()`-Fehler bleiben hier `Log.w`; das Folgeticket **#341** („Fehlgeschlagenes Speichern eines Diktats sichtbar machen“) ist angelegt (Body-Rückverweis auf #339, kein Sub-Issue-Link).
- **F5 — externer Requester angenommen (@pmchloekingscxh).**
- **Verification:** Zielklassen + volle Suite/Lint erzwungen grün, `assembleRelease` warnungsfrei, vier Doku-Gates, `DictationStoreTest`/`WorkbenchPageTest`/`WorkbenchActionsTest`/`WorkbenchActivityTest`/`ToastTextPolicyTest` erweitert, `AppButtonPolicyTest`/`WorkbenchLayoutPolicyTest` um den fünften Aktionsknopf `workbench_restore_temp` nachgezogen. Kein Version-Bump/Release.
- **Offen:** Owner-Gerätecheck (`owner-verdict`) mit Tester-Checkliste.

## 2026-12-20: #308 — Sprach-Dropdown-Breite: echte Zeilenmessung plus Sicherheitsmarge statt Paint-Probe

- **Choice**: Die #303-Breitenmessung (`languageMeasureProbe.paint.measureText(text).toInt() + 1` + 24-dp-Zeilenpadding-Konstante + Popup-Hintergrund-Padding) ist durch das geteilte `ui/LanguageDropdownLayout` ersetzt: es inflatet das ECHTE Zeilenlayout (`item_language_dropdown.xml` bzw. im IME `ime_spinner_dropdown_item.xml`), setzt den Text auf den `language_name`-Label und misst ihn mit `UNSPECIFIED` (Schriftgröße, Typeface, Letter-Spacing, Font-Scale und Padding der Zeile gelten direkt) plus dokumentierter 2-dp-Sicherheitsmarge. `LanguageDropdownWidthPolicy` bleibt pur/zahlengetestet und addiert nur noch das Popup-Hintergrund-Padding (`ListPopupWindow` verengt die Zeilen um es); Boden `minWidth`, Deckel Bildschirmbreite − 16 dp. Die Konstanten und der `dropdownBackgroundPaddingPx`-Code sind aus `WorkbenchActivity` in den Helfer gewandert (N5); der Seam `measureLanguageOptionWidth` bleibt in der Activity und im IME-Service injizierbar.
- **Reason**: Der Owner meldete, dass „LLM, keep language" im geöffneten Dropdown umbricht. Empirisch auf dem A03 (720 px, density 320): Popup 332 px = gerenderte Textbreite (~278 px) + 24-dp-Zeilenpadding + Hintergrund-Padding — **null Reserve**; die #303-Messung traf also exakt, jede andere Systemschrift oder ein Pixel Rundung kippt in den Umbruch. Die echte Zeilenmessung beseitigt jede Paint-Drift, die Marge die Null-Reserve.
- **Tradeoff**: Kein Abschneiden/`singleLine`-Ellipsis als Ersatz (Text bleibt vollständig sichtbar, Q4); erst jenseits des Caps greift die bestehende Ellipsis. `item_language_dropdown.xml` bleibt unverändert (Oberfläche gleich). Kein Version-Bump/Release/Screenshot-Lauf.
- **Verification**: `LanguageDropdownLayoutTest` (Zeilenmessung = direkte Label-Messung + Marge, für Workbench- und IME-Row; `dropDownWidthPx` = Policy mit injiziertem Seam), `LanguageDropdownWidthPolicyTest` (längster Nicht-Monospace-Eintrag gewinnt + Hintergrund-Padding), `WorkbenchActivityTest` (geöffnete Breite über Seam/Policy/Rebuild), `ImeLanguageDropdownTest`, volle Suite/Lint/Release/Doku-Mockup-Gates.
- **Offen**: Owner-Gerätecheck (Workbench- und IME-Dropdown so breit wie der längste Eintrag, kein Umbruch).

## 2026-12-19: #305 — Summary survives edits; re-polish regenerates it in the same LLM request

Die bindenden Entscheidungen F1–F5 aus dem freigegebenen Plan:

- **A — Summary überlebt jeden Edit:** `DictationStore.updateRaw` und `updatePolished` lassen `summary` + `summaryLanguage` stehen (nur `polished` fällt weg); `replaceRawWithPolished` und `clearPolishedKeepingSummary` behalten sie wie bisher; **nur `applyPolish`** ersetzt oder löscht sie. `WorkbenchActivity.storedSummaryFor` ist gelöscht — kein Reuse mehr, jedes explizite ✦ fragt neu an. Der Page-Swap in `commitEdits` bleibt, damit `summaryOf`/`summaryOfShownPage` (Share/Stamp) die erhaltene Summary sehen.
- **B — Ein kombinierter Request:** `TranscriptionPipeline.PolishResult(text, summary?)` + `polishWithSummary(rawText, targetLanguage)` schicken Polish-Prompt, editierbaren Summary-Prompt und einen finalen sprachneutralen JSON-Output-Contract (Code-Konstante, NICHT in `prompts.json`, kein `response_format`/JSON-Mode) in EINEM Chat-Request. Der Contract bindet die Summary-Sprache ausdrücklich an das `text`-Feld (die bereinigte Mitschrift), nicht an den Roh-Input. Gates (`isOnline`/`canReach`) feuern genau einmal vorab. Leerer Summary-Prompt bleibt der Aus-Schalter: ein Plain-Polish-Request, `summary = null`.
- **F1 — Fallback-Summary-Fehler:** Gelingt der Plain-Polish-Fallback, scheitert der separate Summary-Call, liefert `polishWithSummary` `Result.success(PolishResult(text, null))` ohne Toast (und `applyPolish(..., null, ...)` löscht eine alte Headline, F2). Scheitert der Plain-Polish, ist es `Result.failure` und nichts wird geschrieben.
- **F2 — Leere/fehlende Summary löscht:** `applyPolish` speichert `summary = null` + `summaryLanguage = null` für (a) leere/fehlende Combined-Summary, (b) den F1-Fall, (c) leeren Summary-Prompt bei vorhandener Vor-Summary. `""` wird nie gespeichert.
- **F3 — Output-Contract:** feste Code-Konstante als letzter Block im System-Content, sprachneutral (kein hart kodiertes „single-line headline"), `assets/prompts.json`/`PromptStore.KEY_SUMMARY` textgleich, kein neuer Key, kein Schema-Wandel.
- **F4 — Öffentliche Methoden:** `TranscriptionPipeline.polish` und `.summarize` bleiben öffentlich als Fallback-Bausteine; nur `WorkbenchActivity.summaryRunner` (und `storedSummaryFor`) sind gelöscht.
- **F5 — Kein Fallback bei Fehlern:** HTTP-/Provider-/Offline-/LAN-Fehler liefern direkt `Result.failure` ohne zweiten Request; „unparseable" schließt eine 2xx-Antwort mit leerem/blankem Inhalt ein und führt zu genau EINEM Fallback (Plain-Polish + separater Summary-Call, Summary nur bei nicht-leerem Prompt). Der Fallback über `polish`/`summarize` prüft deren Gates erneut (gewollt, dokumentiert).
- **Parser (#305 N1/N3):** String-/Escape-bewusster Scanner extrahiert balancierte `{...}`-Kandidaten (plain, Fences, Prosa, mehrere Kandidaten → erster parsebarer mit `text`-Feld), normalisiert unescapte CR/LF/TAB in String-Literalen, dann strikter `Gson`-Adapter (nicht lenient); typisiertes DTO mit nullable Feldern. Fehlendes `text` = Parse-Fehler; gültiges JSON mit blankem `text` und blanker `summary` = legitime Antwort `PolishResult("", null)`.
- **Tests/Doku:** `DictationStoreTest`, `WorkbenchActivityTest`, `WorkbenchShareTest` (Regression polish → promote → Raw-Edit → Share sendet `EXTRA_SUBJECT`), `TranscriptionPipelineTest`; `CONVENTIONS`/`DOMAIN`/`ARCHITECTURE`/`help.html`/`state/workbench.md` nachgezogen; `docs/FEATURES.md` erst beim Issue-Abschluss (Owner Workflow).
- **Offen:** Owner-Gerätecheck (`owner-verdict`; langes Diktat → ✦ → Promote → leichter Raw-Edit → Teilen ⇒ `EXTRA_SUBJECT`; zweiter ✦ ⇒ frische Summary in genau einer Chat-Anfrage; leerer Summary-Prompt ⇒ kein Subject).

## 2026-12-19: #303 — Workbench-Verfeinerungen: Porträt-Zweizeiligkeit, Dropdown-Breite, Preview-Tipp ohne Tastatur, Chevron-only, Preview-Scrollbar

- **Q1 — Leiste im Porträt zweizeilig:** `raw_bar_row_line` (FlexRow-Kind zwischen `raw_bar_polish` und `raw_bar_wrap`, `match_parent`, 1 dp als Kandidat, `@color/recording_divider`, keine Margins) ist im Porträt `VISIBLE` (`RawBar.setPortrait`, Orientierung aus `resources.configuration`), im Landscape `GONE`; als Vollbreiten-Kind bricht es vorher/nachher, Zeile 1 = toggle · language · promote · polish, Zeile 2 = wrap · copy · share pick · share direct. Landschaft bleibt der bisherige `FlexRow`-Umbruch; `FlexRow` malt weiter nie (`dispatchDraw`-Verbot #296).
- **Q2 — Sprach-Dropdownbreite:** die GEÖFFNETE Liste ist so breit wie der breiteste aktuelle Optionstext (`LanguageDropdownWidthPolicy.maxOptionWidthPx`, pure) + Zeilen-Padding (24 dp) + Popup-Hintergrund-Padding (N1) — floored auf `minWidth`, gedeckelt auf Bildschirmbreite minus Margin; Messung über den injizierbaren Seam `measureLanguageOptionWidth`, Liste aus `LanguageDropdownAdapter.items()` (filter-/rebuild-aktuell), `setDropDownWidth` vor jedem `showDropDown()`. Zugeklappt bleibt `wrap_content`/56-dp-Untergrenze (`refreshLanguageWidth`), Settings bleibt unverändert.
- **Q3 — Preview-Tipp beim Raw-Feld:** `openFromPreview(isRaw = true)` setzt weiter Fokus (Feld offen/editierbar), ruft aber nicht mehr `requestKeyboard`; die Tastatur kommt beim Tipp in eine Stelle des Felds. Leftover-Pfad unverändert; `revealSoftKeyboard`/`requestKeyboard` bleiben für Hand-over/Ankunft.
- **Q4 — Zugriffs-Knopf:** `field_toggle_icon`/`ic_field_raw`/`FieldToggle.setIcon` gelöscht; nur `field_toggle_chevron` bleibt, 32 dp × 32 dp, `android:scaleType="fitCenter"` (der 24-dp-Vektor skaliert in die 32-dp-Box hoch), Root bleibt 48-dp-Ziel mit borderless Ripple.
- **Q5 — Preview-Scrollbalken:** `isVerticalScrollBarEnabled = bothCollapsed` auf beiden Preview-Scrollern (ohne Overflow-Unterscheidung; `applyPreviewScrollbars` am Anfang von `applyPreviewHeights`), also Balken an nur wenn BEIDE Felder zugeklappt sind; XML `scrollbars="vertical"`/`fadeScrollbars="false"` bleiben Grundausstattung. Annahme „ohne Überlauf kein Thumb“ ist nicht am Gerät geprüft.
- **Offen:** Owner-Gerätecheck (eine gemeinsame Checkliste auf dem #303-Build inkl. der von #303 unberührten #302-Punkte; Liniendicke == Spinner-Unterstreichung, Dropdown-Breite, Preview-Tipp ohne Tastatur, Chevron-Größe, Scrollbar im aufgeklappten Fall). Kein Version-Bump/Release/Screenshot-Lauf.

## 2026-12-19: #302 — Workbench-Verfeinerungen: EINE obere Leiste, Theme-Grund, gemeinsame Vorschau-Policy, Promote-Icon, Long-Press-Only, sprachunabhängige Summary, Copy/Share-Textentscheidung, rotierender Stern

Alle Entscheidungen Q1–Q12 aus dem freigegebenen Plan:

- **Q1 — Leistenfolge:** die untere `polished_bar_bottom` ist gelöscht; EINE Leiste
  `raw_bar_top` mit Reihenfolge `raw_bar_toggle` · `raw_bar_language` · `raw_bar_promote`
  · `raw_bar_polish` · `raw_bar_wrap` · `raw_bar_copy` · `bar_share_pick` ·
  `bar_share_direct`; alle festen Kinder 48 dp, Sprache variabel. `bar_share_pick`/
  `bar_share_direct` existieren einmal; `workbench_bar_polished.xml`, `ui/PolishedBar`
  und `polished_bar_bottom` sind gelöscht, `DuplicateIncludedIds`-Suppression entfällt.
- **Q2 — Sticky:** die obere Leiste klebt über die ganze Seite (`raw_bar_top` bis
  Unterkante `workbench_content`), `heldBars = 1`; `workbench_bottom_spacer` und
  `StickyBars.bottomTranslation` sind gelöscht.
- **Q3 — Trennlinien:** zwei 2-dp-`recording_divider`-Hairlines über/unter der Pille,
  volle Maskenbreite, keine Margins — dünner als der 4-dp-Feldtrenner, dicker als die
  Spinner-Unterstreichung (Gerätecheck).
- **Q4 — Hintergrund:** Workbench-Root ohne eigenes Background (Theme-Default wie
  Settings); Leiste maskiert in `?android:attr/colorBackground` (opak, gleich
  `windowBackground`, am inflatierten View gepinnt); die Warm-Rollen `surface`/
  `surface_card`/`card_outline` bleiben unangetastet deklariert.
- **Q5 — Preview-Policy:** sieben sichtbare Zeilen sind in jedem collapsed-Zustand
  Untergrenze (auch kleines Fenster, Seite scrollt; `MIN_PREVIEW_LINES` gelöscht);
  beide collapsed wachsen gleich/ gleichzeitig ab der Untergrenze bis zur
  natürlichen Texthöhe, Rest fällt an das andere Feld; eines expanded = ungedeckelt,
  das zugeklappte bekommt den Rest bis Fensterunterkante (mindestens sieben Zeilen;
  bei offenem Polished: `H − paddingBottom − rawTop − dividerBlock −
  heightPolishedField`, N10-Fixpunkt); nie 0; PAGE-Koordinaten; `setPreviewCap`
  idempotent.
- **Q6 — Summary:** `summaryOf` ohne Sprachenfilter (Spinner-Wechsel blendet nie aus/
  löscht nie); ~~`storedSummaryFor` verwendet die vorhandene Summary bei gleicher
  Sprache UND unverändertem Raw weiter (kein zweiter LLM-Call); Raw-Edit verwirft
  Polished + Summary~~ — **abgelöst durch #305 (2026-12-19):** `storedSummaryFor`
  gelöscht, jedes ✦ fragt frisch an, Raw-Edit/Replacement-Polish/Promote/Long-Press
  behalten die Summary.
- **Q7 — Long-Press:** auf offenem `workbench_polished` UND allen drei Preview-Views
  (`workbench_polished_preview_scroll`, `workbench_polished_preview`,
  `workbench_none_yet_polished`, spiegelgleich zum Tap); sofort ohne Dialog/Toast;
  löscht nur Polished (`DictationStore.clearPolishedKeepingSummary`), Summary bleibt;
  Compose-Slot leert nur in-memory; leeres Feld/Leftover no-op; `isLongClickable`
  folgt `clearPolished`; Tooltip statt contentDescription (N14).
- **Q8 — Copy/Share:** eine Textentscheidung (`polishedField` wenn nicht leer, sonst
  `rawField`) für Copy, Share-Pick und Share-Direct; Copy commitEdits zuerst (N3),
  kein Subject; Share/Direct commitEdits zuerst, Subject = vorhandene Summary;
  Wrap genau einmal.
- **Q9 — Promote-Icon:** neues 24-dp-Vektor `ic_promote.xml` nach U+21EF
  (`#FF000000`, Tint `?android:attr/textColorPrimary` an der Usage-Site), keine
  Textglyphe; `workbench_promote` wandert in die obere Leiste.
- **Q10 — KI-Stern:** während `polishing` kontinuierliche 360°-Rotation (linear,
  1 s, endlos) zusätzlich zur 0.4-Alpha-Dimme; `RawBar.setPolishing` idempotent
  (updateChrome läuft je Tastendruck), Stopp + Reset auf 0° bei Erfolg/Fehler/Cancel/
  destroy.
- **Q11 — Mistkübel:** beide Trash-UIs, `raw_bar_trash`, `DictationStore.delete`,
  `deleteDictation`/`showDeleteDictationHint`, `workbench_delete_dictation(_hint)`
  gelöscht; `pruneToSize`/Auto-Eviction bleibt der einzige Löschweg; `ic_delete_outline`
  bleibt (IME/Settings).
- **Q12 — Spinner:** Ursache war der Hint `@string/workbench_language` in der
  Breitenmessung; `android:hint`/`textColorHint` entfernt, Label als
  `contentDescription`, `minWidth 56 dp` bleibt, `RawBar.refreshLanguageWidth` nach
  jedem `setText`; Gerätecheck wegen Robolectric-Textmetrik.

**Abgelöste Regeln:** #279 (unterer Preview-Deckel bis zur Pille, 2-Zeilen-Boden),
#295/#296-Leistenregeln (zwei Leisten, `@color/surface`-Maske, `raw_bar_trash`),
#271-Sichtbarkeitsbindung der Summary an die Spinner-Sprache, #291 Q7
(„einziger Trenner-View" — jetzt Feldtrenner plus zwei 2-dp-Hairlines). Die
Owner-Skizzen (`workbench.html.sketch`/`workbench.css.sketch`), der Galerie-Text
(`index.html`) und die README-Regel `id` vs `class` für das nun einmalige
Teilen-Paar bleiben bis zum ersten `public-docs`-Lauf alt (N1-Ausnahme, im HANDOFF
vermerkt); `docs/design/ui/workbench.html` ist für #302 von Hand nachgezogen, damit
`check-ui-mockup.py` grün bleibt.

## 2026-12-17: #296 — Workbench-Feinschliff: flaches Share-Paar in beiden Leisten, keine Trennstriche, Spinner nach ✦, Line-Wrap an die Auslieferungsgrenze

> **Leisten-Regeln abgelöst durch #302 (2026-12-19): eine obere Leiste, untere Leiste/PolishedBar gelöscht, Share-Paar einmal, Copy/Share mit gemeinsamer Textentscheidung** — die Line-Wrap-Grenze und die 24-dp-Logo-Box bleiben.

- **Direct-Share flach in beiden Leisten.** `workbench_bar_polished.xml` trägt
  `bar_share_pick`/`bar_share_direct` jetzt als zwei flache 48-dp-Geschwister
  (wie die Raw-Pille); `workbench_bar_share.xml` und `ui/DividedRow` sind
  gelöscht. Am Direct-Button entfällt das 8-dp-Padding; `SharePair.showTarget`
  pinnt das fremde Logo in einer 24-dp-`DrawableWrapper`-Box (`ICON_DP = 24`,
  Style-Skalierung 1.2× bleibt) — ohne Padding würde `ImageView` ein
  intrinsikloses Logo auf den 48-dp-Content-Rect aufblasen.
- **Senkrechte Trennstriche entfernt.** `FlexRow` misst und layoutet nur noch
  (kein `dispatchDraw`, `measuredRows` weg); `ui/RowDividerPainter` ist mit
  gelöscht. Der waagrechte `workbench_field_divider` bleibt unverändert.
- **Wrap-Spinner auf Position 5.** Raw-Reihenfolge jetzt toggle · language ·
  trash · copy · polish · `raw_bar_wrap` · share-pick · share-direct;
  Verhalten/Store des Spinners unverändert.
- **Line-Wrap an der Auslieferungsgrenze (Q1/Q2).** `TranscriptionPipeline`
  gibt ungebrochen zurück (`finishTranscription`/`polish`; der
  `callerPackage`-Parameter entfällt). `VoiceSessionController` wrappt den
  Erfolgstext einmal vor `recordSessionOutcome`/`deliver` mit
  `settings.wrapWidthFor(sessionCallerPackage)` — global für `null`/unbekannt,
  per-App-Override wenn bekannt, **UNVERÄNDERT für das eigene Paket**
  (`LlmTargetPolicy.forcesRaw` als Prädikat; Q2: Workbench-Felder und eigene
  Settings-Textfelder bleiben ungebrochen). `sessionCallerPackage` folgt dem
  `sessionForcedRaw`-Lebenszyklus (Reset in `beginRecording`, nicht in
  `finally`/Cancel/Flush). `pendingResult`/Held-Delivery erben den gewrappten
  Text; `session.json.finalText` zeigt ihn. Workbench-Anzeige und
  `DictationStore` bleiben ungebrochen; `WorkbenchActivity.deliver` wrappt
  global einmal für die Zwischenablage, die vier Share-Wege wrappen den Payload
  global einmal (Chooser und Direct, fallback ohne Doppel-Wrap). **Neues
  Verhalten:** Copy/Share Polished wrappen erstmals (vorher ungewrappt).
  Recovery/Leftover speichert ungebrochen; keine Migration.

## 2026-12-17: #295 — Workbench-Design: Ein-Pillen-Raw-Leiste, Seitenfarbe statt Grün, Option A, neue Icons, Raw-Löschen, Tabellen-Icon

> **Teile abgelöst durch #302 (2026-12-19):** Maske jetzt `?android:attr/colorBackground` (Theme-Default, Root ohne Background), eine Leiste, `raw_bar_trash`/`DictationStore.delete` gelöscht, Reihenfolge mit `raw_bar_promote`/`raw_bar_copy`, Promote-Icon U+21EF; die Ein-Pillen-Struktur, `ui/FlexRow`, Icons (außer `ic_promote`) und die IME-Leiste bleiben.

Der Owner hat die Skizzen in `docs/design/ui/` (`workbench.html.sketch`/`workbench.css.sketch`)
als fertige Spezifikation freigegeben (Owner-Plan aus der Design-Session). Umsetzung:

- **Raw-Leiste = EINE Pille `raw_bar_one_pill`.** Äußerer `raw_bar_top` ist ein
  `FrameLayout` mit der opaken Seitenfarbe `@color/surface` als Sticky-Maske und
  Padding 8/4 dp; darin genau eine Pille `raw_bar_one_pill` (`ui/FlexRow`,
  `app:flexWrap="true"`) mit flachen 48-dp-Kindern in Skizzen-Reihenfolge:
  Toggle · Language (`wrap_content`, `minWidth 56dp`, Ellipsis) · Wrap-Spinner
  (48 dp) · `raw_bar_trash` · Copy · Polish · Share-Pick · Share-Direct.
  `WorkbenchBarPolicy.twoRows`, die Zeilen-Module `workbench_bar_raw_head.xml`/
  `workbench_bar_raw_actions.xml` und `SharePair.distributeAsColumns` sind
  gelöscht; die reine Arithmetik lebt in `ui/FlexRowPolicy` (`rows` = Division
  der Zeilen, `positions`/`gaps` = Ganzzahl-`space-between` mit außen→innen
  verteiltem Rest und Tie-Break linke mittlere Lücke). Die Divisions- und
  Palindrome-Zahlentests stehen in `FlexRowPolicyTest`.
- **Polished-Leiste Option A.** `ui/FlexRow` (`app:flexWrap="false"`),
  `justify-content: space-between`, drei feste 48-dp-Quadrate, Share-Paar als
  das eine Modul `workbench_bar_share.xml` (wrap_content, 96 dp); keine
  `0dp`/Gewicht-Spalten mehr.
- **Kein Grün, keine Pille.** Beide Leisten maskieren in `@color/surface`
  (Q1: optisch transparent wie die Seite, aber opak gegen durchscrollenden
  Inhalt); `accent_pill.xml` und die Rollen `pill_accent`/`pill_content` sind
  gelöscht. Icon-/Feld-Tint und Sprach-/Wrap-Text sind die Theme-Textrolle
  `?android:attr/textColorPrimary`; `SurfacePaletteContrastTest` pinnt die
  Theme-Paare auf `surface`/`surface_card` und die Verdrahtung.
- **Trennstriche.** Gemeinsamer `ui/RowDividerPainter` (1 dp × 20 dp
  `@color/recording_divider`, vertikal mittig in der Zeile, horizontal in der
  Lücke zwischen sichtbaren Nachbarn derselben Zeile); `ui/FlexRow` und
  `ui/DividedRow` (Share-Modul) nutzen ihn. Nie zwischen Zeilen.
- **Neue Icons.** `ic_copy` (zwei überlappende abgerundete Rechtecke, Outline),
  `ic_share` (runde Drei-Knoten), `ic_delete_outline` (sauberer Outline-Papierkorb
  mit Deckel/Griff, weiter 24 dp/1.6, ohne eigenen Tint — alle geteilten
  Nutzungsstellen tinten am Usage-Site: IME `@color/recording_icon_tint`, beide
  Workbench-Leisten und `item_manage_language.xml:delete_button`
  `?android:attr/textColorPrimary`, Dropdown-Zeile per Code
  `delete.imageTintList = label.textColors`; `DeleteIconTintPolicyTest` pinnt
  das), `ic_polish` (24 dp, EIN aufrechter vierzackiger Stern; die
  180°-Drehung an `raw_bar_polish` entfällt), Papierflieger in `ic_send`
  (`#FF000000`, IME tintet am Usage-Site) und `ic_share_target_placeholder`
  (untinted, `@color/text_primary_enabled`).
- **`raw_bar_trash`.** Tap zeigt nur den Toast-Hinweis
  `workbench_delete_dictation_hint` („Touch and hold this button to delete the
  whole dictation."), löscht nie; Long-Press löscht das GESAMTE Diktat
  (Raw + Polished + gespeicherter Eintrag) sofort, ohne Dialog/Undo.
  Content-Description/Tooltip: `workbench_delete_dictation` („Delete the whole
  dictation — touch and hold"). `DictationStore.delete(id)` neu; Enable
  `deleteDictation = hasRaw && !polishing` (leerer Compose-Slot/Leftover/Polish
  disabled); im Compose-Slot nur in-memory leeren (Seite bleibt), gespeichert
  `store.delete(id)` + `reload(Selection.Stored(id))` → `applyPages`-Fallback
  auf frischen Compose-Slot; Take/Controller bleiben unberührt.
- **IME-Workbench-Icon.** Tabellen-Silhouette (`table.svg` /
  `ic_workbench-variant-table.xml`, 24×24, eine Füllfarbe,
  `ic_workbench.xml` mit `android:tint="@color/recording_icon_tint"`); löst
  Variante C (Ablage) ab. **Abgelöst durch #306 (2026-12-19):** aktive Variante
  ist **tools** (`variant-tools.svg` / `ic_workbench-variant-tools.xml`, das
  vom Owner gelieferte Werkzeug-SVG, auf 24×24 normalisiert; `ic_workbench.xml`
  mit `android:tint="@color/recording_icon_tint"`).

**Abgelöst** sind die Leisten-Regeln aus #270/#291 (grüne `accent_pill`,
vier/„drei Leisten gleich"), #265 (`WorkbenchBarPolicy.twoRows`, Spalten,
`DividedRow` als Pillen-Wurzel) und der #288-Zeilenmodul-Zuschnitt; das
Tipp-Modell (#288 Q1), die #291-Trennstrich-View und das Kleben bleiben.

## 2026-12-16: #291 — ZWEI Leisten plus fetter Trennstrich: die Naht-Leiste fällt, alle Funktionen bleiben per Icon erreichbar

> **Leisten-Regeln abgelöst durch #295/#302; #291 Q7 („einziger Trenner-View") ist durch #302 Q3 abgelöst:** Feldtrenner plus zwei 2-dp-Hairlines an der oberen Leiste.

> **Leisten-Regeln abgelöst durch #295 (2026-12-17): Ein-Pillen-Raw-Leiste, Seitenfarbe statt Grün, Option A, neue Icons, Raw-Löschen, Tabellen-Icon.**

Der Owner hat die mittlere Leiste entfernt haben wollen („Werkbank: Mittelstreifen
entfernt") und eine Icon-Prüfung verlangt. Die #288-Naht-Leiste war eine
Dublette (Raw-Kopf + Raw-Aktionen + die zwei Polished-Aktionen ✕/⇧); nach ihrem
Wegfall trägt die Seite **zwei** Leisten:

- **Zwei Leisten, ein Trennstrich.** `raw_bar_top` (Raw: Zugriff · Sprache ·
  Umbruch · ✦ · Copy · Teilen-Paar) und `polished_bar_bottom` (Polished:
  ✕ · ⇧ · Copy · Teilen-Paar) — dazwischen `workbench_field_divider`, ein
  `View` mit 4 dp Höhe, `@color/recording_divider`, vollem Inhaltsmaß innerhalb
  des 16-dp-Randes und 8 dp Margin oben/unten (Owner-Beschluss Q1), in jedem
  Zustand sichtbar. Gelöscht: `workbench_bar_middle.xml`, `ui/PolishedActions`,
  `ui/RawBar(extraColumns)`, die Spiegelung von Sprache/Umbruch/`sharePairs` auf
  eine zweite Leiste.
- **Kleben neu hergeleitet (Q4).** Raw-Bereich = [Oberkante `raw_bar_top`,
  Oberkante Trennstrich], nur oben klebend; Polished-Bereich = [Unterkante
  Trennstrich, Unterkante `polished_bar_bottom`], nur unten klebend;
  `heldBars = 1` beidseitig (seit #291 Pflichtparameter, kein Default `= 2`
  mehr); `pinBars` nimmt beide Leisten optional. Der Trennstrich liegt zwischen
  den Bereichen, die untere Leiste liegt nie auf ihm. Beim Raw-Editieren ist
  `bottomOccupied = 0` — nicht weil `bottomTranslation` dort 0 liefert, sondern
  weil keine Raw-Unterleiste mehr existiert und die Polished-Leiste höchstens
  bis zur Trennstrich-Unterkante steigt.
- **FieldToggle ohne `belowField` (Q5, Haus-Praxis).** Die 2-Fall-Regel
  (`rotation(expanded)`: zu −90°, offen 0°) ersetzt vier Chevron-Fälle; der
  180°-Zweig und `RawBar.setExpanded(expanded, belowField)` fallen.
- **Icon-Prüfung bestanden.** Jede Funktion hat eine erreichbare Kontrolle in
  der oberen oder unteren Leiste (bzw. den unveränderten Dropdowns/Leftover-
  Buttons); entfallen sind ausschließlich die Dubletten der Naht-Leiste. Ein
  Layout-Pin in `WorkbenchLayoutPolicyTest` listet die verbleibenden
  Aktions-Ids beider Leisten; die Regel „keine Trenner-Views" bleibt für
  Leisten-Zeilen und pinnt als einzige Ausnahme
  `containsExactly("@+id/workbench_field_divider")` (Q7).
- **Design (Q1/Q2).** Skizzen aktualisiert (`<divider id="workbench_field_divider">`,
  sieben einmalige Raw-Ids von `class` auf `id`), `workbench.html` neu
  abgeleitet, Galerie-Kachel „2 Leisten + Strich", README-Vokabular `divider`.

**Abgelöst:** der #288-Eintrag unten bleibt Historie; seine Naht-Leiste
(`raw_bar_middle`), `ui/PolishedActions`, `ui/RawBar(extraColumns)` und
`heldBars = 2` sind mit #291 gestrichen.

## 2026-12-13: #288 — DREI Leisten statt vier: die Felder TEILEN die Leiste an der Naht, und Polished klappt per Tipp auf seinen Text

> **Abgelöst durch #291 (2026-12-16): die Naht-Leiste ist weg — zwei Leisten plus fetter Trennstrich; der Rest dieses Eintrags (Polished per Tipp, flache Seite) bleibt in Kraft.**

Der Owner hat die Workbench in `docs/design/ui/workbench-georg.html` und
`workbench-overview.html` „flattened und de-tangled" (beide seit `c32e1b5`
versioniert; **2026-12-13 entfernt — die Skizze gelöscht, das Strukturdokument
lebt als Skizzen-Paar `workbench.html.sketch`/`workbench.css.sketch` weiter, das
Abbild `workbench.html` ist daraus abgeleitet**) und dazu entschieden: **„follow mock-up: no toggle for polished.
New behavior of the polished text field: a tap into textfield toggles. For the
raw textfield: A tap toggles-open. Hence we need an icon to toggle-close for
raw."** Drei Entscheidungen tragen das:

- **Eine Naht-Leiste, drei Leisten pro Seite.** Statt vier Leisten (Raw oben +
  unten, Polished oben + unten, #255) trägt die Naht EINE Leiste
  (`raw_bar_middle`, `layout/workbench_bar_middle.xml`): die Raw-Kopfzeile
  (Zugriff · Sprache · Umbruch), die Raw-Aktionen (✦ · Kopieren ·
  Teilen-PAAR — es ist das Raw-Paar) **plus** die zwei Polished-Aktionen ✕ und
  ⇧ (`middle_bar_trash`/`middle_bar_promote`, `ui/PolishedActions`). Das
  Raw-Pill ist dafür in zwei Zeilen-Module zerlegt
  (`workbench_bar_raw_head.xml` / `workbench_bar_raw_actions.xml`), weil die
  Naht-Leiste BEIDE wiederverwendet — eine Definition je Zeile, eingebunden
  statt kopiert. Sechs gleiche Spalten auf Zeile 2: die Aktions-Zeile trägt
  Gewicht 4, ✕ und ⇧ je 1; `ui/RawBar(extraColumns = …)` zählt sie in
  `fixedPx`, damit neun Slots nie in EINE Zeile gequetscht werden.
- **Polished hat keinen Schalter mehr — der Tipp ist der Schalter.** Der
  `polished_bar_toggle` fällt überall weg (Layout, `ui/PolishedBar`, Mockup,
  Tests); `ic_field_polished.xml` und `workbench_polished_toggle_desc` werden
  gelöscht (Präzedenz `ic_keyboard.xml` in #155). Das offene Polished-`TextView`
  bekommt einen Klick-Listener (`togglePolishedFromField` →
  `toggleSection(isRaw = false)`); die zugeklappte Vorschau bleibt der Weg hinein
  (#258). **Raw klappt nur AUF:** `openFromPreview(isRaw = true)` bleibt
  unverändert, und `workbench_raw` bekommt bewusst KEINEN Listener — ein Tipp
  ins offene Feld ist der Cursor. Raw behält darum seinen Zuklapp-Knopf
  (`raw_bar_toggle`) in der oberen UND in der Naht-Leiste.
- **Eine Sektion, hergeleitete Klebe-Grenzen (Q8 = M1, eigener zweiter Commit).**
  Die zwei Container `workbench_raw_section`/`workbench_polished_section`
  entfallen; `ui/StickyBars` bekommt seine Grenzen pro Feld aus den
  Leistenpositionen (`rangeTop = pageTopOf(bar)`,
  `rangeHeight = pageTopOf(unten) + höhe − rangeTop`), und `heldBars` sagt der
  Arithmetik, wie viele Leisten ein Bereich hält (Raw zwei, Polished eine).
  `pinBars` nimmt einen optionalen oberen Balken (`null` für Polished). Die
  Zahlen sind identisch (vier Gleichungen im Plan §4.2); der sichtbare Gewinn
  ist null, der Nutzen ist Modellhygiene — deshalb als eigener, einzeln
  revertierbarer Commit.

**M1 umgesetzt (zweiter Commit, 2026-12-13).** Die zwei Container sind weg:
`workbench_content` trägt die flache Reihenfolge bar · Vorschau · Feld ·
Naht-Leiste · Vorschau · Feld · `0dp`-Spacer · Leiste, der 8-dp-Abstand sitzt
auf `raw_bar_top`, und die zwei Sektions-Layout-Listener sind EIN Listener auf
`workbench_content` (die Applies rufen `applyStickyBars()` zusätzlich explizit).
`pinBars` nimmt Bereiche statt Container, `scrollRawToCaret` liest
`pageTopOf(rawTop.view)`/`pageTopOf(rawMiddle.view)`, und die
`InefficientWeight`/`NestedWeights`-Suppressionen fallen mit der Sektion. Die
Gerätepunkte 6/7 (Kleben, kurze Seite) sind der Abnahmebeleg genau dieses
Commits; kippt dort etwas, wird er zurückgenommen statt in Commit 1 geflickt.

**Unberührt:** Kopf und Stempel (Q7: die `<bar>`/`<summary>`-Form der
overview-Datei ist Struktur, keine Pille), der #279-Vorschau-Deckel, die
Chevron-Regel, das IME, `app/lint.xml`.

**Owner-Skizzen sind keine Abbilder.** `scripts/check-ui-mockup.py` prüft seit
#288 die MENGE DER GALERIE (`<nav class="tiles">` in `docs/design/ui/index.html`)
statt `Path.glob('*.html')`: die zwei Owner-Skizzen bleiben versioniert und
werden nicht id-geprüft, WIP-Dateien machen den Gate nicht mehr rot (#289), und
eine Skizzen-Zeile meldet jede HTML-Datei ohne Galerie-Eintrag (Exit 2 bei
fehlender/leerer Galerie). Der Testfall dazu steht in
`scripts/check_ui_mockup_test.py` und läuft im pre-push.

## 2026-12-12: #279 — der Deckel der UNTEREN Vorschau ist der freie Platz bis zur Pille (Boden zwei Zeilen), nur wenn BEIDE Felder zugeklappt sind

> **Abgelöst durch #302 Q5 (2026-12-19):** gemeinsame Preview-Policy mit Sieben-Zeilen-Untergrenze in jedem collapsed-Zustand, gleichem Wachstum beider zugeklappter Felder, Rest bis Fensterunterkante (kein Boden mehr bis zur Pille — die untere Leiste ist weg).

Owner-Befund: zugeklappt und beide Texte lang stand das untere Feld entweder
abgeschnitten hinter der unteren Pille oder ließ einen toten Streifen bis zur
Pille stehen — beides Folge des fensterblinden Sieben-Zeilen-Deckels von #270.
Der Auftrag: „das untere Feld nimmt so viel Platz, wie zwischen seinem Oberrand
und der Pille frei ist — nicht mehr (die Pille darf nicht rausgedrängt werden),
nicht weniger (kein Abschneiden)."

- **Eine Formel, beide Symptome.** `WorkbenchPreviewPolicy.bottomPreviewCapPx`
  = freier Platz zwischen dem **Oberrand** der Polished-Vorschau (in
  PAGE-Koordinaten, `pageTopOf`) und der Unterkante der unteren Pille
  (Fensterhöhe − Oberrand − Pillenhöhe − Content-Rand), mindestens
  `MIN_PREVIEW_LINES` (2) Zeilen. Auf hohem Fenster wächst die Vorschau damit
  über sieben Zeilen (der tote Streifen schließt sich), auf kleinem schrumpft sie
  (nichts verschwindet hinter der Pille); darunter greift der Boden, die Seite
  scrollt wie zuvor und die Pille klebt am Fensterrand.
- **Nur im Zustand „beide zugeklappt".** Das Gate sitzt im Activity-Code
  (`!rawExpanded && !polishedExpanded` plus Guards `scrollRoot.height > 0` und
  `polishedBottom.view.height > 0`), die Arithmetik in der Policy. Jeder andere
  Zustand — und immer die obere (Raw-)Vorschau — bleibt beim Sieben-Zeilen-Deckel,
  byte-gleich zu #270.
- **Der Oberrand, nie die eigene Höhe.** Die Formel liest nur den Oberrand der
  Vorschau, damit ist sie ein FIXPUNKT: ein zweiter Layout-Pass ändert den Wert
  nicht. Der Oberrand ist die PAGE-Koordinate (Sektions-Top + Preview-Top) —
  der section-relative `top` ist um alles oberhalb der Vorschau zu KLEIN, der
  Deckel wäre entsprechend zu groß und würde die Pille genau rausdrängen. Der
  Deckel folgt dem Fenster (Drehung, Tastatur zu), was die #270-Klausel „der Cap
  kennt kein Fenster" für die untere Vorschau ausdrücklich zurücknimmt; für Raw
  gilt sie weiter.
- **Kein Nullwert.** `MaxHeightScrollView` liest 0 als UNGEDECKELT; die Policy
  liefert deshalb nie 0 (Boden), und ein geänderter Deckel wird nur bei echter
  Änderung geschrieben — plus das `requestLayout`, das er braucht, weil der
  Scroller ihn erst im `onMeasure` liest.
- **Trigger:** die Sektions-Layout-Listener rufen jetzt auch `applyPreviewHeights`
  — sonst bliebe der Deckel nach einem Collapse/Expand bis zum nächsten Scroll
  stehen (der Scroll-Root-Listener feuert bei reinem Kind-Wachstum nicht).

## 2026-12-12: #271 — die Kurzfassung (KF) ist ein POLISH-Artefakt: ein Slot an die Sprache gebunden, `EXTRA_SUBJECT` beim Teilen, KF in der Overview-Zeile, editierbarer Prompt

> **Amendiert durch #302 Q6 (2026-12-19):** die Sichtbarkeits-/Sende-Bindung an die Spinner-Sprache fällt — die Summary bleibt bei Sprachwechsel sichtbar und wird weiter gesendet.
> **Weiter amended durch #305 (2026-12-19):** die Wiederverwendung per `storedSummaryFor` entfällt (jedes ✦ erzeugt eine frische Summary), ein Raw-Edit/eine ersetzende Politur verwirft sie NICHT mehr, und die zwei sequenziellen Requests (Polish → Summary) werden durch EINEN kombinierten Request (`polishWithSummary`, mit Fallback) ersetzt; Promote und Long-Press-Clear behalten sie weiter.

Der Owner hat den Erzeugungszeitpunkt verbindlich entschieden: **„1 × pro Sprache.
KF wird immer zugleich mit polish angefordert, wenn sich entweder der raw text
geändert oder die Einstellung im Sprach-Spinner geändert haben."** Dazu die
Überstimmung des Frage-Siebs: der Summary-Prompt **muss** in Manage Prompts
editierbar sein, mit Reset-to-default wie die bestehenden Prompts.

- **Kein neuer Trigger.** Es gibt weiterhin genau einen Einstieg: `polishCurrent`
  (das ✦ in der Raw-Leiste). Kein Auto-Polish (#176 bleibt), kein Aufruf aus
  `render`/`updateChrome`/Watcher. Ein ✦-Tritt kostet jetzt **zwei** Requests,
  **nacheinander** — die KF wird über das Polish-ERGEBNIS gebildet (der Text, der
  geteilt würde), das ist nur sequenziell möglich. `polishing` bleibt über beide
  Requests stehen; die gedimmte ✦-Alpha ist die ehrliche In-flight-Anzeige.
- **Ein Slot, an die Sprache gebunden.** `Dictation.summary` +
  `Dictation.summaryLanguage`; `null` als Sprache ist der legitime
  „keep language"-Wert. Ein ✦ bei gleicher Sprache und vorhandener KF
  **überspringt** den zweiten Call und schreibt den gespeicherten Wert wieder
  („1× pro Sprache"). Text- oder Sprachwechsel erzeugt neu.
- **Ein Schreibvorgang.** `DictationStore.applyPolish(id, polished, summary,
  summaryLanguage)` schreibt beides in EINEM `update()` — ein `updatedAtMs`-Bump,
  kein MRU-Sprung durch einen zweiten Schreibpfad (Risiko R3). Eine leere KF wird
  als `null` gespeichert, nie als `""`; mit ihr fällt auch die Sprache weg.
- **Invalidierung.** `updateRaw`, `updatePolished` und `clearPolished` löschen die
  KF mit dem Polish-Slot (eine KF über Text, den es nicht mehr gibt, ist eine
  Lüge). **Promote behält sie** — der Text ist unverändert, und Promote ist ein
  Zug, kein neues Diktat (#208).
- **Anzeige.** `WorkbenchStamp.overview(summary, parts)` ist rein: ohne KF
  byte-gleich zu #188/#262, mit KF `"<KF> (21:48 · 570 words)"`. `summaryOf(page)`
  zeigt sie nur auf einer `Stored`-Seite und nur, solange
  `summaryLanguage == polishLanguage`; ein Sprachwechsel im Spinner blendet die
  alte KF sofort aus (die Zeile repaintet in `chooseLanguage`). Das Layout bleibt
  unverändert, eine lange KF bricht um.
- **Teilen.** `ShareTarget.send(text, subject)` ist der EINE Intent-Bauer für
  Chooser UND Direktversand (vorher baute `shareVisibleText` seinen Intent
  selbst — Risiko R5); `directIntent`/`fallbackIntent` tragen das Subject
  ebenfalls. `EXTRA_SUBJECT` nur, wenn eine nicht-leere KF existiert — kein
  leerer Extra. Alle vier Aufrufstellen (Raw/Polished × Picker/Direkt) übergeben
  `summaryOfShownPage()`; Leftover- und Clipboard-Pfad bekommen keins.
- **Der Prompt.** `assets/prompts.json` bekommt `summary` (eine Zeile, ≤ 60
  Zeichen, kein Markdown), `PromptStore.KEY_SUMMARY`/`summaryPrompt`; editierbar
  über `SettingsDraft.summaryPrompt` → `SettingsValidation.apply`, mit eigenem
  Reset-Knopf (sofortiger Store-Reset + gelöschter Draft-Eintrag, #212-Muster).
  **Ein leerer Prompt ist der Aus-Schalter**: die Pipeline sendet dann nicht
  (`TranscriptionPipeline.summarize` → Failure), es gibt keine KF und kein
  Subject. `ConfigTransfer` braucht keine Änderung — die Prompt-Prefs reisen als
  Ganzes.
- **Bewusste Lücke (Risiko R1, dokumentiert statt kaschiert):** ohne ✦ gibt es
  weder KF noch Titel. Wer das schließen will, braucht die Ablösung von #176
  (automatisches Polieren) — eigenes Issue, nicht #271.
- **Tests:** `WorkbenchStampTest` (Overview-Format), `DictationStoreTest`
  (`applyPolish`, Invalidierung, Promote behält, Legacy-`null`),
  `TranscriptionPipelineTest` (`summarize`: Prompt, Carrier, leer/offline/LAN/
  kein Provider/leerer Prompt), `PromptsActivityTest`/`SettingsValidationTest`/
  `PromptStoreTest`/`ConfigTransferTest` (dritter Prompt + Reset + Transfer),
  `ShareTargetTest`/`WorkbenchShareTest` (Subject in Chooser **und** Direkt, kein
  Extra ohne KF, Sprachbindung), `WorkbenchActivityTest` (ein KF-Request pro
  Sprache, Polish-Fehler ⇒ kein KF-Request, KF-Fehler ⇒ still).
- **NO version bump (owner policy).**

## 2026-12-11: #237 — die Design-Matrix bekommt eine budgetierte US-Modell-Lane (Owner-Freigabe)

Die Owner-Regel vom 2026-12-03 („keine Modelle amerikanischer Firmen") bleibt
für jede Agent-Arbeit in Kraft. Für **diesen einen Lauf** hat der Owner am
2026-12-11 eine budgetlimitierte Ausnahme freigegeben: die Design-Matrix #237
darf zwei US-Bildfamilien einsetzen, weil die Matrix sonst nur CN/UK-Familien
und keine US-Sicht hätte.

- **Umfang der Ausnahme:** ausschließlich der #237-Lauf (6 Familien × 4 Stile ×
  3 App-Teile = 72 Artefakte), Raster-Lane `openai/gpt-image-2.5-sunburst`,
  SVG-Code-Lane `gpt-5.6-terra` + `claude-sonnet-5.5` (beide via Cortecs).
  Keine andere Agent-Arbeit, kein Produktionscode, keine Verallgemeinerung.
- **Die Ausnahme ist befristet und gedeckelt:** harte Kappe 5 EUR kumuliert
  (OpenRouter `data.usage` in USD + Cortecs `usage.cost` in EUR), gemessen vor
  und nach jeder Zeile; bei Überschreitung bricht der Lauf ab und eskaliert.
- **Die Preis-Grundlage ist gemessen, nicht geschätzt:** die Planungsnotizen
  („Kosten 0", 0,041/0,035/0,012/0,080 $/Bild) sind überholt. Live am
  2026-12-11 über `GET /api/v1/models/<id>/endpoints`: qwen 0,003 $/Bild,
  Seedream 0,008 $/Bild, gpt-image token-bepreist (0,00003 $/Token),
  Recraft token-bepreist (0,00001916… $/Token). Details in `CONVENTIONS.md`.
- **Die Wahl bleibt beim Owner:** der Lauf produziert Anschauungsmaterial,
  die Matrix ersetzt keine Produktentscheidung; erst die Owner-Wahl eröffnet
  die Palette-Schicht (#238).

## 2026-12-10: Feedback-Runde #270, Befund 13 — der On-Eintrag RUHT: beide Sektionen zugeklappt, keine Tastatur; die Tastatur kommt nur auf Owner-Aktion

Der Owner am Gerät: der Eintritt (App-Start UND Re-Entry nach Back) zeigte beide Felder
AUFgeklappt und hob sofort die Tastatur — zwei Aktionen, die er nie befohlen hatte. **Die
Umkehr ist offiziell:** der #173-Entscheid 4 („entering the Workbench must show the soft
keyboard" samt dem OxygenOS-Focus-Retry in `onWindowFocusChanged`) und der #189-Eintragsvertrag
(„the visit starts with Raw expanded") sind WIDERRUFEN — Historie bleibt, die Texte stehen
unten. Neu:

- **Der Eintritt ruht.** `onResume` macht NICHTS mehr zum Zustand: kein `setSectionExpanded`,
  kein `requestFocus`, kein `revealSoftKeyboard`. `onWindowFocusChanged` ist mit dem Retry
  ganz entfallen. Die Sektionen behalten, was sie hatten; ein frischer Besuch beginnt
  ZUgeklappt (`rawExpanded`/`polishedExpanded` initial `false` — die #189-D15-Zeilen im
  `wireActions`-Erzwingen sind gelöscht, der Initialwert ist der ganze Vertrag).
- **Die Tastatur kommt nur noch auf Owner-Aktion:** ＋ (`newEntry()`, #173 decision 6), der
  Vorschau-Tap (#258, `openFromPreview`) und ein gestarteter Take (`onRecordingStarted()`,
  das Feld für die IME-Einfügung). Der D15-Auto-Start des EIGENEN IME im RecognitionService
  ist unangetastet — nur die Workbench fordert nichts mehr von sich aus an.
- **Der Zustand bleibt Besuchs-Besitz** (#189: nie persistiert, `setSectionExpanded` ändert
  sich nur durch Owner-Aktion) — geändert hat nur, WO er beginnt: zugeklappt, nicht offen.
  Der #270-Vorschau-Vertrag (Befunde 9+11) ist damit der Einstiegs-Zustand beider Felder.
- **Test-Seam:** der `requestKeyboard`-Seam (#258) ist der beobachtbare Kanal;
  `WorkbenchActivityTest` pinnt „onResume ohne vorherige Aktion → kein requestKeyboard,
  beide Sektionen zu". Die alten Entry-Erwartungen (Chevrons, Platzhalter-Matrix,
  Sticky-Geometrie, Vorschau-Taps) sind auf den neuen Vertrag gedreht.

## 2026-12-10: Feedback-Runde #270, Befunde 9+11 — der Vorschau-Vertrag: BEIDE Felder EINE Regel, sieben Zeilen, der Daumen ist die Aufforderung, die Position lebt EINEN Seitenbesuch

> **Abgelöst durch #302 Q5 (2026-12-19):** Sieben-Zeilen-Untergrenze bleibt, aber beide zugeklappten Vorschauen wachsen gleich bis zur natürlichen Texthöhe (Rest bis Fensterunterkante), ein offenes Feld gibt der zugeklappten den Rest, 2-Zeilen-Boden entfällt.

**[AMENDIERT 2026-12-12, #279 — für die UNTERE (Polished-)Vorschau und NUR im Zustand „beide
zugeklappt": ihr Deckel ist der freie Platz zwischen ihrem Oberrand und der unteren Pille
(Boden zwei Zeilen), sie wächst also über sieben Zeilen und folgt dem Fenster. Die obere
(Raw-)Vorschau behält alles hier Geschriebene unverändert; der neue Eintrag oben trägt die
Begründung.]**

Die zweite Befunde-Runde am selben Abnahmetag. Befund 9 (Black Screen auf ◀) war ein BUG,
keine Entscheidung: der Band-Clip wurde im FALSCHEN Koordinatenraum gezeichnet (lokaler
Space statt Content-Space — der Canvas eines Kindes ist vom Elternteil schon um −scrollY
verschoben, `StableScrollView.draw` fängt ihn also in CONTENT-Koordinaten; der Clip
`band + scrollY` war der Vertrag, live am opo bestätigt: scrollY 5891, Band 270..1146,
Überlappung mit dem Viewport im falschen Space: keine — alles schwarz, die gepinnten
Leisten eingeschlossen). **[RETIRED 2026-12-10, Befund 12: der Band-Clip als Ganzes ist
seither stillgelegt (Owner-Entscheid B — die opaken Pillen sind die Maske); die
Koordinatenraum-Diagnose bleibt als Fundgeschichte und als plattform-unabhängige Lektion
in `pitfalls/workbench.md`.]** Befund 11 ist der Owner-Vertrag (Grilling 2026-12-10, FINAL) und
revidiert Sandwich-Regel 7 (dort inline markiert):

- **Eine Regel für beide Felder (Owner: „beide gleich — eine Regel").** Zugeklappt zeigt
  jedes Feld seine graue Vorschau, gedeckelt auf **7 umbrochene Layout-Zeilen** (Wrap-Zeilen,
  keine harten Newlines), kürzerer Text natürliche Höhe, leer „None Yet". EIN Konstanten-Ort (abgelöst durch #333)
  (`WorkbenchPreviewPolicy.PREVIEW_MAX_LINES`, die Arithmetik `capPx`), EIN Test-Pin
  (`WorkbenchPreviewPolicyTest`, rein arithmetisch — `pitfalls/testing.md` verbietet die
  Textmessung) — KEIN zweiter Knopf pro Feld. **(*#279: gilt für die OBERE Vorschau; die
  untere bekommt im Zustand „beide zugeklappt" den freien Platz bis zur Pille — siehe der
  Eintrag oben und `bottomPreviewCapPx`.*)**
- **Innen scrollbar.** Der Raw-Vorschau-Mechanismus (#232 `MaxHeightScrollView`) ist jetzt
  der für BEIDE: `workbench_polished_preview_scroll` hostet die Polished-Vorschau und ihren
  Platzhalter (ein ScrollView trägt genau ein Kind), die Cap-Zuweisung läuft über die EINE
  Funktion `WorkbenchActivity.applyPreviewHeights` (7 × Zeilenhöhe + das vertikale Padding
  der Vorschau — *#279: für die untere Vorschau im zugeklappten Zustand stattdessen der freie
  Platz bis zur Pille, Boden zwei Zeilen*).
- **Der Daumen ist die Aufforderung.** `scrollbarFadingEnabled=false` (XML
  `fadeScrollbars="false"`) an beiden Scrollern: solange gescrollt werden kann, bleibt der
  Platform-Daumen sichtbar — seine Existenz sagt „da ist mehr". Kurzer Text hat keine
  Scroll-Range, der Daumen zeichnet sich nie (kein Ausblend-Logik nötig).
- **Die Scroll-Position lebt EINEN Seitenbesuch.** Layout-Churn, Tastatur auf/zu, Zu- und
  Aufklappen desselben Feldes halten sie (der #244-`scrollTo(0,0)`-Beim-Zuklappen ist
  gestorben); vergessen wird sie NUR beim Seitenwechsel (◀/▶/＋/neue Seite). Die Regel sitzt
  in `render()` am Besuchs-Schlüssel (`currentId ?: currentSession ?: compose`) — ein
  Re-Render derselben Seite (Polier-Ergebnis, Positions-Sync, Recovery-Rescan) hält die
  Position, ein echter Seitenwechsel setzt beide Vorschauen auf den Kopf. Keine Persistenz
  über Besuche.
- **Die halbe/Fenster-Geometrie von #244 ist begraben** (`WorkbenchRawHeights` mit
  `previewCapPx`/`fixedRowsPx` gelöscht): der Cap kennt kein Fenster, keine Tastatur, kein
  anderes Feld — ein IME-Wechsel verschiebt ihn nicht (getestet). **(*#279: diese Klausel
  gilt nur noch für die OBERE Vorschau; die untere plant im zugeklappten Zustand gegen den
  freien Platz bis zur Pille und folgt damit dem Fenster — bewusste Rücknahme, nicht
  Rückfall in #244: die Formel hängt am Oberrand, nicht an der eigenen Höhe.*)** Die offenen
  Felder bleiben unangetastet (#267: so hoch wie ihr Text, die Seite scrollt — der
  #257-Inset sitzt seit #270 auf dem Polished-Scroller, wie immer schon auf dem
  Raw-Scroller).

## 2026-12-10: Feedback-Runde #270 — EINE blassgrüne Pille für alle vier Leisten, der Teilen-Dummy, ✦ auf 180°, dezente Glyphen

> **Abgelöst durch #295 (2026-12-17): die grüne `accent_pill` und die Rollen `pill_accent`/`pill_content` sind gelöscht (Leisten in `@color/surface`, Icons `?android:attr/textColorPrimary`); ✦ steht aufrecht (ein Stern). Der Teilen-Dummy bleibt (jetzt Papierflieger).**

Die erste Owner-Abnahme-Runde zum fertigen Sandwich (die Abnahme ist die Session selbst) ergab
sechs Befunde; sie laufen als EINE Issue mit 6-Punkte-Checkliste (#270), Commit `64cec85`.
Diese Entscheidung revidiert Teile des Sandwich-Vertrags vom 2026-12-09 (Regeln 3, 4, 12, 13 —
dort inline markiert).

- **Alle 4 Leisten tragen DIESELBE Pille (Owner: „alle 4 Leisten in diesem grünton, aber etwas
  blasser (mehr alpha). und alle 4 Leisten gleich").** Neu: `pill_accent` = das App-Icon-Grün
  `#1B5E20` (`ic_launcher_background`) bei 30 % Alpha — die Pille ist ein TRANSPARENTER Ton über
  der Seite, kein opaker Flächen-Akzent mehr; das Rot `#D50000`/#D32F2F (`accent_red`) und das
  neutrale `neutral_pill` sind gelöscht. Die Inhaltsrolle heißt `pill_content` (hell `#404040`,
  nacht `#C0C0C0`) und bleibt EXPLIZIT gepinnt — das Disabled-Dimming des Themes darf nie auf
  die blassgrüne Pille (accent_on_red-Präzedenz #238). Kontrast wird auf dem KOMPOSIT über
  `surface` gemessen (hell `#B1C2A8`: 5,50:1; nacht `#23341E`: 7,30:1); `SurfacePaletteContrastTest`
  pinnt die Transparenz selbst als Design und rechnet mit `Contrast.compositeOver`.
- **Der Teilen-Direkt-Slot verschwindet nie (Owner: „rechts neben den share icons fehlt … das
  icon … bei ersten Mal brauchen wir da ein dummy").** Vor dem ersten Pick trägt der Chip den
  Dummy `ic_share_target_placeholder` (abgerundetes App-Quadrat in `pill_content`, also
  abgedunkelt), danach das echte, nie getinte Logo; Vergessen/Ladefehler fällt auf den Dummy
  zurück, der Tap fällt ohne Ziel auf den Picker (Bestand). Konsequenz: das Paar spannt IMMER
  zwei Spalten (Gewicht 2), die Raw-Pille plant mit fünf 48-dp-Fixspalten — „one column per
  VISIBLE button" (#265) ist abgelöst. Das ist Wireframe E's Widerruf: E („vor dem ersten
  Teilen kein Logo") galt nur bis zur ersten Geräte-Sichtung.
- **Das ✦ steht auf 180°** (Owner-Bild: „der fette Stern also wird dann rechts, die beiden
  kleinen sind dann übereinander links") — die #261-Vierteldrehung („das Schiff steigt") ist
  widerrufen; Reine Anzeige, das Asset bleibt byte-identisch.
- **Die Glyph-Skala des `WorkbenchIconButton` sinkt 1,5× → 1,2×** (Owner: „die svg icons wirken
  sehr klobig … der diamant und die sprechblase haben eine schön dezente Größe"). Geschmackswert,
  Owner-Urteil am Gerät steht aus.
- **Explizit regular, wo das OEM-Skin fettete:** das geschlossene Spinner-Label
  (`workbench_wrap_spinner_item.xml`) und das Raw-Editierfeld (`workbench_raw`) pinnen
  `sans-serif` + `textStyle="normal"`; die Größe bleibt (Owner: „die font-size passt aber").
- **Kollateral (Kontrast-Arithmetik):** der Sand-Chip `logo_chip=#D8C9B2` verschwand auf der
  blassgrünen Pille (1,16:1 < 1,3-Floor) → hell `#F6F1E6` (1,67:1 auf dem Komposit), nacht
  bleibt `#575046` (1,67:1). Der Fallstrick steht in `pitfalls/workbench.md`.
- **Nachtrag (Abnahme-Befunde 7+8, gleicher Tag am opo):** die Pille wird als VORKOMPOSIT
  OPAK eingesetzt — 30 % von `#1B5E20` über den Seitengrund gerechnet und als feste Farbe
  hinterlegt (hell `#B1C2A8`, nacht `#23341E`). Der erste Wurf mit ECHTEM Alpha machte die
  klebenden Leisten zu Fenstern: der Feldtext schien durch (die Leisten sind
  Maskierungsflächen, #266 — „blass" wird über die Farbrechnung, nie über Transparenz auf
  einer Deckfläche). Und der Owner verschärfte: „der scrollbereich muss genau den Platz
  zw. den Leisten sein" — kurzfristig zeichnete die Seite nur im Band zwischen den klebenden
  Leisten (`StickyBars.topBand`/`bottomBand` → `StableScrollView.setContentBand`).
  **[RETIRED 2026-12-10, Befund 12, Owner-Entscheid B — „Band raus, die opaken Pillen sind
  die Maske": die Pillen erfüllen die Befund-8-Forderung selbst — jeder Streifen, den das
  Band maskiert hätte, ist genau der, auf dem eine opake Leiste malt; das Band war für den
  Inhalt ein visuelles No-op und clippte im tiefen Scroll die Leisten selbst fort. Die
  Stickyness selbst blieb unangetastet (Owner: „perfekt").]**

## 2026-12-10: Feedback-Runde #270, Befund 12 — das Band-Clipping fliegt ganz raus; die opaken Pillen sind die EINE Maske

> **Abgelöst durch #295 (2026-12-17): die opake Maske ist jetzt `@color/surface` (Seitenfarbe) statt `pill_accent`; das Band-Clipping bleibt gelöscht.**

Der Owner testete den Befund-9-Fix am opo (Screenshot 21:49, tief gescrolltes offenes Feld):
der Text rendert (die Koordinatenraum-Fixierung von Befund 9 war wirksam — kein Schwarz
mehr), aber ALLE VIER Klebeleisten fehlen. Diagnose: das Band IST der Platz zwischen den
Leisten — die Leisten sind seine Ränder und Kinder des geclippten ScrollView, der Clip
malt sie fort, sobald das Band geschlossen ist (tiefer Scroll); bei `scrollY = 0` ist das
Band offen, deshalb zeigte sich das im flachen Test nie. **Owner-Entscheid (Abend,
Option B): das Band-Clipping fliegt KOMPLETT raus.** Gelöscht: `StableScrollView.setContentBand`
+ der draw-Clip, `StickyBars.topBand`/`bottomBand` samt Band-Tests; die Pinning-Arithmetik
(`topTranslation`/`bottomTranslation`, `elevation = 1f`) bleibt unangetastet. Die Maske ist
ab jetzt NUR der 100 % opake Vorkomposit (`pill_accent`, hell `#B1C2A8`, nacht `#23341E` —
KEIN Alpha-Änderung, kein 99-%-Experiment). Verhalten: der Text gleitet unter den opaken
Leisten hindurch, nichts erscheint unter ihnen, die Leisten sind immer sichtbar.

## 2026-12-09: Sandwich — jedes Feld ist zwei GLEICHE Leisten mit dem Inhalt dazwischen; die 14 Regeln aus Epik #249 sind der stehende Vertrag

Der Owner hat das Workbench-Design am 2026-12-09 am OnePlus gezeichnet, die Wireframes A-D
liegen korrigiert im Epik #249 (dazu E: „vor dem ersten Teilen kein Logo", und das
Klebe-Bild), und die Umsetzung lief als Tickets #250–#268. Das Design in einem Satz: **Jedes
Feld ist ein Sandwich aus zwei gleichen Leisten mit dem Inhalt dazwischen — immer, auch
zugeklappt.** Was hier steht, ist der stehende Vertrag; die Einzelheiten je Ticket stehen in
den Einträgen vom 2026-12-10 (#242, #267, #266, #265, #264, #257, #256, #255, #253, #251) und
vom 2026-12-09 (#250) sowie in `state/workbench.md`.

Die 14 Regeln (Owner-Entscheidungen, Epik #249):

1. **Aufbau:** Kopf (◀ Position ⚙ ＋ ▶) und darunter der zentrierte Stempel; dann das
   Raw-Sandwich, dann das Polished-Sandwich; dicht gestapelt, keine Leerzeilen. Der Kopf
   scrollt mit der Seite weg.
2. **Sandwich:** Jedes Feld trägt IMMER zwei gleiche Leisten, oben und unten, in jedem
   Zustand — auch zugeklappt. Die Seite hat immer vier Leisten. Beim Auf- und Zuklappen
   wandert nichts; es wechseln nur die Chevrons und der Inhalt.
   **ABGELÖST 2026-12-13 (#288):** die Seite hat DREI Leisten — die Felder teilen sich
   die Leiste an der Naht, und die Polished-Leiste trägt keinen Zugriffs-Knopf mehr
   (Tipp auf den Polished-Text). Siehe den #288-Eintrag oben.
3. **Raw-Leiste (grüne Pille seit #270, davor rot):** Zugriffs-Knopf · Sprachwahl ·
   Zeilenumbruch-Spinner · Polieren ✦ · Kopieren · Teilen · App-Logo-Slot.
4. **Polished-Leiste (dieselbe grüne Pille seit #270, davor neutral):** Zugriffs-Knopf ·
   Mistkübel · Hochstufen · Kopieren · Teilen · App-Logo-Slot. Kein ✦. „Nochmal polieren"
   läuft über das ✦ der Raw-Leiste; das ist dieselbe Pipeline.
5. **Zugriffs-Knopf:** Chevron zuerst, dann Feld-Icon, zusammen EIN 48-dp-Knopf. Tippen
   schaltet auf und zu, ohne Tastatur. Raw-Icon: Sprechblase mit Wellenform. Polished-Icon:
   Brillant.
6. **Chevron:** zugeklappt `>` in beiden Kopien. Ausgeklappt zeigen beide zum Inhalt: obere
   Leiste `v`, untere Leiste `^`.
7. **Inhalt zugeklappt** (revidiert 2026-12-10, #270 Befund 11 — der Vorschau-Vertrag:
   BEIDE Felder EINE Regel, gedeckelt auf **7 umbrochene Zeilen**, innen scrollbar, der
   bleibende Daumen als Aufforderung, die Position lebt einen Seitenbesuch; die halbe/
   ganze-Rest-Geometrie und die drei Auslassungszeilen sind begraben — der verbatim-Text
   in `HISTORY.md`; **für die untere Vorschau amendiert 2026-12-12, #279 — siehe unten**):
   Raw zeigt die graue, nur lesbare Vorschau, gedeckelt auf sieben
   umbrochene Zeilen, innen scrollbar. Polished zeigt dieselbe Vorschau; sind BEIDE Felder
   zugeklappt, ist ihr Deckel der freie Platz zwischen ihrem Oberrand und der Unterkante
   der unteren Leiste, mit einem Boden von zwei Zeilen (nicht mehr abgeschnitten hinter der
   Leiste, kein toter Streifen davor — der Eintrag #279 oben trägt die Formel), in jedem
   anderen Zustand sieben Zeilen wie zuvor. leer zeigt „None Yet". Tippen auf die Vorschau (abgelöst durch #333)
   oder den Platzhalter
   öffnet das Feld, bei Raw zusätzlich im Editiermodus mit Tastatur. Die Stufe „Collapse
   Preview" entfällt.
8. **Inhalt ausgeklappt:** Raw ist editierbar, ohne Deckel und ohne eigenen Rahmen, so hoch
   wie der Text. Polished zeigt den ganzen Text. Die Seite scrollt.
9. **Kleben:** Beim Scrollen klebt die obere Leiste eines Feldes am oberen Rand und die
   untere am unteren Rand (über der Tastatur), jeweils nur innerhalb seines Feldes, bis man
   am Feld vorbei ist. Auf kurzer Seite bleibt die untere Polished-Leiste unten am Rand. Der
   Cursor bleibt beim Diktieren und Tippen immer zwischen den Leisten sichtbar; sonst
   verrutscht nichts.
10. **Verteilung:** gleiche Abstände, die Zwischenräume treten durch feine Trennstriche
    hervor (wie in der Tastaturleiste). Auf kleinen Handys bricht die Pille nach der
    Sprachwahl um: Zeile 1 ist Zugriffs-Knopf plus Sprachwahl plus Spinner, Zeile 2 die
    übrigen Knöpfe gleichmäßig verteilt. Nie bleibt ein Knopf allein.
11. **Stempel:** „14:31 · 18 words" — die Zeit wie heute, dazu die Wortzahl von Raw; ist Raw
    leer, die von Polished. Live gezählt, zentriert.
12. **Teilen:** Das Teilen-Icon öffnet den App-Picker. Der Slot daneben schickt denselben
    Text direkt an die zuletzt gewählte App — als DUMMY (abgedunkelte App-Silhouette) vor
    der ersten Wahl, als echtes App-Logo danach (revidiert 2026-12-10, #270: „erscheint erst
    nach der ersten Wahl" ist widerrufen). Ist die App weg, fällt es auf den Picker zurück
    und der Dummy kehrt zurück. Das Logo sitzt auf einem dezenten runden Untergrund.
13. **Polier-Icon ✦:** auf 180° gedreht — der dicke Stern rechts, die beiden kleinen
    übereinander links (revidiert 2026-12-10, #270; die #261-Vierteldrehung „das Schiff
    steigt" ist widerrufen). Reine Anzeige, das Asset bleibt unverändert.
14. **Tastatur-Leiste (IME):** unverändert.

**Abgelöste Entscheidungen — keine davon gilt weiter:**

- **Der #239-Vertrag** („zugeklappt ~5 Zeilen scrollbar/nicht editierbar, ausgeklappt
  gedeckelt in begrenztem Gebiet mit sichtbaren Leisten") ist durch die Regeln 2, 7 und 8
  ersetzt: die Vorschau ist eine echte Lesefläche am gemessenen Fenster, das offene Feld ist
  ungedeckelt und so hoch wie sein Text. Der #239-Zeilenstand-in (`collapsedCapPx`) und die
  #239-Denkweise „eine Leiste im Feld, die den Zustand umschaltet" sind damit tot.
- **Die #244-Leisten-Regel** („ein Feld zeigt EINE Leiste, oben oder unten, je Zustand") ist
  durch Regel 2 abgelöst: immer zwei, in jedem Zustand. Ebenso der **#244-Deckel des offenen
  Feldes** samt 30-%-Tastatur-Mindesthöhe (`expandedCapPx`/`expandedCapFloorPx`/
  `minExpandedCapFraction`) — Regel 8 hat keinen Deckel.
- **#240 „die Seite bewegt sich beim Diktieren nicht"** ist durch Regel 9 abgelöst: die Seite
  SCROLLT jetzt (das offene Feld ist unbeschränkt), die Leisten kleben, und die EINE gewollte
  Bewegung ist die Cursor-Regel `ui/WorkbenchCaretPolicy` — `StableScrollView` weigert sich
  weiter gegen jeden Bring-into-view-Wunsch von außen, also gegen Tastatur und Feld.

**Bauprinzip (kein hartes Zeilentor):** eine Definition je Leistentyp, eingebunden statt
kopiert (`ui/RawBar`/`ui/PolishedBar`/`ui/SharePair`/`ui/FieldToggle`, alle reinen Regeln in
`ui/WorkbenchBarPolicy`/`ui/StickyBars`/`ui/WorkbenchCaretPolicy`/`ui/WorkbenchRawHeights`);
löschen vor hinzufügen; keine zweite Wahrheit für Zustände; keine Trenner-Views, wenn die
Zeile selbst zeichnen kann. Die Zeilenbilanz steht als Bericht im Ticket #268, nicht als Gate.

## 2026-12-10: #242 — der Wrap-Spinner der Pille schreibt DENSELBEN Speicher wie die Settings-Seite; ein offener Settings-Entwurf hat Vorrang

Der Owner (Epik #249, Regel 11): ein kompakter Spinner rechts der Sprachwahl mit 80 / 120 / 200 /
„ohne Zeilenumbruch", der DIESELBE Einstellung liest und schreibt wie die Settings-Seite „Line wrap
and per-app line wrap" — „EIN Wahrheitsort, kein zweiter". Drei Entscheidungen tragen das:

- **Die vier Breiten stehen an einem Ort.** `ui/WrapWidthPresets` (rein, ohne Context) trägt
  `widths = [80, 120, 200, 0]`, `label()` („80"/„120"/„200"/„off"), `fieldText()` (Ziffern, 0 = aus)
  und `entries(stored)`. Die vier Settings-Preset-Knöpfe lesen dieselbe Liste (Verhalten
  unverändert: sie setzen weiter nur den Feldtext, `SettingsValidation` parst Ziffern), die Pille
  baut ihren Adapter daraus. Ein gespeicherter Wert, der keiner der vier ist (alles ab 20 ist
  gültig, also auch 90), steht als EIGENER Eintrag in der Liste — die Anzeige lügt nie, sie
  verkleidet 90 nicht als 80. Die Labels sind Literale im Objekt, wie `LanguageOptions` seine
  trägt (beide sind ohne Context testbar, die App liefert englische UI).
- **Die Pille hat keinen eigenen Wert.** `WorkbenchActivity.seedWrapSpinner()` läuft in jedem
  `onResume` und füllt BEIDE Kopien aus `SettingsStore.wrapWidth` (#250-Spiegel-Disziplin wie bei
  der Sprachwahl); eine Auswahl schreibt sofort in denselben Store und rendert beide Kopien neu.
  Der Spinner ist ein zweiter ANZEIGER, nie ein zweiter Speicher. Die Spinner-Breite zählt in der
  #265-Umbruch-Regel mit, und zwar aus dem Layout (`layoutParams.width` = 44 dp), nicht als
  zweite Konstante im Code.
- **Ein offener Settings-Entwurf gewinnt (task 3, „im Zweifel nur schreiben, wenn dort kein Entwurf
  hält").** `SettingsDraft.wrapWidth != null` heißt: die Settings-Seite hält eine ungespeicherte
  Breite, die sie erst beim Back-Exit anwendet. Ein Store-Schreibvorgang der Pille würde also
  später stillschweigend überschrieben — die Pille hätte in der Zwischenzeit eine Unwahrheit
  gezeigt. In den Entwurf hineinzuschreiben wäre der umgekehrte Bruch: die Settings-Seite
  verspricht, während des Editierens nichts zu persistieren. Deshalb schreibt die Pille NICHT, sagt
  einmal warum (`workbench_wrap_draft_pending`) und springt auf den gespeicherten Wert zurück. Der
  Zustand ist nur erreichbar, wenn man Settings über Home aus einem Unterscreen verlässt (der
  Back-Exit räumt den Entwurf auf); im Normalfall ist er beim Betreten der Workbench leer.
- **Unberührt:** `LineWrapPolicy`, die Per-App-Einstellung, der Rest der Settings-Seite, das IME,
  `app/lint.xml`, alle Farben (der Spinner erbt `accent_on_red` der Pille, das Dropdown nutzt die
  Plattform-Zeile).

## 2026-12-10: #267 — das offene Raw-Feld hat keinen Deckel mehr: es ist so hoch wie sein Text, die SEITE scrollt, der Cursor bleibt zwischen den Leisten

Owner (Epik #249, Regeln 8-9): „die deckelung des editierbaren raums fällt weg" und im
Wireframe-B „dem text soviel platz machen, wie er braucht, und scrollen. ein fach gutes UI
bitte!" Damit ist der Vertrag „ausgeklappt editierbar in begrenztem Gebiet" (#239), das „die
Seite bewegt sich beim Diktieren nicht" (#240) und die Deckel-Formel mit 30-%-Mindesthöhe
(#244) abgelöst. Vier Entscheidungen tragen das:

- **Das Feld liegt DIREKT im Abschnitt.** `workbench_raw_scroll` ist weg; `workbench_raw` ist
  ein `wrap_content`-EditText zwischen den beiden Raw-Leisten, mit `minLines=2` und OHNE
  `android:scrollbars`. Der 8-dp-Rand links/rechts ist seit #267 das Feld SELBST (es ist eine
  Inhaltsfläche im Sinne von #257, der Scroller, der ihn trug, ist gelöscht).
  `expandedCapPx`, `expandedCapFloorPx`, `minExpandedCapFraction` und der Ausklapp-Zweig in
  `applyRawHeights()` sind mit ihrem Vertrag entfernt; `WorkbenchRawHeights` trägt nur noch
  den VORSCHAU-Deckel (`previewCapPx`, `visibleHeightPx`, `fixedRowsPx`, `marginsPx`), und
  `fixedRowsPx` schließt seit #267 das offene Raw-Feld selbst aus (unbeschränkte Höhe).
- **Die Cursor-Regel ist reine Arithmetik** (`ui/WorkbenchCaretPolicy`, tabellarisch getestet):
  `targetScrollY(caretTop, caretBottom, scrollY, fensterHöhe, obenBelegt, untenBelegt)` gibt
  `null` zurück, solange die Cursor-ZEILE im freien Band `[scrollY + obenBelegt,
  scrollY + fensterHöhe − untenBelegt]` liegt, sonst das NÄCHSTE `scrollY`, das sie hineinbringt
  (nie negativ). `obenBelegt`/`untenBelegt` sind die Höhen der GERADE KLEBENDEN Leisten:
  `topEdgeOccupiedPx`/`bottomEdgeOccupiedPx` schneiden das Viewport-Rechteck der Leiste
  (Abschnitt-Top − scrollY + `translationY`) gegen die Fensterkante. Ein Abschnitt, der nicht
  höher ist als seine Leisten, meldet 0 — dann ist das ganze Fenster frei.
- **Das #244-Gate des Caret-Snaps bleibt.** `scrollRawToCaret` feuert weiter nur bei ECHTER
  Text- oder Cursor-Änderung (`caretFollowLength`/`caretFollowEnd`); ein fremdes Re-Layout
  (Tastatur, Drehung, Resize) scrollt nicht. Neu ist nur das Ziel: die Cursor-Zeile in
  SEITEN-Koordinaten (`pageTopOf`, die Summe der `top`s bis zum ScrollView) und EIN
  `scrollRoot.scrollTo(0, ziel)`. Der Scroll-Listener pinnt die Leisten dabei sofort neu.
- **Die Seite weigert sich weiter — sie wird nur BEWUSST bewegt.** `requestChildRectangleOnScreen`
  bleibt `false` (#240): kein Bring-into-view-Wunsch (IME, Feld) verschiebt die Seite. Der
  Caret-Policy-Aufruf ist der EINZIGE gewollte Scroller, kein Request. Konsequenz, die der
  Owner am Gerät beurteilt: beim Öffnen eines langen Diktats positioniert sich die Seite am
  Cursor (= Textende) — genau die Stelle, die vorher der innere Scroller zeigte.
- **Unberührt:** der Vorschau-Deckel samt eigenem Scroller, `requestChildRectangleOnScreen` =
  `false`, das IME, die Auslieferungswege, `app/lint.xml`, `docs/FEATURES.md`-Historie.

## 2026-12-10: #266 — die Leisten KLEBEN: oben und unten am Fensterrand, solange man im eigenen Feld ist; die Leisten-Regel von #244 ist damit abgelöst

> **Abgelöst durch #302 Q2 (2026-12-19):** nur noch die obere Leiste klebt, und zwar über die ganze Seite (`raw_bar_top` bis Unterkante `workbench_content`, `heldBars = 1`); die untere Leiste entfällt.

Der Owner (Epik #249, Regel 9): „die begrenzenden action-leisten bleiben sticky am oberen bzw.
unteren rand, bis sie wegscrollen". Das ist CSS `position: sticky` mit `top: 0` bzw.
`bottom: 0`, begrenzt auf das eigene Feld. Zwei Entscheidungen tragen das:

- **Das Feld ist ein ABSCHNITT, und nur der Abschnitt begrenzt das Kleben.** Jedes Feld liegt
  in EINEM Container (`workbench_raw_section`/`workbench_polished_section`) mit seinen beiden
  Leisten und seinem Inhalt; die Wurzel hat nur noch das Scroll. Die Regel ist reine
  Arithmetik (`ui/StickyBars`, tabellarisch getestet): oben
  `clamp(scrollY − abschnittTop, 0, abschnittHöhe − leistenHöhe)`, unten
  `max(min(fensterHöhe + scrollY − (abschnittTop + abschnittHöhe), 0), −(abschnittHöhe − leistenHöhe))`,
  und ein Abschnitt, der nicht höher ist als seine zwei Leisten, bewegt nichts. `translationY`,
  nie ein Padding: die Leiste bleibt im Layout ihres Feldes und wird nur gezeichnet verschoben.
- **Die „sichtbare Höhe" ist die GEMESSENE Höhe des ScrollViews.** Der #244-Deckel rechnete
  Display-Pixel minus Inset-Summe minus Leistenhöhe; seit die untere Leiste IM Feld liegt, ist
  das die zweite Wahrheit für dieselbe Größe. `WorkbenchInsets.contentBottomPx` und
  `stickyBarPx()` sind mit dem #244-Deckel ersatzlos weg, `WorkbenchRawHeights.visibleHeightPx`
  nimmt die gemessene Scroll-Höhe — die Tastatur ist damit automatisch drin (das Fenster
  polstert sich selbst).
- **Auf kurzer Seite bleibt die untere Leiste unten.** Der Polished-Abschnitt trägt `weight=1`
  und vor der letzten Leiste einen `0dp`-Abstandhalter: die Seite ist der fillViewport-Inhalt,
  der Abschnitt schluckt die Resthöhe und der Abstandhalter schiebt die Leiste an den unteren
  Rand (auf langer Seite sind beide 0). Lint möchte an dieser Stelle `0dp` (InefficientWeight)
  — genau dieser Wert klappt den Abschnitt auf langer Seite zusammen (UNSPECIFIED-Spec des
  ScrollViews ⇒ EXACTLY 0); die Unterdrückung mit Begründung steht im Layout.
- **Eine klebende Leiste muss ÜBER ihrem Feld liegen.** Der Abschnitt zeichnet seine Kinder in
  Dokumentreihenfolge, die OBERE Leiste ist das ERSTE — ohne Zutun deckt das Feld sie zu.
  Deshalb `elevation = 1f` + `outlineProvider = null` (Z-Ordnung für Zeichnen UND Touch, kein
  Schatten, die flache Optik bleibt).
- **Unberührt:** der Deckel des editierbaren Raw (#267), die Chevron-Regel, das IME,
  `requestChildRectangleOnScreen` bleibt `false`, `app/lint.xml`.

## 2026-12-10: #265 — die Pille bricht NACH der Sprachwahl um; die Zeile zeichnet ihre Trennstriche selbst; 56 dp sind der Boden, nicht die Messung

> **Abgelöst durch #295 (2026-12-17): kein Umbruch „nach der Sprachwahl" mehr, sondern `ui/FlexRow` + `FlexRowPolicy` (`flex-wrap: wrap`, feste 48-dp-Kinder, `space-between` in jeder Zeile); die 56-dp-Sprachuntergrenze bleibt. `WorkbenchBarPolicy.twoRows` ist gelöscht.**

Der Owner (Epik #249, Regel 10): „es dürfen 2 Reihen werden auf kleinen Handys … `{display: flex;
flex-wrap: wrap; justify-content: space-around;}`. und lass die zwischenräume optisch etwas
hervortreten." Drei Entscheidungen tragen das:

- **Der Umbruch ist eine Orientierung, kein Mechanismus.** Die Pille ist eine Zeile aus zwei
  Zeilen (`raw_bar_head` = Zugriff + Sprache, `raw_bar_actions` = ✦/Copy/Teilen); `ui/RawBar`
  schaltet nur die Orientierung der äußeren Zeile und die Breiten der beiden Zeilen. Ein
  Flow-Layout, ein zweiter Layout-Satz oder ein programmatisches Umhängen von Views wäre die
  zweite Wahrheit für dieselbe Pille. Konsequenz: der Zweizeiler ist der XML-DEFAULT (der Fall,
  der nie brechen darf), der Einzeiler wird bei gemessener Breite freigegeben.
- **Die Zeile zeichnet, nicht eine Trenner-View.** `ui/DividedRow.dispatchDraw` malt 1 dp ×
  20 dp in `@color/recording_divider` zwischen SICHTBAREN Nachbarn. Eine `<View>` wie in der
  Tastaturleiste gehört zu EINEM Zwischenraum EINER Anordnung und bleibt beim Umbruch als
  verwaister Strich stehen (das Argument des Issues); die gezeichnete Variante existiert genau
  dort, wo zwei sichtbare Nachbarn sich treffen — auch im Teilen-Paar, wo das Logo erscheint
  und verschwindet. Nur horizontale Zeilen zeichnen (vertikal gestapelt wäre der Strich ein
  Fremdkörper).
- **56 dp ist der Boden, die Textbreite die Wahrheit.** Die Regel lautet
  `fixedPx + languageMinPx > availablePx`, und der Aufrufer übergibt
  `min(max(56 dp, Textbreite + Feld-Polster))`: der Sprachname darf nicht unter 56 dp sinken
  (dann wäre er ein Stumpf), aber solange er passt, bleibt die Pille einzeilig. Mit „English"
  (≈60 dp) passt sie auf beiden Geräten; „LLM, keep language" (≈150 dp) bricht auf dem A03
  (316 dp) um und — sobald das Teilen-Logo da ist (240 dp Knöpfe) — auch auf dem OnePlus
  (349 dp). Kein Hexenwerk, nur die gemessene Arithmetik des Issues.
- **Die Anordnung muss im `onMeasure` stehen, nicht im Layout-Listener.** Ein Layout-Listener
  feuert NACH dem Durchlauf; die erste gezeichnete Frame zeigte sonst den XML-Default (gemessen
  2026-12-10: die zweizeilige Geometrie erschien erst nach einem zweiten Durchlauf). Deshalb
  der schmale Hook `DividedRow.onMeasuredWidth`, den nur die Pille bezahlt.
- **Das Teilen-Paar ist eine Spalte pro SICHTBAREM Knopf.** `weight = 2` mit gemerktem Logo
  (vier gleiche Spalten in Zeile 2, sechs in der Polished-Leiste — Wireframes C/D), `weight = 1`
  ohne (fünf Spalten, Wireframe E). Ein Paar mit zwei Spalten und einem Knopf ließe den Glyph
  in einer halben Spalte schwimmen; `SharePair.distributeAsColumns` besitzt den Anteil und
  meldet jede Sichtbarkeitsänderung an die Leiste zurück.

## 2026-12-10: #264 — das Teilen-Paar: der Glyph öffnet den Picker, das App-Logo sendet direkt; `logo_chip` ist eine Hintergrund-Rolle mit ZWEI Gründen

Der Owner (Epik #249, Regel 12): „der share icon soll den app-picker öffnen. und der icon rechts
daneben … soll ohne umschweife den text an die zuletzt gehabte app weitergeben." Bis #263 zeigte
der EINE Teilen-Knopf das App-Logo und öffnete trotzdem den Picker — der Knopf log über seine
Wirkung. Jetzt sind es zwei Knöpfe mit zwei Bedeutungen.

- **EIN Modul, vier Paare.** `layout/workbench_bar_share.xml` (`bar_share_pick` +
  `bar_share_direct`) wird von BEIDEN Leisten-Modulen eingebunden, also existiert jedes Kind
  viermal (Raw oben/unten, Polished oben/unten); die Leisten behalten ihre Include-ID
  (`raw_bar_share`/`polished_bar_share`). Alle Zugriffe laufen über `ui/SharePair`
  (`bind(enabled, pick, direct)`, `setEnabled`, `showTarget(icon)`) — der #250/#251/#253-Modulpfad.
- **Der Tint gehört der Leiste, nicht dem Modul.** Wie `FieldToggle` kopiert `SharePair` den
  `imageTintList` eines Aktionsknopfs seiner Leiste (✦ bzw. Mistkübel). Damit sterben
  `renderShareIcon`, `shareTints` (die IdentityHashMap aus #250) und `restoreShareFallback`
  ersatzlos: der Glyph wechselt NIE sein Bild, ein fremdes Logo wird NIE eingefärbt (R2/N2) —
  es gibt nichts mehr zu sichern und zurückzugeben.
- **Der Direkt-Knopf existiert erst nach der ersten Wahl.** Er startet `gone` und ohne `src`;
  `SharePair.showTarget(null)` (kein Ziel, oder kein Icon für das Paket) lässt das Paar auf den
  Glyph zusammenschrumpfen. Kaltstart und Neuerzeugung malen ihn aus `settings.lastShareTarget`.
- **Die Leiter des direkten Sendens** (`WorkbenchActivity.directShareIntent`): gemerkte
  VOLL-KOMPONENTE (`ShareTarget.directIntent`, explizit, kein Chooser) → Alt-Wert nur mit Paket
  (`ShareTarget.fallbackIntent`) → nichts gemerkt = Picker. `ActivityNotFoundException` heißt
  „die App ist weg": Ziel vergessen (beide Keys), Paar neu zeichnen, Picker mit demselben Text —
  der Tipp ist nie eine Sackgasse. Raw committet vorher wie beim Picker (#202/#203).
- **`logo_chip` ist eine Hintergrund-Rolle mit zwei Messgründen.** Der Kreis sitzt auf der roten
  UND auf der neutralen Pille; ein Wert kann nicht zu beiden 4.5:1 haben, und er muss es auch
  nicht — er trägt keinen Text. Die Untergrenze ist Sichtbarkeit (1.3:1), `SurfacePaletteContrastTest`
  pinnt sie in beiden Paletten (hell `#D8C9B2`: 3.37/1.52; Nacht `#575046`: 1.60/1.77).
- **Der Direkt-Knopf trägt die 1.5×-Glyph-Skalierung des Styles NICHT** (`scaleX/Y=1`): eine
  skalierte Hintergrund-Scheibe würde von der 48-dp-Leiste beschnitten. Er zeichnet in seiner
  Box (Chip 40 dp, Logo 32 dp, Ripple als `android:foreground`) und sitzt damit ruhig im Kreis.
- **Unberührt:** Enable-Regeln (`WorkbenchActions`), `commitEdits()` vor dem Rohtext-Teilen, das
  Audio-Teilen der Reste-Seite, das IME, `app/lint.xml`.


### #270-Nachtrag (2026-12-10, zwei Revisionen durch die Owner-Feedback-Runde)

Die beiden Knopf-Lebenszyklus-Klauseln oben sind ABEGLÖST; die Leiter des direkten Sendens und
der Tint-Satz bleiben unverändert:

- **Der Direkt-Knopf versteckt sich NIE mehr.** #270 (Owner: „das icon … fehlt auf allen 4
  Leisten"): vor der ersten Wahl trägt er das DUMMY (`ic_share_target_placeholder`, die
  abgedunkelte App-Silhouette), danach das echte, nie getintete Logo; ein veraltetes Ziel fällt
  aufs Dummy zurück. Das Paar spannt deshalb IMMER zwei Spalten („one column per VISIBLE button"
  ist ausgemustert).
- **Der Chip ist GELÖSCHT (#270-revised, Befund 10).** Der Owner: der Disc wirke „elliptisch".
  Ursache: als Spaltenknopf (width 0dp + weight) füllt der Disc-Background die SPALTENBREITE —
  auf den umgebrochenen Leisten war das kein Kreis, sondern ein Oval. `app_icon_chip` und
  `logo_chip` sind aus beiden Paletten gestrichen, der Knopf sitzt direkt auf dem Pillen-Grün
  (Style-Ripple, 8dp Atemring). Die Kontrast-Messung der Scheibe (1,67:1) entfällt mit dem Grund;
  die `logo_chip`-Ampel-Klausel oben ist Geschichte. Pin: „kein background-Attribut" +
  „drawable-Datei gelöscht" (`WorkbenchLayoutPolicyTest`, `SurfacePaletteContrastTest`).


## 2026-12-10: #257 — Inhalte tragen keinen eigenen Rahmen mehr: die Leisten sind der Rahmen, EIN Texteinzug von 8 dp

Der Owner (Wireframe B im Epik): „nicht noch ein extra Rahmen, hier einfach editierbar sein" und
„dem text soviel platz machen, wie er braucht". Bis hierher waren die zwei Inhalts-Karten des
#238-Entwurfs gestapelte `card_section_*`-ShapeDrawables auf den Inhalts-Views (Vorschau,
Felder, „None Yet"). Sie sind ersatzlos weg: die vier Leisten (je Feld oben und unten) rahmen den (abgelöst durch #333)
Inhalt, dazwischen liegt der Seitengrund `surface`.

- **Die eine Regel:** eine INHALTSFLÄCHE bekommt nie einen Hintergrund. Die einzigen bemalten
  Flächen des Screens sind die Pillen (`accent_pill` rot, `neutral_pill` neutral) — deshalb
  bleiben `surface_card`/`card_outline` als Farbrollen bestehen, obwohl die Karten-Drawables
  gelöscht sind.
- **Der eine Einzug:** alle fünf Flächen tragen `paddingStart`/`paddingEnd` = 8 dp, damit die
  Textkante überall gleich weit (8 dp) innerhalb der Leistenkante liegt. Der horizontale Einzug
  gehört der FLÄCHE, nie der Text-View darin — sonst addiert er sich still auf das Doppelte;
  `WorkbenchLayoutPolicyTest` pinnt beides („no card background and one 8dp inset").
- **#238 ist damit für den Inhalt überholt** (die Palette-Rollen selbst bleiben): die
  Karten-Optik lebt nur noch als Pille weiter. Ein künftiges „der Inhalt braucht eine Fläche"
  wäre eine neue Owner-Entscheidung, kein Rückbau dieser.

## 2026-12-10: #256 — die Leiste IST der Kopf des Feldes: beide Beschriftungszeilen sind gelöscht, der Zugriffs-Knopf ist der einzige Schalter

Der Owner (Wireframes A/B im Epik, „dicht gestapelt"): es gibt keine Zeile mehr, die „Raw" oder
„Polished" schreibt. Der Zugriffs-Knopf (#253) in jeder Leiste klappt das Feld auf und zu, der
Inhalt liegt direkt zwischen den beiden Leisten seines Feldes — Leiste, Inhalt, Leiste. Die
Zeilen waren bis dahin der Kopf der Felder und verdoppelten drei bis vier Leisten-Knöpfe.

- **Gelöscht, nicht versteckt:** `workbench_raw_toggle` und `workbench_polished_toggle` samt
  Kindern (`workbench_raw_chevron`, `workbench_copy_raw`, `workbench_polished_chevron`,
  `workbench_clear_polished_b`, `workbench_promote_b`, `workbench_copy_polished`), ihre
  Activity-Felder, Listener und die zwei eigenen Chevron-Rotationszeilen. Die Chevron-Drehung
  lebt seit #253 nur in `FieldToggle.rotation` — nach #256 ist sie die einzige.
- **Keine zweite Wahrheit:** die Zeilen-Knöpfe riefen dieselben Methoden wie die Leisten
  (`copyRaw`, `promotePolished`, `emptyPolished`, `deliver(polished)`); nach dem Löschen gibt
  es je Aktion genau einen Ort, und `updateChrome()` setzt vier Enable-Zeilen weniger.
- **Die Content-Descriptions wandern mit dem Knopf:** `workbench_raw_toggle_desc` /
  `workbench_polished_toggle_desc` benennen weiter den Schalter (jetzt den Zugriffs-Knopf,
  gesetzt von `RawBar`/`PolishedBar`); `workbench_polished` (das Zeilen-Label) ist gelöscht,
  `workbench_raw` bleibt als Hinweistext des EditText.
- **Neue Dokumentreihenfolge (bindend für `WorkbenchLayoutPolicyTest`):** Kopf · Stempel ·
  Reste-Aktionen · Leer-Hinweis · Raw-Leiste oben · Raw-Vorschau · Raw-Feld · Raw-Leiste
  unten · Polished-Leiste oben · Polished-Vorschau · Polished-Platzhalter · Polished-Feld
  (die Polished-Leiste unten ist die klebende, Geschwister des Scrolls).
- **Test-Umzug:** Klick auf eine Zeile → Klick auf den Zugriffs-Knopf (`raw_bar_toggle` /
  `polished_bar_toggle`), Knopf der Zeile → Knopf der Leiste (`raw_bar_copy`,
  `polished_bar_promote`, `polished_bar_trash`, `polished_bar_copy`). Die zwei Vergleiche
  „untere Leiste spiegelt die Zeile" sind mit der Zeile entfallen; ihre Aussagen decken
  „both polished bar copies …" und „the bar copies share their enable states" ab.
- **Unberührt:** Leisten-Inhalte/-Reihenfolge, Vorschau-Regeln, Teilen, IME, das ✦ der
  Polished-Leiste (bis #259), `app/lint.xml`.

## 2026-12-10: #255 — JEDES Feld trägt seine Leiste oben UND unten, in JEDEM Zustand — die #244-Ein-Leisten-Regel ist abgelöst

> **Abgelöst 2026-12-13 (#288):** die Seite hat DREI Leisten; die Felder teilen die
> Leiste an der Naht (`raw_bar_middle`), und die Polished-Leiste trägt keinen
> Zugriffs-Knopf mehr. Der Eintrag bleibt als Geschichte stehen; gültig ist der
> #288-Eintrag oben.

Der Owner (korrigiertes Wireframe A) zugeklappt: BEIDE Raw-Pillen und BEIDE Polished-Leisten
bleiben stehen. Die Seite zeigt immer vier Leisten; beim Auf- und Zuklappen wandert nichts,
nur die Chevrons und der Inhalt ändern sich. Das ersetzt verbindlich die Regel vom 2026-12-08
(„ein zugeklapptes Feld trägt genau eine Leiste", unten als Geschichte) — #244 bleibt
gültig für alles andere (Vorschau, „None Yet", Sticky-Leiste, Chooser-Share), seine (abgelöst durch #333)
Leisten-Zahl nicht.

- **Produktion:** die zwei Sichtbarkeitszeilen aus `updateChrome()`
  (`rawBottom.isVisible = rawExpanded`, `polishedTop.isVisible = polishedExpanded`) und die
  `isVisible`-Eigenschaften von `ui/RawBar`/`ui/PolishedBar` sind weg; die Includes
  `raw_bar_bottom` und `polished_bar_top` beginnen nicht mehr `gone`. **Kein Code schaltet
  mehr eine Leiste** — das ist die Regel, nicht ein Zufall des Initialzustands (der Grund,
  warum `polished_bar_top` mitgeändert wurde: die Aufgabenliste nannte nur die untere
  Raw-Leiste, eine `gone`-Include ohne Schalter bliebe aber für immer unsichtbar).
- **Kein Zuwachs an Zeilen im Ausklapp-Zustand:** zugeklappt hatte die Seite schon heute vier
  Zeilen (zwei Leisten, zwei Beschriftungszeilen), ausgeklappt sechs.
- **Unberührt:** Inhalt und Reihenfolge der Leisten, Vorschau-Deckel, das IME, `app/lint.xml`.
  Die Beschriftungszeilen leben bis #256 weiter (zwei Wege zum Umschalten).
- **Test-Pin:** `WorkbenchActivityTest` — „every field carries both of its bars in every
  state" prüft in allen vier Zuständen alle vier Leisten; die zwei #253-Tests, die die
  Leisten-Sichtbarkeit als Offen-Marker benutzten, hängen jetzt am Feld selbst
  (`workbench_raw_scroll` / `workbench_polished`).
- **Verifikation:** `./gradlew test lintDebug --rerun-tasks` grün (Zahlen im Issue-Abschluss),
  Lint ohne neue Befunde, die drei Kontrast-Audits bei null Verletzungen.

## 2026-12-10: #253 — der Zugriffs-Knopf ist ein eigenes Modul (`workbench_field_toggle.xml` + `ui/FieldToggle`), Chevron zuerst, eine reine Dreh-Regel, Tint aus dem Layout

Der Zugriff auf ein Feld (Owner-Skizze vom 2026-12-09, Kreise ①/②: „hier wünsche ich ein icon
welches polished symbolisiert und das Feld auf und zuklappt") ist EIN 48-dp-Knopf aus Chevron
und Feld-Icon, kein zweiter Knopf — das spart 48 dp Breite für den Sprachnamen. Er ist eine
eigene Definition (`layout/workbench_field_toggle.xml`), die als ERSTES Kind in beiden
Leisten-Modulen steckt; die IDs `raw_bar_toggle`/`polished_bar_toggle` sind je Leistentyp in
beiden Kopien gleich, die Kopie unterscheidet `RawBar`/`PolishedBar` (das #250/#251-Muster).
Vier Entscheidungen, die Folgeänderungen binden:

- **Chevron zuerst, dann das Feld-Icon** (Epik-Regel 5, Legende `[> SPR]`/`[> DIA]`). Die
  Aufgabenliste von #253 nennt die Kinder in der anderen Reihenfolge; die Owner-Legende ist
  die bindende Quelle, die Umsetzung folgt ihr.
- **Die Dreh-Regel ist rein und lebt an EINER Stelle** (`FieldToggle.rotation(expanded,
  belowField)`): zugeklappt `-90f` in beiden Kopien, ausgeklappt `0f` über dem Feld und
  `180f` unter ihm. Die Beschriftungszeilen drehen bis #256 weiterhin selbst — nach #256
  bleibt diese Regel die einzige.
- **Der Tint kommt aus dem Layout, nie aus Code und nie aus dem Toggle-Layout:**
  `FieldToggle` übernimmt die `imageTintList` eines Aktionsknopfs der eigenen Leiste
  (`accent_on_red` auf der roten Pille, `textColorSecondary` auf der neutralen). Eine
  `android:tint`-Deklaration im geteilten Toggle-Layout wäre für beide Leisten falsch.
- **`setExpanded` ist idempotent:** ein unveränderter Zustand startet die 200-ms-Drehung nicht
  neu (`updateChrome()` läuft bei jedem Tastendruck); die Tests setzen den Zustand
  deterministisch und idlen den Main-Looper (`idleFor(ROTATION_MS + 100)`).

Gewollter Zwischenstand: solange die Beschriftungszeilen leben (#256), gibt es zwei Wege zum
Auf-/Zuklappen. `tools:ignore="Overdraw"` am Layout-Wurzel ist ein dokumentierter
Detektor-Fehlalarm für includete Layouts, keine Verschiebung von `app/lint.xml`.

## 2026-12-10: #251 — die Polished-Leiste ist ein Modul (`workbench_bar_polished.xml` + `ui/PolishedBar`), zweimal eingebunden, beide Kopien tragen die neutrale Pille

Die Polished-Leiste (Polieren · Mistkübel · Hochstufen · Kopieren · Teilen) war — wie zuvor die
Raw-Leiste — zweimal von Hand kopiert, nur die untere Kopie hatte einen Hintergrund
(`card_section_bottom`). Jetzt: EINE Definition (`layout/workbench_bar_polished.xml`), zweimal
per `<include>` eingebunden (`polished_bar_top` beginnt `gone` und wird allein von
`updateChrome()` auf `polishedExpanded` geschaltet; `polished_bar_bottom` ist die klebende
Leiste, immer sichtbar, ihre 16-dp-Ränder stehen am Include-Tag). Konsequenz wie bei #250:
`polished_bar_polish`/`_trash`/`_promote`/`_copy`/`_share` existieren ZWEIMAL — alle Zugriffe
laufen über `ui/PolishedBar`, nie über das Activity-Root. Beide Kopien tragen
`@drawable/neutral_pill` (Form der roten Sprachpille, Füllung `surface_card`, 1-dp-Rand
`card_outline`): das ist die eine gewollte sichtbare Änderung. Verhalten, Sichtbarkeits- und
Enable-Regeln unverändert.

## 2026-12-09: #250 — die Raw-Leiste ist ein Modul (`workbench_bar_raw.xml` + `ui/RawBar`), zweimal eingebunden; Kinder-IDs existieren doppelt

Die rote Leiste (Sprachwahl · Polieren · Kopieren · Teilen) war zweimal von Hand kopiert, mit
eigenen IDs je Kopie und doppelter Verdrahtung. Jetzt: EINE Definition
(`layout/workbench_bar_raw.xml`), zweimal per `<include>` eingebunden (`raw_bar_top` immer
sichtbar, `raw_bar_bottom` allein von `updateChrome()` geschaltet). Die kopien-spezifischen
Attribute (id, 8-dp-Margin, Vor-Render-`gone`) sitzen an den Includes — `layout_*` auf einem
`<include>` greift nur zusammen mit überschriebener Breite UND Höhe. Konsequenz, die jede
Folgeänderung bindet: `raw_bar_language`/`raw_bar_polish`/`raw_bar_copy`/`raw_bar_share`
existieren ZWEIMAL — ein Lookup vom Activity-Root trifft immer Kopie 1, also laufen alle
Zugriffe über `ui/RawBar`; `shareTints` ist darum per View-Identität geschlüsselt. Verhalten
und Aussehen unverändert.

## 2026-12-08: #244 — der #239-Vertrag ist AMENDIERT: die Vorschau ist zurück, die Leisten-Regeln, „None Yet" verbindlich, der Spinner repariert, Share über den Chooser (abgelöst durch #333)

> **ABGELÖST (#267, 2026-12-10): der DECKEL des offenen Raw.** „ausgeklappt editierbar in
> einem höhengedeckelten Gebiet", `expandedCapPx`, `expandedCapFloorPx` und die
> 30-%-Mindesthöhe sind mit `workbench_raw_scroll` gelöscht (siehe Eintrag oben). Weiter
> gelten: der Vorschau-Deckel, das #244-Gate des Caret-Snaps (nur echte Text-/Cursor-Änderung),
> „None Yet", der Spinner-Fix, der Seed-Guard und der Share-Weg. (abgelöst durch #333)

Owner-Diktat zur soeben ausgelieferten Workbench-Neugestaltung (#239/#240 + #238): „Bei der
Neugestaltung der Workbench sind Fehler passiert." Drei Wellen, alle verbindlich:

- **Die Vorschau ist zurück (der #239-Amend):** zugeklappt zeigt Raw künftig eine echte,
  gegraute LESE-Fläche (`workbench_raw_preview`, eine TextView — NIE das EditText, nie
  fokussierbar), gedeckelt auf **½ der sichtbaren Fensterhöhe**, solange Polished Text trägt,
  und auf die **volle Resthöhe**, wenn nicht („die Vorschau darf bis nach unten laufen"). Die
  #239-Fünf-Zeilen-Regel (`collapsedCapPx`) ist damit tot — die Funktion wurde mit ihrem
  Vertrag entfernt. Zweite Stufe: **„Collapse Preview"** sitzt in der Feld-Zeile des
  zugeklappten Raw und klappt DIESEN Vorschaubereich ganz ein; ein erneuter Tap (oder der
  Chevron) holt sie zurück. Beide Zustände sind reine Lesepositionen, nie persistiert.
- **Die Leisten-Regel (ABGELÖST von #266, siehe oben):** ein AUfgeklapptes Feld trug seine Aktionsleiste ZWEIMAL (über und
  unter dem Feld — „vollkommen dupliziert", beide Felder aufgeklappt = vier Leisten); ein
  ZUgeklapptes Feld trug GENAU EINE. Raw behält seine obere Kopie (auch zugeklappt), Polished
  nur die **Sticky-Bar** — die Polished-Kopie 2, ein GESCHWISTER unterhalb des
  StableScrollView (nie dessen Kind), in JEDERM Zustand sichtbar. Beide Kopien einer Leiste
  haben identische Kinder und identische Enabled-Zustände (gebunden in updateChrome). (#255
  löste die Leisten-ZAHL ab, #266 die Geschwister-Rolle der unteren Leiste: sie liegt jetzt im
  Abschnitt und klebt dort.)
- **„None Yet" ist verbindlich (R3/B9):** auf normalen Seiten (Compose-Slot, gespeicherte (abgelöst durch #333)
  Diktate) zeigt jedes ZUgeklappte, LEERE Feld den Platzhalter in `textColorTertiary` — für
  Raw wie Polished, eigene Resource-IDs (`workbench_none_yet_raw`/`workbench_none_yet_polished`,
  Pixel-Gate-Anker). **Die Leftover-Seite ist die einzige Ausnahme** — ihr reason-aware
  `emptyHint` bleibt die einzige Leer-Aussage (`pitfalls/workbench.md`).
- **Der Spinner-Fix (Welle 1):** die zwei Ursachen-Klassen — der plain ArrayAdapter FILTERTE
  auf den Feldtext (mit Seed-Text zeigte das Popup nur den gewählten Eintrag) und die
  Enabled-Kopplung an `actions.polish` (auf dem Entry-Slot schluckte der Spinner Taps). Fix:
  der geteilte `LanguageDropdownAdapter` (BaseAdapter + Filterable, `performFiltering`
  liefert die VOLLSTÄNDIGE Liste bei leerem Constraint ODER exakt getroffenem Eintrag —
  `pitfalls/ime-field.md:45`), die Auswahl über den Zeilen-Label-Click (Oplus-Falle), und
  das neue `language`-Flag in `WorkbenchActions` (enabled, wo die Seite Text tragen KANN;
  disabled NUR auf Leftover-Seiten). Der Polish-BUTTON bleibt an `hasRaw` gekoppelt.
- **Der Seed-Guard (R1/B3):** `seedLanguageSpinner()` seedy nur noch bei `languageChosen ==
  false`; `onSaveInstanceState` speichert `languageChosen` + `polishLanguage` (null NUR mit
  chosen=true — die bewusste „LLM, keep language"-Wahl überlebt die Rotation genauso).
- **Die Cap-Fixes (Welle 1):** der Caret-Snap feuert nur noch bei REALER Text-/Caret-Änderung
  (ein fremdes Re-Layout — Tastatur, Cap-Wechsel — yankt nicht mehr); der Cap rechnet gegen
  die SICHTBARE Fensterhöhe (`WorkbenchInsets.contentBottomPx` →
  `WorkbenchRawHeights.visibleHeightPx`), nicht gegen `displayMetrics.heightPixels` — mit
  offener Tastatur drückt der Expanded-Cap die Aktionszonen nicht mehr unter den Rand.
- **Der Floor (Code-Review-Blocker, Owner-Entscheidung 2026-12-08):** die Cap-Formel allein
  kollabierte das ausgeklappte Raw bei offener Systemtastatur auf ein 22-px-Schrumpffi
  (Tastatur-Inset ~1096 px + Sticky-Bar + ~1074 px font-skalierte Chrome gegen ~1124 px
  sichtbares Fenster). Der Owner wählte die Floor-Variante: `expandedCapPx =
  max(computedCap, 30 % der sichtbaren Fensterhöhe)` — eine blanket rule OHNE
  Tastatur-Regime-Verzweigung; im Voice-Bar-Regime (~450–500 px, der Owner-Hauptfluss)
  greift der Floor nie. Internes Scrolling des Feldes macht den gefloorten Cap nie
  inhaltsverlierend.
- **GitHub ist ein Share-EMPFÄNGER, kein Feature (Owner-Klärung):** das Diktat-„GitHub-Issue
  aus einem Text" war ein Missverständnis — GitHub (die App) erscheint wie WhatsApp/Telegram
  im ACTION_SEND-Chooser; es gibt KEINEN GitHub-Button, kein PAT, kein API-Client. Der
  Share-Button selbst zeigt das Icon der ZULETZT geteilten App (`EXTRA_CHOSEN_COMPONENT`/
  `ChooserResult` → `lastShareTarget` → `PackageManager.getApplicationIcon`, Tint-Regel:
  fremdes Icon ohne Vektor-Tint, Fallback `ic_share` mit Tint).
  Der leere, ausgeklappte Polished-TextView zählt in die fixen Zeilen (gebunden), nur ein
  GROSSER Polished-Text bleibt ausgeschlossen (#239-Begründung bleibt).
- **Share (Welle 3):** `ACTION_SEND` text/plain über den Drei-Argument-
  `Intent.createChooser(target, title, sender)` (ein Aufruf über den ganzen minSdk-Bereich);
  der Callback-Receiver ist NOT_EXPORTED, registriert in onCreate, abgemeldet in onDestroy;
  das PendingIntent ist MUTABLE + UPDATE_CURRENT und das Broadcast trägt setPackage. Der
  Receiver liest BEIDE Payload-Formen mit API-35-Guard (ChooserResult nur bei SDK ≥ 35,
  legacy ComponentName als Fallback — der Change-Id ist @Overridable). Das gewählte Paket
  persistiert in `SettingsStore.lastShareTarget`; die Share-Buttons zeigen sein Icon MIT
  `imageTintList = null` (Originalfarben — R2/N2), der Fallback auf `ic_share` stellt den
  Layout-Tint wieder her. GitHub ist nur ein Chooser-Empfänger — kein PAT, kein
  Settings-Feld, kein API-Client (Owner-Klärung: das „GitHub-Issue-Feature" existierte nie).
- **Tests:** die Pins der drei Klassen invertiert/erweitert (#189-Muster);
  `WorkbenchShareTest` (Legacy, Suite-Default SDK 34) + `WorkbenchShareModernPathTest`
  (`@Config(sdk = [35])` — Robolectric 4.14.1 trägt die SDK-35-Schatten; SDK 36 bräuchte
  ≥ 4.16, das es noch nicht gibt). Suite + Lint + assembleRelease grün pro Welle.
- **NO version bump (owner policy).**


## 2026-12-03: #235 — Das Design-Verfahren, die Wahl „warm", der RAW-Feld-Vertrag (#239/#240) und die Polier-Zeile (#242)

Owner-Session 2026-12-03 (diktiert beim Wäscheaufhängen): Die Workbench-Optik ist
unbefriedigend — „es schaut einfach nicht gut aus und ich kann es nicht benennen,
warum". Geschmacks-Verfahren des Owners: er erkennt Schönheit beim SEHEN, nicht
bei Beschreibungen — also müssen Vorschläge sichtbar sein.

- **Das Verfahren (#235, mit Sub-Issues #236/#237/#238):** (1) echte
  Screenshots vom A03 ins Repo (`docs/img/baseline/`, 7 Aufnahmen, `535b6ef`);
  (2) identischer Input (Screenshots + App-Beschreibung + Owner-Kritik) an
  mehrere nicht-amerikanische Bildgeneratoren — Seedream 5.0 Flash (ByteDance,
  3 Prompt-Richtungen), Qwen-Image (Alibaba), Flux 3 (BFL Stuttgart), alle 0 €
  über die OpenRouter-Subscription; (3) GLM-5.3-Flash liest die Ergebnisse und
  schreibt das Vergleichs-Dossier; (4) der Owner wählt. Die Mockups sind als
  Recherche-Artefakte committet (`docs/img/design-proposals/`, `e15e1ba`).
- **Die Wahl: „warm" (#237 → #238 frei).** Das Seedream-warm-Mockup
  (`01-seedream-warm.jpg`) ist der einzige echte Neuentwurf: Karten-Abschnitte
  auf warmem Papier-Ton, klare Hierarchie, die rote Sprachleiste als
  Akzentpille. Das kräftige Rot bleibt Signatur (die Blink-Regel/#232-Regel
  gilt unverändert). Mini-Forschungsergebnis: Seedream rendert deutschen Text
  perfekt (rekonstruierte sogar Umlaute aus ASCII-Referenztext), Qwen verliert
  Elemente, Flux verhaspelt sich mid-sentence — die Ästhetik-Richtung kommt aus
  dem Prompt, nicht aus der Modell-Herkunft.
- **Der RAW-Feld-Vertrag (#239) — amendiert die #189-Zuklapp-Klausel:**
  zugeklappt zeigt Raw künftig **~5 Zeilen** (scrollbar, NICHT editierbar)
  statt der einzeiligen ellipsierten Vorschau; ausgeklappt ist es editierbar
  in einem **höhengedeckelten Gebiet** (nicht Fullscreen), Aktionszonen und
  die Leiste über Polished bleiben sichtbar; gescrollt wird nur innerhalb des
  Raw-Gebiets. Muster-Wiederverwendung: `MaxHeightScrollView` +
  `ImeTranscriptHeightPolicy` (#232, Cap = halber restlicher Platz).
  **#240:** beim Diktieren in die Workbench darf die SEITE nicht mehr
  verrutschen — das Wachsen wird intern bewältigt.
  **ABGELÖST (#267, 2026-12-10):** beide Klauseln — das höhengedeckelte
  Editiergebiet (#239) und „die Seite bewegt sich nicht" (#240) — sind
  gelöst. Das offene Feld ist so hoch wie sein Text, die SEITE scrollt und
  `ui/WorkbenchCaretPolicy` hält die Cursor-Zeile zwischen den Leisten; die
  Seite weigert sich weiter gegen Bring-into-view-Wünsche
  (`requestChildRectangleOnScreen` bleibt `false`). Siehe Eintrag oben.
- **Die Polier-Zeile (#242):** mittig zwischen Sprachauswahl und KI-Icon ein
  button-artiger Spinner **80 / 120 / 200 / „ohne Zeilenumbruch"**,
  bidirektional gekoppelt mit der Settings-Einstellung „Zeilenumbruch in der
  Workbench" (Output Control) — EIN Wahrheitsort, zwei Bedienstellen. Das
  ✦-Polier-Icon wird **90° im Uhrzeigersinn** gedreht (Asset bleibt
  byte-identisch, reine Anzeige-Drehung): großes Sternchen links + kleine
  Funken rechts lesen sich dann als **aufsteigendes Raumschiff** —
  Owner-Entscheidung nach eigener Sichtung („lustiger"; die zuerst delegierte
  nach-rechts-Variante ist damit verworfen — rechts hätte das Schiff nach
  vorne, aber der Owner wollte den Aufstieg).
- **Wellen-Koordination:** #239/#240 (C-Welle) und #238/#242 fassen
  `WorkbenchActivity.kt` + `activity_workbench.xml` an — **sequenziell, nie
  parallel** (C-Welle zuerst, dann warme Palette, dann Spinner/Icon).

## 2026-11-25: #208 — Promote ist ein Zug, kein Kopieren; der MRU-Ring bleibt; nur ＋ erzeugt ein Diktat

Owner-Report (Workbench, zwei gestapelte Symptome): (1) „after promoting a
polished text to be the new raw, it should be cleaned up instead of
duplicated"; beim Durchblättern mit ◀ „was it always the same topic in one
translation or the other". (2) „at least one of the actions promote, edit,
polish cause a new dictation in the mru ring also."

- **Entscheidung: Promote ist ein Zug. (BLEIBT)**
  `DictationStore.replaceRawWithPolished` setzt
  `copy(raw = polished, polished = null)` — der Polished-Slot wird GELEERT.
  Die alte Begründung („Polished ist die polierte Version des NEUEN Raw, also
  nicht veraltet") hielt der Gerätetest nicht: beide Felder zeigten denselben
  Text, und der Ring zeigte dasselbe Thema auf benachbarten Seiten. Strikter
  No-op, wenn `raw == polished` bereits gilt (wie in #178). Der Compose-Pfad
  in `promotePolished()` leert `composePolished` mit; der Stored-Pfad zeigt
  das geleerte Feld SOFORT (`showPolished("")` — `syncPositions` schreibt
  Felder bewusst nie um).
- **RETRACTED gleicher Tag: Creation-Order.** `a7c7d89` hatte den Ring auf
  `createdAtMs` umgestellt („ein Touch reordert nie") — der Owner korrigierte:
  „the ring order should not have been changed … edit SHALL promote to
  youngest". Der MRU-Sprung war das GEWOLLTE Verhalten, nicht der Befund.
  `11e5b56` stellt `updatedAtMs` wieder her: Bump bei jeder echten Änderung,
  `loadAll`/Eviction danach, Edits schützen wieder vor der Eviction.
- **Die neue Invariante (Owner-Klärung): nur ＋ erzeugt ein Diktat.**
  „In the top bar it should only be the ‚+‘ icon that creates a new
  instance … leave all icons where they are." Gefundene `append`-Stellen:
  Compose-Materialisierung (＋/Polish-auf-Compose/Navigation, #173 Modell 2),
  Transkript-Ankunft, Restore-aus-Leftover — KEINE davon liegt an
  Promote/Edit/Polish/◀/▶/⚙ auf einer gespeicherten Seite; der vermeintliche
  „neue Eintrag" war der MRU-Sprung selbst. Gepinnt durch
  `promote, edit and polish stay on their dictation without instantiating a
  new one` (Ring-Größe und Ids unverändert).
- **Tests:** `DictationStoreTest` (Promote leert; MRU-Bumps wie in #173;
  No-Instantiation-Pin; Legacy-Datei ohne Stamp → `createdAtMs`),
  `WorkbenchActivityTest` („edits it and bumps it to the top" zurück,
  Zonen-B/C-Promote mit leerem Polished-Feld + disableden Buttons).
  766 `:app`-Tests grün, `lintDebug` 0, Release auf dem OnePlus
  (`f6de166c`) installiert. Kein Versions-Bump.

## 2026-11-24: #189 — Sektionen klappen wieder zu, Promote zeigt nach oben, die Zonen B und C sind identisch

Owner-Report: „Wenn ich in der Workbench auf **RAW** klicke, hatte ich den
Rohtext bisher zugeklappt wie bei HTML summary/details. Das ist verloren
gegangen … Das Icon (eine Linie mit einem Pfeil nach unten) ist irreführend;
ein Pfeil nach oben wäre besser. Zusätzlich soll das Mülleimer-Icon in der
untersten Leiste unter der Polished-Sektion stehen. Ebenso soll ein Tab für
Polished das Polished-Feld zuklappen können."

- **Entscheidung: das #173-Accordion kommt zurück, für BEIDE Sektionen.** Die
  Label-Zeile ist wieder der Toggle (Chevron `▾`/`▸` · Label · Copy-Button),
  zugeklappt steht darunter eine **einzeilige, ellipsierte Vorschau** des
  Inhalts (leer = keine Zeile, damit kein toter Platz entsteht). Damit ist die
  #178-Regel „the accordion is gone" (samt Test) ersetzt, nicht ergänzt.
- **Entscheidung: der Zustand lebt EINEN Besuch lang** (nicht persistiert,
  nicht in `savedInstanceState`; beide Sektionen starten offen). Das ist die
  #173-Regel „state is not persisted" — ein Zuklappen ist eine Leseposition,
  keine Einstellung.
- **Entscheidung: eine Aufnahme öffnet RAW selbst.** Ein `GONE`-Feld hat keinen
  Input-Connection, der IME-Insert ginge verloren (D10 ist der Lieferweg).
  `onRecordingStarted()` (und `newEntry()`, und der Eintritt) klappt RAW auf;
  Polished bleibt unberührt, weil dort nie hineingeschrieben wird.
- **Entscheidung: Promote zeigt nach oben.** `ic_promote` war Material
  `publish` (Linie oben, Pfeil **nach unten**) — gelesen als „Text nach unten
  schieben", obwohl die Aktion Polished **nach oben** in RAW hebt. Jetzt
  `vertical_align_top`, das exakte Spiegelbild.
- **Entscheidung (Owner, im Plan-Dialog): die beiden Aktionszeilen sind
  identisch** — `promote` + Mülleimer unter RAW **und** im Bottom-Bar unter
  Polished. Der Mülleimer ist damit dort, wo der Owner ihn haben wollte, ohne
  den oberen Zugriff zu entfernen; zwei IDs (`_b`, `_c`), eine Aktion.
- **Tests:** `WorkbenchLayoutPolicyTest`: der „Accordion ist weg"-Test ist
  invertiert (Reihenfolge Toggle → Chevron → Copy → Vorschau → Feld, Chevron
  ohne Accessibility, Vorschau einzeilig + `gone`), der Zonentest kennt die
  neuen IDs, und ein neuer Test vergleicht die **Kinder** der beiden
  Aktionszeilen über einen Eltern-Index im SAX-Collector (`childrenOf`).
  `WorkbenchActivityTest` +5 (zugeklappt/aufgeklappt + Vorschau für Raw und
  Polished, leere Sektion ohne Vorschau, Aufnahmestart öffnet RAW, Mülleimer in
  Zone C).
- **Kein Versions-Bump** — die App bleibt 1.5.1 / 10501.

## 2026-11-24: #202/#203 — ein RAW-Edit wird beim Tippen gespeichert, und Polish committet zuerst

Owner-Report: „In der Workbench wirkt es, als ob das Editieren des RAW-Textes
nicht funktioniert … wenn ich im Textfeld editiere und dann sofort auf Polish
gehe, nicht der aktuellste Text aus dem Eingabe-RAW-Feld verwendet wird."

- **Befund (kein Feld-, sondern ein Commit-Fehler).** `polishCurrent()` las den
  Feldtext korrekt, aber `commitEdits()` lief nur beim Feldverlust (und bei
  Pause/Navigation). Ein Klick auf einen Button verschiebt den Fokus im
  Touch-Modus nicht, also stand im Store noch der ALTE raw: das Polish-Ergebnis
  hing per `updatePolished(id, …)` am alten Text, und das `reload` nach der
  Antwort setzte den alten Text zurück. Genau das liest sich als „mein Edit ist
  weg".
- **Entscheidung: implizites Speichern heißt Speichern beim Tippen.** Der
  TextWatcher startet eine 500-ms-Debounce (`persistRawDraft`), die den Draft
  über `DictationStore.updateRaw` schreibt — und damit wie jeder Raw-Edit den
  Polished-Slot verwirft. Bewusst NICHT Teil davon: `shownRaw` (der D11b-Marker
  „schon an die Zwischenablage geliefert") und das Re-Mergen des Rings; sonst
  würde die Seite unter dem Nutzer springen bzw. die Lieferung beim
  Fokusverlust verschluckt.
- **Zusätzlich: jeder Leser committet zuerst.** `polishCurrent()` beginnt jetzt
  mit `commitEdits()`; damit hängt das Ergebnis am editierten Text und das
  Reload zeigt ihn. Ein danach folgender Fokusverlust liefert den Text nicht
  doppelt (der Marker ist gesetzt).
- **Verworfen (Owner-Vorschlag aus dem Issue, nicht bestätigt):** ein
  Disk-Button über/unter RAW. Die bestehende Policy ist implizites Speichern;
  ein Button wäre ein zweiter Speicherweg und eine zusätzliche Erklärung im UI
  — #201/#204 gingen gerade in die Gegenrichtung.
- **Tests:** 1035 → 1037 (`:app`); beide neuen Tests waren gegen die alte
  Produktionsdatei rot (verifiziert per `git stash`).

## 2026-11-23: #191 — auf einer unfertigen Seite stehen Grund und Ausweg zusammen; der Banner ist der EINE Weg dorthin

*(Banner-Klausel SUPERSEDED 2026-11-29 durch #226: der Banner ist gelöscht — „Leftovers never announce themselves"; die Reihenfolge-Regel gilt ohne die Banner-Stufe: Header → When-line mit dem Grund → Aktionen → Sprach-/Polish-Zone → Raw.)*

Der Gerätetest des #186-Fluges (Samsung, Flugmodus) hat die Anordnung aus #188
widerlegt: auf einer unfertigen Seite standen die vier Aktionen (Retry STT,
Restore, Share, Dismiss) ganz unten — der Owner blätterte erst 1/3 · 2/3 · 3/3,
bevor er Retry STT fand. Der Banner nannte Zahl und Zeit, las sich aber nicht
als etwas, das irgendwohin führt. Zwei Regeln, die daraus folgen; sonst ändert
sich nichts (gleiche Aktionen, gleiche `RecoveryActions`-Regel, gleiche
`pendingTarget`/Retry-Pfade, kein automatischer Seitenwechsel).

- **Reihenfolge auf einer unfertigen Seite:** Header-Icons → Banner (falls
  vorhanden) → When-line mit dem Grund → **Aktionen** → Sprach-/Polish-Zone →
  Raw. Nichts steht zwischen dem Grund und dem Ausweg; die Aktionen sind
  `0dp` + `layout_weight=1`, damit die langen Labels auf einem schmalen Schirm
  im Button umbrechen statt aus der Seite zu laufen (kein eigener Scroller —
  nur die äußere ScrollView scrollt, #173 Entscheidung 8).
- **Der Banner ist die EINZIGE Affordanz, die zu einem Leftover führt.** Er
  sitzt direkt unter dem Header, ist voll breit, trägt Zahl + neuesten Stamp +
  „tap to open" und einen Ripple. Er ist **nicht** mit der Akzentfarbe gefüllt:
  DeviceDefault-Akzent ist im hellen Theme dunkel (#475D92 in AOSP) und im
  Nacht-Theme sehr hell (#D9E2FF) — weder `textColorPrimary` noch
  `textColorPrimaryInverse` bleibt auf beiden lesbar. Deshalb Akzent-Text +
  2-dp-Akzent-Rahmen auf `?android:attr/colorBackground`, Höhe aus
  `?android:attr/listPreferredItemHeightSmall`, Innenabstand aus
  `listPreferredItemPadding{Start,End}` — alles Theme-Attribute, kein
  Farbliteral (`XmlColorPolicyTest`).
- **Kein automatischer Seitenwechsel** (Owner-Entscheidung, bewusst): die
  Compose-Seite bleibt die Landeseite; der Banner ist der erklärte Weg zum
  Leftover, nicht ein Sprung beim Betreten.

## 2026-11-22: #188 — die unfertigen Diktate sind Seiten des Workbench-Rings

#185 gab den Leftovers einen eigenen Screen (Activity + Layout + eigene Liste) neben dem Ring.
Das waren zwei Listen über dieselbe Frage — „was wartet noch auf mich?" — und
der Nutzer musste zwischen ihnen springen. #188 legt sie zusammen: ein Ring,
zwei Seitenarten. Vier Entscheidungen, alle vom Owner am 2026-11-22 bestätigt.

- **Zusammengelegte Sicht, KEIN Schema-Wechsel.** Ein `WorkbenchPage` ist eine
  Sicht über seine Quelle — `DictationStore` bleibt die eine Wahrheit für Text,
  `FragmentJournal` die eine für Audio. Keine Seite wird persistiert, kein Feld
  kommt dazu, kein zweiter Store entsteht. Ein Schema-Umzug hätte die
  Audio-Wahrheit in die Text-Welt kopiert, und der nächste abgebrochene Lauf
  hätte zwei Zustände, die auseinanderlaufen können.
- **Chronologisch nach der letzten Änderung.** Aufsteigend wie
  `DictationStore.loadAll()` (`updatedAtMs` für gespeicherte Diktate,
  `startedAtMs` für ein Leftover, ein undatiertes Leftover ans ENDE, Gleichstand
  über die id). Das letzte Element ist „neueste". Begründung: ein Leftover hat
  keinen Inhalt, den man anfassen könnte — sein Start ist sein ganzes Sein, und
  eine Seite, die von heute sein könnte, darf nicht unter allem anderen
  begraben werden. Ein Sonderfall „Leftovers immer oben" wurde verworfen: er
  hätte zwei Ordnungen in einem Ring erzeugt, und der MRU-Begriff (#173) gilt
  für Text, nicht für Seiten.
- **Die Leftover-Seite ist read-only und nicht fokussierbar.** Raw ist leer,
  `isEnabled`/`isFocusable` false; `DictationTarget` ist dort `NEW`, also legt
  ein geliefertes Transkript ein NEUES Diktat an, statt eine Seite zu editieren,
  die nichts zu editieren hat. Die Alternative (Raw editierbar lassen) hätte
  bedeutet, dass die IME in ein Feld schreibt, dessen Inhalt nie gespeichert
  werden darf — der `read()`-Invariant von `DictationStore` (leeres `raw` wird
  verworfen) macht daraus sonst eine still verlorene Eingabe.
- **Der eigene Screen aus #185 wird eingestellt, die Aktionen ziehen auf die Seite.**
  Die Activity, `activity_recovery.xml`, `item_recovery.xml`, ihr Manifest-Eintrag,
  `ContrastMatrix.SCREEN_RECOVERY` und ihr Test sind gelöscht;
  Retry STT / Restore text / Share audio / Dismiss sitzen auf der Seite
  (`RecoveryActions`-Regel unverändert). Die zwei nicht-trivialen Abläufe sind
  als `recovery/RecoveryRestore` und `recovery/RecoveryShare` extrahiert, damit
  die Workbench keine zweite Kopie trägt und die Verträge (Store vor
  Journal-Delete; SEND vs SEND_MULTIPLE) testbar bleiben. `RecoveryCoordinator.onFinished`
  hat jetzt genau EINEN Besitzer (die Workbench).
- **Der Banner ist Zähler + Sprung.** `"<n> incomplete dictations · <stamp des
  neuesten>"`, Tap springt auf `WorkbenchPages.newestLeftoverIndex` — es gibt
  keine Liste mehr, hinter die er führen könnte.
- **Verworfen:** ein `updatedAtMs`-Feld im Journal (Schema), eine dritte
  Store-Instanz als Merge-Cache (die drei bestehenden Instanzen und ihr
  per-Instanz-`@Synchronized` sind schon eine Falle), und ein Auto-Öffnen der
  neuesten Leftover-Seite beim Betreten (das würde den Nutzer aus der
  Compose-Slot-Zone reißen, D15).

## 2026-11-20: #178 — Die Workbench hat zwei Polish-Sites und ein read-only Polished-Feld

- **Zwei Polish-Knöpfe, eine Sprache:** `workbench_polish_a` (Zone A, über
  Raw) und `workbench_polish_b` (Zone B, zwischen Raw und Polished) sind beide
  `Button`s mit `ic_polish` und dem Text "Polish"; die beiden
  Sprach-Spinner (`workbench_language_a`/`_b`) teilen EINEN per-Besuch
  `polishLanguage` — D9 aus #173 (die per-Diktat-Sprache des Spinners, nie in
  `settings.targetLanguage` zurückgeschrieben) bleibt gültig. Ein dritter
  Trigger existiert nicht.
- **Polished ist read-only:** `workbench_polished` ist ein `TextView`
  (`focusable=false`), kein `EditText`; das Feld kann keinen Fokus halten, also
  ist `POLISHED_EDIT` als Ziel entfallen — `DictationTarget` ist nur noch
  `NEW` / `RAW_EDIT`.
- **Promote und Clear sind Store-Aktionen an Ort und Stelle:**
  `DictationStore.replaceRawWithPolished(id)` setzt Raw = Polished (der
  Polished-Text bleibt stehen, MRU-Bump nur bei echter Änderung, `null` ohne
  Polished-Text — **superseded by #208**: Promote leert den Polished-Slot,
  ein Zug statt einer Kopie; siehe den Top-Eintrag);
  `clearPolished(id)` setzt Polished auf `null` (Bump nur bei
  Änderung).
- **Enablement lebt in reinem Code:** `ui/WorkbenchActions.enabled(hasRaw,
  hasPolished, polishing, ringSize, onCompose)` → `Actions(polish, promote,
  clearPolished, copyRaw, copyPolished, prev, next, new)`; die Activity
  schreibt keine Enablement-Regel. Die Asymmetrie ist Absicht: ein einziger
  gespeicherter Eintrag ist von der Compose-Seite erreichbar
  (`prev/next = ringSize >= 1`), nicht innerhalb des Rings (`>= 2` — ein
  Ein-Eintrag-Ring wäre ein Self-Loop).
- **Chrome:** nur Icon-Header (◀ · Positionslabel · ⚙ · ＋ · ▶) und drei
  Aktionszonen (A über Raw, B zwischen Raw und Polished, C unter Polished); die
  Accordion-Maschinerie aus #173 ist entfernt, beide Felder stehen dauerhaft.
- **Tests:** neu `WorkbenchActionsTest`, `PostSendParkingPolicy`-Suite; die
  Store-Fälle für `replaceRawWithPolished`/`clearPolished` und die
  `WorkbenchLayoutPolicyTest`-Geometrie sind angepasst. 767 Tests grün
  (`:app` 541, `:core` 171, `:analyzer` 55), `lintDebug` 0 Fehler,
  `assembleRelease` grün.
- **NO version bump (owner policy).**

## 2026-11-20: #176 — the Workbench polishes only when asked: Auto LLM removed

Owner decision after the keyboard handover landed: *"ich habe das so diktiert
und dann war ich eigentlich fertig … ich muss den Tastatur-Wegblenden-Knopf
einfach verwenden."* That settled the send/dismiss flow (#174/#175); the next
question was the Workbench's button clutter and whether Auto LLM earns its
place. **It does not.**

- **Why it goes:** the Workbench is a text manager — dictate, redact, deliver.
  Auto LLM rewrote the Raw text on field-leave, i.e. exactly the text being
  redacted, and it was a second trigger for the same action as **Re-polish**
  (the rule "polish once on field-leave while the Polished slot is empty" is a
  state machine nobody re-derives later). A polish is now a deliberate click.
- **What stays untouched and matters:** Workbench dictations are still raw —
  #168 forces raw inside our own app and the IME bar is disabled there, so the
  "polish happened in the IME" and "polish happened in the Workbench" paths can
  never both fire. The polish itself is `TranscriptionPipeline.polish`,
  driven by Re-polish with the per-dictation language (never written back to
  `settings.targetLanguage`). A raw edit still discards the polished slot, no
  confirmation, no re-polish. **The "Re-polish is the only polish site" reading
  is superseded by #178** — the Workbench now has two polish buttons (above Raw,
  below Polished) sharing one per-visit language; the superseded claim is in
  HISTORY.md.
- **Removed:** the checkbox (`activity_workbench.xml`), `workbench_auto_llm`
  string, `SettingsStore.workbenchAutoLlm` + its key, the checkbox wiring and
  `silenceAutoLlm` guard, `onAutoLlmChanged`, the `onFieldLeft` auto-polish
  block (#173 decision 9) and the auto-polish after a delivered dictation
  (#171). No migration — the stale key is never read.
- **Tests:** four Auto-LLM tests removed; the former "with auto-llm off …" test
  survives renamed as *"a delivery never polishes on its own — a raw edit
  empties the polished slot"*, because that is now the invariant for every
  delivery, not a branch.
- **Supersedes** the Auto-LLM clauses of #171 (D8) and #173 (decision 9); the
  page/MRU model of #173 is unaffected (its accordion was removed later, by
  #178).
- **NO version bump (owner policy).**

## 2026-11-19: #173 — the Workbench entry model: compose slot, page-decided target, MRU ring

Owner report after the first real run on the OnePlus plus the grilling of
2026-11-19. **This entry replaces D4's target rule ("a manually changed Raw
field ⇒ continue that edit") and D4's entry picture ("opening the screen shows
the newest dictation and never creates")** — the page model below is binding.

- **The visible page decides the target, never a text comparison.** Compose slot ⇒ NEW · stored dictation ⇒ RAW_EDIT (at the caret, whether or not the user typed first). The old rule compared the field text with the text shown at render time, so a caret move alone meant "new" and dictating into an old Raw silently created another entry. Consequence: on a stored page a dictation never creates an entry; the compose slot and ＋ are the only creators. **The third branch (focus in Polished ⇒ `POLISHED_EDIT`) was removed by #178** — two targets only, and the read-only polished field cannot hold focus; the superseded text is in HISTORY.md.
- **The compose slot is transient.** It exists in memory only, is the page on entry, is never persisted while empty, never counts against the cap and is not part of the ring. Navigating away from a pristine slot discards it; any content materialises it first (`DictationStore.append`), also when ＋ is pressed. A dictation without raw text is rejected by `read()`, so polished-only slot content becomes the raw text when materialised.
- **A fresh slot on every `onCreate`** — cold start, rotation, dark-mode change, process-death restore alike. No `savedInstanceState` plumbing: `onPause` materialises a typed-into slot, so nothing is lost; the user returns to a fresh entry page.
- **Ordering is last-touched (MRU).** `Dictation.updatedAtMs` is the sort and eviction key (legacy files fall back to `createdAtMs`); `append` sets both stamps, `updateRaw`/`updatePolished` bump only on a real change. Display order and eviction order are the same list, so they cannot disagree. Mere browsing never bumps. (Re-affirmed 2026-11-25 by #208 after a same-day excursion to creation order was retracted — see the top entry.)
- **The ring wraps; the compose slot is outside it.** ◀/▶ cycle the stored dictations in both directions; both arrows leaving the compose slot land on the newest. The label is `n / m` in the ring and "new" on the compose slot. ＋ New sits centred in the header and is always enabled; on an already-pristine slot it only focuses Raw.
- **The fields are permanently visible, stacked in one column.** `wrap_content` + `minLines=2`, no inner scrollbar, no cap — only the outer ScrollView scrolls. **#178 removed the accordion:** each label row carries only the label and the copy icon, the actions live in three zones around the fields, and there is no chevron and no one-line preview any more (superseded text in HISTORY.md). `WorkbenchLayoutPolicyTest` still pins the geometry statically.
- **No automatic polish remains.** The Auto-LLM bullet of this entry (polish once on Raw field-leave while Polished is empty) is gone since #176 — see that entry; a raw edit still discards the polished text.
- **The IME auto-start stays** (decision 4 of the grilling): entering the Workbench starts the recording and shows the soft keyboard. `showSoftInput` from `onResume` was measurably ignored on the OPO (`mShowRequested=false`), so `revealSoftKeyboard()` retries from `onWindowFocusChanged` and also asks the compat insets controller. Verified on the device (`mInputShown=true`, keyboard above the insets-padded content).
- **Swipe navigation is out of scope** (owner, parked 2026-11-19) — it needs its own issue and a decision between ViewPager2, a fling interceptor and chrome-only swipe.
- **NO version bump (owner policy).**

## 2026-11-19: Epic #166 — the Workbench, and what the grilling settled (#167–#172)

The full decision set D1–D15 lives in issue #166's "Grilling complete" comment
(the spec). This entry records the implementation-shaping consequences.

- **The FIFO is a directory, not a preference.** One JSON file per dictation under `filesDir/dictations/`, temp file + rename (#167). SharedPreferences rewrites the whole file on every `apply()` and would lose exactly the edits the persistence exists for; the directory is excluded from cloud backup and device transfer in ALL three rule containers, pinned by `BackupRulesTest` exactly like #101 does for the secrets file.
- **A dictation is created by a transcript, and the target is decided when the recording STARTS.** The IME inserts into the focused field (D10), so after the insertion a user edit and a keyboard insertion are indistinguishable. `WorkbenchActivity` therefore snapshots the target on `StateChanged(RECORDING)`: Polished focused ⇒ edit the polished text; a manually changed Raw field ⇒ continue that edit; otherwise ⇒ a new FIFO entry (D4). Opening the screen never creates or evicts anything. (**SUPERSEDED by #173** — the target rule is now page-decided, the entry page is the transient compose slot; see the top entry.)
- **LLM is forced off inside our own app, session-scoped, never persisted.** `LlmTargetPolicy` + `TranscriptionPipeline.forceRawMode` set by the controller for exactly one run (#168). The bar toggle renders disabled. (**Display rule superseded by #211:** it shows the **effective** state — unchecked inside our own app — not the global one; the old "shows the still-global state, 'off' would be a lie" reasoning held only while the toggle was enabled.) The global `raw_mode` is never written by the rule.
- **The Workbench has no automatic polish.** The pipeline's `polish(raw, language)` is the deliberate polish path; #176 removed Auto LLM entirely (no setting, no field-leave trigger, no post-delivery trigger), and #178 split its one trigger into two buttons sharing one per-visit language (see both entries). A raw edit discards the polished slot with no confirmation and no silent re-polish (#171).
- **Delivery is unconditional and sensitive.** Send ⇒ transcript, changed field on focus loss ⇒ its text, copy button ⇒ the visible field; unchanged field left ⇒ nothing. `ClipboardDelivery` sets `EXTRA_IS_SENSITIVE` on API 33+ — an automatic delivery is not the deliberate IME-salvage copy (#170, #138's asymmetry is intended).
- **The Workbench is the launcher entry; Settings becomes an unexported screen** reached from the Workbench and the IME gear (#169). Exactly one MAIN/LAUNCHER activity, pinned by `LauncherEntryTest`.
- **The screen owns its insets** (`WorkbenchInsets`: bars + cutout + IME, max per side, rebuilt from the XML base) — the first activity that does, because targetSdk 36 lays it out edge-to-edge.
- **Documents amended, not silently overridden:** CONVENTIONS' "the UI never shows raw" is explicitly amended (Raw/Polished are now field labels), DOMAIN's statelessness is scoped to the service (the app is stateful by design), and AGENTS.md's AppCompat/Material claim is corrected (false since #61).

## 2026-09-30: Dictation target recorded at dictation start (#102 amendment)
- **Choice**: Both entry points call `SettingsStore.recordKnownApp(callerPackage)` when a dictation **starts** — IME `PolishedVoiceInputIME.startIfPermitted()` (send-button start + `onStartInputView` auto-start) and bound `PolishedRecognitionService.onStartListening()` (after `resolveCallerPackage`). The insertion/delivery-time calls stay as the authoritative capture/fallback and are absorbed by the 24 h throttle, so still no extra disk I/O. No `SettingsStore` API change, no Settings UI change.
- **Reason**: The MRU/learning was only bumped on a **successful insertion**, so while dictating into an app (RECORDING/PAUSED) and opening Settings via the IME gear — which pauses and launches Settings — the previously-inserted app was still on top, violating the minimum requirement that the currently active app is on top. `currentCallerPackage()` was likewise re-resolved after focus could have moved.
- **Semantics**: "used" now starts at dictation **start** — an app the user starts dictating into but cancels is learned (owner-approved; simpler than an MRU-only start bump that would preserve insertion-only persistence).
- **Tests**: `SettingsStoreTest` +1 ("recording the target at dictation start makes a new app the top entry immediately"). `./gradlew test` → **281 green** (was 280); `./gradlew assembleRelease` green. Owner on-device feel-check **done 2026-10-01** (daily use); #102 closed, shipping in v1.3.4 (10304).

## 2026-09-30: In-memory MRU ordering for the learned-app dropdown (#102)
- **Choice**: `SettingsStore` keeps a `@Volatile` immutable `mruOrder: List<String>` (copy-on-write, mirroring `knownAppsCache`). `recordKnownApp()` moves the package to the front on every successful dictation **before** the 24 h throttle check; `knownAppsByRecency()` returns MRU-ordered apps first and the remaining known apps by descending `lastSeenMs` (MRU entries no longer in the known map are dropped defensively); `forgetKnownApp()` removes the package from the MRU list. Settings UI unchanged — the top entry (now the last-used app) is already auto-selected (`SettingsActivity.kt:199`).
- **Reason**: #100's ordering (descending `lastSeenMs`, rewritten only every 24 h) left a re-used app below a more-recently-inserted one within a day, contrary to the everyday expectation that the app just dictated into is on top. Settings is normally opened from the IME gear in the same process, so an in-memory list is exact for the common flow.
- **I/O**: zero additional disk writes and reads — the MRU is memory-only; the existing `known_apps` throttle/write path is untouched.
- **Tradeoff**: Exact only within a running process; after a process death the order falls back to the stored `lastSeenMs` (up to 24 h coarse). Persisting a scalar `last_used_package` per dictation (Option B) was considered and deferred — addable later without rework.
- **Semantics**: "used" = successful dictation insertion; selecting/editing a width in Settings does not reorder.
- **Tests**: `SettingsStoreTest` +3 (bump inside the 24 h window; A→B→A restores A; forget drops the MRU entry). `./gradlew test` 280 green.

