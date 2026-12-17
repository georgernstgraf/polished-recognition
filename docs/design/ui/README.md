# UI-Abbilder

Das HTML hier ist die **Absicht**, der Code in `app/src/main/res/layout/` ist die **Wahrheit**.
`index.html` ist die Galerie mit der Legende und verlinkt die geprüften Abbilder.
Der Owner editiert die Dateien und zeigt auf einen Block; der Agent übersetzt ihn ins Layout.

## Die Workbench-Dateien

| Datei | Rolle |
|---|---|
| `workbench.html.sketch` | **Struktur** — der Elementbaum, nur `id`/`class` |
| `workbench.css.sketch` | **Layout und Farbe** — reine CSS-Regeln: `:root`, die Zustandsregeln und je Element eine Regel (Selektor = Element aus `workbench.html.sketch`) |
| `workbench.html` | das **Abbild** — aus den beiden Skizzen abgeleitet, im Browser sichtbar, in der Galerie |
| `ime.html` | Tastatur-Abbild (Pseudo-HTML mit Blocknummern I1–I3) |

## Skizzen-Konvention

- Vokabular: `screen · bar · pill · icon · pos · field · preview · note · stamp · leftover · scroll · spacer · divider`.
- **`id`** = das `android:id`, das auf der Seite EINMAL existiert.
- **`class`** = das `android:id` einer Include-Kopie, die MEHRFACH existiert (Modul-Regel #250/#251:
  das Teilen-Paar `bar_share_pick`/`bar_share_direct`, 2× — Raw oben, Polished unten) — oder eine
  Anmerkung des Owners. Ein einmaliges `android:id` trägt immer `id`, nie `class`.
- **Farben sind nackte sprechende Namen** (`background: launcher-gruen`), definiert im `:root` der
  css.sketch. Eine im Code noch fehlende id/class ist erlaubt: Der Agent schlägt den Namen vor.
- **Zustände sind Klassen auf `screen`:** `leer` · `leftover` · `roh-text` · `poliert-text` ·
  `roh-offen` · `poliert-offen`.
- **Die css.sketch ist reines CSS** — kein HTML-Baum, keine Texte; die Struktur lebt allein in
  der html.sketch. Selektoren sind `#id`, sonst `.class`, sonst der Tag.
- **Was vom Zustand abhängt, steht im Kopf der css.sketch, nie im Element-Block** — eine
  Element-Regel überstimmt jede Zustandsregel (diese Lehre kam aus dem ersten Rendern des Abbilds).
- Keine Kommentare im Baum, kein CSS in der html.sketch. `.sketch` liegt außerhalb von Galerie und
  Checker (`check-ui-mockup.py` liest nur `*.html`).

## Farben: Name ↔ Rolle

| Name | Rolle in `colors.xml` | hell | dunkel (`values-night/`) |
|---|---|---|---|
| `theme-background` | `surface` | `#F2EDE3` | `#26221D` |
| `theme-linie` | `card_outline` | `#E0D5BF` | `#4E463C` |
| `launcher-gruen` | `pill_accent` | `#B1C2A8` | `#23341E` |
| `pill-text` | `pill_content` | `#404040` | `#C0C0C0` |
| `theme-text` | `textColorPrimary` | `#212121` | `#FFFFFF` |
| `theme-text-dezent` | `textColorSecondary` | `#4A4A4A` | `#C0C0C0` |
| `theme-text-grau` | `textColorTertiary` | `#666666` | `#A0A0A0` |
| `trennstrich` | `recording_divider` | `#4D000000` | `#4DFFFFFF` |

Das Abbild zeigt die Palette hell; ein dunkler Block gehört in das `:root` der css.sketch.

## CSS ↔ Android

Die css.sketch beschreibt die **wirksame** Wahrheit: die XML-Layouts UND das, was Kotlin
zur Laufzeit entscheidet.

| Skizze | Android |
|---|---|
| `display: flex; flex-direction: row/column` | `LinearLayout` horizontal/vertikal |
| `flex-wrap: wrap` an den Raw-Leisten | `ui/RawBar` + `WorkbenchBarPolicy.twoRows` — zwei Zeilen sind der Default, eine, wenn es passt |
| `flex: 999 1 148px` am Leisten-Kopf | der Kopf nimmt den Rest; 148 px = 48 Zugang + 56 Sprach-Boden + 44 Umbruch |
| `flex: 1 1 0; min-width: 48px` | `0dp` + `layout_weight`, 48-dp-Ziel (`WorkbenchIconButton`) |
| `position: sticky; top/bottom: 0` | `ui/StickyBars` (`translationY`, nur innerhalb des Feldbereichs) |
| `max-height: calc(7lh + 16px)` | `WorkbenchPreviewPolicy.capPx` — sieben Zeilen plus Padding |
| `flex: 1 1 auto; min-height: calc(2lh + 16px)` | `WorkbenchPreviewPolicy.bottomPreviewCapPx` (#279), nur beide zugeklappt |
| `flex: 1 1 0` am Spacer | `0dp` + `weight=1` (#266) |
| `border-left: 1px solid trennstrich` | `ui/DividedRow` — 1 dp breit, 20 dp hoch, mittig; das Abbild zeichnet den Strich so |
| `height: 100vh; overflow-y: auto; padding: 16px` | `StableScrollView` + `fillViewport` + `workbench_content` 16 dp |
| `background: none` am Raw-Feld | `android:background="@null"` (#268) |
| `divider` (4 dp hoch, 8 dp Margin oben/unten, `background: trennstrich`) | `View` `workbench_field_divider` in `activity_workbench.xml` (`@color/recording_divider`, #291) |

## Das Abbild ableiten

`workbench.html` wird nicht von Hand gepflegt. Bei einer Änderung an einer Skizze wird es neu
abgeleitet: derselbe Baum, `data-id` je Block (die `id`, sonst die `class`) für den Checker, nackte
Farbnamen als `var(--name)`. Dazu kommen nur Browser-Grundlagen (Pseudo-Elemente sind dort inline:
`display: block`, 20-px-Glyphen, ein 360-px-Rahmen) und die exakte Form des Trennstrichs.

## Galerie und Prüfung

Geprüft wird die **Menge der Galerie** (`<nav class="tiles">` in `index.html`), nicht das
Verzeichnis: jedes `data-id` einer verlinkten Seite muss als `android:id` existieren
(`scripts/check-ui-mockup.py`, läuft im pre-push). Ein neues kanonisches Abbild wird dort
eingetragen, eine Skizze nie.
