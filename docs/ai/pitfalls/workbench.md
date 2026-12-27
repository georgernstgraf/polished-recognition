---
type: Pitfalls
title: Pitfalls — Workbench
description: The Workbench store and its pages: instances, focus rules, and the dictation ring.
tags: [knowledge, pitfalls, workbench]
generated: { by: opencode/knowledge-persistence, at: 2026-12-19T11:31:44Z }
verified: { by: opencode/knowledge-persistence, at: 2026-12-19T11:31:44Z }
sources: ["#302", "#303"]
status: stable
---

# Pitfalls — Workbench

Moved out of `PITFALLS.md` in #206; entries are verbatim. New pitfalls in this area are appended here.

- **Ein `.json.tmp` ist keine ladbare Datei — und ein leerer `raw` ist kein Schaden (2026-12-27, #339).** Drei Fallen an derselben Datei: (1) `DictationStore` adressiert alles über `fileFor(id)` = `<id>.json`; ein still als `Stored` übernommener `<id>.json.tmp` wäre für `update()` (`null`), `pruneToSize()` (löscht `fileFor(it.id)`, nicht die `.tmp`) und `clear()` (löscht nur `*.json`) unerreichbar — deshalb bietet #339 den Temp-Rest nur als **Restore-Seite** an, und `restoreTemp` benennt zu `<id>.json` um (id aus dem JSON, `SAFE_ID`-Muster ohne Pfadtrenner, Ziel darf nicht existieren). (2) `read()` verwirft eine gültige JSON mit leerem `raw`, aber die App SCHREIBT diesen Zustand selbst (`persistRawDraft`/`commitEdits` → `updateRaw` ohne Leer-Prüfung): würde man sie als Schaden melden, erschiene nach dem Leeren des Raw-Felds bei jedem Prozessstart eine Schadensmeldung samt Toast. Schaden ist nur, was die App nie schreibt: Parse-Fehler, leere Datei, blanke `id`. (3) Der Toast „1 dictation could not be loaded“ ist ein **Prozess**-Einmal-Flag (`WorkbenchActivity.damagedNoticeShown`, `internal`) — Robolectric teilt die Klasse zwischen Tests, deshalb muss `@Before` es zurücksetzen; und `ToastTextPolicyTest` führt Toasts in `toastStrings` bzw. `toastPlurals` (Plurale nie in `toastStrings`).
- **Ein Vollbreiten-Kind bricht in `FlexRow` nur, wenn es als `match_parent` gemessen wird — und `centerInside` skaliert kleine Vektoren NICHT hoch (2026-12-19, #303).** (1) Die Porträt-Trennlinie `raw_bar_row_line` ist absichtlich ein `FlexRow`-Kind mit `layout_width="match_parent"`: `FlexRow.onMeasure` misst es bei `lp.width == MATCH_PARENT` mit `EXACTLY available`, sein `measuredWidth` ist also `== available`, und `FlexRowPolicy.rows()` schließt die laufende Zeile (`sum + available > available`) und öffnet danach eine neue — das Kind steht allein in seiner Zeile, ohne eigene Layout-Variante und ohne `dispatchDraw` (Verbot aus #296). In Landschaft ist es `GONE` (Breite 0 → übersprungen). Ein erneuter Umbau des `FlexRow`-Messpfads muss diesen Fall erhalten (`FlexRowPolicyTest`-Fall „Vollbreiten-Kind bricht vorher und nachher“). (2) `ic_chevron_down` hat eine intrinsic Größe von 24 dp; in einer 16-dp- oder 32-dp-Box mit `scaleType="centerInside"` bleibt der Glyph bei 16 bzw. 24 dp stehen. Die Verdopplung auf 32 dp sichtbare Größe braucht deshalb `fitCenter` — der Test pinnt es am Layout. (3) Die geöffnete Sprachliste braucht das Popup-Hintergrund-Padding zusätzlich zum Item-Padding, weil `ListPopupWindow` es um den Inhalt addiert (N1); sonst bricht der längste Eintrag um. (4) `requestFocus()` ohne `showSoftInput` fordert keine Tastatur an — das ist eine Geräte-Annahme (OEMs können anders reagieren; Fallback wäre den Fokus aus `openFromPreview` zu nehmen), kein bewiesener Vertrag.

- **Ein Deckel, der von der eigenen Layout-Position abhängt, muss ein FIXPUNKT sein — und `top` einer Vorschau ist SECTION-RELATIV (2026-12-12, #279).** Drei Fallen in einer Änderung: (1) Der neue Deckel der unteren Vorschau rechnet gegen den **Oberrand** der Vorschau und den freien Platz bis zur Pille — nimmt man statt des Oberrands die EIGENE HÖHE in die Formel, schaukelt sich der Deckel über die Layout-Pässe auf (jeder Pass ändert die Eingabe des nächsten). Der Oberrand löst das: er ist von der Höhe der Vorschau unabhängig, ein zweiter Pass reproduziert denselben Wert. (2) `workbench_polished_preview_scroll` ist ein Kind der SECTION, sein `top` ist also section-relativ — im Deckel gerechnet wäre er um Kopf + Stempel + Raw-Sektion zu KLEIN, der Deckel damit zu groß und die Pille genau das, was das Issue verbietet: rausgedrängt. Immer die PAGE-Koordinate (`pageTopOf(view)` bzw. `section.top + view.top`), so wie `pinBars` und `scrollRawToCaret` es tun. (3) `MaxHeightScrollView` liest `maxHeightPx <= 0` als **UNGEDECKELT** — ein auf 0 geklemmter Deckel (leeres Fenster, ungemessene Leiste) schaltet den Deckel ab und die Vorschau schießt auf volle Texthöhe. Deshalb Boden (`MIN_PREVIEW_LINES`), Guards (`scrollRoot.height > 0`, `barHeight > 0`) und eine Policy, die strukturell nie 0 zurückgibt. Dazu die Zuweisungsregel: nur bei echter Änderung schreiben (`if (… != cap)`) — und dann das `requestLayout`, das der Scroller braucht, weil er den Wert erst im `onMeasure` liest; ohne ihn bleibt der frische Deckel bis zum nächsten fremden Layout unsichtbar.

- **Android 11 Paketsichtbarkeit gilt auch fürs ICON — und ein `AdaptiveIconDrawable` kommt mit LEEREN Bounds (2026-12-10, #270, Befund 14).** Zwei Fallen in einer: (1) Ohne `<queries>`-Intent für `ACTION_SEND text/plain` ist ein Teilziel (Markor & co.) auf API 30+ UNSICHTBAR — `packageManager.getApplicationIcon(pkg)` wirft `NameNotFoundException`, der Loader-Catch macht still `null` daraus, und alle vier Direkt-Knöpfe zeigen ewig den Dummy, während der Chooser-Rückruf fröhlich feuert und die Keys schreibt (die Diagnose-Logs am opo: `component` gesetzt, `icon=null`). Auch der DIREKTE Komponenten-Start (`startActivity` mit expliziter Komponente) braucht diese Sichtbarkeit — derselbe Eintrag fixt beides. (2) Das zurückgegebene `AdaptiveIconDrawable` trägt `Rect(0,0-0,0)` — ImageView malt es trotzdem nur, wenn die Bounds gesetzt sind; der 32-dp-Pin in `SharePair.showTarget` („leer ODER größer als die Icon-Fläche" → `setBounds`) ist ALSO kein nur-Kosmetik-Schutz, sondern die RENDER-BEDINGUNG. Beide zusammen (`dd6d183`), Owner-Urteil: „passt super jetzt". Diagnosemuster: TEMP-`Log.i` an Receiver + Loader, EINE Teilung am Gerät, `logcat -d -s <tag>` — Robolectric sieht keine von beiden Fallen (injizierter Loader, keine Sichtbarkeitsdurchsetzung).

- **Änderst du einen GRUND, mess die Rollen neu, die AUF ihm sitzen — und bei einem blassen
  (transluzenten) Akzent auf dem KOMPOSIT (2026-12-10, #270).** Die Pillen wurden von Rot
  (`#D50000`, opak) auf blassgrün (`#1B5E20` @ 30 % Alpha) umgestellt; der Sand-Chip
  `logo_chip=#D8C9B2` war auf dem ROTEN Grund mit 3,37:1 sichtbar — auf dem grünen Komposit
  `#B1C2A8` sank er auf 1,16:1, unter den 1,3-Wahrnehmungs-Floor: der Chip war weg, und KEIN
  Test merkte es, weil der alte Test die Paare gegen die alten opaken Gründe pinnte. Zwei
  Regeln: (1) Nach jeder Grund-Änderung die darauf sitzenden Hintergrund-Rollen (Chips,
  Outlines, Stempel) GEGEN DEN NEUEN Grund nachmessen — die alten Quotienten sind Geschichte.
  (2) Ein transluzenter Akzent hat keinen ehrlichen Quotienten gegen sich selbst: die Paare
  werden auf `Contrast.compositeOver(fill, surface)` gerechnet (hell UND nacht), und der Test
  pinnt die Transparenz selbst als Design (Alpha < 0xFF), damit niemand sie „repariert".

- **Ein transluzenter Grund auf einer Z-gehobenen Klebefläche ist ein FENSTER — „blass"
  wird über die Farbrechnung, nie über echtes Alpha (2026-12-10, #270, Owner-Befund am opo;
  #295; #302: die Maske ist jetzt die Theme-Seitenfarbe auf der einen oberen Leiste).**
  Die 30-%-Alpha-Pille tat auf der Seite genau das Gewollte (blass, wie der Komposit) — aber
  die #266-Sticky-Leisten sind Maskierungsflächen: Z-gehoben über dem wegscrollenden Inhalt
  MÜSSEN sie decken, und mit echtem Alpha schien der Feldtext durch (der Owner sah seinen
  Diktat-Text durch beide gepinnten Leisten). Seit #295 ist das Grün ganz weg — seit #302
  trägt die eine obere Leiste `raw_bar_top` die OPAKE Theme-Seitenfarbe
  `?android:attr/colorBackground` (Root und Settings ohne eigenen Background), pixelidentisch
  zum Seitengrund, deckend über gescrolltem Inhalt; `SurfacePaletteContrastTest.assertWorkbenchMask`
  pinnt Opazität und Gleichheit mit dem Theme-Fensterhintergrund in hell und nacht als Vertrag.
  Bis #302 trugen beide Leistenwurzeln `@color/surface` (hell `#F2EDE3`, nacht `#26221D`). Ein
  zusätzliches Draw-Clip-Band zwischen den Leisten (`StickyBars.topBand/bottomBand` →
  `StableScrollView.setContentBand`) wurde am selben Tag noch ergänzt, aber am Abend wieder
  stillgelegt (Befund 12): die Leisten sind die Ränder des Bandes und Kinder des geclippten
  ScrollView, der Clip malte die Leisten selbst weg (tiefer Scroll = alle vier Leisten weg);
  mit opaken Leisten war das Band für den Inhalt ohnehin ein No-op — die Leisten SIND die Maske.

- **Die Flex-Zeilen-Arithmetik gehört in eine pure Policy — Robolectric misst keine Textbreiten
  (2026-12-17, #295).** `ui/FlexRow` misst seine Kinder und füttert `ui/FlexRowPolicy.rows()`
  (Zeilenpackung `sum + width <= available`, exakter Fit bleibt, ein zu breites Kind allein
  geklemmt) und `positions()`/`gaps()` (`space-between`, `F = available − sum`, `g = F / k`,
  `r = F % k`, Rest außen→innen, bei gerader Lückenzahl mit ungeradem Rest linke mittlere Lücke;
  `F < 0` klemmt die Lücken auf 0 und läuft rechts über). Ein Test „langer Sprachname bricht um"
  wäre gegen `Paint.measureText` (immer 18.0) ein Test der Konstante; die Anordnung wird nur
  numerisch gepinnt (`FlexRowPolicyTest`) und die Struktur am Layout (`WorkbenchLayoutPolicyTest`),
  die echte Textbreite beantwortet das Gerät. `GONE`/Breite-0-Kinder liefern 0 und zählen weder
  in einer Zeile noch als Lücke.

- **Der Canvas eines Kinder-`draw()` ist im INHALTSKoordinatenraum — der Parent wendet die
  eigene Scroll-Verschiebung des Kindes beim Zeichnen an; ein Clip in View-Koordinaten
  funktioniert nur bei scrollY = 0 (2026-12-10, #270: der Black-Screen-Fund, Befund 9).**
  Der Band-Clip des `StableScrollView` stand im View-Space; tief unten (scrollY 5891,
  Band 270..1146) war die Überlappung Viewport∩Clip im falschen Space leer — alles schwarz,
  die gepinnten Leisten eingeschlossen. Plattform-Wissen, unabhängig vom (seither
  stillgelegten) Band gültig: ein Rect, das in der eigenen View-Koordinate gemessen ist,
  muss am Draw um `+scrollY` in den Content-Space verschoben werden — der Pin dafür lebte in
  `WorkbenchStickyBarsTest` und ging mit dem Band; die Regel bleibt im Kopf, nicht im Test.

- **Ein Background-Disc auf einem SPALTEN-Knopf (0dp + weight) folgt der Spaltenbreite, nicht
  48 dp — er wird zum Oval (2026-12-10, #270, Befund 10).** Der Chip unter dem Direkt-Knopf
  war als Kreis entworfen (40 dp), aber in Spalten-Anordnung bekommt der Knopf `width=0dp
  weight=1` — der Disc-Background füllt dann die SPALTENBREITE und zeichnet sich als Oval
  (Owner: „elliptischer background"). Die Regel „scaleX/Y=1 + Background auf dem Bar-Knopf"
  rettet die Form nicht — sie war für die 48-dp-Box gedacht. Konsequenz in #270-revised: der
  Disc fliegt komplett (`app_icon_chip`/`logo_chip` gelöscht, der Knopf sitzt direkt auf dem
  Pillen-Grün). Wer je wieder einen bemalten Untergrund auf einem Leisten-Knopf braucht, muss
  ihn als `src`-Drawable (Innenabstand im Drawable) oder fest `<inset>` malen — nie als
  Background des Spaltenknopfs.

- **Eine Anordnung, die von der gemessenen BREITE abhängt, gehört ins `onMeasure` — ein Layout-Listener entscheidet einen Durchlauf zu spät (2026-12-10, #265).** Die Pille soll auf schmalen Geräten umbrechen, und `ui/RawBar` entschied das zuerst in einem `OnLayoutChangeListener`. Der feuert NACH dem Durchlauf, also zeichnete die erste Frame den XML-Default (zweizeilig, +48 dp) und erst die nächste die richtige Anordnung — gemessen am Renderer: Pille 58 px hoch mit horizontal plazierten Zeilen, obwohl die Orientierung schon vertikal war. Robolectric-Dumps zeigen genau diesen Zustand und verwirren die Diagnose (die Kinder-Bounds sind von VOR dem Flip). Lösung: der Hook `DividedRow.onMeasuredWidth` ruft die Entscheidung VOR `super.onMeasure`, damit die Parameter beim Messen der Kinder schon stimmen; der Layout-Listener bleibt nur für spätere Größenänderungen.

- **Die 1.5×-Glyph-Skalierung des `WorkbenchIconButton`-Styles skaliert AUCH den Hintergrund — eine Scheibe darauf wird von der 48-dp-Leiste beschnitten (2026-12-10, #264).** `android:scaleX/Y=1.5` auf dem Knopf vergrößert das ganze View-Rendering, nicht nur das Icon: ein 48-dp-Kreis als Hintergrund zeichnet 72 dp und `clipChildren` der Leiste schneidet ihn oben und unten ab — es bleibt ein abgerundetes Rechteck statt eines Kreises. Wer einen Hintergrund auf einem Bar-Knopf braucht, setzt für diesen Knopf `scaleX/Y=1` und legt die Größe über Innenabstand/`<inset>` fest (das Teilen-Paar: Chip 40 dp, Logo 32 dp); das Ripple wandert dann von `android:background` auf `android:foreground`, sonst ist es weg. **(#270-revised: der Chip ist gelöscht — der Fall existiert nicht mehr; die Mechanik-Regel „Skalierung greift auch den Background" bleibt gültig. Siehe auch den Spaltenbreiten-Fallstrick oben.)**

- **Eine Seite im Ring kann KEINEN Text haben — und darf deshalb auch keinen Focus bekommen (2026-11-22, #188).** Das Leftover-Blatt zeigt Raw leer; `DictationStore.read()` verwirft jeden Record mit leerem `raw`, und die IME committet nur in das FOKUSSIERTE Feld. Lässt man Raw fokussierbar, kann die IME hineinschreiben, `commitEdits()` findet keinen `currentId` — die Eingabe ist weg, ohne Fehler. Deshalb setzt `render()` für eine Leftover-Seite `isEnabled`/`isFocusable`/`isFocusableInTouchMode` false (in EINEM `rendering`-Block, sonst feuert der Focus-Verlust `onRawFieldLeft` und liefert den Seiteninhalt an die Zwischenablage), und `onRecordingStarted` entscheidet dort `NEW` statt `RAW_EDIT`. Zweite Falle: `isEnabled=false` nimmt dem Feld den Focus — der Wechsel zurück auf ein gespeichertes Diktat muss die Flags ZURÜCKSETZEN und `requestFocus()` nachziehen, sonst landet das nächste Diktat nirgends.

- **Ein Hintergrund ist auch der MESSGRUND des Kontrast-Audits (2026-12-10, #257).** `ThemeContrastAudit` löst den Grund eines Text-Views auf, indem es die Hintergründe den Baum hinaufgeht; `surface` als Grund ergibt andere Quotienten als `surface_card` (hell #F2EDE3 gegen #FBF7ED). Beim Entfernen der Inhalts-Karten (#257) fielen die zwei „None Yet"-Zeilen im OEM-Theme von 4.55 auf 4.48 — unter das 4.5-Gate, im gemessenen, aber nicht gegateten OEM-Lauf (das App-Theme misst 4.92 und besteht). Vor jedem „nur Optik"-Eingriff an einem Hintergrund die Reports (`app/build/contrast-report-*.txt`) lesen, nicht nur den grünen Test: der App-Theme-Gate ist der Vertrag, der OEM-Lauf die Frühwarnung vom Owner-Gerät. (abgelöst durch #333)

- **`DictationStore` hat drei Instanzen, und `@Synchronized` ist pro Instanz (2026-11-22, #188).** Die Workbench, der `RecoveryCoordinator` und jeder Test bauen ihr eigenes `DictationStore`-Objekt; das Lock schützt nur gegen Threads DERSELBEN Instanz. Ein Recovery-Lauf kann also parallel zu einem `append` der Workbench schreiben — deshalb wird nach jedem Eingriff NEU GELESEN (`store.loadAll()`), nie ein zwischengespeichertes `pages`/`dictations` weiterverwendet, und der FIFO-Cap gilt pro Schreibvorgang: eine wiederhergestellte Transkription kann ein altes Diktat verdrängen (der Store-Vertrag, kein Bug).


**Also stored elsewhere** (ambiguous placement, cross-referenced per #206):
- [session-lifecycle.md](session-lifecycle.md) — „**`onFinished` im `RecoveryCoordinator` ist EIN Slot — zwei Besitzer heißt ein stummer Screen (2026-11-22, #188).** #185 hatte die Workbench UND den Recovery-Screen als Setter; wer zuletzt `onResume` hatte, bekam das Outcome, der andere zeigte stillschweigend nichts. Seit #188 gibt es nur noch die Workbench. Wer je einen zweiten Setter braucht, braucht zuerst einen Event-Bus, keinen zweiten Slot; `onPause` MUSS den Slot auf `null` setzen, sonst schreibt ein fertiger Lauf in eine zerstörte Activity."
