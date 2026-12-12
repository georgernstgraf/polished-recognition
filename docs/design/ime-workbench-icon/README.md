# IME workbench button icon (#282)

Design reference for the icon of the IME top-row button that replaced the
settings gear. A tap opens the Workbench (and moves a running take there); the
long-press still opens the Help screen (#107).

## Where the icon is used

- Active drawable: `app/src/main/res/drawable/ic_workbench.xml` (**variant A**)
- Wired in: `app/src/main/res/layout/ime_voice_input.xml`
  (`ime_workbench_button`, 36 dp, `scaleType="centerInside"`, tinted by
  `@color/recording_icon_tint`)
- The drawable itself keeps `fillColor #FF000000`; the tint comes from the
  usage site — the `ic_settings.xml` convention it replaces.

## What was asked

Four variants of ONE metaphor family — *workbench*, *note stack*, *filing
tray*, *window panel* — each a **solid silhouette** in **one fill colour**,
plus one **contour variant** as the fallback. Framework: 24 dp / 24 viewport,
legible at 24 dp (the button is 36 dp, `centerInside` — the glyph stays 24 dp),
no `<ellipse>`/`<rect>`, no hairline thinner than 1.5 units, no gradient, no
second layer. Owner decisions Q5/Q6 (2026-12-12): **no image-model run**
(`recraft-v4.1-vector` costs were declined); the SVG code comes from the
non-US text-model lane only.

## Origin

- **Lane:** agent-written vector code, no image generation. Model: DeepSeek
  V4.1 Flash (`opencode-go`), permitted by the CONVENTIONS "Modell-Regel"
  (DeepSeek/GLM/Qwen allowed, no US models).
- **Date:** 2026-12-12.
- **Prompt (condensed, the binding brief):** "Design five 24×24 monochrome
  IME-icon variants for a Workbench button: four filled silhouettes of one
  family (workbench, note stack, filing tray, window panel) plus one contour
  twin as fallback. One fill colour `#000000`, no `<rect>`/`<ellipse>`, solid
  shapes at least 1.5 units thick, 24 dp / 24 viewport, tintable, legible as a
  silhouette at 24 dp, clearly distinct from the send arrow, the pause bars,
  the trash can, backspace, the keyboard X and the old gear — and not
  readable as a share glyph. The Workbench is a stack of dictation pages, so
  prefer the stack metaphor."
- Hand-drawn from that brief; nothing was copied from a stock icon set.

## Variants

| File | Metaphor | Construction |
|------|----------|--------------|
| `variant-a.svg` / `ic_workbench-variant-a.xml` | **note stack** (shipped) | a page with two ruled lines over two wider sheets, 1.5-unit gaps |
| `variant-b.svg` / `ic_workbench-variant-b.xml` | workbench | a ruled page above a desk bar with two legs |
| `variant-c.svg` / `ic_workbench-variant-c.xml` | filing tray | an open U tray holding one ruled page |
| `variant-d.svg` / `ic_workbench-variant-d.xml` | window panel | a filled window with header, sidebar and two lines |
| `variant-e.svg` / `ic_workbench-variant-e.xml` | contour twin of A | the same three-sheet stack as a 1.6 stroke outline |

`preview.html` is the gallery: every variant at 24 dp (in a 36 dp button),
36 dp and 1.5×, on `recording_overlay` with `recording_icon_tint` in the light
and the dark theme, plus the existing IME glyphs for the confusion check.
`comparison.png` is the rendered light-theme strip (A–E at 24 and 36 dp).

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

## Switching a variant

Variant A is the one that is active today (`app/src/main/res/drawable/ic_workbench.xml`
= variant A); the copy step below is optional and only needed to switch to a
different variant — the example activates variant C instead of A. One copy step,
no build flag, no runtime switching. From the repository root:

```bash
cp docs/design/ime-workbench-icon/ic_workbench-variant-c.xml \
   app/src/main/res/drawable/ic_workbench.xml
./gradlew installRelease   # or assembleRelease
```

Any `ic_workbench-variant-*.xml` works. The expectation afterwards: 24 dp
glyph, one fill colour, `android:tint="@color/recording_icon_tint"` stays on
the drawable (copy it back if the variant file has none). The `variant-*.xml`
files deliberately live **outside** `res/` — inside it AAPT would package all
five as unused resources (pinned by V11 of the issue work).

## Notes

- `VectorDrawable` has no `<ellipse>`/`<rect>`; every shape is a `<path>`, and
  the holes rely on `android:fillType="evenOdd"`.
- The SVG sources are the editable originals; the `.xml` files are the same
  path data wrapped in a `<vector>`.
- The variant E file uses strokes (`strokeWidth 1.6`, round caps/joins) and no
  fill — the only variant without `fillColor`.
