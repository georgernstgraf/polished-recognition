---
type: Pitfalls
title: Pitfalls — Workbench
description: The Workbench store and its pages: instances, focus rules, and the dictation ring.
tags: [knowledge, pitfalls, workbench]
generated: { by: opencode/knowledge-persistence, at: 2026-12-10T12:00:00Z }
status: stable
---

# Pitfalls — Workbench

Moved out of `PITFALLS.md` in #206; entries are verbatim. New pitfalls in this area are appended here.

- **Eine Anordnung, die von der gemessenen BREITE abhängt, gehört ins `onMeasure` — ein Layout-Listener entscheidet einen Durchlauf zu spät (2026-12-10, #265).** Die Pille soll auf schmalen Geräten umbrechen, und `ui/RawBar` entschied das zuerst in einem `OnLayoutChangeListener`. Der feuert NACH dem Durchlauf, also zeichnete die erste Frame den XML-Default (zweizeilig, +48 dp) und erst die nächste die richtige Anordnung — gemessen am Renderer: Pille 58 px hoch mit horizontal plazierten Zeilen, obwohl die Orientierung schon vertikal war. Robolectric-Dumps zeigen genau diesen Zustand und verwirren die Diagnose (die Kinder-Bounds sind von VOR dem Flip). Lösung: der Hook `DividedRow.onMeasuredWidth` ruft die Entscheidung VOR `super.onMeasure`, damit die Parameter beim Messen der Kinder schon stimmen; der Layout-Listener bleibt nur für spätere Größenänderungen.

- **Die 1.5×-Glyph-Skalierung des `WorkbenchIconButton`-Styles skaliert AUCH den Hintergrund — eine Scheibe darauf wird von der 48-dp-Leiste beschnitten (2026-12-10, #264).** `android:scaleX/Y=1.5` auf dem Knopf vergrößert das ganze View-Rendering, nicht nur das Icon: ein 48-dp-Kreis als Hintergrund zeichnet 72 dp und `clipChildren` der Leiste schneidet ihn oben und unten ab — es bleibt ein abgerundetes Rechteck statt eines Kreises. Wer einen Hintergrund auf einem Bar-Knopf braucht, setzt für diesen Knopf `scaleX/Y=1` und legt die Größe über Innenabstand/`<inset>` fest (das Teilen-Paar: Chip 40 dp, Logo 32 dp); das Ripple wandert dann von `android:background` auf `android:foreground`, sonst ist es weg.

- **Eine Seite im Ring kann KEINEN Text haben — und darf deshalb auch keinen Focus bekommen (2026-11-22, #188).** Das Leftover-Blatt zeigt Raw leer; `DictationStore.read()` verwirft jeden Record mit leerem `raw`, und die IME committet nur in das FOKUSSIERTE Feld. Lässt man Raw fokussierbar, kann die IME hineinschreiben, `commitEdits()` findet keinen `currentId` — die Eingabe ist weg, ohne Fehler. Deshalb setzt `render()` für eine Leftover-Seite `isEnabled`/`isFocusable`/`isFocusableInTouchMode` false (in EINEM `rendering`-Block, sonst feuert der Focus-Verlust `onRawFieldLeft` und liefert den Seiteninhalt an die Zwischenablage), und `onRecordingStarted` entscheidet dort `NEW` statt `RAW_EDIT`. Zweite Falle: `isEnabled=false` nimmt dem Feld den Focus — der Wechsel zurück auf ein gespeichertes Diktat muss die Flags ZURÜCKSETZEN und `requestFocus()` nachziehen, sonst landet das nächste Diktat nirgends.

- **Ein Hintergrund ist auch der MESSGRUND des Kontrast-Audits (2026-12-10, #257).** `ThemeContrastAudit` löst den Grund eines Text-Views auf, indem es die Hintergründe den Baum hinaufgeht; `surface` als Grund ergibt andere Quotienten als `surface_card` (hell #F2EDE3 gegen #FBF7ED). Beim Entfernen der Inhalts-Karten (#257) fielen die zwei „None Yet"-Zeilen im OEM-Theme von 4.55 auf 4.48 — unter das 4.5-Gate, im gemessenen, aber nicht gegateten OEM-Lauf (das App-Theme misst 4.92 und besteht). Vor jedem „nur Optik"-Eingriff an einem Hintergrund die Reports (`app/build/contrast-report-*.txt`) lesen, nicht nur den grünen Test: der App-Theme-Gate ist der Vertrag, der OEM-Lauf die Frühwarnung vom Owner-Gerät.

- **`DictationStore` hat drei Instanzen, und `@Synchronized` ist pro Instanz (2026-11-22, #188).** Die Workbench, der `RecoveryCoordinator` und jeder Test bauen ihr eigenes `DictationStore`-Objekt; das Lock schützt nur gegen Threads DERSELBEN Instanz. Ein Recovery-Lauf kann also parallel zu einem `append` der Workbench schreiben — deshalb wird nach jedem Eingriff NEU GELESEN (`store.loadAll()`), nie ein zwischengespeichertes `pages`/`dictations` weiterverwendet, und der FIFO-Cap gilt pro Schreibvorgang: eine wiederhergestellte Transkription kann ein altes Diktat verdrängen (der Store-Vertrag, kein Bug).


**Also stored elsewhere** (ambiguous placement, cross-referenced per #206):
- [session-lifecycle.md](session-lifecycle.md) — „**`onFinished` im `RecoveryCoordinator` ist EIN Slot — zwei Besitzer heißt ein stummer Screen (2026-11-22, #188).** #185 hatte die Workbench UND den Recovery-Screen als Setter; wer zuletzt `onResume` hatte, bekam das Outcome, der andere zeigte stillschweigend nichts. Seit #188 gibt es nur noch die Workbench. Wer je einen zweiten Setter braucht, braucht zuerst einen Event-Bus, keinen zweiten Slot; `onPause` MUSS den Slot auf `null` setzen, sonst schreibt ein fertiger Lauf in eine zerstörte Activity."
