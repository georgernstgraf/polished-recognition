# UI-Abbilder

Das HTML hier ist die **Absicht**, der Code in `app/src/main/res/layout/` ist die **Wahrheit**.
`workbench.html` zeigt die Workbench, `ime.html` die Tastatur, `index.html` ist die Galerie mit der Legende.
Der Owner editiert die Dateien und zeigt auf einen Block; der Agent übersetzt daraus ins Layout.
Jedes `data-id` muss als `android:id` existieren (Prüfung: `scripts/check-ui-mockup.py` im pre-push); die Nummern erscheinen nur unter `<screen class="outline">`.

Seit #288 steht die Workbench auf **drei** Leisten (Raw oben, eine Naht-Leiste, Polished unten),
und das Polished-Feld klappt per **Tipp auf seinen Text** statt über einen Schalter.

Geprüft wird die **Menge der Galerie** (`<nav class="tiles">` in `index.html`), nicht das
Verzeichnis: was hier als Kachel steht, muss als Datei existieren und id-geprüft werden;
eine Skizze wird nie eingetragen.

**`workbench-overview.sketch` ist das Strukturdokument des Owners** (seit 2026-12-13;
die alte Skizze `workbench-georg.html` ist an dem Tag gelöscht — Git `c32e1b5` bewahrt
sie): die Datei, in der der Owner seine Struktur-Ideen an die Agents kommuniziert. Kein
CSS, keine Kommentare — nur der Elementbaum der Workbench-Seite (Basislinie = der
IST-Zustand von `activity_workbench.xml`; eine Idee ist als Unterschied dazu lesbar).
Sprechende Tags wie im kanonischen Abbild: `screen · bar · pill · icon · pos · field ·
preview · note · stamp · leftover · scroll · spacer`. Attribut-Konvention statt
`data-id`:
- **`id`** = das `android:id`, das auf der Seite EINMAL existiert;
- **`class`** = das `android:id` einer Include-Kopie, die MEHRFACH existiert
  (Modul-Regel #250/#251: `raw_bar_head`/`raw_bar_actions` 2×, das Share-Paar 3×) —
  oder eine Owner-Anmerkung.

Eine hier neu erfundene id/class darf im Code noch fehlen: der Agent schlägt den
echten Namen vor oder legt ihn an. Die Endung `.sketch` hält die Datei außerhalb der
Galerie UND des Checkers (der prüft ohnehin nur `*.html`); das Aussehen abbildet
weiterhin `workbench.html`.
