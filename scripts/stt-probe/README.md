# stt-probe — non-streaming STT endpoint probe harness (#332)

Stdlib-only Python 3 harness that measures, once and reproducibly, what the
reachable **non-streaming** OpenAI-compatible `/audio/transcriptions` endpoints
can do: endpoint existence, request encodings (multipart vs. JSON
`input_audio` base64), `response_format` behaviour incl. exact error texts,
response fields, parameter pass-through, audio formats, byte/duration limits
and error cases.

The harness never contains credentials and never commits audio or raw data.
The produced report lives at `docs/research/2026-12-stt-endpoints.md`; the
derived, redacted measurement series is versioned as
`docs/research/2026-12-stt-endpoints-measurements.csv`.

## Running

```bash
python3 scripts/stt-probe/probe_stt.py --self-test          # offline, no network
python3 scripts/stt-probe/probe_stt.py endpoints --out /tmp/opencode-georg/stt-probe
python3 scripts/stt-probe/probe_stt.py catalog   --out /tmp/opencode-georg/stt-probe
python3 scripts/stt-probe/probe_stt.py limits    --budget-usd 15 --max-seconds 300 --out /tmp/opencode-georg/stt-probe
python3 scripts/stt-probe/probe_stt.py matrix    --budget-usd 15 --out /tmp/opencode-georg/stt-probe
python3 scripts/stt-probe/probe_stt.py snapshot  --from /tmp/opencode-georg/stt-probe \
        --csv docs/research/2026-12-stt-endpoints-measurements.csv
```

Options (`--budget-usd`, `--timeout`, `--verbose`) may follow the subcommand.
Exit codes: 0 green, 1 a check failed, 2 usage/environment error.

## Subcommands

| Subcommand | What it does | Cost |
|---|---|---|
| `endpoints` | Free existence probe per provider from the credential file: mandatory `GET {base}/models` **positive control** with the same credential, then a structurally invalid `POST {base}/audio/transcriptions` (empty body, no file part, no model). Labels: control 200 + probe 400/401/422 ⇒ `exists`; control 200 + probe 404/405/501 ⇒ `no endpoint`; control 200 + any other status ⇒ `unclear (<status>)`; control not 200 ⇒ `unclear (auth/base)` (an unauthenticated 401 proves nothing). | free |
| `catalog` | Snapshot of OpenRouter `GET /audio/transcriptions/models` and `GET /models?output_modalities=transcription`, and Groq `GET /models`; writes `catalog/<file>.json` with the retrieval date and the `pricing.json` price table for estimates. | free |
| `matrix` | Capability matrix per endpoint × model, cheapest models first. Endpoints default to `openrouter,groq` (models from their catalogs); any other `--endpoint` has no catalog — pass `--model` with explicit names and that list IS the sweep set. Axes: multipart baseline (`file` + `model` + `response_format=verbose_json`), JSON body (`input_audio.data` base64 + `format`), `response_format` sweep (`json`/`verbose_json`/`text`/`srt`/`vtt`), parameters (`language`, `prompt`, `keyterms`, `temperature`, `timestamp_granularities`, `diarize`, and one unknown field for schema strictness), formats (WAV 16 kHz, OGG Opus 24 kbps), error cases (text bytes as `.wav`, unknown model). | paid, budget-capped |
| `limits` | Byte and duration limit search by bisection on the cheapest representative models: duration on OGG Opus 24 kbps up to `--max-seconds` (confirmed bound 300 s), bytes on a 48 kHz WAV up to the confirmed 25 MB bound. Anything above the bound is reported as `not measured (upper bound)`. | paid, budget-capped |
| `snapshot` | Derives the **redacted** CSV from all `*.jsonl` files in the output dir (one row per measurement, measurement fields only). | free |

## Credentials

Read **only at runtime** from `~/.local/share/opencode/auth.json`. A credential
value never appears in a log line, in the JSONL rows, in the CSV snapshot or
in the repository: every error body is scrubbed of the exact secret values and
of well-known token shapes, then truncated to 300 characters (on write in
`base_record` and again on export in `snapshot`).

An OAuth entry bypasses the 429 retry loop (single-shot `http_request`, never
`request_with_retry`): the positive control `GET {base}/models`, plus the probe
only if that control answered 200 — so an unchanged `access` value goes out at
most twice per run, and its `refresh` value is never touched. In the #332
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
  `matrix.jsonl`, `limits.jsonl`) — **never committed**.
* Audio fixtures and generated limit-test files: `<out>/audio/` — **never
  committed**.
* The only versioned measurement artefact is the redacted CSV snapshot
  `docs/research/2026-12-stt-endpoints-measurements.csv` (columns: `timestamp`,
  `run`, `provider`, `host`, `model`, `axis`, `encoding`, `format`, `bytes`,
  `durationS`, `params`, `httpStatus`, `controlStatus`, `elapsedMs`,
  `classification`, `errorClass`, `errorText`, `responseFields`,
  `usageCostUsd`, `costUsd`, `costSource`, `cumulativeCostUsd`).

Row labels are English and pinned: `ok`, `exists`, `no endpoint`,
`not checked`, `not measured (budget)`, `not measured (upper bound)`,
`not measured (no key)`, `upper bound reached`, `limit found`,
`unclear (auth/base)`, `unclear (<status>)`.
