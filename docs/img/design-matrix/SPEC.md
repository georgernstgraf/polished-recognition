# Design Matrix #237 — SPEC (the contract of the run)

This run delivers **illustration material**, not an implementation: the same input package
(the seven baseline screenshots from `docs/img/baseline/` + an app description +
the owner criticism from #235/#238) goes to **6 image/code model families in 4
style directions for 3 app parts = 72 artefacts**. Each cell is a visible
artefact with a price in `manifest.json`; two independent, image-capable readers
write the comparison dossier. Then the owner chooses.

## 1. Frame and ground rules

- **720 × 1600 px portrait**, no device frame, straight-on, readable at 1×.
  In the raster lane the aspect ratio is controlled via the reference images,
  in the SVG lane `viewBox="0 0 720 1600"` is set.
- **Exactly one red accent** per render, in punchy red: `#D50000` on light
  surfaces, `#FF1744` on dark surfaces. The red is reserved for the recording/active
  dictation state (#232); the transcript stays neutral.
- **Flat surfaces:** no Material elevation, no FAB, no glow, no
  shadows, no gradients. No Material/AppCompat vocabulary — platform-Views
  look (#61). The blink rule (#232) is only a state idea, not a colour gradient.
- **Mode per style (binding):** S1 day · S2 day · S3 night · S4 day.
- **Reference sets per part (fixed, identical for all 8 cells of a part):**
  - `workbench`: `workbench-new.png`, `workbench-raw-collapsed.png`,
    `workbench-raw-text.png`, `workbench-new-keyboard.png`
  - `ime`: `ime-recording.png`, `ime-paused.png`
  - `settings`: `settings-main.png`
- **File names:** `<part>-<S1..S4>-<family>.jpg|svg` with
  `family ∈ qwen | seedream | gptimage | recraft | terra | sonnet`;
  Parts `workbench | ime | settings`.

## 2. The asserted contents (dossier check points)

The cells are not only read visually but checked for obedience to these
asserted contents:

- **Counter `4 / 5`** in the header of the Workbench/IME page. The baseline shows
  `5 / 5` or `new` — the deviation is **deliberate** and tests whether the
  model follows the instruction or copies the reference.
- **The 18-word sentence** (byte-identical in every Workbench and IME cell,
  including umlauts and commas):

  > Dies ist ein Testdiktat für die Designbasis der Workbench, mit vier Stilen, drei App-Teilen und einem roten Akzent.

- **The three IME strips** (transcript, config strip, action strip with five
  icons: keyboard switch, backspace, trash, pause, send).
- **The four Settings category titles** verbatim: „Providers & Tokens",
  „Manage Prompts", „Output Control", „Advanced / Debugging" — plus „About" and
  „Help".

**Expected deviation — explicitly not a defect:** the raw text of the baseline
(`workbench-raw-text.png`) is a **pure reference** and shows 20 words with
ASCII-stripped umlauts („fur", „Schonheit"). Every cell instead shows
**deliberately** the 18-word sentence of this plan with correct umlauts; the deviation
from the baseline text is **expected behaviour and not a finding**. Only the deviation from the
**asserted 18-word sentence** counts as a defect (word count ≠ 18,
missing/wrong umlauts, mutilated words). The same sentence stands verbatim in
the part templates (§5) and in the reader instruction of the dossier.

**Also expected deviation:** the timer of the IME config strip is asserted as
`0:12`, the baseline `ime-recording.png` shows `0:02`. This value too is
a deliberate mockup ingredient and not a specification from the baseline; a
deviation from the baseline timer is **expected and not a defect**.

## 3. Shared prompt body (before every style, all 72 cells)

> Portrait app mockup, 720 × 1600 px, straight-on flat screenshot, no device bezel, no hands, no
> perspective, no drop shadows, no gradients. Redesign proposal for an Android dictation app (a voice
> keyboard plus its own dictation window, platform Views only — no Material, no AppCompat). Flat
> surfaces, crisp sans-serif type, correct German umlauts, all text legible at 1×. Exactly ONE red
> accent and it must stay punchy: `#D50000` on light surfaces, `#FF1744` on dark surfaces; the red is
> reserved for the recording / active dictate state. No Material elevation, no FAB, no glow, no
> outlined boxes around content.

## 4. Style prompts

### S1 — plain/platform-close (day)

> Style S1, plain and platform-close: flat, quiet, close to today's Android DeviceDefault look.
> Neutral greys, one surface tone, thin 1 dp hairlines as separators, generous spacing, no
> decoration. Hierarchy comes from type weight and spacing only.

### S2 — warm (day)

> Style S2, warm: creamy paper-warm background (`#F4EBDD` / `#FBF5EC`), warm neutral greys, soft
> 8–12 dp rounded edges, sections as flat warm fills (never shadows), friendly but adult — not
> playful, no illustration, no emoji.

### S3 — dark-first (night)

> Style S3, dark-first: dark surfaces (`#121212` / `#1C1C1E`), night use, light text, low chroma,
> the red accent as the ONLY saturated colour, separators as 1 dp hairlines at 10–20 % white.
> Night mode only — no light variant, no pure-black fields with floating elements.

### S4 — editorial/paper, highly typographic (day)

> Style S4, editorial paper, highly typographic: monochrome paper surface (near-white), strong type
> hierarchy (large headline, dense body, small caps labels), hairline rules as separators, one
> accent. It should read like a well-set printed page: typography carries the design, not boxes or
> cards.

## 5. Per-part prompt templates

Every template is combined verbatim with the shared body (§3) + a style prompt
(§4) + the app description/owner criticism (§6). The reference sets are
fixed per part (§1) so that all 8 cells of a part see **the same** input.

### P-workbench

> The app's own window (its launcher screen): a ring of dictation pages navigated with ◀ / ▶, a ＋
> for a new page, a gear for settings, and a page counter in the header that must read exactly
> `4 / 5`. Below it two stacked fields with their bars: **Raw** (editable, expanded) and **Polished**
> (read-only, collapsed). Each field's actions sit in its own bar above and below the field: Raw
> carries a language control, a wrap control, a ✦ polish action, Copy and the share pair; Polished
> carries trash, promote, Copy and the share pair. The Raw text must be exactly this German sentence
> (18 words, umlauts correct) — ignore the older sample wording visible in the reference screenshots:
> „Dies ist ein Testdiktat für die Designbasis der Workbench, mit vier
> Stilen, drei App-Teilen und einem roten Akzent." Recording or not, the page must look calm and
> ordered — the owner's criticism was: arrangement, spacing and hierarchy read as accidental.

### P-ime

> The voice keyboard docked at the bottom of the screen, in the RECORDING state, above it the same
> dictation page (header counter must read exactly `4 / 5`, Raw text = the 18-word German sentence
> above). The keyboard has exactly three strips, all visible: (1) the transcript strip (the running
> dictation text, neutral reading colour — never red), (2) the config strip (gear · timer `0:12` ·
> language `English` · a ▾ · an LLM toggle), (3) the action strip with exactly five icons: keyboard
> switch, backspace, trash, pause, send. In the recording state the action strip and the config strip
> carry the punchy red; the blink is a state idea, not a colour wave, and there is no glow. The bars
> must read as the field's frame, not as cards. The timer `0:12` is a mockup value on purpose — the
> reference screenshot shows `0:02`; this difference is expected and not a defect.
>
> Template note (run protocol): "the 18-word German sentence above" refers to the sentence defined
> in the P-workbench template; it is intentionally NOT repeated here. In the first run this made the
> `eighteen_words` check fail for most IME cells — that is a template defect of this run, not a
> defect of the generated cells. A future re-run must inline the sentence here.

### P-settings

> The settings overview: a title, a language section with the value `English` and a short help line,
> then four full-width category buttons with one-line descriptions each, verbatim titles:
> „Providers & Tokens", „Manage Prompts", „Output Control", „Advanced / Debugging". Below them one
> bordered action button „Enable Voice Keyboard (IME)", then an „About" section with a Help chip and
> a version line. No Save button anywhere. The owner's criticism: the page looks assembled rather
> than designed — spacing and hierarchy must be deliberate.

### Addition for the SVG code lane (P-*-svg)

> Output exactly ONE self-contained SVG document: `<svg xmlns="http://www.w3.org/2000/svg"
> width="720" height="1600" viewBox="0 0 720 1600">`. No external fonts (`font-family: sans-serif`
> or `serif` only), no `@import`, no external CSS, no `<script>`, no raster `<image>`, no XML
> declaration. Every style as an inline presentation attribute. Answer with the SVG markup only — no
> prose, no code fence, no comments about your reasoning. Respect the 720 × 1600 canvas: nothing may
> overflow the edges.

## 6. App description + owner criticism (identical in every prompt)

> The app is a German-first Android dictation tool: a voice keyboard for any app plus its own
> dictation window with a Raw and a Polished field. The owner's criticism (2026-12-03): „es schaut
> einfach nicht gut aus und ich kann es nicht benennen, warum — Anordnung, Abstände, Hierarchie."
> He recognises beauty by seeing it, so the proposal must be visible, calm, adult and unmistakably a
> dictation tool.

## 7. Matrix and lane assignment

| # | Lane | Family | Model | Provider |
|---|---|---|---|---|
| 1 | Raster | qwen | `qwen/qwen-image-3-pro` | Alibaba (CN) |
| 2 | Raster | seedream | `bytedance-seed/seedream-5-5` | ByteDance (CN) |
| 3 | Raster | gptimage | `openai/gpt-image-2.5-sunburst` | OpenAI (US) |
| 4 | SVG/Vector | recraft | `recraft/recraft-v4.1-vector` | Recraft (UK) |
| 5 | SVG code | terra | `gpt-5.6-terra` via Cortecs | OpenAI (US) |
| 6 | SVG code | sonnet | `claude-sonnet-5.5` via Cortecs | Anthropic (US) |

**Measured lane deviations (probe 2026-12-11, evidenced in `manifest.json`):**

- `recraft/recraft-v4.1-vector` delivers via `generate_image` **real SVG** —
  with a cosmetic flaw in the toolbox: the file keeps the extension `.png`,
  the content is SVG (c2pa metadata included). The Recraft row is therefore kept
  as a **vector row**: the artefact is the `.svg`, plus a
  headless-rendered `.png` proof. The fallback `recraft-v4.1-pro-vector`
  (exists, 3.75× token price) was not needed.
- `claude-sonnet-5.5` used with `max_tokens: 8000` **all** tokens for
  reasoning and delivered an empty document (finish_reason `length`). The
  SVG code row therefore additionally sets `reasoning_effort: "low"` (a retry
  with a higher cap is the alternative; measured: 0 reasoning tokens, 1811
  text tokens, valid SVG). `gpt-5.6-terra` does not need the brake (195
  of 3145 tokens).

**Exclusions with reason** (deliberately not in the matrix):

- **Flux 3.1** — no benchmarks; the Flux.2 line was at 68 % checks and
  1.5/3 briefs. Issue #235 names Flux 3 as a „europäische Sicht" (European perspective);
  the planning note excludes it, and this exclusion is recorded here **with reason**,
  not silently omitted.
- **MiniMax H3** — no benchmark data.
- **Riverflow v2.6** — 0.289 $/image blows the budget for one row.

## 8. File layout and manifest

```
docs/img/design-matrix/
  SPEC.md                     # this contract
  manifest.json               # price/model/prompt hash/path/status per artefact + probes
  Dossier.md                  # comparison dossier (two readers)
  index.html                  # gallery (static)
  <part>-S<x>-<family>.jpg    # 48 raster previews (≤ 300 KB, 540×1200, q80)
  <part>-S<x>-<family>.svg    # 24 SVG artefacts (the artefact itself)
  <part>-S<x>-<family>.png    # render preview per SVG (proof of the headless check)
```

Manifest schema (each row one artefact):

```json
{ "run": { "issue": 237, "startedAt": "...", "budgetCapEur": 5.0,
           "openrouterUsageStartUsd": 0.0, "cortecsSpendEur": 0.0 },
  "probes": [ { "family": "qwen", "price": {"image": "0.003"},
                "refs": "accepted", "format": "png", "costUsdDelta": 0.0 } ],
  "artifacts": [ { "id": "workbench-S1-qwen", "part": "workbench", "style": "S1",
                   "family": "qwen", "model": "openrouter/qwen/qwen-image-3-pro",
                   "mode": "day", "refs": ["workbench-new.png", "..."],
                   "promptHash": "sha256:…", "file": "/tmp/.../originals/…png",
                   "committed": "docs/img/design-matrix/workbench-S1-qwen.jpg",
                   "priceBasis": "list|usage-delta", "costUsd": 0.003,
                   "cumulativeEur": 0.0, "status": "ok|prompt-only|render-failed|skipped-no-price",
                   "notes": "" } ] }
```

Rules: `promptHash` = sha256 of the **fully rendered** prompt (body +
style + part + criticism) — this makes every cell traceable byte for byte;
`costUsd` in the raster rows from the `usage` delta of the row (real price),
otherwise list price; `cumulativeEur` is written forward after **every** artefact,
never bundled at the end.

## 9. Budget (hard cap 5 EUR)

- **Measure:** OpenRouter `data.usage` (USD, `GET /api/v1/key`) + Cortecs
  `usage.cost` sum (EUR). Conversion conservative **1 EUR = 1.10 USD**.
- **Internal stop threshold: 4.50 USD** OpenRouter delta (≈ 4.1 EUR) and
  **2.00 EUR** Cortecs, together < 5.0 EUR; then hard abort + report,
  no silent overrun.
- **Before every row** (not only at the start): read delta, check remaining budget,
  release or skip the row (`skipped-no-budget`). Before the
  refinement round: remaining > 1.00 EUR.
- **Before every model row:** price probe via
  `GET /api/v1/models/<id>/endpoints`; if `image`/`image_output` is missing, the
  row becomes `skipped-no-price` — never a guessed price.
- `generate_image` returns no generation ID, hence no per-item proof: the
  price per cell is the row delta ÷ number of cells, marked in the manifest as
  `priceBasis: "usage-delta"`. Third-party consumption on the same key
  falsifies the delta — therefore measure directly before and after each row.
