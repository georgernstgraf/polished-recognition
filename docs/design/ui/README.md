# UI-Abbilder

Das HTML hier ist die **Absicht**, der Code in `app/src/main/res/layout/` ist die **Wahrheit**.
`workbench.html` zeigt die Workbench, `ime.html` die Tastatur, `index.html` ist die Galerie mit der Legende.
Der Owner editiert die Dateien und zeigt auf einen Block; der Agent übersetzt daraus ins Layout.
Jedes `data-id` muss als `android:id` existieren (Prüfung: `scripts/check-ui-mockup.py` im pre-push); die Nummern erscheinen nur unter `<screen class="outline">`.

Seit #288 steht die Workbench auf **drei** Leisten (Raw oben, eine Naht-Leiste, Polished unten),
und das Polished-Feld klappt per **Tipp auf seinen Text** statt über einen Schalter.

Geprüft wird die **Menge der Galerie** (`<nav class="tiles">` in `index.html`), nicht das
Verzeichnis: `workbench-georg.html` und `workbench-overview.html` sind **Owner-Skizzen**
(versioniert seit `c32e1b5`), frei formuliert und bewusst **nicht** id-geprüft, weil sie nicht in
der Galerie stehen. Ein neues kanonisches Abbild wird dort eingetragen, eine Skizze nicht.
