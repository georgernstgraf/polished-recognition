# UI mockups

The HTML here is the **intent**, the code in `app/src/main/res/layout/` is the **truth**.
`index.html` is the gallery with the legend and links the checked mockups.
The owner edits the files and points at a block; the agent translates it into the layout.

## The Workbench files

| File | Role |
|---|---|
| `workbench.html.sketch` | **Structure** — the element tree, only `id`/`class` |
| `workbench.css.sketch` | **Layout and colour** — pure CSS rules: `:root`, the state rules and one rule per element (selector = element from `workbench.html.sketch`) |
| `workbench.html` | the **mockup** — derived from the two sketches, visible in the browser, in the gallery |
| `ime.html` | keyboard mockup (pseudo-HTML with block numbers I1–I3) |
| `debugging.html` | Settings overview and Debugging screen mockup (pseudo-HTML: five category buttons, automatic fragment size and search window panel, learned STT parameters and last test result panel, evidence-retention slider with the file-manager button for the session folder, preview-only seam-markers switch with its hint, Logs section with the aggregated log lines) |
| `providers.html` | Providers &amp; Tokens mockup (pseudo-HTML: the STT section with Validate &amp; Fetch Models, the Test STT button, its missing-configuration hint and the stored result area) |

## Sketch convention

- Vocabulary: `screen · bar · pill · icon · pos · field · preview · note · stamp · leftover · scroll · spacer · divider`.
- **`id`** = the `android:id` that exists ONCE on the page.
- **`class`** = the `android:id` of an include copy that exists MULTIPLE times (module rule #250/#251:
  the share pair `bar_share_pick`/`bar_share_direct`, 2× — raw on top, polished below) — or a
  note by the owner. A one-off `android:id` always carries `id`, never `class`.
- **Colours are bare descriptive names** (`background: launcher-gruen`), defined in the `:root` of the
  css.sketch. An id/class that is still missing in the code is allowed: the agent proposes the name.
- **States are classes on `screen`:** `leer` · `leftover` · `roh-text` · `poliert-text` ·
  `roh-offen` · `poliert-offen`.
- **The css.sketch is pure CSS** — no HTML tree, no texts; the structure lives solely in
  the html.sketch. Selectors are `#id`, otherwise `.class`, otherwise the tag.
- **Everything that depends on state lives in the head of the css.sketch, never in the element block** — an
  element rule overrides every state rule (this lesson came from the first render of the mockup).
- No comments in the tree, no CSS in the html.sketch. `.sketch` lives outside the gallery and
  the checker (`check-ui-mockup.py` only reads `*.html`).

## Colours: Name ↔ Role

| Name | Role in the app (#314: system theme) | light (example) | dark (example) |
|---|---|---|---|
| `theme-background` | `?android:attr/colorBackground` (theme default) | `#F0F0F3` | `#191C1E` |
| `theme-linie` | Gallery frame (mockup-specific, no app role) | `#E0D5BF` | `#4E463C` |
| `theme-text` | `?android:attr/textColorPrimary` | `#212121` | `#FFFFFF` |
| `theme-text-dezent` | `?android:attr/textColorSecondary` | `#4A4A4A` | `#C0C0C0` |
| `theme-text-grau` | `?android:attr/textColorTertiary` | `#666666` | `#A0A0A0` |
| `trennstrich` | `?android:attr/colorForeground` @ 30 % alpha (#314 Q1) | `#4D191C1E` | `#4DF0F0F3` |

The mockup shows the theme colours in light mode; a dark block belongs in the `:root` of the css.sketch.
`launcher-gruen` (`pill_accent`) and `pill-text` (`pill_content`) were deleted with #295:
the bar masks in the theme default (`theme-background` = `?android:attr/colorBackground`,
NOT the warm `surface` anymore; #302 Q4) and carries `theme-text`
(`?android:attr/textColorPrimary`) as text/icon colour. The warm roles
`surface`/`surface_card`/`card_outline` were deleted from the resource inventory with #314;
the app only knows the allow-list `recording_pulse_red` (the line frame is the theme-derived role `res/color/line.xml`, 30 % `colorForeground`; #333).

## CSS ↔ Android

The css.sketch describes the **effective** truth: the XML layouts AND what Kotlin
decides at runtime.

| Sketch | Android |
|---|---|
| `display: flex; flex-direction: row/column` | `LinearLayout` horizontal/vertical (bars: `ui/FlexRow`) |
| `flex-wrap: wrap` on `#raw_bar_one_pill` | `ui/FlexRow` (`app:flexWrap="true"`) + pure `ui/FlexRowPolicy.rows`/`positions` — line wrap and `space-between` without a new dependency (#295) |
| (removed) `#polished_bar_bottom` | #302: the lower Polished bar is deleted; all actions live in `raw_bar_top` (`ui/RawBar`) |
| `flex: none; width/height: 48px` (`.bar-icon`/`.bar-field`) | fixed 48 dp children (`WorkbenchIconButton`), `raw_bar_wrap` 48 dp, no weights; the language field is `wrap_content` with `minWidth 56dp` (clamped to the available width) (#295). The shared direct logo sits in a 24 dp box (no button padding, #296) |
| `#raw_bar_top` → `#raw_bar_one_pill` | outer vertical `LinearLayout` `raw_bar_top` (mask `?android:attr/colorBackground`, two 2 dp `?android:attr/colorForeground` lines (30 % alpha, #314 Q1) top/bottom without margin, sticky target) with **one** pill `raw_bar_one_pill` (`ui/FlexRow`, padding 8/4 dp), whose flat children stand in sketch order: `raw_bar_toggle` (chevron only, 32 dp, #303), `raw_bar_language`, `raw_bar_promote`, `raw_bar_polish`, `raw_bar_row_line` (portrait line wrap, 1 dp `trennstrich`, landscape `GONE`, #303), `raw_bar_wrap`, `raw_bar_copy`, `bar_share_pick`, `bar_share_direct` (#302 Q1/Q3/Q4) |
| `flex: 1 1 0; min-width: 48px` | `0dp` + `layout_weight` in the header/leftover row; the **bars** no longer carry columns/weights since #295 |
| `position: sticky; top: 0` | `ui/StickyBars` (`translationY`, `heldBars = 1`; the top bar sticks over the whole page `raw_bar_top` down to the bottom edge of `workbench_content`, #302 Q2); the mask is `?android:attr/colorBackground` (#302 Q4) |
| `max-height: calc(7lh + 16px)` / seven-line lower bound | `WorkbenchPreviewPolicy.capPx` — seven lines plus padding; #302 Q5: when both are collapsed, they grow equally up to the natural text height; when one is open, the collapsed one gets the rest down to the window edge |
| (removed) spacer | #302: `workbench_bottom_spacer` and the lower bar are deleted |
| no vertical dividers | #296: `ui/RowDividerPainter` and `ui/DividedRow` are deleted; there is no line between the bar icons anymore. The horizontal `workbench_field_divider` remains |
| `height: 100vh; overflow-y: auto; padding: 16px` | `StableScrollView` + `fillViewport` + `workbench_content` 16 dp |
| `background: none` on the Raw field | `android:background="@null"` (#268) |
| `divider` (4 dp high, 8 dp margin top/bottom, `background: trennstrich`) | `View` `workbench_field_divider` in `activity_workbench.xml` (`?android:attr/colorForeground` @ 30 % alpha, #291/#314 Q1) |

## Deriving the mockup

`workbench.html` is not maintained by hand. When a sketch changes it is derived anew:
the same tree, `data-id` per block (the `id`, otherwise the `class`) for the checker, bare
colour names as `var(--name)`. On top of that come only browser basics (pseudo-elements are inline there:
`display: block`, 20 px glyphs, a 360 px frame) and the exact shape of the divider line.

## Gallery and check

What is checked is the **set of the gallery** (`<nav class="tiles">` in `index.html`), not the
directory: every `data-id` of a linked page must exist as an `android:id`
(`scripts/check-ui-mockup.py`, runs in pre-push). A new canonical mockup is entered there,
a sketch never.
