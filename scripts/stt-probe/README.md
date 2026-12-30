# stt-probe — non-streaming STT endpoint probe harness (#332)

Stdlib-only Python 3 harness that measures, once and reproducibly, what the
reachable **non-streaming** OpenAI-compatible `/audio/transcriptions` endpoints
can do: endpoint existence, request encodings (multipart vs. JSON
`input_audio` base64), `response_format` behaviour incl. exact error texts,
response fields, parameter pass-through, audio formats, byte/duration limits
and error cases.

The harness never contains credentials and never commits raw measurement data.
Audio is not committed either with **one exception**: the durable speech probe
`scripts/stt-probe/audio/probe.wav` and `probe.ogg` (owner decision 2026-12-29,
#347; see "Audio probe" below). The produced report lives at
`docs/research/2026-12-stt-endpoints.md`; the derived, redacted measurement
series is versioned as
`docs/research/2026-12-stt-endpoints-measurements.csv`, and the provider
fingerprint baseline as `scripts/stt-probe/fingerprint.tsv`.

## Running

```bash
python3 scripts/stt-probe/probe_stt.py --self-test          # offline, no network
python3 scripts/stt-probe/probe_stt.py endpoints --out /tmp/opencode-georg/stt-probe
python3 scripts/stt-probe/probe_stt.py catalog   --out /tmp/opencode-georg/stt-probe
python3 scripts/stt-probe/probe_stt.py limits    --budget-usd 15 --max-seconds 300 --out /tmp/opencode-georg/stt-probe
python3 scripts/stt-probe/probe_stt.py matrix    --budget-usd 15 --out /tmp/opencode-georg/stt-probe
python3 scripts/stt-probe/probe_stt.py snapshot  --from /tmp/opencode-georg/stt-probe \
        --csv docs/research/2026-12-stt-endpoints-measurements.csv
python3 scripts/stt-probe/probe_stt.py fingerprint \
        --from-csv docs/research/2026-12-stt-endpoints-measurements.csv \
        --out scripts/stt-probe/fingerprint.tsv                 # offline
python3 scripts/stt-probe/probe_stt.py defaults --date 2026-12-29 \
        --out core/src/main/resources/com/georgernstgraf/polishedrecognition/stt-defaults.json  # offline
python3 scripts/stt-probe/probe_stt.py fingerprint --diff \
        --baseline scripts/stt-probe/fingerprint.tsv \
        --endpoint groq --model whisper-large-v3-turbo \
        --out /tmp/opencode-georg/issue-347/smoke --budget-usd 0.05 --verbose  # paid
```

Options (`--budget-usd`, `--timeout`, `--verbose`) may follow the subcommand.
Exit codes: 0 green, 1 a check failed / confirmed drift, 2 usage/environment
error.

## Subcommands

| Subcommand | What it does | Cost |
|---|---|---|
| `endpoints` | Free existence probe per provider from the credential file: mandatory `GET {base}/models` **positive control** with the same credential, then a structurally invalid `POST {base}/audio/transcriptions` (empty body, no file part, no model). Labels: control 200 + probe 400/401/422 ⇒ `exists`; control 200 + probe 404/405/501 ⇒ `no endpoint`; control 200 + any other status ⇒ `unclear (<status>)`; control not 200 ⇒ `unclear (auth/base)` (an unauthenticated 401 proves nothing). | free |
| `catalog` | Snapshot of OpenRouter `GET /audio/transcriptions/models` and `GET /models?output_modalities=transcription`, and Groq `GET /models`; writes `catalog/<file>.json` with the retrieval date and the `pricing.json` price table for estimates. | free |
| `matrix` | Capability matrix per endpoint × model, cheapest models first. Endpoints default to `openrouter,groq` (models from their catalogs); any other `--endpoint` has no catalog — pass `--model` with explicit names and that list IS the sweep set. Axes: multipart baseline (`file` + `model` + `response_format=verbose_json`), JSON body (`input_audio.data` base64 + `format`), `response_format` sweep (`json`/`verbose_json`/`text`/`srt`/`vtt`), parameters (`language`, `prompt`, `keyterms`, `temperature`, `timestamp_granularities`, `diarize`, and one unknown field for schema strictness), formats (WAV 16 kHz, OGG Opus 24 kbps), error cases (text bytes as `.wav`, unknown model). | paid, budget-capped |
| `limits` | Byte and duration limit search by bisection on the cheapest representative models: duration on OGG Opus 24 kbps up to `--max-seconds` (confirmed bound 300 s), bytes on a 48 kHz WAV up to the confirmed 25 MB bound. Anything above the bound is reported as `not measured (upper bound)`. | paid, budget-capped |
| `snapshot` | Derives the **redacted** CSV from all `*.jsonl` files in the output dir (one row per measurement, measurement fields only). | free |
| `fingerprint` | Offline from a CSV (`--from-csv`) or live drift diff against the committed baseline (`--diff`). `--from-csv` writes the deterministic provider fingerprint with no network and no credential access. `--diff` measures the baseline cells in the filter scope, compares, re-measures each differing cell once and reports only confirmed changes. Default cap **0.20 USD per run** (`--budget-usd`); `--out` is required and must be a fresh working directory. | offline / paid, budget-capped |
| `defaults` | Offline shipped STT defaults derived from the committed fingerprint: one deterministic entry per measured endpoint (normalized base URL) and model with the two app-relevant dimensions `responseFormat` and `prompt` plus `fingerprintDate`. No network, no credential access, no budget ledger. `--date YYYY-MM-DD` is **required**; `--baseline` defaults to `fingerprint.tsv`; `--out` omitted writes to stdout. | offline, free |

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

## Fingerprint

`scripts/stt-probe/fingerprint.tsv` is the committed provider fingerprint
baseline (TSV with header, LF line endings): columns `provider`, `model`,
`axis`, `appRelevant`, `httpStatus`, `classification`, `errorClass`,
`responseFields`. It is generated offline from
`docs/research/2026-12-stt-endpoints-measurements.csv`:

```bash
python3 scripts/stt-probe/probe_stt.py fingerprint \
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
python3 scripts/stt-probe/probe_stt.py defaults \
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
- The base URL comes from the harness `PROVIDER_BASE` table, normalized by a
  Python counterpart of `SettingsStore.normalizeBaseUrl` (trim whitespace,
  strip trailing slashes, lowercase scheme and authority, keep path case,
  append exactly one `/`). An unknown provider stops the command with exit
  code 2.

On the committed baseline the output has **50 entries**: 41 `openrouter`
(`https://openrouter.ai/api/v1/`), 7 `opencode`
(`https://opencode.ai/inference/openai/v1/`) and 2 `groq`
(`https://api.groq.com/openai/v1/`). Exit codes: 0 green, 2 usage/environment
error (`defaults:` on stderr — missing or malformed `--date`, missing or
malformed baseline, unknown provider).

## Drift diff

> **Scheduled path since #356/#363:** the weekly drift sweep runs as
> `analyzer drift` in the `:analyzer` module (Kotlin, shared probe engine in
> `analyzer/.../analyzer/sttprobe/`, documented in `analyzer/README.md`). The
> Python harness below stays in place and green until its retirement sub-issue
> (#356 S6); `fingerprint --diff` and `analyzer drift` share the same #347
> fingerprint contract.

`fingerprint --diff --out <fresh-dir>` measures the baseline cells in the
chosen scope with the committed probe (`audio/probe.wav` and
`audio/probe.ogg`; no `<out>/audio` fixtures are needed — only temporary work
files are written under `<out>/audio/`: `bad.wav`, the limit work files and
`probe_slice_3s.wav`). The fresh directory must be empty so the ledger starts
at 0; the per-run cap is 0.20 USD by default (`--budget-usd` overrides; the
smoke used 0.05). Filters `--endpoint`, `--model`, `--axis` restrict
measurement and comparison; `--model` selects model-bearing keys only; the
provider-level keys `endpoint_existence` and `error_unknown_model` follow
`--endpoint` and, when `--model` is given, are kept only for providers with at
least one selected model-bearing key.

The provider-level `error_unknown_model` cell sends a 3 s slice of the probe
(`<out>/audio/probe_slice_3s.wav`), matching the baseline's 3 s fixture, so
the cost estimate and the request agree. A 200 answer for this cell is charged
at its `usage.cost` when the body reports one, otherwise at the estimate.

Pricing precondition: a fresh `--out` contains no `pricing.json`. Only Groq
models have a built-in price table; OpenRouter cells are priced from
`pricing.json`, so run the free `catalog` snapshot into the same directory
first (`python3 scripts/stt-probe/probe_stt.py catalog --out <fresh-dir>`).
Without it every OpenRouter cell is estimated at the unknown-price fallback
$0.01/s (a 300 s bound cell at $3.00) and the run exits 2 under the 0.20 cap.
`opencode` and the other providers without a price source cannot be measured
under the 0.20 cap.

Confirmation rule: every differing cell is re-measured exactly **once**. A
re-measurement equal to the fresh value is a confirmed change (exit 1); equal
to the baseline it is transient and not reported (exit 0); anything else is an
unstable measurement (exit 2). Credentials are read at runtime; an OAuth
`refresh` value is never sent or used as a credential (`credential_for` returns
only `key` or `access`). A credential failure (no credential, HTTP 401/403,
`unclear (auth/base)`, `not checked (http 401)`) on a provider with at least
one successful baseline cell is an infrastructure problem (exit 2), never a
change.

Exit codes:

- **0** — no confirmed change (or only transient diffs); stdout prints
  `fingerprint: no change (<n> cells compared, <k> transient)`.
- **1** — at least one confirmed change; stdout is the deterministic Markdown
  issue body (`## Confirmed STT provider changes`, with `### App-relevant` and
  `### Observation` sections, empty sections omitted; cells sorted by
  `(provider, model, axis)`; no date — the report ticket sets the title date).
- **2** — infrastructure problem on stderr and no stdout body: usage error,
  missing baseline, unreadable CSV, missing probe files, missing credentials,
  network error, unmeasured cell (`not measured (...)`, including budget or
  no key), cap reached, credential failure on a previously working endpoint,
  or an unstable re-measurement. Every failure in the `--diff` wrapper maps
  to exit 2.

Example invocation (the #347 smoke run):

```bash
python3 scripts/stt-probe/probe_stt.py fingerprint --diff \
  --baseline scripts/stt-probe/fingerprint.tsv \
  --endpoint groq --model whisper-large-v3-turbo \
  --out /tmp/opencode-georg/issue-347/smoke --budget-usd 0.05 --verbose
```

## Credentials

Read **only at runtime** from `~/.local/share/opencode/auth.json`. A credential
value never appears in a log line, in the JSONL rows, in the CSV snapshot or
in the repository: every error body is scrubbed of the exact secret values and
of well-known token shapes, then truncated to 300 characters (on write in
`base_record` and again on export in `snapshot`).

An OAuth entry bypasses the 429 retry loop (single-shot `http_request`, never
`request_with_retry`): the positive control `GET {base}/models`, plus the probe
only if that control answered 200 — so an unchanged `access` value goes out at
most twice per run, and its `refresh` value is never touched, sent or used as
a credential (`credential_for` returns only `key` or `access`). In the #332
measurement the `access` value went out **twice, unchanged**, to
`api.githubcopilot.com` (`GET /models` → 200, `POST /audio/transcriptions` →
404).

## Budget ledger

Every request is checked against the hard total cap **before** it is sent
(default 15 USD, `--budget-usd`). The ledger resumes across runs and
subcommands from the existing `*.jsonl` files in the output dir — it is never
reset. A request that would exceed the cap is not sent; its cell is recorded
with the label `not measured (budget)`. Each row carries `costUsd` (from
`usage.cost` when the provider reports it, otherwise a duration × price
estimate) and `cumulativeCostUsd`. Serial requests only (C=1); HTTP 429 is
retried after `Retry-After` (capped wait), with a fixed per-request timeout.

## Output

* Raw measurement rows: `<out>/*.jsonl` (`endpoints.jsonl`, `catalog.jsonl`,
  `matrix.jsonl`, `limits.jsonl`, `fingerprint.jsonl`) — **never committed**.
* Audio fixtures and generated limit-test files: `<out>/audio/` — **never
  committed** (the one committed audio exception is the probe under
  `scripts/stt-probe/audio/`).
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
