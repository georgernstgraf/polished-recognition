#!/usr/bin/env python3
"""#332 — probe harness for OpenAI-compatible non-streaming STT endpoints.

Stdlib only (like the other scripts/*.py). Subcommands:

  endpoints  free endpoint-existence probe for every provider in auth.json
             (mandatory GET {base}/models positive control per provider,
             then a structurally invalid POST — never a valid transcription)
  catalog    OpenRouter / Groq model-catalog snapshots with retrieval date
  matrix     capability matrix per endpoint x model (cheapest models first)
  limits     byte and duration limit search up to the confirmed bounds
             (25 MB / 300 s), Base64 overhead noted for JSON transports
  snapshot   derived, redacted CSV snapshot from all JSONL measurement rows
  --self-test  offline checks (redaction, budget brake, classification, CSV)

Credentials are read at runtime from ~/.local/share/opencode/auth.json and
are never printed, logged or written to any artefact: every error body is
scrubbed of the exact secret values and of well-known token shapes, then
truncated to 300 characters and stored. A hard budget ledger (default 15 USD
over all runs/subcommands, resumed — never reset — from the existing JSONL
files) is checked BEFORE every request; a request that would exceed the cap
is not sent and its cell is recorded as "not measured (budget)".

Rows are written as JSONL to <out>/*.jsonl; audio and raw JSONL stay under
<out> (never inside the repository). All labels and messages are English.

Exit codes (house style): 0 green, 1 finding / self-test failure,
2 usage or environment error.
"""

from __future__ import annotations

import argparse
import base64
import csv
import io
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
import uuid
from datetime import datetime, timezone
from pathlib import Path

PROG = "stt-probe"
UA = PROG + "/1.0 (#332)"
AUTH_FILE = Path("~/.local/share/opencode/auth.json").expanduser()
DEFAULT_OUT = Path("/tmp/opencode-georg/stt-probe")
HARD_CAP_USD = 15.0
TEXT_LIMIT = 300
DEFAULT_TIMEOUT = 120.0
CONTROL_TIMEOUT = 30.0
UPPER_BOUND_SECONDS = 300.0
UPPER_BOUND_BYTES = 25 * 1024 * 1024
UNKNOWN_PRICE_PER_S = 0.01

# Provider base URLs (OpenAI-compatible roots; opencode/config for zai-coding-plan,
# api.githubcopilot.com assumed for github-copilot — see the report).
PROVIDER_BASE = {
    "openrouter": "https://openrouter.ai/api/v1",
    "groq": "https://api.groq.com/openai/v1",
    "opencode": "https://opencode.ai/inference/openai/v1",
    "opencode-go": "https://opencode.ai/inference/go/openai/v1",
    "google": "https://generativelanguage.googleapis.com/v1beta/openai",
    "nvidia": "https://integrate.api.nvidia.com/v1",
    "cortecs": "https://api.cortecs.ai/v1",
    "deepseek": "https://api.deepseek.com/v1",
    "zai-coding-plan": "https://api.z.ai/api/coding/paas/v4",
    "github-copilot": "https://api.githubcopilot.com",
}
PROVIDER_ORDER = [
    "openrouter", "opencode", "opencode-go", "groq", "google",
    "nvidia", "cortecs", "deepseek", "zai-coding-plan", "github-copilot",
]

# Published Groq whisper prices (USD per second of audio; $/hour / 3600).
GROQ_PRICE_PER_S = {
    "whisper-large-v3-turbo": 0.04 / 3600.0,
    "whisper-large-v3": 0.111 / 3600.0,
}

# English cell labels (pinned; the report and the CSV must not leak German).
EXISTS = "exists"
NO_ENDPOINT = "no endpoint"
NOT_CHECKED = "not checked"
NOT_MEASURED_BUDGET = "not measured (budget)"
NOT_MEASURED_UPPER = "not measured (upper bound)"
NOT_MEASURED_NO_KEY = "not measured (no key)"
UPPER_BOUND_REACHED = "upper bound reached"
LIMIT_FOUND = "limit found"
OK = "ok"

CSV_COLUMNS = [
    "timestamp", "run", "provider", "host", "model", "axis", "encoding",
    "format", "bytes", "durationS", "params", "httpStatus", "controlStatus",
    "elapsedMs", "classification", "errorClass", "errorText",
    "responseFields", "usageCostUsd", "costUsd", "costSource",
    "cumulativeCostUsd",
]

SECRET_VALUES: list[str] = []

# Backstop patterns are assembled from pieces so this file itself never
# contains a token-looking literal (the repo's secret grep keys on shapes).
_BACKSTOP_SOURCES = [
    "(?:s" + r"k-[A-Za-z0-9_-]{8,})",
    "(?:g" + r"sk_[A-Za-z0-9]{8,})",
    "(?:A" + r"Iza[0-9A-Za-z_-]{20,})",
    "(?:nv" + r"api-[A-Za-z0-9_-]{8,})",
    "(?:gh" + r"p_[A-Za-z0-9]{10,})",
    "(?:github_" + r"pat_[A-Za-z0-9_]{10,})",
    "(?:Bea" + r"rer\s+[A-Za-z0-9._~+/-]{8,})",
]
BACKSTOP_PATTERNS = [re.compile(src) for src in _BACKSTOP_SOURCES]

REDACTED = "[REDACTED]"


# --------------------------------------------------------------------------
# redaction
# --------------------------------------------------------------------------

def register_secret(value) -> None:
    if value is None:
        return
    text = str(value)
    if len(text) >= 8 and text not in SECRET_VALUES:
        SECRET_VALUES.append(text)


def redact(text, limit: int = TEXT_LIMIT):
    """Exact-value scrub of every known secret, backstop patterns, <= limit."""
    if text is None:
        return None
    out = str(text)
    for secret in SECRET_VALUES:
        out = out.replace(secret, REDACTED)
    for pattern in BACKSTOP_PATTERNS:
        out = pattern.sub(REDACTED, out)
    out = " ".join(out.split())
    if len(out) > limit:
        out = out[: limit - 1] + "\u2026"
    return out


# --------------------------------------------------------------------------
# time / json helpers
# --------------------------------------------------------------------------

def now_iso() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def host_of(base_url: str) -> str:
    rest = base_url.split("://", 1)[-1]
    return rest.split("/", 1)[0]


# --------------------------------------------------------------------------
# credentials
# --------------------------------------------------------------------------

def load_auth() -> dict:
    if not AUTH_FILE.exists():
        raise SystemExit(f"{PROG}: missing credentials file {AUTH_FILE}")
    data = json.loads(AUTH_FILE.read_text(encoding="utf-8"))
    for entry in data.values():
        if isinstance(entry, dict):
            register_secret(entry.get("key"))
            register_secret(entry.get("access"))
            register_secret(entry.get("refresh"))
    return data


def credential_for(auth: dict, provider: str):
    """Return (token, kind) or (None, None). 'key' entries are API keys."""
    entry = auth.get(provider)
    if not isinstance(entry, dict):
        return None, None
    if entry.get("key"):
        return entry["key"], "api"
    if entry.get("access"):
        return entry["access"], "oauth"
    return None, None


# --------------------------------------------------------------------------
# HTTP
# --------------------------------------------------------------------------

def http_request(method, url, token=None, data=None, content_type=None,
                 timeout=DEFAULT_TIMEOUT, extra_headers=None):
    headers = {"User-Agent": UA, "Accept": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    if content_type:
        headers["Content-Type"] = content_type
    if extra_headers:
        headers.update(extra_headers)
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    started = time.monotonic()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            body = resp.read()
            return {
                "status": resp.status,
                "body": body,
                "headers": {k.lower(): v for k, v in resp.headers.items()},
                "elapsedMs": int((time.monotonic() - started) * 1000),
                "error": None,
            }
    except urllib.error.HTTPError as exc:
        body = exc.read()
        return {
            "status": exc.code,
            "body": body,
            "headers": {k.lower(): v for k, v in exc.headers.items()} if exc.headers else {},
            "elapsedMs": int((time.monotonic() - started) * 1000),
            "error": None,
        }
    except Exception as exc:  # URLError, socket timeout, ssl, ...
        return {
            "status": None,
            "body": b"",
            "headers": {},
            "elapsedMs": int((time.monotonic() - started) * 1000),
            "error": f"{type(exc).__name__}: {exc}",
        }


def request_with_retry(method, url, token=None, data=None, content_type=None,
                       timeout=DEFAULT_TIMEOUT, max_retries=2):
    """Serial request with Retry-After handling on 429 (cap: 60 s per wait)."""
    attempt = 0
    while True:
        result = http_request(method, url, token, data, content_type, timeout)
        if result["status"] != 429 or attempt >= max_retries:
            return result
        delay = 5.0
        retry_after = result["headers"].get("retry-after")
        if retry_after:
            try:
                delay = min(60.0, max(1.0, float(retry_after)))
            except ValueError:
                pass
        attempt += 1
        time.sleep(delay)


def endpoint_call(oauth, method, url, token, **kwargs):
    """Single-shot for OAuth entries, retry-aware for API keys.

    An OAuth access value must never be re-sent by the 429 retry loop, so the
    OAuth path bypasses ``request_with_retry`` and calls ``http_request``
    exactly once: the positive control, plus the probe only when the control
    answered 200 (the plan's N9 rule).
    """
    if oauth:
        return http_request(method, url, token, **kwargs)
    return request_with_retry(method, url, token, **kwargs)


def error_class(status, error):
    if error:
        low = error.lower()
        if "timed out" in low or "timeout" in low:
            return "timeout"
        return "network"
    if status is None:
        return "network"
    if 200 <= status < 300:
        return "none"
    if status in (401, 403):
        return "auth"
    if status == 429:
        return "rate_limit"
    if status == 413:
        return "too_large"
    if 400 <= status < 500:
        return "bad_request"
    if status >= 500:
        return "server"
    return "other"


def extract_error_text(body: bytes) -> str:
    """Short human-readable text from an error body (redacted)."""
    if not body:
        return ""
    text = body.decode("utf-8", errors="replace")
    try:
        parsed = json.loads(text)
        err = parsed.get("error") if isinstance(parsed, dict) else None
        if isinstance(err, dict):
            msg = err.get("message") or err.get("type") or ""
            code = err.get("code")
            if msg and code:
                return redact(f"{msg} (code={code})")
            if msg:
                return redact(msg)
        if isinstance(err, str):
            return redact(err)
    except Exception:
        pass
    return redact(text)


# --------------------------------------------------------------------------
# endpoint-existence classification (pure; covered by --self-test)
# --------------------------------------------------------------------------

def derive_endpoint_label(control_status, probe_status, oauth=False):
    """Label for one provider cell.

    control_status: HTTP status of GET {base}/models (the positive control).
    probe_status:   HTTP status of the structurally invalid POST, or None
                    when the probe was not sent.
    """
    if oauth and control_status != 200:
        return "not checked" if control_status is None else f"not checked (http {control_status})"
    if control_status != 200:
        return "unclear (auth/base)" if control_status is not None else "unclear (network)"
    if probe_status is None:
        return "unclear (network)"
    if probe_status in (400, 401, 422):
        return EXISTS
    if probe_status in (404, 405, 501):
        return NO_ENDPOINT
    return f"unclear ({probe_status})"


# --------------------------------------------------------------------------
# budget ledger
# --------------------------------------------------------------------------

class BudgetStop(Exception):
    """Raised before a request that would exceed the hard USD cap."""


class Ledger:
    """Append-only JSONL ledger with a hard cap that resumes across runs."""

    def __init__(self, out_dir: Path, cap_usd: float):
        self.dir = Path(out_dir)
        self.dir.mkdir(parents=True, exist_ok=True)
        self.cap = float(cap_usd)
        self.state_path = self.dir / "ledger.json"
        self.total = self._recover()

    def _recover(self) -> float:
        """Cumulative spend over ALL *.jsonl files in the output dir."""
        total = 0.0
        for path in sorted(self.dir.glob("*.jsonl")):
            for line in path.read_text(encoding="utf-8").splitlines():
                line = line.strip()
                if not line:
                    continue
                try:
                    total += float(json.loads(line).get("costUsd") or 0.0)
                except Exception:
                    continue
        return round(total, 8)

    def _save(self) -> None:
        payload = {"capUsd": self.cap, "totalUsd": round(self.total, 8),
                   "updated": now_iso()}
        self.state_path.write_text(json.dumps(payload, indent=1) + "\n", encoding="utf-8")

    def can_spend(self, estimate_usd: float) -> bool:
        return self.total + max(0.0, float(estimate_usd)) <= self.cap

    def append(self, jsonl_name: str, record: dict) -> dict:
        cost = float(record.get("costUsd") or 0.0)
        self.total = round(self.total + cost, 8)
        record["cumulativeCostUsd"] = self.total
        record["budgetCapUsd"] = self.cap
        line = json.dumps(record, ensure_ascii=False, sort_keys=False)
        with (self.dir / jsonl_name).open("a", encoding="utf-8") as handle:
            handle.write(line + "\n")
        self._save()
        return record


# --------------------------------------------------------------------------
# record construction
# --------------------------------------------------------------------------

def base_record(run, provider, model=None, axis=None, encoding=None,
                format=None, bytes_=None, duration_s=None, params=None,
                http_status=None, elapsed_ms=None, classification=None,
                error_class_=None, error_text=None, response_fields=None,
                usage_cost=None, cost=0.0, cost_source="none", note=None,
                **extra):
    record = {
        "timestamp": now_iso(),
        "run": run,
        "provider": provider,
        "host": host_of(PROVIDER_BASE.get(provider, "")),
        "model": model,
        "axis": axis,
        "encoding": encoding,
        "format": format,
        "bytes": bytes_,
        "durationS": duration_s,
        "params": params or {},
        "httpStatus": http_status,
        "controlStatus": None,
        "elapsedMs": elapsed_ms,
        "classification": classification,
        "errorClass": error_class_,
        "errorText": error_text,
        "responseFields": response_fields,
        "usageCostUsd": usage_cost,
        "costUsd": round(float(cost), 8),
        "costSource": cost_source,
        "note": note,
    }
    record.update(extra)
    # Central redaction on write: no caller can leak a secret through a text
    # field, whatever it passed in (idempotent — already-redacted text stays).
    for field_name in ("errorText", "controlErrorText"):
        if record.get(field_name) is not None:
            record[field_name] = redact(record[field_name])
    return record


# --------------------------------------------------------------------------
# pricing / cost estimate
# --------------------------------------------------------------------------

class Pricing:
    def __init__(self, out_dir: Path):
        self.path = out_dir / "pricing.json"
        self.cat = {}
        if self.path.exists():
            try:
                self.cat = json.loads(self.path.read_text(encoding="utf-8"))
            except Exception:
                self.cat = {}

    def price_per_s(self, provider, model):
        if provider == "groq":
            return GROQ_PRICE_PER_S.get(model)
        if provider == "openrouter":
            entry = self.cat.get(model)
            if entry is None:
                return None
            if isinstance(entry, dict) and entry.get("calibratedPerS"):
                return float(entry["calibratedPerS"])
            if isinstance(entry, (int, float)):
                return float(entry)
            if isinstance(entry, dict) and entry.get("prompt") is not None:
                return float(entry["prompt"])
        return None

    def estimate(self, provider, model, duration_s):
        per_s = self.price_per_s(provider, model)
        if per_s is None:
            per_s = UNKNOWN_PRICE_PER_S
        return round(float(per_s) * float(duration_s or 0.0), 8)

    def calibrate(self, provider, model, cost, duration_s):
        """Replace the catalog-based estimate with the observed price/s."""
        if provider != "openrouter" or not duration_s or duration_s <= 0:
            return
        if cost is None or cost <= 0:
            return
        entry = self.cat.get(model)
        per_s = round(float(cost) / float(duration_s), 10)
        if isinstance(entry, dict):
            entry["calibratedPerS"] = per_s
        else:
            self.cat[model] = {"prompt": entry, "calibratedPerS": per_s}
        self.path.write_text(json.dumps(self.cat, indent=1, sort_keys=True), encoding="utf-8")


def usage_cost_from_body(body: bytes):
    """usage.cost / usage.total_cost if the provider reports it, else None."""
    try:
        parsed = json.loads(body.decode("utf-8", errors="replace"))
    except Exception:
        return None
    if not isinstance(parsed, dict):
        return None
    usage = parsed.get("usage")
    if isinstance(usage, dict):
        for name in ("cost", "total_cost", "totalCost"):
            if usage.get(name) is not None:
                try:
                    return float(usage[name])
                except (TypeError, ValueError):
                    pass
    return None


RESPONSE_FIELD_NAMES = [
    "text", "language", "language_probability", "duration", "segments",
    "usage", "provider", "model",
]


def response_fields_of(body: bytes):
    try:
        parsed = json.loads(body.decode("utf-8", errors="replace"))
    except Exception:
        return None
    if not isinstance(parsed, dict):
        return None
    fields = {name: (name in parsed and parsed[name] is not None)
              for name in RESPONSE_FIELD_NAMES}
    fields["_keys"] = sorted(parsed.keys())[:20]
    return fields


def text_sample_of(body: bytes, limit: int = 120):
    try:
        parsed = json.loads(body.decode("utf-8", errors="replace"))
    except Exception:
        return None
    if not isinstance(parsed, dict):
        return None
    text = parsed.get("text")
    if isinstance(text, str):
        return " ".join(text.split())[:limit]
    return None


# --------------------------------------------------------------------------
# audio fixtures (built in Schritt 2 under <out>/audio; read only here)
# --------------------------------------------------------------------------

def audio_dir(out_dir: Path) -> Path:
    return Path(out_dir) / "audio"


def fixture_paths(out_dir):
    adir = audio_dir(out_dir)
    return {
        "wav": adir / "clip_3s.wav",
        "wav48": adir / "clip_3s_48k.wav",
        "ogg": adir / "clip_3s.ogg",
        "mp3": adir / "clip_3s.mp3",
        "bad": adir / "bad.wav",
    }


def require_fixtures(out_dir):
    paths = fixture_paths(out_dir)
    missing = [str(p) for p in paths.values() if not p.exists()]
    if missing:
        raise SystemExit(f"{PROG}: missing audio fixtures: {', '.join(missing)} "
                         f"(build them under {audio_dir(out_dir)} first)")
    return paths


def wav_params(path: Path):
    """Read (bytes, duration_s) from a RIFF/WAVE header without external tools."""
    data = path.read_bytes()
    if data[:4] != b"RIFF" or data[8:12] != b"WAVE":
        raise SystemExit(f"{PROG}: {path} is not a WAV file")
    pos = 12
    byte_rate = None
    data_size = len(data) - 44
    while pos + 8 <= len(data):
        chunk_id = data[pos:pos + 4]
        chunk_size = int.from_bytes(data[pos + 4:pos + 8], "little")
        if chunk_id == b"fmt ":
            byte_rate = int.from_bytes(data[pos + 16:pos + 20], "little")
        if chunk_id == b"data":
            data_size = min(chunk_size, len(data) - pos - 8)
            break
        pos += 8 + chunk_size + (chunk_size & 1)
    if not byte_rate:
        raise SystemExit(f"{PROG}: no byte rate in {path}")
    return len(data), data_size / float(byte_rate)


def ogg_duration(path: Path):
    """Duration via ffprobe when available, else None."""
    try:
        out = subprocess.run(
            ["ffprobe", "-v", "error", "-show_entries", "format=duration",
             "-of", "csv=p=0", str(path)],
            capture_output=True, text=True, timeout=60,
        )
        if out.returncode == 0:
            return float(out.stdout.strip())
    except Exception:
        pass
    return None


def fixture_meta(out_dir):
    paths = fixture_paths(out_dir)
    meta = {"dir": str(audio_dir(out_dir))}
    size, dur = wav_params(paths["wav"])
    meta["wav"] = {"bytes": size, "durationS": round(dur, 3),
                   "sampleRate": 16000, "channels": 1, "bits": 16}
    size48, dur48 = wav_params(paths["wav48"])
    meta["wav48"] = {"bytes": size48, "durationS": round(dur48, 3),
                     "sampleRate": 48000, "channels": 1, "bits": 16}
    ogg_dur = ogg_duration(paths["ogg"])
    meta["ogg"] = {"bytes": paths["ogg"].stat().st_size,
                   "durationS": round(ogg_dur, 3) if ogg_dur else None}
    meta["mp3"] = {"bytes": paths["mp3"].stat().st_size,
                   "durationS": ogg_duration(paths["mp3"])}
    meta["bad"] = {"bytes": paths["bad"].stat().st_size}
    return meta


# --------------------------------------------------------------------------
# multipart / JSON request builders
# --------------------------------------------------------------------------

def build_multipart(fields, file_part=None):
    boundary = "----sttprobe" + uuid.uuid4().hex
    chunks = []
    for name, value in fields:
        chunks.append(
            f"--{boundary}\r\n"
            f'Content-Disposition: form-data; name="{name}"\r\n\r\n'
            f"{value}\r\n".encode("utf-8")
        )
    if file_part is not None:
        field_name, filename, ctype, data = file_part
        chunks.append(
            f"--{boundary}\r\n"
            f'Content-Disposition: form-data; name="{field_name}"; '
            f'filename="{filename}"\r\n'
            f"Content-Type: {ctype}\r\n\r\n".encode("utf-8")
            + data + b"\r\n"
        )
    chunks.append(f"--{boundary}--\r\n".encode("utf-8"))
    return b"".join(chunks), f"multipart/form-data; boundary={boundary}"


def transcription_url(provider):
    return PROVIDER_BASE[provider] + "/audio/transcriptions"


def models_url(provider):
    return PROVIDER_BASE[provider] + "/models"


# --------------------------------------------------------------------------
# subcommand: endpoints
# --------------------------------------------------------------------------

def cmd_endpoints(args):
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    auth = load_auth()
    ledger = Ledger(out, args.budget_usd)
    providers = [p for p in PROVIDER_ORDER if p in auth]
    for provider in auth:
        if provider not in providers:
            providers.append(provider)

    for provider in providers:
        base = PROVIDER_BASE.get(provider)
        if not base:
            ledger.append("endpoints.jsonl", base_record(
                "endpoints", provider, axis="endpoint_existence",
                encoding="none", classification=NOT_CHECKED,
                error_class_="config", note="no base URL known"))
            continue
        token, kind = credential_for(auth, provider)
        if not token:
            ledger.append("endpoints.jsonl", base_record(
                "endpoints", provider, axis="endpoint_existence",
                encoding="none", classification=NOT_MEASURED_NO_KEY,
                error_class_="config", note="no credential in auth file"))
            continue
        oauth = kind == "oauth"

        # 1) mandatory positive control: GET {base}/models
        #    OAuth entries are single-shot (endpoint_call): no retry loop may
        #    re-send the access value.
        control = endpoint_call(
            oauth, "GET", models_url(provider), token,
            timeout=args.timeout if args.timeout < CONTROL_TIMEOUT else CONTROL_TIMEOUT)
        control_status = control["status"]
        control_text = redact(control["error"]) if control["error"] else extract_error_text(control["body"])

        # 2) probe: POST {base}/audio/transcriptions with a structurally
        #    invalid body (no file part, no model) — never a valid request.
        #    For an OAuth entry the probe is sent ONLY when the control
        #    answered 200 (the N9 rule); that is the second and last use of
        #    the access value.
        probe_status = None
        probe_elapsed = None
        probe_text = None
        probe_error = None
        if oauth and control_status != 200:
            note = "OAuth credential: probe skipped (control call not 200)"
        else:
            probe = endpoint_call(
                oauth, "POST", transcription_url(provider), token,
                data=b"", content_type="text/plain", timeout=CONTROL_TIMEOUT)
            probe_status = probe["status"]
            probe_elapsed = probe["elapsedMs"]
            probe_error = probe["error"]
            probe_text = redact(probe["error"]) if probe["error"] else extract_error_text(probe["body"])
            note = "structurally invalid POST (empty body, no file part)"

        label = derive_endpoint_label(control_status, probe_status, oauth=oauth)
        record = base_record(
            "endpoints", provider, axis="endpoint_existence", encoding="none",
            http_status=probe_status, elapsed_ms=probe_elapsed,
            classification=label,
            error_class_=error_class(probe_status, probe_error) if probe_status is not None or probe_error else None,
            error_text=probe_text,
            cost=0.0, cost_source="free",
            note=note,
            controlStatus=control_status,
            controlErrorText=control_text,
            credentialKind=kind,
            baseUrl=base,
        )
        ledger.append("endpoints.jsonl", record)
        print(f"endpoints {provider:18s} control={control_status} probe={probe_status} -> {label}")
    return 0


# --------------------------------------------------------------------------
# subcommand: catalog
# --------------------------------------------------------------------------

def cmd_catalog(args):
    out = Path(out_dir_of(args))
    out.mkdir(parents=True, exist_ok=True)
    catalog_dir = out / "catalog"
    catalog_dir.mkdir(parents=True, exist_ok=True)
    auth = load_auth()
    ledger = Ledger(out, args.budget_usd)

    jobs = [
        ("openrouter", "https://openrouter.ai/api/v1/audio/transcriptions/models",
         "openrouter_audio_transcriptions_models.json", "audio transcription catalog"),
        ("openrouter", "https://openrouter.ai/api/v1/models?output_modalities=transcription",
         "openrouter_models_output_modalities_transcription.json", "transcription-filtered model list"),
        ("groq", "https://api.groq.com/openai/v1/models",
         "groq_models.json", "model list"),
    ]
    pricing = {}
    for provider, url, filename, label in jobs:
        token, kind = credential_for(auth, provider)
        if not token:
            print(f"catalog {provider} skipped: no credential")
            continue
        result = request_with_retry("GET", url, token, timeout=args.timeout)
        status = result["status"]
        count = None
        payload = None
        try:
            payload = json.loads(result["body"].decode("utf-8", errors="replace"))
        except Exception:
            payload = None
        if isinstance(payload, dict) and isinstance(payload.get("data"), list):
            count = len(payload["data"])
            if filename.startswith("openrouter_models_output_modalities"):
                for item in payload["data"]:
                    price = None
                    p = (item.get("pricing") or {})
                    try:
                        price = float(p.get("prompt")) if p.get("prompt") is not None else None
                    except (TypeError, ValueError):
                        price = None
                    pricing[item.get("id")] = {"prompt": price,
                                               "completion": p.get("completion")}
        snapshot = {
            "retrievedAt": now_iso(),
            "url": url,
            "httpStatus": status,
            "itemCount": count,
            "label": label,
            "body": payload if payload is not None else redact(result["body"].decode("utf-8", errors="replace"), 2000),
        }
        (catalog_dir / filename).write_text(json.dumps(snapshot, indent=1), encoding="utf-8")
        if pricing:
            (out / "pricing.json").write_text(json.dumps(pricing, indent=1, sort_keys=True), encoding="utf-8")
        ledger.append("catalog.jsonl", base_record(
            "catalog", provider, axis="catalog", encoding="none",
            http_status=status, elapsed_ms=result["elapsedMs"],
            classification=OK if status == 200 else f"http {status}",
            error_class_=error_class(status, result["error"]),
            error_text=redact(result["error"]) if result["error"] else (extract_error_text(result["body"]) if status != 200 else None),
            cost=0.0, cost_source="free",
            note=f"{label}: {count} items, snapshot {filename}",
            baseUrl=url,
        ))
        print(f"catalog {provider:11s} {label}: status={status} items={count} -> catalog/{filename}")
    return 0


def out_dir_of(args):
    return getattr(args, "out", None) or str(DEFAULT_OUT)


# --------------------------------------------------------------------------
# matrix cell definitions
# --------------------------------------------------------------------------

def matrix_cells():
    """(axis, kind, kwargs) — the seven horizontal axes of the plan."""
    cells = []
    cells.append(("baseline_verbose", "multipart",
                  {"fields": [("response_format", "verbose_json")],
                   "fixture": "wav", "params": {"response_format": "verbose_json"}}))
    cells.append(("encoding_json", "json", {"fixture": "wav",
                                            "params": {"encoding": "json", "format": "wav"}}))
    for rf in ("json", "text", "srt", "vtt"):
        cells.append((f"response_format_{rf}", "multipart",
                      {"fields": [("response_format", rf)],
                       "fixture": "wav", "params": {"response_format": rf}}))
    cells.append(("param_language", "multipart",
                  {"fields": [("response_format", "json"), ("language", "en")],
                   "fixture": "wav", "params": {"response_format": "json", "language": "en"}}))
    cells.append(("param_prompt", "multipart",
                  {"fields": [("response_format", "json"),
                              ("prompt", "Polished Recognition probe transcript.")],
                   "fixture": "wav",
                   "params": {"response_format": "json", "prompt": "Polished Recognition probe transcript."}}))
    cells.append(("param_keyterms", "multipart",
                  {"fields": [("response_format", "json"), ("keyterms", "Polished"),
                              ("keyterms", "Recognition")],
                   "fixture": "wav",
                   "params": {"response_format": "json", "keyterms": ["Polished", "Recognition"]}}))
    cells.append(("param_temperature", "multipart",
                  {"fields": [("response_format", "json"), ("temperature", "0")],
                   "fixture": "wav",
                   "params": {"response_format": "json", "temperature": 0}}))
    cells.append(("param_timestamp_granularities", "multipart",
                  {"fields": [("response_format", "json"),
                              ("timestamp_granularities", "word")],
                   "fixture": "wav",
                   "params": {"response_format": "json",
                              "timestamp_granularities": ["word"]}}))
    cells.append(("param_diarize", "multipart",
                  {"fields": [("response_format", "verbose_json"), ("diarize", "true")],
                   "fixture": "wav",
                   "params": {"response_format": "verbose_json", "diarize": True}}))
    cells.append(("param_unknown_field", "multipart",
                  {"fields": [("response_format", "json"), ("probe_unknown_field", "1")],
                   "fixture": "wav",
                   "params": {"response_format": "json", "probe_unknown_field": "1"}}))
    cells.append(("format_ogg", "multipart",
                  {"fields": [("response_format", "verbose_json")],
                   "fixture": "ogg", "params": {"response_format": "verbose_json"}}))
    cells.append(("error_bad_format", "multipart",
                  {"fields": [("response_format", "verbose_json")],
                   "fixture": "bad", "params": {"response_format": "verbose_json"}}))
    return cells


FIXTURE_MEDIA = {
    "wav": ("audio.wav", "audio/wav"),
    "wav48": ("audio.wav", "audio/wav"),
    "ogg": ("audio.ogg", "audio/ogg"),
    "mp3": ("audio.mp3", "audio/mpeg"),
    "bad": ("bad.wav", "audio/wav"),
}


def fixture_info(paths, key):
    path = paths[key]
    filename, ctype = FIXTURE_MEDIA[key]
    data = path.read_bytes()
    size = len(data)
    if key in ("wav", "wav48"):
        _, dur = wav_params(path)
    elif key == "ogg":
        dur = ogg_duration(path)
    else:
        dur = None
    return {"path": path, "data": data, "bytes": size, "duration_s": dur,
            "filename": filename, "content_type": ctype}


def send_cell(provider, model, cell_axis, kind, kwargs, fixture, token,
              timeout):
    """Send one measurement request; returns the raw result + sent metadata."""
    url = transcription_url(provider)
    if kind == "multipart":
        fields = [("model", model)] + list(kwargs.get("fields") or [])
        data, ctype = build_multipart(
            fields,
            ("file", fixture["filename"], fixture["content_type"], fixture["data"]))
        result = request_with_retry("POST", url, token, data, ctype, timeout)
        encoding = "multipart"
    else:  # json body with base64 input_audio
        payload = {
            "model": model,
            "input_audio": {
                "data": base64.b64encode(fixture["data"]).decode("ascii"),
                "format": kwargs.get("params", {}).get("format", "wav"),
            },
        }
        body = json.dumps(payload).encode("utf-8")
        result = request_with_retry("POST", url, token, body, "application/json", timeout)
        encoding = "json"
    return result, encoding


def model_order(out_dir):
    """OpenRouter model IDs from the catalog snapshot, cheapest first."""
    catdir = Path(out_dir) / "catalog"
    path = catdir / "openrouter_models_output_modalities_transcription.json"
    if not path.exists():
        raise SystemExit(f"{PROG}: run the catalog subcommand first ({path} missing)")
    snap = json.loads(path.read_text(encoding="utf-8"))
    items = (snap.get("body") or {}).get("data") or []
    price = {}
    for item in items:
        p = item.get("pricing") or {}
        try:
            price[item["id"]] = float(p.get("prompt"))
        except (TypeError, ValueError, KeyError):
            price[item["id"]] = float("inf")
    return sorted(price, key=lambda mid: (price[mid], mid))


def groq_model_order(out_dir):
    path = Path(out_dir) / "catalog" / "groq_models.json"
    if not path.exists():
        return ["whisper-large-v3-turbo", "whisper-large-v3"]
    snap = json.loads(path.read_text(encoding="utf-8"))
    items = (snap.get("body") or {}).get("data") or []
    ids = [m["id"] for m in items if isinstance(m, dict) and "whisper" in str(m.get("id", "")).lower()]
    return sorted(ids, key=lambda mid: (GROQ_PRICE_PER_S.get(mid, 1.0), mid))


# --------------------------------------------------------------------------
# subcommand: matrix
# --------------------------------------------------------------------------

def cmd_matrix(args):
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    paths = require_fixtures(out)
    auth = load_auth()
    ledger = Ledger(out, args.budget_usd)
    pricing = Pricing(out)
    fixtures = {k: fixture_info(paths, k) for k in ("wav", "ogg", "bad")}

    endpoints = []
    if args.endpoint:
        endpoints = [e.strip() for e in args.endpoint.split(",") if e.strip()]
    else:
        endpoints = ["openrouter", "groq"]

    cells = matrix_cells()
    only_axes = [a.strip() for a in (args.axis or "").split(",") if a.strip()]
    if only_axes:
        cells = [c for c in cells if c[0] in only_axes]
    budget_stopped = False
    sent = 0
    rows = 0

    for provider in endpoints:
        token, _kind = credential_for(auth, provider)
        if not token:
            print(f"matrix {provider}: no credential — skipped")
            continue
        only = [m.strip() for m in (args.model or "").split(",") if m.strip()]
        if provider == "openrouter":
            models = model_order(out)
        elif provider == "groq":
            # only whisper-family models are transcription-capable there
            models = [m for m in groq_model_order(out) if "whisper" in m.lower()]
        else:
            # non-catalog endpoint: an explicit --model list IS the sweep set
            models = only
            if not models:
                print(f"matrix {provider}: no catalog — pass --model with explicit "
                      f"names — skipped")
                continue
        if only and provider in ("openrouter", "groq"):
            models = [m for m in models if m in only]
        print(f"matrix {provider}: {len(models)} models x {len(cells)} axes (cap {ledger.cap} USD, spent {ledger.total})")
        for model in models:
            for axis, kind, kwargs in cells:
                if provider == "openrouter" and axis in ("format_ogg", "error_bad_format"):
                    rf = limit_response_format(out, provider, model)
                    if rf != "verbose_json":
                        kwargs = {"fields": [("response_format", rf)],
                                  "fixture": kwargs["fixture"],
                                  "params": {"response_format": rf}}
                fixture = fixtures[kwargs["fixture"]]
                estimate = pricing.estimate(provider, model, fixture["duration_s"] or 3.0)
                if not budget_stopped and not ledger.can_spend(estimate):
                    budget_stopped = True
                    print(f"matrix budget cap reached before {provider}/{model}/{axis} "
                          f"(spent {ledger.total:.4f} + est {estimate:.6f} > {ledger.cap})")
                if budget_stopped:
                    recorder = base_record(
                        "matrix", provider, model, axis=axis, encoding=kind if kind == "json" else "multipart",
                        format=kwargs["fixture"], bytes_=fixture["bytes"],
                        duration_s=fixture["duration_s"], params=kwargs.get("params") or {},
                        classification=NOT_MEASURED_BUDGET, cost=0.0,
                        cost_source="none", note="budget cap reached before request")
                    ledger.append("matrix.jsonl", recorder)
                    rows += 1
                    continue
                result, encoding = send_cell(provider, model, axis, kind, kwargs,
                                             fixture, token, args.timeout)
                sent += 1
                status = result["status"]
                body = result["body"]
                usage_cost = usage_cost_from_body(body) if status == 200 else None
                if status == 200:
                    cost = usage_cost if usage_cost is not None else estimate
                    source = "usage.cost" if usage_cost is not None else "estimate"
                    pricing.calibrate(provider, model, usage_cost, fixture["duration_s"])
                else:
                    cost = 0.0
                    source = "none"
                record = base_record(
                    "matrix", provider, model, axis=axis, encoding=encoding,
                    format=kwargs["fixture"], bytes_=fixture["bytes"],
                    duration_s=fixture["duration_s"], params=kwargs.get("params") or {},
                    http_status=status, elapsed_ms=result["elapsedMs"],
                    classification=OK if status == 200 else (f"http {status}" if status else "network error"),
                    error_class_=error_class(status, result["error"]),
                    error_text=(redact(result["error"]) if result["error"]
                                else (extract_error_text(body) if status != 200 else None)),
                    response_fields=response_fields_of(body) if status == 200 else None,
                    usage_cost=usage_cost,
                    cost=cost, cost_source=source,
                    note=(text_sample_of(body) if status == 200 else None),
                )
                ledger.append("matrix.jsonl", record)
                rows += 1
                if args.verbose:
                    print(f"  {provider}/{model}/{axis}: {status} cost={record['costUsd']:.6f}")
        # per-endpoint error case: unknown model
        if not budget_stopped:
            fixture = fixtures["wav"]
            estimate = pricing.estimate(provider, "probe-no-such-model-332",
                                        fixture["duration_s"] or 3.0)
            if ledger.can_spend(estimate):
                result, encoding = send_cell(
                    provider, "probe-no-such-model-332", "error_unknown_model",
                    "multipart", {"fields": [("response_format", "verbose_json")],
                                  "params": {"response_format": "verbose_json"}},
                    fixture, token, args.timeout)
                sent += 1
                status = result["status"]
                ledger.append("matrix.jsonl", base_record(
                    "matrix", provider, "probe-no-such-model-332",
                    axis="error_unknown_model", encoding=encoding, format="wav",
                    bytes_=fixture["bytes"], duration_s=fixture["duration_s"],
                    params={"response_format": "verbose_json"},
                    http_status=status, elapsed_ms=result["elapsedMs"],
                    classification=OK if status == 200 else (f"http {status}" if status else "network error"),
                    error_class_=error_class(status, result["error"]),
                    error_text=(redact(result["error"]) if result["error"]
                                else (extract_error_text(result["body"]) if status != 200 else None)),
                    cost=0.0, cost_source="none"))
                rows += 1
    print(f"matrix done: {sent} requests, {rows} rows, ledger total {ledger.total:.4f} USD")
    return 0


# --------------------------------------------------------------------------
# subcommand: limits
# --------------------------------------------------------------------------

def _pcm_frames(path: Path):
    """Raw PCM data bytes from a 16-bit mono WAV (skips the header)."""
    data = path.read_bytes()
    pos = 12
    while pos + 8 <= len(data):
        cid = data[pos:pos + 4]
        size = int.from_bytes(data[pos + 4:pos + 8], "little")
        if cid == b"data":
            return data[pos + 8:pos + 8 + size]
        pos += 8 + size + (size & 1)
    raise SystemExit(f"{PROG}: no data chunk in {path}")


def wav_bytes_of(target_bytes: int, pcm: bytes) -> bytes:
    """A valid 16-bit mono PCM WAV of exactly target_bytes (repeating pcm)."""
    target = max(44 + 2, target_bytes)
    payload_bytes = target - 44
    payload_bytes -= payload_bytes % 2
    header = bytearray(44)
    header[0:4] = b"RIFF"
    header[4:8] = (36 + payload_bytes).to_bytes(4, "little")
    header[8:12] = b"WAVE"
    header[12:16] = b"fmt "
    header[16:20] = (16).to_bytes(4, "little")
    header[20:22] = (1).to_bytes(2, "little")
    header[22:24] = (1).to_bytes(2, "little")
    sample_rate = 48000
    header[24:28] = sample_rate.to_bytes(4, "little")
    header[28:32] = (sample_rate * 2).to_bytes(4, "little")
    header[32:34] = (2).to_bytes(2, "little")
    header[34:36] = (16).to_bytes(2, "little")
    header[36:40] = b"data"
    header[40:44] = payload_bytes.to_bytes(4, "little")
    repeat = (payload_bytes // len(pcm)) + 1
    return bytes(header) + (pcm * repeat)[:payload_bytes]


def wav_bytes_for_duration(duration_s: float, pcm16: bytes) -> bytes:
    """A 16 kHz mono 16-bit WAV of roughly duration_s (for OGG encoding)."""
    bytes_needed = int(duration_s * 32000)
    bytes_needed -= bytes_needed % 2
    payload = (pcm16 * ((bytes_needed // max(1, len(pcm16))) + 1))[:bytes_needed]
    header = bytearray(44)
    header[0:4] = b"RIFF"
    header[4:8] = (36 + len(payload)).to_bytes(4, "little")
    header[8:12] = b"WAVE"
    header[12:16] = b"fmt "
    header[16:20] = (16).to_bytes(4, "little")
    header[20:22] = (1).to_bytes(2, "little")
    header[22:24] = (1).to_bytes(2, "little")
    header[24:28] = (16000).to_bytes(4, "little")
    header[28:32] = (32000).to_bytes(4, "little")
    header[32:34] = (2).to_bytes(2, "little")
    header[34:36] = (16).to_bytes(2, "little")
    header[36:40] = b"data"
    header[40:44] = len(payload).to_bytes(4, "little")
    return bytes(header) + payload


def encode_ogg(wav_path: Path, ogg_path: Path):
    """ffmpeg -> OGG Opus 24 kbps (same bitrate as OpusOggTranscoder)."""
    cmd = ["ffmpeg", "-y", "-v", "error", "-i", str(wav_path),
           "-c:a", "libopus", "-b:a", "24k", "-ac", "1", str(ogg_path)]
    proc = subprocess.run(cmd, capture_output=True, text=True, timeout=600)
    if proc.returncode != 0:
        raise SystemExit(f"{PROG}: ffmpeg failed: {proc.stderr.strip()[:200]}")


NO_ACCEPTED_SIZE = "not measured (no accepted size)"


def _limit_request(provider, model, token, filename, ctype, data, timeout, rf):
    fields = [("model", model), ("response_format", rf)]
    body, multipart_ctype = build_multipart(fields, ("file", filename, ctype, data))
    return request_with_retry("POST", transcription_url(provider), token,
                              body, multipart_ctype, timeout)


def _run_binary_search(label, provider, model, token, axis, ledger, pricing,
                       low, high, mid_fn, send_fn, timeout, args, tol, rf):
    """Bisect [low, high] on accepted/rejected; records every attempt."""
    stop = False
    max_accepted = None
    accepted_any = False
    while high - low > tol:
        if stop:
            break
        mid = mid_fn(low, high)
        data, desc, duration_s = send_fn(mid)
        estimate = pricing.estimate(provider, model, duration_s)
        if not ledger.can_spend(estimate):
            ledger.append("limits.jsonl", base_record(
                "limits", provider, model, axis=axis, encoding="multipart",
                format=("ogg" if "duration" in axis else "wav"), bytes_=len(data),
                duration_s=round(duration_s, 2), params={"response_format": rf},
                classification=NOT_MEASURED_BUDGET, cost=0.0, cost_source="none",
                note="budget cap reached before request"))
            stop = True
            break
        result = _limit_request(provider, model, token, label, desc["ctype"], data, timeout, rf)
        status = result["status"]
        usage = usage_cost_from_body(result["body"]) if status == 200 else None
        if status == 200:
            cost = usage if usage is not None else estimate
            source = "usage.cost" if usage is not None else "estimate"
            pricing.calibrate(provider, model, usage, duration_s)
        else:
            cost = 0.0
            source = "none"
        ok = status == 200
        ledger.append("limits.jsonl", base_record(
            "limits", provider, model, axis=axis, encoding="multipart",
            format=("ogg" if "duration" in axis else "wav"), bytes_=len(data),
            duration_s=round(duration_s, 2), params={"response_format": rf},
            http_status=status, elapsed_ms=result["elapsedMs"],
            classification=OK if ok else (f"http {status}" if status else "network error"),
            error_class_=error_class(status, result["error"]),
            error_text=(redact(result["error"]) if result["error"]
                        else (extract_error_text(result["body"]) if status != 200 else None)),
            response_fields=response_fields_of(result["body"]) if ok else None,
            usage_cost=usage, cost=cost, cost_source=source,
            note=(f"bisect mid={mid}; " + ("accepted" if ok else "rejected"))))
        print(f"limits {provider}/{model}/{axis}: mid={mid} -> {status}")
        if ok:
            low = mid
            max_accepted = mid
            accepted_any = True
        else:
            high = mid
    if not accepted_any:
        classification = NO_ACCEPTED_SIZE
    elif max_accepted is not None and max_accepted >= _upper_of(axis) - tol:
        classification = UPPER_BOUND_REACHED
    else:
        classification = LIMIT_FOUND
    ledger.append("limits.jsonl", base_record(
        "limits", provider, model, axis=axis + "_summary", encoding="multipart",
        format=("ogg" if "duration" in axis else "wav"),
        bytes_=(max_accepted if "bytes" in axis else None),
        duration_s=(max_accepted if "duration" in axis else None),
        params={"response_format": rf},
        classification=classification,
        cost=0.0, cost_source="none",
        note=f"maxAccepted={max_accepted}"))
    return max_accepted


def _upper_of(axis):
    return UPPER_BOUND_SECONDS if "duration" in axis else UPPER_BOUND_BYTES


def _bound_probe(label, provider, model, token, axis, ledger, pricing, value,
                 send_fn, timeout, rf):
    """One explicit request at exactly the confirmed upper bound."""
    data, desc, duration_s = send_fn(value)
    estimate = pricing.estimate(provider, model, duration_s)
    if not ledger.can_spend(estimate):
        ledger.append("limits.jsonl", base_record(
            "limits", provider, model, axis=axis + "_bound", encoding="multipart",
            format=("ogg" if "duration" in axis else "wav"), bytes_=len(data),
            duration_s=round(duration_s, 2), params={"response_format": rf},
            classification=NOT_MEASURED_BUDGET, cost=0.0, cost_source="none",
            note="budget cap reached before request"))
        return None
    result = _limit_request(provider, model, token, label, desc["ctype"], data, timeout, rf)
    status = result["status"]
    usage = usage_cost_from_body(result["body"]) if status == 200 else None
    ok = status == 200
    cost = (usage if usage is not None else estimate) if ok else 0.0
    source = ("usage.cost" if usage is not None else "estimate") if ok else "none"
    if ok:
        pricing.calibrate(provider, model, usage, duration_s)
    ledger.append("limits.jsonl", base_record(
        "limits", provider, model, axis=axis + "_bound", encoding="multipart",
        format=("ogg" if "duration" in axis else "wav"), bytes_=len(data),
        duration_s=round(duration_s, 2), params={"response_format": rf},
        http_status=status, elapsed_ms=result["elapsedMs"],
        classification=OK if ok else (f"http {status}" if status else "network error"),
        error_class_=error_class(status, result["error"]),
        error_text=(redact(result["error"]) if result["error"]
                    else (extract_error_text(result["body"]) if not ok else None)),
        response_fields=response_fields_of(result["body"]) if ok else None,
        usage_cost=usage, cost=cost, cost_source=source,
        note=f"upper bound probe at {value}"))
    print(f"limits {provider}/{model}/{axis}_bound: -> {status}")
    return status


def limit_response_format(out_dir, provider, model):
    """Pick a response_format the model actually accepts (OpenRouter catalog)."""
    if provider == "openrouter":
        path = Path(out_dir) / "catalog" / "openrouter_audio_transcriptions_models.json"
        if path.exists():
            try:
                snap = json.loads(path.read_text(encoding="utf-8"))
                for item in (snap.get("body") or {}).get("data") or []:
                    if item.get("id") != model:
                        continue
                    out_mods = item.get("output_modalities") or []
                    params = (out_mods[0] if out_mods else {}).get("supported_parameters") or {}
                    values = ((params.get("response_format") or {}).get("values") or [])
                    if "verbose_json" in values:
                        return "verbose_json"
                    if "json" in values:
                        return "json"
            except Exception:
                pass
    return "verbose_json"


def cmd_limits(args):
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    paths = require_fixtures(out)
    auth = load_auth()
    ledger = Ledger(out, args.budget_usd)
    pricing = Pricing(out)
    max_seconds = float(args.max_seconds)
    max_bytes = int(UPPER_BOUND_BYTES)

    pcm16 = _pcm_frames(paths["wav"])
    pcm48 = _pcm_frames(paths["wav48"])
    ogg_clip_dur = ogg_duration(paths["ogg"]) or 3.0
    work = audio_dir(out) / "limits"
    work.mkdir(parents=True, exist_ok=True)

    targets = {
        "openrouter": ["openai/whisper-large-v3-turbo", "qwen/qwen-audio-3.1-asr-flash"],
        "groq": ["whisper-large-v3-turbo", "whisper-large-v3"],
    }

    def send_duration(mid_seconds):
        wav_path = work / f"dur_{mid_seconds:.1f}s.wav"
        ogg_path = work / f"dur_{mid_seconds:.1f}s.ogg"
        if not ogg_path.exists():
            wav_path.write_bytes(wav_bytes_for_duration(mid_seconds, pcm16))
            encode_ogg(wav_path, ogg_path)
        data = ogg_path.read_bytes()
        return data, {"ctype": "audio/ogg", "name": "audio.ogg"}, mid_seconds

    def send_bytes(mid_bytes):
        data = wav_bytes_of(int(mid_bytes), pcm48)
        return data, {"ctype": "audio/wav", "name": "audio.wav"}, len(data) / 96000.0

    only = [m.strip() for m in (args.model or "").split(",") if m.strip()]
    for provider, models in targets.items():
        token, _ = credential_for(auth, provider)
        if not token:
            print(f"limits {provider}: no credential — skipped")
            continue
        for model in models:
            if only and model not in only:
                continue
            rf = limit_response_format(out, provider, model)
            if args.bound_only:
                print(f"limits {provider}/{model}: bound probes only (response_format={rf})")
                _bound_probe("audio.ogg", provider, model, token, "limit_duration",
                             ledger, pricing, max_seconds, send_duration,
                             args.timeout, rf)
                _bound_probe("audio.wav", provider, model, token, "limit_bytes",
                             ledger, pricing, max_bytes, send_bytes,
                             args.timeout, rf)
                continue
            print(f"limits {provider}/{model}: duration search up to {max_seconds} s (response_format={rf})")
            _run_binary_search(
                "audio.ogg", provider, model, token, "limit_duration",
                ledger, pricing, low=min(10.0, max_seconds), high=max_seconds,
                mid_fn=lambda lo, hi: round((lo + hi) / 2.0, 1),
                send_fn=send_duration, timeout=args.timeout, args=args,
                tol=max(10.0, max_seconds * 0.05), rf=rf)
            print(f"limits {provider}/{model}: byte search up to {max_bytes} bytes")
            _run_binary_search(
                "audio.wav", provider, model, token, "limit_bytes",
                ledger, pricing, low=200_000, high=max_bytes,
                mid_fn=lambda lo, hi: int((lo + hi) / 2),
                send_fn=send_bytes, timeout=args.timeout, args=args,
                tol=1_000_000, rf=rf)
    print(f"limits done: ledger total {ledger.total:.4f} USD")
    return 0


# --------------------------------------------------------------------------
# subcommand: snapshot
# --------------------------------------------------------------------------

def cmd_snapshot(args):
    src = Path(args.from_dir)
    dst = Path(args.csv)
    # register the exact secret values so the export can scrub them even from
    # rows that were not written by base_record (hand-edited / older files)
    try:
        if AUTH_FILE.exists():
            load_auth()
    except Exception:
        pass
    if not src.exists():
        raise SystemExit(f"{PROG}: snapshot source {src} does not exist")
    rows = 0
    dst.parent.mkdir(parents=True, exist_ok=True)
    with dst.open("w", encoding="utf-8", newline="") as handle:
        writer = csv.writer(handle, lineterminator="\n")
        writer.writerow(CSV_COLUMNS)
        for path in sorted(src.glob("*.jsonl")):
            for line in path.read_text(encoding="utf-8").splitlines():
                line = line.strip()
                if not line:
                    continue
                try:
                    rec = json.loads(line)
                except Exception:
                    continue
                row = []
                for col in CSV_COLUMNS:
                    if col == "params" or col == "responseFields":
                        row.append(json.dumps(rec.get(col), ensure_ascii=False,
                                              sort_keys=True, separators=(",", ":"))
                                   if rec.get(col) is not None else "")
                    elif col == "errorText":
                        # second layer: redact again on export, even for rows
                        # written by an older tool version or a hand-edited file
                        val = rec.get("errorText")
                        row.append(redact(val) if val else "")
                    elif col in ("httpStatus", "controlStatus", "elapsedMs",
                                 "bytes"):
                        val = rec.get(col)
                        row.append("" if val is None else val)
                    else:
                        val = rec.get(col)
                        row.append("" if val is None else val)
                writer.writerow(row)
                rows += 1
    print(f"snapshot: {rows} rows -> {dst}")
    return 0


# --------------------------------------------------------------------------
# self-test (offline)
# --------------------------------------------------------------------------

def self_test():
    failures = []

    def check(name, cond, detail=""):
        if cond:
            print(f"PASS {name}")
        else:
            print(f"FAIL {name} {detail}")
            failures.append(name)

    # 1) redaction: exact secret value + backstop shapes + truncation
    fake_secret = "FAKE-" + "SECRET-" + "0123456789"
    register_secret(fake_secret)
    header_word = "Bea" + "rer"
    sample = f"HTTP error: {header_word} {fake_secret} rejected; token {fake_secret}"
    red = redact(sample)
    check("redact-exact-secret",
          fake_secret not in red and REDACTED in red, red)
    shaped = "leak " + "s" + "k-" + "ABCDEFGHJKLMNPQRSTUVWXYZ012345" + " end"
    check("redact-backstop-sk", "ABCDEFGHJKLMNPQRSTUVWXYZ" not in redact(shaped))
    gq = "leak " + "g" + "sk_" + "ABCDEFGHJKLMNPQRSTUVWXYZ012345" + " end"
    check("redact-backstop-gsk", "ABCDEFGHJKLMNPQRSTUVWXYZ" not in redact(gq))
    hdr = "leak " + header_word + " " + "TOKENVALUE0123456789"
    check("redact-backstop-bearer", "TOKENVALUE0123456789" not in redact(hdr))
    long_text = "x" * 900
    check("redact-truncate", len(redact(long_text)) <= TEXT_LIMIT + 1)

    # 2) endpoint classification (B2 rules)
    check("label-exists", derive_endpoint_label(200, 400) == EXISTS)
    check("label-exists-401", derive_endpoint_label(200, 401) == EXISTS)
    check("label-exists-422", derive_endpoint_label(200, 422) == EXISTS)
    check("label-no-endpoint", derive_endpoint_label(200, 404) == NO_ENDPOINT)
    check("label-no-endpoint-405", derive_endpoint_label(200, 405) == NO_ENDPOINT)
    check("label-unclear-auth", derive_endpoint_label(401, 400) == "unclear (auth/base)")
    check("label-unclear-network", derive_endpoint_label(None, None) == "unclear (network)")
    check("label-residual", derive_endpoint_label(200, 429) == "unclear (429)")
    check("label-oauth", derive_endpoint_label(401, None, oauth=True) == "not checked (http 401)")
    check("label-oauth-ok", derive_endpoint_label(200, 404, oauth=True) == NO_ENDPOINT)

    # 3) budget brake + ledger resume + CSV snapshot (temp dir, no network)
    with tempfile.TemporaryDirectory() as tmp:
        tmp_path = Path(tmp)
        led = Ledger(tmp_path, 1.0)
        check("ledger-empty", led.total == 0.0)
        check("ledger-can-spend", led.can_spend(0.5) and not led.can_spend(1.5))
        rec = base_record("matrix", "openrouter", "m1", axis="baseline_verbose",
                          encoding="multipart", format="wav", bytes_=100,
                          duration_s=3.0, params={"response_format": "verbose_json"},
                          http_status=200, elapsed_ms=12, classification=OK,
                          error_class_="none", error_text=None,
                          response_fields={"text": True}, usage_cost=None,
                          cost=0.25, cost_source="estimate", note="hello")
        led.append("matrix.jsonl", rec)
        check("ledger-cumulative", abs(led.total - 0.25) < 1e-9)
        check("ledger-record-cumulative",
              abs(json.loads((tmp_path / "matrix.jsonl").read_text().splitlines()[0])["cumulativeCostUsd"] - 0.25) < 1e-9)
        # central redaction: a secret seeded into error_text must never reach
        # the JSONL row (B2: this used to be a vacuous check)
        poisoned_rec = base_record("matrix", "openrouter", "m_secret",
                                   axis="baseline_verbose", encoding="multipart",
                                   format="wav", bytes_=100, duration_s=3.0,
                                   params={}, http_status=400, elapsed_ms=5,
                                   classification="http 400", error_class_="bad_request",
                                   error_text=f"bad key {fake_secret} rejected",
                                   cost=0.0, cost_source="none")
        led.append("matrix.jsonl", poisoned_rec)
        jsonl_text = (tmp_path / "matrix.jsonl").read_text(encoding="utf-8")
        check("jsonl-no-secret-values", fake_secret not in jsonl_text)
        check("jsonl-error-redacted", REDACTED in jsonl_text)
        written = [json.loads(l) for l in jsonl_text.splitlines()]
        check("jsonl-lead-total-still-025", abs(led.total - 0.25) < 1e-9)
        # JSONL schema: required keys present, classification non-null,
        # errorText <= TEXT_LIMIT
        required = ["timestamp", "run", "provider", "host", "model", "axis",
                    "encoding", "format", "bytes", "durationS", "params",
                    "httpStatus", "elapsedMs", "classification", "errorClass",
                    "errorText", "responseFields", "usageCostUsd", "costUsd",
                    "costSource", "cumulativeCostUsd"]
        check("jsonl-schema-keys",
              all(all(k in row for k in required) for row in written))
        check("jsonl-schema-classification",
              all(row.get("classification") for row in written))
        check("jsonl-schema-errortext-limit",
              all(row.get("errorText") is None or len(row["errorText"]) <= TEXT_LIMIT + 1
                  for row in written))
        # resume across runs: a fresh Ledger recovers the total from JSONL
        led2 = Ledger(tmp_path, 1.0)
        check("ledger-resume", abs(led2.total - 0.25) < 1e-9)
        check("ledger-brake-blocks", led2.can_spend(0.5) and not led2.can_spend(0.9))
        # CSV snapshot export
        budget_rec = base_record("matrix", "openrouter", "m2", axis="baseline_verbose",
                                 encoding="multipart", format="wav", bytes_=100,
                                 duration_s=3.0, params={}, classification=NOT_MEASURED_BUDGET,
                                 cost=0.0, cost_source="none")
        led2.append("matrix.jsonl", budget_rec)
        # second layer: a row that never passed base_record (hand-edited file /
        # older tool version) still must not export its secret into the CSV
        hand_row = {"timestamp": "2026-01-01T00:00:00Z", "run": "matrix",
                    "provider": "openrouter", "model": "hand", "axis": "x",
                    "classification": "http 400",
                    "errorText": f"raw bad key {fake_secret} leaked", "costUsd": 0.0}
        (tmp_path / "hand.jsonl").write_text(json.dumps(hand_row) + "\n", encoding="utf-8")
        csv_path = tmp_path / "out.csv"
        ns = argparse.Namespace(**{"from_dir": str(tmp_path), "csv": str(csv_path)})
        cmd_snapshot(ns)
        text = csv_path.read_text(encoding="utf-8")
        lines = text.splitlines()
        check("snapshot-header", lines[0].split(",")[0] == "timestamp" and "costUsd" in lines[0])
        check("snapshot-rows", len(lines) == 5, str(len(lines)))
        check("snapshot-budget-label", "not measured (budget)" in text)
        parsed_rows = list(csv.DictReader(io.StringIO(text)))
        rf_idx = CSV_COLUMNS.index("responseFields")
        m1_row = next((r for r in parsed_rows if r.get("model") == "m1"), None)
        check("snapshot-fields-json",
              len(parsed_rows) == 4 and m1_row is not None
              and '"text":true' in m1_row[CSV_COLUMNS[rf_idx]])
        check("snapshot-no-secret-values", fake_secret not in text)
        check("snapshot-redacts-foreign-row", REDACTED in text)

    # 4) cost parsing helpers
    body = b'{"text":"hi","usage":{"cost":0.00123}}'
    check("usage-cost", abs(usage_cost_from_body(body) - 0.00123) < 1e-9)
    fields = response_fields_of(body)
    check("response-fields", fields.get("text") is True and fields.get("segments") is False)
    check("usage-cost-absent", usage_cost_from_body(b'{"text":"x"}') is None)

    # 5) request serialisation: multipart and wav helpers
    body_bytes, ctype = build_multipart([("model", "m"), ("response_format", "json")],
                                        ("file", "audio.wav", "audio/wav", b"RIFF"))
    check("multipart-content-type", ctype.startswith("multipart/form-data; boundary="))
    check("multipart-has-parts", b'name="model"' in body_bytes and b'name="file"' in body_bytes)
    wav = wav_bytes_of(200_100, b"\x00\x01" * 100)
    check("wav-helper-size", len(wav) == 200_100 and wav[:4] == b"RIFF")

    # 6) matrix cells cover the seven axes
    axes = [c[0] for c in matrix_cells()]
    for needed in ("baseline_verbose", "encoding_json", "response_format_json",
                   "param_language", "format_ogg", "error_bad_format"):
        check(f"cell-{needed}", needed in axes)
    check("cell-count", len(axes) == 15, str(len(axes)))

    if failures:
        print(f"\n{len(failures)} check(s) FAILED: {', '.join(failures)}")
        return 1
    print("\nall self-test checks PASS (offline, no network)")
    return 0


# --------------------------------------------------------------------------
# CLI
# --------------------------------------------------------------------------

def build_parser():
    common = argparse.ArgumentParser(add_help=False)
    common.add_argument("--budget-usd", type=float, default=argparse.SUPPRESS,
                        help="hard total cap in USD over all runs (default 15)")
    common.add_argument("--timeout", type=float, default=argparse.SUPPRESS,
                        help="per-request timeout in seconds (default 120)")
    common.add_argument("--verbose", action="store_true",
                        default=argparse.SUPPRESS)

    parser = argparse.ArgumentParser(
        prog=PROG, description="Non-streaming STT endpoint probe harness (#332)",
        parents=[common])
    parser.set_defaults(budget_usd=HARD_CAP_USD, timeout=DEFAULT_TIMEOUT,
                        verbose=False)
    parser.add_argument("--self-test", action="store_true",
                        help="run the offline checks and exit")
    sub = parser.add_subparsers(dest="cmd")

    p = sub.add_parser("endpoints", help="free endpoint-existence probe",
                       parents=[common])
    p.add_argument("--out", default=str(DEFAULT_OUT))
    p.set_defaults(func=cmd_endpoints)

    p = sub.add_parser("catalog", help="catalog snapshots (OpenRouter, Groq)",
                       parents=[common])
    p.add_argument("--out", default=str(DEFAULT_OUT))
    p.set_defaults(func=cmd_catalog)

    p = sub.add_parser("matrix", help="capability matrix", parents=[common])
    p.add_argument("--out", default=str(DEFAULT_OUT))
    p.add_argument("--endpoint", default="", help="comma list (default openrouter,groq)")
    p.add_argument("--model", default="", help="comma list to restrict the sweep")
    p.add_argument("--axis", default="", help="comma list of axes to restrict the sweep")
    p.set_defaults(func=cmd_matrix)

    p = sub.add_parser("limits", help="byte and duration limit search",
                       parents=[common])
    p.add_argument("--out", default=str(DEFAULT_OUT))
    p.add_argument("--max-seconds", type=float, default=UPPER_BOUND_SECONDS)
    p.add_argument("--model", default="", help="comma list to restrict the search")
    p.add_argument("--bound-only", action="store_true",
                   help="only probe the confirmed upper bounds (no bisection)")
    p.set_defaults(func=cmd_limits)

    p = sub.add_parser("snapshot", help="redacted CSV snapshot from JSONL rows",
                       parents=[common])
    p.add_argument("--from", dest="from_dir", default=str(DEFAULT_OUT))
    p.add_argument("--csv", required=True)
    p.set_defaults(func=cmd_snapshot)
    return parser


def main(argv=None):
    parser = build_parser()
    args = parser.parse_args(argv)
    if args.self_test:
        return self_test()
    if not getattr(args, "func", None):
        parser.print_help()
        return 2
    return args.func(args)


if __name__ == "__main__":
    sys.exit(main())
