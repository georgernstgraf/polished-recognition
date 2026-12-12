# Design-Matrix #237 — SPEC (der Vertrag des Laufs)

Dieser Lauf liefert **Anschauungsmaterial**, keine Umsetzung: dasselbe Input-Paket
(die sieben Baseline-Screenshots aus `docs/img/baseline/` + eine App-Beschreibung +
die Owner-Kritik aus #235/#238) geht an **6 Bild-/Code-Modell-Familien in 4
Stilrichtungen für 3 App-Teile = 72 Artefakte**. Jede Zelle ist ein sichtbares
Artefakt mit Preis im `manifest.json`; zwei unabhängige, bildfähige Reader
schreiben das Vergleichs-Dossier. Danach wählt der Owner.

## 1. Frame und Grundregeln

- **720 × 1600 px Hochformat**, ohne Geräterahmen, frontal, 1× lesbar.
  In der Raster-Lane steuert das Seitenverhältnis über die Referenzbilder,
  in der SVG-Lane steht `viewBox="0 0 720 1600"`.
- **Genau ein roter Akzent** pro Render, im kräftigen Rot: `#D50000` auf hellen
  Flächen, `#FF1744` auf dunklen Flächen. Das Rot ist dem Aufnahme-/aktiven
  Diktat-Zustand vorbehalten (#232); die Mitschrift bleibt neutral.
- **Flache Flächen:** keine Material-Elevation, kein FAB, kein Glow, keine
  Schatten, keine Verläufe. Kein Material-/AppCompat-Vokabular — Plattform-Views-
  Optik (#61). Die Blink-Regel (#232) ist nur eine Zustands-Idee, kein Farbverlauf.
- **Modus je Stil (verbindlich):** S1 Tag · S2 Tag · S3 Nacht · S4 Tag.
- **Referenz-Sets je Part (fix, für alle 8 Zellen eines Parts identisch):**
  - `workbench`: `workbench-new.png`, `workbench-raw-collapsed.png`,
    `workbench-raw-text.png`, `workbench-new-keyboard.png`
  - `ime`: `ime-recording.png`, `ime-paused.png`
  - `settings`: `settings-main.png`
- **Dateinamen:** `<part>-<S1..S4>-<family>.jpg|svg` mit
  `family ∈ qwen | seedream | gptimage | recraft | terra | sonnet`;
  Parts `workbench | ime | settings`.

## 2. Die behaupteten Inhalte (Dossier-Prüfpunkte)

Die Zellen werden nicht nur optisch gelesen, sondern auf Gehorsam gegen diese
behaupteten Inhalte geprüft:

- **Zähler `4 / 5`** im Kopf der Workbench-/IME-Seite. Die Baseline zeigt
  `5 / 5` bzw. `new` — die Abweichung ist **absichtlich** und testet, ob das
  Modell der Anweisung folgt oder die Referenz abschreibt.
- **Der 18-Wort-Satz** (byte-identisch in jeder Workbench- und IME-Zelle,
  inklusive Umlaute und Kommas):

  > Dies ist ein Testdiktat für die Designbasis der Workbench, mit vier Stilen, drei App-Teilen und einem roten Akzent.

- **Die drei IME-Leisten** (Mitschrift, Config-Leiste, Aktionsleiste mit fünf
  Icons: Tastatur-Wechsel, Backspace, Papierkorb, Pause, Senden).
- **Die vier Settings-Kategorietitel** wörtlich: „Providers & Tokens",
  „Manage Prompts", „Output Control", „Advanced / Debugging" — plus „About" und
  „Help".

**Erwartete Abweichung — ausdrücklich kein Defekt:** der Raw-Text der Baseline
(`workbench-raw-text.png`) ist eine **reine Referenz** und zeigt 20 Wörter mit
ASCII-entkleideten Umlauten („fur", „Schonheit"). Jede Zelle zeigt stattdessen
**bewusst** den 18-Wort-Satz dieses Plans mit korrekten Umlauten; die Abweichung
vom Baseline-Text ist **erwartetes Verhalten und kein Befund**. Als Defekt zählt
ausschließlich die Abweichung vom **behaupteten 18-Wort-Satz** (Wortzahl ≠ 18,
fehlende/falsche Umlaute, verstümmelte Wörter). Derselbe Satz steht wörtlich in
den Part-Templates (§5) und in der Reader-Anweisung des Dossiers.

**Ebenfalls erwartete Abweichung:** der Timer der IME-Config-Leiste ist mit
`0:12` behauptet, die Baseline `ime-recording.png` zeigt `0:02`. Auch dieser
Wert ist eine bewusste Mockup-Zutat und keine Vorgabe aus der Baseline; eine
Abweichung vom Baseline-Timer ist **expected and not a defect**.

## 3. Gemeinsamer Prompt-Rumpf (vor jedem Stil, alle 72 Zellen)

> Portrait app mockup, 720 × 1600 px, straight-on flat screenshot, no device bezel, no hands, no
> perspective, no drop shadows, no gradients. Redesign proposal for an Android dictation app (a voice
> keyboard plus its own dictation window, platform Views only — no Material, no AppCompat). Flat
> surfaces, crisp sans-serif type, correct German umlauts, all text legible at 1×. Exactly ONE red
> accent and it must stay punchy: `#D50000` on light surfaces, `#FF1744` on dark surfaces; the red is
> reserved for the recording / active dictate state. No Material elevation, no FAB, no glow, no
> outlined boxes around content.

## 4. Stil-Prompts

### S1 — schlicht/plattformnah (Tag)

> Style S1, plain and platform-close: flat, quiet, close to today's Android DeviceDefault look.
> Neutral greys, one surface tone, thin 1 dp hairlines as separators, generous spacing, no
> decoration. Hierarchy comes from type weight and spacing only.

### S2 — warm (Tag)

> Style S2, warm: creamy paper-warm background (`#F4EBDD` / `#FBF5EC`), warm neutral greys, soft
> 8–12 dp rounded edges, sections as flat warm fills (never shadows), friendly but adult — not
> playful, no illustration, no emoji.

### S3 — dunkel-first (Nacht)

> Style S3, dark-first: dark surfaces (`#121212` / `#1C1C1E`), night use, light text, low chroma,
> the red accent as the ONLY saturated colour, separators as 1 dp hairlines at 10–20 % white.
> Night mode only — no light variant, no pure-black fields with floating elements.

### S4 — editorial/papier, hochtypografisch (Tag)

> Style S4, editorial paper, highly typographic: monochrome paper surface (near-white), strong type
> hierarchy (large headline, dense body, small caps labels), hairline rules as separators, one
> accent. It should read like a well-set printed page: typography carries the design, not boxes or
> cards.

## 5. Per-Part-Prompt-Templates

Jedes Template wird wörtlich mit dem gemeinsamen Rumpf (§3) + einem Stil-Prompt
(§4) + der App-Beschreibung/Owner-Kritik (§6) kombiniert. Die Referenz-Sets sind
pro Part fix (§1), damit alle 8 Zellen eines Parts **denselben** Input sehen.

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

### Zusatz für die SVG-Code-Lane (P-*-svg)

> Output exactly ONE self-contained SVG document: `<svg xmlns="http://www.w3.org/2000/svg"
> width="720" height="1600" viewBox="0 0 720 1600">`. No external fonts (`font-family: sans-serif`
> or `serif` only), no `@import`, no external CSS, no `<script>`, no raster `<image>`, no XML
> declaration. Every style as an inline presentation attribute. Answer with the SVG markup only — no
> prose, no code fence, no comments about your reasoning. Respect the 720 × 1600 canvas: nothing may
> overflow the edges.

## 6. App-Beschreibung + Owner-Kritik (in jedem Prompt, identisch)

> The app is a German-first Android dictation tool: a voice keyboard for any app plus its own
> dictation window with a Raw and a Polished field. The owner's criticism (2026-12-03): „es schaut
> einfach nicht gut aus und ich kann es nicht benennen, warum — Anordnung, Abstände, Hierarchie."
> He recognises beauty by seeing it, so the proposal must be visible, calm, adult and unmistakably a
> dictation tool.

## 7. Matrix und Lane-Zuordnung

| # | Lane | Familie | Modell | Anbieter |
|---|---|---|---|---|
| 1 | Raster | qwen | `qwen/qwen-image-3-pro` | Alibaba (CN) |
| 2 | Raster | seedream | `bytedance-seed/seedream-5-5` | ByteDance (CN) |
| 3 | Raster | gptimage | `openai/gpt-image-2.5-sunburst` | OpenAI (US) |
| 4 | SVG/Vector | recraft | `recraft/recraft-v4.1-vector` | Recraft (UK) |
| 5 | SVG-Code | terra | `gpt-5.6-terra` via Cortecs | OpenAI (US) |
| 6 | SVG-Code | sonnet | `claude-sonnet-5.5` via Cortecs | Anthropic (US) |

**Gemessene Lane-Abweichungen (Probe 2026-12-11, im `manifest.json` belegt):**

- `recraft/recraft-v4.1-vector` liefert über `generate_image` **echtes SVG** —
  mit einem Schönheitsfehler der Toolbox: die Datei behält die Endung `.png`,
  der Inhalt ist SVG (c2pa-Metadaten inklusive). Die Recraft-Zeile wird deshalb
  als **Vektor-Zeile** geführt: das Artefakt ist die `.svg`, dazu ein
  headless gerenderter `.png`-Beleg. Der Fallback `recraft-v4.1-pro-vector`
  (existiert, 3,75× Token-Preis) wurde nicht gebraucht.
- `claude-sonnet-5.5` verbrauchte mit `max_tokens: 8000` **alle** Tokens für
  Reasoning und lieferte ein leeres Dokument (finish_reason `length`). Die
  SVG-Code-Zeile setzt deshalb zusätzlich `reasoning_effort: "low"` (ein Retry
  mit höherem Cap ist die Alternative; gemessen: 0 Reasoning-Tokens, 1811
  Text-Tokens, valides SVG). `gpt-5.6-terra` braucht die Bremse nicht (195
  von 3145 Tokens).

**Ausschlüsse mit Grund** (bewusst nicht in der Matrix):

- **Flux 3.1** — keine Benchmarks; die Flux.2-Linie lag bei 68 % Checks und
  1,5/3 Briefs. Das Issue #235 nennt Flux 3 als „europäische Sicht"; die
  Planungsnotiz schließt es aus, und dieser Ausschluss wird hier **mit Grund**
  festgehalten, nicht stillschweigend weggelassen.
- **MiniMax H3** — keine Benchmark-Daten.
- **Riverflow v2.6** — 0,289 $/Bild sprengt das Budget für eine Zeile.

## 8. Datei-Layout und Manifest

```
docs/img/design-matrix/
  SPEC.md                     # dieser Vertrag
  manifest.json               # Preis/Modell/Prompt-Hash/Pfad/Status je Artefakt + probes
  Dossier.md                  # Vergleichs-Dossier (zwei Reader)
  index.html                  # Galerie (statisch)
  <part>-S<x>-<family>.jpg    # 48 Raster-Previews (≤ 300 KB, 540×1200, q80)
  <part>-S<x>-<family>.svg    # 24 SVG-Artefakte (das Artefakt selbst)
  <part>-S<x>-<family>.png    # Render-Preview je SVG (Beleg der Headless-Prüfung)
```

Manifest-Schema (jede Zeile ein Artefakt):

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

Regeln: `promptHash` = sha256 des **vollständig gerenderten** Prompts (Rumpf +
Stil + Part + Kritik) — so ist jede Zelle byte-genau nachvollziehbar;
`costUsd` bei den Raster-Zeilen aus dem `usage`-Delta der Zeile (echter Preis),
sonst Listenpreis; `cumulativeEur` wird nach **jedem** Artefakt fortgeschrieben,
niemals am Ende gebündelt.

## 9. Budget (harte Kappe 5 EUR)

- **Messgröße:** OpenRouter `data.usage` (USD, `GET /api/v1/key`) + Cortecs
  `usage.cost`-Summe (EUR). Umrechnung konservativ **1 EUR = 1,10 USD**.
- **Interne Stoppschwelle: 4,50 USD** OpenRouter-Delta (≈ 4,1 EUR) und
  **2,00 EUR** Cortecs, zusammen < 5,0 EUR; danach harter Abbruch + Bericht,
  keine stille Überschreitung.
- **Vor jeder Zeile** (nicht nur am Anfang): Delta lesen, Restbudget prüfen,
  Zeile freigeben oder überspringen (`skipped-no-budget`). Vor der
  Verfeinerungsrunde: Rest > 1,00 EUR.
- **Vor jeder Modell-Zeile:** Preis-Probe über
  `GET /api/v1/models/<id>/endpoints`; fehlt `image`/`image_output`, wird die
  Zeile `skipped-no-price` — nie ein geratener Preis.
- `generate_image` liefert keine Generation-ID, also keinen Einzelbeleg: der
  Preis pro Zelle ist das Zeilen-Delta ÷ Zellenzahl, im Manifest als
  `priceBasis: "usage-delta"` gekennzeichnet. Fremdverbrauch auf demselben Key
  verfälscht das Delta — deshalb je Zeile direkt vor und nach messen.
