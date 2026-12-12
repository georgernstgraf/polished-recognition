# UI-Abbilder

Das HTML hier ist die **Absicht**, der Code in `app/src/main/res/layout/` ist die **Wahrheit**.
Der Owner editiert die Dateien selbst und zeigt auf einen Block; der Agent übersetzt daraus.
`workbench.html` zeigt die Workbench, `ime.html` die Tastatur, `index.html` ist die Galerie mit der Legende.
Jedes `data-id` muss als `android:id` existieren — `scripts/check-ui-mockup.py` prüft das vor jedem Push.
Die Blocknummern erscheinen nur unter `<screen class="outline">`; nimm die Klasse weg, und das Bild ist nackt.
