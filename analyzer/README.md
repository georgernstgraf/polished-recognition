# The `:analyzer` CLI — corpus-first analysis (#146)

The study's CODE lives on here, on the PC. `:analyzer` is a Kotlin-JVM CLI
that compiles the REAL production pipeline sources via `:core` (zero drift:
`FragmentPreparer`, `FragmentTranscriber`, `SttRequestRunner`,
`SessionBundle` are the same classes the device runs), plus the ported
analysis core of the #122/#129 seam study.

The old `analyze.py` compatibility is STRUCK (owner decision, 2026-10-15):
`:analyzer` defines its own canonical result format (below) once. The
Python study tooling was deleted in #147 (superseded); the #122/#129
fixtures serve as regression tests of the ported logic
(`FixtureRegressionTest` asserts every former `analyze.py --selftest`
value).

## Build & run

```bash
./gradlew :analyzer:installDist           # analyzer/build/install/analyzer/bin/analyzer
./gradlew :analyzer:test                  # the suite (incl. the fixture regression)
analyzer/build/install/analyzer/bin/analyzer <command> [options]
```

## Corpus convention (binding, owner decision 2; local-only rule 2026-10-15)

```
corpora/<name>/
  manifest.json      — LOCAL ONLY (never committed — see below)
  wavs/              — local material (16 kHz mono s16le WAVs, per-class dirs)
  bundles/           — local device bundles (uploads/ + session.json per session)
  results/<run-id>/  — local analyzer output (canonical result JSON)
```

**The whole `corpora/` tree is git-ignored (owner privacy decision, 2026-10-15):
corpora contain real-life, probably private, spoken words — nothing under
`corpora/` is ever committed, including manifests.** Share findings and
parameter conclusions via issues; provenance stays on the working host.

`manifest.json` fields: `name`, `createdAt`, `description`, `source`
(where the material came from + the build.sh recipe), `kinds` (e.g.
`["wav", "bundle"]`), `audio` (sampleRate/channels/encoding), and
`classes[]` — each with `name`, `kind`, `confidence` (`high` |
`medium-high` | `medium` | `low`), `note` (the uncertainty, verbatim from
the build report), `source` (provenance), `startSeconds`, and `files[]`
(`path` relative to the corpus dir, `seconds`, `sha256`).

Corpus BUILDING stays outside the CLI (owner decision 5): one `build.sh`
per corpus after the proven blueprint (murl/sshfs → ffmpeg cuts → ffprobe
verify → sha256 → manifest — see `tools/seam-study/corpus/build.sh`).
`tools/seam-study/generate_corpus_manifest.py` migrates a #122-style
`samples.json` + build report into the manifest convention.

**Korpus #1 = `seam-study-01`** — the #122 seam-study corpus (37 WAVs,
7 classes, nested cuts 10–600 s), imported 2026-10-15 from host `think`
(`rsync`), sha256-verified against `samples.json`. Its role: the
clean-baseline reference corpus (too clean to discriminate the gate —
now a stable reference).

## Commands

### `run` — corpus mode (the ex-HarnessActivity capability)

```bash
ANALYZER_STT_TOKEN=... analyzer run --corpus seam-study-01 \
    [--run-id ID] [--only SUBSTR] [--no-reference] \
    [--stt-url URL] [--model large-v3] \
    [--axis-k 0.75] [--axis-c 100.0] [--quality-min 20.0] [--margin-k-ms 150] \
    [--policy qgate] [--slice-seconds 21] \
    [--search-percent 30] [--pre-roll-seconds 1] [--prompt-chars 96]
```

For every corpus WAV (sha256-verified against the manifest): `WavPcm` →
in-memory `PcmSource` → the REAL `FragmentPreparer` (pinned knobs,
defaulting to the frozen production config) → the REAL `FragmentTranscriber`
(prompt carry, echo trim, stitch evidence) → `SttRequestRunner` → the
full-context reference pass → canonical `result.json` into
`results/<run-id>/<class>__<stem>/`.

Invariants:
- **Strictly serial** requests (C=1 — gregor serializes; the transcriber's
  worker is serial by construction, the reference pass runs after drain).
- **Never upload >300 s**: fragment uploads are one fragment + 1 s pre-roll;
  reference slices go through `WavChunker` (300-s cap, #120 rule).
- **Credentials never committed**: `--stt-token` or `ANALYZER_STT_TOKEN`
  (endpoint: `--stt-url` or `ANALYZER_STT_URL`).
- **Resume-safe**: a sample whose `result.json` reports `success` is
  skipped — interrupted runs continue where they stopped.

The analyzer writes WAV fragments (`wavMode` — no platform Opus encoder on
the JVM); the transcription path runs regardless of `compress_audio` in
production too, so this exercises the same code paths.

### Canonical `result.json` (the format, defined once)

```jsonc
{
  "formatVersion": 1,
  "runId": "clean-baseline-20261015-1440",
  "corpus": "seam-study-01",
  "class": "de_interview",
  "file": "wavs/de_interview/de_interview_60s.wav",
  "sha256": "2fded0…", "sessionId": "de_interview_60s-20261015-…",
  "durationSeconds": 60.0,
  "startedAtMs": 1760520000000, "endedAtMs": 1760520024000,
  "knobs": { "axisK": 0.75, "axisC": 100.0, "qualityMin": 20.0,
             "marginKMs": 150, "policy": "qgate",
             "sliceSeconds": 21.0, "searchPercent": 30.0,
             "preRollSeconds": 1.0, "promptChars": 96 },
  "stt": { "baseUrl": "…", "model": "large-v3" },
  "success": true, "error": null,
  "join": 152, "reference": 149,          // raw token counts (pre-mask)
  "joinLoops": 0, "referenceLoops": 0,    // loop-masked token counts
  "ratio": 1.02, "reliable": true,        // reliability window [0.80, 1.25]
  "extra": 3, "missing": 2,
  "err100w": 3.36,                        // (extra+missing)/reference·100
  "fragments": [ { "index": 0, "words": 39, "seamForced": null,
                   "echo": 0, "extra": 0, "missing": 0 } ],
  "seams":   [ { "seam": 1, "q": 2.0, "stitched": true,
                 "overlap": 2, "split": false, "unclean": true } ],
  "q": { "median": 21.0, "p25": 2.0, "p75": 40.0,
         "stitchedMedian": 2.0, "bareMedian": 40.0,
         "uncleanMedian": 2.0, "cleanMedian": 40.0,
         "spearman": -1.0, "trimFalsePositives": 1,
         "seamOverlapTotal": 2, "seamsUnclean": 1, "wordSplits": 1 },
  "joinText": "…", "referenceText": "…", "referenceSlices": ["…"]
}
```

Same dir: `session.json` (the REAL forensic bundle, the app's own shape —
per-fragment sttRaw/sttTrimmed/echoTokens/prompt + the START-seam quality
block), `session/` (fragments + uploads retained), `logs/` (the live-debug
evidence streams).

### `replay` — bundle mode: re-send EXACTLY what the device uploaded (#129)

```bash
analyzer replay --corpus <name> [--session ID] [--repeat N] [--ab] [--only-stitched] [--limit N]
```

The bundle IS the request: `uploads/<uploadFile>` is the exact audio the phone
sent (composed with the acoustic pre-roll when the seam was stitched),
`fragments[i].prompt` is the conditioning prompt that went with it,
`provider.sttModel`/`provider.sttBaseUrl` are the model and endpoint, and
`sttRaw` is the answer. `replay` re-sends that request through the REAL
`:core` `SttRequestRunner` (same multipart shape) and diffs the result against
the recorded text.

- **It measures the noise floor** every text claim needs: identical input, N
  repeats → is the provider deterministic at all? On whisper.kik
  (`large-v3`-class, the gregor entry point) it is: 41/41 fragments replayed
  twice were byte-identical in text AND identical to the device's recorded
  answer (2026-11-12).
- **`--ab` measures the stitching gate at the seam itself**, three arms on the
  same audio: `composed` (upload + pre-roll + prompt — what the app sent for a
  stitched seam), `bare` (no pre-roll, no prompt — what it would have sent had
  the gate said bare), `bare+prompt` (the arm that separates the two
  ingredients the app couples under `stitched`).
- **The bare arm is derived, not stored**: `uploads/` holds what the server
  saw, so a stitched seam has no bare sibling. `replay` decodes the composed
  upload, drops the recorded `preRollMs` head, holds the boundary span and
  re-encodes in the same container (WAV pure-Kotlin; OGG via ffmpeg libopus
  at 24 kbps, the app's bitrate — Android's MediaCodec is not available on the
  JVM, so that is a documented second-order difference).
- **The recorded model can be stale**: a bundle keeps the model name it was
  sent with, and endpoints do rename models (`large-v3` → `whisper-large-v3`
  on whisper.kik). A 400 therefore means "use `--model <current>`", not "the
  bundle is broken".

Output: table + `results/<run-id>/replay.json` (LOCAL-ONLY).

### `qrecompute` — bundle mode: Q re-computation at the recorded seams (#129)

```bash
analyzer qrecompute --corpus <name> [--run-id ID] [--session ID] [--out DIR] [--damage-from DIR]
```

Re-evaluates the `SilenceQuality` metric on the reconstructed session PCM at
the DEVICE's recorded cut windows — under the recorded knobs (axis k=0.65,
c=100, margin 150 ms) and under the candidate knobs (k=0.75) — instead of
analyzer-side re-tilings. Purely acoustic: no STT token, no network.

- **Window anchor:** `sliceBytes`/`searchWindowBytes` are not recorded in
  `session.json`; the anchor searches the #124 geometry (slice ≥ fragment
  length, search window 10–60 %, defaults 21 s / 30 %) for the window that
  reproduces the recorded quality block (M/min/max/X/Q) and the recorded cut
  position `startMs_i`. Anchor rule: cut position frame-exact, M/min/max/X/Q
  within a named tolerance, deviation per seam in the report; the tolerance
  is calibrated/proven on the WAV sessions (exact — the upload PCM is the
  device PCM) and sized for OGG from measured Opus variance (M/max/X 15 %,
  min 50 %, Q 25 % + 1.0). The window pre-filter compares M against a
  frame-quantized approximate mean and is deliberately looser than the
  named tolerance (named M tolerance + 10 % one-frame margin), so it never
  censors a window the exact check would accept. Outside the tolerance a
  seam is `unanchored` and keeps its recorded Q in the report — never
  silently guessed.
- **Sweep output:** per seam the recorded Q, the recomputed Q at k=0.65 and
  k=0.75, the cut offset and its k=0.75 delta (the axis changes the cut
  position too), the forced→found switches, the per-metric deviations, and
  an aggregate over the candidate `qualityMin` grid ({1, 5, 10, 20, 40, 80}
  then doubling) with the corpus stitch share.
- **Bracket:** the report computes the k-consistent `qualityMin` bracket
  (Klammerregel): lower bound = highest Q of every proven-damaged seam at
  k=0.75, an unanchored damaged seam entering through `Q̂ = recorded Q(0.65)
  × r_max` (r_max from anchored, non-forced seams in `[Q/2; 2·Q]`, fallback
  `Q ≥ 1` when that band holds < 20 seams; the seam that sets r_max is
  named); chosen = smallest candidate strictly above the lower bound;
  coverage outranks the cost bound. Damaged seams come from the corpus's
  `results/*/replay.json` A/B arms (composed text ≠ bare text), or from
  `--damage-from DIR`.
- Output: tables + `results/<run-id>/qrecompute.json` (LOCAL-ONLY).

### `scan` — bundle mode (the #129 natural-find detector)

```bash
analyzer scan corpora/seam-study-01/bundles [--q-threshold 10.0] [--detail ID]
```

Parses every `session.json` (the real bundle shape, round-trip-guarded by
`SessionBundleRoundTripTest`), prints a tabular inspection, then the
**Q-scan**: every seam with `stitched` / `seamForced` / Q, flagging seams
below the configurable threshold (`LOWQ` — seams below the gate EXPECT a
stitch) plus `STITCHED-BUT-CLEAN` inconsistencies. This is the automated
natural-find detector for #129: real dictations whose seams fall below the
gate tell us where the real `qualityMin` boundary sits (the default is the
production gate, `FragmentPreparer.DEFAULT_QUALITY_MIN` = 20.0).

An unparseable `session.json` is **skipped with a stderr warning** — a corpus
is real material and one bad bundle must not blind the scan (live case:
2026-11-12, the 140-byte adb-error bundles above).

### `report` — provider-performance aggregation (#144c)

```bash
analyzer report corpora/seam-study-01/bundles
```

Per provider (baseUrl+model): sessions, fragments, audio seconds,
pre-roll seconds, stitched/forced seam counts, STT failures — and since
#148 the per-request STT timing: timed requests, mean request latency
(`req(s)`), mean real-time factor (`RTF` = request duration / audio
duration; `< 1` is faster than realtime, the serial pipeline's streaming
budget), mean upload size (`up(kB)`), plus the slowest request and worst
RTF across all sessions. Fragments without timing (legacy bundles) simply
contribute no timed request.

### `compare` — cross-corpus comparison

```bash
analyzer compare corpora/*/results/<run-id> [more dirs...] [--by-knob axisK]
```

Default: per corpus+class table (the #129 double-check — "does the
candidate hold in ALL corpora?"). `--by-knob K`: the response-curve port of
`analyze.py quality_modes` — per knob LEVEL the mean err/100w over reliable
runs, seam-duplication totals, unclean-seam counts, and the coordinate-
descent winner (minimal mean err/100w, tie-break lower duplication, then
closer to the production default, read from `RunCommand.Knobs.production()`).

### `pull` — adb encapsulation (owner decision 4)

```bash
analyzer pull --corpus seam-study-01 [--serial f6de166c]
```

Pulls `files/audio/<sessionId>/` (uploads/ + session.json) off a device
into `corpora/<name>/bundles/`. Encapsulates the hard-won adb gotchas:
`adb pull` is BLOCKED on these devices → `adb exec-out cat` per file
(binary-safe; `adb shell`'s pty would mangle WAV bytes); `adb shell ls`
listings are `\r`-stripped; every adb call redirects stdin from
`/dev/null`; the serial is pinned (`-s`, two devices usually attached:
`f6de166c` = OnePlus 7T, `R7SRB06XF5K` = A03).

**Only bundles are pulled**: a session dir without `session.json` (pre-#142:
`session.wav` + `fragments/`) is skipped with a note — it has no forensic
record, and pulling it used to write adb's "No such file" text into a 140-byte
`session.json` that then aborted every scan of the corpus (2026-11-12, 101 of
481 opo dirs).

### Timing analysis from bundles (the #124 / #116 evidence recipe)

`report` aggregates per-request latency, but the figures that explain the
USER EXPERIENCE — how long a fragment is, how long the tail is, how much of
the stop is real waiting — need the per-session timeline. `session.json` has
everything; this snippet reproduces the #124 measurements (317 clean
sessions: body 15.7/17.7/19.6 s p10/50/90, tail 3.4/7.9/18.1 s,
STOP→raw 0.94/1.65/3.13 s, backlog 4.0/10.7/22.0 audio seconds,
`t = 0.72 s + 2.77 %/s`):

```bash
python3 - <<'EOF' corpora/<name>/bundles
import json, glob, statistics as st, sys
from itertools import combinations

# PITFALL: session.json's endedAt is the SESSION END (after delivery), NOT the
# stop tap. Without pauses the tap is startedAt + last.endMs; the delta to the
# tail's sttSentAt is the local encode time, so 0..10 s is the sane band
# (outside = pause, process restore, clock skew).
body, tail, stop_raw, backlog, lat = [], [], [], [], []
for p in sorted(glob.glob(sys.argv[1] + '/*/session.json')):
    try:
        d = json.load(open(p))
    except Exception:
        continue
    frs = d.get('fragments') or []
    if isinstance(frs, dict):
        frs = [frs[k] for k in sorted(frs, key=int)]
    frs = [f for f in frs if f.get('startMs') is not None and f.get('endMs') is not None]
    if not frs or not d.get('startedAt'):
        continue
    dur = lambda f: (f['endMs'] - f['startMs']) / 1000.0
    last = frs[-1]
    tap = d['startedAt'] + last['endMs']
    if not last.get('sttSentAt') or not last.get('sttReceivedAt'):
        continue
    if not (0 <= (last['sttSentAt'] - tap) / 1000.0 <= 10):
        continue
    body += [dur(f) for f in frs[:-1]]
    tail.append(dur(last))
    stop_raw.append((last['sttReceivedAt'] - tap) / 1000.0)
    backlog.append(sum(dur(f) for f in frs
                       if not f.get('sttReceivedAt') or f['sttReceivedAt'] > tap))
    for f in frs:
        if f.get('sttSentAt') and f.get('sttReceivedAt') and dur(f) > 0:
            lat.append((dur(f), (f['sttReceivedAt'] - f['sttSentAt']) / 1000.0))

def stat(name, v):
    if not v:
        return
    v = sorted(v)
    q = lambda x: v[min(len(v) - 1, int(x * len(v)))]
    print(f'{name:42s} n={len(v):4d}  p10={q(.1):6.2f} p50={st.median(v):6.2f} p90={q(.9):6.2f}')

stat('fragment length, body (s)', body)
stat('fragment length, tail (s)', tail)
stat('STOP -> raw text (s)', stop_raw)
stat('backlog at the tap, audio seconds', backlog)
slopes = [(t2 - t1) / (L2 - L1) for (L1, t1), (L2, t2) in combinations(lat, 2) if abs(L2 - L1) > 1e-9]
b = st.median(slopes)
a = st.median([t - b * L for L, t in lat])
print(f't = {a:.2f} s + {100 * b:.2f} %/s')
EOF
```

Split by provider before trusting a cost model: `a` and `b` are per
provider **and per format** (OGG vs WAV), which is exactly how the app keys
its profile. The local encode rate is NOT in there — take it from
`logs/prepare*.json` (`encodeMs` vs `bytes`): OGG ≈ 7.9 % of the audio
length, WAV ≈ 0.1 %.

### `reconstruct` — bundles → session WAVs (#149)

```bash
analyzer reconstruct --corpus <name> [--session ID-SUBSTR] [--dry-run]
```

Rebuilds a **continuous session WAV** from every post-#142 bundle
(`uploads/` + `session.json` — the bundles have no `session.wav`), so the
daily driver's real dictations become corpus material for the #129
fragment-size sweep and future sizing studies:

- Tiling: fragments in index order; every composed `upload_*` carries the
  pre-roll in its head — cut it so the piece aligns with the PCM-derived
  `startMs`/`endMs` boundaries. WAV cuts the recorded `preRollMs` (exact
  there); a composed OGG upload's head is **measured** (#129): the recorded
  `preRollMs` is the Ogg granule estimate (980 ms for a 1000-ms pre-roll),
  and cutting it would leave ~20 ms of pre-roll at the piece start and trim
  it off the fragment end. The head is found by normalized cross-correlation
  against the tail of the previously aligned piece (validated peak), with a
  tail-aware length estimate `decoded − span − bare tail padding` as the
  fallback for quiet seams. A bare `frag_*` upload (degraded composition) is
  copied whole — it does NOT carry the head even though `preRollMs` is
  recorded.
- Format detection is **per fragment** from the `uploadFile` extension —
  never from `provider.compressAudio` (a session-start snapshot that is
  legitimately wrong in the two designed mixed-bundle cases: the OGG→WAV
  transcoder-fallback rebuild, and process-death recovery across a
  settings flip). WAV pieces cut pure-Kotlin (:core WavReader/WavWriter);
  OGG pieces decode via host **ffmpeg** (documented host dependency).
- **Strict gate (owner decision):** a bundle whose audio is incomplete —
  `sttError`, missing upload file, gap/overlap, or a piece deviating more
  than ±3 ms from its boundary span — is **discarded whole**. One exception
  is Opus frame quantization, not missing audio (#129, measured 2026-12-30):
  a decoded OGG piece's length is quantized to the 20-ms Opus frame grid —
  bare fragments overshoot by **+2.8 / +7.8 / +12.8 ms** or fall short by
  **−2.2 ms**, WAV pieces are 0 ms, and composed OGG pieces cut at their
  measured head carry a tail of **0.7–10.7 ms** or a **−4.3 ms** end-trim.
  An overshoot up to **40 ms** is trimmed back to the span and noted; a
  codec shortfall up to **10 ms** is restored to the span (noted) so the
  timestamp alignment holds; a longer shortfall is always fatal (a real
  gap). No splicing, no silence-fill; corpus material is never silently
  glued.
- Output: `wavs/<sessionId>.wav` (16 kHz mono s16le) + a manifest entry
  (class `reconstructed`, sha256, seconds — idempotent per path), so
  `analyzer run` consumes it like any corpus WAV. `--dry-run` validates
  and reports without writing.
- Privacy: reconstructions land under `corpora/` — LOCAL-ONLY, never
  committed.

Typical pipeline: `pull` → `reconstruct` → `run` (the fragment-size sweep).

### `drift` — weekly STT drift sweep (#356/#363)

```bash
analyzer drift [--repo DIR] [--weekday mon] [--today YYYY-MM-DD] \
    [--budget-usd 5.0] [--endpoint openrouter,groq,opencode] \
    [--baseline FILE] [--auth-file FILE] [--timeout 120] \
    [--gh GH] [--git GIT]
```

Step 0 of the weekly merged janitor/triage automation: it compares live
provider behaviour against the committed fingerprint baseline
(`scripts/stt-probe/fingerprint.tsv`, 831 keys) and keeps **at most one open
`STT drift ` issue** in the repository. It commits nothing, writes nothing
into the repository, updates no fingerprint, adds no label and closes
nothing. The Kotlin implementation lives in `analyzer/.../analyzer/drift/`
(`Fingerprint`, `DriftDiff`, `DriftMeasure`, `DriftIssue`, `DriftCommand`);
the shared probe engine (`Providers`, `Auth`, `ProbeHttp`, `ProbeRecords`,
`Fixtures`, `MatrixCells`) lives in `analyzer/.../analyzer/sttprobe/` and is
the base for the remaining `analyzer stt-probe` subcommands (#356 S2–S6).

Flags and defaults:

| Flag | Default | Meaning |
|---|---|---|
| `--repo DIR` | `user.dir` | repository clone for the gates and the `gh` calls |
| `--weekday DAY` | `mon` (env `DRIFT_WEEKDAY`) | weekday gate; `mon`/`tue`/… or a full day name; overridable at wiring |
| `--today YYYY-MM-DD` | local date | date override (tests, dry weekday checks) |
| `--budget-usd N` | **5.0** | per-run cap of the fresh ledger (5.0 USD, owner decision F2) |
| `--endpoint LIST` | `openrouter,groq,opencode` | scope of the baseline keys (824 keys / 224 app-relevant); the 7 other `endpoint_existence` keys stay out |
| `--baseline FILE` | `<repo>/scripts/stt-probe/fingerprint.tsv` | committed fingerprint baseline |
| `--auth-file FILE` | `~/.local/share/opencode/auth.json` | runtime credentials (`key` else `access`; `refresh` is never used) |
| `--timeout S` | `120` | per-request timeout (the control call and the catalog fetch use 30 s) |
| `--gh BIN` / `--git BIN` | `gh` / `git` | binaries for the issue handling and the dirty-clone gate |

Gates, in order (before any network, credential or `gh` access):

1. **Weekday gate** — local date (`--today` overrides); a different weekday
   prints `drift: skipped (not the selected weekday Mon)`.
2. **Dirty-clone gate** — read-only `git -C <repo> status --porcelain` and
   `git -C <repo> rev-list origin/main..HEAD`; anything local or unpushed
   prints `drift: skipped (clone not clean)`.
3. A fresh temp work directory is created per run under
   `/tmp/opencode-<user>` (else `java.io.tmpdir`), holds the ledger, pricing
   table, `fingerprint.jsonl`/`limits.jsonl` and the generated fixtures, and
   is deleted in `finally`.

Measurement and diff (port of the #347 harness `LiveMeasure`/`diff_fingerprints`):

- The scope is measured serially (C=1) with the committed speech probe
  (`scripts/stt-probe/audio/probe.{wav,ogg}` via `SttProbeAudio`): provider
  `endpoint_existence` probes (OAuth single-shot: control GET, invalid POST
  only after a 200 control), the `error_unknown_model` cell on a 3 s slice,
  the `limit_duration_bound` (300 s OGG via ffmpeg) and `limit_bytes_bound`
  (25 MiB WAV) probes and the 15 matrix axes; OpenRouter's derived
  `response_format` rule applies to `format_ogg`/`error_bad_format`. API-key
  requests retry HTTP 429 up to twice (Retry-After clamped 1..60 s).
- Catalog-first: the free OpenRouter `GET /models?output_modalities=transcription`
  snapshot fills `<work>/pricing.json` before measuring (best effort; without
  it the `$0.01/s` fallback applies and the cap stops the run).
- Every differing cell is re-measured **once**: equal to the fresh value =
  confirmed change, equal to the baseline = transient (not reported), anything
  else = unstable (infrastructure error). Credential failures on a previously
  working provider, `not measured (...)` cells, network errors and missing
  cells are infrastructure problems, never a provider change.
- Issue title: `STT drift <YYYY-MM-DD> (app-relevant)` iff at least one
  confirmed bullet is app-relevant, else `STT drift <YYYY-MM-DD> (observation)`.
  Body: `## Confirmed STT provider changes` with `### App-relevant` /
  `### Observation` sections (empty sections omitted), sorted bullets, no
  date.
- `gh` handling: `issue list --state open --limit 100 --json number,title,body,comments`,
  filter titles starting `STT drift `; create with `--body-file -` and **no
  labels and no milestone**; comment only new bullets (bullet identity = the
  full rendered line) in the same two-section shape; silent when the open
  issue already lists every changed cell; several open issues → the one with
  the highest overlap (tie: lowest number), never a second issue. A `gh`
  failure is reported in the status line, never thrown. It never closes,
  edits or labels.
- **Always exit 0** on every scheduled path (skip, no change, confirmed
  change, infrastructure, `gh` failure, unexpected exception) and prints one
  status line (`drift: …`); the line is optionally appended to
  `/tmp/opencode-<user>/stt-drift.log` outside the repository.

Wiring on the automation host (owner follow-up, not in git) — the merged
janitor/triage action runs drift first, then the triage guard, ordered with
`;` and bounded by `timeout` (never `&&`, a failed or slow drift must never
block the triage):

```sh
cd /home/georg/repos/georgernstgraf/polished-recognition
{ ./gradlew -q :analyzer:installDist && timeout --kill-after=1m 120m \
    analyzer/build/install/analyzer/bin/analyzer drift \
      --repo /home/georg/repos/georgernstgraf/polished-recognition \
      --weekday mon --timeout 30 ; } ;
/home/georg/repos/georgernstgraf/opencode-helpers/scripts/issue-triage-guard.sh \
  /home/georg/repos/georgernstgraf/polished-recognition
```

Host requirements for the scheduled run: a JVM 21 on `PATH`/`JAVA_HOME` for
`./gradlew` (the Java-21 toolchain) and for `bin/analyzer`; `ffmpeg` on
`PATH` (the 300 s OGG bound fixture); `gh` authenticated for the repository
(`issue list/create/comment` only); the runtime credential file with
`openrouter`, `groq` and `opencode` entries. The review date is the watch
line in `docs/ai/STATE.md` (wiring date + 3 months): prove the run reported
something useful or delete it.

### `stt-probe` — probe harness commands (#356 S2 / #364, S3 / #365, S4 / #366, S5 / #367, S6 / #368)

```bash
analyzer stt-probe endpoints [--out DIR] [--budget-usd 15.0] [--timeout 120] [--verbose]
analyzer stt-probe catalog   [--out DIR] [--budget-usd 15.0] [--timeout 120] [--verbose]
analyzer stt-probe matrix    --out DIR [--endpoint openrouter,groq] [--model M,...]
                             [--axis A,...] [--budget-usd 15.0] [--timeout 120] [--verbose]
analyzer stt-probe limits    --out DIR [--max-seconds 300] [--model M,...] [--bound-only]
                             [--budget-usd 15.0] [--timeout 120] [--verbose]
analyzer stt-probe snapshot  --from DIR --csv FILE
analyzer stt-probe fingerprint --from-csv CSV [--out TSV]
analyzer stt-probe defaults  --date YYYY-MM-DD [--baseline TSV] [--out FILE]
analyzer stt-probe self-test   # offline parity matrix (alias: stt-probe --self-test)
```

The subcommands of the former Python harness (`scripts/stt-probe/probe_stt.py`,
retired in #356 S6 / #368; git history and `docs/research/` keep the record),
ported onto the shared `analyzer/.../analyzer/sttprobe/`
engine (S1 `Providers`, `Auth`, `ProbeHttp`, `ProbeRecords`, `Fixtures`, `MatrixCells`).
No paid requests in tests: `endpoints` and `catalog` are free probes/snapshots;
`snapshot`, `fingerprint --from-csv` and `defaults` are offline (no network, no
credential access); `matrix` is the budget-capped paid sweep (never run live in
verification).

| Subcommand | What it does | Output |
|---|---|---|
| `endpoints` | per provider in the auth file (all providers in auth order / `PROVIDER_ORDER`): mandatory positive control `GET {base}/models`, then the structurally invalid `POST {base}/audio/transcriptions` (empty body, `text/plain`); OAuth entries are single-shot (probe only after a 200 control, never retried/re-sent); free existence labels `exists` / `no endpoint` / `unclear (...)` / `not checked (...)` / `not measured (no key)` | `<out>/endpoints.jsonl` (+ `ledger.json`), one print line per probed provider |
| `catalog` | snapshots OpenRouter `/audio/transcriptions/models` and `/models?output_modalities=transcription` (incl. `pricing.prompt`/`pricing.completion` → `pricing.json`) and Groq `/models`; credential-less providers are skipped | `<out>/catalog/<name>.json` (`retrievedAt`, `url`, `httpStatus`, `itemCount`, `label`, `body`; redacted-text body fallback), `<out>/pricing.json`, `<out>/catalog.jsonl` |
| `matrix` | catalog-driven capability-matrix sweep: 15 axes × model. Model sets: OpenRouter from the `catalog` snapshot `openrouter_models_output_modalities_transcription.json` (cheapest first), Groq whisper-family models from `catalog/groq_models.json` (built-in `whisper-large-v3-turbo`, `whisper-large-v3` fallback); non-catalog endpoints sweep the explicit `--model` list (skipped without one); `--model` restricts catalog endpoints, `--axis` restricts the cells. OpenRouter `format_ogg`/`error_bad_format` use the catalog-derived `response_format` (`verbose_json` unless only `json` is accepted). Pre-request budget check (`--budget-usd`, default 15.0; estimates from `pricing.json` + Groq per-second prices, `$0.01/s` fallback), budget-stopped rows `not measured (budget)` (no request), per-endpoint `error_unknown_model` cell (`probe-no-such-model-332`), JSONL rows with `params`/`format`/`bytes`/`durationS`/`responseFields`/`errorClass`/cost+source and central redaction | `<out>/matrix.jsonl` + `<out>/ledger.json`, print lines (`matrix <provider>: N models x M axes`, budget stop, `matrix done: …`); `--verbose` prints one line per cell |
| `limits` | byte and duration limit search up to the confirmed bounds. Targets: `openrouter` (`openai/whisper-large-v3-turbo`, `qwen/qwen-audio-3.1-asr-flash`) and `groq` (`whisper-large-v3-turbo`, `whisper-large-v3`), restricted by `--model`; credential-less providers are skipped. `--bound-only` sends only the two `*_bound` probes at exactly 300 s OGG / 25 MiB WAV (or `--max-seconds`); otherwise duration (`low = min(10, max)`, `high = max`, mid rounded to 0.1, tol `max(10, 5 %)`) and bytes (`low = 200 000`, `high = 25 MiB`, integer mid, tol `1 000 000`) are bisected over real generated payloads (`<out>/audio/limits/`, WAV via WavWriter + ffmpeg OGG libopus 24 kbps, cached per duration). OpenRouter `response_format` follows the transcription catalog snapshot (`verbose_json` unless only `json` is accepted). Per-step budget check (`--budget-usd`, default 15.0) with `not measured (budget)` rows and no request; classifications `limit found` / `upper bound reached` / `not measured (no accepted size)`; JSONL rows with `params`/`format`/`bytes`/`durationS`/`responseFields`/`errorClass`/cost+source and central redaction; summary records `limit_duration_summary`/`limit_bytes_summary` | `<out>/limits.jsonl` + `<out>/ledger.json` + generated files under `<out>/audio/limits/`, print lines (`limits <provider>/<model>: …`, per-mid lines, `limits done: ledger total … USD`) |
| `snapshot` | reads every `*.jsonl` in `--from` in sorted file order and writes one CSV row per parsed record (`CSV_COLUMNS` header, LF endings) | the `--csv` file; prints `snapshot: <n> rows -> <csv>` |
| `fingerprint --from-csv` | offline semantic fingerprint from the measurement CSV: skip list (`catalog`, `limit_duration*`, `limit_bytes*`), canonical tuple per `(provider, model, axis)`, identical duplicates collapse, conflicting duplicates keep the lexicographically greatest tuple, sorted keys/fields, `appRelevant` column | the deterministic TSV (`FINGERPRINT_COLUMNS` header, LF, trailing LF) into `--out`, stdout when `--out` is omitted |
| `defaults` | offline shipped STT defaults derived from the parsed fingerprint: only `baseline_verbose` / `response_format_json` / `param_prompt`; skip `:batch` models, `probe-no-such-model-332` and provider-level keys; `responseFormat` (`verbose_json`, or `json` on verbose refusal + accepted json) and `prompt` (`true`/`false`) rules, unproven = unknown/omitted; normalized base URLs via `BaseUrls.normalizeBaseUrl`; `fingerprintDate` on every entry | JSON `{"formatVersion": 1, "entries": {...}}` (sorted keys, indent 2, `ensure_ascii`, trailing LF) into `--out`, stdout when `--out` is omitted; `--baseline` defaults to `scripts/stt-probe/fingerprint.tsv` |
| `self-test` | offline parity self-test of the whole probe engine (125 checks, port of the retired Python harness `self_test()` matrix: redaction, endpoint labels, ledger/JSONL/CSV snapshot, cost parsing, multipart/WAV, 15 matrix cells, fingerprint canonicalisation and baseline byte-identity, defaults incl. committed byte-identity, drift diff/confirm, option defaults, exit-code convention, CPython-exact rounding tie cases); alias `--self-test` | `PASS <name>` / `FAIL <name> <detail>` per check, summary `all self-test checks PASS (offline, no network)`; exit 0 only when all pass, 1 otherwise; no network, no credentials (the committed-file checks run when the repo checkout is present) |

`--out` defaults to `/tmp/opencode-<user>/stt-probe` for `endpoints`/`catalog`;
`--from` to the same default; `--budget-usd` default 15.0; `--timeout` default 120 s (the
endpoint control and its invalid POST use the 30 s control timeout); `--max-seconds`
(limits) defaults to 300; `--verbose` is accepted.

`analyzer stt-probe self-test` (alias `analyzer stt-probe --self-test`) runs the offline
parity matrix (no network, no credentials; exit 0 all-pass, 1 any fail); it is wired into
JUnit (`SelfTestCommandTest`) so `./gradlew test` and the pre-push hook cover it. The
`scripts/pre-push` hook carries no extra CLI self-test line (#368 decision). Exit codes of
the whole `stt-probe` group: **0** success, **1** reserved, **2** environment / usage /
infrastructure error (the Kotlin convention; the retired Python harness exited 1 for
`SystemExit(str)` — recorded deviation, asserted in the self-test).

`matrix` reads the catalog step's artefacts (`catalog/*.json`, `pricing.json`) — run
`analyzer stt-probe catalog` into the same `--out` first; without the OpenRouter
snapshot it exits 2 with the harness message `run the catalog subcommand first (<path>
missing)` (a missing `groq_models.json` falls back to the two built-in whisper models).
Its inputs are the **external** fixture contract under `<out>/audio/` — `clip_3s.wav`,
`clip_3s_48k.wav`, `clip_3s.ogg`, `clip_3s.mp3` and `bad.wav` (built outside the tool
with espeak-ng + ffmpeg, documented in `scripts/stt-probe/README.md`; never committed
and never built here). Missing fixtures abort before any network call with `missing
audio fixtures: <paths> (build them under <out>/audio first)`. Like the harness, a
missing/invalid credential file or a missing OpenRouter catalog snapshot exits 2.

`limits` reads the same external fixture contract (`clip_3s.wav` and `clip_3s_48k.wav`
supply the PCM frames for the generated search payloads; `clip_3s.ogg`, `clip_3s.mp3`
and `bad.wav` are required by the shared contract but not used by the search). Its
OpenRouter `response_format` override uses the catalog snapshot
`catalog/openrouter_audio_transcriptions_models.json` when present and otherwise
falls back to `verbose_json`; `--max-seconds` defaults to 300. It is a budget-capped
paid search (never run live in verification); `--bound-only` sends the two bound
probes without bisection.

`defaults` requires `--date YYYY-MM-DD` (validated as a real calendar date) and exits 2
with a `defaults:` message on stderr for a missing/malformed date, missing/malformed
baseline or unknown provider; `fingerprint` exits 2 with a `fingerprint:` message for a
missing CSV or a missing/conflicting mode. Neither writes into the repository on its own.

Byte-identity re-pin checks (offline, pinned by `FingerprintCommandTest` and
`DefaultsCommandTest`):

```bash
analyzer stt-probe fingerprint --from-csv \
  docs/research/2026-12-stt-endpoints-measurements.csv --out /tmp/opencode-georg/fp.tsv
cmp /tmp/opencode-georg/fp.tsv scripts/stt-probe/fingerprint.tsv        # identical (832 lines, 831 keys, 224 app-relevant)

analyzer stt-probe defaults --baseline scripts/stt-probe/fingerprint.tsv \
  --date 2026-12-29 --out /tmp/opencode-georg/defaults.json
cmp /tmp/opencode-georg/defaults.json \
  core/src/main/resources/com/georgernstgraf/polishedrecognition/stt-defaults.json  # identical (50 entries)
```

Credentials: the runtime auth file `~/.local/share/opencode/auth.json` only (`key`
wins over `access`; `refresh` is never used as a credential; every secret value is
registered for redaction before any output). `snapshot` registers the exact secrets
when the file exists (best effort — a missing/bad auth file never fails the export)
and **re-redacts `errorText` on export**, even for hand-edited/foreign rows: a
double-redaction layer against a leak from older tool versions. `params` and
`responseFields` are compact sorted JSON cells, nulls become empty CSV cells.

## The loop-mask port (the analysis heart)

- **`:core` `pipeline/LoopMask`** — `loop_spans`/`compress_loops`, verbatim
  from `analyze.py`: phrase runs of length 1–8 repeated ≥ 4× compressed to
  one `<loop>` sentinel BEFORE any diff. Unit-tested in `:core`
  (`LoopMaskTest`); doubles as the #123 production loop-guard core.
- **`:analyzer` `analysis/`** — the rest of the proven logic: the seam
  attribution (`attribute`, LCS-diff opcodes mapped onto fragment
  boundaries — replace vs delete+insert decompositions yield identical
  extra/missing sums), seam cleanliness (`SeamOverlap` = the REAL Kotlin
  metric via `:core`, plus the `word_split_flag` heuristic), the
  statistics (`pct` ceil-index percentiles, `median`, average-rank
  `spearman`), and the reliability filter (ratio ∈ [0.80, 1.25]).

The #129 fixture (`tools/seam-study/testdata/quality-fixture/`, mirrored
into `src/test/resources/quality-fixture/`) is the regression: every value
the Python `--selftest` asserts is asserted against the Kotlin port.

## Caveats (carried over verbatim — read before trusting a number)

- **The reference is not ground truth.** It is the same Whisper on the same
  audio as one big block; it loops/hallucinates on repetitive, musical or
  noisy content and its VAD collapses on long uploads (hence the ≤300-s
  slices). The analyzer loop-masks BOTH texts and flags runs whose
  reference word count diverges from the join's.
- Absolute error rates are inflated by legitimate rewordings; the TRENDS
  are the signal.
- Korpus #1 was selected from metadata only (no listening); the `en_`
  classes are largely detected as German — labels are unreliable,
  conclusions are not. `en_interview` is the weakest class (a comedy act,
  not a real interview).
- gregor is strictly serial (C=1) and its `vad_filter=True` is hardcoded —
  the reason for the slice cap and the serial request discipline.
