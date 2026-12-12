# UI-Abbilder

Das HTML hier ist die **Absicht**, der Code in `app/src/main/res/layout/` ist die **Wahrheit**.
`workbench.html` zeigt die Workbench, `ime.html` die Tastatur, `index.html` ist die Galerie mit der Legende.
Der Owner editiert die Dateien und zeigt auf einen Block; der Agent übersetzt daraus ins Layout.
Jedes `data-id` muss als `android:id` existieren (Prüfung: `scripts/check-ui-mockup.py` im pre-push); die Nummern erscheinen nur unter `<screen class="outline">`.
