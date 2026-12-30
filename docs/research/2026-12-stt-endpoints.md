# STT endpoints — non-streaming measurement (2026-12, #332)

A reproducible, one-off measurement of the **non-streaming** OpenAI-compatible
`/audio/transcriptions` endpoints actually reachable with the owner's
credentials (issue [#332](https://github.com/georgernstgraf/polished-recognition/issues/332)):
endpoint existence per provider, a capability matrix per endpoint × model, the
byte and duration limits, and the gap analysis against today's app code.
The harness lives in [`scripts/stt-probe/`](../../scripts/stt-probe/README.md);
the redacted measurement series is versioned as
[`2026-12-stt-endpoints-measurements.csv`](2026-12-stt-endpoints-measurements.csv).

## TL;DR

- **Endpoint existence (10 keys, free):** a synchronous `/audio/transcriptions`
  route exists on **openrouter**, **groq**, **cortecs** (422, missing `file`
  field) and **opencode** (400, `Transcriptions require multipart/form-data` —
  authenticated 2026-12-29 with opencode's OAuth access token from the device
  flow; note opencode's console API-key renewal is separate from signing in
  again); **zai-coding-plan** is `unclear (200)` (an
  empty POST is answered HTTP 200 with the body
  `Content type 'text/plain' not supported (code=500)`). **opencode-go**,
  **google**, **nvidia**, **deepseek** and **github-copilot** answer 404
  (`no endpoint`). `api.openai.com` has no key → `not measured (no key)`.
- **Model set:** OpenRouter's `/models?output_modalities=transcription` lists
  **45** models, `/audio/transcriptions/models` lists **40** — the five extra
  are four `:batch` variants and `fish-audio/transcribe-2-pro:free`.
  All 45 OpenRouter models (incl. every `openai/*` model) plus Groq's
  2 whisper models were swept over 15 axes (707 requests, $0.063).
- **The four `:batch` models are unusable synchronously:** every call answers
  `HTTP 404 This endpoint is a batch-only endpoint and cannot be used with the
  synchronous transcription API.` They should not appear in a sync model list.
- **Request encoding:** an OpenRouter JSON body
  `{"model":…,"input_audio":{"data":<base64>,"format":"wav"}}` works on
  **every synchronous OpenRouter model (41/45)**. Groq rejects JSON
  (`HTTP 400 request Content-Type isn't multipart/form-data`) — multipart only.
- **`response_format`:** OpenRouter answers **400 to `text`, `srt` and `vtt`
  on every model** (`Unsupported response_format "text". Only "json" and
  "verbose_json" are supported.`). **`verbose_json` is rejected by 14 of 45
  models** with exactly the sentence the app already matches:
  `The selected model does not support response_format "verbose_json". Use
  "json" instead.` Groq accepts `json`, `verbose_json` and `text`; `srt`/`vtt`
  → `400 \`response_format\` must be one of [json text verbose_json]`.
- **Response fields:** `language_probability` is returned by **no** provider
  (0/47). `language` appears in 17 of 47, `duration` in 27, `segments` in 32,
  `usage` in 41 (first accepted answer per model). No provider echoes
  `provider` or `model`. ElevenLabs returns `language_confidence` instead of
  `language_probability`.
- **Parameters:** `language`, `prompt`, `temperature` and
  `timestamp_granularities` pass wherever a model answers synchronously;
  `keyterms` works on 20/45 OpenRouter models (3 OpenAI models *claim* it but
  reject the repeated multipart field with `HTTP 400: Invalid request.`);
  `diarize` works on 8/45 OpenRouter models and on both Groq whisper models.
  **OpenRouter silently ignores unknown fields; Groq rejects any unknown field**
  (`unknown param \`probe_unknown_field\` (code=unknown_param)`).
- **Formats:** WAV 16 kHz and OGG Opus 24 kbps are accepted by every
  synchronous model except `meta/muse-voice-transcribe-1.0` (WAV only:
  `Meta transcription requires WAV audio`). MP3/FLAC uploads were **not**
  measured per model.
- **Limits (confirmed bounds 300 s / 25 MiB):** no provider-side limit below
  the bounds was found. All four representative models (OpenRouter
  `openai/whisper-large-v3-turbo` and `qwen/qwen-audio-3.1-asr-flash`, Groq
  `whisper-large-v3-turbo` and `whisper-large-v3`) accept **exactly 300 s OGG
  (882 882 B) and exactly 25 MiB WAV (26 214 400 B) with HTTP 200**. The app's
  25 MB / 300 s chunk cap is therefore inside every tested provider's
  acceptance.
- **Budget:** 882 measurement rows, **$0.207266 of the $15 hard cap**
  ($0.200021 original sweep + $0.0073 opencode addendum); no cell
  was budget-capped.

## Method

**Harness.** `scripts/stt-probe/probe_stt.py` (Python 3, stdlib only;
`python3 scripts/stt-probe/probe_stt.py --self-test` covers redaction, the
budget brake, endpoint classification and the CSV export offline). Subcommands
`endpoints`, `catalog`, `matrix`, `limits`, `snapshot`; details in
[`scripts/stt-probe/README.md`](../../scripts/stt-probe/README.md).
*Tooling since superseded by the Kotlin CLI `analyzer stt-probe` / `analyzer
drift` (#356/#368); the Python harness was retired on 2026-12-30.*

**Credentials.** Read at runtime from `~/.local/share/opencode/auth.json` only;
never logged or written. Every error body is scrubbed of the exact secret
values plus token-shape backstops and truncated to 300 characters (on write
and again on CSV export). The OAuth entry `github-copilot` (`expires = 0`):
the `access` value was sent **twice, unchanged**, as a plain
`Authorization: Bearer` header to `https://api.githubcopilot.com` — `GET
/models` → HTTP 200 (positive control) and, because the control answered 200,
`POST /audio/transcriptions` → HTTP 404 (CSV row with `controlStatus=200`,
`httpStatus=404`); the `refresh` value was never used. From now on the harness
enforces the rule in code: OAuth entries bypass the 429 retry loop (single-shot
request) and the probe is sent only after a 200 control — at most two
unchanged `access` requests per run.

**Budget ledger.** Hard total cap **15 USD** over all runs and subcommands,
checked **before** every request and resumed across runs from the JSONL rows
(never reset). Cost per row comes from `usage.cost` when the response carries
it (409 rows), otherwise from a duration × price estimate (40 rows); free calls
carry 0. Ledger total: **$0.207266** ($0.200021 original + $0.0073 opencode
addendum).

**Transport discipline.** Strictly serial (C = 1), one request at a time, 120 s
fixed timeout, HTTP 429 would be retried after `Retry-After` (never occurred).
Requests: 707 matrix + 106 opencode-addendum matrix + 56 limits + 13 free
(10 endpoints + 3 catalog) = 882 rows.

**Audio fixtures** (generated with `espeak-ng` + `ffmpeg`, kept under
`/tmp/opencode-georg/stt-probe/audio/`, never committed): one English sentence,
3.0 s — `clip_3s.wav` (16 kHz mono 16-bit PCM, 96 078 B), `clip_3s.ogg` (Opus
24 kbps, 8 962 B — the app's `OpusOggTranscoder.DEFAULT_BITRATE = 24_000`),
`clip_3s.mp3` (64 kbps, 25 100 B), `clip_3s.flac`, `clip_3s_48k.wav` (48 kHz
mono 16-bit) and `bad.wav` (24 ASCII bytes, not audio). The 48 kHz WAV is used
for the byte search: at 96 kB/s a 25 MiB file is ≈ 273 s of audio and stays
inside the 300 s duration bound (a 16 kHz WAV would reach 25 MiB only at 819 s).

**Endpoints.** Mandatory positive control `GET {base}/models` with the same
credential, then a structurally invalid `POST {base}/audio/transcriptions`
(empty body, no `file` part, no model) — never a valid transcription request.
A bare 401 proves nothing (auth-first hosts answer 401 on unknown paths too),
hence the control: control 200 + probe 400/401/422 ⇒ `exists`; control 200 +
probe 404/405/501 ⇒ `no endpoint`; control 200 + any other status ⇒
`unclear (<status>)`; control not 200 ⇒ `unclear (auth/base)`.

**Matrix.** For every endpoint × model (OpenRouter IDs cheapest catalog price
first, then Groq) 15 cells: multipart baseline (`file` + `model` +
`response_format=verbose_json`), JSON body (`input_audio.data` base64 +
`format: wav`), `response_format` sweep (`json`, `text`, `srt`, `vtt`),
parameters (`language=en`, `prompt`, `keyterms` (two repeated form fields),
`temperature=0`, `timestamp_granularities=word`, `diarize=true`,
`probe_unknown_field=1`), formats (OGG Opus 24 kbps), error cases (ASCII bytes
as `bad.wav`, unknown model `probe-no-such-model-332`). Response fields are
read from the answers themselves. The parameter cells use
`response_format=json` (small answers); `param_diarize` uses `verbose_json`,
because OpenRouter answers `diarize requires response_format "verbose_json"`
otherwise — so for the 14 `verbose_json`-rejecting models the diarize cell
failed on the format, not on `diarize` (diarize unmeasured there).
For the 14 `verbose_json`-rejecting models the `format_ogg` and
`error_bad_format` cells were repeated with the model's accepted `json`
format (the first pass had failed on the response_format).

**Limits.** Bisection per model on OGG 24 kbps (duration, up to 300 s,
tolerance 15 s) and on the 48 kHz WAV (bytes, up to 25 MiB, tolerance 1 MB);
then one explicit bound probe at exactly 300 s and exactly 25 MiB. The
`response_format` is the model's accepted one (from the catalog: `verbose_json`
where supported, else `json`). Representative models: OpenRouter
`openai/whisper-large-v3-turbo` + the cheapest normalised model
`qwen/qwen-audio-3.1-asr-flash`; Groq `whisper-large-v3-turbo` +
`whisper-large-v3`. A first qwen pass that still sent `verbose_json` was
rejected (400) and discarded; the search was repeated with `json`.

**Not measured — and why.**

- **MP3 and FLAC uploads per model**: fixtures exist, but only WAV and OGG were
  swept across the matrix (the two formats the app really sends).
- **Byte/duration limits in the JSON transport**: the limit searches used
  multipart. The Base64 overhead is ×4/3, so 25 MiB of audio becomes a
  33.3 MiB JSON body — untested (the documentation allows JSON > 25 MB only
  for OpenAI and Groq models; Groq rejects JSON entirely, see above).
- **`api.openai.com` directly**: no key → `not measured (no key)`.
- **The other providers beyond the existence probe** (`opencode-go`,
  `google`, `nvidia`, `deepseek`, `zai-coding-plan`, `github-copilot`,
  `cortecs`): owner decision F2 — only OpenRouter + Groq are swept.
  (`opencode` left this list on 2026-12-29: swept in the #344 addendum, see
  Capability matrix.)
- **`source_url`, `provider` routing, length/`chunking_strategy`-style
  parameters, streaming/Realtime**: out of scope (issue non-goals).
- **Latency statistics**: `elapsedMs` is recorded per row (medians: baseline
  456 ms, JSON encoding 562 ms over 47 models; one 120 s outlier at
  `assemblyai/universal-3-5-pro` with `keyterms`), but latency is not a
  measured axis.

## Endpoint existence

| Provider | Base URL | Credential | `GET /models` control | `POST /audio/transcriptions` probe | Label | Probe evidence |
|---|---|---|---|---|---|---|
| openrouter | `https://openrouter.ai/api/v1` | api key | 200 | 400 | `exists` | `JSON parsing failed (code=400)` |
| groq | `https://api.groq.com/openai/v1` | api key | 200 | 400 | `exists` | `request Content-Type isn't multipart/form-data (code=invalid_multipart_form)` |
| cortecs | `https://api.cortecs.ai/v1` | api key | 200 | 422 | `exists` | `{"detail":[{"type":"missing","loc":["body","file"],"msg":"Field required"}]}` |
| opencode | `https://opencode.ai/inference/openai/v1` | oauth access (device flow) | 200 | 400 | `exists` | `Transcriptions require multipart/form-data` |
| zai-coding-plan | `https://api.z.ai/api/coding/paas/v4` | api key | 200 | 200 | `unclear (200)` | body `Content type 'text/plain' not supported (code=500)` on an HTTP 200 |
| opencode-go | `https://opencode.ai/inference/go/openai/v1` | api key | 200 | 404 | `no endpoint` | — |
| google | `https://generativelanguage.googleapis.com/v1beta/openai` | api key | 200 | 404 | `no endpoint` | — |
| nvidia | `https://integrate.api.nvidia.com/v1` | api key | 200 | 404 | `no endpoint` | `404 page not found` |
| deepseek | `https://api.deepseek.com/v1` | api key | 200 | 404 | `no endpoint` | `Not Found (request_id: …) (code=not_found_error)` |
| github-copilot | `https://api.githubcopilot.com` | oauth (`expires = 0`) | 200 | 404 | `no endpoint` | `404 page not found` |
| OpenAI (direct) | `https://api.openai.com/v1` | — | — | — | `not measured (no key)` | no credential in `auth.json` |

Notes:

- **A 401 is not evidence of a route.** `api.deepseek.com` (and any auth-first
  host) answers 401 on an arbitrary path; route-first hosts answer 401 vs 404
  (cortecs, opencode.ai, OpenRouter, Groq). That is why the `GET /models`
  control is mandatory: without a 200 control the label is `unclear
  (auth/base)`, never `exists`.
- **`zai-coding-plan` answers HTTP 200 with an error body** (`code=500` inside
  a 200) — the endpoint is neither confirmed nor excluded.
- **`cortecs`** behaves like a real route (422 missing `file`), but has no
  transcription model catalogue; per owner decision F2 it is not swept
  (follow-up candidate).
- **github-copilot** answered 200 to the control (`/models` lists copilot
  models) but 404 to the transcription probe. The header assumption is a plain
  `Authorization: Bearer <access>` against `api.githubcopilot.com`; a
  Copilot-Integration-Id header was not sent.
- **Groq requires a User-Agent header**: without it `GET /models` answers 403
  (`curl`/`stt-probe` send one).
- The eight negative/unclear providers are also listed in the redacted CSV
  (`run = endpoints`), with control status and the redacted error text.

## Capability matrix

Scope: 45 OpenRouter models + 2 Groq models, 15 axes each = 707 rows
(http status: 401 × 200, 276 × 400, 29 × 404, 1 × 422). The four `:batch`
models returned 404 for every synchronous call (`This endpoint is a batch-only
endpoint and cannot be used with the synchronous transcription API.`).

Summary of accepted calls by axis (OpenRouter / Groq):

| Axis | OpenRouter ok | Groq ok | Rejection |
|---|---|---|---|
| multipart baseline (`verbose_json`) | 31/45 | 2/2 | 14 × 400 `does not support response_format "verbose_json"` |
| JSON body (`input_audio` base64) | 41/45 | 0/2 | 4 batch 404; Groq 400 `invalid_multipart_form` |
| `response_format=json` | 41/45 | 2/2 | 4 batch 404 |
| `response_format=text` | 0/45 | 2/2 | OR: 400 `Unsupported response_format "text". Only "json" and "verbose_json" are supported.` |
| `response_format=srt` | 0/45 | 0/2 | OR as above; Groq 400 `invalid_response_format` |
| `response_format=vtt` | 0/45 | 0/2 | OR as above; Groq 400 `invalid_response_format` |
| `language` | 41/45 | 2/2 | 4 batch 404 |
| `prompt` | 40/45 | 2/2 | 1 × 400 `HTTP 400: Invalid request parameters.` (nvidia/parakeet-tdt-0.6b-v3); 4 batch 404 |
| `keyterms` | 20/45 | 0/2 | 22 — unsupported; 3 × `HTTP 400: Invalid request.`; Groq 400 `unknown param \`keyterms\`` |
| `temperature` | 41/45 | 2/2 | 4 batch 404 |
| `timestamp_granularities=word` | 41/45 | 0/2 | 4 batch 404; Groq 400 `unknown param` |
| `diarize=true` | 8/45 | 2/2 | 23 — unsupported; 14 — failed on `verbose_json` (not measured for `diarize`) |
| unknown field `probe_unknown_field` | 41/45 | 0/2 | OR ignores it; Groq 400 `unknown param \`probe_unknown_field\`` |
| OGG Opus 24 kbps | 40/45 | 2/2 | meta/muse (WAV only); 4 batch |
| text bytes as `bad.wav` | 0/45 | 0/2 | always 4xx, see error cases below |

**`response_format` accept set.** OpenRouter: `json` and `verbose_json` only;
`verbose_json` is rejected by these 14 models (exact message above):
`qwen/qwen-audio-3.1-asr-flash`, `qwen/qwen-audio-3.1-asr-flash-filetrans`,
`openai/gpt-4o-mini-transcribe`, `openai/gpt-4o-transcribe`,
`openai/gpt-transcribe`, `mistralai/voxtral-mini-3b-2507`,
`mistralai/voxtral-small-24b-2507-stt`, `meta/muse-voice-transcribe-1.0`,
`google/chirp-3`, `stepfun/stepaudio-3-asr-max`, and the four `:batch`
variants. The catalog's `response_format` enum predicted exactly these ten
synchronous models. Groq: `json`, `verbose_json`, `text` ok; `srt`/`vtt` → 400
`` `response_format` must be one of [json text verbose_json] (code=invalid_response_format) ``.

**Response fields** (first accepted answer per model, n = 47):

| Field | Present | Notes |
|---|---|---|
| `text` | 47/47 | always |
| `language` | 17/47 | elevenlabs, fish-audio, microsoft (mai/azure), nvidia (nemotron-streaming/parakeet-tdt), openai whisper-1/large-v3/large-v3-turbo, qwen3-asr, Groq whisper, x-ai/grok-stt-2.0 |
| `language_probability` | **0/47** | never returned; elevenlabs returns `language_confidence` instead |
| `duration` | 27/47 | |
| `segments` | 32/47 | |
| `usage` | 41/47 | OpenRouter carries `usage.cost` (USD, per request) |
| `provider` / `model` echo | 0/47 | absent — no routing echo |
| other keys | | `task`, `x_groq` (Groq), `words` (cohere, deepgram, fish-audio, inworld, x-ai, google/gemini-3.5-transcribe), `confidence` (assemblyai), `language_confidence` (elevenlabs) |

`json` answers carry `text` only (plus `usage` on OpenRouter); `verbose_json`
adds `duration`/`segments` where the model provides them.

**Parameters — worth knowing.**

- `keyterms` works on: assemblyai (both), deepgram/nova-3, elevenlabs (all
  three), google/gemini-3.5-transcribe, inworld, meta/muse,
  microsoft (mai-transcribe-2 / -2.5 / azure-llm-speech), mistral
  voxtral-mini-transcribe (all three), voxtral-small-transcribe (3-0, 3-1),
  nvidia/nemotron-3.5-transcribe, openai/gpt-transcribe, x-ai/grok-stt-2.0.
  The catalog lists `keyterms` for 23 models; measured 20. The three
  exceptions are `openai/whisper-1`, `openai/gpt-4o-mini-transcribe` and
  `openai/gpt-4o-transcribe`: they answer `HTTP 400: Invalid request.` to the
  repeated multipart field. Groq: `unknown param \`keyterms\``.
- `diarize` works on exactly the 8 models the catalog claims:
  deepgram/nova-3, elevenlabs (all three), nvidia/nemotron-3.5-transcribe,
  microsoft/mai-transcribe-2, -2.5, azure-llm-speech — plus both Groq whisper
  models (Groq accepts the field and returns 200).
- `timestamp_granularities=word`: accepted by 41 synchronous models (the
  catalog claims it for 26 — extra parameters are accepted/ignored beyond the
  claim); Groq: `unknown param`.
- `prompt`: rejected only by `nvidia/parakeet-tdt-0.6b-v3` (`Invalid request
  parameters`); accepted by all other synchronous models and Groq.
- Unknown fields: OpenRouter ignores them silently (41/45 ok), **Groq rejects
  them** (`unknown param \`probe_unknown_field\` (code=unknown_param)`) —
  confirming the #224 lesson.

**Formats.** OGG Opus 24 kbps is accepted by 40/45 OpenRouter models and both
Groq models; `meta/muse-voice-transcribe-1.0` answers
`Meta transcription requires WAV audio (input is not a RIFF/WAVE container)
(code=400)`. WAV 16 kHz mono is accepted wherever a synchronous call succeeds.
MP3 and FLAC were generated as fixtures but not swept per model.

**Error cases.**

- Unknown model (`probe-no-such-model-332`): Groq answers `HTTP 404 The model
  \`probe-no-such-model-332\` does not exist or you do not have access to it.
  Please pass the full model_id including any prefixes. (code=model_not_found)`;
  **OpenRouter answers `HTTP 400 The selected model does not support
  response_format "verbose_json". Use "json" instead. (code=400)`** — the same
  sentence as a genuine format rejection. A model-not-found on OpenRouter is
  therefore indistinguishable from a format dispute to the app's
  `ResponseFormatPolicy`, which would retry once with `json` before surfacing
  the error.
- Wrong audio (ASCII bytes as `bad.wav`): every provider refuses with 4xx; the
  messages differ widely and are listed per model in the CSV. Frequent shapes:
  `Provider could not process the audio input (unsupported or malformed audio)
  (code=400)` (7 ×), `HTTP 400: Audio input could not be decoded.` (5 ×),
  `HTTP 400: Invalid or unsupported audio file.` (4 ×), `HTTP 400: This model
  does not support the format you provided.` (3 ×), `HTTP 400: Invalid audio
  input: failed to detect a supported audio format.` (3 ×),
  `HTTP 400: malformed WAV: file does not start with RIFF id` (2 ×), MAI
  `invalid_audio` (2 ×); singletons include
  `HTTP 400: unsupported audio format - only WAV, MP3, OGG, FLAC, M4A, and WebM
  are supported`, `HTTP 400: Invalid file format. Supported formats: ['flac',
  'm4a', 'mp3', 'mp4', 'mpeg', 'mpga', 'oga', 'ogg', 'wav', 'webm']`,
  `HTTP 400: no speech found`, `HTTP 422: The audio format is not supported.`
  (azure-llm-speech — the only 422 across the matrix), and, for Groq,
  `could not process file - is it a valid media file? (code=invalid_media_file)`.

**opencode (addendum sweep 2026-12-29, #344).** Endpoint
`https://opencode.ai/inference/openai/v1`, authenticated with opencode's OAuth
`access` token as Bearer (device-flow credential; expires ≈2027-01-28; the
`refresh` value was never used). Catalog lists exactly seven
`type=transcription` models; all seven were swept × 15 axes (106 requests,
**$0.0073** — ledger total $0.2073 of the 15 $ cap). `gpt-transcribe` accepts
**only `response_format=json`** (`verbose_json` rejected with
`unsupported_value … Use 'json' or 'text' instead.` — and `text` is rejected
too, so the sentence overpromises), which masks its OGG/diarize cells as
not measured. Everything else is uniform:

| axis | result (6 of 7 models) |
|---|---|
| multipart baseline (`verbose_json`) | 200 |
| JSON `input_audio` base64 | 400 — multipart-only, like Groq |
| `response_format` | `json` 200, `text`/`srt`/`vtt` 400 (all models) |
| OGG Opus | **200 — accepted** (unlike meta/muse on OpenRouter) |
| `language`, `prompt` | 200 — accepted everywhere (incl. `gpt-transcribe` on `json`) |
| `keyterms` | 400 — rejected by all seven |
| `temperature`, `timestamp_granularities` | 200 — accepted (OpenRouter's catalog claims nothing here) |
| `diarize` | 200 on 6; not measured for `gpt-transcribe` (masked by its `verbose_json` rejection) |
| unknown extra field | **200 — schema-lenient** (unlike Groq's strict rejection) |
| unknown model | 400 `Model is unavailable.` |
| wrong audio | 400 |

Response fields on `verbose_json` baselines: `whisper-large-v3` and
`-turbo` are the richest (`text`, `language`, `duration`, `segments`,
`usage`); `grok-voice-transcribe-2.0` adds `language` + `duration` + `usage`
(no `segments`); `gemini-transcribe-1` and both `voxtral-*` return only
`text` + `usage`. `language_probability`: 0/7 — no provider offers it here
either.


## Limits

Searched per representative model: duration (OGG Opus 24 kbps) up to 300 s,
bytes (48 kHz WAV, 96 kB/s) up to 25 MiB = 26 214 400 B. Bounds are the
confirmed probe limits (F4); anything above them is “not measured (upper
bound)”. Every row carries `bytes`, `durationS` and the model's
`response_format` in the CSV.

| Endpoint | Model | Duration result | Byte result | Bound probe |
|---|---|---|---|---|
| openrouter | `openai/whisper-large-v3-turbo` | no limit ≤ 290.9 s (bisect), **300 s accepted** (882 882 B OGG) | no limit ≤ 25.4 MB (bisect), **25 MiB accepted** (26 214 400 B, ≈ 273 s) | 200 / 200 |
| openrouter | `qwen/qwen-audio-3.1-asr-flash` (`json`) | **300 s accepted** | **25 MiB accepted** | 200 / 200 |
| groq | `whisper-large-v3-turbo` | **300 s accepted** | **25 MiB accepted** | 200 / 200 |
| groq | `whisper-large-v3` | **300 s accepted** | **25 MiB accepted** | 200 / 200 |

- **No provider-side limit below 300 s or 25 MiB was hit** on the tested
  models; the bisection never saw a rejection, and the explicit bound probes at
  exactly 300 s and exactly 25 MiB returned HTTP 200 for all four models.
- **Effective caps in app terms:** the app's own cap (25 MB = 25 MiB,
  300 s; `WavChunker.kt:19,28`) is therefore the binding constraint, not a
  provider limit:
  - WAV 16 kHz mono 16-bit (32 000 B/s): 300 s = **9.6 MB**, far below 25 MB;
  - OGG Opus 24 kbps (≈ 3 000 B/s): 300 s = **0.9 MB**;
  - a 25 MiB 16 kHz WAV would be 819 s of audio — over the 300 s bound.
- **Base64 overhead:** a JSON body carrying 25 MiB of audio is 33.3 MiB
  (×4/3). JSON-body limits were not searched.

## Gap analysis against the app

Today's wire shape: `POST {base}/audio/transcriptions` multipart with exactly
`file`, `model`, `response_format`, `prompt` (`OpenAiSttApiService.kt:36–56`,
`SttRequestRunner.kt:307–315`), `response_format=verbose_json` with a one-shot
`json` fallback on a 400 that mentions `response_format`/`verbose_json`
(`ResponseFormatPolicy.kt:41–50`, learned per `(normalizedBaseUrl, model)` in
`SettingsStore.kt:1101`), extension-driven media type (`.ogg` → `audio/ogg`,
else `audio/wav`; `SttRequestRunner.kt:265–266`), one model list via
`?output_modalities=transcription` for `openrouter.ai` only
(`SttModelListPolicy.kt:24,39`), `SttResponse` reading only `text`, `language`
and `language_probability` (`ApiDtos.kt:5–9`), chunk cap 25 MB / 300 s
(`WavChunker.kt:19,28`), 21-s OGG fragments at 24 kbps
(`FragmentPreparer.kt:309`, `OpusOggTranscoder.kt:144`).

The five expected gaps from the issue, each marked **confirmed** or **refuted**:

1. **Byte-limit check before upload — refuted for the measured providers.**
   No provider-side byte or duration limit was found below 25 MiB / 300 s
   (`## Limits`); the app's own caps are stricter than every tested endpoint's.
   There is no evidence that a pre-upload byte check would prevent a 413
   (no provider returned 413 across the matrix or the limit searches). A
   413-fallback remains unnecessary; the only real limit risk is the app's own
   envelope.
2. **JSON-base64 path — refuted as a way to send *more*.** JSON works on every
   synchronous OpenRouter model (41/45) and fails wholly on Groq (400
   `invalid_multipart_form`), but no measured provider allowed more through
   JSON than through multipart, and the ×4/3 overhead makes the JSON body
   larger. Multipart stays the right default; JSON is not needed for the
   non-streaming path.
3. **Format choice (OGG vs WAV) per provider — confirmed (narrow).**
   OGG Opus is accepted by 40/45 OpenRouter models and both Groq models;
   `meta/muse-voice-transcribe-1.0` refuses OGG (`requires WAV audio`). No
   measured provider needs MP3; the app's extension-driven choice is right for
   all tested endpoints except this one WAV-only model. A per-model capability
   note would be enough (one exception, not a rule).
4. **`prompt` vs `keyterms` per model — confirmed, with a catalog caveat.**
   `prompt` is accepted by 40/45 OpenRouter models (+ both Groq) and rejected
   by `nvidia/parakeet-tdt-0.6b-v3` (the existing prompt-400 fallback covers
   that); `keyterms` works only on 20/45 and three OpenAI models reject it
   despite the catalog claiming it. `diarize` is limited to 8 models (+ Groq).
   `keyterms` is not a general replacement for `prompt`.
5. **Model list / parameters from OpenRouter metadata — confirmed (partly
   unreliable).** The catalog's `response_format` enum predicted the ten
   `json`-only models exactly; the `diarize` claim matched the 8 measured
   models exactly; the `keyterms` claim was wrong for three OpenAI models
   (`HTTP 400: Invalid request.`); unknown fields are ignored (not rejected) by
   OpenRouter but rejected by Groq. And the model list itself contains
   **four `:batch` models** that cannot be used synchronously (404), plus
   `fish-audio/transcribe-2-pro:free` which works.

Further findings with an app impact:

- **`SttResponse` expects `language_probability`** (`ApiDtos.kt:5–9`), but
  **no provider returns it** (0/47); `language` comes back from only 17/47
  models (verbose_json). The field has never been observed populated.
- **An unknown model on OpenRouter answers the `verbose_json` rejection
  sentence** (400) — `ResponseFormatPolicy` treats it like a format dispute
  and retries once with `json`; after that the real error surfaces. No harm,
  one extra request on a mis-typed model.
- **`srt`/`vtt`/`text` are not usable on OpenRouter** for any model; Groq
  accepts `text`.
- **Groq rejects unknown fields** (`unknown param`), so the "exactly four
  fields" wire rule (#224) stays a hard requirement.
- **Groq requires a `User-Agent`** (403 without one) — irrelevant for
  Retrofit/OkHttp (they send one) but relevant for any future curl-style probe.

## Recommendation / implementation plan

Draft for a **follow-up issue** — not implemented here (the app hardening is
explicitly a later step).

1. **Keep the wire shape.**
   - Multipart with exactly `file`, `model`, `response_format`, optionally
     `prompt` (`OpenAiSttApiService.kt:36–56`); no new fields on the wire
     (Groq rejects unknown fields).
   - Keep `response_format=verbose_json` with the existing 400 → `json`
     fallback (`ResponseFormatPolicy.kt:41–50`): 14 of 45 OpenRouter models
     reject `verbose_json` with the exact sentence the policy already matches;
     the fallback (and its persisted knowledge) covers all of them. No model
     allow-list.
   - Do **not** add a pre-upload byte check or a 413 fallback: no provider
     limit below 25 MiB / 300 s was found (`WavChunker.kt:19,28` is the
     binding cap).
2. **Model list: drop the non-usable entries.**
   - Filter out `:batch` model IDs from the OpenRouter STT list (they 404 on
     every synchronous call), e.g. in `SttModelListPolicy` after the
     transcription-modality fetch; `fish-audio/transcribe-2-pro:free` stays.
   - The 40-entry `/audio/transcriptions/models` catalog is a stricter (and
     exact) list than the 45-entry `/models?output_modalities=transcription`
     filter: prefer the former for the STT picker when available.
3. **Response DTO: honest fields.**
   - `SttResponse` (`ApiDtos.kt:5–9`) may drop `language_probability` (never
     returned by any provider; elevenlabs returns `language_confidence`) or
     mark it as "observed empty"; `language` is optional (present for 17/47
     verbose_json answers). `duration`, `segments` and `usage` exist in
     verbose_json answers on most models and are worth parsing where the app
     wants them.
4. **Parameters:**
   - `prompt` stays the default conditioning parameter (accepted by 40/45 OR +
     both Groq); the existing prompt-400 fallback covers
     `nvidia/parakeet-tdt-0.6b-v3`.
   - `keyterms` is not a general replacement: use it only where the catalog
     claims it and the model is not one of the three OpenAI exceptions
     (`whisper-1`, `gpt-4o-mini-transcribe`, `gpt-4o-transcribe`), or test it
     per model before relying on it; Groq has no `keyterms` at all.
   - `diarize` only for the 8 catalog models (+ Groq), and only with
     `verbose_json` (OR answers `diarize requires response_format
     "verbose_json"`).
5. **Formats:**
   - OGG Opus 24 kbps stays the compressed default (accepted by 40/45 OR +
     Groq); keep the WAV fallback. `meta/muse-voice-transcribe-1.0` refuses
     OGG — a per-model note in the catalog-driven UI or simply the existing
     "compress_audio" switch.
6. **Error texts:** new/exact provider sentences worth knowing for
   classification (all in the CSV): Groq `unknown param`; OpenRouter
   `Unsupported response_format "text". Only "json" and "verbose_json" are
   supported.`; batch-only `This endpoint is a batch-only endpoint…` (404);
   OpenRouter's unknown-model 400 re-using the `verbose_json` sentence; Groq's
   `could not process file - is it a valid media file?`; azure's 422
   `The audio format is not supported.`.
7. **Model catalog metadata is a hint, not a contract** — `response_format`
   and `diarize` matched the measurement, `keyterms` did not for three OpenAI
   models; the app should keep a response-driven fallback wherever it uses a
   catalog claim.
8. **Optional follow-ups (not part of this issue):** ~~sweep `opencode`'s
   transcription capabilities~~ — **done in the #344 addendum (2026-12-29,
   see Capability matrix)**; open questions there: `gpt-transcribe`'s OGG/diarize
   cells (masked by its `json`-only rule) and a console API key as the cleaner
   long-term credential; decide on `cortecs` (a route
   that exists but has no transcription catalogue); re-probe
   `zai-coding-plan`'s non-conforming HTTP 200 error envelope.

## Provenance

- **Measured:** 2026-12-29 (UTC), `think`, repo state `adb1c80` (branch `main`).
- **Catalog snapshot (retrieval date 2026-12-29):**
  `GET /api/v1/audio/transcriptions/models` → 40 models;
  `GET /api/v1/models?output_modalities=transcription` → 45 models (five
  extra: 4 `:batch` variants + `fish-audio/transcribe-2-pro:free`);
  Groq `GET /models` → 11 models, of which 2 whisper models are
  transcription-capable. Catalog `supported_parameters` coverage over the 40:
  `response_format` 40 (`json`+`verbose_json` 30, `json` only 10),
  `timestamp_granularities` 26, `keyterms` 23, `diarize` 8. Catalog price
  range per unit: 0.0 (`fish-audio/transcribe-2-pro:free`) to 0.36
  (`microsoft/azure-llm-speech`), median 3.3e-5.
- **Requests / rows:** 882 rows in the redacted CSV — 10 `endpoints`,
  3 `catalog`, 813 `matrix` (707 original + 106 opencode addendum #344), 56
  `limits` (every row carries timestamp,
  provider/host, model, axis, encoding, format, bytes, duration, params,
  httpStatus, elapsedMs, classification, errorClass, redacted errorText,
  responseFields, usageCostUsd, costUsd, costSource, cumulativeCostUsd).
- **Cost:** **$0.207266** total against the $15 hard cap (ledger): `limits`
  $0.137479, `matrix` $0.069787 ($0.062542 original + $0.0073 opencode
  addendum), `endpoints` and `catalog` free. Cost source:
  `usage.cost` for 409 rows, estimate for 40, free for the rest. No cell was
  budget-capped.
- **Credentials in the run:** the nine API keys were used for their endpoint
  probes only (never stored); the OAuth `github-copilot` `access` value was
  sent twice unchanged (control 200, probe 404 — see Method) and its `refresh`
  value was never used.
- **Re-probe 2026-12-29 (addendum):** after the owner renewed the `opencode` /
  `opencode-go` keys, the free `endpoints` probe was re-run twice (all ten rows
  replaced in the CSV after each run; ledger unchanged, $0 spend). Round 1:
  the renewed values still came back `api_key_expired` — root cause: the new
  credentials live in opencode's SQLite store (`opencode.db`), while
  `auth.json` still held the old key, and the new `opencode` credential is
  OAuth from the device flow (signing in does NOT renew a console API key).
  Round 2: the valid OAuth `access` token was synced into `auth.json` locally —
  **`opencode` resolves to `exists`** (control 200, probe 400
  `Transcriptions require multipart/form-data`), raising the STT-capable
  providers to four; `opencode-go` re-confirmed `no endpoint`. The token
  expires ≈2027-01-28; the harness sends it as Bearer and never touches the
  `refresh` value. The workspace ID in the console URL is masked (`wrk_…`) in
  the versioned artefacts.
- **Versioned artefacts:** this report and
  [`2026-12-stt-endpoints-measurements.csv`](2026-12-stt-endpoints-measurements.csv)
  (redacted — no keys, no headers, no audio, no audio paths).
- **Local-only (not committed):** `/tmp/opencode-georg/stt-probe/` — raw JSONL
  (`endpoints.jsonl`, `catalog.jsonl`, `matrix.jsonl`, `limits.jsonl`), the
  catalog snapshots (`catalog/*.json`), the audio fixtures and generated
  limit-test files (`audio/`), `ledger.json`, `pricing.json`.
- **Tool:** `scripts/stt-probe/probe_stt.py` (stdlib only, `--self-test`
  offline), documented in `scripts/stt-probe/README.md` — since superseded by
  the Kotlin CLI `analyzer stt-probe` / `analyzer drift` (#356/#368); the
  Python harness was retired on 2026-12-30.
- **Small-print on the ledger:** a two-model smoke pass (≈ $0.0002) preceded
  the full sweep and is not part of the CSV; a first qwen limits pass with
  `verbose_json` (all 400) was discarded. Both are reflected here, neither
  changes any final number.
