---
type: State
title: Project State — Workbench
description: The Workbench pages, the entry model, the polish sites and the recovery surface.
tags: [knowledge, state, workbench]
generated: { by: opencode/knowledge-persistence, at: 2026-12-22T02:55:49Z }
verified: { by: opencode/knowledge-persistence, at: 2026-12-21T17:00:00Z }
sources: ["#333", "#323", "#314", "#308", "#288", "#291", "#295", "#296", "#302", "#303", "#305", "#235", "#236", "#237", "#238", "#239", "#240", "#241", "#242", "#249", "#250", "#251", "#252", "#253", "#254", "#255", "#256", "#257", "#258", "#259", "#260", "#261", "#262", "#263", "#264", "#265", "#266", "#267", "#268", "#270", "#271", "#279"]
status: stable
---

# Project State — Workbench

## #339 — Beschädigte Diktate werden sichtbar: Seite im Ring, Restore, Einmal-Toast (2026-12-27, umgesetzt, am 2026-12-27 auf Owner-Anweisung ABGENOMMEN und GESCHLOSSEN)

- **Store (`DictationStore`):** EIN privater Scan hinter `loadAll()` und dem neuen `loadDamaged(): List<DamagedDictation>`; `DamagedDictation(fileName, changedAtMs, reason)` mit `reason` = `UNPARSEABLE | EMPTY_FILE | BLANK_ID | TEMP_UNRECOVERABLE | TEMP_RESTORABLE` (`restorable` nur für `TEMP_RESTORABLE`), `changedAtMs` = `lastModified` (Fallback `yyyyMMdd-HHmm`-Präfix des Namens, sonst `null`). Gültige JSON mit leerem `raw` ist KEIN Schaden (App-eigener Zustand, bleibt unsichtbar). `discardDamaged(fileName)` löscht genau eine direkte `.json`/`.json.tmp`-Datei (Namensprüfung, kein Pfad-Traversal); `restoreTemp(fileName)` benennt einen parsebaren Temp-Rest zu `<id>.json` um (id aus dem JSON, `SAFE_ID`-Muster, kein `..`, Ziel darf nicht existieren). `loadAll()` unverändert; `pruneToSize()`/`clear()` fassen beschädigte Dateien nicht an (`clear()` löscht weiter nur `*.json`).
- **Ring (`WorkbenchPage`):** `WorkbenchPage.Damaged(entry)` (kein Text, read-only, nicht fokussierbar), `WorkbenchPages.merge(dictations, leftovers, damaged = emptyList())` (Default hält alle Bestandsaufrufe stabil), `changedAt`/`idOf` (Dateiname) behandeln sie; `storedCount` zählt weiter nur `Stored`.
- **Aktionen (`WorkbenchActions`):** neuer Parameter `onDamaged` — alle Textaktionen und die Sprache sind auf einer beschädigten Seite aus, Navigation/new wie gehabt.
- **Workbench (`WorkbenchActivity`):** `mergedPages()` lädt `store.loadDamaged()` bei jedem Merge (`reload`/`refreshPages`/`syncPositions`/`materialiseCompose`); `Selection.Damaged(fileName)` + `currentDamaged` (im `savedInstanceState`), `pageVisitKey`, `render`, `applyRawSection`/`applyPolishedSection`, `openFromPreview`, `onRecordingStarted` behandeln Damaged wie Leftover (kein Text, kein Fokus, kein Platzhalter, `DictationTarget.NEW`). When-Line: `damagedDetail(entry)` (Grundstring je `DamageReason`); Hint: `workbench_damaged_hint` bzw. `workbench_damaged_restore_hint`; die geteilte Aktionszeile `workbench_leftover_actions` zeigt Dismiss (mit Bestätigungsdialog `workbench_damaged_dismiss_title`/`_message` → `store.discardDamaged`) und bei `restorable` den neuen Knopf `workbench_restore_temp` (→ `store.restoreTemp`, danach `Selection.Stored(id)`; Ablehnung → Toast `workbench_restore_temp_failed`, Seite bleibt). Erfolgs-Toast `workbench_restored_temp`. Layout/Policy: fünfter erlaubter Row-Knopf, `AppButtonPolicyTest`/`WorkbenchLayoutPolicyTest` nachgezogen.
- **Einmal-Toast (F1):** `notifyDamagedOnce()` in `onResume` nach `reload()` — `plurals workbench_damaged_notice` („1 dictation could not be loaded“ / „%1$d dictations could not be loaded“), `Toasts.show`, einmal pro Prozess (`WorkbenchActivity.damagedNoticeShown`, `internal`, Test-Reset in `@Before`), erscheint nur bei `loadDamaged().isNotEmpty()`. In `ToastTextPolicyTest.toastPlurals` eingetragen.
- **Folgeticket (F4):** **#341** „Fehlgeschlagenes Speichern eines Diktats sichtbar machen“ angelegt (Body-Rückverweis auf #339, kein Sub-Issue-Link); `write()`-Fehler bleiben in #339 `Log.w`.
- **Tests:** `DictationStoreTest` 49 (+Schaden-/Restore-/FIFO-Fälle), `WorkbenchPageTest` +4, `WorkbenchActionsTest` +1, `WorkbenchActivityTest` +8 (99; Seite read-only, Dismiss-Dialog, Restore, Toast einmal pro Prozess, Singular/Plural, leerer-raw-Fall, Rotation, Delivery auf Damaged), `ToastTextPolicyTest` (`workbench_damaged_notice`, `workbench_restored_temp`, `workbench_restore_temp_failed`), `AppButtonPolicyTest`, `WorkbenchLayoutPolicyTest`.
- **Verifikation:** Zielklassen, volle Suite + Lint erzwungen grün (Lint „No issues found.“), `assembleRelease` warnungsfrei, vier Doku-Gates, pre-push grün; kein Version-Bump/Release; `docs/FEATURES.md`-Satz folgt beim Abschluss.
- **Owner-Verdikt/Closing (2026-12-27):** Anweisung „pls close ticket" — abgenommen; `docs/FEATURES.md`-Satz ergänzt, `owner-verdict`-/`ready to ride on`-Label entfernt, Issue GESCHLOSSEN (closing), Pipeline-State archiviert.

## #333 — Platzhalter, eine Linien-Rolle, System-Toasts im Workbench (2026-12-24, umgesetzt — am 2026-12-24 vom Owner abgenommen und GESCHLOSSEN)

- **Platzhalter:** `workbench_none_yet` ersetzt durch `workbench_placeholder_raw` („Enter Text here.") und `workbench_placeholder_polished` („No polished text available"); View-Ids `workbench_none_yet_raw`/`workbench_none_yet_polished` bleiben, Tap-/Long-Press-Listener unverändert, offener Raw-Hint bleibt „Raw". Dokumentation/Mockup (`docs/help.html`, `docs/design/ui/workbench.html`, `.sketch`) und Tests nachgezogen.
- **Linien & Rahmen:** `res/color/line.xml` (30 % `colorForeground`) für `workbench_field_divider`, `raw_bar_top_line`/`raw_bar_row_line`/`raw_bar_bottom_line`, `AppButton` und Help-Pille (letztere bleibt Pille); `raw_bar_language` verliert die Plattform-Unterstreichung (`@null`). Voller Screenshot-Lauf `scripts/screenshots.sh --serial emulator-5556 --out docs/img` (32 PNGs/16 Zustände + `manifest.json`, 8 dunkle `phoneScreenshots/` byte-identisch; Sichtprüfung: Platzhalter/Linien sichtbar, kein Toast in Pflichtzuständen).
- **Toasts:** alle Workbench- und IME-Meldungen sind Android-System-Toasts (eigene Toast-Leiste gelöscht, abgelöst durch #333); `WorkbenchActivityTest` auf `ShadowToast` umgestellt. Screenshot-Treiber: konservative Toasts-Wartezeiten + `wait_toast_gone()`/`assert_no_toast()`-Gate mit Emulator-Selbstprobe.
- **Review-Fix B1/B2 (`9bd2a4c`):** der manuelle Recovery-Fehler-Toast zeigt nur noch das kurze Label `recovery_failed` („Re-run failed"), `failure.message` geht nur in `Log.w` (die Ursache bleibt auf der Leftover-Seite in `recovery_failed_reason`); `WorkbenchActivityTest` prüft das kurze Label und die Abwesenheit der Ursache; `ToastTextPolicyTest` pinnt die Call-Site; N3-Platzhalter-Kommentare bereinigt.
- **Owner-Verdikt/Closing (2026-12-24):** „Everything turned out really beautiful. Please close the ticket." — abgenommen; 7T `f6de166c` per SSH/termux-open mit APK `/sdcard/Download/polished-333.apk` (Build `9bd2a4c`) installiert und geprüft, Pixel 10a `68251JEA307489` + A03 `R7SRB06XF5K` trugen `9bd2a4c` via `installRelease`; `owner-verdict`-Label entfernt, Issue GESCHLOSSEN (closing), Pipeline-State archiviert (Orchestrator nach diesem Doku-Push). **Pipeline:** Plan explizit vom Owner freigegeben (Plan-Kommentar `8034970367`); Plan-Review 2/5 approved (R1 3 blocking gefixt, 4 non-blocking); Code-Review 2/5 approved (R1 B1/B2 in `9bd2a4c` gefixt, B3 Orchestrator: `owner-verdict`-Label + Tester-Checkliste Kommentar `8037684706`; R2 6 non-blocking); Post-Flight erzwungene gefilterte Aggregat-Verifikation grün (33 Tasks executed, BUILD SUCCESSFUL), Working Tree clean, `origin/main == HEAD == 9bd2a4c`; kein Version-Bump/Release.


Moved out of `STATE.md` in #206; sections are verbatim, newest first. The current status line, focus and pending items stay in `STATE.md`.

## #314 — Farben vom System: Trennlinien, Share-Platzhalter, Palette gelöscht (2026-12-21, umgesetzt — am Gerät abgenommen und GESCHLOSSEN)

- `SettingsDivider` + `workbench_field_divider` + `raw_bar_top_line`/`raw_bar_row_line`/`raw_bar_bottom_line` wechseln von `@color/text_secondary`/`@color/recording_divider` auf `?android:attr/colorForeground` mit `android:alpha="0.3"` (Q1-Rückfall; Höhen/Margins unverändert). `WorkbenchThemeTest` pinnt Maske (`?android:attr/colorBackground`), Rollen und 0,3-Alpha.
- `ic_share_target_placeholder` ist `#FF000000`; `bar_share_direct` trägt `android:tint="?android:attr/textColorPrimary"` (erste Frame), `SharePair.showTarget` setzt den Theme-Tint für den Platzhalter zurück und `null` für ein echtes Logo; `WorkbenchShareTest` angepasst. `surface`/`surface_card`/`card_outline` aus beiden Paletten gelöscht; `WorkbenchLayoutPolicyTest`/`WorkbenchThemeTest` auf die neuen Rollen gezogen.
- Doku: `CONVENTIONS.md`, `decisions/foundations.md`, `docs/design/ui/` (Mockup-Rollen).
- **Owner-Verdikt (2026-12-21, OnePlus 7T `f6de166c` + Samsung A03 `R7SRB06XF5K`, hell + dunkel): abgenommen** — Trennlinien mit 0,3-Alpha, Share-Platzhalter-Tint, gelöschte Palette und die Output-Control-Preset-Reihe mit 8dp `layout_marginStart` passen. Schlussbericht 7919907126, Issue mit diesem Commit geschlossen.

## #308 — Sprach-Dropdown-Breite: echte Zeilenmessung + Sicherheitsmarge (2026-12-20, umgesetzt; am 7T abgenommen — Owner-Verdikt „perfect", Schließung mit diesem Commit)

- **Was:** neues `ui/LanguageDropdownLayout` (geteilt mit dem IME): misst den `language_name`-Label im echten Zeilenlayout (`item_language_dropdown.xml` bzw. `ime_spinner_dropdown_item.xml`) mit `UNSPECIFIED` (echte Schrift/Padding) + 2-dp-Sicherheitsmarge, `backgroundHorizontalPaddingPx(field)` (Popup-Hintergrund), `dropDownWidthPx(field, options, measureOption)` = `LanguageDropdownWidthPolicy` mit Seam; Konstanten `SCREEN_MARGIN_DP=16`, `SAFETY_MARGIN_DP=2`, `MIN_WIDTH_DP=56` wandern hierher. `WorkbenchActivity`: `languageMeasureProbe` (Paint-Probe `measureText.toInt()+1`), `dropdownBackgroundPaddingPx` und die beiden Padding-/Margin-Konstanten gelöscht; Seam `measureLanguageOptionWidth` defaultet auf `LanguageDropdownLayout.measureItemWidthPx(this, text)`; `showLanguageDropDown` delegiert an `dropDownWidthPx`. Policy unverändert in der Formel, KDoc auf „gemessene Zeilenbreite inkl. eigener Padding + Marge, Policy addiert nur Popup-Hintergrund-Padding" gezogen. `item_language_dropdown.xml` unverändert.
- **Ursache (am A03 belegt):** installiertes 1.7.1, 720 px / density 320: Popup-Frame 332 px; „LLM, keep language" rendert 243..521 = 278 px, links/rechts je 27 px Rand → Text + 24-dp-Zeilenpadding + Popup-Hintergrund = exakt die Popup-Breite, **null Reserve**. #303 hatte also recht exakt gemessen; jede andere Systemschrift/Rundung kippt in den Umbruch.
- **Tests:** `LanguageDropdownLayoutTest` neu (Zeilenmessung = direkte Label-Messung + Marge für beide Row-Layouts; `dropDownWidthPx` = Policy mit injiziertem Seam), `LanguageDropdownWidthPolicyTest` (+ Regression „längster Nicht-Monospace-Eintrag gewinnt + Hintergrund-Padding"), `WorkbenchActivityTest` (Erwartung mit Hintergrund-Padding statt Zeilenpadding, Seam-Semantik).
- **Doku:** `CONVENTIONS.md` (Dropdown-Breite #303/#308), `ARCHITECTURE.md`, `pitfalls/ime-field.md` (Null-Reserve/echte Zeilenmessung), `decisions/workbench.md` (#308), Router, log.
- **Owner-Verdikt (2026-12-20, OnePlus 7T nach `install -r`): „perfect".** Workbench- und IME-Dropdown so breit wie der längste Eintrag, kein Umbruch von „LLM, keep language".

## #306 — IME-Workbench-Icon: Werkzeug-Silhouette ersetzt die Tabelle (2026-12-19, umgesetzt — am Gerät abgenommen und GESCHLOSSEN 2026-12-19)

- **Icon:** das vom Owner gelieferte SVG (`tools-svgrepo.svg`, viewBox 359.211) wurde auf 24 dp / 24 Viewport normalisiert und liegt jetzt an der Projektstelle `docs/design/ime-workbench-icon/variant-tools.svg`; das passende Drawable `docs/design/ime-workbench-icon/ic_workbench-variant-tools.xml` daneben ist der gleiche Pfad in einem `<vector>` (eine Füllfarbe `#FF000000`, keine eigene Tönung). Das aktive `app/src/main/res/drawable/ic_workbench.xml` ist auf diese Variante umgestellt und trägt weiter `android:tint="@color/recording_icon_tint"`.
- **Doku:** `docs/design/ime-workbench-icon/README.md` (aktive Variante, Tabellen-Zeile, Switching-Befehl), `docs/ai/CONVENTIONS.md`, `decisions/workbench.md` (Superseded-Notiz an #295), `docs/design/ui/ime.html` (Werkzeug-Silhouette) nachgezogen.
- **Verifikation:** `./gradlew test lintDebug assembleRelease` grün (BUILD SUCCESSFUL), `check-docs.py` und `check-ui-mockup.py` 0 Fehler.
- **Owner-Verdikt (2026-12-19): passed.** Issue GESCHLOSSEN; `docs/FEATURES.md` um den nutzersichtbaren Satz ergänzt.

## #305 — Summary survives edits; re-polish regenerates it in the same LLM request (2026-12-19, umgesetzt — Owner-Gerätecheck offen)

- **A — Summary überlebt Edits:** `DictationStore.updateRaw`/`updatePolished` lassen `summary` + `summaryLanguage` stehen (nur `polished` fällt weg); `replaceRawWithPolished`/`clearPolishedKeepingSummary` behalten sie; nur `applyPolish` ersetzt/löscht sie (KDoc in `DictationStore`/`Dictation` nachgezogen, N5 Feld-KDoc). `WorkbenchActivity.storedSummaryFor` gelöscht; `commitEdits`-B1-Kommentar und `persistRawDraft`-Kommentar auf die neue Regel umgeschrieben (`summary`-Erhalt im Page-Cache-Swap); `summaryOf`-KDoc und `chooseLanguage`-Kommentar angepasst.
- **B — Ein kombinierter Request:** `TranscriptionPipeline.PolishResult(text, summary?)`, `polishWithSummary(rawText, targetLanguage)` mit einmaligen Gates (`isOnline`/`canReach`), System-Content = Polish-Prompt + Summary-Prompt + `COMBINED_OUTPUT_CONTRACT` (Code-Konstante, F3), User-Carrier = Rohtext, `reasoningEffort` mitgesendet, `llm-prompt` geloggt; `executeChat`-Helfer für `polish`/`summarize`/Combined/Fallback. Parser: balancierte `{...}`-Kandidaten (String-/Escape-bewusst), Unescaped-CR/LF/TAB-Normalisierung in String-Literalen, strikter `Gson`-Adapter (nicht lenient) auf `CombinedPolishDto(text?, summary?)`; fehlendes `text` = Parse-Fehler, blankes `text`+blanke Summary = `PolishResult("", null)` (N3); leere/blanke/null Summary ⇒ `null`. Fallback: genau einmal über `polish` + `summarize` bei unparsebarer 2xx-Antwort (inkl. leerem Body); HTTP-/Provider-/Gate-Fehler ⇒ `Result.failure` ohne Fallback (F5); Plain-Polish-Fehler ⇒ Failure; Plain-Polish ok + Summary-Fehler ⇒ `PolishResult(text, null)` (F1). Leerer Summary-Prompt = ein Plain-Polish-Request, kein Contract. `finishTranscription` unverändert. `PromptStore`-KDoc nachgezogen.
- **Workbench:** `polishRunner`-Seam liefert `Result<TranscriptionPipeline.PolishResult>` (einziger Seam; `summaryRunner` gelöscht), `polish()` ruft genau einen Runner-Lauf pro ✦, bei Erfolg ein `store.applyPolish(id, text, summary, polishLanguage)` + `reload` + `deliver`, bei Fehler nichts geschrieben + Toast. F2: Ergebnis ohne Summary löscht die alte Headline.
- **Tests:** `DictationStoreTest` (Raw-Edit/Replaced-Slot behalten Summary+Sprache, Promote→Raw-Edit behält Summary, applyPolish/clear weiter gepinnt); `WorkbenchActivityTest` (alle 14 `polishRunner`-Stellen auf `PolishResult`, 11 `summaryRunner`-Zuweisungen entfernt; Raw-Edit lässt Summary im Store/Stamp, zweiter ✦ fragt erneut an, Fehler behält alte Polish+Summary, F2 löscht Vor-Headline, Sprachwechsel); `WorkbenchShareTest` (Regression polish → promote → Raw-Edit → Share sendet `EXTRA_SUBJECT`, Copy/Share-N3 sendet erhaltene Summary); `TranscriptionPipelineTest` (+14 Tests: Combined-Happy-Path/Reihenfolge/Contract-Sprachbindung, Plain/Fence/Prosa/mehrere Kandidaten/Unescaped-Newlines, fehlende/blanke/null Summary, N3-Blank, Malformed/Missing-Text/Leerer-Body-Fallback, Fallback-Fehlerfälle F1, leerer Summary-Prompt, Gates einmal/Refusals, HTTP-Fehler ohne Fallback, Request-Zählung 1/3/2).
- **Doku:** `CONVENTIONS.md`, `DOMAIN.md`, `ARCHITECTURE.md`, `decisions/workbench.md` (#305-Eintrag + Superseded-Notizen #302 Q6/#271), `docs/help.html`, `DECISIONS.md`, `HANDOFF.md`, `STATE.md`, `log.md`, Index-Zähler (+1). `docs/FEATURES.md` bewusst nicht (erst beim Issue-Abschluss). `docs/design/ui/*`, README, `assets/prompts.json`, Config-Transfer-Schema unverändert.
- **Verifikation:** erzwungene Zielklassen; volle Suite `./gradlew test --rerun-tasks`; `lintDebug`; `assembleRelease` warnungsfrei; `check-docs.py`, `check_docs_test.py`, `check-ui-mockup.py`, `check_ui_mockup_test.py` grün; pre-push grün. Kein Version-Bump/Release/Screenshot-Lauf.
- **Offen:** Owner-Gerätecheck (`owner-verdict`): langes Diktat → ✦ (Summary erscheint) → Promote → leichter Raw-Edit → Teilen ⇒ Ziel-App erhält `EXTRA_SUBJECT` mit der erhaltenen Summary; zweiter ✦ ⇒ frische Summary in genau einer Chat-Anfrage; leerer Summary-Prompt ⇒ kein Subject; Netzwerk-/LLM-Log zeigt pro ✦ genau eine Chat-Anfrage (Happy Path).

## #303 — Workbench-Verfeinerungen: Porträt zweizeilig, Dropdown-Breite, Preview-Tipp ohne Tastatur, Chevron-only, Preview-Scrollbar (2026-12-19, umgesetzt — abgenommen und GESCHLOSSEN 2026-12-19; Rest-Regression → #305)

- **UI:** `workbench_bar_raw.xml` hat zwischen `raw_bar_polish` und `raw_bar_wrap` die neue Vollbreiten-Linie `raw_bar_row_line` (`match_parent`, 1 dp als Kandidat, `@color/recording_divider`, keine Margins, Default `gone`); `RawBar.setPortrait` schaltet sie im Porträt `VISIBLE` (`WorkbenchActivity.onCreate` aus `resources.configuration.orientation`), im Landscape bleibt sie `GONE`. `FlexRowPolicy.rows` bricht am Vollbreiten-Kind (eigene Zeile), Porträt: Zeile 1 toggle · language · promote · polish, Zeile 2 wrap · copy · share pick · share direct. `workbench_field_toggle.xml`: `field_toggle_icon`/`ic_field_raw` gelöscht, nur `field_toggle_chevron` 32 dp × 32 dp `fitCenter`; `FieldToggle.setIcon`/`icon` gelöscht, `RawBar` setzt kein Icon mehr.
- **Sprache:** `LanguageDropdownWidthPolicy.maxOptionWidthPx(textWidthsPx, horizontalPaddingPx, minWidthPx, maxScreenWidthPx)` neu (pure); `LanguageDropdownAdapter.items()` neu (current shown list); `WorkbenchActivity.showLanguageDropDown` misst über den Seam `measureLanguageOptionWidth` (Default: 16-sp-TextView-Paint), addiert 24 dp Zeilen-Padding + `dropDownBackground`-Padding (N1), `minWidth`, Deckel Bildschirmbreite − 16 dp, setzt `setDropDownWidth` vor `showDropDown()`. Zugeklappt unverändert (`wrap_content`, `minWidth 56dp`, `refreshLanguageWidth`).
- **Preview-Tipp:** `openFromPreview(isRaw = true)` setzt weiter `rawField.requestFocus()`, ruft `requestKeyboard(rawField)` nicht mehr; Leftover unverändert; `revealSoftKeyboard`/`requestKeyboard` bleiben.
- **Scrollbalken:** `applyPreviewScrollbars()` (Anfang von `applyPreviewHeights`): `rawPreviewScroll.isVerticalScrollBarEnabled = bothCollapsed`, `polishedPreviewScroll.isVerticalScrollBarEnabled = bothCollapsed` (ohne Overflow-Unterscheidung); XML `scrollbars="vertical"`/`fadeScrollbars="false"` unverändert.
- **Tests:** `WorkbenchBarArrangementTest` (Reihenfolge mit `raw_bar_row_line`, Porträt-Zeilenumbruch, Landscape `GONE`), `WorkbenchLayoutPolicyTest` (Linien-/Toggle-/Id-Pins, `scaleType=fitCenter`, `field_toggle_icon`/`ic_field_raw` weg), `FlexRowPolicyTest` (Vollbreiten-Kind), `LanguageDropdownWidthPolicyTest` neu, `LanguageDropdownAdapterTest` (`items()`), `WorkbenchActivityTest` (Dropdown-Breite mit Seam + Custom-Rebuild, Tint/Name/Chevron), `WorkbenchPreviewTapTest` (requests leer), `FieldIconsTest` (`ic_field_raw`-Test weg), `WorkbenchRawContractTest` (Scrollbar-Zustandswechsel), `WorkbenchWrapSpinnerTest` (Id-Reihenfolge).
- **Doku:** `docs/help.html`, `docs/design/ui/workbench.html` (`▾`, `raw_bar_row_line`), `docs/design/ui/README.md`, CONVENTIONS/ARCHITECTURE/decisions/state/DECISIONS/HANDOFF/STATE/log.
- **Verifikation:** erzwungene Zielklassen; volle Suite; `lintDebug`; `assembleRelease`; `check-docs.py`/`check_docs_test.py`/`check-ui-mockup.py`/`check_ui_mockup_test.py`. Kein Version-Bump/Release/Screenshot-Lauf.
- **Offen:** Owner-Gerätecheck (eine gemeinsame Checkliste auf dem #303-Build inkl. unveränderter #302-Punkte; Liniendicke == Spinner-Unterstreichung, Dropdown-Breite, Preview-Tipp ohne Tastatur, Chevron-Größe, Scrollbar im aufgeklappten Fall).

## #302 — Workbench-Verfeinerungen: EINE Leiste, Theme-Grund, gemeinsame Preview-Policy, Promote-Icon, Long-Press-Only, sprachunabhängige Summary, Copy/Share, rotierender Stern (2026-12-19, umgesetzt — abgenommen und GESCHLOSSEN 2026-12-19; Rest-Regression → #305)

- **UI:** `workbench_bar_raw.xml` ist jetzt eine vertikale `LinearLayout`-Wurzel (Maske `?android:attr/colorBackground`, Padding 0) mit zwei 2-dp-`recording_divider`-Hairlines (`raw_bar_top_line`/`raw_bar_bottom_line`, volle Breite, kein Margin) um die Pille `raw_bar_one_pill` (`ui/FlexRow`, Padding 8/4 dp); Kinder in Reihenfolge `raw_bar_toggle` · `raw_bar_language` · `raw_bar_promote` · `raw_bar_polish` · `raw_bar_wrap` · `raw_bar_copy` · `bar_share_pick` · `bar_share_direct`. `activity_workbench.xml`: Root ohne Background, `workbench_bottom_spacer` und `polished_bar_bottom` gelöscht, `workbench_polished`/`workbench_polished_preview` `longClickable=true`; `workbench_bar_polished.xml` + `ui/PolishedBar.kt` gelöscht; `DuplicateIncludedIds`-Suppression/Namespace entfernt. `ic_promote.xml` neu (24 dp, U+21EF-Silhouette, `#FF000000`, Tint `?android:attr/textColorPrimary` an der Usage-Site).
- **Sprache:** `raw_bar_language` ohne `android:hint`/`textColorHint`, `contentDescription="@string/workbench_language"`, `minWidth 56dp` bleibt; `RawBar.refreshLanguageWidth()` (requestLayout/invalidate) nach jedem `setText` in `seedLanguageSpinner`/`chooseLanguage`.
- **Kotlin:** `WorkbenchActions.Actions` = `polish`, `promote`, `clearPolished`, `copy`, `share` (`hasRaw || hasPolished`), `prev`, `next`, `new`, `language`; `deleteDictation`/`raw_bar_trash`/`deleteDictation()`/`showDeleteDictationHint()`/`emptyPolished()` entfernt. `applyStickyBars` klebt `raw_top` über die ganze Seite (`raw_bar_top` bis Unterkante `workbench_content`, `heldBars = 1`); `StickyBars.bottomTranslation` gelöscht. `applyPreviewHeights` auf `WorkbenchPreviewPolicy` #302 umgestellt: `capPx` (Sieben-Zeilen-Untergrenze, nie 0), `bothCollapsedCaps` (gleich/ gleichzeitig bis natürliche Texthöhe, Rest ans andere Feld), `polishedCollapsedWithRawExpandedCap` (Rest bis Fensterunterkante), `rawCollapsedWithPolishedExpandedCap` (N10: `H − paddingBottom − rawTop − dividerBlock − heightPolishedField`, Fixpunkt), PAGE-Koordinaten, `setPreviewCap` idempotent; `MIN_PREVIEW_LINES`/`availableHeightPx`/`bottomPreviewCapPx`/`minPreviewPx` gelöscht. Long-Press auf `workbench_polished` und allen drei Preview-Views (`preview_scroll`, `preview`, `none_yet_polished`) → `clearPolishedText()` mit `DictationStore.clearPolishedKeepingSummary(id)` (Summary + Sprache bleiben), Compose-Slot nur in-memory, `isLongClickable` folgt `actions.clearPolished`, Tooltip-String `workbench_clear_polished`; `DictationStore.clearPolished`/`delete` + Tests entfernt. `summaryOf` ohne Sprachenfilter; `storedSummaryFor` behält die Wiederverwendung bei gleicher Sprache + unverändertem Raw; `chooseLanguage` blendet nichts aus. Copy/Share: `preferredText()` (Polished wenn nicht leer, sonst Raw), `copyText`/`sharePreferred`/`sharePreferredDirect` rufen `commitEdits()` zuerst (N3), Copy ohne Subject, Share mit `summaryOfShownPage()`; Wrap genau einmal. `RawBar.setPolishing` rotiert den ✦ per `ObjectAnimator` (360°, linear, 1 s, INFINITE) zusätzlich zur 0.4-Alpha-Dimme, idempotent, Stopp/Reset 0° bei Ende/Fehler/Cancel/destroy (`rotating` als Testseam, `isPolishRotationRunning()`).
- **Tests:** `WorkbenchPreviewPolicyTest` neu (gleich/ungleich/kleines Fenster/kurz/expanded/fix point/nie 0); `WorkbenchActionsTest`, `WorkbenchLayoutPolicyTest` (eine Leiste, Linien, Hintergrund, neue Kinderliste, gelöschte Dateien), `WorkbenchBarArrangementTest`, `WorkbenchStickyBarsTest`, `WorkbenchRawContractTest` (neue Caps inkl. N10), `WorkbenchTrashTest` (Long-Press Polished-Text/Scroller, Summary bleibt, kein Trash, Compose, Running-Take, Auto-Eviction), `WorkbenchWrapSpinnerTest`, `WorkbenchShareTest` (eine Textentscheidung, Copy Polished-else-Raw, Subject, N3, Long-Press-Clear, Summary-Sprache), `WorkbenchActivityTest` (Promote/Copy in oberer Leiste, Long-Press, Rotation, Summary bleibt bei Sprachwechsel), `FieldIconsTest` (ic_promote 24 dp), `DictationStoreTest` (clearPolishedKeepingSummary, delete-Tests weg), `SurfacePaletteContrastTest` (Maske opak = colorBackground = windowBackground in hell/nacht, statische Pins), `DeleteIconTintPolicyTest` nur Kommentar angepasst.
- **Doku:** `docs/design/ui/workbench.html` von Hand auf eine Leiste/Linien/Theme-Grund ohne tote IDs nachgezogen (N1-Ausnahme: Skizzenpaar, Galerie-Text, README-`id`/`class`-Regel für das einmalige Share-Paar bleiben bis zum ersten `public-docs`-Lauf alt); `docs/design/ui/README.md` Farbtabelle/CSS↔Android; `.opencode/skills/public-docs/SKILL.md` ohne `workbench_bar_polished.xml`/`PolishedBar`; `docs/help.html` Workbench-Abschnitt; `docs/FEATURES.md`; CONVENTIONS/ARCHITECTURE/DOMAIN/DECISIONS/decisions/state/HANDOFF/log; Superseded-Notizen #279, #271-Sprachbindung, #295/#296-Leisten, #266, #270, #291 Q7; `STATE.md` Pending „Palette-Ausbreitung" als überholt markiert.
- **Verifikation:** erzwungene Zielklassen; volle Suite `./gradlew test`; `lintDebug` „No issues found."; `assembleRelease` warnungsfrei; `check-docs.py`, `check_docs_test.py`, `check-ui-mockup.py`, `check_ui_mockup_test.py`, `stageHelpAssets` grün. Kein Version-Bump, kein Release, kein Screenshot-Lauf.
- **Offen:** Owner-Gerätecheck (Leiste/Linien/Hintergrund/Preview-Wachstum/Spinner/Promote-Icon/Long-Press/kein Mistkübel/rotierender Stern/Summary-/Copy-/Share-Verhalten; N12: 2-dp-Linien dicker als die OEM-Spinner-Unterstreichung prüfen, N8: Paar-Kohäsion `bar_share_pick`/`bar_share_direct` auf Zeile 1/2 am Gerät), danach Issue schließen.

## #296 — Workbench-Feinschliff: flaches Share-Paar, keine Leisten-Striche, Spinner nach ✦, Line-Wrap an der Auslieferungsgrenze (2026-12-17, umgesetzt — abgenommen, geschlossen)

> **Teile abgelöst durch #302 (2026-12-19): eine obere Leiste, Polished-Leiste/`PolishedBar` gelöscht, Share-Paar einmal, Copy/Share Polished-else-Raw; Line-Wrap-Grenze und 24-dp-Logo-Box bleiben.**

- **UI:** `workbench_bar_raw.xml` Reihenfolge toggle · language · trash · copy · polish · `raw_bar_wrap` · share-pick · share-direct (Spinner von Position 2 auf 5), `bar_share_direct` ohne `android:padding`; `workbench_bar_polished.xml` fünf flache 48-dp-Kinder (`bar_share_pick`/`bar_share_direct` statt Modul-Include); `workbench_bar_share.xml`, `ui/DividedRow.kt`, `ui/RowDividerPainter.kt` gelöscht; `FlexRow` ohne `dispatchDraw`/`measuredRows`; `SharePair.ICON_DP = 24` mit 24-dp-`DrawableWrapper` (`BoundedIcon`, intrinsikloses Logo wird nicht auf 48 dp aufgeblasen); `workbench_field_divider` unverändert.
- **Line-Wrap:** `TranscriptionPipeline.transcribe`/`finishTranscription` ohne `callerPackage` und ungebrochen (raw + LLM + `polish()`); `VoiceSessionController.sessionCallerPackage` (Reset in `beginRecording`, gesetzt in `stopAndTranscribe`), `wrapForDelivery` vor `recordSessionOutcome`: foreign/null → `settings.wrapWidthFor(pkg)`, eigenes Paket unverändert (Q2); `session.json.finalText`, `pendingResult`, Held-Delivery tragen den gewrappten Text. `WorkbenchActivity.deliver` und die vier Share-Wege wrappen global genau einmal (`sharePayload`); Felder/`DictationStore` bleiben byte-gleich ungebrochen; Polished-Copy/Share ist neues Verhalten. Recovery/Leftover ungebrochen, keine Migration.
- **Tests:** `WorkbenchBarArrangementTest`, `WorkbenchLayoutPolicyTest` (keine Modul-/Strich-Pins, neue Reihenfolge/Padding-frei), `WorkbenchWrapSpinnerTest` (Position), `WorkbenchShareTest` (24-dp-Box via `DrawableWrapper`, Copy/Share Raw+Polished gewrappt genau einmal, Fallback ohne Doppel-Wrap, Subject unverändert, Felder/Store ungebrochen), `TranscriptionPipelineTest` (ungewrappt), `VoiceSessionControllerTest` (foreign global/Override, null global, eigenes Paket ungebrochen, `session.json.finalText`, stashed/redelivered, `beginRecording`-Reset), `VoiceSessionControllerSecondaryTest` (RecognitionService-Pfad), `ImeHeldDeliveryTest` (keine Zweit-Wrap), `SurfacePaletteContrastTest` (Datei-Liste ohne Modul); `RecoveryCoordinatorTest`-Stubs auf 2 Argumente.
- **Doku:** `docs/design/ui/*` (Spinner-Position, keine `border-left`/RowDividerPainter), `docs/help.html`, `FEATURES.md`, CONVENTIONS/ARCHITECTURE/DOMAIN, decisions/workbench + ime-field (Amendments), DECISIONS, HANDOFF, log, STATE.
- **Verifikation:** Ziel-Tests `:app:testDebugUnitTest --rerun-tasks` aller betroffenen Klassen 0 Fehler; volle Suite `./gradlew test --rerun-tasks` 0 Fehler; `lintDebug` „No issues found."; `assembleRelease` warnungsfrei; `check-ui-mockup.py` 0 Fehler (52 data-ids, 122 Layout-Ids).
- **Owner-Verdikt (2026-12-17): OK** — keine senkrechten Striche, Direct-Logo passt, Spinner nach ✦, Workbench-Felder ungebrochen, **mit Wrap ≠ „off"** Copy/Share Raw+Polished genau einmal gewrappt, fremde IME-Apps gewrappt (Override), eigene Workbench/Settings-Textfelder ungebrochen (Q2); Issue geschlossen.

## #295 — Workbench-Design: Ein-Pillen-Raw, Seitenfarbe, Option A, Icons, Raw-Löschen, Tabellen-Icon (2026-12-17, umgesetzt — durch #296 abgenommen, geschlossen)

> **Teile abgelöst durch #302 (2026-12-19): Maske `?android:attr/colorBackground`, Root ohne Background, eine Leiste mit `raw_bar_promote`/`raw_bar_copy`, `raw_bar_trash`/`DictationStore.delete` gelöscht, Hairlines statt „einziger Trenner-View"; `FlexRow`/Icons (außer `ic_promote`)/IME-Leiste bleiben.**

- **Leisten:** neues `ui/FlexRow` + pure `ui/FlexRowPolicy` (`rows()`/`positions()`/`gaps()`, Divisions-/Palindrome-Zahlentests in `FlexRowPolicyTest`), gemeinsamer `ui/RowDividerPainter` (auch von `DividedRow` genutzt). `layout/workbench_bar_raw.xml` = äußerer `FrameLayout` (`@color/surface`, Padding 8/4) mit EINER Pille `raw_bar_one_pill` (`FlexRow`, `flexWrap=true`) und flachen 48-dp-Kindern: `raw_bar_toggle`, `raw_bar_language` (`wrap_content`, minWidth 56dp), `raw_bar_wrap` (48dp), `raw_bar_trash`, `raw_bar_copy`, `raw_bar_polish`, `bar_share_pick`, `bar_share_direct`. `layout/workbench_bar_polished.xml` = `FlexRow` (`flexWrap=false`), drei feste 48-dp-Quadrate + Share-Modul `workbench_bar_share.xml`. Gelöscht: `workbench_bar_raw_head.xml`, `workbench_bar_raw_actions.xml`, `WorkbenchBarPolicy.kt` + Test, `accent_pill.xml`, `pill_accent`/`pill_content` in beiden Paletten. `SharePair` nimmt die zwei Buttons direkt (kein Column-Code, kein `onButtonsChanged`).
- **Farben:** beide Leisten maskieren in `@color/surface` (Q1); Icons/Sprachfeld/Wrap-Label auf `?android:attr/textColorPrimary`; `ic_share_target_placeholder` untinted in `@color/text_primary_enabled`. `SurfacePaletteContrastTest` auf Theme-Text auf `surface`/`surface_card` + Verdrahtungs-Pins umgestellt.
- **Icons:** `ic_copy` (zwei überlappende abgerundete Outline-Rechtecke), `ic_share` (runde Drei-Knoten), `ic_delete_outline` (Outline-Papierkorb, 24dp/1.6, ohne eigenen Tint — alle geteilten Nutzungsstellen getönt: IME `recording_icon_tint`, Workbench-Leisten und `item_manage_language.xml:delete_button` `?android:attr/textColorPrimary`, Dropdown per Code `label.textColors`; `DeleteIconTintPolicyTest`), `ic_polish` (24dp, EIN aufrechter Stern; `rotation="180"` entfernt), Papierflieger in `ic_send` und `ic_share_target_placeholder`; `ic_workbench.xml` = Tabellen-Silhouette (`docs/design/ime-workbench-icon/table.svg` + `ic_workbench-variant-table.xml`, **seit #306 durch die Owner-gelieferte Werkzeug-Variante `variant-tools.svg` / `ic_workbench-variant-tools.xml` abgelöst**), README/CONVENTIONS nachgezogen.
- **`raw_bar_trash`:** Tap = Toast `workbench_delete_dictation_hint` (nichts gelöscht); Long-Press (konsumiert) löscht das ganze Diktat (`DictationStore.delete(id)` neu, `WorkbenchActions.Actions.deleteDictation = hasRaw && !polishing`, `WorkbenchActivity.deleteDictation()`: Compose-Slot nur in-memory, gespeichert `store.delete(id)` + `reload(Selection.Stored(id))` → Compose-Fallback; Take/Controller unberührt). Strings `workbench_delete_dictation` („Delete the whole dictation — touch and hold") und `…_hint`. Neue `WorkbenchTrashTest` (Tap/Long-Press/Compose/Enable/Polishing/Take/Wortlaut), `DictationStoreTest` +3, `WorkbenchActionsTest` erweitert.
- **Design/Doku:** `workbench.css.sketch` (Leisten `background: theme-background`, `.bar-icon/.bar-field` `theme-text`, kein Grün/Rand/Radius), `workbench.html.sketch` (Glyphen), `workbench.html` neu abgeleitet, `docs/design/ui/index.html`-Kachel/Legende, `docs/design/ui/ime.html` (Workbench-Knopf = Tisch-Silhouette, Flush = 🗑), `docs/design/ui/README.md`; `docs/help.html`, `FEATURES.md`, CONVENTIONS/ARCHITECTURE/decisions/pitfalls.
- **Verifikation:** Ziel-Tests `:app:testDebugUnitTest --rerun-tasks` (FlexRowPolicy/WorkbenchBar*/WorkbenchLayoutPolicyTest/WorkbenchWrapSpinnerTest/SurfacePaletteContrastTest/WorkbenchActions*/DictationStoreTest/WorkbenchActivityTest/WorkbenchStickyBarsTest/WorkbenchTrashTest) = 209 Tests / 0 Fehler; volle Suite `./gradlew test --rerun-tasks` = **1592 Tests / 0 Fehler** (app 1213/12 übersprungen, core 324, analyzer 55); `lintDebug` = „No issues found."; `assembleRelease` = BUILD SUCCESSFUL, keine `w:`-Warnungen; `python3 scripts/check-ui-mockup.py` = 0 Fehler (52 data-ids, 123 Layout-Ids), `check_ui_mockup_test.py` 6/6.
- **Status (2026-12-17):** auf Owner-Anweisung durch #296 abgedeckt, formaler Sub-Issue-Link zu #296 gelöst, Issue geschlossen (`superseded by #296`); Screenshots bleiben in #156.

## #291 — zwei Leisten, fetter Trennstrich, Icon-Prüfung (2026-12-16, umgesetzt — abgenommen, geschlossen)

- **Was:** die #288-Naht-Leiste `raw_bar_middle` ist gelöscht — `layout/workbench_bar_middle.xml`,
  `ui/PolishedActions`, `ui/RawBar(extraColumns = …)`. Zwischen den Feldern sitzt
  `workbench_field_divider` als `View`: 4 dp hoch, `match_parent`, 8 dp Margin oben/unten,
  `@color/recording_divider` (Owner Q1), in jedem Zustand sichtbar.
- **Kotlin:** `sharePairs` enthält zwei Paare; `liftOverField` über `rawTop.view` und
  `polishedBottom.view`; `applyStickyBars` — Raw-Bereich [Oberkante `raw_bar_top`, Oberkante
  Trennstrich], Polished-Bereich [Unterkante Trennstrich (= pageTopOf(divider) + divider.height),
  Unterkante `polished_bar_bottom`]; `pinBars` nimmt beide Leisten optional, `heldBars = 1`
  je Bereich; `StickyBars.topTranslation`/`bottomTranslation` verlangen `heldBars` jetzt
  explizit (Pflichtparameter, N5); `scrollRawToCaret` mit `bottomOccupied = 0` (keine
  Raw-Unterleiste; Polished-Leiste steigt höchstens bis zur Trennstrich-Unterkante);
  Sprache/Umbruch nur noch auf `rawTop`.
- **FieldToggle (Q5):** `belowField` gestrichen — `rotation(expanded)` ist die 2-Fall-Regel
  (−90°/0°), `RawBar.setExpanded(expanded)`.
- **Tests:** `StickyBarsTest` übergibt `heldBars` explizit und pinnt zusätzlich den
  `topTranslation(heldBars = 1)`-Fall (+ benannter Zwei-Leisten-Arithmetikfall, N10);
  `WorkbenchStickyBarsTest` auf zwei Leisten + Trennstrich umgeschrieben (inkl. „untere Leiste
  liegt nie auf dem Trennstrich"); `WorkbenchActivityTest`-Dubletten der Naht-Leiste gestrichen,
  Laufzeit-Tests Name/Icon/Tint auf `raw_bar_top` reduziert (B3), `every field carries both of
  its bars in every state` prüft auch die Trennstrich-Sichtbarkeit (N4);
  `WorkbenchLayoutPolicyTest` pinnt die Trennstrich-`View` als einzige Ausnahme (Q7) und die
  Aktions-Ids beider Leisten; `SurfacePaletteContrastTest` ohne Seam-Modul; `FieldToggleTest`
  zwei Fälle.
- **Design:** `workbench.html.sketch` + `workbench.css.sketch` aktualisiert (`divider`-Vokabular,
  sieben Raw-Ids als `id`, Teilen-Paar bleibt `class`), `workbench.html` neu abgeleitet,
  `index.html`-Kachel „2 Leisten + Strich", `docs/design/ui/README.md` (Vokabular `divider`,
  CSS↔Android-Zeile).
- **Verifikation:** `python3 scripts/check-ui-mockup.py` 0 Fehler; `./gradlew test
  --rerun-tasks` grün; `lintDebug` sauber; `assembleRelease` warnungsfrei.
- **Owner-Check (abgenommen 2026-12-16, A032F + 7T):** zwei Leisten + Trennstrich; Raw klappt per Chevron;
  Polished per Tipp; Kleben obere/untere Leiste nie über den Trennstrich; Caret sichtbar;
  kurze Seite; schmales Gerät; Nacht-Modus; alle Icons.
- **Säuberungskandidaten (non-blocking, Code-Review Runde 1 vom 2026-12-16 — kein Scope von #291):**
  `WorkbenchCaretPolicy.bottomEdgeOccupiedPx` hat seit `bottomOccupied = 0` keinen
  Produktiv-Aufrufer mehr (Funktion + 2 Tests streichen); veraltete Zwei-Kopien-/Spiegel-Kommentare
  in `WorkbenchActivity.kt:937/:1033`, `RawBar.kt:48/:64`, `WorkbenchWrapSpinnerTest.kt:30`,
  `WorkbenchActivityTest.kt:158–163`; veraltete Testnamen in `WorkbenchActivityTest.kt:1732/:1941/:1960`,
  `WorkbenchLayoutPolicyTest.kt:394`, `WorkbenchStickyBarsTest.kt:26–30/:136`; kein unterscheidender
  Test für `bottomOccupied = 0` (Fall „Caret-Zeile nach Snap an der Fensterkante" fehlt).

## #288 — drei Leisten, Naht geteilt, Polished klappt per Tipp (2026-12-13, umgesetzt — Gerätecheck offen)

> **Abgelöst durch #291 (2026-12-16): die Naht-Leiste ist entfernt; zwei Leisten plus fetter Trennstrich.**

- **Was:** die Seite zeigt DREI Leisten statt vier. Die Felder teilen sich die Leiste an der
  Naht (`raw_bar_middle`, `layout/workbench_bar_middle.xml`): Raw-Kopfzeile
  (Zugriff · Sprache · Umbruch) + Raw-Aktionen (✦ · Kopieren · Teilen-PAAR) **plus** die zwei
  Polished-Aktionen ✕/⇧ (`middle_bar_trash`/`middle_bar_promote`, `ui/PolishedActions`).
  Das Raw-Pill ist dafür in zwei Zeilen-Module zerlegt (`workbench_bar_raw_head.xml`,
  `workbench_bar_raw_actions.xml`), weil die Naht-Leiste beide wiederverwendet.
- **Interaktion (Owner Q1):** die Polished-Leiste trägt keinen Zugriffs-Knopf mehr;
  `ic_field_polished.xml` und `workbench_polished_toggle_desc` sind gelöscht (Q6). Das offene
  `workbench_polished` schaltet per Tipp um (`togglePolishedFromField`), die Vorschau bleibt
  der Weg hinein (#258). Raw klappt nur AUF (`workbench_raw` hat bewusst keinen Listener) und
  behält `raw_bar_toggle` in der oberen und in der Naht-Leiste.
- **Umbruch:** `ui/RawBar(extraColumns = …)` zählt ✕/⇧ in `fixedPx` (48·7 + 44 = 380) — auf
  400 dp bricht die Naht-Leiste um, während das Raw-Pill dort noch in eine Zeile passt
  (`WorkbenchBarArrangementTest` pinnt beide).
- **Kleben:** `pinBars` nimmt einen optionalen oberen Balken (`null` für Polished), und
  `StickyBars.heldBars` sagt der Arithmetik, wie viele Leisten ein Bereich hält (Raw 2,
  Polished 1) — der Ein-Leisten-Fall ist ein eigener Tabellentest.
- **Container weg (Q8 = M1, zweiter Commit):** `workbench_raw_section` und
  `workbench_polished_section` sind gelöscht; `workbench_content` trägt die flache
  Reihenfolge (bar · Vorschau · Feld · Naht-Leiste · Vorschau · Feld ·
  `workbench_bottom_spacer` · Leiste), der 8-dp-Abstand sitzt auf `raw_bar_top`, und die
  Bereiche werden aus `pageTopOf` hergeleitet. Die zwei Sektions-Listener sind EIN Listener
  auf `workbench_content`; die `InefficientWeight`/`NestedWeights`-Suppressionen fallen.
- **Mockup-Check (#289):** `scripts/check-ui-mockup.py` prüft die MENGE DER GALERIE
  (`<nav class="tiles">` in `docs/design/ui/index.html`) statt `Path.glob('*.html')`; Exit 2
  bei fehlender/leerer Galerie, eine Skizzen-Zeile für Dateien ohne Galerie-Eintrag (die
  Galerie selbst ausgenommen). Die zwei Owner-Skizzen bleiben versioniert und ungeprüft.
  Testfall: `scripts/check_ui_mockup_test.py`, im pre-push verdrahtet.
- **Kontrast (V8, Nebenbefund):** die zwei Workbench-Screens von `ContrastMatrix` hießen
  „collapsed empty" und „raw preview", klickten aber die Zugriffs-Knöpfe und maßen damit den
  OFFENEN Zustand. Sie bauen jetzt den Zustand, den ihr Name nennt; die Report-Zeilen ändern
  sich entsprechend (app-Theme weiter bei null Verletzungen).
- **Verifikation:** `python3 scripts/check-ui-mockup.py` → 0 Fehler + zwei Skizzen;
  `./gradlew test lintDebug --rerun-tasks` grün (Zahlen im Abschlussbericht); `assembleRelease`
  grün.
- **Owner-Check (offen, Liste im Issue):** eine Leiste an der Naht; Polished per Tipp zu;
  Raw per Chevron zu; Kleben oben/mitte/unten; kurze Seite; schmales Gerät.

## #279 — der Deckel der unteren Vorschau ist der freie Platz bis zur Pille (2026-12-12, GESCHLOSSEN — Owner-Verdikt am Gerät durch)

> **Abgelöst durch #302 Q5 (2026-12-19): gemeinsame Sieben-Zeilen-Untergrenze, gleichmäßiges Wachstum beider zugeklappter Vorschauen bis zur natürlichen Texthöhe, Rest bis Fensterunterkante; keine Pille als Bezug.**

- **Was:** zugeklappt hatte jede Vorschau denselben festen Sieben-Zeilen-Deckel (#270).
  Bei zwei langen Texten war das untere Feld damit entweder hinter der unteren Pille
  abgeschnitten oder ließ einen toten Streifen bis zur Pille stehen. Neu: der Deckel der
  **unteren (Polished-)Vorschau** ist im Zustand „beide zugeklappt" der freie Platz zwischen
  ihrem Oberrand und der Unterkante der unteren Pille, Boden **zwei Zeilen**
  (`WorkbenchPreviewPolicy.bottomPreviewCapPx`). Die obere (Raw-)Vorschau bleibt bei sieben
  Zeilen und kennt das Fenster weiterhin nicht.
- **Arithmetik:** `availableHeightPx(window, previewTop, bottomBarHeight, contentPaddingBottom)`
  = Fenster − Oberrand − Pillenhöhe − Content-Rand (jeder Wert ≥ 0); `bottomPreviewCapPx`
  = `max(verfügbar, minPreviewPx)`. `previewTop` ist die PAGE-Koordinate
  (`pageTopOf(polishedPreviewScroll)`), NIE der section-relative `top`; die eigene Höhe ist
  kein Eingang, also Fixpunkt. Nie 0 (`MaxHeightScrollView` liest 0 als UNGEDECKELT).
- **Anwendung:** `WorkbenchActivity.applyPreviewHeights` gatet auf
  `!rawExpanded && !polishedExpanded` plus `scrollRoot.height > 0`/`polishedBottom.view.height > 0`,
  schreibt nur bei Änderung (`setPreviewCap`) und stößt das eine nötige `requestLayout` an; die
  Sektions-Layout-Listener rufen `applyPreviewHeights` jetzt mit, sonst bliebe der Deckel nach
  Collapse/Expand stehen. `content` (`workbench_content`) liefert den 16-dp-Rand.
- **Tests:** `WorkbenchPreviewPolicyTest` (fünf reine Formel-Pins: wachsen, schrumpfen, Boden,
  nie 0), `WorkbenchRawContractTest` umgeschrieben/erweitert (Seite passt, Unterkante der Pille
  = `window − paddingBottom` bei `translationY == 0`, Boden im
  `w892dp-h420dp`-Fenster, Gate bei offenem Raw, zweiter Pass = gleicher Deckel, Raw-Cap
  fensterunabhängig). Sticky-/Layout-Tests unverändert grün.
- **Verifikation:** gezielte vier Klassen 45/0, volle app-Suite **1134 Tests / 0 Fehler**,
  `lintDebug` „No issues found", `assembleRelease` warnungsfrei. Commit `de084b6`.
- **Offen:** Geräteabnahme (zwei lange Diktate, beide zugeklappt; Auf-/Zuklappen;
  kurze Texte; Drehen) — `owner-verdict`.

## #271 — Kurzfassung als Polish-Artefakt, `EXTRA_SUBJECT` beim Teilen, dritter Prompt (2026-12-12, abgeschlossen — Owner-Verdikt: „das klappt alles")

> **Amendiert durch #302 Q6 (2026-12-19): Summary bleibt bei Sprachwechsel sichtbar/gesendet; Wiederverwendung nur bei gleicher Sprache + unverändertem Raw bleibt; Promote und Long-Press-Clear behalten sie.**

- **Was:** ein ✦-Lauf besteht aus zwei Requests NACHEINANDER — `polish()` und
  danach `summarize(<Polish-Ergebnis>)` über den neuen Seam `summaryRunner`.
  Beide landen in EINEM `store.applyPolish(id, polished, summary, polishLanguage)`
  (ein `updatedAtMs`-Bump). Eine gespeicherte KF derselben Sprache wird
  wiederverwendet („1× pro Sprache"), ein Sprachwechsel im Spinner macht sie
  ungültig (Repaint in `chooseLanguage`). Polish-Fehler ⇒ kein KF-Request, kein
  Schreibvorgang (die alte KF bleibt gültig, Plan-N1); KF-Fehler ⇒ Polished
  gespeichert, KF `null`, kein Toast.
- **Modell:** `Dictation.summary`/`summaryLanguage` (beide `String?`); Legacy-Dateien
  parsen mit `null`. `updateRaw`/`updatePolished`/`clearPolished` löschen beides,
  `replaceRawWithPolished` (Promote) behält es.
- **Anzeige:** `WorkbenchStamp.overview(summary, parts)` (rein) →
  `KF (21:48 · 570 words)`; ohne KF byte-gleich zu #262. Sichtbar nur auf
  `Stored`-Seiten mit `summaryLanguage == polishLanguage`.
- **Teilen:** `ShareTarget.send(text, subject)` als der EINE Intent-Bauer
  (Chooser + Direkt teilen ihn jetzt); `EXTRA_SUBJECT` nur bei nicht-leerer KF;
  alle vier Aufrufstellen über `summaryOfShownPage()`, Leftover/Clipboard ohne.
- **Prompt:** `assets/prompts.json` → `summary`; `PromptStore.KEY_SUMMARY`,
  `SettingsDraft.summaryPrompt`, `SettingsValidation.apply`, drittes Feld +
  eigener Reset in `PromptsActivity`/`activity_prompts.xml`, `strings.summary_prompt`.
  Leerer Prompt = aus (kein Request). `ConfigTransfer` braucht keine Änderung.
- **Verifikation:** gezielte Klassen grün, volle Suite **1470 Tests / 0 Fehler**
  (app 1091 + core 324 + analyzer 55), `lintDebug` grün, `assembleRelease`
  warnungsfrei (0 Zeilen `^w:`/`^e:`). Owner-Check: Summary-Feld + Reset, ✦ ⇒
  Zeile mit KF, Teilen an die GitHub-App ⇒ Titel = KF, Sprachwechsel + ✦ ⇒ neue KF,
  nie poliertes Diktat ⇒ kein Titel.

## #270 — die Feedback-Runde: eine grüne Pille für alle vier Leisten, Teilen-Dummy, ✦ auf 180° (2026-12-10, abgeschlossen — Owner-Verdikt vollständig)

- **Was:** die ersten sechs Befunde der Owner-Abnahme in einem Commit (`64cec85`, 23 Dateien,
  Suite erzwungen grün, Lint 0): (1) ✦ auf `rotation="180"` (dicker Stern rechts, zwei kleine
  übereinander links; der #261-Pin auf 180° umgeschrieben). (2) `ic_share_target_placeholder`
  (abgerundetes App-Quadrat in `pill_content` = abgedunkelt) als Start-Zustand des
  `bar_share_direct` — `SharePair.showTarget(null)` malt den Dummy statt zu verstecken, das
  Paar spannt IMMER zwei Spalten (`visibleButtonCount()=2`, Gewicht 2, Raw-Planung fünf
  Fixspalten; „one column per VISIBLE button" #265 abgelöst). (3) `pill_accent` =
  `#1B5E20` @ 30 % Alpha als DIE eine Pillen-Fläche für alle 4 Leisten (`neutral_pill`
  GELÖSCHT, `accent_red`/`accent_on_red` gelöscht), Inhalt `pill_content` (hell `#404040`,
  nacht `#C0C0C0`) explizit gepinnt auf Sprache, Spinner-Label und ALLE Bar-Tints
  (`?android:attr/textColorSecondary` ist aus den Bars raus). (4) Spinner-Label pinnt
  `sans-serif`/normal. (5) `WorkbenchIconButton` 1,5× → 1,2×. (6) `workbench_raw` pinnt
  `sans-serif`/normal, Größe unberührt.
- **Kontrast (neu gerechnet, auf dem KOMPOSIT über `surface`):** Pille hell `#B1C2A8`, nacht
  `#23341E`; `pill_content` 5,50:1 / 7,30:1; `logo_chip` auf der Pille 1,67:1 / 1,67:1 — der
  alte Sand-Chip `#D8C9B2` lag auf dem Grün bei 1,16:1 (unter Floor), deshalb hell neu
  `#F6F1E6`. `SurfacePaletteContrastTest` rechnet mit `Contrast.compositeOver`, pinnt die
  Pillen-Transparenz als Design (Alpha < 0xFF, ≥ 10) und trägt die Ein-Pillen-Wiring-Prüfung
  (beide Bar-Module referenzieren `accent_pill`).
- **Tests gezogen:** `WorkbenchLayoutPolicyTest` (Spark-180°-Pin, Dummy-Slot-Pin statt
  GONE-Pin, „the polished bar wears the ONE accent pill", Spinner-Label-Pins, Skala 1,2),
  `WorkbenchShareTest` (Dummy sichtbar + ResId in allen vier Kopien, Logo-Tausch, Fallback),
  `WorkbenchWrapSpinnerTest` + `WorkbenchBarArrangementTest` (Fünf-Spalten-Arithmetik,
  Gewicht immer 2), `WorkbenchActivityTest` (KDoc).
- **Doku:** `docs/help.html` (Grün-Sätze, Teilen-Dummy-Absatz), `decisions/workbench.md`
  (Eintrag 2026-12-10 + Regeln 3/4/12/13 inline revidiert), `pitfalls/workbench.md`
  (Grund-Änderungs-Fallstrick), `ARCHITECTURE.md` (Pillen-/Share-Sätze), FEATURES-Satz folgt
  beim Issue-Schluss.
- **Verdikt (im Abschluss unten):** am Gerät GUT — besonders die Geschmackswerte Dummy-Design (2) und
  Icon-Größe (5). Installiert auf OnePlus `f6de166c` + A03 `R7SRB06XF5K` (in-place); Pixel
  beim nächsten USB-Besuch. Owner-Checkliste: Issue-Kommentar 7579869451.
- **Nachtrag — Abnahme-Befunde 7+8 (gleicher Tag, opo-Screenshot des Owners):** die
  30-%-Alpha-Pille machte die klebenden Leisten durchscheinend (Feldtext schien durch) →
  `pill_accent` ist jetzt der VORKOMPOSIT opak (hell `#B1C2A8` / nacht `#23341E`,
  Kontrast unverändert 5,50/7,30 — der Test pinnt Opazität statt Transparenz). Und der
  sichtbare Scrollbereich sollte das BAND zwischen den Leisten werden: `StickyBars.topBand`/
  `bottomBand` (pure, +4 Tests in `StickyBarsTest`) leiteten es aus derselben Geometrie wie
  die Translations her, `applyStickyBars` nahm max/min über beide Sektionen,
  `StableScrollView.setContentBand` clippte jeden Draw. Scroll-REICHWEITE unangetastet (an
  den Enden offenes Band — das Textende blieb erreichbar, kein Feedback-Loop); die
  Stickyness selbst unberührt (Owner: „perfekt"). **[RETIRED — siehe den Befund-12-Nachtrag
  unten: das Band-Clipping ist am Abend desselben Tags komplett stillgelegt.]**
- **Nachtrag — Befund 10 (Teilen-Chip, gleicher Tag):** der Chip-Disc unter dem Direkt-Knopf
  war als Spaltenknopf ein OVAL (der Disc füllt die Spaltenbreite) → der Disc fliegt komplett
  raus: `bar_share_direct` ohne background, Style-Ripple + 8dp Padding, `app_icon_chip`/
  `logo_chip` in beiden Paletten GELÖSCHT; Pins umgedreht (kein background-Attribut, Datei
  weg), ThemeColors-KDoc, ARCHITECTURE, CONVENTIONS (Chip-Ausnahme zurückgenommen), help.html
  (nennt den Disc nie — nichts zu ändern), decisions/workbench.md (#264-Nachtrag). Dummy UND
  echtes Logo sitzen direkt auf dem Pillen-Grün.
- **Nachtrag — Befund 9 (Black Screen auf ◀, gleicher Tag, live mit dem Owner am opo
  diagnostiziert):** der Band-Clip wurde im FALSCHEN Koordinatenraum gezeichnet — der Canvas,
  den `StableScrollView.draw()` empfängt, ist vom Elternteil bereits um −scrollY verschoben
  (CONTENT-Koordinaten); der Clip in diesem View-Space funktionierte nur bei scrollY = 0 und
  clippte bei tiefem Scroll den GESAMTEN Viewport weg (Owner-Screenshot + `WorkbenchBand`-Log:
  scrollY 5891, Band 270..1146 sauber — die Überlappung Viewport∩Clip im falschen Space: 0,
  schwarz inklusive der gepinnten Leisten; die transiente Erholung beim Hochscrollen war der
  Hinweis). Fix: `canvas.withClip(0, bandTop + scrollY, …, bandBottom + scrollY)`, die
  temporären `WorkbenchBand`-Logs gestrichen, neuer Pin „the band clip is drawn in content
  coordinates - the scroll shifts it" (Recording-Canvas-Subklasse). Commit `854ac0e`.
  **[RETIRED — der Pin ging mit dem Band (Befund 12); die Lektion steht verallgemeinert in
  `pitfalls/workbench.md`.]**
- **Nachtrag — Befund 12 (das Band-Clipping fliegt, Abend desselben Tages, Owner-Entscheid
  B):** der Owner testete den Befund-9-Fix am opo (Screenshot 21:49, tief gescrolltes offenes
  Feld): der Text rendert, aber ALLE VIER Klebeleisten fehlen. Diagnose: das Band IST der
  Platz zwischen den Leisten — die Leisten sind seine Ränder und Kinder des geclippten
  ScrollView, der Clip malte sie fort, sobald das Band geschlossen war (tiefer Scroll); bei
  `scrollY = 0` war das Band offen, deshalb zeigte sich das im flachen Test nie. Entscheidung
  (Option B): das Band-Clipping KOMPLETT raus — `setContentBand` + draw-Clip,
  `topBand`/`bottomBand` samt Band-Tests gelöscht (der „the band clip is drawn in content
  coordinates"-Pin eingeschlossen, Bitmap/Canvas/RectF-Imports mit), Pinning
  (`topTranslation`/`bottomTranslation`, `elevation = 1f`) unangetastet. Die Maske ist NUR
  der 100 % opake Vorkomposit (`pill_accent`, hell `#B1C2A8`, nacht `#23341E`) — Befund 8
  („genau den Platz zw. den Leisten") ist dadurch erfüllt, dass die Pillen genau dort malen,
  nicht durch einen Clip. Befund-11-Vorschau-Vertrag und Caret-Snap unberührt;
  `docs/FEATURES.md` folgt beim Issue-Schluss.
- **Nachtrag — Befund 11 (Vorschau-Vertrag, gleicher Tag):** der Owner-Vertrag: BEIDE
  zugeklappten Vorschauen EINE Regel — 7 umbrochene Layout-Zeilen (`WorkbenchPreviewPolicy.PREVIEW_MAX_LINES`,
  `capPx` = 7 × Zeilenhöhe + vertikales Padding), innen scrollbar, der bleibende Daumen
  (`fadeScrollbars="false"`) als Aufforderung, die Scroll-Position lebt EINEN Seitenbesuch
  (Seitenwechsel via `render()`-Besuchs-Schlüssel vergisst, Churn/Zuklappen hält). Polished
  bekommt seinen eigenen Scroller (`workbench_polished_preview_scroll`, das #232-Muster),
  `maxLines/ellipsize` gelöscht; `WorkbenchRawHeights` (½/Fenster-Arithmetik) und
  `WorkbenchRawHeightsTest` GELÖSCHT, `WorkbenchPreviewPolicyTest` + Pins in
  `WorkbenchRawContractTest` (Cap-Formel, Ein-Regel-gegen-anderes-Feld, IME-Unempfindlichkeit,
  Position halten/vergessen). Der #260-Drei-Zeilen-Entscheid ist begraben (decisions inline
  Regel 7 + HISTORY), help.html-Satz, CONVENTIONS, ARCHITECTURE nachgezogen. Verdikt am Gerät:
  GUT (Abschluss-Nachtrag unten).
- **Abschluss (2026-12-10, spät):** das finale Owner-Verdikt — **„für mich ist das
  sandwich-epic erledigt"**; zu den drei offenen Punkten: „2 vergessen wir 3 auch und 1:
  da passt auch alles" — die Checklistenpunkte (Befund 9 ◀/Black Screen, Befund 11
  Vorschau-Vertrag) sind am Gerät GUT; die Watch-Items **Phantom-Leerzeichen** und
  **A03-Streifen-Diktat** sind FALLSCHLOSSEN ohne Charakterisierung. 14/14 Befunde gut;
  die Root-Cause-Kette zum Befund-14-Logo lebt in `pitfalls/workbench.md`
  (Manifest-Fix `dd6d183`). FEATURES-Sätze drin (`docs/FEATURES.md`); Schlusskommentar
  in #270 = Issue-Kommentar 7603118749. **Der Issue-Schluss ist der Klick des Owners.**

## #268 — der Abschluss: Doku, Wissens-Check und Gesamtprüfung; die Sandwich-Welle ist fertig (2026-12-10, implementiert)

- **Doku (der eigentliche Auftrag):** `docs/help.html` Workbench-Abschnitt als GANZES neu
  geschrieben (Sandwich, Zugriffs-Knopf, Vorschau und Tipp, klebende Leisten, Teilen-Paar,
  Stempel mit Wortzahl, Spinner, Umbruch) — die falsche Accent-Leisten-Sentenz aus der
  #226-Zeit ist gestrichen, der Rest der Hilfe unberührt. `docs/FEATURES.md`: die neun
  Einzeleinträge der Welle (#250, #256, #257, #259, #264, #265, #267, #242 und die
  Workbench-Sätze aus #244) sind zu EINEM Stand-Absatz zusammengefasst (Datum + Epik #249);
  ältere Einträge unverändert. `docs/ai/CONVENTIONS.md`: die „zwei Polier-Knöpfe"-Regel
  (nannte die alten IDs) ist auf den EINEN ✦ der Raw-Leiste umgeschrieben, die
  Hintergrund-Regel trägt jetzt die Pille als die eine Zeilenfläche mit dem App-Chip als
  benannter Ausnahme, der `collapsedCapPx`-Satz war schon mit #266 erledigt (nur der
  Polished-Vorschau-Satz auf drei Zeilen nachgezogen). `ThemeColors.kt`-KDoc: `surface_card`
  ist der Pillen-Ton, nicht mehr die gelöschte Sektionskarte.
- **Wissen:** `decisions/workbench.md` hat den Eintrag „2026-12-09: Sandwich" mit allen 14
  Owner-Regeln und den drei abgelösten Entscheidungen (#239-Vertrag, #244-Leisten-Regel +
  Deckel, #240 „die Seite bewegt sich nicht"); `DECISIONS.md` listet die Welle in den
  „newest decisions" und markiert #239/#240 als abgelöst; `HANDOFF.md`/`STATE.md` stehen auf
  dem geschlossenen Stand (Welle fertig, Owner-Abnahme ist der nächste Schritt);
  `docs/ai/index.md`, `decisions/index.md`, `pitfalls/index.md` und `state/index.md` tragen
  neu gerechnete Zähler.
- **ConfigTransfer (task 10):** `last_share_target` UND `last_share_component` stehen seit
  #263 in `ConfigTransfer.EXCLUDED_KEYS`; `ConfigTransferTest` pinnt es
  („doesNotContain(\"last_share_target\")"). Nichts zu tun.
- **Verifikation (erzwungen):** `./gradlew clean test lintDebug --rerun-tasks` →
  BUILD SUCCESSFUL, 52 Tasks EXECUTED (kein `UP-TO-DATE`); **1394 Tests, 0 Failures**
  (`:app` 1023 davon 12 opt-in-Skips, `:core` 316, `:analyzer` 55), `lintDebug` „No issues
  found.". Die drei Kontrast-Gates (`ThemeContrastAuditTest`, `ThemeContrastAuditNightTest`,
  `SurfacePaletteContrastTest`) sind im Lauf grün; der OEM-Fall-Through-Report zeigt
  unverändert nur die vorbestehenden, ungegateten Zeilen („Forget" 1.88/2.59, „None Yet" (abgelöst durch #333)
  4.48 ×2 im hellen OEM-Lauf).
- **Geräte:** Release auf `R7SRB06XF5K` (SM-A032F) und `68251JEA307489` (Pixel 10a)
  installiert; `f6de166c` (OnePlus 7T) war beim Lauf nicht an USB.
- **Review-Runde (2026-12-10, nach der Code-Schau von `f9ae6fa`):** `WrapWidthPresets.fieldText`
  nutzt `String.format(Locale.ROOT, "%d", …)` statt `toString()` (CONVENTIONS-Regel; ein
  Locale-Test pinnt es — ohne ROOT rendert `ar-EG-u-nu-arab` arabische Ziffern), das offene
  Raw-Feld trägt `android:background="@null"` (ein `EditText` erbt sonst den Plattform-
  `editTextBackground` = Unterstrich/Kasten, gemessen als `InsetDrawable` auf dem
  inflateten View — genau der Kasten, den Regel 8 verbietet), die „rule 11"-Zitate des
  Spinners sind „rule 3" (Regel 11 ist der Stempel), die Bar-Inhalts- und Share-Kommentare im
  Layout sind aktuell (#259/#264), und help/FEATURES beschreiben die Verteilung wie #265 sie
  baut (neutrale Leiste = gleiche Spalten, rote Pille = 48-dp-Quadrate mit der Sprachwahl als
  Dehnungsfeld). Offen als Geräte-Punkt notiert: ein Cursor-Sprung ohne Bounds-Änderung
  scrollt nicht (Regel 9), und `wordCountLabel` liest den sichtbaren Raw-Text ohne
  `commitEdits()` (reine Anzeige, pro Tastendruck).
- **Zeilenbilanz (Bericht, kein Tor):** die acht Dateien der Epik-Tabelle stehen heute bei
  3334 Zeilen (damals 3376); die Welle hat `activity_workbench.xml` um 176 Zeilen entlastet
  und in fünf Layout-Module zerlegt (357 Zeilen), `WorkbenchActivity.kt` wuchs um 149, neu
  sind zehn `ui/`-Module (1100 Zeilen). Die ganze Sandwich-Fläche (Activity + alle Layouts +
  alle Module) misst 4791 Zeilen; Tests: 17 Klassen/6243 Zeilen (damals 9 Klassen/3876), die
  Testzahl der Workbench-Klassen stieg von 133 auf 229.

## #242 — der Wrap-Spinner lebt in der Pille; die vier Breiten stehen an EINEM Ort (2026-12-10, implementiert)

- **Produktion:** neu `ui/WrapWidthPresets.kt` (rein, ohne Context: `widths = [80, 120, 200, 0]`,
  `OFF = 0`, `label()` → „80"/„120"/„200"/„off", `fieldText()` → Ziffern (0 = aus),
  `normalised()`/`entries()` — ein gespeicherter 90 steht als EIGENER Eintrag, die Anzeige lügt
  nicht) und `res/layout/workbench_wrap_spinner_item.xml` (geschlossene Ansicht: zentriert, 13 sp,
  `@color/accent_on_red`, kein eigener Hintergrund). `workbench_bar_raw.xml`: ein `Spinner`
  `raw_bar_wrap` in Zeile 1 hinter der Sprachwahl — 44 dp × 48 dp, `background=@null` (kein
  Plattform-Pfeil, die rote Pille scheint durch, der Kontrast-Audit misst `accent_on_red` auf
  `accent_red`), `spinnerMode=dropdown`, Dropdown-Zeilen = Plattform-`simple_spinner_dropdown_item`.
  `ui/RawBar` besitzt Anzeige und Auswahl: `showWrapWidth(stored)` baut den Adapter aus
  `entries(stored)`, der Item-Selected-Listener schreibt NUR eine echte Änderung (er vergleicht den
  angezeigten Wert plus `position == selectedItemPosition`, nie ein Render-Flag — die
  Adapter-Wechsel-Benachrichtigung läuft nach, siehe `pitfalls/testing.md`). `fixedWidthPx()` zählt
  die Spinner-Breite aus DEM Layout (`layoutParams.width`), nicht als Konstante; damit zählt die
  #265-Umbruch-Regel sie mit. `WorkbenchActivity`: `seedWrapSpinner()` in `onResume` (task 4),
  `chooseWrapWidth()` schreibt `SettingsStore.wrapWidth` und rendert beide Kopien. `OutputControlActivity`:
  die vier Preset-Knöpfe lesen `WrapWidthPresets.widths`/`fieldText()` — Verhalten unverändert
  (Feldtext, Draft, „0" für off).
- **Entwurfs-Regel (task 3):** hält `SettingsDraft.wrapWidth` einen offenen Entwurf, schreibt die
  Pille NICHT (Toast `workbench_wrap_draft_pending`, Spinner springt auf den gespeicherten Wert
  zurück) — Begründung im `decisions/workbench.md`-Eintrag vom 2026-12-10 (#242).
- **Tests:** `WrapWidthPresetsTest` 6 (Reihenfolge, Labels inkl. 90 und ≤ 0, `fieldText`, `entries`
  für Preset/Nicht-Preset/≤ 0), `WorkbenchWrapSpinnerTest` 10 (Robolectric: 80 / off / 120 / 90 in
  BEIDEN Kopien, eine Auswahl schreibt den Store und spiegelt, gleicher Wert schreibt nichts, eine
  Settings-Änderung erscheint nach `pause()`/`resume()`, ein offener Entwurf blockt, `w270dp` bricht
  NUR wegen des Spinners um (Innenbreite 200–244 px gepinnt), `w412dp` bleibt einzeilig),
  `WorkbenchLayoutPolicyTest` 23 (Zeile-1-Pin um `raw_bar_wrap` erweitert, neuer Struktur-Pin
  44 dp/48 dp/`@null`/dropdown + Item-Layout mit `accent_on_red`/zentriert/`singleLine`).
- **Verifikation:** `./gradlew test lintDebug --rerun-tasks` grün (app 1023 Tests, 0 Failures, 12
  opt-in Render-Skips; core 316; analyzer 55; Lint „No issues found", Report nach der letzten
  Quelländerung), die drei Kontrast-Audits bei null Verletzungen.
- **Nicht am Gerät geprüft (bewusst):** die Owner-Checkliste (Spinner „ohne" → Settings „0 (off)";
  Settings 120 → Spinner „120"; OnePlus bleibt mit „English" einzeilig). Die Zeilenmessung steht im
  Issue-Kommentar zu #242.

## #267 — das offene Raw-Feld ist ungedeckelt; die Seite scrollt und hält den Cursor zwischen den Leisten (2026-12-10, implementiert)

- **Produktion:** `activity_workbench.xml` — `workbench_raw_scroll` gelöscht, `workbench_raw`
  liegt direkt in `workbench_raw_section` (`wrap_content`, `minLines=2`, kein
  `android:scrollbars`, `paddingStart/End` 8 dp am Feld selbst). `ui/WorkbenchRawHeights.kt` —
  `expandedCapPx`/`expandedCapFloorPx`/`minExpandedCapFraction` und der
  `ImeTranscriptHeightPolicy`-Import weg; das Objekt trägt nur noch den Vorschau-Deckel und
  schließt in `fixedRowsPx` das offene Feld aus. Neu `ui/WorkbenchCaretPolicy.kt` (rein):
  `targetScrollY(caretTop, caretBottom, scrollY, windowHeight, topOccupied, bottomOccupied)`
  (null im freien Band, sonst nächste Position, nie negativ), `topEdgeOccupiedPx`,
  `bottomEdgeOccupiedPx`. `WorkbenchActivity`: `scrollRawToCaret` rechnet die Cursor-Zeile über
  `pageTopOf` in Seiten-Koordinaten und macht EIN `scrollRoot.scrollTo`; die Belegung kommt aus
  `translationY` der gerade klebenden Raw-Leisten; das #244-Gate
  (`caretFollowLength`/`caretFollowEnd`) bleibt; `applyRawSection` schaltet jetzt
  `rawField.isVisible` statt des Scrollers.
- **Tests:** `WorkbenchCaretPolicyTest` neu (13: Band-Innen/Außen/Kante, mitwanderndes Band,
  leere Leisten, nie negativ, zu hohe Zeile, kein Fenster, Rand-Belegung). `WorkbenchRawHeightsTest`
  5 → 2 (nur Vorschau-Deckel + sichtbare Höhe). `WorkbenchRawContractTest` umgeschrieben:
  „an expanded raw area is uncapped — it is as tall as its text" (Eltern = Abschnitt, Höhe =
  Textblock + Paddings, Seite länger als das Fenster), der Synthetik-Zeilen-Test pinnt jetzt den
  VOLLEN Vorschau-Deckel (before − 100 px, unabhängige Arithmetik, +100 px zurück), der
  IME-Test den Vorschau-Deckel am geschrumpften Fenster, neu „during a dictation the page keeps
  the caret between the bars" + „a caret that already lies between the bars leaves the page
  still"; der Request-Test heißt „only the caret policy scrolls it" und misst, dass der Request
  die Position NICHT bewegt. `WorkbenchActivityTest`-Caret-Test auf die Seite portiert,
  `visible(workbench_raw_scroll)` → `visible(workbench_raw)`. `WorkbenchLayoutPolicyTest`:
  Abschnitts-Kinder, Reihenfolge, Inhaltsflächen (#257: das Feld IST jetzt Fläche), genau EIN
  innerer Scroller (Vorschau). `WorkbenchStickyBarsTest`: kurzer Raw-Text, damit der
  Abschnitt wie zuvor im Fenster endet.
- **Gerät:** Installation auf den angeschlossenen Geräten, Owner-Check auf OnePlus und A03
  (30 Zeilen diktieren → Cursor über der unteren Pille, Seite scrollt mit, Pillen stehen).
- **Doku:** `docs/help.html` + `docs/FEATURES.md` (#244-Satz ersetzt), `docs/ai/CONVENTIONS.md`
  (Feld-Bullet neu), `docs/ai/decisions/workbench.md` (neuer Eintrag; #239/#240 und #244 als
  abgelöst markiert), `docs/ai/ARCHITECTURE.md` (Raw-Zeile).

## #266 — die Leisten kleben im eigenen Feld; die untere Polished-Leiste lebt im Abschnitt (2026-12-10, implementiert)

- **Produktion:** neu `ui/StickyBars.kt` (rein: `topTranslation(scrollY, sectionTop,
  sectionHeight, barHeight)`, `bottomTranslation(scrollY, windowHeight, sectionTop,
  sectionHeight, barHeight)`, ein Abschnitt ≤ zwei Leisten bewegt nichts).
  `activity_workbench.xml`: `workbench_raw_section` (Raw-Leiste · Vorschau · Feld · Raw-Leiste,
  8 dp Abstand OBEN am Abschnitt) und `workbench_polished_section` (`weight=1`, Polished-Leiste ·
  Vorschau/Platzhalter · Feld · `0dp`-Abstandhalter `workbench_polished_spacer` · untere Leiste
  als LETZTES Kind, ohne eigene Ränder); die Wurzel trägt nur noch `workbench_scroll`.
  `WorkbenchActivity.applyStickyBars`/`pinBars` setzen die vier `translationY` aus dem ECHTEN
  Layout (Scroll-Listener + Layout-Listener an Scroll und beiden Abschnitten), `liftOverField`
  hebt jede Leiste 1 px in Z (`outlineProvider = null`, kein Schatten). `RawBar.view` neu
  (wie `PolishedBar.view`) als struktureller Griff.
- **Entschlackt (#266 entfernt die #244-Kopplung):** `WorkbenchInsets.contentBottomPx` und
  `WorkbenchActivity.stickyBarPx()` gelöscht, `WorkbenchRawHeights.visibleHeightPx` nimmt nur
  noch die GEMESSENE ScrollView-Höhe, `fixedRowsPx`-Aufrufe summieren über die
  Abschnitts-Schachtelung (Abschnitte ganz übersprungen, ihre Leisten je Abschnitt, plus
  `marginsPx` der Abschnitte); die gecachten Insets (`lastSystemBars/lastCutout/lastIme`) sind
  weg.
- **Tests:** `StickyBarsTest` 8 (Tabelle: oben/unten je davor · darin · dahinter, kurzer
  Abschnitt, ungemessene Leiste), `WorkbenchStickyBarsTest` 4 (Robolectric: kleben beide
  Leisten im hohen Polished-Feld, wegdrehen hinter dem Raw-Feld, kurze Seite → untere Leiste am
  Seitenrand bei `translationY = 0`), `WorkbenchLayoutPolicyTest` 21 → 22 (Wurzel ein Kind,
  Abschnitts-Kinder, Abstandhalter, keine Ränder am Include), `WorkbenchActivityTest`-Sibling-Test
  umgedreht (letztes Kind des Abschnitts), `WorkbenchRawContractTest` auf die gemessene
  Scroll-Höhe umgestellt (inkl. IME-Test mit erzwungenem Layout-Durchlauf),
  `WorkbenchInsetsTest` 5 → 4, `WorkbenchRawHeightsTest` 2 (neue Basis).
- **Verifikation:** `./gradlew test lintDebug --rerun-tasks --no-build-cache` grün (app 995,
  core 316, analyzer 55; 0 Failures, 7 opt-in Render-Skips; Lint „No issues found"), die
  Kontrast-Audits (`ThemeContrastAuditTest`/`…NightTest`/`ContrastTest`/`SurfacePaletteContrastTest`)
  bei null Verletzungen. Lint-Unterdrückungen im Layout: `InefficientWeight` am
  Polished-Abschnitt (0dp würde den Abschnitt auf langer Seite kollabieren) und
  `NestedWeights` am Abstandhalter (der Entwurf), beide mit Begründung im XML.
- **Nicht am Gerät geprüft (bewusst):** die Owner-Checkliste (langes Feld → beide Leisten an
  den Rändern, am Feld vorbei → sie wandern weg, kurze Seite → unten) — sie steht im
  Issue-Kommentar zu #266.

## #265 — die Pille bricht um, verteilt gleichmäßig und zeichnet ihre Trennstriche selbst (2026-12-10, implementiert)

- **Produktion:** neu `ui/WorkbenchBarPolicy.kt` (rein: `twoRows(availablePx, fixedPx,
  languageMinPx)`, `LANGUAGE_FLOOR_DP = 56`, `languageFloorPx`, `languageWidthPx`) und
  `ui/DividedRow.kt` (LinearLayout-Unterklasse, zeichnet in `dispatchDraw` einen 1-dp-Strich
  über 20 dp Höhe zwischen SICHTBAREN Nachbarn, Farbe `@color/recording_divider`; nur bei
  `orientation == HORIZONTAL`; `onMeasuredWidth`-Hook für die Anordnung). `workbench_bar_raw.xml`
  ist jetzt Pille → `raw_bar_head` (Zugriff + Sprache) + `raw_bar_actions` (✦, Copy, Teilen-Paar),
  Wurzel-Orientierung = Umbruch, Zweizeiler ist der XML-Default; `workbench_bar_polished.xml`
  verteilt fünf Spalten (`0dp` + Gewicht, Zugriffsknopf erste Spalte);
  `workbench_bar_share.xml`-Wurzel ist ein `DividedRow` (Strich zwischen Glyph und Logo,
  Wireframe A).
- **Regeln:** `ui/RawBar.applyArrangement` entscheidet bei jedem Measure (über den
  `DividedRow.onMeasuredWidth`-Hook — der ERSTE Layoutdurchlauf ist schon richtig), bei jeder
  Layout-Änderung und bei jedem Sprachtext-Wechsel; `fixedPx` = 48 dp × (3 + sichtbare
  Teilen-Knöpfe), `languageMinPx` = max(56 dp, `paint.measureText(Name) + Feld-Polster`).
  Einzeilig: Kopfzeile nimmt den Rest (`weight 1`), Aktionszeile huggt ihre 48-dp-Knöpfe.
  Zweizeilig: beide Zeilen `match_parent`, ✦/Copy `0dp`+Gewicht 1, Teilen-Paar `0dp`+Gewicht
  = sichtbare Knöpfe (1 ohne, 2 mit gemerktem Ziel). `ui/SharePair.distributeAsColumns(on)`
  besitzt den Spaltenanteil des Paares und meldet Änderungen über `onButtonsChanged` an die
  Leiste (das gemerkte Logo ist eine 48-dp-Spalte mehr).
- **Tests:** `WorkbenchBarPolicyTest` 5 (passt, lange Sprache bricht auf beiden Geräten um,
  exakte Passung + 1 px, Boden 56 dp, eine Spalte mehr = #242), `WorkbenchBarArrangementTest` 4
  (Robolectric: 412 dp einzeilig, 320 dp mit Logo zweizeilig, 412 dp mit Logo einzeilig,
  Polished-Spalten in beiden Kopien), `WorkbenchLayoutPolicyTest` 17 → 21 (#265-Struktur,
  Polished-Spalten, DividedRow-/Strich-Pins).
- **Verifikation:** `./gradlew test lintDebug --rerun-tasks` grün (app 983, core 316,
  analyzer 55; 0 Failures, 12 opt-in Render-Skips; Lint „No issues found"), die drei
  Kontrast-Audits bei null Verletzungen. Geometrie am Renderer gegengeprüft (native graphics,
  320 dp mit Logo): Pille 288×106, Zeile 1 Zugriff 48 + Sprache 228, Zeile 2 69/69/138
  (vier gleiche Spalten), Polished 46/46/47/47/94 (sechs gleiche Spalten), Striche exakt auf
  den Spaltengrenzen.
- **Nicht am Gerät geprüft (bewusst):** die Schecks der Owner-Checkliste (OnePlus „English"
  einzeilig, A03 „LLM, keep language" zweizeilig, Polished-Verteilung, Hell/Dunkel) — sie
  stehen im Issue-Kommentar zu #265.

## #264 — das Teilen-Paar: Picker-Glyph und Direkt-Knopf mit App-Logo (2026-12-10, implementiert)

- **Produktion:** neu `res/layout/workbench_bar_share.xml` (`bar_share_pick` mit `ic_share`,
  `bar_share_direct` ohne `src` und `gone`) + `ui/SharePair.kt` + `drawable/app_icon_chip.xml`;
  beide Leisten-Module ersetzen ihren einen Teilen-Knopf durch das `<include>`
  (`raw_bar_share`/`polished_bar_share` bleiben die Include-IDs). `ui/RawBar`/`ui/PolishedBar`
  reichen den Tint als `tintSource` weiter (✦ bzw. Mistkübel) und binden zwei Callbacks
  (`onShare` = Picker, `onShareDirect`).
- **Gelöscht (letzter Verbraucher weg):** `renderShareIcon`, `restoreShareFallback`,
  `shareTints` (die IdentityHashMap aus #250) und `shareButtons`; `ImageButton`/`ColorStateList`/
  `IdentityHashMap`-Importe. Der Glyph wechselt nie sein Bild — es gibt keine Rückfallebene mehr.
- **Activity:** `shareRawDirect`/`sharePolishedDirect` → `shareDirectly(text)` →
  `directShareIntent(text)` (Komponente aus #263 → Paket-Fallback → `null` = Picker) und
  `shareStarter` (Seam) mit `ActivityNotFoundException` → `forgetShareTarget()` (beide Keys
  löschen, `renderShareTarget()`) → Picker. `renderShareTarget()` löst das Icon EINMAL und ruft
  `SharePair.showTarget` auf allen vier Paaren.
- **Palette:** `@color/logo_chip` in beiden Paletten (hell `#D8C9B2`, Nacht `#575046`), Rolle in
  `ui/ThemeColors.kt` dokumentiert. `SurfacePaletteContrastTest` pinnt Opazität + 1.3:1 gegen
  `accent_red` UND `surface_card` in beiden Modi; die Leisten-Wiring-Prüfung liest jetzt das
  Teilen-Modul und `app_icon_chip.xml`.
- **Tests:** `WorkbenchShareTest` 13 → 17 (Picker-Aussagen unverändert, Direkt-Knopf:
  expliziter Intent ohne Chooser, Paket-Fallback, `gone` ohne Ziel, veraltetes Ziel → Picker +
  Ziel gelöscht, Kaltstart/Nachbau nur auf dem Direkt-Knopf, R2/N2-Vertauschung), Modern-Pfad
  unverändert grün; `WorkbenchActivityTest` pinnt `bar_share_pick`/`bar_share_direct` in den
  Distinct- und Enable-Vergleichen; `WorkbenchLayoutPolicyTest` liest das fünfte Modul, pinnt die
  zwei Include-Slots, die Kinder-Reihenfolge und die Chip-Verdrahtung.
- **Verifikation:** `./gradlew test lintDebug --rerun-tasks` grün, Lint ohne neue Befunde, die
  drei Kontrast-Audits bei null Verletzungen.
- **Doku:** `docs/help.html` (Teilen-Absatz) und `docs/FEATURES.md` (#244-Satz entschärft,
  neuer #264-Eintrag); CONVENTIONS/ARCHITECTURE nennen das Paar.

## #257 — die Inhalte liegen ohne eigenen Rahmen zwischen den Leisten (2026-12-10, implementiert)

- **Produktion:** `res/layout/activity_workbench.xml` — die fünf Inhaltsflächen
  (`workbench_raw_preview_scroll`, `workbench_raw_scroll`, `workbench_polished_preview`,
  `workbench_none_yet_polished`, `workbench_polished`) verlieren ihren `android:background` und
  tragen `paddingStart`/`paddingEnd` = 8 dp (Polished-Preview/„None Yet" von 12 dp auf 8 dp). (abgelöst durch #333)
  Der horizontale Einzug wanderte von den Text-Views auf die Fläche (deren `paddingTop`/
  `paddingBottom` 8 dp bleiben) — sonst hätte er sich auf 16 dp verdoppelt. Die Textkante liegt
  damit überall 8 dp innerhalb der Leistenkante (24 dp ab Bildschirmrand beim 16-dp-Seiten-Padding
  von `workbench_content`).
- **Gelöscht (letzter Verbraucher weg):** `res/drawable/card_section_middle.xml` und
  `card_section_bottom.xml`; `card_section_top.xml` war schon mit #256 gegangen. `grep
  card_section app/src` ist leer. `surface_card`/`card_outline` bleiben — die neutrale Pille
  trägt sie.
- **Tests:** `SurfacePaletteContrastTest` pinnt jetzt die Rollen, die die Seite wirklich trägt —
  `@color/surface`, `@drawable/accent_pill`, `@drawable/neutral_pill`, `@color/accent_on_red` —
  und liest dafür die Seite PLUS beide Leisten-Module (`workbench_bar_raw/polished.xml`).
  `WorkbenchLayoutPolicyTest` pinnt neu „the content surfaces carry no card background and one
  8dp inset": alle fünf Flächen ohne `android:background` und mit 8-dp-Start/Ende, und die
  inneren Text-Views ohne horizontalen Eigenabstand (17 Tests).
- **Verifikation:** `./gradlew test lintDebug --rerun-tasks` grün (app 942, core 316,
  analyzer 55, 0 Failures; Lint „No issues found"), die drei Kontrast-Audits bei null
  Verletzungen (App-Theme-Gate).
- **Randnotiz OEM-Lauf (nicht gegated, per Owner-Entscheid):** die zwei „None Yet"-Zeilen des (abgelöst durch #333)
  `collapsed empty`-Screens fallen im OEM-Theme von 4.55:1 (auf `surface_card`) auf 4.48:1 (auf
  `surface`) und stehen dort als FAIL; das App-Theme misst 4.92:1 und besteht. Ursache ist der
  Grundwechsel, nicht eine Textfarbe — `text_tertiary` ist unangetastet.
- **Install:** `installRelease` nach dem Push auf jedem angeschlossenen Gerät (siehe unten).
- **Nicht am Gerät geprüft (bewusst):** der Texteindruck links (Pille vs. Textkante) in Hell-
  und Dunkelmodus — der Owner-Punkt der Checkliste im Issue.

## #256 — die Leiste ist der Kopf des Feldes: die Beschriftungszeilen sind weg (2026-12-10, implementiert)

- **Produktion:** `res/layout/activity_workbench.xml` — die zwei Zeilen-Blöcke
  (`workbench_raw_toggle` mit `workbench_raw_chevron`/`workbench_copy_raw`,
  `workbench_polished_toggle` mit `workbench_polished_chevron`/`workbench_clear_polished_b`/
  `workbench_promote_b`/`workbench_copy_polished`) sind gelöscht; der Inhalt steht direkt
  zwischen den Leisten. `WorkbenchActivity` verliert die Felder `copyRawButton`,
  `copyPolishedButton`, `promoteBButton`, `clearPolishedBButton`, `rawToggle`, `rawChevron`,
  `polishedToggle`, `polishedChevron`, ihre `findViewById`/Listener und die zwei eigenen
  Chevron-Rotationszeilen (die Drehung lebt seit #253 nur in `FieldToggle.rotation`); vier
  Enable-Zeilen in `updateChrome()` entfallen. Zeilendifferenz: −184/+47 im Produktionscode.
- **Aufgabe 2 geprüft:** die Zugriffs-Knöpfe tragen die Content-Descriptions aus #253 —
  `RawBar.init` setzt `workbench_raw_toggle_desc`, `PolishedBar.init` setzt
  `workbench_polished_toggle_desc` auf den 48-dp-Knopf (Tooltip identisch).
- **Strings:** `workbench_polished` (das Zeilen-Label) ist gelöscht; `workbench_raw` bleibt als
  Hinweistext des EditText, `workbench_polish`/`workbench_promote`/`workbench_clear_polished`/
  `workbench_copy_*_desc`/`*_toggle_desc` liest weiterhin je eine Leiste bzw. der Knopf.
- **Neue Dokumentreihenfolge:** Kopf · Stempel · Reste-Aktionen · Leer-Hinweis · Raw-Leiste
  oben · Raw-Vorschau · Raw-Feld · Raw-Leiste unten · Polished-Leiste oben · Polished-Vorschau ·
  Polished-Platzhalter · Polished-Feld.
- **Test-Umzug:** `WorkbenchActivityTest` — Zeilenklicks → Zugriffs-Knopf, Zeilenknöpfe →
  Leistenknöpfe (gescopet über `inBar`/`clickInBar`/`enabledInBar`); die zwei
  „untere Leiste spiegelt die Zeile"-Tests sind mit der Zeile entfallen (83 → 81 Tests).
  `WorkbenchRawContractTest` klickt den Raw-Knopf über den neuen Helfer `toggleRaw()`.
  `WorkbenchLayoutPolicyTest` — neuer Pin auf die direkten Kinder von `workbench_content` in
  der neuen Reihenfolge, der Zeilen-Pin „the raw row carries chevron label and copy" entfällt,
  der Polished-Akkordeon-Pin prüft nur noch Vorschau/Feld (17 → 16 Tests). `ContrastMatrix`
  faltet beide Screens über die Zugriffs-Knöpfe.
- **Verifikation:** `./gradlew test lintDebug --rerun-tasks` grün (Zahlen im Abschlussbericht),
  Lint ohne neue Befunde, die drei Kontrast-Audits bei null Verletzungen.
- **Owner-Check (offen, Liste im Issue):** keine Zeile „Raw"/„Polished" mehr; Zugriffs-Knopf
  klappt auf und zu; Mistkübel, Hochstufen und Kopieren der Polished-Leiste wirken wie vorher.

## #255 — jedes Feld trägt immer beide Leisten, auch zugeklappt (2026-12-10, implementiert)

- **Regel jetzt:** die Seite zeigt IMMER vier Leisten (Raw oben/unten, Polished oben/unten);
  Auf-/Zuklappen ändert nur Chevrons und Inhalt. Die #244-Ein-Leisten-Regel ist abgelöst
  (Entscheidung: [decisions/workbench.md](../decisions/workbench.md), 2026-12-10 #255).
- **Produktion:** die zwei Sichtbarkeitszeilen in `updateChrome()` und die
  `isVisible`-Eigenschaften von `ui/RawBar`/`ui/PolishedBar` sind entfernt; die Includes
  `raw_bar_bottom`/`polished_bar_top` starten nicht mehr `gone`. Kein Code schaltet eine
  Leiste; `updateChrome()` schaltet nur noch Chevrons, Vorschauen, Platzhalter und Enablement.
- **Unberührt:** Leisten-Inhalt/-Reihenfolge, Vorschau-Deckel, IME, `app/lint.xml`; die
  Beschriftungszeilen bleiben bis #256.
- **Test-Pins:** `WorkbenchActivityTest` — „every field carries both of its bars in every
  state" (vier Zustände × vier Leisten); die zwei #253-Knopf-Tests markieren den Zustand jetzt
  am Feld (`workbench_raw_scroll`/`workbench_polished`) statt an einer Leiste.
- **Verifikation:** `./gradlew test lintDebug --rerun-tasks` grün, Lint ohne neue Befunde,
  Kontrast-Audits bei null Verletzungen; Installation auf allen angeschlossenen Serials.
- **Owner-Check (offen, Liste im Issue):** alles zuklappen → vier Leisten (Wireframe A); ein
  Feld auf- und zuklappen → keine Leiste erscheint oder verschwindet.

## #253 — der Zugriffs-Knopf (Chevron + Feld-Icon) steht in allen vier Leisten (2026-12-10, implementiert)

- **Produktion:** `res/layout/workbench_field_toggle.xml` — ein 48×48-dp-`LinearLayout`
  (`clickable`/`focusable`, `?android:attr/selectableItemBackgroundBorderless`), Kinder
  `field_toggle_chevron` (16 dp, `ic_chevron_down`) und `field_toggle_icon` (26 dp), 2 dp
  auseinander. Es ist das ERSTE Kind von `workbench_bar_raw.xml` (`raw_bar_toggle`) und
  `workbench_bar_polished.xml` (`polished_bar_toggle`); neuer Wrapper `ui/FieldToggle`
  (`setIcon` → `ic_field_raw`/`ic_field_polished` aus #252, `setContent` → die vorhandenen
  Toggle-Beschreibungen, `setOnClickListener`, `setExpanded`, reine
  `companion fun rotation(expanded, belowField)`), besessen von `RawBar`/`PolishedBar`, die
  `setExpanded(expanded, belowField)` nach außen geben; die Bars binden den Klick in `bind()`
  (`onToggle`) auf `toggleSection()`. `WorkbenchActivity` ruft `setExpanded` genau dort, wo
  heute die Zeilen-Chevrons drehen: oben `belowField=false`, unten `true`.
- **Chevron-Regel (rein, unit-getestet):** zugeklappt `-90f` in BEIDEN Kopien, ausgeklappt
  `0f` über dem Feld und `180f` unter ihm; der Wechsel läuft über `animate().rotation(…)` mit
  200 ms, ein unveränderter Zustand startet die Drehung nicht erneut (`updateChrome` läuft bei
  jedem Tastendruck).
- **Tint aus dem Layout, nicht aus Code:** `FieldToggle` übernimmt die `imageTintList` eines
  Aktionsknopfs der eigenen Leiste (`raw_bar_polish` → `accent_on_red`,
  `polished_bar_polish` → `textColorSecondary`); das Toggle-Layout selbst deklariert KEINE
  Farbe (per Layout-Pin festgehalten).
- **Bewusste Abweichung von der Aufgabenliste:** der Chevron steht als ERSTES Kind (Owner-
  Legende `[> SPR]`/`[> DIA]`, Epik-Regel 5 „Chevron zuerst, dann Feld-Icon"); die
  Aufgabenliste nennt die beiden Kinder in der Reihenfolge icon → chevron.
- **Gewollter Zwischenstand:** die Beschriftungszeilen bleiben (ihr Verschwinden ist #256) —
  es gibt vorerst zwei Auf-/Zuklapp-Wege.
- **Lint-Ausnahme:** `tools:ignore="Overdraw"` am Wurzelelement des neuen Layouts. Das ist
  ein Fehlalarm des Detektors für ein INCLUDETES Layout (er errät das Activity-Theme, siehe
  seine eigene Notiz); `app/lint.xml` bleibt unangetastet, weil es Design-Ausnahmen trägt.
- **Test-Pins:** `FieldToggleTest` (die vier Fälle der reinen Regel); `WorkbenchActivityTest`
  +5 (die vier Knöpfe sind distinkte Views mit eigenem Chevron; jeder Knopf klappt SEIN Feld
  um; der Knopf klappt wieder auf und das Feld ist zugeklappt disabled — keine Tastatur; alle
  vier Chevrons folgen der Regel in allen vier Feldzuständen; die Tint-Übernahme per
  Identität; Feld-Icon + Content-Description je Leiste über
  `Shadows.shadowOf(drawable).createdFromResId`); `WorkbenchLayoutPolicyTest` liest die
  vierte Layout-Datei mit, beide Leisten-Kinderlisten beginnen jetzt mit dem Knopf, neuer Pin
  „the access button heads both field bars as one 48dp target".
- **Verifikation:** `./gradlew test lintDebug --rerun-tasks --no-build-cache` grün (app 945,
  core 316, analyzer 55, 0 Failures; Lint „No issues found"), die drei Kontrast-Audits bei
  null Verletzungen.
- **Install (2026-12-10, nach dem Push):** `installRelease` lief auf allen drei
  angeschlossenen Serials — `f6de166c` (OnePlus 7T), `R7SRB06XF5K` (A03),
  `68251JEA307489` (Pixel 10a) —, jedes mit `Installed on 1 device.`
- **Nicht am Gerät geprüft (bewusst):** die Lesbarkeit von Knopf + Chevron auf der roten und
  der neutralen Pille — das ist der Owner-Punkt der Checkliste im Issue.

## #251 — die Polished-Leiste ist ein Modul: eine Definition, zwei Einbindungen, neutrale Pille (2026-12-10, implementiert)

- **Produktion:** `res/layout/workbench_bar_polished.xml` (Wurzel = die neutrale Pille
  `@drawable/neutral_pill` ohne id, Kinder `polished_bar_polish` · `polished_bar_trash` ·
  `polished_bar_promote` · `polished_bar_copy` · `polished_bar_share`), in
  `activity_workbench.xml` zweimal per `<include>` eingebunden (`polished_bar_top` mit
  `visibility="gone"` und allein von `updateChrome()` geschaltet, `polished_bar_bottom` = die
  klebende Leiste mit ihren 16-dp-Rändern am Include-Tag, immer sichtbar); neuer dünner
  View-Wrapper `ui/PolishedBar` (Muster `ui/RawBar`) löst alle Kinder aus seinem eigenen Root,
  bindet die fünf Aktionen (`bind`) und setzt Enablement + `#213`-Polier-Alpha (`apply`).
- **Sichtbare Änderung (gewollt, die EINE dieses Tickets):** beide Kopien tragen die neutrale
  Pille statt der Kartenkante der unteren Kopie; `@drawable/neutral_pill` hat die Form der roten
  Sprachpille (24 dp Radius) mit `surface_card`-Füllung und 1-dp-`card_outline`-Rand. Alles
  andere unverändert.
- **Test-Pins:** `WorkbenchLayoutPolicyTest` liest jetzt DREI Layout-Dateien (Scan-Helfer
  `allWorkbenchLayouts()`; Icon-Button-, Inner-Scroller- und Titel-Regel decken die fünf
  verschobenen Knöpfe wieder ab; die Kopien-Aussage prüft die Includes plus
  `childrenOfRoot(workbench_bar_polished.xml)`; neuer Pin „the polished bar is one neutral
  pill in both copies"); `WorkbenchActivityTest` +5 (distinkte Views/Kinder, Kopieren in beiden
  Kopien, Mistkübel in beiden, Hochstufen in beiden, „nochmal polieren" in beiden über den
  `polishRunner`-Seam) und die Enable-Paare der Polished-Leiste werden gescopet verglichen
  (`enabledInBar`); `WorkbenchShareTest` +1 („die untere Polished-Kopie teilt wie die obere")
  und die Fallback-/Icon-Pins laufen über `buttonInBar`. `grep` auf die alten IDs ist leer.
- **Verifikation:** `./gradlew test lintDebug --rerun-tasks` grün (app 932 Tests, core 316,
  0 Failures; Lint „No issues found"), Kontrast-Audits unverändert bei null Verletzungen.
- **Install:** nach dem Push auf jedem angeschlossenen Gerät (`installRelease`).

## #250 — die Raw-Leiste ist ein Modul: eine Definition, zwei Einbindungen (2026-12-09, implementiert; Owner-Verdikt 2026-12-10 grün — CLOSED)

- **Produktion:** `res/layout/workbench_bar_raw.xml` (Wurzel = die rote Pille ohne id/Margin/
  visibility, Kinder `raw_bar_language` · `raw_bar_polish` · `raw_bar_copy` · `raw_bar_share`),
  in `activity_workbench.xml` zweimal per `<include>` eingebunden (`raw_bar_top` immer sichtbar,
  `raw_bar_bottom` mit `visibility="gone"` und allein von `updateChrome()` geschaltet); neuer
  dünner View-Wrapper `ui/RawBar` löst alle Kinder aus seinem eigenen Root, bindet die drei
  Aktionen (`bind`) und setzt Enablement + `#213`-Polier-Alpha (`apply`). `WorkbenchActivity`
  hält nur noch `rawTop`/`rawBottom`, teilt sich `copyRaw()` und schlüsselt `shareTints` per
  View-Identität (`IdentityHashMap`), weil `raw_bar_share` zweimal existiert.
- **Test-Pins:** `WorkbenchLayoutPolicyTest` liest beide Layout-Dateien (Scroll-, Titel- und
  Icon-Button-Regel decken die verschobenen Views wieder ab; die Kopien-Aussage prüft die
  Includes plus `childrenOfRoot` der neuen Datei); `WorkbenchActivityTest` +2 („die zwei Kopien
  sind distinkte Views und besitzen ihre Kinder", „beide Kopien kopieren den sichtbaren
  Roh-Text"), `WorkbenchShareTest` +1 („die untere Kopie teilt wie die obere") und der
  Fallback-Pin prüft jetzt auch für die untere Kopie Glyph + Tint; die Enable-Paare der Raw-Leiste
  werden gescopet verglichen. `grep` auf die alten IDs ist leer.
- **Install (2026-12-09, nach dem Push):** `installRelease` lief auf allen drei damals
  angeschlossenen Serials — `f6de166c` (OnePlus), `R7SRB06XF5K` (A03), `68251JEA307489`
  (Pixel) —, jedes mit `Installed on 1 device.`
- **Owner-Verdikt (2026-12-10):** am OnePlus `f6de166c` geprüft, Owner-Verdikt grün
  („es passt alles") — Issue geschlossen. Geprüft wurden die vier Checklistenpunkte aus dem
  Abschlussbericht: Aussehen, alle vier Knöpfe in beiden Kopien, Sprach-Spiegelung, Zuklappen.

## #244 — die Workbench-Korrekturen: drei Wellen (2026-12-08, implementiert `9888fc9` + `fcc8f3d` + `956d194`)

- **Welle 1 (Bugfixes, `9888fc9`):** der Caret-Snap folgt nur realem Text-/Caret-Change
  (`caretFollowLength`/`caretFollowEnd` im `scrollRawToCaret`-Guard; Regression-Test pinnt
  „fremdes Re-Layout yankt nicht"); der Cap rechnet gegen die sichtbare Fensterhöhe
  (`WorkbenchInsets.contentBottomPx` + `WorkbenchRawHeights.visibleHeightPx`); der Spinner
  hängt am neuen geteilten `ui/LanguageDropdownAdapter` (VollListe-Filterregel, Label-Click,
  Trash focusable=false in Code gesetzt — Robolectric droppt das XML-Attribut); das neue
  `language`-Flag (disabled nur auf Leftover); der Seed-Guard `languageChosen` +
  `onSaveInstanceState` (`STATE_LANGUAGE_CHOSEN`/`STATE_POLISH_LANGUAGE`); Settings nutzt den
  geteilten Adapter mit eigenen Callbacks (write-through unverändert). Tests:
  `LanguageDropdownAdapterTest` (8), `WorkbenchActionsTest` +language/+Share-Flags,
  `WorkbenchActivityTest` +6, `WorkbenchRawHeightsTest` +`WorkbenchInsetsTest`.
- **Welle 2 (Layout, `fcc8f3d`):** neuer Baum — Root-LinearLayout, `workbench_scroll`
  (StableScrollView, weight 1), die Sticky-Bar `workbench_actions_polished_bottom` als
  GESCHWISTER darunter; duplizierte Feld-Leisten (`workbench_actions_raw_top`/`_bottom`,
  `workbench_actions_polished_top` + die Sticky-Bar; „beide Kopien identisch"); die Raw-
  Vorschau als eigene TextView im eigenen gedeckelten Scroller
  (`workbench_raw_preview_scroll`, Cap `WorkbenchRawHeights.previewCapPx`: ½ Resthöhe bei
  Polished-Text, volle Resthöhe ohne); „None Yet"-Platzhalter (abgelöst durch #333)
  (`workbench_none_yet_raw`/`workbench_none_yet_polished`, textColorTertiary, verbindlich,
  Leftover-Ausnahme); ein Collapse-Preview-Button in der Raw-Zeile
  (`workbench_collapse_preview`, zweiseitig „Show Preview") — **seit #254 entfernt**
  (die Zwischenstufe „Collapse Preview" ist abgelöst: zugeklappt zeigt immer die Vorschau);
  der Collapse-Pfad läuft durch
  `onRawFieldLeft` VOR dem Disablen (Commit + D11b-Lieferung erhalten);
  `WorkbenchLayoutPolicyTest` neu geschrieben, `WorkbenchRawContractTest` invertiert
  (Preview statt Fünf-Zeilen), `ContrastMatrix` +2 Workbench-Zustände.
- **Welle 3 (Share, `956d194`):** `SettingsStore.lastShareTarget` (Paketname); die Share-
  Buttons auf allen vier Leisten, `ic_share` neu; `shareVisibleText` über den
  Drei-Argument-`createChooser` mit PendingIntent-Sender (MUTABLE + UPDATE_CURRENT,
  setPackage); der `lastShareReceiver` (NOT_EXPORTED, onCreate/onDestroy symmetrisch) liest
  beide Payload-Formen mit API-35-Guard; `renderShareIcon` mit Tint-Regel (App-Icon ⇒ tint
  null, Fallback ⇒ Layout-Tint restauriert); `WorkbenchShareTest` (Legacy SDK 34) +
  `WorkbenchShareModernPathTest` (`@Config(sdk = [35])`).
- **Script-Welle:** `scripts/contrast-audit.sh` — `--activity` (Clear-Task-Frischstart),
  wiederholbare `--pre`-Treiber (nach JEDEM Moduswechsel), die drei Gates
  `--expect-node`/`--expect-visible`/`--expect-gone` (Exit 2, nie Pass); `contrast_audit.py`
  trägt `resourceId` in Zeilen + JSON + skipped-Elemente und evaluiert die Gates (offline am
  Synthetik-Dump verifiziert).
- **Review-Welle (Code-Review R1+R2, `3c390d8` + `1c0b177` + `e4347aa` + `4ea102a`):**
  `renderShareIcon()` läuft auch im `onCreate` (nach der Tint-Erfassung) — das persistierte
  Last-Share-Icon überlebt Cold Start/Recreation; dahinter der `appIconLoader`-Seam
  (Robolectric löst KEIN Application-Icon — null fällt auf die Glyphe zurück, Tint
  restauriert); die unabhängige Cap-Arithmetik (N1) deckte den echten Bug:
  `contentBottomPx` cachte den Inset-Dispatch, während die Sticky-Bar noch 0 px maß — der
  Cap subtracte die Bar nie; Fix: nur die System-Insets cachen, die Bar-Höhe live im
  `WorkbenchInsets.contentBottomPx` zusammenführen; `shareRaw`/`sharePolished` getrennt aus
  `hasRaw`/`hasPolished`; Asymmetrie-Tests (raw-only/polished-only/beide leer);
  `WorkbenchRawContractTest` rechnet Caps unabhängig (eigene Child-Summe, synthetisches
  Kind mit fester `onMeasure`-Höhe, IME-Wechsel). Gatter-Läufe: Exit 0 in beiden Modi
  (Zustand 1–3, auf dem OnePlus — die A03 hielt eine Aufnahme des Owners).
- **Floor (Owner-Entscheidung, `21f8781`):** mit offener Systemtastatur kollabierte der
  Expanded-Cap auf ~22 px (IME-Inset ~1096 px + Sticky-Bar + ~1074 px Chrome gegen ~1124 px
  sichtbares Fenster); `WorkbenchRawHeights.expandedCapPx = max(computedCap, 30 % der
  sichtbaren Fensterhöhe)` (`minExpandedCapFraction = 0.3`) — eine blanket rule ohne
  Regime-Verzweigung; im Voice-Bar-Regime (~450–500 px) greift der Floor nie; drei Spec-Pins
  (Tastatur-Regime steigt auf den Floor, gesunder Cap unberührt, Floor skaliert mit dem
  Fenster). `b993aee`: der Quiet-Foreground-Guard parst jetzt auch slash-lose
  Fenster-Namen (`NotificationShade`).
- **Offen für den Owner-Check:** die 8-Punkte-Checkliste steht im Plan; obere-vs.-untere
  Raw-Leisten-Variante und die Platzhalter-Optik sind Owner-Blickpunkte. Kein
  Versions-Bump. **Install-Stand (final, 2026-12-08):** das Floor-Build lief via
  `installRelease` auf ALLE DREI Geräte (SM-A032F, Pixel 10a, HD1903 — „Installed on
  3 devices"); der Owner-Check ist erledigt (Verdikti „it is done"), #244 GESCHLOSSEN.
  Non-blocking Restpunkt für eine Nachfolge-Welle: die Share-Fallback-Tests pinnen
  nur den Tint, nicht die `ic_share`-Glyphe selbst.

## #235 — Design-Verfahren: „warm" gewählt, C-Welle UND warme Welle ausgeliefert (2026-12-03)

- **Issues:** Epic #235 mit Sub-Issues #236 (CLOSED — 7 Baseline-Screenshots
  vom A03, `535b6ef`), #237 (CLOSED — Matrix + Dossier + Owner-Wahl „warm";
  mit Transparenz-Korrektur: das Dossier stammte von einem Modell OHNE
  Bild-Input — die Wahl trägt, weil der Owner selbst sah), #238 (GESCHLOSSEN
  2026-12-12 nach Owner-Verdikt am OnePlus 7T; implementiert `a57a8cd` — zentrale Palette-Rollen
  `surface`/`surface_card`/`card_outline`/`accent_red`/`accent_on_red`,
  Workbench-Karten als gestapelte ShapeDrawables ohne Wrapper-ViewGroup (die
  #239-Höhenarithmetik bleibt intakt), rote Sprach-Pillen, Nacht-Zwilling mit
  #D32F2F statt Pulse-Rot #FF1744 — Weiß-auf-#FF1744 = 3.85:1 < 4.5-Gate;
  Contrast-Audit worst 4.92/4.98, `SurfacePaletteContrastTest` pinnt),
  #242 (OFFEN — als nächstes: Wrap-Spinner + ✦-Raumschiff 90° CW). Dazu:
  #239/#240 (GESCHLOSSEN 2026-12-12 nach Owner-Verdikt am 7T; implementiert
  `2632ccc`, ihr Vertrag lebte im Sandwich #249/#270 weiter): zugeklappt ~5
  scrollbare, nicht editierbare Zeilen (`WorkbenchRawHeights.collapsedCapPx`,
  einzeilige Preview GELÖSCHT), ausgeklappt #232-Cap über
  `fixedRowsPx` (schließt Raw-Scroller UND Polished aus — ein langer
  Polished-Text entkappelt Raw nie), Root = `StableScrollView`
  (`requestChildRectangleOnScreen` → false, die Seite scrollt nur noch per
  Nutzer-Touch; Caret-Follow innen via #232-Layout-Change-Hook);
  `WorkbenchRawContractTest` pinnt den Vertrag). #241 (CLOSED —
  `docs/IDEAS.md`, `d43e49d`).
- **Beide Builds waren in-place auf dem A03** (2632ccc 22:04, a57a8cd vom
  Subagenten; Tastatur-Default + uimode zurückgesetzt). **Owner-Check
  2026-12-12 auf dem OnePlus 7T (Release `15ee569`): alle drei bestanden**
  („they all pass") — die 4-Punkte-Checklisten stehen in den Issue-Kommentaren
  von #238/#239/#240; das Rest-Redesign läuft über #235.
- **Bildlese-Regel (aus der #237-Korrektur):** GLM-Flash-Instanzen haben
  KEINEN Bild-Input — Bildinhalte nie als beobachtet behaupten; visuelle
  Verifikation = Script-Messung (Contrast-Audit) oder Owner-Blick.

## #226 — Der Banner ist gelöscht; Leftovers verkünden sich nie (2026-11-29, implemented `bd63136` — GESCHLOSSEN 2026-12-12 im Sammel-Verdikt)

- **Die Banner-Views/Strings/Tests sind WEG** (`workbench_recovery`, `recovery_banner`,
  `recovery_banner_tap_to_open`, `recovery_started`, das Drawable, `WorkbenchRecoveryBannerTest`,
  `newestLeftoverIndex`); der Layout-Order-Test (#191-Regel) gilt ohne die Banner-Stufe.
  Die folgenden #185/#188/#191-Abschnitte beschreiben historische Stände — überall, wo
  „Banner" steht, gilt: **gelöscht, #226**; der Auto-Pfad ist lautlos (kein Vorab-Toast,
  kein Outcome-Toast, `Outcome.manual`); der erste Recovery-Trigger ist der Prozessstart
  (`PolishedRecognitionApp.startBackgroundRecovery`, gleiche `autoAttempted`-Menge);
  eine blockierte Replay-Failure steht in `session.json` (`lastReplayFailure`) und die
  When-line zieht sie dem Klassen-Grund vor. Die volle Entscheidung:
  [decisions/session-lifecycle.md](../decisions/session-lifecycle.md) (2026-11-29, #226).

## #219-Welle (2026-11-28): Zombie-Pruning im Scan, reason-aware Hint, der Toast-Strip-Overlay — abgelöst durch #333

- **Zombie-Pruning im Scan:** `scanLeftovers()` löscht eine COMPLETED Journal-Session
  ohne gespeicherten Text (`RecoveryRestore.textOf(records).isBlank()`) statt sie nur
  zu verstecken — sie kann nicht wiederhergestellt und nicht neu gelaufen werden
  (der COMPLETED-Pfad ist Restore) und würde Banner/Page-Navigation weiter belasten.
  Log-Zeile `prune: zombie session …` unter dem Tag `WorkbenchActivity`; der
  Live-Take-Filter läuft VOR dem Prune, COMPLETED-mit-Text und Interrupted bleiben,
  ein fehlgeschlagener Delete behält die Page.
- **Reason-aware Hint:** die When-Line nennt den konkreten Grund; der Hint ist
  Handlungs-Guidance — COMPLETED liest `workbench_leftover_hint_completed`
  („Transcribed — restore the text, share the audio, or dismiss."), die Failure-Arten
  behalten den alten Hint.
- **Der frühere Toast-Overlay (abgelöst durch #333):** der Workbench-Host rendert die
  Recovery-Toasts (Recovery-Beginn, Reconnect, ...) nicht mehr selbst — seit #333 sind
  alle Toasts Android-System-Toasts am System-Standardort; Host, Policy und Farben sind
  gelöscht. Details zur alten Mechanik: [state/ime-field.md](ime-field.md) (#219/#222).

### #213-Icon-Welle (2026-11-26, `b5cefbd`): rahmenlose, größere Icons, Tooltips, Header space-around

- **Was:** Owner-Wünsche zur gleichen #213-Optik-Welle: (1) der Polish-Button
  soll icon-only werden — Text und Rahmen weg, (2) Mistkübel/Promote/Copy
  sollen ohne den eigenen Kasten größer dargestellt werden, wie die
  IME-Buttons, (3) alle Workbench-Buttons sollen Long Press mit Hilfetext
  unterstützen, (4) da Rahmen/Hintergrund wegfallen, größer gezeichnet
  werden.
- **Ursache des „Kastens":** die Workbench-`ImageButton`s deklarierten nie
  ein `android:background` — der sichtbare Rahmen kam vom **Default**-
  Background des ImageButton-Stils unter `Theme.DeviceDefault`. Auch die
  AppButton-Polish-Buttons trugen den 1dp-Border.
- **Fix:** der neue gemeinsame Stil `WorkbenchIconButton` in `themes.xml` —
  `?android:attr/selectableItemBackgroundBorderless` (das IME-Muster,
  transparent bis zum Touch, daher night-mode-sauber), **48dp** Touch-Fläche,
  Icon per `scaleX/scaleY 1.5` gezeichnet (exakt das IME-Pattern). Gilt für
  ALLE Workbench-Icon-Buttons: Header (◀ ⚙ ＋ ▶), Polish ×2, Mistkübel,
  Promote, 3× Copy, Copy-Raw.
- **Polish icon-only:** `Button` + AppButton + Text + `drawableEnd` →
  textloses `ImageButton` mit `ic_polish`, `workbench_polish` ist jetzt
  contentDescription **und** Tooltip. Der In-Flight-Zustand („Polishing…")
  steht nicht mehr im Text, sondern dimmt das Icon (`alpha 0.4`, Konstante
  `POLISHING_ALPHA`); `workbench_polishing`-String entfernt. Der
  Zusatz-Tooltip kommt nativ: `android:tooltipText` auf jedem Icon-Button
  (API 26+, Min-SDK 29 — der Tooltip zeigt die Sprechblase beim Long Press
  und löst die Aktion NICHT aus), Text = die jeweilige
  contentDescription-Resource.
- **Header space-around:** die fünf Header-Kinder sitzen in gleichen
  Gewichts-Slots (`0dp` + `weight 1`, Inhalt zentriert) — gleichmäßiger
  Zwischenraum um jedes Element, das Positionslabel mittig im Slot.
- **Tests:** `WorkbenchLayoutPolicyTest` — die alte Regel „ImageButton ohne
  `android:background`" wurde zur Pin-Regel „jeder ImageButton trägt den
  WorkbenchIconButton-Stil + Tooltip"; der Collector liest jetzt auch
  Element-Texte, damit der Stil selbst in `themes.xml` gepinnt wird
  (borderless, 48dp, 1.5×, centerInside). Neu: Header-Space-Around-Pin.
  `WorkbenchActivityTest` — die zwei „Polishing…"-/„Polish"-Text-Assertionen
  wurden zu Alpha-Pins (0.4 in flight, 1.0 danach). `:app`-Suite + lint
  grün, Release auf BEIDEN Geräten installiert (OnePlus `f6de166c` 11:15,
  Samsung `R7SRB06XF5K` 11:16, In-place).
- **Owner-Check (diese Welle):** (1) kein Kasten um Mistkübel/Promote/
  Copy/Polish in beiden Modi, (2) die Icons lesen sich größer, (3) Long
  Press auf jedem Icon zeigt die Sprechblase ohne die Aktion auszulösen,
  (4) der Header verteilt gleichmäßig, (5) laufender Polish dimmt das
  Sternchen.

## #213 — Polished-Zone: Aktionen in der Summary-Zeile, unten nur Copy (2026-11-26, implementiert — #213 geschlossen; KORREKTUR-Welle `63e2a52`)

- **Was:** Owner-Wunsch: eine Zeile weniger im Workbench-UI. Die
  Polished-Summary-Zeile trägt jetzt **chevron · „Polished" · Mistkübel ·
  Promote · Copy** (genau diese Reihenfolge); die bisherige eigene
  Promote+Mistkübel-Zeile über der Summary (`workbench_actions_b` mit
  48dp-Icons) ist weg. Unter dem read-only Polished-Feld steht **nur noch das
  Copy-Icon** (`workbench_copy_polished_bottom`, 40dp) — die Zone-C-IDs
  `workbench_promote_c`/`workbench_clear_polished_c` sind getestet aus den
  Ressourcen entfernt (`getIdentifier == 0`).
- **IDs gehalten:** `workbench_promote_b`/`workbench_clear_polished_b` zogen
  nur um (in die Summary-Zeile, 40dp) — die Activity-Logik blieb bei den
  bekannten IDs. Neu ist nur der Bottom-Copy-Button: derselbe
  `deliver(polished)`-Pfad wie `workbench_copy_polished`, dieselbe
  Enable-Policy (`actions.copyPolished`).
- **Buttons:** Alle Text-Buttons der App tragen jetzt `@style/AppButton`
  (`app_button_bg`: 1dp-Border in `textColorSecondary`, 6dp-Ecken, Ripple,
  nur Theme-Attribute); die Polish-Buttons wechselten auf `drawableEnd`
  (Text dann Icon). Regel in CONVENTIONS.md „AppButton".
- **Tests:** `WorkbenchLayoutPolicyTest` — Zonen-Pin neu (Zone C nur Copy,
  die _c_-IDs verboten), Summary-Zeilen-Pin (chevron · label · trash ·
  promote · copy); `WorkbenchActivityTest` — Bottom-Copy liefert denselben
  Text wie die Summary-Zeile, Bottom-bar-holds-only-copy-Pin. Suite + lint
  grün, Release auf dem OnePlus (`f6de166c`) installiert; Samsung (A032F)
  war nicht angeschlossen.
- **Owner-Check (Teil 1 von #213):** die Summary-Zeile liest
  chevron · Polished · 🗑 · ↑ · ⧉ in dieser Reihenfolge, eine Zeile weniger
  als vorher; unter dem Polished-Feld nur noch ⧉ mit demselben Effekt; die
  Polish-Buttons sind sichtbar gerahmt mit leicht gerundeten Ecken, Icon
  NACH dem Text. (Das rote IME ist Teil 2, siehe state/ime-field.md.)

### #213-Korrektur (2026-11-26, `63e2a52`): Cursor + Button-Padding

- **Cursor-Befund:** Diktat in das Rohfeld — nach dem Einfügen stand der
  Cursor am ANFANG des Feldes. Ursache NICHT das IME (dessen Terminal-Pfad
  lässt den Cursor korrekt am Ende des Eingefügten), sondern die Workbench:
  `onTranscriptArrived` schrieb den (identischen) Text per `setText` neu,
  was die Selektion auf 0 setzt.
- **Fix:** `writeRaw(text)` — ein UNVERÄNDERTER Text wird nicht mehr gesetzt
  (Selektion bleibt, wo das IME sie gelassen hat), ein VERÄNDERTER Rewrite
  platziert die Selektion ans Ende des neuen Textes. Genutzt in `showRaw`
  und im `rewriteFields`-Block von `reload()`. Zwei neue Pins in
  `WorkbenchActivityTest` (Cursor bleibt am Ende; Rewrite → Ende).
- **Button-Padding-Befund:** die Polish-Buttons hatten viel vertikalen,
  null horizontalen Innenabstand — das 24dp-Icon überragte die 14sp-Schrift
  (zentriert → Luft oben/unten), horizontal klebte der Text an der Border
  (das Shape-Drawable hat kein Padding, der AppButton-Stil setzt keins).
- **Fix:** `AppButton` setzt explizit 4dp Padding an ALLEN vier Seiten +
  `includeFontPadding=false`; `ic_polish` schrumpft auf 16dp intrinsisch
  (nur in den beiden Polish-Buttons genutzt). Border-zu-Inhalt liest sich
  jetzt rundherum gleich.
- **Nachtrag (abgelöst durch #314-Follow-up, 2026-12-21):** die 4dp-Padding-Regel ist
  durch Zweig A ersetzt — `AppButton` setzt jetzt `minWidth=0dp` + `minHeight=0dp`
  (überschreibt die Plattform-Minima 88dp/48dp) und **12dp** Padding an allen vier
  Seiten; `includeFontPadding=false` bleibt, `app_button_bg.xml` unverändert. Die
  vier Workbench-Leftover-Aktions-Buttons bleiben die dokumentierte Ausnahme ohne
  `AppButton` (`?android:attr/buttonBarButtonStyle` in der `buttonBarStyle`-Zeile,
  #191); `ui/AppButtonPolicyTest.kt` pinnt beides.

## #210 — Rotation erhält die gezeigte Seite; kein neues Diktat (2026-11-25, implementiert — GESCHLOSSEN 2026-12-12, Owner-Verdikt am 7T: „das mit der rotation passt")

- **Was:** Owner-Befund: Diktieren in einen Workbench-Edit, dann rotieren —
  der Resume/Rebind erzeugte ein NEUES Diktat statt den Edit fortzusetzen.
- **Ursache:** Die Workbench-Activity verliert ihren Seitenzustand bei
  Rotation (kein `configChanges` im Manifest ⇒ Recreation). `index`,
  `currentId`, `currentSession`, `composeRaw`, `composePolished` waren
  Instanzfelder ohne `onSaveInstanceState`; frisch erstellt fiel
  `currentSelection()` auf den leeren Ring ⇒ Compose-Slot ⇒ der
  auto-resumte Take bekam `pendingTarget = NEW` ⇒ `store.append`.
- **Fix (`246a22b`):** (1) `onSaveInstanceState` + `restore()` im `onCreate`
  — Index, Ids, Session und die Compose-Drafts; die erste `reload` folgt
  einer `pendingReloadSelection` (Id-basiert, der übliche Selection-Regel —
  ein Default-`currentSelection()` liest den noch leeren Ring). (2) Self-Heal
  in `onResume`: ist der Controller beim Attach schon RECORDING (das IME hat
  resumed, BEVOR die neue Instanz ihren Secondary-Listener hängte — das
  `StateChanged`-Event ist weg), läuft `onRecordingStarted()` explizit —
  **nach** `reload()`, weil es den gefüllten Ring liest.
- **Tests:** +2 `WorkbenchActivityTest` (`a rotation restores the shown
  stored page` via `saveInstanceState`+`create(bundle)`; `a take already
  recording at attach targets the restored page` — Controller vor dem
  Rebuild auf RECORDING, Store muss beim `onTranscriptArrived` RAW_EDIT
  treffen, nie appenden). Suite **771 grün** (forced), lint 0, Release auf
  dem OnePlus installiert. Kein Versions-Bump.
- **Owner-Check (Teil 1 von #210):** in einen gespeicherten Edit diktieren →
  rotieren → dieselbe Seite bleibt unter dem Benutzer (`n / m` unverändert),
  das Diktat landet im Edit, kein neuer Ring-Eintrag.
- Der Cold-Start-Fallback (Prozess-Tod, kein Bundle ⇒ Compose-Slot) bleibt
  bewusst bestehen und ist vom Test `a rotated screen starts on a fresh
  compose slot …` gepinnt.

## #209 — Collapse-Chevrons: vom 22sp-Glyph zum 32dp-Drawable (2026-11-25/26, CLOSED — Owner-Urteil)

- **Was:** Owner-Feedback: „the arrows to collapse the raw and polished field
  are visually way too small" — die #189-Glyphen (`▾`/`▸` als Text) standen
  bei 14sp in Secondary-Farbe und lasen sich als Deko, nicht als Bedienelement.
- **Erster Fix (`4bd3f19`):** Glyphen auf **22sp**; der Owner urteilte am
  2026-11-26: „besser geworden, aber noch immer zu klein".
- **Zweiter Fix (`f2847f5` + `1d9b1b4`, der dokumentierte Drawable-Follow-up):** beide
  Chevron-TextViews sind jetzt **`ic_chevron_down` ImageViews**
  (`?android:attr/textColorSecondary`-Tint; das Drawable zeigt nach unten,
  eingeklappt rotiert es −90° nach rechts — die Glyph-Konstanten
  `CHEVRON_OPEN`/`CHEVRON_CLOSED` sind entfernt). Nach Owner-Wunsch „eine
  Stufe größer" stehen beide bei **32dp** (erste Stufe war 24dp).
  `WorkbenchLayoutPolicyTest` pinnt ImageView + `ic_chevron_down` +
  `>= 32dp`. Suite erzwungen grün, `lintDebug` 0, Release auf beiden
  Geräten installiert (gradle + explizites `adb install -r`). Kein
  Versions-Bump. **Owner hat am 2026-11-26 abgenickt — Issue geschlossen.**
- **Falls es je wieder zu klein wirkt:** reiner Größen-Bump (40dp+), keine
  Rückkehr zu Glyphen.

## #208 — Promote leert Polished; der MRU-Ring bleibt; nur ＋ erzeugt (2026-11-25, CLOSED — Owner-Urteil „the functionality is good now")

- **Was:** Zwei Owner-Gerätebefunde: (1) nach dem Promoten hielt RAW **und**
  Polished denselben Text („same topic in one translation or the other" beim
  ◀-Blättern), (2) „promote/edit/polish cause a new dictation in the mru ring".
- **Promote ist ein Zug (bleibt):** `replaceRawWithPolished` leert den
  Polished-Slot (`copy(raw = polished, polished = null)`), strikter No-op bei
  `raw == polished`; Compose-Pfad leert `composePolished`; der Stored-Pfad
  zeigt das geleerte Feld sofort (`showPolished("")` — der Fehler in der
  ersten Welle war genau das fehlende Show, `syncPositions` schreibt Felder
  nie um). Nach dem Promoten sind beide Promote-Buttons disabled.
- **Zwischenstand, wieder zurückgenommen:** `a7c7d89` stellte den Ring auf
  Creation-Order (`createdAtMs`, kein Touch-Bump, `updatedAtMs` gelöscht).
  Owner-Korrektur: „the ring order should not have been changed … edit SHALL
  promote to youngest" — der MRU-Sprung war gewollt. `11e5b56` restauriert
  `updatedAtMs` als MRU-Schlüssel (Bump bei Änderung, Anzeige + Eviction,
  Edits schützen wieder vor Eviction); die Legacy-Aufforderung
  (Datei ohne Stamp → `createdAtMs`) deckt auch die Dateien des
  Zwischenstands ab.
- **Die geklärte Invariante:** nur das ＋-Icon (bzw. die Compose-Materiali-
  sierung) erzeugt ein Diktat — Promote/Edit/Polish/◀/▶/⚙ nie. Alle
  `append`-Stellen geprüft; gepinnt durch einen neuen Store-Test
  (Ring-Größe + Ids unverändert).
- **Tests:** 766 `:app`-Tests grün, `lintDebug` 0, Release auf dem OnePlus
  installiert. Kein Versions-Bump.
- **Owner-Check:** Promoten → Polished-Feld leer, beide Promote-Buttons
  disabled; ein altes Diktat editieren/polieren → es springt ans Ringende
  (`n / m` wird zur jüngsten Position) OHNE dass ein neuer Eintrag entsteht.

## #202/#203 — ein RAW-Edit wird beim Tippen gespeichert, Polish committet zuerst (2026-11-24, shipped)

- **Was:** Der Owner editierte RAW und drückte sofort Polish — das Ergebnis hing am alten Text und das Reload setzte den Edit zurück; „wirkt, als ob Editieren nicht funktioniert". Ursache war kein Feld-, sondern ein Commit-Fehler: `commitEdits()` lief nur beim Feldverlust/Pause/Navigation, ein Button-Klick verschiebt den Fokus im Touch-Modus aber nicht.
- **Fix:** (a) `persistRawDraft` mit 500-ms-Debounce aus dem TextWatcher schreibt den Draft über `DictationStore.updateRaw` — ohne `shownRaw` zu berühren (D11b-Lieferung bleibt) und ohne den Ring zu re-mergen (keine springende Seite); (b) `polishCurrent()` beginnt mit `commitEdits()`.
- **Verworfen:** Disk-Button über/unter RAW (Owner-Vorschlag im Issue) — die Policy ist implizites Speichern.
- **Tests:** 1035 → 1037; beide neuen Tests (`WorkbenchActivityTest`) waren gegen die alte Produktionsdatei rot (`git stash`), danach grün. `lintDebug` clean, `assembleRelease` grün. Kein Versions-Bump.

## #189 — Sektionen klappen wieder zu, Aufwärtspfeil, Mülleimer unten (2026-11-24, shipped)

- **Was:** Der Owner vermisste das RAW-Accordion aus #173 („wie HTML summary/details"), das #178 ersetzt hatte; der Promote-Pfeil (Material `publish`, Linie + Pfeil **nach unten**) zeigte für „Polished nach oben in RAW" in die falsche Richtung; der Mülleimer saß in Zone B (unter RAW) statt in der untersten Leiste unter Polished; Polished ließ sich gar nicht zuklappen.
- **Accordion:** beide Label-Zeilen sind wieder `<summary>` (Chevron `▾`/`▸` · Label · Copy-Button) mit einer einzeiligen, ellipsierten Vorschau (`*_preview`) im zugeklappten Zustand. Der Zustand lebt **einen Besuch lang** (nicht persistiert, nicht in `savedInstanceState`); `setSectionExpanded` wird nur durch einen Tap *geändert*, `updateChrome()` frischt Chevron/Vorschau nur nach dem Inhalt auf.
- **IME-Schutz (die eine neue Regel):** ein zugeklapptes Feld hat keinen Input-Connection — der Insert ginge verloren. Deshalb öffnet `onRecordingStarted()` RAW, ebenso `newEntry()` und der Eintritt (`onResume`, D15-Vertrag: Tastatur hoch beim Betreten).
- **Icon:** `ic_promote` ist jetzt `vertical_align_top` (Linie oben, Pfeil nach oben) — exakt das Spiegelbild des alten `publish`.
- **Zonen B und C sind identisch** (Owner-Entscheidung): `workbench_promote_{b,c}` + `workbench_clear_polished_{b,c}`, gleiche Ausrichtung; der Mülleimer steht damit im Bottom-Bar unter Polished.
- **Verification:** 1037 → **1043** Tests (`:app` 675 → 681), `lintDebug` clean (zwei echte Lint-Funde unterwegs behoben: `UseKtx` will `isVisible`, `RtlSymmetry` will `paddingStart` neben dem Chevron-`paddingEnd`), `assembleRelease` grün, pre-push. Kein Versions-Bump.
- **Tests:** `WorkbenchLayoutPolicyTest` invertiert (statt „Accordion ist weg" jetzt „beide Sektionen sind summary-artig und ihre Felder liegen darunter"), neuer Test „die beiden Aktionszeilen sind identisch" (SAX-Collector führt jetzt Eltern-Indizes, `childrenOf(id)`), `WorkbenchActivityTest` +5 (RAW zuklappen/aufklappen + Vorschau, Polished-Tab klappt nur Polished, leere Sektion ohne Vorschau, Aufnahmestart öffnet RAW, Mülleimer in Zone C). Kein Versions-Bump.

**#192 shipped 2026-11-23, amended the same day** (a pause belongs to one app — same app continues, another salvages; see DECISIONS): the owner's two follow-ups are in. (1) **One no-take bar at `0:00`**: `State.IDLE` renders the parked shape always — Send disabled, ↺ live as "New take", the timer visible and pinned to `0:00` — and a ↺ tap starts a take in fresh idle too (it used to require the park flag, i.e. a live control without an effect). **#201/#204 (2026-11-24) removed its stage line**: the bar is a plain pause at `0:00`, no sentence explains the ↺. (2) **A cancel only destroys what it can hand over**: `FragmentTranscriber.peek()` / `VoiceSessionController.salvageableText()` are non-destructive reads, and the foreign-app `FRESH_START` keeps a PAUSED take with buffered audio but no transcripts instead of cancelling it into silence (`pause cause=foreign-app kept=audio-without-transcripts pausedMs=…` in `ime-lifecycle.log`). **Device-verified by the owner on `f6de166c` and CLOSED 2026-11-24** — the whole pause matrix works (same app continues, another app salvages, X continues after minutes, hiding while RECORDING stops the mic, fresh `0:00` bar whose ↺ starts a take). One acceptance item was **replaced, not implemented**: the post-send bar need not be distinguishable from a paused one, because the owner never wanted that state (2026-11-24, answer "A") — since #201/#204 a bar with nothing buffered is a plain pause at `0:00` with no sentence, and the park flag only suppresses the auto-start.

**#191 shipped 2026-11-23** (device finding: on an incomplete dictation the four actions sat at the very bottom, so the owner paged 1/3 · 2/3 · 3/3 before finding Retry STT): they now sit directly under the when-line, and the banner is an accent bar under the header reading `<n> incomplete dictation(s) · <newest stamp> — tap to open`, still GONE at zero and still jumping to the newest leftover page. No automatic page change.

**#118 Phase C shipped and the issue closed 2026-11-23** (the rebind storm's UI churn): `service/RebindChurn` coalesces the four per-cycle works — the render (over a `UiSignature` of `state`/`postSendParked`/`llmForcedOff`), the notification text, the microphone FGS assert (now per instance, so one storm does not re-enter `startForeground`) and the breathing animation, whose cancel+recreate was the most visible churn (the phase jumped back on every cycle). Nothing about text insertion changed. Measured in the existing stream: every `onStartInputView` line in `ime-lifecycle.log` now ends in `churn=render:<r> fgs:<f> notify:<n> breath:<b>` and reports the interval that just ended, so an identical repeat reads all zeros. **#118 Phase B is no longer pending work: it is superseded by #190's terminal classification `MISMATCH` + before-window guard** (the raw-rescue half shipped in #186). Owner check: rotate while dictating and read one `churn=` line.

## #188 — incomplete dictations are pages of the Workbench ring (2026-11-22, shipped)

- **Was:** #185 kept the audio and gave it a screen — but that screen was a second list over the same question ("what is still waiting?"), reachable only through a banner, with its own rows, its own empty state and its own copy of the restore/share code. The ring and the leftovers were two places a dictation could be.
- **Merged ring (`ui/WorkbenchPage`, pure):** `WorkbenchPage` is `Stored(dictation)` or `Leftover(SessionSummary, hasAudio)`; `WorkbenchPages.merge` orders ascending by the page's last change — `updatedAtMs` for stored, `startedAtMs` for a leftover, an undated leftover LAST, ties by id/sessionId (total order) — so the last element is "newest", the direction `DictationStore.loadAll()` already had. No store schema change, no second source of truth: a page is a view over `DictationStore` (text) and `FragmentJournal` (audio).
- **A leftover page has no text.** Raw is empty, `isEnabled`/`isFocusable` false; `DictationTarget` is `NEW` there, so a delivered transcript APPENDS a dictation (the field cannot take focus, so the IME never commits into it). The empty hint reads "Not transcribed yet — Retry STT or start a new dictation".
- **The when-line (`ui/WorkbenchStamp`, pure):** `HH:mm` same local day, `EEE HH:mm` ≤ 7 local days, `d MMM` (+ `yyyy` when the year differs); local DATES decide the tier (a DST night stays one day), 24-hour time, names from the locale. A leftover continues the same line with `seconds · fragments · reason` (`workbench_leftover_detail` + `RecoveryReason`).
- **The four actions moved onto the page:** Retry STT (`RecoveryCoordinator.startManual`, seam `retryRunner` for the tests), Restore text, Share audio, Dismiss — enablement unchanged from `RecoveryActions.enabled(completed, hasAudio, busy, providerConfigured)`. `recovery/RecoveryRestore` (store → verify → journal delete, `Target` interface) and `recovery/RecoveryShare` (`files` + `intent`: SEND / SEND_MULTIPLE / `null`, read grant, authority `<pkg>.recovery`) are the extracted contracts, so the screen is not a second copy.
- **Retired:** the #185 screen, `activity_recovery.xml`, `item_recovery.xml`, its manifest entry, `ContrastMatrix.SCREEN_RECOVERY` and its 4 tests (each assertion carried into `WorkbenchActivityTest`). `RecoveryCoordinator.onFinished` has exactly ONE owner now; after a run whose session disappeared the Workbench selects the newest stored page (the "moved to the top" effect).
- **Banner:** `<n> incomplete dictation(s) · <stamp of the newest>`, GONE at 0, tap jumps to `WorkbenchPages.newestLeftoverIndex`. The auto-run and its pre-request Toast are unchanged.
- **Strings/help drift fixed en route:** the eight strings only the deleted screen used are gone; `docs/help.html` described "a list you open" — it now describes the page, Retry STT and the never-aged-away rule.
- **Tests:** 932 → **962** (`:app` 580 → 610: `WorkbenchPageTest` 6, `WorkbenchStampTest` 8, `RecoveryRestoreTest` 4, `RecoveryShareTest` 4, `WorkbenchActivityTest` +10, `WorkbenchRecoveryBannerTest` 2 → 3, minus the screen's 4). No version bump.
- **Not verified:** every device criterion (jump on a real screen, share to a real chooser, a restored text landing under the thumb) — owner checks in HANDOFF.md.


## #185 — the recovery UI: the leftovers become visible and actionable (2026-11-21, shipped)

- **Was:** #182 kept the audio, #183 classified the failure, #184 made a retry idempotent — but nothing in the app could SHOW an unfinished dictation, and the only notice was the one-shot IME Toast. The recovery contract existed on disk and had no user surface.
- **Session state in `session.json` (owner idea: a marker in the bundle):** `completedAtMs` (written by `stopAndTranscribe`'s success branch immediately before the existing delete — NOT reordered, #138 is load-bearing), `dismissedAtMs`/`dismissReason`. Unfinished = neither marker. A marker-less session whose records are ALL `DONE` also counts as completed — nothing is left to send, so the honest action is restore. `recoverableSessions()` returns both kinds (newest first) with count/duration/bytes and the failure class of the LOWEST incomplete fragment; a marker-only dir (crash before the first record) is debris and never listed.
- **Dismissal:** `markDismissed` writes the reason FIRST, then deletes every other file — the `session.json` tombstone stays (`no silent drops`). Tombstones are capped by COUNT (`MAX_TOMBSTONES` = 50, newest win) inside `prune` and never consume the 256-MB audio cap.
- **Re-run (`JournalReplay`, `:core`):** replays ONLY the fragments without a stored transcript, splices the stored `DONE` text in index order. Each request is the journal's own composed upload (byte-identical), the RECORDED prompt, `session_id`/`fragment_index` unchanged (the `attempt` counter restarts at 1 — the dedupe identity is the pair); echo trimmed by the newly extracted pure `EchoTrim` (the live worker delegates to it now) against the previous stored transcript, `LoopGuard` on a forced seam, the #117 400-without-prompt fallback. Stops at the FIRST failure (`markFailed` with class + HTTP code); every `DONE` flip is durable, so a cancelled run resumes. `beforeFragment` is a suspend gate.
- **Auto-recovery on Workbench entry (`RecoveryCoordinator`):** scan → banner (GONE at 0) → Toast BEFORE the first request → run. Only `TRANSIENT`/interrupted sessions are retried (`RecoveryReason.autoRetryable`); a dead token, a protocol problem or a rejected request stay for the list. One run at a time, one AUTO attempt per session per PROCESS (`autoAttempted`; no persisted backoff — a restart is a new chance), and the run yields at every fragment boundary while the controller is RECORDING/PROCESSING so the live path keeps the provider.
- **Result path:** STT text → `finishTranscription` with the CURRENT settings (raw/LLM/wrap) → append to `DictationStore` → verify → `markCompleted` → `deleteSession`. A failed polish stores the RAW text; a failed store keeps the journal. Never the other way round.
- **Screen (a separate pending-transcriptions screen — retired by #188):** rows(time · seconds · fragments · reason) with Re-run / Restore-text / Share / Dismiss; enablement from pure `ui/RecoveryActions`, reasons from `recovery/RecoveryReason`; dismissal asks via `AlertDialog`; the empty state has no dead UI. Platform Views only, theme attributes only, and the screen joined `ContrastMatrix` (`SCREEN_RECOVERY`).
- **Share (`recovery/RecoveryAudio`):** a WAV session becomes ONE reconstructed file (pre-rolls cut at 32 bytes/ms, `WavReader`/`WavWriter`) in `cacheDir/recovery-share/`; an OGG session shares its pieces (no decoder on device). New `FileProvider` (`<pkg>.recovery`, `res/xml/recovery_paths.xml`).
- **Tests:** 840 → **902** (`:core` 270: `EchoTrimTest` 10, `JournalReplayTest` 13, `FragmentJournalTest` +14; `:app` 577: `RecoveryActionsTest` 5, `RecoveryReasonTest` 4, `RecoveryAudioTest` 5, `RecoveryCoordinatorTest` 8, the screen's own 4, `WorkbenchRecoveryBannerTest` 2). No version bump.
- **Docs drift fixed en route:** `docs/help.html` still said Polished is editable (contradiction since #178) and called the polish button "Re-polish" — corrected in the same commit.
- **Not verified:** every device criterion (force-stop leftover, airplane-mode auto-recovery, share on a real chooser, tombstone across a restart) — claw has no device; owner checks in HANDOFF.md.

## #178 — the Workbench redesign (2026-11-20, shipped; children #179/#180/#181)

- **Store (#179):** `DictationStore.replaceRawWithPolished(id)` (raw = polished, the polished text stays, MRU bump only on a real change, `null` without polished text) and `clearPolished(id)` (polished = `null`, bump only on change). New pure `ui/WorkbenchActions.enabled(hasRaw, hasPolished, polishing, ringSize, onCompose)` → `Actions(polish, promote, clearPolished, copyRaw, copyPolished, prev, next, new)`; the Activity writes no enablement rule of its own.
- **Drawables (#181):** six new vectors `ic_arrow_left`, `ic_arrow_right`, `ic_add`, `ic_copy`, `ic_polish` (Material `auto_awesome`), `ic_promote` (Material `publish`); `ic_settings`/`ic_delete_outline` reused; no tint inside the drawable (`fillColor #FF000000` only), the tint comes from the layout.
- **Layout (#180):** icon header only (◀ · position label · ⚙ · ＋ · ▶), three action zones (A above Raw, B between Raw and Polished, C below Polished), two polish sites (`workbench_polish_a`/`_b`) sharing one per-visit language, `workbench_polished` as a read-only `TextView`, the #173 accordion machinery removed, `DictationTarget` reduced to `NEW`/`RAW_EDIT`, promote/clear only through the store.
- **Regression fixed in `1cf992c`:** with exactly one stored dictation both arrows were dead and the card was unreachable from the compose slot; now `prev/next = ringSize >= 1` on the compose slot and `>= 2` on a stored card (a one-entry wrap would be a self-loop).
- **Tests:** `WorkbenchActionsTest` new; store and layout tests adjusted. No version bump.

## #176 — the Workbench polishes only when asked (2026-11-20, shipped)

- **Trigger:** the owner's own flow ("dictated, sent, done, hide the keyboard with the system button") made the Workbench's automation look wrong: Auto LLM rewrote the Raw text on field-leave — the very text being redacted — and duplicated Re-polish as a second trigger with the state rule "once per field-leave, only while Polished is empty".
- **Removed:** `activity_workbench.xml` checkbox, `workbench_auto_llm` string, `SettingsStore.workbenchAutoLlm` + `WORKBENCH_AUTO_LLM_KEY` (no migration), `WorkbenchActivity`'s `autoLlmCheckbox`/`silenceAutoLlm`/`onAutoLlmChanged`, the `onFieldLeft` auto-polish block and the auto-polish after a delivered dictation.
- **Unchanged:** dictations are raw inside our own app (#168 gives the IME no LLM toggle there), `TranscriptionPipeline.polish` stays the only polish call and is driven by Re-polish with the per-dictation language, a raw edit discards the polished slot silently.
- **Tests:** four Auto-LLM tests deleted; `a delivery never polishes on its own — a raw edit empties the polished slot` replaces the old "with auto-llm off" branch test. Docs: help page, ARCHITECTURE workbench row, CONVENTIONS "only polish site" bullet, DOMAIN vocabulary via a new Re-polish row, plus the DECISIONS entry superseding #171 (D8) / #173 (decision 9).
- **Verification:** `test` + `lintDebug` + `assembleRelease` green; pre-push green. No version bump.

