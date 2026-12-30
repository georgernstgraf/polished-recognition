# stt-probe — non-streaming STT endpoint probe harness (#332; Kotlin since #356/#368)

The probe harness measures, once and reproducibly, what the reachable
**non-streaming** OpenAI-compatible `/audio/transcriptions` endpoints can do:
endpoint existence, request encodings (multipart vs. JSON `input_audio` base64),
`response_format` behaviour incl. exact error texts, response fields, parameter
pass-through, audio formats, byte/duration limits and error cases.

**The tool is the Kotlin CLI in the `:analyzer` module** (`analyzer stt-probe …`
and the weekly `analyzer drift` sweep). The canonical command reference is
[`analyzer/README.md`](../../analyzer/README.md) (`drift` and `stt-probe`
sections); the shared probe engine lives in
`analyzer/src/main/kotlin/com/georgernstgraf/polishedrecognition/analyzer/sttprobe/`
and the drift command in `.../analyzer/drift/`.

This directory holds the durable, committed data artefacts of the harness:
the speech probe (`audio/probe.{wav,ogg}`) and the fingerprint baseline
(`fingerprint.tsv`). The harness never contains credentials and never commits
raw measurement data. Audio is not committed either with **one exception**:
the durable speech probe `scripts/stt-probe/audio/probe.wav` and `probe.ogg`
(owner decision 2026-12-29, #347; see "Audio probe" below). The produced report
lives at `docs/research/2026-12-stt-endpoints.md`; the derived, redacted
measurement series is versioned as
`docs/research/2026-12-stt-endpoints-measurements.csv`.

## Running

Build the distribution once and run the CLI:

```bash
./gradlew :analyzer:installDist
analyzer/build/install/analyzer/bin/analyzer stt-probe self-test   # offline, no network
analyzer/build/install/analyzer/bin/analyzer stt-probe endpoints --out /tmp/opencode-georg/stt-probe
analyzer/build/install/analyzer/bin/analyzer stt-probe catalog   --out /tmp/opencode-georg/stt-probe
analyzer/build/install/analyzer/bin/analyzer stt-probe limits    --budget-usd 15 --max-seconds 300 --out /tmp/opencode-georg/stt-probe
analyzer/build/install/analyzer/bin/analyzer stt-probe matrix    --budget-usd 15 --out /tmp/opencode-georg/stt-probe
analyzer/build/install/analyzer/bin/analyzer stt-probe snapshot  --from /tmp/opencode-georg/stt-probe \
        --csv docs/research/2026-12-stt-endpoints-measurements.csv
analyzer/build/install/analyzer/bin/analyzer stt-probe fingerprint \
        --from-csv docs/research/2026-12-stt-endpoints-measurements.csv \
        --out scripts/stt-probe/fingerprint.tsv                 # offline
analyzer/build/install/analyzer/bin/analyzer stt-probe defaults --date 2026-12-29 \
        --out core/src/main/resources/com/georgernstgraf/polishedrecognition/stt-defaults.json  # offline

# weekly drift sweep (scheduled path, step 0 of the merged janitor/triage job):
analyzer/build/install/analyzer/bin/analyzer drift --repo . --weekday mon
```

`stt-probe self-test` (alias `stt-probe --self-test`) is the offline parity
matrix (125 checks, no network, no credentials): the ported check matrix of the
retired Python harness `self_test()` plus the Kotlin exit-code convention and
the CPython-exact rounding tie cases. It prints one `PASS <name>` /
`FAIL <name> <detail>` line per check and
`all self-test checks PASS (offline, no network)` when every check passed. It
is also wired into JUnit (`SelfTestCommandTest`), so `./gradlew test` and the
`pre-push` hook run it; `scripts/pre-push` carries no separate CLI self-test
line (decision #368). The committed-file checks (fingerprint and defaults
byte-identity) run when the repository checkout is present.

Options (`--budget-usd`, `--timeout`, `--verbose`) follow the subcommand.

### Exit codes

- **0** — success (`self-test`: all checks pass).
- **1** — reserved (`self-test`: at least one check failed; the retired Python
  harness also used 1 for a confirmed drift diff — that path is `analyzer drift`
  now, which always exits 0 and prints one status line).
- **2** — environment / usage / infrastructure error: unknown or missing
  subcommand, invalid option value, missing/malformed input file, missing
  credentials, missing external audio fixtures, missing catalog snapshot.
  **Recorded deviation from the Python harness** (#364/#365/#366/#368): Python
  `SystemExit(str)` exited 1 for these; the Kotlin `stt-probe` convention is
  exit 2. Representative cases are asserted in the self-test
  (`exitcode-*`, `defaults-*-exit2`, `fingerprint-requires-mode`).

## Subcommands

| Subcommand | What it does | Cost |
|---|---|---|
| `endpoints` | Free existence probe per provider from the credential file: mandatory `GET {base}/models` **positive control** with the same credential, then a structurally invalid `POST {base}/audio/transcriptions` (empty body, no file part, no model). Labels: control 200 + probe 400/401/422 ⇒ `exists`; control 200 + probe 404/405/501 ⇒ `no endpoint`; control 200 + any other status ⇒ `unclear (<status>)`; control not 200 ⇒ `unclear (auth/base)` (an unauthenticated 401 proves nothing). OAuth entries are single-shot. Writes `endpoints.jsonl` + ledger. | free |
| `catalog` | Snapshot of OpenRouter `GET /audio/transcriptions/models` and `GET /models?output_modalities=transcription`, and Groq `GET /models`; writes `catalog/<file>.json` with the retrieval date and the `pricing.json` price table for estimates. | free |
| `matrix` | Capability matrix per endpoint × model, cheapest models first. Endpoints default to `openrouter,groq` (models from their catalogs); any other `--endpoint` has no catalog — pass `--model` with explicit names and that list IS the sweep set. Axes: multipart baseline (`file` + `model` + `response_format=verbose_json`), JSON body (`input_audio.data` base64 + `format`), `response_format` sweep (`json`/`verbose_json`/`text`/`srt`/`vtt`), parameters (`language`, `prompt`, `keyterms`, `temperature`, `timestamp_granularities`, `diarize`, one unknown field for schema strictness), formats (WAV 16 kHz, OGG Opus 24 kbps), error cases (text bytes as `.wav`, unknown model). Requires the catalog step in the same `--out` and the external fixture contract under `<out>/audio/` (below). | paid, budget-capped |
| `limits` | Byte and duration limit search by bisection on the cheapest representative models: duration on OGG Opus 24 kbps up to `--max-seconds` (confirmed bound 300 s), bytes on a 48 kHz WAV up to the confirmed 25 MiB bound; `--bound-only` sends only the two bound probes. Anything above the bound is reported as `not measured (upper bound)`. Requires the external fixture contract. | paid, budget-capped |
| `snapshot` | Derives the **redacted** CSV from all `*.jsonl` files in the output dir (one row per measurement, measurement fields only; `errorText` is re-redacted on export even for foreign rows). | free |
| `fingerprint --from-csv` | Offline deterministic provider fingerprint TSV from a measurement CSV (no network, no credential access). | offline |
| `defaults` | Offline shipped STT defaults JSON derived from the committed fingerprint: one deterministic entry per measured endpoint (normalized base URL) and model with the two app-relevant dimensions `responseFormat` and `prompt` plus `fingerprintDate`. No network, no credential access, no budget ledger. `--date YYYY-MM-DD` is **required**; `--baseline` defaults to `fingerprint.tsv`; `--out` omitted writes to stdout. | offline, free |
| `self-test` | Offline parity self-test of the whole probe engine (alias `--self-test`; 125 checks; exit 0 all-pass / 1 any fail). | offline, free |

The weekly drift diff of the #347 fingerprint contract is
`analyzer drift` (`--baseline`, `--endpoint`, `--budget-usd` default **5.0 USD
per run**, weekday gate, dirty-clone gate, confirm-once diff, at most one open
`STT drift ` issue via `gh`; always exit 0 with one status line). Flags, gates,
issue body/title, host requirements and the wiring command are documented in
[`analyzer/README.md`](../../analyzer/README.md) (`drift` section).

## External audio fixtures (matrix / limits)

`matrix` and `limits` take their input clips from the output directory under
`<out>/audio/`; they are **read-only**, **never committed** and **never built
by the tool** (the historical #332 "Schritt 2" provenance: `espeak-ng` + `ffmpeg`):

- `clip_3s.wav` — 3 s 16 kHz mono 16-bit speech
- `clip_3s_48k.wav` — 3 s 48 kHz mono 16-bit speech
- `clip_3s.ogg` — OGG Opus 24 kbps
- `clip_3s.mp3` — MP3
- `bad.wav` — the literal 37 bytes `not a valid audio file (#347 probe)\n`

A missing fixture aborts before any network call with `missing audio fixtures:
<paths> (build them under <out>/audio first)`. The generated limit payloads
live under `<out>/audio/limits/`.

## Audio probe

One durable speech probe is versioned in the repository so later tickets
reference it and never copy it (owner decision 2026-12-29, #347):

- `scripts/stt-probe/audio/probe.wav` — PCM 16 kHz, mono, 16-bit (RIFF/WAVE),
  395 842 bytes, 12.368 s,
  SHA-256 `6c6077da4f34624953260cafae07a1760f724447f55c83d0c317dfad95528fe5`
- `scripts/stt-probe/audio/probe.ogg` — OGG Opus (nominal 24 kbps; libopus
  VBR, about 21.7 kbit/s average), mono, 33 497 bytes, 12.374 s,
  SHA-256 `1932749f95e7b5ececc11e21c3e0057355fa1a978001cf9759ca806753534126`

Generated on think with `espeak-ng` 1.52.0 and `ffmpeg` (libopus) following
the #332 method. Sentence (voice `en-us`, rate `-s 115`; 150 gave 9.37 s,
below the 10–15 s target):

> The morning train leaves the quiet station on time while the river runs
> past the old stone bridge and the city slowly wakes under a clear blue sky.

Exact commands:

```bash
espeak-ng -v en-us -s 115 -w /tmp/opencode-georg/issue-347/probe_raw.wav \
  "The morning train leaves the quiet station on time while the river runs past the old stone bridge and the city slowly wakes under a clear blue sky."
ffmpeg -y -v error -i /tmp/opencode-georg/issue-347/probe_raw.wav \
  -ar 16000 -ac 1 -c:a pcm_s16le scripts/stt-probe/audio/probe.wav
ffmpeg -y -v error -i scripts/stt-probe/audio/probe.wav \
  -c:a libopus -b:a 24k -ac 1 scripts/stt-probe/audio/probe.ogg
```

The `:core` module packages these two files as classpath resources
(`processResources`, `SttProbeAudio`); they remain the only copy.

## Fingerprint

`scripts/stt-probe/fingerprint.tsv` is the committed provider fingerprint
baseline (TSV with header, LF line endings): columns `provider`, `model`,
`axis`, `appRelevant`, `httpStatus`, `classification`, `errorClass`,
`responseFields`. It is generated offline from
`docs/research/2026-12-stt-endpoints-measurements.csv`:

```bash
analyzer/build/install/analyzer/bin/analyzer stt-probe fingerprint \
  --from-csv docs/research/2026-12-stt-endpoints-measurements.csv \
  --out scripts/stt-probe/fingerprint.tsv
```

Canonical rule: one line per `(provider, model, axis)` sorted by that triple;
`appRelevant` is `true` exactly for the six axes `baseline_verbose`,
`response_format_json`, `param_prompt`, `format_ogg`, `limit_duration_bound`
and `limit_bytes_bound`; `httpStatus`, `classification` and `errorClass` are
strings (`""` when empty); `responseFields` is the sorted list of response
field names from the row's `responseFields._keys`, joined with `,` (`""` when
absent). No timestamps, latency or cost columns. Identical duplicate rows
collapse; conflicting duplicates reduce deterministically to the
lexicographically greatest tuple (the committed baseline has no conflicting
key after the skip list). Bookkeeping/bisection axes are skipped: `catalog`,
`limit_duration`, `limit_bytes`, `limit_duration_summary`,
`limit_bytes_summary`. Two offline runs produce byte-identical files: 832
lines (header + 831 keys, of which 224 have `appRelevant=true`).

## Defaults

`defaults` derives the shipped STT defaults from the committed fingerprint
(`scripts/stt-probe/fingerprint.tsv`) and writes
`core/src/main/resources/com/georgernstgraf/polishedrecognition/stt-defaults.json`
(a `:core` Java resource; #355 reads it through
`SttDefaults::class.java.classLoader.getResourceAsStream("com/georgernstgraf/polishedrecognition/stt-defaults.json")`).
Regenerate with:

```bash
analyzer/build/install/analyzer/bin/analyzer stt-probe defaults \
  --baseline scripts/stt-probe/fingerprint.tsv \
  --date 2026-12-29 \
  --out core/src/main/resources/com/georgernstgraf/polishedrecognition/stt-defaults.json
```

JSON shape: top-level `formatVersion` (`1`) and `entries` only — no top-level
date. `entries` is keyed by the normalized base URL, then by model; each entry
carries `responseFormat`, `prompt` and `fingerprintDate` (the `--date` value,
repeated on every entry). `--date` has no default, so a stale date cannot go
unnoticed. Keys are sorted, indent 2, trailing LF: the output is byte
deterministic.

Rules:

- Only models with at least one of the three axes `baseline_verbose`,
  `response_format_json` or `param_prompt` are considered; provider-level keys
  (`model == ""`) are skipped.
- Models ending in `:batch` and the harness probe model
  `probe-no-such-model-332` are skipped **by name** before deriving dimensions.
- `responseFormat`: `"verbose_json"` when `baseline_verbose` is HTTP 200 +
  `ok`; `"json"` when `baseline_verbose` is a refusal (HTTP 400 and not `ok`)
  AND `response_format_json` is HTTP 200 + `ok`; otherwise omitted (unknown).
- `prompt`: `true` when `param_prompt` is HTTP 200 + `ok`; `false` when
  `param_prompt` is a refusal (HTTP 400 and not `ok`); otherwise omitted.
- An omitted dimension means unknown; an entry with no known dimension is
  omitted.
- The base URL comes from the harness `PROVIDER_BASE` table, normalized by
  `:core` `BaseUrls.normalizeBaseUrl` (trim whitespace, strip trailing slashes,
  lowercase scheme and authority, keep path case, append exactly one `/`). An
  unknown provider stops the command with exit code 2.

On the committed baseline the output has **50 entries**: 41 `openrouter`
(`https://openrouter.ai/api/v1/`), 7 `opencode`
(`https://opencode.ai/inference/openai/v1/`) and 2 `groq`
(`https://api.groq.com/openai/v1/`). Exit codes: 0 green, 2 usage/environment
error (`defaults:` on stderr — missing or malformed `--date`, missing or
malformed baseline, unknown provider).

## Credentials

Read **only at runtime** from `~/.local/share/opencode/auth.json`. A credential
value never appears in a log line, in the JSONL rows, in the CSV snapshot or
in the repository: every error body is scrubbed of the exact secret values and
of well-known token shapes, then truncated to 300 characters (on write in
`baseRecord` and again on export in `snapshot`).

`key` (api) wins over `access` (oauth); the `refresh` value is registered for
redaction but is **never** used as a credential. An OAuth entry bypasses the
429 retry loop (single-shot request): the positive control `GET {base}/models`,
plus the probe only if that control answered 200 — so an unchanged `access`
value goes out at most twice per run — and its `refresh` value is never
touched, sent or used.

## Budget ledger

Every request is checked against the hard total cap **before** it is sent
(default 15 USD for `stt-probe` subcommands, 5.0 USD for `analyzer drift`,
`--budget-usd` overrides). The ledger resumes across runs and subcommands from
the existing `*.jsonl` files in the output dir — it is never reset; `drift`
uses a fresh temporary work dir per run. A request that would exceed the cap
is not sent; its cell is recorded with the label `not measured (budget)`. Each
row carries `costUsd` (from `usage.cost` when the provider reports it,
otherwise a duration × price estimate) and `cumulativeCostUsd`. Serial
requests only (C=1); HTTP 429 is retried after `Retry-After` (capped wait),
with a fixed per-request timeout. Cost rounding uses CPython-exact `round`
(`BigDecimal(double)` half-even; #368).

## Output

* Raw measurement rows: `<out>/*.jsonl` (`endpoints.jsonl`, `catalog.jsonl`,
  `matrix.jsonl`, `limits.jsonl`) — **never committed**.
* Catalog snapshots, pricing table, ledger, audio fixtures and generated
  limit-test files: under `<out>/` — **never committed** (the one committed
  audio exception is the probe under `scripts/stt-probe/audio/`).
* Versioned measurement artefacts: the redacted CSV snapshot
  `docs/research/2026-12-stt-endpoints-measurements.csv` (columns: `timestamp`,
  `run`, `provider`, `host`, `model`, `axis`, `encoding`, `format`, `bytes`,
  `durationS`, `params`, `httpStatus`, `controlStatus`, `elapsedMs`,
  `classification`, `errorClass`, `errorText`, `responseFields`,
  `usageCostUsd`, `costUsd`, `costSource`, `cumulativeCostUsd`) and the
  fingerprint baseline `scripts/stt-probe/fingerprint.tsv`.

Row labels are English and pinned: `ok`, `exists`, `no endpoint`,
`not checked`, `not measured (budget)`, `not measured (upper bound)`,
`not measured (no key)`, `upper bound reached`, `limit found`,
`unclear (auth/base)`, `unclear (<status>)`.

## History

The Python harness `scripts/stt-probe/probe_stt.py` (#332, extended in #344,
#347, #352) was rewritten in Kotlin in `:analyzer` across the #356 sub-issues
(S1–S5, #363–#367) and retired on 2026-12-30 with #368 (S6); the file is gone
from the tree and git history keeps it. Its `self_test()` check matrix lives
on as `analyzer stt-probe self-test`. The committed measurement artefacts
above and the report `docs/research/2026-12-stt-endpoints.md` (with the CSV)
remain the record of the 2026-12 sweeps.
