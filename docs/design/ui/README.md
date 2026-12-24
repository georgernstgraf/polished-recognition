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

| Name | Rolle in der App (#314: System-Theme) | hell (Beispiel) | dunkel (Beispiel) |
|---|---|---|---|
| `theme-background` | `?android:attr/colorBackground` (Theme-Default) | `#F0F0F3` | `#191C1E` |
| `theme-linie` | Galerie-Rahmen (Mockup-eigen, keine App-Rolle) | `#E0D5BF` | `#4E463C` |
| `theme-text` | `?android:attr/textColorPrimary` | `#212121` | `#FFFFFF` |
| `theme-text-dezent` | `?android:attr/textColorSecondary` | `#4A4A4A` | `#C0C0C0` |
| `theme-text-grau` | `?android:attr/textColorTertiary` | `#666666` | `#A0A0A0` |
| `trennstrich` | `?android:attr/colorForeground` @ 30 % Alpha (#314 Q1) | `#4D191C1E` | `#4DF0F0F3` |

Das Abbild zeigt die Theme-Farben hell; ein dunkler Block gehört in das `:root` der css.sketch.
`launcher-gruen` (`pill_accent`) und `pill-text` (`pill_content`) sind mit #295 gelöscht:
die Leiste maskiert im Theme-Default (`theme-background` = `?android:attr/colorBackground`,
NICHT mehr im warmen `surface`; #302 Q4) und trägt `theme-text`
(`?android:attr/textColorPrimary`) als Schrift-/Icon-Farbe. Die Warm-Rollen
`surface`/`surface_card`/`card_outline` sind mit #314 aus dem Ressourcenbestand gelöscht;
die App kennt nur noch die Allow-Liste `recording_pulse_red` (der Linien-Rahmen ist die theme-abgeleitete Rolle `res/color/line.xml`, 30 % `colorForeground`; #333).

## CSS ↔ Android

Die css.sketch beschreibt die **wirksame** Wahrheit: die XML-Layouts UND das, was Kotlin
zur Laufzeit entscheidet.

| Skizze | Android |
|---|---|
| `display: flex; flex-direction: row/column` | `LinearLayout` horizontal/vertikal (Leisten: `ui/FlexRow`) |
| `flex-wrap: wrap` an `#raw_bar_one_pill` | `ui/FlexRow` (`app:flexWrap="true"`) + pure `ui/FlexRowPolicy.rows`/`positions` — Zeilenumbruch und `space-between` ohne neue Dependency (#295) |
| (entfallen) `#polished_bar_bottom` | #302: die untere Polished-Leiste ist gelöscht; alle Aktionen leben in `raw_bar_top` (`ui/RawBar`) |
| `flex: none; width/height: 48px` (`.bar-icon`/`.bar-field`) | feste 48-dp-Kinder (`WorkbenchIconButton`), `raw_bar_wrap` 48 dp, keine Gewichte; das Sprachfeld ist `wrap_content` mit `minWidth 56dp` (auf die verfügbare Breite geklemmt) (#295). Das geteilte Direct-Logo sitzt in einer 24-dp-Box (ohne Button-Padding, #296) |
| `#raw_bar_top` → `#raw_bar_one_pill` | äußerer vertikaler `LinearLayout` `raw_bar_top` (Maske `?android:attr/colorBackground`, zwei 2-dp-`?android:attr/colorForeground`-Linien (30 % Alpha, #314 Q1) oben/unten ohne Margin, Sticky-Ziel) mit **einer** Pille `raw_bar_one_pill` (`ui/FlexRow`, Padding 8/4 dp), deren flache Kinder in Skizzen-Reihenfolge stehen: `raw_bar_toggle` (nur Chevron, 32 dp, #303), `raw_bar_language`, `raw_bar_promote`, `raw_bar_polish`, `raw_bar_row_line` (Porträt-Zeilenumbruch, 1 dp `trennstrich`, Landschaft `GONE`, #303), `raw_bar_wrap`, `raw_bar_copy`, `bar_share_pick`, `bar_share_direct` (#302 Q1/Q3/Q4) |
| `flex: 1 1 0; min-width: 48px` | `0dp` + `layout_weight` in Kopfzeile/Leftover-Zeile; die **Leisten** tragen seit #295 keine Spalten/Gewichte mehr |
| `position: sticky; top: 0` | `ui/StickyBars` (`translationY`, `heldBars = 1`; die obere Leiste klebt über die ganze Seite `raw_bar_top` bis Unterkante `workbench_content`, #302 Q2); die Maske ist `?android:attr/colorBackground` (#302 Q4) |
| `max-height: calc(7lh + 16px)` / Sieben-Zeilen-Untergrenze | `WorkbenchPreviewPolicy.capPx` — sieben Zeilen plus Padding; #302 Q5: beide zugeklappt gleich wachsend bis zur natürlichen Texthöhe, eines offen gibt dem zugeklappten den Rest bis zur Fensterunterkante |
| (entfallen) Spacer | #302: `workbench_bottom_spacer` und die untere Leiste sind gelöscht |
| keine senkrechten Trennstriche | #296: `ui/RowDividerPainter` und `ui/DividedRow` sind gelöscht; zwischen den Leisten-Icons liegt kein Strich mehr. Der waagrechte `workbench_field_divider` bleibt |
| `height: 100vh; overflow-y: auto; padding: 16px` | `StableScrollView` + `fillViewport` + `workbench_content` 16 dp |
| `background: none` am Raw-Feld | `android:background="@null"` (#268) |
| `divider` (4 dp hoch, 8 dp Margin oben/unten, `background: trennstrich`) | `View` `workbench_field_divider` in `activity_workbench.xml` (`?android:attr/colorForeground` @ 30 % Alpha, #291/#314 Q1) |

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
