# IME workbench button icon (#282, #283)

Design reference for the icon of the IME top-row button that replaced the
settings gear. A tap opens the Workbench (and moves a running take there); the
long-press shows the #88 hint toast (`ime_workbench_hint`, #286) like the
bottom row — the #107 Help route is dissolved for this button; Help lives in
Settings → About.

## Where the icon is used

- Active drawable: `app/src/main/res/drawable/ic_workbench.xml` (**variant
  tools**, the owner-supplied wrench/tools glyph from SVG Repo, normalised to
  24 dp / 24 viewport, #306 2026-12-19; before it table since the #295 design
  decision 2026-12-17, C since #283 2026-12-12, A before that — see "The
  choice" below)
- Wired in: `app/src/main/res/layout/ime_voice_input.xml`
  (`ime_workbench_button`, 36 dp, `scaleType="centerInside"`, tinted by
  `?android:attr/textColorPrimary` (#314))
- The drawable itself keeps `fillColor #FF000000`; the tint comes from the
  usage site — the `ic_settings.xml` convention it replaces.

## What was asked

**Round 1 (#282).** Four variants of ONE metaphor family — *workbench*, *note
stack*, *filing tray*, *window panel* — each a **solid silhouette** in **one
fill colour**, plus one **contour variant** as the fallback. Framework: 24 dp /
24 viewport, legible at 24 dp (the button is 36 dp, `centerInside` — the glyph
stays 24 dp), no `<ellipse>`/`<rect>`, no hairline thinner than 1.5 units, no
gradient, no second layer. Owner decisions Q5/Q6 (2026-12-12): **no image-model
run** (`recraft-v4.1-vector` costs were declined); the SVG code comes from the
non-US text-model lane only.

**Round 2 (#283).** The five round-1 variants read as five members of one
paper family, so the owner asked for **nine variants in three families** — F
crossed tools, G bench vise, H workbench from the side — with **three different
constructions inside each family** (not three stroke weights of one shape). Same
framework, plus: round forms as arc segments, the confusion check against send,
pause, trash, backspace, the keyboard X, the old gear and a share glyph.

## Origin

- **Lane:** agent-written vector code, no image generation. Model: DeepSeek
  V4.1 Flash (`opencode-go`), permitted by the CONVENTIONS "Modell-Regel"
  (DeepSeek/GLM/Qwen allowed, no US models).
- **Date:** 2026-12-12 (round 1 and round 2 on the same day).
- **Prompt (condensed, the binding brief, round 1):** "Design five 24×24
  monochrome IME-icon variants for a Workbench button: four filled silhouettes
  of one family (workbench, note stack, filing tray, window panel) plus one
  contour twin as fallback. One fill colour `#000000`, no `<rect>`/`<ellipse>`,
  solid shapes at least 1.5 units thick, 24 dp / 24 viewport, tintable, legible
  as a silhouette at 24 dp, clearly distinct from the send arrow, the pause
  bars, the trash can, backspace, the keyboard X and the old gear — and not
  readable as a share glyph. The Workbench is a stack of dictation pages, so
  prefer the stack metaphor."
- **Prompt (condensed, round 2):** "Nine variants in three families, three
  different constructions each — F: hammer + wrench crossed diagonally (solid),
  wrench + pliers crossed flatter (solid), hammer + wrench as a 1.6 contour;
  G: vise from the front with open jaws and the spindle/tommy bar, vise from
  the front with closed jaws (compact, almost rectangular), vise from the side
  with a horizontal spindle and a standing tommy bar; H: workbench from the
  side with a wide top, two legs and a cross brace, a narrow top with one leg
  pair and a hammer lying on it, a carcass with two drawer fronts and two
  handles."
- Hand-drawn from those briefs; nothing was copied from a stock icon set.

## Variants

| File | Family | Metaphor | Construction |
|------|--------|----------|--------------|
| `variant-a.svg` / `ic_workbench-variant-a.xml` | round 1 · A | **note stack** (shipped) | a page with two ruled lines over two wider sheets, 1.5-unit gaps |
| `variant-b.svg` / `ic_workbench-variant-b.xml` | round 1 · B | workbench | a ruled page above a desk bar with two legs |
| `variant-c.svg` / `ic_workbench-variant-c.xml` | round 1 · C | filing tray | an open U tray holding one ruled page |
| `variant-d.svg` / `ic_workbench-variant-d.xml` | round 1 · D | window panel | a filled window with header, sidebar and two lines |
| `variant-e.svg` / `ic_workbench-variant-e.xml` | round 1 · E | contour twin of A | the same three-sheet stack as a 1.6 stroke outline |
| `variant-f1.svg` / `ic_workbench-variant-f1.xml` | round 2 · **F** crossed tools | hammer + open-end wrench | solid | hammer lies **over** the wrench, crossed at 90°; the wrench is cut flush against the handle's two edges (invisible seam, no overlap under `evenOdd`), hammer head as a stadium with a cross-peen wedge, wrench end as a fork jaw |
| `variant-f2.svg` / `ic_workbench-variant-f2.xml` | round 2 · **F** crossed tools | wrench + pliers | solid | the wrench lies **over** an **open pair of pliers** at 55°; the pliers is one bent band (two jaws, rounded bend) clipped flush against the wrench's band, the wrench's tail runs past the right jaw — a flatter crossing than f1 |
| `variant-f3.svg` / `ic_workbench-variant-f3.xml` | round 2 · **F** crossed tools | hammer + wrench, contour | the same two tools as a **1.6 line drawing**: head outline, handle line, wrench shaft, jaw fork, box-end ring — no filled area at all |
| `variant-g1.svg` / `ic_workbench-variant-g1.xml` | round 2 · **G** bench vise | vise, front, jaws open | two jaw blocks with a wide open mouth standing on the body, spindle stub and a horizontal tommy bar below |
| `variant-g2.svg` / `ic_workbench-variant-g2.xml` | round 2 · **G** bench vise | vise, front, jaws closed | one compact block with a **vertical** jaw seam as an `evenOdd` hole, a wide base bar — almost a rectangle |
| `variant-g3.svg` / `ic_workbench-variant-g3.xml` | round 2 · **G** bench vise | vise from the side | fixed jaw, movable jaw rising off the bed, horizontal spindle out of the back, standing tommy bar |
| `variant-h1.svg` / `ic_workbench-variant-h1.xml` | round 2 · **H** workbench | workbench, side view | one wide top slab, two legs, one cross brace — five abutting rectangles |
| `variant-h2.svg` / `ic_workbench-variant-h2.xml` | round 2 · **H** workbench | workbench with a hammer on it | narrow top slab, one leg pair, a claw hammer lying on the plate (head with a claw notch, thin handle) |
| `variant-h3.svg` / `ic_workbench-variant-h3.xml` | round 2 · **H** workbench | workbench carcass with drawers | top slab, two side panels, two drawer fronts, each with one handle as an `evenOdd` hole |
| `table.svg` / `ic_workbench-variant-table.xml` | #295 · table | table silhouette | one wide top slab (3 units thick) with two 3-unit legs — five abutting rectangles as one path |
| `variant-tools.svg` / `ic_workbench-variant-tools.xml` | #306 · tools | **wrench/tools glyph (shipped)** | owner-supplied SVG Repo tools icon (`tools-svgrepo.svg`), scaled from its 359.211 viewport to 24 dp / 24 viewport; one fill colour, one path |

`preview.html` is the gallery: every variant at 24 dp (in a 36 dp button),
36 dp and 1.5×, on `?android:attr/colorBackground` with `?android:attr/textColorPrimary` in the light
and the dark theme, round 1 and round 2 grouped by family, plus the existing
IME glyphs for the confusion check. `comparison.png` is the rendered light-theme
strip of round 1 (A–E at 24 and 36 dp); `comparison-f.png`, `comparison-g.png`
and `comparison-h.png` are the round-2 strips — one per family, 24 and 36 dp,
light row over dark row.

### How the round-2 geometry is built

Everything is one `<path>` per variant. Where two tools cross, the one that
lies **on top** keeps its full silhouette and the one **underneath** is cut
exactly along the top tool's edges: the seam then lies on an already drawn
boundary and is invisible, while `android:fillType="evenOdd"` never sees an
overlap (two overlapping subpaths would punch a hole). Where a variant needs a
gap between solid parts that are *not* one outline (h3's drawer handles, g2's
jaw seam), the gap is a real `evenOdd` hole or a real gap of at least 1.5
units, never a hairline.

## The choice: variant A (note stack)

Criteria in the planner's order, applied to the rendered gallery:

1. **Silhouette at 24 dp** — A is a clean three-step stack: the page reads
   even where the ruled lines shrink into the glyph; B's legs and C's tray
   walls thin out first, D stays readable but carries less meaning.
2. **One fill colour, tintable** — all five are `#FF000000` only; holes
   (lines, tray cavity, header, sidebar) are `evenOdd` subpaths, not a second
   colour. Light and dark renders look right.
3. **Not confusable** — none of the five resembles send, pause, trash,
   backspace, the keyboard X or the old gear; A is a *stack*, not the
   two-document "copy" glyph and not the share dots.
4. **Metaphor matches the target** — the Workbench IS the MRU stack of
   dictation pages; A states that most directly (the page says "dictation",
   the sheets say "stack"). D (window panel) was the runner-up.
5. **Technical robustness** — A is one path with 24 nodes total (four
   subpaths), no hairline below 1.5 units, rounded corners as arc segments.
6. **Balance with the row** — A's solid silhouette carries the optical weight
   of the `ic_settings` it replaced; E stays in the folder as the lighter
   contour fallback.

### Round 2: why A stays active

The nine round-2 variants were judged against the same criteria before any
`ic_workbench.xml` change. Result: **none of the nine beats A, so the active
drawable stays variant A** — this section is the reason, and the switch below
stays a single `cp` for the owner's own device comparison.

- **Strongest newcomers: f1 and h1.** Both are clean single-colour silhouettes
  that survive 24 dp (f1's crossed hammer + wrench keeps two recognisable
  heads, h1's top/legs/brace stays legible) and neither can be confused with
  any existing IME glyph. They lose on criterion 4: the Workbench is the *MRU
  stack of dictation pages*, and a crossed-tool glyph or a piece of furniture
  says "workshop", not "your dictations". They are the two worth trying on the
  device if the owner prefers the workshop reading.
- **h3** is the best of the furniture variants (two drawer fronts with handles
  read at 24 dp), but two handle holes plus two drawer edges is the busiest
  silhouette of the nine.
- **g1** reads as a clamp at 24 dp and is the best of the vise family; **g2**
  becomes a plain block once the jaw seam shrinks (the seam is what carries the
  metaphor), and **g3**'s side view loses the C-profile's jaw detail at 24 dp —
  both are legitimate but weaker than g1, and all three live in a metaphor that
  is a *tool*, not the Workbench.
- **f2** is the flat crossing the brief asked for, but a pair of pliers drawn
  as an open V costs the most meaning of the nine at 24 dp; **f3** is the
  contour fallback of round 2 (useful if the solid glyphs ever feel too heavy,
  it is much lighter than A and thinner than E).
- **Technical:** all nine keep one fill colour and a 24 viewport, only f3 has
  no fill (a 1.6 stroke, like E), and no variant has a line or a gap below 1.5
  units — but A is still the only one whose shape *is* the metaphor.

## Switching a variant

Variant **tools** is the one that is active today
(`app/src/main/res/drawable/ic_workbench.xml` = variant tools, the owner's
choice of 2026-12-19, #306); the copy step below is optional and only needed
to switch to a different variant — the example restores the active tools
variant. One copy step, no build flag, no runtime switching. From the
repository root:

```bash
cp docs/design/ime-workbench-icon/ic_workbench-variant-tools.xml \
   app/src/main/res/drawable/ic_workbench.xml
# then keep android:tint="?android:attr/textColorPrimary" on the usage <ImageButton> (the
# variant files carry no tint — copy it back as in the #306 version).
./gradlew installRelease   # or assembleRelease
```

Any `ic_workbench-variant-*.xml` works, round 1 or round 2. The expectation
afterwards: 24 dp glyph, one fill colour `#FF000000`, `android:tint="?android:attr/textColorPrimary"` at the usage site
stays on the drawable (copy it back if the variant file has none). The `variant-*.xml`
files deliberately live **outside** `res/` — inside it AAPT would package all
fourteen as unused resources (pinned by V11 of the issue work).

## Notes

- `VectorDrawable` has no `<ellipse>`/`<rect>`; every shape is a `<path>`, and
  the holes rely on `android:fillType="evenOdd"`.
- The SVG sources are the editable originals; the `.xml` files are the same
  path data wrapped in a `<vector>`.
- The variant E file uses strokes (`strokeWidth 1.6`, round caps/joins) and no
  fill — the only round-1 variant without `fillColor`; f3 is its round-2 twin.
- `preview.html` used Android's `#AARRGGBB` literals in CSS until #283; a
  browser reads `#E6000000` as *transparent* red, so the dark block rendered on
  the page background. The two overlays are now `rgba(255,255,255,.9)` and
  `rgba(0,0,0,.9)` — the same colours the app resolves.
